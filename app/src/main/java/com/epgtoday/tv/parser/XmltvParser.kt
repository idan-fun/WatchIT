package com.epgtoday.tv.parser

import com.epgtoday.tv.model.EpgChannel
import com.epgtoday.tv.model.EpgParseResult
import com.epgtoday.tv.model.TvProgram
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.StringReader
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPInputStream
import javax.xml.parsers.SAXParserFactory

/**
 * Streaming SAX-based XMLTV EPG parser supporting plain XML and GZIP-compressed (.xml.gz) streams.
 *
 * Uses SAX rather than DOM so large multi-megabyte EPG feeds parse cleanly on Android TV devices
 * with minimal heap overhead, and works identically on Android runtime and JVM unit tests.
 */
class XmltvParser {

    fun parse(inputStream: InputStream, sourceId: String): EpgParseResult {
        val buffered = BufferedInputStream(inputStream)
        val xmlStream = unwrapGzipIfNeeded(buffered)
        return xmlStream.use { stream ->
            val factory = SAXParserFactory.newInstance().apply {
                isNamespaceAware = false
                isValidating = false
                // Disable external entity / DTD resolution while still permitting <!DOCTYPE tv SYSTEM "xmltv.dtd">
                setFeatureSafely("http://xml.org/sax/features/external-general-entities", false)
                setFeatureSafely("http://xml.org/sax/features/external-parameter-entities", false)
                setFeatureSafely("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            }
            val parser = factory.newSAXParser()
            val handler = XmltvSaxHandler(sourceId)
            parser.parse(stream, handler)
            handler.buildResult()
        }
    }

    private fun unwrapGzipIfNeeded(stream: BufferedInputStream): InputStream {
        stream.mark(2)
        val b0 = stream.read()
        val b1 = stream.read()
        stream.reset()
        return if (b0 == 0x1F && b1 == 0x8B) {
            GZIPInputStream(stream)
        } else {
            stream
        }
    }

    private fun SAXParserFactory.setFeatureSafely(name: String, value: Boolean) {
        try {
            setFeature(name, value)
        } catch (_: Exception) {
            // Some XML parser implementations do not support every Apache Xerces feature flag.
        }
    }

    private class XmltvSaxHandler(private val sourceId: String) : DefaultHandler() {
        private val channels = LinkedHashMap<String, EpgChannel>()
        private val rawPrograms = ArrayList<RawProgram>()

        // Channel builder state
        private var inChannel = false
        private var currentChannelId = ""
        private var currentChannelName: String? = null
        private var currentChannelIcon: String? = null
        private var currentChannelLang: String? = null

        // Programme builder state
        private var inProgramme = false
        private var inStarRating = false
        private var inParentalRating = false
        private var inCredits = false
        private var currentProgram: RawProgram? = null
        private var currentLangAttr: String? = null
        private val textBuffer = StringBuilder()

        override fun resolveEntity(publicId: String?, systemId: String?): InputSource {
            // Prevent any network fetch for xmltv.dtd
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
                    val start = parseXmltvTimestamp(attributes.getValue("start"))
                    val stop = parseXmltvTimestamp(attributes.getValue("stop"))
                    val channelId = attributes.getValue("channel")?.trim().orEmpty()
                    currentProgram = if (start != null && channelId.isNotEmpty()) {
                        RawProgram(
                            channelId = channelId,
                            startTime = start,
                            endTime = stop ?: start.plusSeconds(3600)
                        )
                    } else {
                        null
                    }
                }

                "icon" -> {
                    val src = attributes.getValue("src")?.trim()?.takeIf { it.isNotEmpty() }
                    if (src != null) {
                        if (inChannel && currentChannelIcon == null) {
                            currentChannelIcon = src
                        } else if (inProgramme && currentProgram?.posterUrl == null) {
                            currentProgram?.posterUrl = src
                        }
                    }
                }

                "star-rating" -> if (inProgramme) inStarRating = true
                "rating" -> if (inProgramme) inParentalRating = true
                "credits" -> if (inProgramme) inCredits = true
                "premiere" -> if (inProgramme) currentProgram?.isPremiere = true
                "new" -> if (inProgramme) currentProgram?.isNew = true
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            textBuffer.append(ch, start, length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String) {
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

        /**
         * Parses XMLTV timestamp strings such as:
         * - "20261226203000 +0200"
         * - "20261226203000 -0500"
         * - "20261226203000+0000"
         * - "20261226203000 Z"
         * - "20261226203000" (assumed UTC per XMLTV spec)
         */
        fun parseXmltvTimestamp(raw: String?): Instant? {
            if (raw.isNullOrBlank()) return null
            val trimmed = raw.trim()
                .replace(Regex("\\s+"), " ")
                .replace(Regex("(?i)\\s*UTC$"), " +0000")
                .replace(Regex("(?i)\\s*GMT$"), " +0000")
                .replace(Regex("(?i)\\s*Z$"), " +0000")

            // Normalize colon in timezone offset e.g. "+02:00" -> "+0200"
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

        /**
         * Normalizes XMLTV `<star-rating><value>` strings to a 0.0–10.0 scale.
         * Supports "8.5/10", "4.5/5", "88/100", "4/4", and bare numbers like "8.2".
         */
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
