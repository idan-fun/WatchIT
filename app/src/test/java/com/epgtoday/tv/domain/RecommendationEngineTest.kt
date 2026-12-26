package com.epgtoday.tv.domain

import com.epgtoday.tv.model.LocalTimeFilter
import com.epgtoday.tv.model.ProgramFilterState
import com.epgtoday.tv.model.SortOption
import com.epgtoday.tv.model.TvProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class RecommendationEngineTest {

    private val engine = RecommendationEngine()
    private val zone = ZoneId.of("Asia/Jerusalem") // UTC+2 in December
    private val today = LocalDate.of(2026, 12, 26)
    private val now = ZonedDateTime.of(today, LocalTime.of(14, 0), zone).toInstant()

    private fun programAt(
        id: String,
        title: String,
        startHour: Int,
        durationMin: Long = 60,
        dayOffset: Long = 0,
        language: String = "English",
        languageCode: String = "en",
        country: String = "United States",
        countryCode: String = "US",
        genres: List<String> = listOf("Drama"),
        rating: Double? = 8.0,
        isPremiere: Boolean = false
    ): TvProgram {
        val start = ZonedDateTime.of(today.plusDays(dayOffset), LocalTime.of(startHour, 0), zone).toInstant()
        return TvProgram(
            id = id,
            sourceId = "s1",
            channelId = "ch-$id",
            channelName = "Channel $id",
            title = title,
            startTime = start,
            endTime = start.plusSeconds(durationMin * 60),
            genres = genres,
            language = language,
            languageCode = languageCode,
            country = country,
            countryCode = countryCode,
            rating = rating,
            isPremiere = isPremiere
        )
    }

    private val samplePrograms = listOf(
        programAt("morning", "Morning News", startHour = 9, language = "English", country = "United Kingdom", countryCode = "GB", genres = listOf("News"), rating = 7.4),
        programAt("live", "Live Documentary", startHour = 13, durationMin = 120, language = "English", country = "United States", genres = listOf("Documentary"), rating = 8.8),
        programAt("soon", "Israeli Comedy", startHour = 15, language = "Hebrew", languageCode = "he", country = "Israel", countryCode = "IL", genres = listOf("Comedy"), rating = 9.2),
        programAt("prime1", "Sci-Fi Blockbuster", startHour = 20, durationMin = 120, language = "English", country = "United States", genres = listOf("Movie", "Sci-Fi"), rating = 9.5, isPremiere = true),
        programAt("prime2", "French Cinema", startHour = 21, language = "French", languageCode = "fr", country = "France", countryCode = "FR", genres = listOf("Movie", "Drama"), rating = 8.3),
        programAt("unrated", "Late Jazz", startHour = 22, language = "English", country = "United Kingdom", countryCode = "GB", genres = listOf("Music"), rating = null),
        programAt("tomorrow", "Tomorrow Show", startHour = 10, dayOffset = 1, rating = 9.9)
    )

    @Test
    fun `filters exclusively to today in user's local timezone`() {
        val bundle = engine.buildTodayBundle(
            allPrograms = samplePrograms,
            filterState = ProgramFilterState(includeEndedToday = true),
            now = now,
            zoneId = zone
        )
        assertEquals(6, bundle.totalTodayCount)
        assertTrue(bundle.filteredAndSorted.none { it.program.id == "tomorrow" })
    }

    @Test
    fun `filters by language, country, and genre accurately`() {
        val byHebrewIsrael = engine.buildTodayBundle(
            allPrograms = samplePrograms,
            filterState = ProgramFilterState(
                selectedLanguages = setOf("Hebrew"),
                selectedCountries = setOf("Israel")
            ),
            now = now,
            zoneId = zone
        )
        assertEquals(listOf("soon"), byHebrewIsrael.filteredAndSorted.map { it.program.id })

        val byMovieGenre = engine.buildTodayBundle(
            allPrograms = samplePrograms,
            filterState = ProgramFilterState(
                selectedGenres = setOf("Movie"),
                sortOption = SortOption.TIME_ASC
            ),
            now = now,
            zoneId = zone
        )
        assertEquals(listOf("prime1", "prime2"), byMovieGenre.filteredAndSorted.map { it.program.id })
    }

    @Test
    fun `filters by local time presets and custom hour window`() {
        val onNow = engine.buildTodayBundle(
            allPrograms = samplePrograms,
            filterState = ProgramFilterState(timeFilter = LocalTimeFilter.ON_NOW),
            now = now,
            zoneId = zone
        )
        assertEquals(listOf("live"), onNow.filteredAndSorted.map { it.program.id })

        val next2h = engine.buildTodayBundle(
            allPrograms = samplePrograms,
            filterState = ProgramFilterState(
                timeFilter = LocalTimeFilter.NEXT_2_HOURS,
                sortOption = SortOption.TIME_ASC
            ),
            now = now,
            zoneId = zone
        )
        assertEquals(listOf("live", "soon"), next2h.filteredAndSorted.map { it.program.id })

        val customEvening = engine.buildTodayBundle(
            allPrograms = samplePrograms,
            filterState = ProgramFilterState(
                timeFilter = LocalTimeFilter.CUSTOM,
                customStartHour = 20,
                customEndHour = 22,
                sortOption = SortOption.TIME_ASC
            ),
            now = now,
            zoneId = zone
        )
        assertEquals(listOf("prime1", "prime2"), customEvening.filteredAndSorted.map { it.program.id })
    }

    @Test
    fun `sorts by program rating high-to-low and low-to-high placing unrated at end`() {
        val desc = engine.buildTodayBundle(
            allPrograms = samplePrograms,
            filterState = ProgramFilterState(
                includeEndedToday = true,
                sortOption = SortOption.RATING_DESC
            ),
            now = now,
            zoneId = zone
        ).filteredAndSorted.map { it.program.id }

        assertEquals(listOf("prime1", "soon", "live", "prime2", "morning", "unrated"), desc)

        val asc = engine.buildTodayBundle(
            allPrograms = samplePrograms,
            filterState = ProgramFilterState(
                includeEndedToday = true,
                sortOption = SortOption.RATING_ASC
            ),
            now = now,
            zoneId = zone
        ).filteredAndSorted.map { it.program.id }

        assertEquals(listOf("morning", "prime2", "live", "soon", "prime1", "unrated"), asc)
    }

    @Test
    fun `sorts by broadcast time earliest and latest`() {
        val earliest = engine.buildTodayBundle(
            allPrograms = samplePrograms,
            filterState = ProgramFilterState(
                includeEndedToday = true,
                sortOption = SortOption.TIME_ASC
            ),
            now = now,
            zoneId = zone
        ).filteredAndSorted.map { it.program.id }

        assertEquals(listOf("morning", "live", "soon", "prime1", "prime2", "unrated"), earliest)

        val latest = engine.buildTodayBundle(
            allPrograms = samplePrograms,
            filterState = ProgramFilterState(
                includeEndedToday = true,
                sortOption = SortOption.TIME_DESC
            ),
            now = now,
            zoneId = zone
        ).filteredAndSorted.map { it.program.id }

        assertEquals(listOf("unrated", "prime2", "prime1", "soon", "live", "morning"), latest)
    }

    @Test
    fun `boosts recommendations when user bookmarks similar genre`() {
        val baseline = engine.scoreProgram(
            program = samplePrograms.first { it.id == "prime2" },
            now = now,
            zoneId = zone
        )
        val personalized = engine.scoreProgram(
            program = samplePrograms.first { it.id == "prime2" },
            now = now,
            zoneId = zone,
            preferredGenres = setOf("Movie")
        )
        assertTrue(personalized.score > baseline.score)
        assertTrue(personalized.reasons.any { it.contains("Movie") })
    }

    @Test
    fun `deduplicates repeated shows across channels and times into one entry with combined airings`() {
        val hboLive = TvProgram(
            id = "hbo_13",
            sourceId = "s1",
            channelId = "HBO.us",
            channelName = "HBO",
            title = "Inception [HD]",
            startTime = ZonedDateTime.of(today, LocalTime.of(13, 30), zone).toInstant(),
            endTime = ZonedDateTime.of(today, LocalTime.of(15, 30), zone).toInstant(),
            genres = listOf("Sci-Fi"),
            language = "English",
            languageCode = "en",
            country = "United States",
            countryCode = "US",
            rating = null
        )
        val skyPrime = TvProgram(
            id = "sky_20",
            sourceId = "s1",
            channelId = "Sky.uk",
            channelName = "Sky Cinema",
            title = "NEW: Inception (2010)",
            description = "A thief enters dreams to plant an idea.",
            startTime = ZonedDateTime.of(today, LocalTime.of(20, 0), zone).toInstant(),
            endTime = ZonedDateTime.of(today, LocalTime.of(22, 0), zone).toInstant(),
            genres = listOf("Movie", "Sci-Fi"),
            language = "English",
            languageCode = "en",
            country = "United Kingdom",
            countryCode = "GB",
            rating = 8.8,
            imdbRating = 8.8,
            rottenTomatoesScore = 87,
            ratingSource = "IMDb + RT",
            releaseYear = 2010
        )
        val hboLate = TvProgram(
            id = "hbo_22",
            sourceId = "s1",
            channelId = "HBO.us",
            channelName = "HBO",
            title = "Inception",
            startTime = ZonedDateTime.of(today, LocalTime.of(22, 30), zone).toInstant(),
            endTime = ZonedDateTime.of(today, LocalTime.of(23, 59), zone).toInstant(),
            genres = listOf("Movie"),
            language = "English",
            languageCode = "en",
            country = "United States",
            countryCode = "US",
            rating = null
        )

        val bundle = engine.buildTodayBundle(
            allPrograms = listOf(hboLive, skyPrime, hboLate),
            filterState = ProgramFilterState(),
            now = now,
            zoneId = zone
        )

        // Should collapse into ONE single entry across all shelves and results
        assertEquals(1, bundle.totalTodayCount)
        assertEquals(1, bundle.filteredAndSorted.size)
        assertEquals(1, bundle.topRecommended.size)

        val merged = bundle.filteredAndSorted.single().program
        assertEquals(3, merged.allAirings.size)
        // Primary airing should be the LIVE airing on HBO, followed by Sky Cinema 20:00, then HBO 22:30
        assertEquals("HBO", merged.channelName)
        assertEquals(listOf("HBO", "Sky Cinema"), merged.distinctChannelNames)
        assertEquals(listOf("hbo_13", "sky_20", "hbo_22"), merged.allAirings.map { it.programId })
        // Merged entry should inherit richest rating & description across duplicates
        assertEquals(8.8, merged.rating!!, 0.01)
        assertEquals(87, merged.rottenTomatoesScore)
        assertEquals("A thief enters dreams to plant an idea.", merged.description)

        // Prime Time filter should still match Inception via its 20:00 Sky Cinema airing!
        val primeOnly = engine.buildTodayBundle(
            allPrograms = listOf(hboLive, skyPrime, hboLate),
            filterState = ProgramFilterState(timeFilter = LocalTimeFilter.EVENING),
            now = now,
            zoneId = zone
        )
        assertEquals(1, primeOnly.filteredAndSorted.size)
        assertEquals("Sky Cinema", primeOnly.filteredAndSorted.single().program.channelName)
        assertEquals(1, primeOnly.filteredAndSorted.single().program.allAirings.size)

        // Searching by a secondary channel name should still match the merged entry
        val bySecondaryChannel = engine.buildTodayBundle(
            allPrograms = listOf(hboLive, skyPrime, hboLate),
            filterState = ProgramFilterState(searchQuery = "Sky Cinema"),
            now = now,
            zoneId = zone
        )
        assertEquals(1, bySecondaryChannel.filteredAndSorted.size)
    }

    @Test
    fun `keeps same-title remakes with different explicit release years separate`() {
        val dune1984 = programAt("d84", "Dune", startHour = 18).copy(releaseYear = 1984)
        val dune2021 = programAt("d21", "Dune", startHour = 20).copy(releaseYear = 2021)

        val grouped = engine.groupDuplicatePrograms(listOf(dune1984, dune2021), now)
        assertEquals(2, grouped.size)
    }
}
