package com.epgtoday.tv.domain

import com.epgtoday.tv.model.ChannelOption
import com.epgtoday.tv.model.ChannelTimeline
import com.epgtoday.tv.model.LocalTimeFilter
import com.epgtoday.tv.model.ProgramAiring
import com.epgtoday.tv.model.ProgramFilterState
import com.epgtoday.tv.model.RecommendedProgram
import com.epgtoday.tv.model.SortOption
import com.epgtoday.tv.model.TvProgram
import java.text.Normalizer
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs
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
 * Computes today's personalized TV recommendations, deduplicates repeated broadcasts of the same
 * show across channels and times into a single entry listing all airings, filters by language,
 * country, genre, and user's local time, and sorts by score, rating, or broadcast time.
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
        val todayRaw = filterProgramsForToday(allPrograms, now, zoneId)
        val facets = extractFacets(todayRaw)

        // Deduplicate all today programs for accurate unique-program count and implicit Watchlist genre learning
        val uniqueTodayAll = groupDuplicatePrograms(todayRaw, now)

        val implicitGenres = if (bookmarkedIds.isEmpty()) {
            emptySet()
        } else {
            uniqueTodayAll
                .filter { isProgramBookmarked(it, bookmarkedIds) }
                .flatMap { it.genres }
                .toSet()
        }
        val effectivePreferredGenres = preferredGenres + implicitGenres
        val preferredGenresLower = effectivePreferredGenres.map { it.lowercase() }.toHashSet()

        // If language or country filters are active, filter raw airings by locale first so only
        // matching-locale channels appear in each grouped entry's schedule.
        val localeScopedPrograms = if (
            filterState.selectedLanguages.isNotEmpty() || filterState.selectedCountries.isNotEmpty()
        ) {
            val matchingRaw = todayRaw.filter { matchesLanguageAndCountry(it, filterState) }
            groupDuplicatePrograms(matchingRaw, now)
        } else {
            uniqueTodayAll
        }

        // Apply genre/search/rating/time filters at the airing level so a show airing at multiple
        // times today still matches any time window that includes at least one of its airings.
        val filteredPrograms = ArrayList<TvProgram>(localeScopedPrograms.size)
        for (program in localeScopedPrograms) {
            if (!matchesGenreAndSearch(program, filterState)) continue
            if (filterState.minimumRating != null) {
                val r = program.rating ?: continue
                if (r < filterState.minimumRating) continue
            }
            val matchingAirings = program.allAirings.filter { airing ->
                matchesAiringLocalTimeFilter(
                    airing = airing,
                    timeFilter = filterState.timeFilter,
                    customStartHour = filterState.customStartHour,
                    customEndHour = filterState.customEndHour,
                    includeEndedToday = filterState.includeEndedToday,
                    now = now,
                    zoneId = zoneId
                )
            }
            if (matchingAirings.isNotEmpty()) {
                filteredPrograms.add(reanchorProgramToAirings(program, matchingAirings, now))
            }
        }

        val scoredFiltered = filteredPrograms.map { program ->
            scoreProgramInternal(
                program = program,
                now = now,
                zoneId = zoneId,
                bookmarkedIds = bookmarkedIds,
                preferredGenresLower = preferredGenresLower
            )
        }
        val sortedFiltered = sortPrograms(scoredFiltered, filterState.sortOption)

        // Curated shelves reflect language/country/genre/search filters and exclude ended airings
        val shelfCandidates = ArrayList<RecommendedProgram>(localeScopedPrograms.size)
        for (program in localeScopedPrograms) {
            if (!matchesGenreAndSearch(program, filterState)) continue
            val activeAirings = program.allAirings.filter { !it.hasEndedAt(now) }
            if (activeAirings.isEmpty()) continue
            val activeProgram = reanchorProgramToAirings(program, activeAirings, now)
            shelfCandidates.add(
                scoreProgramInternal(
                    program = activeProgram,
                    now = now,
                    zoneId = zoneId,
                    bookmarkedIds = bookmarkedIds,
                    preferredGenresLower = preferredGenresLower
                )
            )
        }

        val topRecommended = topK(shelfCandidates, 12, RECOMMENDED_COMPARATOR)

        val onNowAndSoonCandidates = shelfCandidates.filter { rec ->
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

        val ratedCandidates = shelfCandidates.filter { it.program.rating != null }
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
            totalTodayCount = uniqueTodayAll.size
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

    /**
     * Groups repeated broadcasts of the same show/movie across multiple channels and broadcast
     * times into a single [TvProgram] whose [TvProgram.airings] lists every channel & local time
     * slot, while merging the richest metadata (ratings, IMDb/RT scores, description, poster, cast).
     */
    fun groupDuplicatePrograms(
        programs: List<TvProgram>,
        now: Instant
    ): List<TvProgram> {
        if (programs.size <= 1) return programs

        val bucketsByTitle = LinkedHashMap<String, MutableList<TvProgram>>(programs.size)
        for (program in programs) {
            val key = normalizedTitleGroupKey(program)
            bucketsByTitle.getOrPut(key) { ArrayList(2) }.add(program)
        }

        val result = ArrayList<TvProgram>(bucketsByTitle.size)
        for (bucket in bucketsByTitle.values) {
            if (bucket.size == 1) {
                result.add(bucket[0])
                continue
            }
            // Only split a title bucket if explicit release years differ by > 2 years (e.g. Dune 1984 vs 2021)
            val distinctYears = bucket.mapNotNull { it.releaseYear }.distinct().sorted()
            if (distinctYears.size >= 2 && (distinctYears.last() - distinctYears.first()) > 2) {
                val subGroups = LinkedHashMap<Int?, MutableList<TvProgram>>()
                for (p in bucket) {
                    subGroups.getOrPut(p.releaseYear) { ArrayList(2) }.add(p)
                }
                for (sub in subGroups.values) {
                    result.add(mergeProgramGroup(sub, now))
                }
            } else {
                result.add(mergeProgramGroup(bucket, now))
            }
        }
        return result
    }

    fun isProgramBookmarked(program: TvProgram, bookmarkedIds: Set<String>): Boolean {
        if (bookmarkedIds.isEmpty()) return false
        if (program.id in bookmarkedIds) return true
        return program.airings.any { it.programId in bookmarkedIds }
    }

    private fun mergeProgramGroup(group: List<TvProgram>, now: Instant): TvProgram {
        if (group.size == 1) return group[0]

        // Collect and deduplicate all airings across channels (merging HD/FHD/4K channel duplicates)
        val airingBySlot = LinkedHashMap<String, ProgramAiring>(group.size)
        for (p in group) {
            for (airing in p.allAirings) {
                val channelKey = normalizeChannelKey(airing.channelName)
                val slotKey = "${channelKey}_${airing.startTime.epochSecond}_${airing.endTime.epochSecond}"
                airingBySlot.putIfAbsent(slotKey, airing)
            }
        }

        val sortedAirings = sortAirings(airingBySlot.values, now)
        val primaryAiring = sortedAirings.first()

        // Pick the richest metadata across all grouped broadcasts
        val richest = group.maxBy { programMetadataRichness(it) }
        val bestImdb = group.mapNotNull { it.imdbRating }.maxOrNull()
        val bestRt = group.mapNotNull { it.rottenTomatoesScore }.maxOrNull()
        val bestImdbId = group.firstNotNullOfOrNull { it.imdbId }
        val bestEpgRating = group.filter { it.ratingSource == "EPG" }.mapNotNull { it.rating }.maxOrNull()
        val bestRating = bestEpgRating
            ?: TvProgram.combineExternalRating(bestImdb, bestRt)
            ?: group.mapNotNull { it.rating }.maxOrNull()
        val bestRatingSource = when {
            bestEpgRating != null -> "EPG"
            else -> TvProgram.formatRatingSource(bestImdb, bestRt) ?: richest.ratingSource
        }

        val bestDescription = group.mapNotNull { it.description?.takeIf { d -> d.isNotBlank() } }
            .maxByOrNull { it.length }
        val bestSubTitle = richest.subTitle ?: group.firstNotNullOfOrNull { it.subTitle?.takeIf { s -> s.isNotBlank() } }
        val bestPoster = group.firstNotNullOfOrNull { p ->
            p.posterUrl?.takeIf { it.isNotBlank() && it != p.channelIconUrl }
        } ?: richest.posterUrl ?: primaryAiring.channelIconUrl

        val mergedGenres = group.flatMap { it.genres }
            .filter { it.isNotBlank() }
            .distinct()
            .let { list ->
                val specific = list.filter { !it.equals("General", ignoreCase = true) }
                specific.ifEmpty { list.ifEmpty { listOf("General") } }
            }

        val bestLanguageProg = group.firstOrNull { it.language.isNotBlank() && it.language != "Unknown" } ?: richest
        val bestCountryProg = group.firstOrNull { it.country.isNotBlank() && it.country != "International" } ?: richest

        return richest.copy(
            id = primaryAiring.programId,
            channelId = primaryAiring.channelId,
            channelName = primaryAiring.channelName,
            channelIconUrl = primaryAiring.channelIconUrl,
            startTime = primaryAiring.startTime,
            endTime = primaryAiring.endTime,
            subTitle = bestSubTitle,
            description = bestDescription,
            genres = mergedGenres,
            language = bestLanguageProg.language,
            languageCode = bestLanguageProg.languageCode,
            country = bestCountryProg.country,
            countryCode = bestCountryProg.countryCode,
            rating = bestRating,
            imdbRating = bestImdb,
            rottenTomatoesScore = bestRt,
            imdbId = bestImdbId,
            ratingSource = bestRatingSource,
            parentalRating = richest.parentalRating ?: group.firstNotNullOfOrNull { it.parentalRating },
            posterUrl = bestPoster,
            releaseYear = richest.releaseYear ?: group.firstNotNullOfOrNull { it.releaseYear },
            episodeNum = richest.episodeNum ?: group.firstNotNullOfOrNull { it.episodeNum },
            directors = group.flatMap { it.directors }.distinct().take(3),
            actors = group.flatMap { it.actors }.distinct().take(5),
            isPremiere = group.any { it.isPremiere },
            isNew = group.any { it.isNew },
            airings = sortedAirings
        )
    }

    private fun reanchorProgramToAirings(
        program: TvProgram,
        matchingAirings: List<ProgramAiring>,
        now: Instant
    ): TvProgram {
        val sorted = if (matchingAirings.size <= 1) matchingAirings else sortAirings(matchingAirings, now)
        val primary = sorted.first()
        if (primary.programId == program.id &&
            primary.startTime == program.startTime &&
            primary.endTime == program.endTime &&
            primary.channelName == program.channelName &&
            sorted.size == program.allAirings.size
        ) {
            return program
        }
        return program.copy(
            id = primary.programId,
            channelId = primary.channelId,
            channelName = primary.channelName,
            channelIconUrl = primary.channelIconUrl,
            startTime = primary.startTime,
            endTime = primary.endTime,
            airings = sorted
        )
    }

    private fun sortAirings(airings: Collection<ProgramAiring>, now: Instant): List<ProgramAiring> {
        return airings.sortedWith(
            compareBy<ProgramAiring> {
                when {
                    it.isAiringAt(now) -> 0
                    !it.hasEndedAt(now) -> 1
                    else -> 2
                }
            }
                .thenBy {
                    if (it.hasEndedAt(now)) -it.endTime.epochSecond else it.startTime.epochSecond
                }
                .thenBy { it.channelName.lowercase() }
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
            if (!matchesLanguageAndCountry(p, filterState)) return@filter false
            if (!matchesGenreAndSearch(p, filterState)) return@filter false

            if (filterState.minimumRating != null) {
                val r = p.rating ?: return@filter false
                if (r < filterState.minimumRating) return@filter false
            }

            p.allAirings.any { airing ->
                matchesAiringLocalTimeFilter(
                    airing = airing,
                    timeFilter = filterState.timeFilter,
                    customStartHour = filterState.customStartHour,
                    customEndHour = filterState.customEndHour,
                    includeEndedToday = filterState.includeEndedToday,
                    now = now,
                    zoneId = zoneId
                )
            }
        }
    }

    private fun matchesLanguageAndCountry(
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
        return true
    }

    private fun matchesGenreAndSearch(
        program: TvProgram,
        filterState: ProgramFilterState
    ): Boolean {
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
                program.allAirings.any { it.channelName.lowercase().contains(q) } ||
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
        return program.allAirings.any { airing ->
            matchesAiringLocalTimeFilter(
                airing = airing,
                timeFilter = timeFilter,
                customStartHour = customStartHour,
                customEndHour = customEndHour,
                includeEndedToday = includeEndedToday,
                now = now,
                zoneId = zoneId
            )
        }
    }

    private fun matchesAiringLocalTimeFilter(
        airing: ProgramAiring,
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
                includeEndedToday || !airing.hasEndedAt(now)
            }
            LocalTimeFilter.ON_NOW -> {
                airing.isAiringAt(now)
            }
            LocalTimeFilter.NEXT_2_HOURS -> {
                val twoHoursAhead = now.plusSeconds(7200)
                !airing.hasEndedAt(now) && airing.startTime.isBefore(twoHoursAhead)
            }
            LocalTimeFilter.MORNING -> {
                overlapsLocalHourBand(airing.startTime, airing.endTime, localToday, zoneId, 6, 12)
            }
            LocalTimeFilter.AFTERNOON -> {
                overlapsLocalHourBand(airing.startTime, airing.endTime, localToday, zoneId, 12, 17)
            }
            LocalTimeFilter.EVENING -> {
                overlapsLocalHourBand(airing.startTime, airing.endTime, localToday, zoneId, 17, 22)
            }
            LocalTimeFilter.LATE_NIGHT -> {
                overlapsLocalHourBand(airing.startTime, airing.endTime, localToday, zoneId, 22, 24) ||
                    overlapsLocalHourBand(airing.startTime, airing.endTime, localToday, zoneId, 0, 6)
            }
            LocalTimeFilter.CUSTOM -> {
                val startH = customStartHour.coerceIn(0, 23)
                val endH = customEndHour.coerceIn(0, 24)
                when {
                    startH == endH -> true
                    startH < endH -> overlapsLocalHourBand(airing.startTime, airing.endTime, localToday, zoneId, startH, endH)
                    else -> {
                        // Overnight wrap window e.g. 22:00 -> 02:00
                        overlapsLocalHourBand(airing.startTime, airing.endTime, localToday, zoneId, startH, 24) ||
                            overlapsLocalHourBand(airing.startTime, airing.endTime, localToday, zoneId, 0, endH)
                    }
                }
            }
        }
    }

    private fun overlapsLocalHourBand(
        startTime: Instant,
        endTime: Instant,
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
        return endTime.isAfter(windowStart) && startTime.isBefore(windowEnd)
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
        val isBookmarked = isProgramBookmarked(program, bookmarkedIds)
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

    /**
     * Extracts a deduplicated list of channels from [allPrograms], merging duplicate channel feeds
     * (such as HD / FHD / UHD / 4K / SD / HEVC / VIP / RAW variants or overlapping EPG sources)
     * under a single canonical [ChannelOption] sorted alphabetically.
     */
    fun extractDeduplicatedChannels(
        allPrograms: List<TvProgram>,
        now: Instant = Instant.now()
    ): List<ChannelOption> {
        if (allPrograms.isEmpty()) return emptyList()

        val upcoming = allPrograms.filter { !it.hasEndedAt(now) }
        val sourceList = upcoming.ifEmpty { allPrograms }

        class ChannelAccumulator(val channelKey: String) {
            val rawNames = HashMap<String, Int>(4)
            val rawIdentities = HashSet<String>(4)
            val uniqueSlotKeys = HashSet<String>(16)
            var iconUrl: String? = null
            var language: String = "Unknown"
            var country: String = "International"
            var currentProgramTitle: String? = null
        }

        val keyCache = HashMap<String, String>(256)
        val buckets = LinkedHashMap<String, ChannelAccumulator>(256)

        for (p in sourceList) {
            val rawName = p.channelName.trim()
            if (rawName.isBlank()) continue
            val key = keyCache.getOrPut(rawName) { normalizeChannelKey(rawName) }
            if (key.isBlank()) continue

            val acc = buckets.getOrPut(key) { ChannelAccumulator(key) }
            acc.rawNames[rawName] = (acc.rawNames[rawName] ?: 0) + 1
            acc.rawIdentities.add("${p.channelId.trim().lowercase()}|${rawName.lowercase()}")

            // Count distinct broadcast slots (10-minute bucket + title) so duplicate feeds don't inflate counts
            val slotBucket = p.startTime.epochSecond / 600L
            acc.uniqueSlotKeys.add("${slotBucket}_${normalizedTitleGroupKey(p)}")

            if (acc.iconUrl == null && !p.channelIconUrl.isNullOrBlank()) {
                acc.iconUrl = p.channelIconUrl
            }
            if (acc.language == "Unknown" && p.language.isNotBlank() && p.language != "Unknown") {
                acc.language = p.language
            }
            if (acc.country == "International" && p.country.isNotBlank() && p.country != "International") {
                acc.country = p.country
            }
            if (acc.currentProgramTitle == null && p.isAiringAt(now)) {
                acc.currentProgramTitle = p.title
            }
        }

        return buckets.values
            .map { acc ->
                val canonicalName = chooseCanonicalChannelName(acc.rawNames)
                ChannelOption(
                    channelKey = acc.channelKey,
                    displayName = canonicalName,
                    iconUrl = acc.iconUrl,
                    language = acc.language,
                    country = acc.country,
                    upcomingCount = acc.uniqueSlotKeys.size,
                    mergedVariants = acc.rawIdentities.size.coerceAtLeast(1),
                    currentProgramTitle = acc.currentProgramTitle
                )
            }
            .sortedBy { it.displayName.lowercase() }
    }

    /**
     * Builds deduplicated chronological timelines of live and upcoming shows for each selected
     * deduplicated channel key in [selectedChannelKeys].
     */
    fun buildChannelTimelines(
        allPrograms: List<TvProgram>,
        selectedChannelKeys: Set<String>,
        availableChannels: List<ChannelOption>? = null,
        bookmarkedIds: Set<String> = emptySet(),
        preferredGenres: Set<String> = emptySet(),
        now: Instant = Instant.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        maxShowsPerChannel: Int = 24
    ): List<ChannelTimeline> {
        if (selectedChannelKeys.isEmpty() || allPrograms.isEmpty()) return emptyList()

        val resolvedChannels = availableChannels ?: extractDeduplicatedChannels(allPrograms, now)
        val channelByKey = resolvedChannels.associateBy { it.channelKey }
        val keyCache = HashMap<String, String>(256)
        val rawBySelectedKey = LinkedHashMap<String, MutableList<TvProgram>>(selectedChannelKeys.size)

        for (p in allPrograms) {
            if (p.hasEndedAt(now)) continue
            val rawName = p.channelName.trim()
            if (rawName.isBlank()) continue
            val key = keyCache.getOrPut(rawName) { normalizeChannelKey(rawName) }
            if (key in selectedChannelKeys) {
                rawBySelectedKey.getOrPut(key) { ArrayList(16) }.add(p)
            }
        }

        val preferredGenresLower = if (preferredGenres.isEmpty()) {
            emptySet()
        } else {
            preferredGenres.map { it.lowercase() }.toHashSet()
        }

        val timelines = ArrayList<ChannelTimeline>(rawBySelectedKey.size)
        for ((key, rawShows) in rawBySelectedKey) {
            val channelOption = channelByKey[key] ?: ChannelOption(
                channelKey = key,
                displayName = cleanChannelDisplayName(rawShows.first().channelName),
                iconUrl = rawShows.firstNotNullOfOrNull { it.channelIconUrl },
                upcomingCount = rawShows.size
            )
            val dedupedShows = deduplicateTimelineShows(
                rawShows = rawShows,
                canonicalChannelName = channelOption.displayName,
                now = now
            ).take(maxShowsPerChannel)

            val scoredTimeline = dedupedShows.map { show ->
                scoreProgramInternal(
                    program = show,
                    now = now,
                    zoneId = zoneId,
                    bookmarkedIds = bookmarkedIds,
                    preferredGenresLower = preferredGenresLower
                )
            }

            if (scoredTimeline.isNotEmpty()) {
                timelines.add(
                    ChannelTimeline(
                        channel = channelOption.copy(
                            upcomingCount = dedupedShows.size,
                            currentProgramTitle = dedupedShows.firstOrNull { it.isAiringAt(now) }?.title
                                ?: channelOption.currentProgramTitle
                        ),
                        programs = scoredTimeline
                    )
                )
            }
        }

        return timelines.sortedBy { it.channel.displayName.lowercase() }
    }

    /**
     * Deduplicates overlapping or repeated broadcasts coming from duplicate channel variants
     * (e.g., HBO HD and HBO FHD) on a single channel's timeline, preserving chronological order
     * and keeping the richest metadata for each broadcast slot.
     */
    private fun deduplicateTimelineShows(
        rawShows: List<TvProgram>,
        canonicalChannelName: String,
        now: Instant
    ): List<TvProgram> {
        if (rawShows.isEmpty()) return emptyList()

        val sorted = rawShows.sortedWith(
            compareBy<TvProgram> { it.startTime }
                .thenByDescending { programMetadataRichness(it) }
                .thenBy { it.endTime }
        )

        val clusters = ArrayList<MutableList<TvProgram>>(sorted.size)
        val clusterTitleKeys = ArrayList<String>(sorted.size)

        for (show in sorted) {
            val showTitleKey = normalizedTitleGroupKey(show)
            var matchedIndex = -1

            // Check recent clusters (since sorted by startTime, duplicates are adjacent or very close)
            for (i in clusters.indices.reversed()) {
                val anchor = clusters[i][0]
                val startDiffSec = abs(show.startTime.epochSecond - anchor.startTime.epochSecond)
                if (startDiffSec > 600L) break

                val endDiffSec = abs(show.endTime.epochSecond - anchor.endTime.epochSecond)
                val sameTitleNearStart = showTitleKey == clusterTitleKeys[i] && startDiffSec <= 600L
                val sameExactSlot = startDiffSec <= 120L && endDiffSec <= 120L

                if (sameTitleNearStart || sameExactSlot) {
                    matchedIndex = i
                    break
                }
            }

            if (matchedIndex >= 0) {
                clusters[matchedIndex].add(show)
            } else {
                clusters.add(mutableListOf(show))
                clusterTitleKeys.add(showTitleKey)
            }
        }

        return clusters.map { cluster ->
            val merged = if (cluster.size == 1) cluster[0] else mergeProgramGroup(cluster, now)
            // Keep single clean channel slot representation for this channel timeline entry
            val cleanAiring = ProgramAiring(
                programId = merged.id,
                channelId = merged.channelId,
                channelName = canonicalChannelName,
                channelIconUrl = merged.channelIconUrl,
                startTime = merged.startTime,
                endTime = merged.endTime
            )
            merged.copy(
                channelName = canonicalChannelName,
                airings = listOf(cleanAiring)
            )
        }.sortedBy { it.startTime }
    }

    companion object {
        private val REGEX_LEADING_NOISE = Regex("(?i)^(?:NEW|LIVE|PREMIERE|REPEAT|ENCORE|MOVIE|FILM)\\s*[:\\-]\\s*")
        private val REGEX_TAG_NOISE = Regex("(?i)\\s*(\\[[^\\]]*]|\\((?:HD|SD|4K|UHD|R|Repeat|Live|New|Premiere|CC|Sub|Dub|19\\d{2}|20\\d{2})\\))")
        private val REGEX_NON_ALNUM = Regex("[^\\p{L}\\p{Nd}]+")
        private val REGEX_COMBINING_MARKS = Regex("\\p{InCombiningDiacriticalMarks}+")

        private val REGEX_CHANNEL_BRACKET_TAG = Regex(
            "(?i)\\s*(?:\\[(?:HD|FHD|UHD|4K|8K|SD|HQ|HEVC|H\\.?265|H\\.?264|1080P|720P|50FPS|60FPS|RAW|VIP|BACKUP|BK|ALT|LOW|HIGH|STREAM|FEED|MULTI|SUB|DUB)[^\\]]*]|\\((?:HD|FHD|UHD|4K|8K|SD|HQ|HEVC|H\\.?265|H\\.?264|1080P|720P|50FPS|60FPS|RAW|VIP|BACKUP|BK|ALT|LOW|HIGH|STREAM|FEED)\\))"
        )
        private val REGEX_CHANNEL_QUALITY_WORD = Regex(
            "(?i)(?:^|[\\s|:/\\-•]+)(?:UHD|FHD|HD|SD|HQ|4K|8K|HEVC|H\\.?265|H\\.?264|1080P|720P|50FPS|60FPS|RAW|VIP|BACKUP)(?=$|[\\s|:/\\-•]+)"
        )
        private val REGEX_CHANNEL_TRAILING_SEPS = Regex("[\\s|:/\\-•]+$")
        private val REGEX_CHANNEL_LEADING_SEPS = Regex("^[\\s|:/\\-•]+")
        private val REGEX_CHANNEL_MULTI_SPACE = Regex("\\s{2,}")
        private val REGEX_CHANNEL_NON_ALNUM_KEEP_PLUS = Regex("[^\\p{L}\\p{Nd}+]+")

        /**
         * Strips stream/quality clutter (HD, FHD, UHD, 4K, SD, HEVC, RAW, VIP, [HD], (SD), etc.)
         * to produce a clean human-readable canonical channel name while keeping timeshifts like "+1".
         */
        fun cleanChannelDisplayName(name: String): String {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) return ""
            var cleaned = trimmed
                .replace(REGEX_CHANNEL_BRACKET_TAG, " ")
                .replace(REGEX_CHANNEL_QUALITY_WORD, " ")
                .replace(REGEX_CHANNEL_LEADING_SEPS, "")
                .replace(REGEX_CHANNEL_TRAILING_SEPS, "")
                .replace(REGEX_CHANNEL_MULTI_SPACE, " ")
                .trim()
            // Second pass in case two quality tags were adjacent (e.g. "HBO FHD HEVC")
            cleaned = cleaned
                .replace(REGEX_CHANNEL_QUALITY_WORD, " ")
                .replace(REGEX_CHANNEL_LEADING_SEPS, "")
                .replace(REGEX_CHANNEL_TRAILING_SEPS, "")
                .replace(REGEX_CHANNEL_MULTI_SPACE, " ")
                .trim()
            return cleaned.ifEmpty { trimmed }
        }

        /**
         * Produces a stable deduplication key for a channel name so variants such as
         * "HBO", "HBO HD", "HBO [FHD]", and "HBO 4K" collapse into the same key ("hbo"),
         * while distinct channels like "HBO 2" or "HBO +1" remain separate.
         */
        fun normalizeChannelKey(name: String): String {
            val clean = cleanChannelDisplayName(name)
            val decomposed = Normalizer.normalize(clean, Normalizer.Form.NFD)
                .replace(REGEX_COMBINING_MARKS, "")
            val normalized = decomposed.lowercase()
                .replace("&", " and ")
                .replace(REGEX_CHANNEL_NON_ALNUM_KEEP_PLUS, " ")
                .trim()
            return normalized.ifEmpty { name.trim().lowercase() }
        }

        private fun chooseCanonicalChannelName(rawNames: Map<String, Int>): String {
            // Prefer the most frequent cleaned name (tie-break by shortest clean name, then alphabetical)
            val cleanCounts = LinkedHashMap<String, Int>(rawNames.size)
            for ((raw, count) in rawNames) {
                val cleaned = cleanChannelDisplayName(raw)
                if (cleaned.isNotBlank()) {
                    cleanCounts[cleaned] = (cleanCounts[cleaned] ?: 0) + count
                }
            }
            return cleanCounts.entries
                .sortedWith(
                    compareByDescending<Map.Entry<String, Int>> { it.value }
                        .thenBy { it.key.length }
                        .thenBy { it.key.lowercase() }
                )
                .firstOrNull()?.key
                ?: rawNames.keys.firstOrNull().orEmpty()
        }

        internal fun normalizedTitleGroupKey(program: TvProgram): String {
            val cleaned = program.title.trim()
                .replace(REGEX_LEADING_NOISE, "")
                .replace(REGEX_TAG_NOISE, "")
            val decomposed = Normalizer.normalize(cleaned, Normalizer.Form.NFD)
                .replace(REGEX_COMBINING_MARKS, "")
            val normalized = decomposed.lowercase()
                .replace("&", " and ")
                .replace(REGEX_NON_ALNUM, " ")
                .trim()
            return normalized.ifEmpty { program.id }
        }

        private fun programMetadataRichness(p: TvProgram): Int {
            var score = 0
            if (p.rating != null) score += 5
            if (p.imdbRating != null) score += 3
            if (p.rottenTomatoesScore != null) score += 3
            if (!p.description.isNullOrBlank()) score += 4
            if (!p.posterUrl.isNullOrBlank() && p.posterUrl != p.channelIconUrl) score += 3
            if (p.genres.any { it != "General" }) score += 2
            if (p.country != "International") score += 1
            if (p.language != "Unknown") score += 1
            if (p.directors.isNotEmpty() || p.actors.isNotEmpty()) score += 2
            if (p.releaseYear != null) score += 1
            return score
        }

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
