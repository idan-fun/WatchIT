package com.epgtoday.tv.parser

import com.epgtoday.tv.model.EpgChannel
import com.epgtoday.tv.model.EpgParseResult
import com.epgtoday.tv.model.TvProgram
import kotlinx.coroutines.CancellationException
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory

/**
 * Incremental update emitted continuously while [XmltvParser.parse] streams through a feed.
 */
data class XmltvStreamUpdate(
    val channelsCount: Int,
    val programsInWindowCount: Int,
    val programsScannedCount: Int,
    val newPrograms: List<TvProgram>,
    val bytesRead: Long,
    val totalBytes: Long?
)

/**
 * Streaming SAX-based XMLTV EPG parser hardened for massive real-world IPTV EPG providers
 * (including 250 MB+ multi-country feeds with 30,000+ channels & 500,000+ programmes, as well
 * as URL shorteners & WooCommerce download endpoints that serve GZIP/ZIP without a `.gz` extension).
 *
 * Key capabilities:
 * - Auto-detects GZIP (including nested/double-GZIP) and ZIP archives via magic bytes.
 * - Sanitizes UTF-8 BOM, leading blank lines, illegal XML 1.0 control chars, HTML entities, and bare `&`.
 * - Fast zero-regex timestamp parsing & streaming time-window pruning (`keepWindowStart..keepWindowEnd`).
 * - True constant-memory streaming mode: when [onStreamUpdate] is provided and [retainInResult] is false,
 *   parsed batches are handed off immediately without accumulating a duplicate full copy in memory.
 * - Optional automatic drop of already-ended broadcasts once a huge feed crosses [autoDropEndedAfterCount],
 *   preventing ended broadcasts from consuming mobile/TV RAM.
 * - Supports cooperative cancellation via [isCancelled] for instant abort on huge streams.
 * - Detects HTML error/challenge pages and preserves already-parsed programs on late truncation.
 */
class XmltvParser {

