package com.epgtoday.tv.domain

import com.epgtoday.tv.model.LocalTimeFilter
import com.epgtoday.tv.model.ProgramFilterState
import com.epgtoday.tv.model.RecommendedProgram
import com.epgtoday.tv.model.SortOption
import com.epgtoday.tv.model.TvProgram
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.round

data class AvailableFilterFacets(
    val languages: List<String>,
    val countries: List<String>,
    val genres: List<String>
)

data class TodayRecommendationsBundle(
    val heroSpotlight: RecommendedProgram?,
    val topRecommended: List<RecommendedProgram>,
    val onNowAndSoon: List<RecommendedProgram>,
    val topRatedToday: List<RecommendedProgram>,
    val filteredAndSorted: List<RecommendedProgram>,
    val facets: AvailableFilterFacets,
    val totalTodayCount: Int
)

/**
 * Computes today's personalized TV recommendations, filters programs by language, country,
 * genre, and user's local time, and sorts by recommendation score, program rating, or broadcast time.
 */
class RecommendationEngine {

    fun buildTodayBundle(
        allPrograms: List<TvProgram>,
        filterState: ProgramFilterState,
        bookmarkedIds: Set<String> = emptySet(),
        preferredGenres: Set<String> = emptySet(),
        now: Instant = Instant.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): TodayRecommendationsBundle {
        val todayPrograms = filterProgramsForToday(allPrograms, now, zoneId)
        val facets = extractFacets(todayPrograms)

        // Learn implicit genre preferences from bookmarked programs as well
        val implicitGenres = if (bookmarkedIds.isEmpty()) {
            emptySet()
        } else {
            todayPrograms
                .filter { it.id in bookmarkedIds }
                .flatMap { it.genres }
                .toSet()
        }
        val effectivePreferredGenres = preferredGenres + implicitGenres
        val preferredGenresLower = effectivePreferredGenres.map { it.lowercase() }.toHashSet()

        val scoredToday = todayPrograms.map { program ->
            scoreProgramInternal(
                program = program,
                now = now,
                zoneId = zoneId,
                bookmarkedIds = bookmarkedIds,
                preferredGenresLower = preferredGenresLower
            )
        }

        val filtered = applyFilters(
            programs = scoredToday,
            filterState = filterState,
            now = now,
            zoneId = zoneId
        )

        val sortedFiltered = sortPrograms(filtered, filterState.sortOption)

        // Curated shelves reflect language/country/genre filters so the entire home screen responds
        val baseMatchingLocaleAndGenre = scoredToday.filter { rec ->
            matchesLanguageCountryGenreSearch(rec.program, filterState) &&
                !rec.program.hasEndedAt(now)
        }

        val topRecommended = topK(baseMatchingLocaleAndGenre, 12, RECOMMENDED_COMPARATOR)

        val onNowAndSoonCandidates = baseMatchingLocaleAndGenre.filter { rec ->
            val p = rec.program
            p.isAiringAt(now) || (p.startTime.isAfter(now) && p.minutesUntilStart(now) <= 120)
        }
        val onNowAndSoon = topK(
            onNowAndSoonCandidates,
            12,
            compareBy<RecommendedProgram> { !it.program.isAiringAt(now) }
                .thenBy { it.program.startTime }
                .thenByDescending { it.score }
        )

        val ratedCandidates = baseMatchingLocaleAndGenre.filter { it.program.rating != null }
        val topRatedToday = topK(ratedCandidates, 12, RATING_DESC_COMPARATOR)

        val heroSpotlight = sortedFiltered.firstOrNull { !it.program.hasEndedAt(now) }
            ?: topRecommended.firstOrNull()
            ?: sortedFiltered.firstOrNull()

        return TodayRecommendationsBundle(
            heroSpotlight = heroSpotlight,
            topRecommended = topRecommended,
            onNowAndSoon = onNowAndSoon,
            topRatedToday = topRatedToday,
            filteredAndSorted = sortedFiltered,
            facets = facets,
            totalTodayCount = todayPrograms.size
        )
    }

