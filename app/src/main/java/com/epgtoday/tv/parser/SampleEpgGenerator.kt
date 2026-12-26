package com.epgtoday.tv.parser

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Generates a rich, valid XMLTV feed anchored to today's date in the user's local timezone.
 * Parsed through [XmltvParser] identically to remote EPG URLs so the app works out-of-the-box
 * on Google TV and lets users immediately test recommendations, filters, and sorting before
 * adding their own custom EPG links.
 */
object SampleEpgGenerator {

    private val xmltvFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z")

    private data class SampleChannel(
        val id: String,
        val name: String,
        val lang: String
    )

    private data class SampleShow(
        val channelId: String,
        val startHour: Int,
        val startMinute: Int,
        val durationMinutes: Long,
        val title: String,
        val subTitle: String? = null,
        val desc: String,
        val categories: List<String>,
        val language: String,
        val country: String,
        val starRating: String? = null,
        val parentalRating: String? = null,
        val year: Int? = null,
        val directors: List<String> = emptyList(),
        val actors: List<String> = emptyList(),
        val isPremiere: Boolean = false,
        val isNew: Boolean = false
    )

    fun generateXmltvForToday(
        now: Instant = Instant.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val localNow = now.atZone(zoneId)
        val today = localNow.toLocalDate()
        val currentHour = localNow.hour

        val channels = listOf(
            SampleChannel("HBO.us", "HBO Cinema", "en"),
            SampleChannel("BBC1.uk", "BBC One", "en"),
            SampleChannel("NatGeo.us", "National Geographic", "en"),
            SampleChannel("Kan11.il", "Kan 11", "he"),
            SampleChannel("Arte.fr", "ARTE Europe", "fr"),
            SampleChannel("ZDF.de", "ZDF Kultur", "de"),
            SampleChannel("La1.es", "TVE La 1", "es"),
            SampleChannel("NHK.jp", "NHK World", "ja"),
            SampleChannel("KBS.kr", "KBS Drama", "ko"),
            SampleChannel("ESPN.us", "ESPN Live", "en")
        )

        // Anchor two dynamic "On Now" & "Starting Soon" highlights around the user's current local hour
        val liveStart = localNow.minusMinutes(20)
        val soonStart = localNow.plusMinutes(25)

        val scheduledShows = listOf(
            // Morning
            SampleShow(
                channelId = "BBC1.uk",
                startHour = 8, startMinute = 0, durationMinutes = 60,
                title = "Morning World Dispatch",
                subTitle = "Global headlines & live analysis",
                desc = "Comprehensive morning briefing covering science, economics, and international stories with correspondents across five continents.",
                categories = listOf("News", "Documentary"),
                language = "en", country = "United Kingdom",
                starRating = "7.8/10", parentalRating = "TV-G", year = 2026
            ),
            SampleShow(
                channelId = "NHK.jp",
                startHour = 9, startMinute = 30, durationMinutes = 55,
                title = "Kyoto Craftsmanship: Living Heritage",
                subTitle = "Episode 4: Ceramic Masters",
                desc = "An intimate documentary exploring centuries-old Japanese woodworking, lacquerware, and pottery studios keeping traditional artistry alive.",
                categories = listOf("Documentary", "Culture"),
                language = "ja", country = "Japan",
                starRating = "8.7/10", parentalRating = "TV-G", year = 2025,
                directors = listOf("Haruka Sato")
            ),
            SampleShow(
                channelId = "Arte.fr",
                startHour = 10, startMinute = 45, durationMinutes = 90,
                title = "Le Voyageur des Alpes",
                subTitle = "French Cinema Classic",
                desc = "A poetic drama following an archivist tracing forgotten alpine railway stations across southeastern France.",
                categories = listOf("Movie", "Drama"),
                language = "fr", country = "France",
                starRating = "8.3/10", parentalRating = "PG", year = 2024,
                directors = listOf("Claire Delacroix"),
                actors = listOf("Mathieu Laurent", "Camille Moreau")
            ),
            // Afternoon
            SampleShow(
                channelId = "NatGeo.us",
                startHour = 13, startMinute = 0, durationMinutes = 60,
                title = "Deep Ocean: Bioluminescent Worlds",
                subTitle = "4K Expedition Special",
                desc = "Marine biologists descend 3,000 meters into the Pacific abyssal plain to film newly discovered glowing deep-sea ecosystems.",
                categories = listOf("Documentary", "Science"),
                language = "en", country = "United States",
                starRating = "9.1/10", parentalRating = "TV-PG", year = 2026,
                isNew = true
            ),
            SampleShow(
                channelId = "La1.es",
                startHour = 14, startMinute = 30, durationMinutes = 95,
                title = "Sombras en Sevilla",
                subTitle = "Mystery Feature",
                desc = "An investigative journalist uncovers an architectural mystery hidden inside Seville's historic quarter.",
                categories = listOf("Movie", "Thriller"),
                language = "es", country = "Spain",
                starRating = "8.1/10", parentalRating = "TV-14", year = 2025,
                actors = listOf("Elena Navarro", "Carlos Mendez")
            ),
            SampleShow(
                channelId = "ESPN.us",
                startHour = 15, startMinute = 30, durationMinutes = 120,
                title = "Champions Cup Quarterfinal Live",
                subTitle = "Pre-game & Full Match",
                desc = "Live coverage with tactical breakdown and pitch-side commentary from the decisive European knockout clash.",
                categories = listOf("Sports"),
                language = "en", country = "United States",
                starRating = "8.5/10", parentalRating = "TV-G", year = 2026,
                isNew = true
            ),
            SampleShow(
                channelId = "Kan11.il",
                startHour = 16, startMinute = 30, durationMinutes = 50,
                title = "Tech Makers: Tel Aviv to the World",
                subTitle = "AI & Space Startups",
                desc = "Behind the scenes with engineers building next-generation medical imaging and lunar navigation sensors.",
                categories = listOf("Documentary", "News"),
                language = "he", country = "Israel",
                starRating = "8.4/10", parentalRating = "TV-PG", year = 2026
            ),
            // Evening / Prime Time
            SampleShow(
                channelId = "ZDF.de",
                startHour = 18, startMinute = 0, durationMinutes = 60,
                title = "Berlin Nocturne",
                subTitle = "Season 2, Episode 1",
                desc = "A sharp neo-noir crime drama set in contemporary Berlin following two detectives untangling a cyber-heist.",
                categories = listOf("Crime", "Drama"),
                language = "de", country = "Germany",
                starRating = "8.6/10", parentalRating = "TV-14", year = 2026,
                isPremiere = true
            ),
            SampleShow(
                channelId = "Kan11.il",
                startHour = 19, startMinute = 30, durationMinutes = 55,
                title = "Checkout (Kupa Rashit)",
                subTitle = "Holiday Special Episode",
                desc = "Beloved mockumentary comedy following the eccentric staff and unforgettable customers of a bustling neighborhood supermarket.",
                categories = listOf("Comedy"),
                language = "he", country = "Israel",
                starRating = "9.2/10", parentalRating = "TV-PG", year = 2026,
                isNew = true
            ),
            SampleShow(
                channelId = "HBO.us",
                startHour = 20, startMinute = 0, durationMinutes = 135,
                title = "Orbital Horizon",
                subTitle = "Feature Film Premiere",
                desc = "When a solar flare disables Earth's orbital relay network, a small crew aboard a lunar transfer station must improvise a daring rescue trajectory.",
                categories = listOf("Movie", "Sci-Fi", "Thriller"),
                language = "en", country = "United States",
                starRating = "9.4/10", parentalRating = "PG-13", year = 2026,
                directors = listOf("Denis Alverez"),
                actors = listOf("Maya Lin", "David Okafor", "Sofia Lind"),
                isPremiere = true
            ),
            SampleShow(
                channelId = "BBC1.uk",
                startHour = 20, startMinute = 30, durationMinutes = 60,
                title = "The Crown Observatory",
                subTitle = "Limited Series Finale",
                desc = "In 1920s London, rival astronomers race to confirm an eclipse measurement that will reshape modern physics.",
                categories = listOf("Drama", "History"),
                language = "en", country = "United Kingdom",
                starRating = "8.9/10", parentalRating = "TV-14", year = 2026,
                isNew = true
            ),
            SampleShow(
                channelId = "KBS.kr",
                startHour = 21, startMinute = 0, durationMinutes = 70,
                title = "Seoul Midnight Express",
                subTitle = "Episode 8",
                desc = "A heart-pounding thriller woven with sharp humor as an investigative prosecutor and a subway dispatcher race against midnight.",
                categories = listOf("Thriller", "Drama"),
                language = "ko", country = "South Korea",
                starRating = "9.0/10", parentalRating = "TV-14", year = 2026,
                actors = listOf("Min-Jae Park", "Ji-Woo Han")
            ),
            SampleShow(
                channelId = "Arte.fr",
                startHour = 21, startMinute = 15, durationMinutes = 85,
                title = "Lumières du Nord",
                subTitle = "European Documentary Showcase",
                desc = "Shot over an Arctic winter, photographers capture the science and folklore behind the strongest aurora cycle in decades.",
                categories = listOf("Documentary"),
                language = "fr", country = "France",
                starRating = "8.8/10", parentalRating = "TV-G", year = 2026
            ),
            SampleShow(
                channelId = "NHK.jp",
                startHour = 21, startMinute = 30, durationMinutes = 50,
                title = "Starlight Mechanica",
                subTitle = "Episode 12: Eclipse Engine",
                desc = "Critically acclaimed sci-fi animation following young engineers restoring an ancient sky-train network.",
                categories = listOf("Animation", "Sci-Fi"),
                language = "ja", country = "Japan",
                starRating = "9.1/10", parentalRating = "TV-PG", year = 2026,
                isNew = true
            ),
            // Late night
            SampleShow(
                channelId = "HBO.us",
                startHour = 22, startMinute = 30, durationMinutes = 95,
                title = "Stand-Up at the Apollo: Live Special",
                subTitle = "Uncut Comedy Showcase",
                desc = "An electric evening of smart observational stand-up comedy recorded live in front of a packed house.",
                categories = listOf("Comedy"),
                language = "en", country = "United States",
                starRating = "8.2/10", parentalRating = "TV-MA", year = 2026
            ),
            SampleShow(
                channelId = "La1.es",
                startHour = 22, startMinute = 45, durationMinutes = 105,
                title = "El Silencio del Faro",
                subTitle = "Late Night Cinema",
                desc = "A gripping psychological thriller set on a storm-lashed Galician lighthouse during a 48-hour blackout.",
                categories = listOf("Movie", "Thriller"),
                language = "es", country = "Spain",
                starRating = "7.9/10", parentalRating = "TV-MA", year = 2025
            ),
            SampleShow(
                channelId = "BBC1.uk",
                startHour = 23, startMinute = 15, durationMinutes = 45,
                title = "Late Night Jazz Sessions",
                subTitle = "Live from Soho",
                desc = "Unplugged acoustic performances and conversations with contemporary jazz quartets.",
                categories = listOf("Music"),
                language = "en", country = "United Kingdom",
                starRating = null, // Intentionally unrated to verify graceful null-rating sorting
                parentalRating = "TV-G", year = 2026
            )
        )

        val sb = StringBuilder()
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine("""<!DOCTYPE tv SYSTEM "xmltv.dtd">""")
        sb.appendLine("""<tv generator-info-name="WatchIT Sample Feed">""")

        for (ch in channels) {
            sb.appendLine("""  <channel id="${escapeXml(ch.id)}">""")
            sb.appendLine("""    <display-name lang="${ch.lang}">${escapeXml(ch.name)}</display-name>""")
            sb.appendLine("""  </channel>""")
        }

        // Emit dynamic "On Now" highlight so On Now filter always has compelling content
        appendProgramme(
            sb = sb,
            channelId = "NatGeo.us",
            start = liveStart,
            end = liveStart.plusMinutes(65),
            title = "Planet Earth: Hidden Valleys",
            subTitle = "Live Broadcast Highlight",
            desc = "A breathtaking aerial journey across untouched canyons, volcanic islands, and seasonal waterfalls filmed in native HDR.",
            categories = listOf("Documentary", "Nature"),
            language = "en",
            country = "United States",
            starRating = "9.3/10",
            parentalRating = "TV-G",
            year = 2026,
            isNew = true
        )

        // Emit dynamic "Starting Soon" highlight so Next 2 Hours always pops
        if (currentHour < 23) {
            appendProgramme(
                sb = sb,
                channelId = "HBO.us",
                start = soonStart,
                end = soonStart.plusMinutes(110),
                title = "The Last Cartographer",
                subTitle = "Critics' Pick Feature",
                desc = "An adventurous historical mystery following a Renaissance mapmaker whose final atlas conceals an uncharted sea route.",
                categories = listOf("Movie", "Adventure", "Drama"),
                language = "en",
                country = "United States",
                starRating = "8.9/10",
                parentalRating = "PG-13",
                year = 2025,
                directors = listOf("Elena Rostova"),
                actors = listOf("Liam Mercer", "Nadia Al-Mansoor"),
                isPremiere = true
            )
        }

        for (show in scheduledShows) {
            val start = ZonedDateTime.of(today, LocalTime.of(show.startHour, show.startMinute), zoneId)
            val end = start.plusMinutes(show.durationMinutes)
            appendProgramme(
                sb = sb,
                channelId = show.channelId,
                start = start,
                end = end,
                title = show.title,
                subTitle = show.subTitle,
                desc = show.desc,
                categories = show.categories,
                language = show.language,
                country = show.country,
                starRating = show.starRating,
                parentalRating = show.parentalRating,
                year = show.year,
                directors = show.directors,
                actors = show.actors,
                isPremiere = show.isPremiere,
                isNew = show.isNew
            )
        }

        sb.appendLine("</tv>")
        return sb.toString()
    }

