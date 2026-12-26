package com.epgtoday.tv.data

import com.epgtoday.tv.model.EpgParseResult
import com.epgtoday.tv.model.EpgSource
import com.epgtoday.tv.model.TvProgram
import com.epgtoday.tv.parser.SampleEpgGenerator
import com.epgtoday.tv.parser.XmltvParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

data class MultiSourceSyncResult(
    val updatedSources: List<EpgSource>,
    val programs: List<TvProgram>,
    val totalChannels: Int
)

/**
 * Fetches and parses one or more XMLTV EPG URLs concurrently, reporting per-source status
 * and deduplicating overlapping programs across multiple feeds.
 *
 * Hardened for shortener/redirect EPG providers (such as WooCommerce/myepg.top links):
 * - Preserves cookies across redirect hops via an in-memory [CookieJar].
 * - Uses a browser-compatible User-Agent with automatic IPTV-player UA fallback on HTTP 403/406.
 * - Passes a streaming today-anchored time window into [XmltvParser] so huge multi-day EPG feeds
 *   parse quickly without exhausting mobile/TV heap memory.
 */
class EpgRepository(
    private val parser: XmltvParser = XmltvParser(),
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {

    suspend fun fetchAndParseSources(
        sources: List<EpgSource>,
        now: Instant = Instant.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): MultiSourceSyncResult = withContext(ioDispatcher) {
        val localToday = now.atZone(zoneId).toLocalDate()
        val windowStart = localToday.atStartOfDay(zoneId).minusHours(12).toInstant()
        val windowEnd = localToday.plusDays(1).atStartOfDay(zoneId).plusHours(12).toInstant()

        val syncResults = coroutineScope {
            sources.map { source ->
                async {
                    if (!source.enabled) {
                        source to null
                    } else {
                        fetchSingleSource(source, now, zoneId, windowStart, windowEnd)
                    }
                }
            }.awaitAll()
        }

        val updatedSources = syncResults.map { it.first }
        val allChannels = linkedSetOf<String>()
        val allPrograms = mutableListOf<TvProgram>()

        for ((_, parsed) in syncResults) {
            if (parsed != null) {
                parsed.channels.forEach { allChannels.add(it.id) }
                allPrograms.addAll(parsed.programs)
            }
        }

        MultiSourceSyncResult(
            updatedSources = updatedSources,
            programs = deduplicatePrograms(allPrograms),
            totalChannels = allChannels.size
        )
    }

    private fun fetchSingleSource(
        source: EpgSource,
        now: Instant,
        zoneId: ZoneId,
        windowStart: Instant,
        windowEnd: Instant
    ): Pair<EpgSource, EpgParseResult?> {
        return try {
            val result = if (source.isBuiltInSample || source.url == PreferencesStore.BUILTIN_SAMPLE_URL) {
                val xml = SampleEpgGenerator.generateXmltvForToday(now = now, zoneId = zoneId)
                parser.parse(
                    inputStream = ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)),
                    sourceId = source.id,
                    keepWindowStart = windowStart,
                    keepWindowEnd = windowEnd
                )
            } else {
                executeWithUaFallback(source.url.trim()) { response ->
                    val body = response.body ?: throw IOException("Empty response body")
                    parser.parse(
                        inputStream = body.byteStream(),
                        sourceId = source.id,
                        keepWindowStart = windowStart,
                        keepWindowEnd = windowEnd
                    )
                }
            }

            source.copy(
                lastSyncedEpochMillis = now.toEpochMilli(),
                channelCount = result.channels.size,
                programCount = result.programs.size,
                lastError = null
            ) to result
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            val friendly = formatSyncError(e, source.url)
            source.copy(
                lastSyncedEpochMillis = now.toEpochMilli(),
                lastError = friendly
            ) to null
        }
    }

    private fun <T> executeWithUaFallback(url: String, handler: (Response) -> T): T {
        var lastError: IOException? = null
        for ((index, ua) in USER_AGENTS.withIndex()) {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", ua)
                .header("Accept", "application/xml, text/xml, application/gzip, application/octet-stream, */*")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    return handler(response)
                }
                val code = response.code
                val msg = "HTTP $code ${response.message}".trim()
                lastError = IOException(msg)
                // Retry with alternate User-Agent only on WAF/UA-blocked statuses
                val shouldRetry = (code == 403 || code == 406 || code == 429) && index < USER_AGENTS.lastIndex
                if (!shouldRetry) {
                    throw lastError!!
                }
            }
        }
        throw lastError ?: IOException("Failed to fetch EPG URL")
    }

    private class InMemoryCookieJar : CookieJar {
        private val store = ConcurrentHashMap<String, List<Cookie>>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            if (cookies.isEmpty()) return
            val existing = store[url.host].orEmpty().associateBy { "${it.name}:${it.path}" }.toMutableMap()
            for (cookie in cookies) {
                existing["${cookie.name}:${cookie.path}"] = cookie
            }
            store[url.host] = existing.values.toList()
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val nowMillis = System.currentTimeMillis()
            val all = store.values.flatten()
            return all.filter { it.expiresAt >= nowMillis && it.matches(url) }
        }
    }

    companion object {
        private val USER_AGENTS = listOf(
            "Mozilla/5.0 (Linux; Android 14; Google TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
            "TiviMate/4.7.0 (Android)"
        )

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .cookieJar(InMemoryCookieJar())
            .build()

        fun formatSyncError(e: Throwable, url: String = ""): String = when (e) {
            is OutOfMemoryError -> "EPG file is too large for available device memory"
            is UnknownHostException -> {
                val host = url.trim().toHttpUrlOrNull()?.host?.takeIf { it.isNotBlank() }
                if (host != null) {
                    "Domain not found ($host) — check the URL for typos or your DNS/internet connection"
                } else {
                    "Domain not found — check the URL for typos or your DNS/internet connection"
                }
            }
            is SocketTimeoutException -> "Connection timed out — server took too long to respond. Tap Retry to try again."
            is ConnectException -> "Could not connect to server — check if the host is online or reachable."
            is SSLException -> "Secure connection (SSL/TLS) failed — check the URL or device clock."
            is IllegalArgumentException -> "Invalid URL format — tap Edit to check for typos or spaces."
            else -> e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName
        }

        fun deduplicatePrograms(programs: List<TvProgram>): List<TvProgram> {
            val byKey = LinkedHashMap<String, TvProgram>(programs.size)
            for (program in programs) {
                val key = "${program.channelId.lowercase()}_${program.startTime.epochSecond}_${program.title.trim().lowercase()}"
                val existing = byKey[key]
                if (existing == null || metadataRichness(program) > metadataRichness(existing)) {
                    byKey[key] = program
                }
            }
            return byKey.values.toList()
        }

        private fun metadataRichness(p: TvProgram): Int {
            var score = 0
            if (p.rating != null) score += 4
            if (!p.description.isNullOrBlank()) score += 3
            if (!p.posterUrl.isNullOrBlank()) score += 2
            if (p.genres.any { it != "General" }) score += 2
            if (p.country != "International") score += 1
            if (p.language != "Unknown") score += 1
            if (p.directors.isNotEmpty() || p.actors.isNotEmpty()) score += 1
            return score
        }
    }
}
