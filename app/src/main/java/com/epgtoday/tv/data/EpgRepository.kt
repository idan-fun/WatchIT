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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.last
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
    val isFinished: Boolean,
    val trimmedForMemory: Boolean = false,
    val totalProgramsInWindowSeen: Int = programs.size
)

data class MultiSourceSyncResult(
    val updatedSources: List<EpgSource>,
    val programs: List<TvProgram>,
    val totalChannels: Int,
    val trimmedForMemory: Boolean = false,
    val totalProgramsInWindowSeen: Int = programs.size
)

/**
 * Fetches and parses one or more XMLTV EPG URLs concurrently, streaming continuous incremental
 * progress & newly parsed programs as they arrive while keeping memory strictly bounded so
 * massive 250 MB+ / 500,000+ programme feeds never trigger [OutOfMemoryError] on phones or Google TV.
 *
 * Hardened for shortener/redirect & huge IPTV EPG providers:
 * - Preserves cookies across redirect hops via an in-memory [CookieJar].
 * - Uses a browser-compatible User-Agent with automatic IPTV-player UA fallback on HTTP 403/406.
 * - Uses an exact today-only local time window and constant-memory streaming SAX parsing.
 * - Uses [BoundedProgramStore] to evict already-ended broadcasts first and preserve A-to-Z
 *   channel diversity with the highest-priority live & upcoming shows when a huge feed exceeds
 *   safe device heap limits.
 * - Supports instant coroutine cancellation that aborts in-flight OkHttp downloads immediately.
 */