    private fun appendProgramme(
        sb: StringBuilder,
        channelId: String,
        start: ZonedDateTime,
        end: ZonedDateTime,
        title: String,
        subTitle: String?,
        desc: String,
        categories: List<String>,
        language: String,
        country: String,
        starRating: String?,
        parentalRating: String?,
        year: Int?,
        directors: List<String> = emptyList(),
        actors: List<String> = emptyList(),
        isPremiere: Boolean = false,
        isNew: Boolean = false
    ) {
        val startStr = xmltvFormatter.format(start)
        val stopStr = xmltvFormatter.format(end)
        sb.appendLine("""  <programme start="$startStr" stop="$stopStr" channel="${escapeXml(channelId)}">""")
        sb.appendLine("""    <title lang="$language">${escapeXml(title)}</title>""")
        if (!subTitle.isNullOrBlank()) {
            sb.appendLine("""    <sub-title lang="$language">${escapeXml(subTitle)}</sub-title>""")
        }
        sb.appendLine("""    <desc lang="$language">${escapeXml(desc)}</desc>""")
        if (directors.isNotEmpty() || actors.isNotEmpty()) {
            sb.appendLine("    <credits>")
            directors.forEach { sb.appendLine("      <director>${escapeXml(it)}</director>") }
            actors.forEach { sb.appendLine("      <actor>${escapeXml(it)}</actor>") }
            sb.appendLine("    </credits>")
        }
        year?.let { sb.appendLine("    <date>$it</date>") }
        categories.forEach { cat ->
            sb.appendLine("""    <category lang="en">${escapeXml(cat)}</category>""")
        }
        sb.appendLine("""    <language>$language</language>""")
        sb.appendLine("""    <country>${escapeXml(country)}</country>""")
        if (starRating != null) {
            sb.appendLine("    <star-rating><value>$starRating</value></star-rating>")
        }
        if (parentalRating != null) {
            sb.appendLine("""    <rating system="MPAA"><value>${escapeXml(parentalRating)}</value></rating>""")
        }
        if (isPremiere) sb.appendLine("    <premiere />")
        if (isNew) sb.appendLine("    <new />")
        sb.appendLine("  </programme>")
    }

    private fun escapeXml(input: String): String = input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