    /**
     * Selects programs that overlap today's calendar date in the user's local timezone.
     */
    fun filterProgramsForToday(
        programs: List<TvProgram>,
        now: Instant,
        zoneId: ZoneId
    ): List<TvProgram> {
        val localToday = now.atZone(zoneId).toLocalDate()
        val dayStart = localToday.atStartOfDay(zoneId).toInstant()
        val dayEnd = localToday.plusDays(1).atStartOfDay(zoneId).toInstant()

        return programs.filter { program ->
            program.endTime.isAfter(dayStart) && program.startTime.isBefore(dayEnd)
        }
    }

    fun extractFacets(programs: List<TvProgram>): AvailableFilterFacets {
        val languages = HashSet<String>(32)
        val countries = HashSet<String>(64)
        val genres = HashSet<String>(48)

        for (p in programs) {
            val lang = p.language
            if (lang.isNotBlank() && lang != "Unknown") languages.add(lang)
            val country = p.country
            if (country.isNotBlank() && country != "International") countries.add(country)
            for (g in p.genres) {
                if (g.isNotBlank()) genres.add(g)
            }
        }

        return AvailableFilterFacets(
            languages = languages.sorted(),
            countries = countries.sorted(),
            genres = genres.sorted()
        )
    }

    fun applyFilters(
        programs: List<RecommendedProgram>,
        filterState: ProgramFilterState,
        now: Instant,
        zoneId: ZoneId
    ): List<RecommendedProgram> {
        return programs.filter { rec ->
            val p = rec.program
            if (!matchesLanguageCountryGenreSearch(p, filterState)) return@filter false

            if (filterState.minimumRating != null) {
                val r = p.rating ?: return@filter false
                if (r < filterState.minimumRating) return@filter false
            }

            matchesLocalTimeFilter(
                program = p,
                timeFilter = filterState.timeFilter,
                customStartHour = filterState.customStartHour,
                customEndHour = filterState.customEndHour,
                includeEndedToday = filterState.includeEndedToday,
                now = now,
                zoneId = zoneId
            )
        }
    }

    private fun matchesLanguageCountryGenreSearch(
        program: TvProgram,
        filterState: ProgramFilterState
    ): Boolean {
        if (filterState.selectedLanguages.isNotEmpty()) {
            val matchLang = filterState.selectedLanguages.any { selected ->
                selected.equals(program.language, ignoreCase = true) ||
                    selected.equals(program.languageCode, ignoreCase = true)
            }
            if (!matchLang) return false
        }

        if (filterState.selectedCountries.isNotEmpty()) {
            val matchCountry = filterState.selectedCountries.any { selected ->
                selected.equals(program.country, ignoreCase = true) ||
                    selected.equals(program.countryCode, ignoreCase = true)
            }
            if (!matchCountry) return false
        }

        if (filterState.selectedGenres.isNotEmpty()) {
            val matchGenre = program.genres.any { g ->
                filterState.selectedGenres.any { selected -> selected.equals(g, ignoreCase = true) }
            }
            if (!matchGenre) return false
        }

        if (filterState.searchQuery.isNotBlank()) {
            val q = filterState.searchQuery.trim().lowercase()
            val matchesText = program.title.lowercase().contains(q) ||
                (program.subTitle?.lowercase()?.contains(q) == true) ||
                program.channelName.lowercase().contains(q) ||
                (program.description?.lowercase()?.contains(q) == true) ||
                program.genres.any { it.lowercase().contains(q) } ||
                program.actors.any { it.lowercase().contains(q) } ||
                program.directors.any { it.lowercase().contains(q) }
            if (!matchesText) return false
        }

        return true
    }

