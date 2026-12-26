package com.epgtoday.tv.data

import com.epgtoday.tv.model.EpgParseResult
import com.epgtoday.tv.model.EpgSource
import com.epgtoday.tv.model.TvProgram
import com.epgtoday.tv.parser.SampleEpgGenerator
import com.epgtoday.tv.parser.XmltvParser
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

data class MultiSourceSyncResult(
    val updatedSources: List<EpgSource>,
    val programs: List<TvProgram>,
    val totalChannels: Int
)

/**
 * Fetches and parses one or more XMLTV EPG URLs concurrently, reporting per-source status
 * and deduplicating overlapping programs across multiple feeds.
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
        val syncResults = coroutineScope {
            sources.map { source ->
                async {
                    if (!source.enabled) {
                        source to null
                    } else {
                        fetchSingleSource(source, now, zoneId)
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
        zoneId: ZoneId
    ): Pair<EpgSource, EpgParseResult?> {
        return try {
            val result = if (source.isBuiltInSample || source.url == PreferencesStore.BUILTIN_SAMPLE_URL) {
                val xml = SampleEpgGenerator.generateXmltvForToday(now = now, zoneId = zoneId)
                parser.parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)), source.id)
            } else {
                val request = Request.Builder()
                    .url(source.url.trim())
                    .header("User-Agent", "WatchIT/1.0 (AndroidTV; Mobile; XMLTV)")
                    .header("Accept", "application/xml, text/xml, application/gzip, */*")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code} ${response.message}")
                    }
                    val body = response.body ?: throw IOException("Empty response body")
                    parser.parse(body.byteStream(), source.id)
                }
            }

            source.copy(
                lastSyncedEpochMillis = now.toEpochMilli(),
                channelCount = result.channels.size,
                programCount = result.programs.size,
                lastError = null
            ) to result
        } catch (e: Exception) {
            source.copy(
                lastSyncedEpochMillis = now.toEpochMilli(),
                lastError = e.message ?: e::class.java.simpleName
            ) to null
        }
    }

    companion object {
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        /**
         * Deduplicates overlapping broadcasts from multiple EPG links.
         * When two feeds describe the same broadcast, keeps the richer metadata entry
         * (higher metadata richness score: rating, description, poster, genres, credits).
         */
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
