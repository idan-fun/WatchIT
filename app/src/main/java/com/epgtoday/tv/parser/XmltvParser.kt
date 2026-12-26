package com.epgtoday.tv.parser

import com.epgtoday.tv.model.EpgChannel
import com.epgtoday.tv.model.EpgParseResult
import com.epgtoday.tv.model.TvProgram
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.BufferedInputStream
import java.io.EOFException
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
 * Streaming SAX-based XMLTV EPG parser hardened for real-world IPTV EPG providers (including
 * URL shorteners & WooCommerce download endpoints that serve GZIP/ZIP without a `.gz` extension).
 *
 * Key capabilities:
 * - Auto-detects GZIP (including nested/double-GZIP) and ZIP archives via magic bytes.
 * - Sanitizes UTF-8 BOM, leading blank lines, illegal XML 1.0 control chars, HTML entities, and bare `&`.
 * - Supports optional streaming time-window pruning (`keepWindowStart..keepWindowEnd`) so huge
 *   multi-day 100 MB+ XMLTV feeds only keep today's window in memory.
 * - Detects HTML error/challenge pages and provides a clear actionable error message.
 * - Preserves already-parsed programs if a malformed tail or truncated download fails late in the file.
 */
class XmltvParser {

    fun parse(
        inputStream: InputStream,
        sourceId: String,
        keepWindowStart: Instant? = null,
        keepWindowEnd: Instant? = null
    ): EpgParseResult {
        val decompressed = unwrapCompressedStream(inputStream)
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
            val handler = XmltvSaxHandler(sourceId, keepWindowStart, keepWindowEnd)
            try {
                parser.parse(stream, handler)
            } catch (e: SAXException) {
                // If we already parsed valid programs before a broken closing tag or truncation, keep them!
                val partial = handler.buildResult()
                if (partial.programs.isNotEmpty() || partial.channels.isNotEmpty()) {
                    return partial
                }
                throw IOException("XMLTV parse error: ${e.message ?: e::class.java.simpleName}", e)
            } catch (e: EOFException) {
                val partial = handler.buildResult()
                if (partial.programs.isNotEmpty() || partial.channels.isNotEmpty()) {
                    return partial
                }
                throw IOException("Unexpected end of EPG stream (truncated download)", e)
            }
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

    private class XmltvSaxHandler(
        private val sourceId: String,
        private val keepWindowStart: Instant?,
        private val keepWindowEnd: Instant?
    ) : DefaultHandler() {
        private val channels = LinkedHashMap<String, EpgChannel>()
        private val rawPrograms = ArrayList<RawProgram>()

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
        private val textBuffer = StringBuilder()

        override fun resolveEntity(publicId: String?, systemId: String?): InputSource {
            return InputSource(StringReader(""))
        }

        override fun startElement(
            uri: String?,
            localName: String?,
            qName: String,
            attributes: Attributes
        ) {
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
                    val start = parseXmltvTimestamp(attributes.getValue("start"))
                    val stop = parseXmltvTimestamp(attributes.getValue("stop"))
                    val channelId = attributes.getValue("channel")?.trim().orEmpty()
                    val resolvedEnd = stop ?: start?.plusSeconds(3600)

                    val outsideWindow = start == null || resolvedEnd == null ||
                        (keepWindowStart != null && !resolvedEnd.isAfter(keepWindowStart)) ||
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
            if (!skipCurrentProgramme) {
                textBuffer.append(ch, start, length)
            }
        }

        override fun endElement(uri: String?, localName: String?, qName: String) {
            val tag = qName.lowercase()

            if (inProgramme && skipCurrentProgramme) {
                if (tag == "programme") {
                    inProgramme = false
                    skipCurrentProgramme = false
                    currentProgram = null
                }
                return
            }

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
                        prog.subTitle = text
                    }
                    "desc" -> if (prog != null && text.isNotEmpty() && prog.description == null) {
                        prog.description = text
                        if (prog.descLangAttr == null && !currentLangAttr.isNullOrBlank()) {
                            prog.descLangAttr = currentLangAttr
                        }
                    }
                    "category" -> if (prog != null && text.isNotEmpty()) {
                        LocaleNormalizer.normalizeGenre(text)?.let { prog.genres.add(it) }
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
                    "director" -> if (prog != null && inCredits && text.isNotEmpty()) {
                        prog.directors.add(text)
                    }
                    "actor" -> if (prog != null && inCredits && text.isNotEmpty() && prog.actors.size < 6) {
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
                            rawPrograms.add(prog)
                        }
                        currentProgram = null
                        inProgramme = false
                        inStarRating = false
                        inParentalRating = false
                        inCredits = false
                    }
                }
            }
        }

        fun buildResult(): EpgParseResult {
            val programs = rawPrograms.map { raw ->
                val channel = channels[raw.channelId]
                val resolvedCountry = LocaleNormalizer.normalizeCountry(raw.countryRaw)
                    ?: channel?.country?.let {
                        CanonicalLocaleValue(channel.countryCode ?: "INT", it)
                    }
                    ?: LocaleNormalizer.inferCountryFromChannelId(raw.channelId)
                    ?: CanonicalLocaleValue("INT", "International")

                val resolvedLanguage = LocaleNormalizer.normalizeLanguage(raw.languageRaw)
                    ?: LocaleNormalizer.normalizeLanguage(raw.titleLangAttr)
                    ?: LocaleNormalizer.normalizeLanguage(raw.descLangAttr)
                    ?: channel?.language?.let {
                        CanonicalLocaleValue(channel.languageCode ?: "und", it)
                    }
                    ?: LocaleNormalizer.defaultLanguageForCountryCode(resolvedCountry.code)
                    ?: CanonicalLocaleValue("und", "Unknown")

                val averagedRating = raw.ratings.takeIf { it.isNotEmpty() }?.average()
                    ?.let { kotlin.math.round(it * 10.0) / 10.0 }

                TvProgram(
                    id = "${raw.channelId}_${raw.startTime.toEpochMilli()}",
                    sourceId = sourceId,
                    channelId = raw.channelId,
                    channelName = channel?.displayName ?: raw.channelId,
                    channelIconUrl = channel?.iconUrl,
                    title = raw.title.orEmpty(),
                    subTitle = raw.subTitle,
                    description = raw.description,
                    startTime = raw.startTime,
                    endTime = raw.endTime,
                    genres = raw.genres.distinct().ifEmpty { listOf("General") },
                    language = resolvedLanguage.displayName,
                    languageCode = resolvedLanguage.code,
                    country = resolvedCountry.displayName,
                    countryCode = resolvedCountry.code,
                    rating = averagedRating,
                    parentalRating = raw.parentalRating,
                    posterUrl = raw.posterUrl ?: channel?.iconUrl,
                    releaseYear = raw.releaseYear,
                    episodeNum = raw.episodeNum,
                    directors = raw.directors.distinct(),
                    actors = raw.actors.distinct(),
                    isPremiere = raw.isPremiere,
                    isNew = raw.isNew
                )
            }
            return EpgParseResult(
                channels = channels.values.toList(),
                programs = programs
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
        private val FORMAT_WITH_OFFSET = DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z")
        private val FORMAT_COMPACT_OFFSET = DateTimeFormatter.ofPattern("yyyyMMddHHmmssZ")
        private val FORMAT_NO_SECONDS_OFFSET = DateTimeFormatter.ofPattern("yyyyMMddHHmm Z")
        private val FORMAT_NO_OFFSET = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
        private val FORMAT_SHORT_NO_OFFSET = DateTimeFormatter.ofPattern("yyyyMMddHHmm")

        fun parseXmltvTimestamp(raw: String?): Instant? {
            if (raw.isNullOrBlank()) return null
            val trimmed = raw.trim()
                .replace(Regex("\\s+"), " ")
                .replace(Regex("(?i)\\s*UTC$"), " +0000")
                .replace(Regex("(?i)\\s*GMT$"), " +0000")
                .replace(Regex("(?i)\\s*Z$"), " +0000")

            // Fast ISO-8601 fallback (e.g. "2026-12-26T20:30:00Z" or "+02:00")
            if ('-' in raw && ('T' in raw || 't' in raw)) {
                try {
                    return OffsetDateTime.parse(raw.trim()).toInstant()
                } catch (_: Exception) {
                }
            }

            val normalized = trimmed.replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2")

            val offsetFormatters = listOf(FORMAT_WITH_OFFSET, FORMAT_COMPACT_OFFSET, FORMAT_NO_SECONDS_OFFSET)
            for (fmt in offsetFormatters) {
                try {
                    return ZonedDateTime.parse(normalized, fmt).toInstant()
                } catch (_: Exception) {
                }
            }

            val localFormatters = listOf(FORMAT_NO_OFFSET, FORMAT_SHORT_NO_OFFSET)
            for (fmt in localFormatters) {
                try {
                    return LocalDateTime.parse(normalized, fmt).toInstant(ZoneOffset.UTC)
                } catch (_: Exception) {
                }
            }
            return null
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
