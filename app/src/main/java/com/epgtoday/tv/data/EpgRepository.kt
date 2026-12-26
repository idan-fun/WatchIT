package com.epgtoday.tv.data

import com.epgtoday.tv.model.EpgParseResult
import com.epgtoday.tv.model.EpgSource
import com.epgtoday.tv.model.TvProgram
import com.epgtoday.tv.parser.SampleEpgGenerator
import com.epgtoday.tv.parser.XmltvParser
import com.epgtoday.tv.parser.XmltvStreamUpdate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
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
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLException
import kotlin.coroutines.coroutineContext

enum class SourceSyncPhase {
    IDLE,
    CONNECTING,
    PARSING,
    COMPLETED,
    ERROR
}

data class SourceSyncProgress(
    val sourceId: String,
    val phase: SourceSyncPhase,
    val bytesRead: Long = 0L,
    val totalBytes: Long? = null,
    val channelsFound: Int = 0,
    val programsFound: Int = 0,
    val programsScanned: Int = 0,
    val errorMessage: String? = null
)

data class MultiSourceSyncProgress(
    val updatedSources: List<EpgSource>,
    val sourceProgress: Map<String, SourceSyncProgress>,
    val programs: List<TvProgram>,
    val totalChannels: Int,
    val completedEnabledSources: Int,
    val totalEnabledSources: Int,
    val isFinished: Boolean
)

data class MultiSourceSyncResult(
    val updatedSources: List<EpgSource>,
    val programs: List<TvProgram>,
    val totalChannels: Int
)

/**
 * Fetches and parses one or more XMLTV EPG URLs concurrently, streaming continuous incremental
 * progress & newly parsed programs as they arrive while deduplicating overlapping broadcasts.
 *
 * Hardened for shortener/redirect & large IPTV EPG providers:
 * - Preserves cookies across redirect hops via an in-memory [CookieJar].
 * - Uses a browser-compatible User-Agent with automatic IPTV-player UA fallback on HTTP 403/406.
 * - Passes a streaming today-anchored time window into [XmltvParser] so huge multi-day EPG feeds
 *   parse rapidly without exhausting mobile/TV heap memory.
 * - Supports instant coroutine cancellation that aborts in-flight OkHttp downloads immediately.
 */