    fun matchesLocalTimeFilter(
        program: TvProgram,
        timeFilter: LocalTimeFilter,
        customStartHour: Int,
        customEndHour: Int,
        includeEndedToday: Boolean,
        now: Instant,
        zoneId: ZoneId
    ): Boolean {
        val localToday = now.atZone(zoneId).toLocalDate()
        return when (timeFilter) {
            LocalTimeFilter.ALL_TODAY -> {
                includeEndedToday || !program.hasEndedAt(now)
            }
            LocalTimeFilter.ON_NOW -> {
                program.isAiringAt(now)
            }
            LocalTimeFilter.NEXT_2_HOURS -> {
                val twoHoursAhead = now.plusSeconds(7200)
                !program.hasEndedAt(now) && program.startTime.isBefore(twoHoursAhead)
            }
            LocalTimeFilter.MORNING -> {
                overlapsLocalHourBand(program, localToday, zoneId, 6, 12)
            }
            LocalTimeFilter.AFTERNOON -> {
                overlapsLocalHourBand(program, localToday, zoneId, 12, 17)
            }
            LocalTimeFilter.EVENING -> {
                overlapsLocalHourBand(program, localToday, zoneId, 17, 22)
            }
            LocalTimeFilter.LATE_NIGHT -> {
                overlapsLocalHourBand(program, localToday, zoneId, 22, 24) ||
                    overlapsLocalHourBand(program, localToday, zoneId, 0, 6)
            }
            LocalTimeFilter.CUSTOM -> {
                val startH = customStartHour.coerceIn(0, 23)
                val endH = customEndHour.coerceIn(0, 24)
                when {
                    startH == endH -> true
                    startH < endH -> overlapsLocalHourBand(program, localToday, zoneId, startH, endH)
                    else -> {
                        // Overnight wrap window e.g. 22:00 -> 02:00
                        overlapsLocalHourBand(program, localToday, zoneId, startH, 24) ||
                            overlapsLocalHourBand(program, localToday, zoneId, 0, endH)
                    }
                }
            }
        }
    }

    private fun overlapsLocalHourBand(
        program: TvProgram,
        localDate: java.time.LocalDate,
        zoneId: ZoneId,
        startHour: Int,
        endHour: Int
    ): Boolean {
        val windowStart = ZonedDateTime.of(localDate, LocalTime.of(startHour.coerceIn(0, 23), 0), zoneId).toInstant()
        val windowEnd = if (endHour >= 24) {
            localDate.plusDays(1).atStartOfDay(zoneId).toInstant()
        } else {
            ZonedDateTime.of(localDate, LocalTime.of(endHour.coerceIn(0, 23), 0), zoneId).toInstant()
        }
        return program.endTime.isAfter(windowStart) && program.startTime.isBefore(windowEnd)
    }

    fun sortPrograms(
        programs: List<RecommendedProgram>,
        sortOption: SortOption
    ): List<RecommendedProgram> {
        return when (sortOption) {
            SortOption.RECOMMENDED -> programs.sortedWith(RECOMMENDED_COMPARATOR)
            SortOption.RATING_DESC -> programs.sortedWith(RATING_DESC_COMPARATOR)
            SortOption.RATING_ASC -> programs.sortedWith(RATING_ASC_COMPARATOR)
            SortOption.TIME_ASC -> programs.sortedWith(TIME_ASC_COMPARATOR)
            SortOption.TIME_DESC -> programs.sortedWith(TIME_DESC_COMPARATOR)
        }
    }

    fun scoreProgram(
        program: TvProgram,
        now: Instant,
        zoneId: ZoneId,
        bookmarkedIds: Set<String> = emptySet(),
        preferredGenres: Set<String> = emptySet()
    ): RecommendedProgram {
        val preferredLower = if (preferredGenres.isEmpty()) emptySet() else preferredGenres.map { it.lowercase() }.toHashSet()
        return scoreProgramInternal(program, now, zoneId, bookmarkedIds, preferredLower)
    }

