package com.epgtoday.tv.parser

import java.util.Locale

data class CanonicalLocaleValue(
    val code: String,
    val displayName: String
)

/**
 * Normalizes language codes, country codes/names, channel-ID suffixes, and genre labels
 * commonly encountered across heterogeneous XMLTV EPG providers.
 */
object LocaleNormalizer {

    private val languageByKey: Map<String, CanonicalLocaleValue> = mapOf(
        "en" to CanonicalLocaleValue("en", "English"),
        "eng" to CanonicalLocaleValue("en", "English"),
        "english" to CanonicalLocaleValue("en", "English"),
        "he" to CanonicalLocaleValue("he", "Hebrew"),
        "heb" to CanonicalLocaleValue("he", "Hebrew"),
        "iw" to CanonicalLocaleValue("he", "Hebrew"),
        "hebrew" to CanonicalLocaleValue("he", "Hebrew"),
        "es" to CanonicalLocaleValue("es", "Spanish"),
        "spa" to CanonicalLocaleValue("es", "Spanish"),
        "spanish" to CanonicalLocaleValue("es", "Spanish"),
        "espanol" to CanonicalLocaleValue("es", "Spanish"),
        "fr" to CanonicalLocaleValue("fr", "French"),
        "fra" to CanonicalLocaleValue("fr", "French"),
        "fre" to CanonicalLocaleValue("fr", "French"),
        "french" to CanonicalLocaleValue("fr", "French"),
        "francais" to CanonicalLocaleValue("fr", "French"),
        "de" to CanonicalLocaleValue("de", "German"),
        "deu" to CanonicalLocaleValue("de", "German"),
        "ger" to CanonicalLocaleValue("de", "German"),
        "german" to CanonicalLocaleValue("de", "German"),
        "deutsch" to CanonicalLocaleValue("de", "German"),
        "it" to CanonicalLocaleValue("it", "Italian"),
        "ita" to CanonicalLocaleValue("it", "Italian"),
        "italian" to CanonicalLocaleValue("it", "Italian"),
        "pt" to CanonicalLocaleValue("pt", "Portuguese"),
        "por" to CanonicalLocaleValue("pt", "Portuguese"),
        "portuguese" to CanonicalLocaleValue("pt", "Portuguese"),
        "ja" to CanonicalLocaleValue("ja", "Japanese"),
        "jpn" to CanonicalLocaleValue("ja", "Japanese"),
        "jp" to CanonicalLocaleValue("ja", "Japanese"),
        "japanese" to CanonicalLocaleValue("ja", "Japanese"),
        "ko" to CanonicalLocaleValue("ko", "Korean"),
        "kor" to CanonicalLocaleValue("ko", "Korean"),
        "kr" to CanonicalLocaleValue("ko", "Korean"),
        "korean" to CanonicalLocaleValue("ko", "Korean"),
        "ar" to CanonicalLocaleValue("ar", "Arabic"),
        "ara" to CanonicalLocaleValue("ar", "Arabic"),
        "arabic" to CanonicalLocaleValue("ar", "Arabic"),
        "ru" to CanonicalLocaleValue("ru", "Russian"),
        "rus" to CanonicalLocaleValue("ru", "Russian"),
        "russian" to CanonicalLocaleValue("ru", "Russian"),
        "zh" to CanonicalLocaleValue("zh", "Chinese"),
        "zho" to CanonicalLocaleValue("zh", "Chinese"),
        "chi" to CanonicalLocaleValue("zh", "Chinese"),
        "chinese" to CanonicalLocaleValue("zh", "Chinese"),
        "nl" to CanonicalLocaleValue("nl", "Dutch"),
        "nld" to CanonicalLocaleValue("nl", "Dutch"),
        "dut" to CanonicalLocaleValue("nl", "Dutch"),
        "dutch" to CanonicalLocaleValue("nl", "Dutch"),
        "sv" to CanonicalLocaleValue("sv", "Swedish"),
        "swe" to CanonicalLocaleValue("sv", "Swedish"),
        "swedish" to CanonicalLocaleValue("sv", "Swedish"),
        "pl" to CanonicalLocaleValue("pl", "Polish"),
        "pol" to CanonicalLocaleValue("pl", "Polish"),
        "polish" to CanonicalLocaleValue("pl", "Polish"),
        "tr" to CanonicalLocaleValue("tr", "Turkish"),
        "tur" to CanonicalLocaleValue("tr", "Turkish"),
        "turkish" to CanonicalLocaleValue("tr", "Turkish"),
        "hi" to CanonicalLocaleValue("hi", "Hindi"),
        "hin" to CanonicalLocaleValue("hi", "Hindi"),
        "hindi" to CanonicalLocaleValue("hi", "Hindi")
    )