    fun parse(
        inputStream: InputStream,
        sourceId: String,
        keepWindowStart: Instant? = null,
        keepWindowEnd: Instant? = null,
        totalBytes: Long? = null,
        isCancelled: () -> Boolean = { false },
        retainInResult: Boolean = true,
        autoDropEndedBefore: Instant? = null,
        autoDropEndedAfterCount: Int = Int.MAX_VALUE,
        onStreamUpdate: ((XmltvStreamUpdate) -> Unit)? = null
    ): EpgParseResult {
        val countingRaw = CountingInputStream(inputStream)
        val decompressed = unwrapCompressedStream(countingRaw)
        val buffered = BufferedInputStream(decompressed, 64 * 1024)

        // Inspect header bytes before parsing to catch HTML pages or non-XML responses clearly
        detectNonXmlPayload(buffered)?.let { errorMsg ->
            buffered.close()
            throw IOException(errorMsg)
        }

        val sanitized = SanitizingXmlInputStream(buffered)
        return sanitized.use { stream ->
            val factory = SAXParserFactory.newInstance().apply {
                isNamespaceAware = false
                isValidating = false
                setFeatureSafely("http://xml.org/sax/features/external-general-entities", false)
                setFeatureSafely("http://xml.org/sax/features/external-parameter-entities", false)
                setFeatureSafely("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            }
            val parser = factory.newSAXParser()
            val handler = XmltvSaxHandler(
                sourceId = sourceId,
                keepWindowStart = keepWindowStart,
                keepWindowEnd = keepWindowEnd,
                bytesReadProvider = { countingRaw.bytesRead },
                totalBytes = totalBytes,
                isCancelled = isCancelled,
                retainInResult = retainInResult,
                autoDropEndedBefore = autoDropEndedBefore,
                autoDropEndedAfterCount = autoDropEndedAfterCount,
                onStreamUpdate = onStreamUpdate
            )
            try {
                parser.parse(stream, handler)
            } catch (_: ParseCancelledException) {
                throw CancellationException("EPG parse cancelled")
            } catch (e: SAXException) {
                if (e.exception is ParseCancelledException) {
                    throw CancellationException("EPG parse cancelled")
                }
                // If we already parsed valid programs before a broken closing tag or truncation, keep them!
                handler.flushPendingBatch()
                val partial = handler.buildResult()
                if (partial.totalProgramsInWindow > 0 || partial.totalChannelCount > 0) {
                    return partial
                }
                throw IOException("XMLTV parse error: ${e.message ?: e::class.java.simpleName}", e)
            } catch (e: EOFException) {
                handler.flushPendingBatch()
                val partial = handler.buildResult()
                if (partial.totalProgramsInWindow > 0 || partial.totalChannelCount > 0) {
                    return partial
                }
                throw IOException("Unexpected end of EPG stream (truncated download)", e)
            }
            handler.flushPendingBatch()
            handler.buildResult()
        }
    }

    /**
     * Transparently unwraps GZIP (up to 2 nested layers, e.g. `.xml.gz` served over gzip transport)
     * and ZIP archives (extracting the first XML entry inside the archive).
     */
    private fun unwrapCompressedStream(raw: InputStream): InputStream {
        var current: InputStream = BufferedInputStream(raw, 64 * 1024)
        repeat(2) {
            val buffered = if (current is BufferedInputStream) current else BufferedInputStream(current, 64 * 1024)
            buffered.mark(8)
            val header = ByteArray(6)
            val readCount = readFullyUpTo(buffered, header)
            buffered.reset()

            if (readCount >= 2 && (header[0].toInt() and 0xFF) == 0x1F && (header[1].toInt() and 0xFF) == 0x8B) {
                current = GZIPInputStream(buffered, 64 * 1024)
            } else if (
                readCount >= 4 &&
                (header[0].toInt() and 0xFF) == 0x50 &&
                (header[1].toInt() and 0xFF) == 0x4B &&
                (header[2].toInt() and 0xFF) == 0x03 &&
                (header[3].toInt() and 0xFF) == 0x04
            ) {
                current = extractXmlFromZip(buffered)
            } else if (
                readCount >= 6 &&
                (header[0].toInt() and 0xFF) == 0xFD &&
                header[1].toInt() == 0x37 &&
                header[2].toInt() == 0x7A &&
                header[3].toInt() == 0x58 &&
                header[4].toInt() == 0x5A &&
                header[5].toInt() == 0x00
            ) {
                buffered.close()
                throw IOException("XZ-compressed (.xz) EPG feeds are not supported; please use .xml, .xml.gz, or .zip")
            } else {
                return buffered
            }
        }
        return current
    }

    private fun extractXmlFromZip(zipBytes: InputStream): InputStream {
        val zis = ZipInputStream(zipBytes)
        var entry = zis.nextEntry
        while (entry != null) {
            if (!entry.isDirectory && (entry.name.endsWith(".xml", ignoreCase = true) || entry.name.endsWith(".gz", ignoreCase = true))) {
                return zis
            }
            entry = zis.nextEntry
        }
        zis.close()
        throw IOException("ZIP archive does not contain an XMLTV (.xml) file")
    }

    private fun detectNonXmlPayload(stream: BufferedInputStream): String? {
        stream.mark(512)
        val probe = ByteArray(512)
        val n = readFullyUpTo(stream, probe)
        stream.reset()
        if (n <= 0) return "Empty EPG response"

        val startIndex = if (
            n >= 3 &&
            (probe[0].toInt() and 0xFF) == 0xEF &&
            (probe[1].toInt() and 0xFF) == 0xBB &&
            (probe[2].toInt() and 0xFF) == 0xBF
        ) 3 else 0

        val snippet = String(probe, startIndex, n - startIndex, Charsets.UTF_8).trimStart()
        val lower = snippet.lowercase()
        return when {
            lower.startsWith("<!doctype html") || lower.startsWith("<html") || lower.contains("<head>") ->
                "URL returned an HTML webpage instead of XMLTV (link may be expired, require login, or be blocked by bot protection)"
            lower.startsWith("#extm3u") ->
                "URL is an M3U channel playlist (#EXTM3U), not an XMLTV EPG guide"
            lower.startsWith("{") || lower.startsWith("[") ->
                "URL returned JSON instead of XMLTV EPG data"
            else -> null
        }
    }

    private fun readFullyUpTo(stream: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val r = stream.read(buffer, total, buffer.size - total)
            if (r == -1) break
            total += r
        }
        return total
    }

    private fun SAXParserFactory.setFeatureSafely(name: String, value: Boolean) {
        try {
            setFeature(name, value)
        } catch (_: Exception) {
            // Some XML parser implementations do not support every Apache Xerces feature flag.
        }
    }

    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        @Volatile
        var bytesRead: Long = 0L
            private set

        override fun read(): Int {
            val b = super.read()
            if (b != -1) bytesRead++
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) bytesRead += n
            return n
        }
    }

    private class ParseCancelledException : RuntimeException()

    private class XmltvSaxHandler(
        private val sourceId: String,
        private val keepWindowStart: Instant?,
        private val keepWindowEnd: Instant?,
        private val bytesReadProvider: () -> Long,
        private val totalBytes: Long?,
        private val isCancelled: () -> Boolean,
        private val retainInResult: Boolean,
        private val autoDropEndedBefore: Instant?,
        private val autoDropEndedAfterCount: Int,
        private val onStreamUpdate: ((XmltvStreamUpdate) -> Unit)?
    ) : DefaultHandler() {
        private val channels = LinkedHashMap<String, EpgChannel>(1024)
        private val materializedPrograms = if (retainInResult) ArrayList<TvProgram>() else null
        private var pendingBatch = ArrayList<TvProgram>(160)

        private var programsInWindowCount = 0
        private var programsScannedCount = 0
        private var elementCounter = 0
        private var hasEmittedFirstPrograms = false
        private var lastEmitTimeMs = System.currentTimeMillis()

        // Reuse singleton lists for common genres to reduce object churn across 50k+ programmes
        private val singleGenreCache = HashMap<String, List<String>>(64)

        private var inChannel = false
        private var currentChannelId = ""
        private var currentChannelName: String? = null
        private var currentChannelIcon: String? = null
        private var currentChannelLang: String? = null

        private var inProgramme = false
        private var skipCurrentProgramme = false
        private var inStarRating = false
        private var inParentalRating = false
        private var inCredits = false
        private var currentProgram: RawProgram? = null
        private var currentLangAttr: String? = null
        private val textBuffer = StringBuilder(256)

        override fun resolveEntity(publicId: String?, systemId: String?): InputSource {
            return InputSource(StringReader(""))
        }

        override fun startElement(
            uri: String?,
            localName: String?,
            qName: String,
            attributes: Attributes
        ) {
            // Fast cooperative cancellation check every 256 elements
            if ((++elementCounter and 0xFF) == 0 && isCancelled()) {
                throw ParseCancelledException()
            }

            // Fast-path: completely ignore nested tags inside out-of-window programmes
            if (inProgramme && skipCurrentProgramme) return

            textBuffer.setLength(0)
            val tag = qName.lowercase()
            currentLangAttr = attributes.getValue("lang")

            when (tag) {
                "channel" -> {
                    inChannel = true
                    currentChannelId = attributes.getValue("id")?.trim().orEmpty()
                    currentChannelName = null
                    currentChannelIcon = null
                    currentChannelLang = null
                }

                "programme" -> {
                    inProgramme = true
                    skipCurrentProgramme = false
                    programsScannedCount++
                    val start = parseXmltvTimestamp(attributes.getValue("start"))
                    val stop = parseXmltvTimestamp(attributes.getValue("stop"))
                    val channelId = attributes.getValue("channel")?.trim().orEmpty()
                    val resolvedEnd = stop ?: start?.plusSeconds(3600)

                    val effectiveStart = if (
                        autoDropEndedBefore != null &&
                        programsInWindowCount >= autoDropEndedAfterCount &&
                        (keepWindowStart == null || autoDropEndedBefore.isAfter(keepWindowStart))
                    ) {
                        autoDropEndedBefore
                    } else {
                        keepWindowStart
                    }

                    val outsideWindow = start == null || resolvedEnd == null ||
                        (effectiveStart != null && !resolvedEnd.isAfter(effectiveStart)) ||
                        (keepWindowEnd != null && !start.isBefore(keepWindowEnd))

                    if (outsideWindow || channelId.isEmpty()) {
                        skipCurrentProgramme = true
                        currentProgram = null
                    } else {
                        currentProgram = RawProgram(
                            channelId = channelId,
                            startTime = start!!,
                            endTime = resolvedEnd!!
                        )
                    }
                }

                "icon" -> {
                    val src = attributes.getValue("src")?.trim()?.takeIf { it.isNotEmpty() }
                    if (src != null) {
                        if (inChannel && currentChannelIcon == null) {
                            currentChannelIcon = src
                        } else if (inProgramme && !skipCurrentProgramme && currentProgram?.posterUrl == null) {
                            currentProgram?.posterUrl = src
                        }
                    }
                }

                "star-rating" -> if (inProgramme && !skipCurrentProgramme) inStarRating = true
                "rating" -> if (inProgramme && !skipCurrentProgramme) inParentalRating = true
                "credits" -> if (inProgramme && !skipCurrentProgramme) inCredits = true
                "premiere" -> if (inProgramme && !skipCurrentProgramme) currentProgram?.isPremiere = true
                "new" -> if (inProgramme && !skipCurrentProgramme) currentProgram?.isNew = true
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (!skipCurrentProgramme && textBuffer.length < MAX_TEXT_BUFFER_CHARS) {
                val allowed = minOf(length, MAX_TEXT_BUFFER_CHARS - textBuffer.length)
                if (allowed > 0) {
                    textBuffer.append(ch, start, allowed)
                }
            }
        }

        override fun endElement(uri: String?, localName: String?, qName: String) {
            if (inProgramme && skipCurrentProgramme) {
                if (qName.equals("programme", ignoreCase = true)) {
                    inProgramme = false
                    skipCurrentProgramme = false
                    currentProgram = null
                    maybeEmitProgress(force = false)
                }
                return
            }

            val tag = qName.lowercase()
            val text = textBuffer.toString().trim()

            if (inChannel) {
                when (tag) {
                    "display-name" -> {
                        if (text.isNotEmpty() && currentChannelName == null) {
                            currentChannelName = text
                            if (!currentLangAttr.isNullOrBlank()) {
                                currentChannelLang = currentLangAttr
                            }
                        }
                    }
                    "channel" -> {
                        if (currentChannelId.isNotEmpty()) {
                            val inferredCountry = LocaleNormalizer.inferCountryFromChannelId(currentChannelId)
                            val normalizedLang = LocaleNormalizer.normalizeLanguage(currentChannelLang)
                                ?: LocaleNormalizer.defaultLanguageForCountryCode(inferredCountry?.code)
                            channels[currentChannelId] = EpgChannel(
                                id = currentChannelId,
                                displayName = currentChannelName ?: currentChannelId,
                                iconUrl = currentChannelIcon,
                                language = normalizedLang?.displayName,
                                languageCode = normalizedLang?.code,
                                country = inferredCountry?.displayName,
                                countryCode = inferredCountry?.code,
                                sourceId = sourceId
                            )
                            maybeEmitProgress(force = false)
                        }
                        inChannel = false
                    }
                }
                return
            }

            if (inProgramme) {
                val prog = currentProgram
                when (tag) {
                    "title" -> if (prog != null && text.isNotEmpty() && prog.title == null) {
                        prog.title = text
                        if (prog.titleLangAttr == null && !currentLangAttr.isNullOrBlank()) {
                            prog.titleLangAttr = currentLangAttr
                        }
                    }
                    "sub-title" -> if (prog != null && text.isNotEmpty() && prog.subTitle == null) {
                        prog.subTitle = if (text.length > MAX_SUBTITLE_CHARS) text.take(MAX_SUBTITLE_CHARS - 1) + "…" else text
                    }
                    "desc" -> if (prog != null && text.isNotEmpty() && prog.description == null) {
                        prog.description = if (text.length > MAX_DESC_CHARS) text.take(MAX_DESC_CHARS - 1) + "…" else text
                        if (prog.descLangAttr == null && !currentLangAttr.isNullOrBlank()) {
                            prog.descLangAttr = currentLangAttr
                        }
                    }
                    "category" -> if (prog != null && text.isNotEmpty()) {
                        LocaleNormalizer.normalizeGenre(text)?.let { genre ->
                            if (prog.genres.size < 4 && genre !in prog.genres) {
                                prog.genres.add(genre)
                            }
                        }
                    }
                    "country" -> if (prog != null && text.isNotEmpty() && prog.countryRaw == null) {
                        prog.countryRaw = text
                    }
                    "language", "orig-language" -> if (prog != null && text.isNotEmpty() && prog.languageRaw == null) {
                        prog.languageRaw = text
                    }
                    "date" -> if (prog != null && text.length >= 4 && prog.releaseYear == null) {
                        prog.releaseYear = text.take(4).toIntOrNull()
                    }
                    "episode-num" -> if (prog != null && text.isNotEmpty() && prog.episodeNum == null) {
                        prog.episodeNum = text
                    }
                    "director" -> if (prog != null && inCredits && text.isNotEmpty() && prog.directors.size < 3) {
                        prog.directors.add(text)
                    }
                    "actor" -> if (prog != null && inCredits && text.isNotEmpty() && prog.actors.size < 5) {
                        prog.actors.add(text)
                    }
                    "value" -> if (prog != null && text.isNotEmpty()) {
                        if (inStarRating) {
                            parseStarRating(text)?.let { prog.ratings.add(it) }
                        } else if (inParentalRating && prog.parentalRating == null) {
                            prog.parentalRating = text
                        }
                    }
                    "star-rating" -> inStarRating = false
                    "rating" -> inParentalRating = false
                    "credits" -> inCredits = false
                    "programme" -> {
                        if (prog != null && !prog.title.isNullOrBlank() && prog.endTime.isAfter(prog.startTime)) {
                            val materialized = materializeProgram(prog)
                            programsInWindowCount++
                            materializedPrograms?.add(materialized)
                            if (onStreamUpdate != null) {
                                pendingBatch.add(materialized)
                            }
                        }
                        currentProgram = null
                        inProgramme = false
                        inStarRating = false
                        inParentalRating = false
                        inCredits = false
                        maybeEmitProgress(force = false)
                    }
                }
            }
        }

        private fun maybeEmitProgress(force: Boolean) {
            val callback = onStreamUpdate ?: return
            val nowMs = System.currentTimeMillis()
            val batchSize = pendingBatch.size
            val hitFirstBatchThreshold = !hasEmittedFirstPrograms && batchSize >= FIRST_BATCH_SIZE
            val hitSteadyBatchThreshold = batchSize >= STREAM_BATCH_SIZE
            val hitTimeThreshold = (nowMs - lastEmitTimeMs) >= PROGRESS_INTERVAL_MS

            if (force || hitFirstBatchThreshold || hitSteadyBatchThreshold || hitTimeThreshold) {
                val batchToEmit = if (batchSize > 0) {
                    hasEmittedFirstPrograms = true
                    val out = pendingBatch
                    pendingBatch = ArrayList(STREAM_BATCH_SIZE)
                    out
                } else {
                    emptyList()
                }
                lastEmitTimeMs = nowMs
                callback(
                    XmltvStreamUpdate(
                        channelsCount = channels.size,
                        programsInWindowCount = programsInWindowCount,
                        programsScannedCount = programsScannedCount,
                        newPrograms = batchToEmit,
                        bytesRead = bytesReadProvider(),
                        totalBytes = totalBytes
                    )
                )
            }
        }

        fun flushPendingBatch() {
            if (onStreamUpdate == null) return
            if (pendingBatch.isNotEmpty() || channels.isNotEmpty() || programsScannedCount > 0) {
                maybeEmitProgress(force = true)
            }
        }

        private fun internGenres(rawGenres: List<String>): List<String> = when (rawGenres.size) {
            0 -> DEFAULT_GENRE_LIST
            1 -> singleGenreCache.getOrPut(rawGenres[0]) { listOf(rawGenres[0]) }
            else -> rawGenres.toList()
        }

        private fun materializeProgram(raw: RawProgram): TvProgram {
            val channel = channels[raw.channelId]
            val sharedChannelId = channel?.id ?: raw.channelId
            val resolvedCountry = LocaleNormalizer.normalizeCountry(raw.countryRaw)
                ?: channel?.country?.let {
                    CanonicalLocaleValue(channel.countryCode ?: "INT", it)
                }
                ?: LocaleNormalizer.inferCountryFromChannelId(sharedChannelId)
                ?: DEFAULT_COUNTRY

            val resolvedLanguage = LocaleNormalizer.normalizeLanguage(raw.languageRaw)
                ?: LocaleNormalizer.normalizeLanguage(raw.titleLangAttr)
                ?: LocaleNormalizer.normalizeLanguage(raw.descLangAttr)
                ?: channel?.language?.let {
                    CanonicalLocaleValue(channel.languageCode ?: "und", it)
                }
                ?: LocaleNormalizer.defaultLanguageForCountryCode(resolvedCountry.code)
                ?: DEFAULT_LANGUAGE

            val averagedRating = raw.ratings.takeIf { it.isNotEmpty() }?.average()
                ?.let { kotlin.math.round(it * 10.0) / 10.0 }

            var inlineImdb: Double? = null
            var inlineRt: Int? = null
            if (averagedRating == null) {
                val combinedText = raw.description ?: raw.subTitle
                if (!combinedText.isNullOrBlank()) {
                    inlineImdb = extractInlineImdbRating(combinedText)
                    inlineRt = extractInlineRottenTomatoesScore(combinedText)
                }
            }

            val finalRating = averagedRating ?: TvProgram.combineExternalRating(inlineImdb, inlineRt)
            val finalSource = when {
                averagedRating != null -> "EPG"
                else -> TvProgram.formatRatingSource(inlineImdb, inlineRt)
            }

            val title = raw.title.orEmpty()
            val titleHash = title.trim().lowercase().hashCode().toUInt().toString(16)

            return TvProgram(
                id = "${sharedChannelId.lowercase()}_${raw.startTime.toEpochMilli()}_$titleHash",
                sourceId = sourceId,
                channelId = sharedChannelId,
                channelName = channel?.displayName ?: sharedChannelId,
                channelIconUrl = channel?.iconUrl,
                title = title,
                subTitle = raw.subTitle,
                description = raw.description,
                startTime = raw.startTime,
                endTime = raw.endTime,
                genres = internGenres(raw.genres),
                language = resolvedLanguage.displayName,
                languageCode = resolvedLanguage.code,
                country = resolvedCountry.displayName,
                countryCode = resolvedCountry.code,
                rating = finalRating,
                imdbRating = inlineImdb,
                rottenTomatoesScore = inlineRt,
                ratingSource = finalSource,
                parentalRating = raw.parentalRating,
                posterUrl = raw.posterUrl ?: channel?.iconUrl,
                releaseYear = raw.releaseYear,
                episodeNum = raw.episodeNum,
                directors = if (raw.directors.isEmpty()) emptyList() else raw.directors.distinct(),
                actors = if (raw.actors.isEmpty()) emptyList() else raw.actors.distinct(),
                isPremiere = raw.isPremiere,
                isNew = raw.isNew
            )
        }

        fun buildResult(): EpgParseResult {
            return EpgParseResult(
                channels = if (retainInResult) channels.values.toList() else emptyList(),
                programs = materializedPrograms ?: emptyList(),
                totalChannelCount = channels.size,
                totalProgramsInWindow = programsInWindowCount,
                totalProgramsScanned = programsScannedCount
            )
        }
    }

    private class RawProgram(
        val channelId: String,
        val startTime: Instant,
        val endTime: Instant
    ) {
        var title: String? = null
        var titleLangAttr: String? = null
        var subTitle: String? = null
        var description: String? = null
        var descLangAttr: String? = null
        val genres: MutableList<String> = mutableListOf()
        var countryRaw: String? = null
        var languageRaw: String? = null
        var posterUrl: String? = null
        var releaseYear: Int? = null
        var episodeNum: String? = null
        var parentalRating: String? = null
        val ratings: MutableList<Double> = mutableListOf()
        val directors: MutableList<String> = mutableListOf()
        val actors: MutableList<String> = mutableListOf()
        var isPremiere: Boolean = false
        var isNew: Boolean = false
    }

    companion object {
        private const val FIRST_BATCH_SIZE = 20
        private const val STREAM_BATCH_SIZE = 150
        private const val PROGRESS_INTERVAL_MS = 350L
        private const val MAX_DESC_CHARS = 360
        private const val MAX_SUBTITLE_CHARS = 140
        private const val MAX_TEXT_BUFFER_CHARS = 1024

        private val DEFAULT_GENRE_LIST = listOf("General")
        private val DEFAULT_COUNTRY = CanonicalLocaleValue("INT", "International")
        private val DEFAULT_LANGUAGE = CanonicalLocaleValue("und", "Unknown")

        private val REGEX_MULTI_SPACE = Regex("\\s+")
        private val REGEX_TRAILING_UTC = Regex("(?i)\\s*UTC$")
        private val REGEX_TRAILING_GMT = Regex("(?i)\\s*GMT$")
        private val REGEX_TRAILING_Z = Regex("(?i)\\s*Z$")
        private val REGEX_COLON_OFFSET = Regex("([+-]\\d{2}):(\\d{2})$")

        private val FORMAT_WITH_OFFSET = DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z")
        private val FORMAT_COMPACT_OFFSET = DateTimeFormatter.ofPattern("yyyyMMddHHmmssZ")
        private val FORMAT_NO_SECONDS_OFFSET = DateTimeFormatter.ofPattern("yyyyMMddHHmm Z")
        private val FORMAT_NO_OFFSET = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
        private val FORMAT_SHORT_NO_OFFSET = DateTimeFormatter.ofPattern("yyyyMMddHHmm")

        /**
         * Ultra-fast zero-regex XMLTV timestamp parser with fallback for ISO-8601 & exotic formats.
         * Standard XMLTV timestamps (`YYYYMMDDHHmmss [+-]HHMM`, `YYYYMMDDHHmmss`, `YYYYMMDDHHmm`, etc.)
         * are parsed directly from ASCII digits with no Regex compilation or thrown exceptions.
         */
        fun parseXmltvTimestamp(raw: String?): Instant? {
            if (raw.isNullOrBlank()) return null

            // Fast ASCII path for standard XMLTV format: YYYYMMDDHHmm[ss][ [+-]HH[:]MM | Z | UTC | GMT]
            fastParseStandardXmltv(raw)?.let { return it }

            // ISO-8601 fallback (e.g. "2026-12-26T20:30:00Z" or "+02:00")
            if ('-' in raw && ('T' in raw || 't' in raw)) {
                try {
                    return OffsetDateTime.parse(raw.trim()).toInstant()
                } catch (_: Exception) {
                }
            }

            val trimmed = raw.trim()
                .replace(REGEX_MULTI_SPACE, " ")
                .replace(REGEX_TRAILING_UTC, " +0000")
                .replace(REGEX_TRAILING_GMT, " +0000")
                .replace(REGEX_TRAILING_Z, " +0000")

            val normalized = trimmed.replace(REGEX_COLON_OFFSET, "$1$2")

            val offsetFormatters = arrayOf(FORMAT_WITH_OFFSET, FORMAT_COMPACT_OFFSET, FORMAT_NO_SECONDS_OFFSET)
            for (fmt in offsetFormatters) {
                try {
                    return ZonedDateTime.parse(normalized, fmt).toInstant()
                } catch (_: Exception) {
                }
            }

            val localFormatters = arrayOf(FORMAT_NO_OFFSET, FORMAT_SHORT_NO_OFFSET)
            for (fmt in localFormatters) {
                try {
                    return LocalDateTime.parse(normalized, fmt).toInstant(ZoneOffset.UTC)
                } catch (_: Exception) {
                }
            }
            return null
        }

        private fun fastParseStandardXmltv(raw: String): Instant? {
            var start = 0
            var end = raw.length
            while (start < end && raw[start] <= ' ') start++
            while (end > start && raw[end - 1] <= ' ') end--
            val len = end - start
            if (len < 12) return null

            val year = parseDigits(raw, start, 4)
            val month = parseDigits(raw, start + 4, 2)
            val day = parseDigits(raw, start + 6, 2)
            val hour = parseDigits(raw, start + 8, 2)
            val minute = parseDigits(raw, start + 10, 2)
            if (year < 1970 || month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59) {
                return null
            }

            var pos = start + 12
            val second: Int
            if (pos + 2 <= end && raw[pos] in '0'..'9' && raw[pos + 1] in '0'..'9') {
                second = (raw[pos] - '0') * 10 + (raw[pos + 1] - '0')
                if (second !in 0..59) return null
                pos += 2
            } else {
                second = 0
            }

            // Skip optional spaces between date/time and timezone offset
            while (pos < end && raw[pos] <= ' ') pos++

            val offsetSeconds: Int = if (pos >= end) {
                0
            } else {
                val c = raw[pos]
                when {
                    c == '+' || c == '-' -> {
                        val sign = if (c == '+') 1 else -1
                        pos++
                        val offHours = parseDigits(raw, pos, 2)
                        if (offHours !in 0..18) return null
                        pos += 2
                        if (pos < end && raw[pos] == ':') pos++
                        val offMins = if (pos + 2 <= end) {
                            val m = parseDigits(raw, pos, 2)
                            if (m !in 0..59) return null
                            pos += 2
                            m
                        } else {
                            0
                        }
                        if (pos != end) return null
                        sign * (offHours * 3600 + offMins * 60)
                    }
                    (c == 'Z' || c == 'z') && pos + 1 == end -> 0
                    (end - pos == 3) && (
                        raw.regionMatches(pos, "UTC", 0, 3, ignoreCase = true) ||
                            raw.regionMatches(pos, "GMT", 0, 3, ignoreCase = true)
                        ) -> 0
                    else -> return null
                }
            }

            return try {
                LocalDateTime.of(year, month, day, hour, minute, second)
                    .toInstant(ZoneOffset.ofTotalSeconds(offsetSeconds))
            } catch (_: Exception) {
                null
            }
        }

        private fun parseDigits(s: String, offset: Int, count: Int): Int {
            if (offset + count > s.length) return -1
            var acc = 0
            for (i in 0 until count) {
                val d = s[offset + i] - '0'
                if (d !in 0..9) return -1
                acc = acc * 10 + d
            }
            return acc
        }

        private val REGEX_INLINE_IMDB = Regex("(?i)\\bIMDb\\s*[:\\-]?\\s*(\\d{1,2}(?:[.,]\\d)?)(?:\\s*/\\s*10)?")
        private val REGEX_INLINE_RT = Regex("(?i)\\b(?:Rotten\\s*Tomatoes|Tomatometer|RT)\\s*[:\\-]?\\s*(\\d{1,3})\\s*%")

        fun extractInlineImdbRating(text: String?): Double? {
            if (text.isNullOrBlank() || !text.contains("imdb", ignoreCase = true)) return null
            val match = REGEX_INLINE_IMDB.find(text) ?: return null
            val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
            return value.takeIf { it in 0.5..10.0 }?.let { kotlin.math.round(it * 10.0) / 10.0 }
        }

        fun extractInlineRottenTomatoesScore(text: String?): Int? {
            if (text.isNullOrBlank() || '%' !in text) return null
            val match = REGEX_INLINE_RT.find(text) ?: return null
            val value = match.groupValues[1].toIntOrNull() ?: return null
            return value.takeIf { it in 1..100 }
        }

        fun parseStarRating(raw: String?): Double? {
            if (raw.isNullOrBlank()) return null
            val cleaned = raw.trim().replace(',', '.')
            return if ('/' in cleaned) {
                val parts = cleaned.split('/')
                if (parts.size != 2) return null
                val num = parts[0].trim().toDoubleOrNull() ?: return null
                val den = parts[1].trim().toDoubleOrNull() ?: return null
                if (den <= 0.0 || num < 0.0) return null
                ((num / den) * 10.0).coerceIn(0.0, 10.0)
            } else {
                val value = cleaned.toDoubleOrNull() ?: return null
                when {
                    value < 0.0 -> null
                    value <= 5.0 -> (value * 2.0).coerceIn(0.0, 10.0)
                    value <= 10.0 -> value
                    value <= 100.0 -> (value / 10.0).coerceIn(0.0, 10.0)
                    else -> null
                }
            }
        }
    }
}