class EpgRepository(
    private val parser: XmltvParser = XmltvParser(),
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {

    /**
     * Continuously streams merged programs and per-source progress while all enabled EPG feeds
     * download and parse concurrently. Fast feeds appear immediately without waiting for huge feeds.
     */
    fun streamFetchAndParseSources(
        sources: List<EpgSource>,
        now: Instant = Instant.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Flow<MultiSourceSyncProgress> = channelFlow {
        val localToday = now.atZone(zoneId).toLocalDate()
        val windowStart = localToday.atStartOfDay(zoneId).minusHours(12).toInstant()
        val windowEnd = localToday.plusDays(1).atStartOfDay(zoneId).plusHours(12).toInstant()

        val enabledSources = sources.filter { it.enabled }
        val totalEnabled = enabledSources.size

        val lock = Any()
        val sourceStates = LinkedHashMap<String, EpgSource>(sources.size).apply {
            sources.forEach { put(it.id, it) }
        }
        val progressBySource = LinkedHashMap<String, SourceSyncProgress>(sources.size).apply {
            sources.forEach { src ->
                put(
                    src.id,
                    SourceSyncProgress(
                        sourceId = src.id,
                        phase = if (src.enabled) SourceSyncPhase.CONNECTING else SourceSyncPhase.IDLE
                    )
                )
            }
        }
        val dedupPrograms = LinkedHashMap<String, TvProgram>(1024)
        val completedChannelIds = LinkedHashSet<String>()
        val liveChannelCounts = HashMap<String, Int>()
        var completedEnabledCount = 0
        var lastSnapshotEmitMs = 0L
        var hadProgramsEmitted = false

        fun buildSnapshot(isFinished: Boolean): MultiSourceSyncProgress {
            val totalChannels = completedChannelIds.size + liveChannelCounts.values.sum()
            return MultiSourceSyncProgress(
                updatedSources = sources.map { sourceStates[it.id] ?: it },
                sourceProgress = progressBySource.toMap(),
                programs = dedupPrograms.values.toList(),
                totalChannels = totalChannels,
                completedEnabledSources = completedEnabledCount,
                totalEnabledSources = totalEnabled,
                isFinished = isFinished
            )
        }

        if (totalEnabled == 0) {
            send(buildSnapshot(isFinished = true))
            return@channelFlow
        }

        // Emit initial "connecting" state immediately so UI never blocks
        send(buildSnapshot(isFinished = false))

        coroutineScope {
            enabledSources.forEach { source ->
                launch(ioDispatcher) {
                    val activeCall = AtomicReference<Call?>(null)
                    val cancelHandle = coroutineContext[Job]?.invokeOnCompletion {
                        activeCall.get()?.cancel()
                    }
                    try {
                        val (updatedSource, parsed) = fetchSingleSourceStreaming(
                            source = source,
                            now = now,
                            zoneId = zoneId,
                            windowStart = windowStart,
                            windowEnd = windowEnd,
                            activeCallRef = activeCall,
                            isCancelled = { !coroutineContext.isActive },
                            onStreamUpdate = { update ->
                                val snapshotToEmit = synchronized(lock) {
                                    mergeProgramsInto(dedupPrograms, update.newPrograms)
                                    liveChannelCounts[source.id] = update.channelsCount
                                    progressBySource[source.id] = SourceSyncProgress(
                                        sourceId = source.id,
                                        phase = SourceSyncPhase.PARSING,
                                        bytesRead = update.bytesRead,
                                        totalBytes = update.totalBytes,
                                        channelsFound = update.channelsCount,
                                        programsFound = update.programsInWindowCount,
                                        programsScanned = update.programsScannedCount
                                    )
                                    sourceStates[source.id] = (sourceStates[source.id] ?: source).copy(
                                        channelCount = update.channelsCount,
                                        programCount = update.programsInWindowCount,
                                        lastError = null
                                    )

                                    val nowMs = System.currentTimeMillis()
                                    val firstProgramsJustArrived = !hadProgramsEmitted && dedupPrograms.isNotEmpty()
                                    if (firstProgramsJustArrived || (nowMs - lastSnapshotEmitMs) >= SNAPSHOT_EMIT_INTERVAL_MS) {
                                        if (dedupPrograms.isNotEmpty()) hadProgramsEmitted = true
                                        lastSnapshotEmitMs = nowMs
                                        buildSnapshot(isFinished = false)
                                    } else {
                                        null
                                    }
                                }
                                if (snapshotToEmit != null) {
                                    trySend(snapshotToEmit)
                                }
                            }
                        )

                        val snapshotAfterSource = synchronized(lock) {
                            liveChannelCounts.remove(source.id)
                            if (parsed != null) {
                                parsed.channels.forEach { completedChannelIds.add(it.id) }
                                mergeProgramsInto(dedupPrograms, parsed.programs)
                            }
                            sourceStates[source.id] = updatedSource
                            val prev = progressBySource[source.id]
                            progressBySource[source.id] = SourceSyncProgress(
                                sourceId = source.id,
                                phase = if (updatedSource.lastError != null) SourceSyncPhase.ERROR else SourceSyncPhase.COMPLETED,
                                bytesRead = prev?.bytesRead ?: 0L,
                                totalBytes = prev?.totalBytes,
                                channelsFound = updatedSource.channelCount,
                                programsFound = updatedSource.programCount,
                                programsScanned = prev?.programsScanned ?: updatedSource.programCount,
                                errorMessage = updatedSource.lastError
                            )
                            completedEnabledCount++
                            if (dedupPrograms.isNotEmpty()) hadProgramsEmitted = true
                            lastSnapshotEmitMs = System.currentTimeMillis()
                            buildSnapshot(isFinished = false)
                        }
                        trySend(snapshotAfterSource)
                    } finally {
                        cancelHandle?.dispose()
                    }
                }
            }
        }

        // Always send the authoritative final snapshot when every enabled source has completed
        val finalSnapshot = synchronized(lock) { buildSnapshot(isFinished = true) }
        send(finalSnapshot)
    }.flowOn(ioDispatcher).conflate()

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
                        val activeCall = AtomicReference<Call?>(null)
                        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion {
                            activeCall.get()?.cancel()
                        }
                        try {
                            fetchSingleSourceStreaming(
                                source = source,
                                now = now,
                                zoneId = zoneId,
                                windowStart = windowStart,
                                windowEnd = windowEnd,
                                activeCallRef = activeCall,
                                isCancelled = { !coroutineContext.isActive },
                                onStreamUpdate = null
                            )
                        } finally {
                            cancelHandle?.dispose()
                        }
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

    private fun fetchSingleSourceStreaming(
        source: EpgSource,
        now: Instant,
        zoneId: ZoneId,
        windowStart: Instant,
        windowEnd: Instant,
        activeCallRef: AtomicReference<Call?>,
        isCancelled: () -> Boolean,
        onStreamUpdate: ((XmltvStreamUpdate) -> Unit)?
    ): Pair<EpgSource, EpgParseResult?> {
        return try {
            val result = if (source.isBuiltInSample || source.url == PreferencesStore.BUILTIN_SAMPLE_URL) {
                val xmlBytes = SampleEpgGenerator.generateXmltvForToday(now = now, zoneId = zoneId)
                    .toByteArray(Charsets.UTF_8)
                parser.parse(
                    inputStream = ByteArrayInputStream(xmlBytes),
                    sourceId = source.id,
                    keepWindowStart = windowStart,
                    keepWindowEnd = windowEnd,
                    totalBytes = xmlBytes.size.toLong(),
                    isCancelled = isCancelled,
                    onStreamUpdate = onStreamUpdate
                )
            } else {
                executeWithUaFallback(source.url.trim(), activeCallRef) { response ->
                    val body = response.body ?: throw IOException("Empty response body")
                    val contentLength = body.contentLength().takeIf { it > 0L }
                    parser.parse(
                        inputStream = body.byteStream(),
                        sourceId = source.id,
                        keepWindowStart = windowStart,
                        keepWindowEnd = windowEnd,
                        totalBytes = contentLength,
                        isCancelled = isCancelled,
                        onStreamUpdate = onStreamUpdate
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
            if (isCancelled()) throw CancellationException("EPG sync cancelled")
            val friendly = formatSyncError(e, source.url)
            source.copy(
                lastSyncedEpochMillis = now.toEpochMilli(),
                lastError = friendly
            ) to null
        } finally {
            activeCallRef.set(null)
        }
    }

    private fun <T> executeWithUaFallback(
        url: String,
        activeCallRef: AtomicReference<Call?>,
        handler: (Response) -> T
    ): T {
        var lastError: IOException? = null
        for ((index, ua) in USER_AGENTS.withIndex()) {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", ua)
                .header("Accept", "application/xml, text/xml, application/gzip, application/octet-stream, */*")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()

            val call = httpClient.newCall(request)
            activeCallRef.set(call)
            call.execute().use { response ->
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
        private const val SNAPSHOT_EMIT_INTERVAL_MS = 450L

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
            mergeProgramsInto(byKey, programs)
            return byKey.values.toList()
        }

        private fun mergeProgramsInto(
            target: LinkedHashMap<String, TvProgram>,
            incoming: List<TvProgram>
        ) {
            for (program in incoming) {
                val key = "${program.channelId.lowercase()}_${program.startTime.epochSecond}_${program.title.trim().lowercase()}"
                val existing = target[key]
                if (existing == null || metadataRichness(program) > metadataRichness(existing)) {
                    target[key] = program
                }
            }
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