    private val countryByKey: Map<String, CanonicalLocaleValue> = mapOf(
        "us" to CanonicalLocaleValue("US", "United States"),
        "usa" to CanonicalLocaleValue("US", "United States"),
        "united states" to CanonicalLocaleValue("US", "United States"),
        "united states of america" to CanonicalLocaleValue("US", "United States"),
        "uk" to CanonicalLocaleValue("GB", "United Kingdom"),
        "gb" to CanonicalLocaleValue("GB", "United Kingdom"),
        "gbr" to CanonicalLocaleValue("GB", "United Kingdom"),
        "united kingdom" to CanonicalLocaleValue("GB", "United Kingdom"),
        "great britain" to CanonicalLocaleValue("GB", "United Kingdom"),
        "england" to CanonicalLocaleValue("GB", "United Kingdom"),
        "il" to CanonicalLocaleValue("IL", "Israel"),
        "isr" to CanonicalLocaleValue("IL", "Israel"),
        "israel" to CanonicalLocaleValue("IL", "Israel"),
        "fr" to CanonicalLocaleValue("FR", "France"),
        "fra" to CanonicalLocaleValue("FR", "France"),
        "france" to CanonicalLocaleValue("FR", "France"),
        "de" to CanonicalLocaleValue("DE", "Germany"),
        "deu" to CanonicalLocaleValue("DE", "Germany"),
        "ger" to CanonicalLocaleValue("DE", "Germany"),
        "germany" to CanonicalLocaleValue("DE", "Germany"),
        "es" to CanonicalLocaleValue("ES", "Spain"),
        "esp" to CanonicalLocaleValue("ES", "Spain"),
        "spain" to CanonicalLocaleValue("ES", "Spain"),
        "it" to CanonicalLocaleValue("IT", "Italy"),
        "ita" to CanonicalLocaleValue("IT", "Italy"),
        "italy" to CanonicalLocaleValue("IT", "Italy"),
        "jp" to CanonicalLocaleValue("JP", "Japan"),
        "jpn" to CanonicalLocaleValue("JP", "Japan"),
        "japan" to CanonicalLocaleValue("JP", "Japan"),
        "kr" to CanonicalLocaleValue("KR", "South Korea"),
        "kor" to CanonicalLocaleValue("KR", "South Korea"),
        "south korea" to CanonicalLocaleValue("KR", "South Korea"),
        "korea" to CanonicalLocaleValue("KR", "South Korea"),
        "ca" to CanonicalLocaleValue("CA", "Canada"),
        "can" to CanonicalLocaleValue("CA", "Canada"),
        "canada" to CanonicalLocaleValue("CA", "Canada"),
        "au" to CanonicalLocaleValue("AU", "Australia"),
        "aus" to CanonicalLocaleValue("AU", "Australia"),
        "australia" to CanonicalLocaleValue("AU", "Australia"),
        "br" to CanonicalLocaleValue("BR", "Brazil"),
        "bra" to CanonicalLocaleValue("BR", "Brazil"),
        "brazil" to CanonicalLocaleValue("BR", "Brazil"),
        "mx" to CanonicalLocaleValue("MX", "Mexico"),
        "mex" to CanonicalLocaleValue("MX", "Mexico"),
        "mexico" to CanonicalLocaleValue("MX", "Mexico"),
        "in" to CanonicalLocaleValue("IN", "India"),
        "ind" to CanonicalLocaleValue("IN", "India"),
        "india" to CanonicalLocaleValue("IN", "India"),
        "nl" to CanonicalLocaleValue("NL", "Netherlands"),
        "nld" to CanonicalLocaleValue("NL", "Netherlands"),
        "netherlands" to CanonicalLocaleValue("NL", "Netherlands"),
        "se" to CanonicalLocaleValue("SE", "Sweden"),
        "swe" to CanonicalLocaleValue("SE", "Sweden"),
        "sweden" to CanonicalLocaleValue("SE", "Sweden"),
        "pl" to CanonicalLocaleValue("PL", "Poland"),
        "pol" to CanonicalLocaleValue("PL", "Poland"),
        "poland" to CanonicalLocaleValue("PL", "Poland"),
        "tr" to CanonicalLocaleValue("TR", "Turkey"),
        "tur" to CanonicalLocaleValue("TR", "Turkey"),
        "turkey" to CanonicalLocaleValue("TR", "Turkey")
    )

    private val defaultLanguageForCountry: Map<String, CanonicalLocaleValue> = mapOf(
        "US" to CanonicalLocaleValue("en", "English"),
        "GB" to CanonicalLocaleValue("en", "English"),
        "CA" to CanonicalLocaleValue("en", "English"),
        "AU" to CanonicalLocaleValue("en", "English"),
        "IL" to CanonicalLocaleValue("he", "Hebrew"),
        "FR" to CanonicalLocaleValue("fr", "French"),
        "DE" to CanonicalLocaleValue("de", "German"),
        "ES" to CanonicalLocaleValue("es", "Spanish"),
        "MX" to CanonicalLocaleValue("es", "Spanish"),
        "IT" to CanonicalLocaleValue("it", "Italian"),
        "JP" to CanonicalLocaleValue("ja", "Japanese"),
        "KR" to CanonicalLocaleValue("ko", "Korean"),
        "BR" to CanonicalLocaleValue("pt", "Portuguese"),
        "NL" to CanonicalLocaleValue("nl", "Dutch"),
        "SE" to CanonicalLocaleValue("sv", "Swedish"),
        "PL" to CanonicalLocaleValue("pl", "Polish"),
        "TR" to CanonicalLocaleValue("tr", "Turkish")
    )