    private fun scoreProgramInternal(
        program: TvProgram,
        now: Instant,
        zoneId: ZoneId,
        bookmarkedIds: Set<String>,
        preferredGenresLower: Set<String>
    ): RecommendedProgram {
        var score = 0.0
        val reasons = ArrayList<String>(4)

        // 1. Program Rating Component (0..48 points)
        val rating = program.rating
        if (rating != null) {
            score += (rating / 10.0) * 48.0
            val imdb = program.imdbRating
            val rt = program.rottenTomatoesScore
            when {
                imdb != null && rt != null && rating >= 7.0 ->
                    reasons.add("IMDb ${formatOneDecimal(imdb)} • RT $rt%")
                imdb != null && imdb >= 7.5 ->
                    reasons.add("IMDb ${formatOneDecimal(imdb)}★")
                rt != null && rt >= 75 ->
                    reasons.add("RT $rt%")
                rating >= 8.8 -> reasons.add("Top Rated ${formatOneDecimal(rating)}★")
                rating >= 8.0 -> reasons.add("Highly Rated ${formatOneDecimal(rating)}★")
            }
        } else {
            score += 22.0
            if (!program.description.isNullOrBlank()) score += 3.0
            if (program.directors.isNotEmpty() || program.actors.isNotEmpty()) score += 3.0
        }

        // 2. Local Time Relevance Component (-25..+26 points)
        when {
            program.isAiringAt(now) -> {
                val progress = program.progressFraction(now)
                if (progress < 0.65f) {
                    score += 24.0
                    reasons.add("Airing Now")
                } else {
                    score += 12.0
                    reasons.add("Ending Soon")
                }
            }
            program.hasEndedAt(now) -> {
                score -= 25.0
            }
            else -> {
                val minsUntil = program.minutesUntilStart(now)
                when {
                    minsUntil in 0..120 -> {
                        score += 26.0
                        if (minsUntil <= 60) {
                            reasons.add("Starts in ${minsUntil}m")
                        } else {
                            reasons.add("Up Next")
                        }
                    }
                    minsUntil <= 360 -> {
                        score += 18.0
                    }
                    else -> {
                        score += 12.0
                    }
                }
                val localHour = program.localStart(zoneId).hour
                if (localHour in 19..22) {
                    score += 5.0
                    if (reasons.size < 2) reasons.add("Prime Time")
                }
            }
        }

        // 3. Freshness / Event Boost
        if (program.isPremiere) {
            score += 10.0
            reasons.add("Premiere")
        } else if (program.isNew) {
            score += 6.0
            if (reasons.size < 3) reasons.add("New")
        }

        // 4. Personalization Boost (Bookmarks & Preferred Genres)
        val isBookmarked = bookmarkedIds.isNotEmpty() && program.id in bookmarkedIds
        if (isBookmarked) {
            score += 4.0
        }
        if (preferredGenresLower.isNotEmpty()) {
            val matchedGenre = program.genres.firstOrNull { g -> g.lowercase() in preferredGenresLower }
            if (matchedGenre != null) {
                score += 12.0
                reasons.add("Matches $matchedGenre")
            }
        }

        val finalScore = round(score.coerceIn(0.0, 100.0) * 10.0) / 10.0
        return RecommendedProgram(
            program = program,
            score = finalScore,
            reasons = if (reasons.size <= 1) reasons else reasons.distinct().take(3),
            isBookmarked = isBookmarked
        )
    }

    companion object {
        private val RECOMMENDED_COMPARATOR: Comparator<RecommendedProgram> =
            compareByDescending<RecommendedProgram> { it.score }
                .thenByDescending { it.program.rating ?: -1.0 }
                .thenBy { it.program.startTime }

        private val RATING_DESC_COMPARATOR: Comparator<RecommendedProgram> =
            compareBy<RecommendedProgram> { it.program.rating == null }
                .thenByDescending { it.program.rating ?: 0.0 }
                .thenBy { it.program.startTime }

        private val RATING_ASC_COMPARATOR: Comparator<RecommendedProgram> =
            compareBy<RecommendedProgram> { it.program.rating == null }
                .thenBy { it.program.rating ?: Double.MAX_VALUE }
                .thenBy { it.program.startTime }

        private val TIME_ASC_COMPARATOR: Comparator<RecommendedProgram> =
            compareBy<RecommendedProgram> { it.program.startTime }
                .thenByDescending { it.program.rating ?: -1.0 }

        private val TIME_DESC_COMPARATOR: Comparator<RecommendedProgram> =
            compareByDescending<RecommendedProgram> { it.program.startTime }
                .thenByDescending { it.program.rating ?: -1.0 }

        private fun formatOneDecimal(value: Double): String {
            val tenths = round(value * 10.0).toInt()
            return "${tenths / 10}.${kotlin.math.abs(tenths % 10)}"
        }

        private fun <T> topK(items: List<T>, k: Int, comparator: Comparator<T>): List<T> {
            if (items.size <= k) return items.sortedWith(comparator)
            // Keep a bounded max-heap (reversed comparator) so worst of top-k is at head
            val heap = java.util.PriorityQueue<T>(k + 1, comparator.reversed())
            for (item in items) {
                if (heap.size < k) {
                    heap.offer(item)
                } else if (comparator.compare(item, heap.peek()) < 0) {
                    heap.poll()
                    heap.offer(item)
                }
            }
            return heap.sortedWith(comparator)
        }
    }
}