class EpgRepository(
    private val parser: XmltvParser = XmltvParser(),
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val maxProgramsInMemory: Int = recommendedProgramMemoryCap()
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
        // Keep exact local-today window (24h) instead of 48h to cut huge-feed RAM in half
        val windowStart = localToday.atStartOfDay(zoneId).toInstant()
        val windowEnd = localToday.plusDays(1).atStartOfDay(zoneId).toInstant()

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
        val programStore = BoundedProgramStore(
            maxCapacity = maxProgramsInMemory.coerceAtLeast(100),
            now = now
        )
        val completedChannelCounts = HashMap<String, Int>()
        val liveChannelCounts = HashMap<String, Int>()
        var completedEnabledCount = 0
        var lastSnapshotEmitMs = 0L
        var hadProgramsEmitted = false

        fun computeTotalChannels(): Int =
            completedChannelCounts.values.sum() + liveChannelCounts.values.sum()

        fun buildSnapshot(isFinished: Boolean): MultiSourceSyncProgress {
            return MultiSourceSyncProgress(
                updatedSources = sources.map { sourceStates[it.id] ?: it },
                sourceProgress = progressBySource.toMap(),
                programs = programStore.snapshotList(),
                totalChannels = computeTotalChannels(),
                completedEnabledSources = completedEnabledCount,
                totalEnabledSources = totalEnabled,
                isFinished = isFinished,
                trimmedForMemory = programStore.wasTrimmed,
                totalProgramsInWindowSeen = programStore.totalSeen
            )
        }

        if (totalEnabled == 0) {
            send(buildSnapshot(isFinished = true))
            return@channelFlow
        }

        // Emit initial "connecting" state immediately so UI never blocks
        send(buildSnapshot(isFinished = false))

        val autoDropEndedAfter = (maxProgramsInMemory / 2).coerceAtLeast(2_000)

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
                            autoDropEndedAfterCount = autoDropEndedAfter,
                            activeCallRef = activeCall,
                            isCancelled = { !coroutineContext.isActive },
                            onStreamUpdate = { update ->
                                val snapshotToEmit = synchronized(lock) {
                                    if (update.newPrograms.isNotEmpty()) {
                                        programStore.addBatch(update.newPrograms)
                                    }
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
                                    val firstProgramsJustArrived = !hadProgramsEmitted && programStore.size > 0
                                    if (firstProgramsJustArrived || (nowMs - lastSnapshotEmitMs) >= SNAPSHOT_EMIT_INTERVAL_MS) {
                                        if (programStore.size > 0) hadProgramsEmitted = true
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
                                completedChannelCounts[source.id] = parsed.totalChannelCount
                                if (parsed.programs.isNotEmpty()) {
                                    programStore.addBatch(parsed.programs)
                                }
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
                            if (programStore.size > 0) hadProgramsEmitted = true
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
        val finalProgress = streamFetchAndParseSources(sources, now = now, zoneId = zoneId).last()
        MultiSourceSyncResult(
            updatedSources = finalProgress.updatedSources,
            programs = finalProgress.programs,
            totalChannels = finalProgress.totalChannels,
            trimmedForMemory = finalProgress.trimmedForMemory,
            totalProgramsInWindowSeen = finalProgress.totalProgramsInWindowSeen
        )
    }

    private fun fetchSingleSourceStreaming(
        source: EpgSource,
        now: Instant,
        zoneId: ZoneId,
        windowStart: Instant,
        windowEnd: Instant,
        autoDropEndedAfterCount: Int,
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
                    retainInResult = false,
                    autoDropEndedBefore = now,
                    autoDropEndedAfterCount = autoDropEndedAfterCount,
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
                        retainInResult = false,
                        autoDropEndedBefore = now,
                        autoDropEndedAfterCount = autoDropEndedAfterCount,
                        onStreamUpdate = onStreamUpdate
                    )
                }
            }

            source.copy(
                lastSyncedEpochMillis = now.toEpochMilli(),
                channelCount = result.totalChannelCount,
                programCount = result.totalProgramsInWindow,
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

    /**
     * Memory-bounded, deduplicating store for streaming EPG broadcasts.
     *
     * - For normal feeds (< [maxCapacity]), retains every program in today's window losslessly.
     * - For massive 200k+ programme feeds, automatically:
     *   1. Evicts broadcasts that already ended earlier today first.
     *   2. Limits each channel to its top [MAX_PER_CHANNEL_WHEN_BOUNDED] live/upcoming shows so
     *      all channels (A through Z) remain represented instead of truncating after early channels.
     *   3. Keeps the highest-priority live, upcoming, and metadata-rich broadcasts within [maxCapacity]
     *      and monitors live JVM heap pressure so [OutOfMemoryError] is avoided on any device.
     */
    internal class BoundedProgramStore(
        private val maxCapacity: Int,
        private val now: Instant
    ) {
        private val entries = LinkedHashMap<String, TvProgram>(minOf(maxCapacity, 4096))
        private val channelCounts = HashMap<String, Int>(1024)

        var totalSeen: Int = 0
            private set
        var wasTrimmed: Boolean = false
            private set

        private var endedEvicted = false
        private var version: Long = 0L
        private var snapshotVersion: Long = -1L
        private var cachedSnapshot: List<TvProgram> = emptyList()
        private var additionsSinceHeapCheck = 0
        private var effectiveCapacity = maxCapacity

        val size: Int
            get() = entries.size

        fun addBatch(incoming: List<TvProgram>) {
            for (program in incoming) {
                totalSeen++
                if (endedEvicted && program.hasEndedAt(now)) {
                    continue
                }

                val key = program.id
                val existing = entries[key]
                if (existing != null) {
                    if (metadataRichness(program) > metadataRichness(existing)) {
                        entries[key] = program
                        version++
                    }
                    continue
                }

                // Periodically check real JVM heap headroom to proactively tighten before Android OOMs
                if (++additionsSinceHeapCheck >= 2000) {
                    additionsSinceHeapCheck = 0
                    adjustCapacityForHeapPressure()
                }

                if (wasTrimmed) {
                    val chCount = channelCounts[program.channelId] ?: 0
                    if (chCount >= MAX_PER_CHANNEL_WHEN_BOUNDED && !program.isAiringAt(now) && program.rating == null) {
                        continue
                    }
                }

                if (entries.size >= effectiveCapacity) {
                    evictToMakeRoom()
                }

                // Re-check ended status in case evictToMakeRoom just enabled endedEvicted
                if (endedEvicted && program.hasEndedAt(now)) {
                    continue
                }

                entries[key] = program
                channelCounts[program.channelId] = (channelCounts[program.channelId] ?: 0) + 1
                version++
            }
        }

        fun snapshotList(): List<TvProgram> {
            if (snapshotVersion != version) {
                cachedSnapshot = ArrayList(entries.values)
                snapshotVersion = version
            }
            return cachedSnapshot
        }

        private fun adjustCapacityForHeapPressure() {
            val rt = Runtime.getRuntime()
            val maxHeap = rt.maxMemory()
            if (maxHeap <= 0L || maxHeap == Long.MAX_VALUE) return
            val usedHeap = rt.totalMemory() - rt.freeMemory()
            val ratio = usedHeap.toDouble() / maxHeap.toDouble()
            if (ratio >= 0.72 && entries.size > MIN_SAFE_CAPACITY) {
                val reduced = (entries.size * 0.75).toInt().coerceAtLeast(MIN_SAFE_CAPACITY)
                if (reduced < effectiveCapacity) {
                    effectiveCapacity = reduced
                }
                evictToMakeRoom()
            }
        }

        private fun evictToMakeRoom() {
            wasTrimmed = true
            val targetSize = (effectiveCapacity * 0.80).toInt().coerceAtLeast(1)

            // Phase 1: Drop broadcasts that have already ended earlier today
            if (!endedEvicted) {
                endedEvicted = true
                val iter = entries.entries.iterator()
                while (iter.hasNext()) {
                    val p = iter.next().value
                    if (p.hasEndedAt(now)) {
                        iter.remove()
                    }
                }
                rebuildChannelCounts()
                version++
                if (entries.size <= targetSize) return
            }

            // Phase 2: Enforce per-channel cap so all channels across A-Z stay represented
            val byChannel = HashMap<String, MutableList<TvProgram>>(channelCounts.size.coerceAtLeast(64))
            for (p in entries.values) {
                byChannel.getOrPut(p.channelId) { ArrayList(3) }.add(p)
            }

            val retained = ArrayList<TvProgram>(entries.size)
            for (list in byChannel.values) {
                if (list.size <= MAX_PER_CHANNEL_WHEN_BOUNDED) {
                    retained.addAll(list)
                } else {
                    list.sortByDescending { retentionPriority(it, now) }
                    for (i in 0 until MAX_PER_CHANNEL_WHEN_BOUNDED) {
                        retained.add(list[i])
                    }
                }
            }

            // Phase 3: If still over targetSize (e.g., 30,000+ channels), keep highest-priority highlights
            val finalKeep = if (retained.size > targetSize) {
                retained.sortByDescending { retentionPriority(it, now) }
                retained.subList(0, targetSize)
            } else {
                retained
            }

            entries.clear()
            channelCounts.clear()
            for (p in finalKeep) {
                entries[p.id] = p
                channelCounts[p.channelId] = (channelCounts[p.channelId] ?: 0) + 1
            }
            version++
        }

        private fun rebuildChannelCounts() {
            channelCounts.clear()
            for (p in entries.values) {
                channelCounts[p.channelId] = (channelCounts[p.channelId] ?: 0) + 1
            }
        }

        private fun retentionPriority(p: TvProgram, now: Instant): Int {
            var score = metadataRichness(p) * 5
            when {
                p.isAiringAt(now) -> score += 60
                !p.hasEndedAt(now) -> {
                    val minsUntil = p.minutesUntilStart(now)
                    score += when {
                        minsUntil <= 120 -> 50
                        minsUntil <= 360 -> 30
                        else -> 15
                    }
                }
                else -> score -= 100
            }
            if (p.isPremiere) score += 20
            if (p.isNew) score += 10
            p.rating?.let { score += (it * 4).toInt() }
            return score
        }

        companion object {
            private const val MAX_PER_CHANNEL_WHEN_BOUNDED = 2
            private const val MIN_SAFE_CAPACITY = 6_000
        }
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
        private const val SNAPSHOT_EMIT_INTERVAL_MS = 750L

        private val USER_AGENTS = listOf(
            "Mozilla/5.0 (Linux; Android 14; Google TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
            "TiviMate/4.7.0 (Android)"
        )

        /**
         * Computes a safe in-memory program budget based on the device's JVM max heap size so
         * massive multi-country EPG files (200 MB+ / 500k+ programmes) never cause OutOfMemoryError.
         */
        fun recommendedProgramMemoryCap(maxHeapBytes: Long = Runtime.getRuntime().maxMemory()): Int {
            val maxHeapMb = maxHeapBytes / (1024L * 1024L)
            return when {
                maxHeapMb >= 480L -> 30_000
                maxHeapMb >= 320L -> 20_000
                maxHeapMb >= 220L -> 14_000
                else -> 9_000
            }
        }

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

        internal fun metadataRichness(p: TvProgram): Int {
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