    private val genreAliases: Map<String, String> = mapOf(
        "science fiction" to "Sci-Fi",
        "sci fi" to "Sci-Fi",
        "scifi" to "Sci-Fi",
        "sf" to "Sci-Fi",
        "movies" to "Movie",
        "film" to "Movie",
        "films" to "Movie",
        "feature film" to "Movie",
        "sport" to "Sports",
        "sports event" to "Sports",
        "docs" to "Documentary",
        "documentaries" to "Documentary",
        "docuseries" to "Documentary",
        "kids" to "Kids & Family",
        "children" to "Kids & Family",
        "family" to "Kids & Family",
        "anime" to "Animation",
        "cartoons" to "Animation",
        "news/current affairs" to "News",
        "current affairs" to "News",
        "action/adventure" to "Action",
        "action & adventure" to "Action",
        "crime drama" to "Crime",
        "mystery" to "Thriller",
        "suspense" to "Thriller",
        "sitcom" to "Comedy",
        "stand-up" to "Comedy"
    )

    fun normalizeLanguage(raw: String?): CanonicalLocaleValue? {
        val cleaned = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val lower = cleaned.lowercase(Locale.ROOT)
        languageByKey[lower]?.let { return it }

        // Handle BCP-47 tags like "en-US", "he_IL", "fr-FR"
        val primarySubtag = lower.split('-', '_').firstOrNull().orEmpty()
        languageByKey[primarySubtag]?.let { return it }

        // Try JDK Locale display lookup for other valid ISO codes
        if (primarySubtag.length in 2..3 && primarySubtag.all { it.isLetter() }) {
            val locale = Locale.forLanguageTag(primarySubtag)
            val display = locale.getDisplayLanguage(Locale.ENGLISH)
            if (display.isNotBlank() && !display.equals(primarySubtag, ignoreCase = true)) {
                return CanonicalLocaleValue(primarySubtag, display)
            }
        }

        val titleCased = cleaned.replaceFirstChar { it.titlecase(Locale.ROOT) }
        return CanonicalLocaleValue(primarySubtag.take(3).ifBlank { "und" }, titleCased)
    }

    fun normalizeCountry(raw: String?): CanonicalLocaleValue? {
        val cleaned = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val lower = cleaned.lowercase(Locale.ROOT)
        countryByKey[lower]?.let { return it }

        if (cleaned.length == 2 && cleaned.all { it.isLetter() }) {
            val upper = cleaned.uppercase(Locale.ROOT)
            val display = Locale("", upper).getDisplayCountry(Locale.ENGLISH)
            if (display.isNotBlank() && !display.equals(upper, ignoreCase = true)) {
                return CanonicalLocaleValue(upper, display)
            }
        }

        val titleCased = cleaned.split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { word -> word.replaceFirstChar { it.titlecase(Locale.ROOT) } }
        return CanonicalLocaleValue(cleaned.take(2).uppercase(Locale.ROOT), titleCased)
    }

    /**
     * Infers a country from XMLTV channel IDs such as "BBC1.uk", "HBO.us@HD", "Kan11.il", or "US_CNN".
     */
    fun inferCountryFromChannelId(channelId: String): CanonicalLocaleValue? {
        val withoutQuality = channelId.substringBefore('@').trim()
        // Dot suffix convention used by iptv-org & epgshare01 (e.g. "BBC1.uk", "Arte.fr")
        if ('.' in withoutQuality) {
            val suffix = withoutQuality.substringAfterLast('.').lowercase(Locale.ROOT)
            countryByKey[suffix]?.let { return it }
        }
        // Prefix convention like "US:HBO" or "UK_BBC1"
        val prefix = withoutQuality.split(':', '_', '-').firstOrNull()?.lowercase(Locale.ROOT)
        if (prefix != null && prefix.length == 2) {
            countryByKey[prefix]?.let { return it }
        }
        return null
    }

    fun defaultLanguageForCountryCode(countryCode: String?): CanonicalLocaleValue? {
        if (countryCode.isNullOrBlank()) return null
        return defaultLanguageForCountry[countryCode.uppercase(Locale.ROOT)]
    }

    private val WHITESPACE_REGEX = Regex("\\s+")

    fun normalizeGenre(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val cleaned = if (trimmed.any { it == '\t' || it == '\n' || it == '\r' } || trimmed.contains("  ")) {
            trimmed.replace(WHITESPACE_REGEX, " ")
        } else {
            trimmed
        }
        val lower = cleaned.lowercase(Locale.ROOT)
        genreAliases[lower]?.let { return it }
        return cleaned.split(' ')
            .joinToString(" ") { token ->
                if (token.length <= 2 && token.all { it.isUpperCase() }) token
                else token.replaceFirstChar { it.titlecase(Locale.ROOT) }
            }
    }
}
