package com.epgtoday.tv.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.epgtoday.tv.data.EpgRepository
import com.epgtoday.tv.data.MultiSourceSyncProgress
import com.epgtoday.tv.data.PreferencesStore
import com.epgtoday.tv.data.RatingEnricher
import com.epgtoday.tv.data.SourceSyncPhase
import com.epgtoday.tv.data.SourceSyncProgress
import com.epgtoday.tv.domain.AvailableFilterFacets
import com.epgtoday.tv.domain.RecommendationEngine
import com.epgtoday.tv.domain.TodayRecommendationsBundle
import com.epgtoday.tv.model.ChannelOption
import com.epgtoday.tv.model.ChannelTimeline
import com.epgtoday.tv.model.EpgSource
import com.epgtoday.tv.model.LocalTimeFilter
import com.epgtoday.tv.model.ProgramFilterState
import com.epgtoday.tv.model.RecommendedProgram
import com.epgtoday.tv.model.SortOption
import com.epgtoday.tv.model.TvProgram
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

enum class TvDestination(val label: String) {
    HOME("Today"),
    CHANNELS("Channels"),
    BROWSE("Filter & Sort"),
    SOURCES("EPG Links"),
    WATCHLIST("Watchlist")
}

data class SyncProgressSummary(
    val completedFeeds: Int,
    val totalFeeds: Int,
    val bytesRead: Long,
    val totalBytes: Long?,
    val channelsFound: Int,
    val programsFound: Int,
    val programsScanned: Int,
    val activeFeedName: String? = null
) {
    val fraction: Float?
        get() = totalBytes?.takeIf { it > 0L }?.let { (bytesRead.toFloat() / it.toFloat()).coerceIn(0f, 1f) }
}

data class MainUiState(
    val isLoading: Boolean = true,
    val isSyncing: Boolean = false,
    val isEnrichingRatings: Boolean = false,
    val syncProgress: SyncProgressSummary? = null,
    val sourceProgress: Map<String, SourceSyncProgress> = emptyMap(),
    val currentDestination: TvDestination = TvDestination.HOME,
    val sources: List<EpgSource> = emptyList(),
    val omdbApiKey: String = "",
    val filterState: ProgramFilterState = ProgramFilterState(),
    val bundle: TodayRecommendationsBundle = TodayRecommendationsBundle(
        heroSpotlight = null,
        topRecommended = emptyList(),
        onNowAndSoon = emptyList(),
        topRatedToday = emptyList(),
        filteredAndSorted = emptyList(),
        facets = AvailableFilterFacets(emptyList(), emptyList(), emptyList()),
        totalTodayCount = 0
    ),
    val availableChannels: List<ChannelOption> = emptyList(),
    val selectedChannelKeys: Set<String> = emptySet(),
    val channelSearchQuery: String = "",
    val channelTimelines: List<ChannelTimeline> = emptyList(),
    val bookmarkedPrograms: List<RecommendedProgram> = emptyList(),
    val selectedProgram: RecommendedProgram? = null,
    val totalChannels: Int = 0,
    val now: Instant = Instant.now(),
    val localZoneId: ZoneId = ZoneId.systemDefault(),
    val statusBanner: String? = null,
    val statusBannerIsSourceError: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val preferencesStore = PreferencesStore(application)
    private val repository = EpgRepository()
    private val ratingEnricher = RatingEnricher(
        cacheFile = File(application.cacheDir, "watchit_ratings_cache.json")
    )
    private val engine = RecommendationEngine()

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    @Volatile
    private var cachedRawPrograms: List<TvProgram> = emptyList()
    @Volatile
    private var cachedChannelsSourceRef: List<TvProgram>? = null
    @Volatile
    private var cachedAvailableChannels: List<ChannelOption> = emptyList()
    private var bookmarkedIds: Set<String> = emptySet()
    private var preferredGenres: Set<String> = emptySet()
    @Volatile
    private var omdbApiKey: String = ""

    private var syncJob: Job? = null
    private var enrichJob: Job? = null
    private var detailEnrichJob: Job? = null
    private var recomputeJob: Job? = null
    private var lastRecomputeEndMs: Long = 0L

    init {
        viewModelScope.launch {
            // Observe bookmarks, preferred genres, and optional OMDb API key
            launch {
                preferencesStore.bookmarksFlow.collect { ids ->
                    bookmarkedIds = ids
                    recomputeRecommendations(forceImmediate = true)
                }
            }
            launch {
                preferencesStore.preferredGenresFlow.collect { genres ->
                    preferredGenres = genres
                    recomputeRecommendations(forceImmediate = true)
                }
            }
            launch {
                preferencesStore.omdbApiKeyFlow.collect { key ->
                    omdbApiKey = key
                    _uiState.update { it.copy(omdbApiKey = key) }
                }
            }
            launch {
                preferencesStore.selectedChannelsFlow.collect { savedChannels ->
                    if (savedChannels != _uiState.value.selectedChannelKeys) {
                        _uiState.update { it.copy(selectedChannelKeys = savedChannels) }
                        recomputeRecommendations(forceImmediate = true)
                    }
                }
            }
            // Live local clock ticker every 30s so "On Now", progress bars, and local time stay accurate
            launch {
                while (true) {
                    delay(30_000L)
                    _uiState.update { it.copy(now = Instant.now(), localZoneId = ZoneId.systemDefault()) }
                    if (!_uiState.value.isSyncing) {
                        recomputeRecommendations(forceImmediate = true)
                    }
                }
            }

            // Initial load of saved EPG sources — unlock the UI immediately so streaming updates appear live
            val savedSources = preferencesStore.sourcesFlow.first()
            _uiState.update { it.copy(isLoading = false, sources = savedSources) }
            syncAllSources(savedSources)
        }
    }

    fun selectDestination(destination: TvDestination) {
        _uiState.update { it.copy(currentDestination = destination) }
    }

    fun openProgramDetails(recommended: RecommendedProgram) {
        _uiState.update { it.copy(selectedProgram = recommended) }
        // If this broadcast has no rating from EPG yet, look up IMDb & Rotten Tomatoes on demand!
        if (recommended.program.rating == null) {
            detailEnrichJob?.cancel()
            detailEnrichJob = viewModelScope.launch(Dispatchers.Default) {
                val enriched = ratingEnricher.enrichSingleProgram(recommended.program, omdbApiKey)
                if (enriched.rating != null) {
                    cachedRawPrograms = ratingEnricher.applyCachedRatings(cachedRawPrograms)
                    recomputeRecommendations(forceImmediate = true)
                }
            }
        }
    }

    fun closeProgramDetails() {
        detailEnrichJob?.cancel()
        _uiState.update { it.copy(selectedProgram = null) }
    }

    fun toggleLanguage(language: String) {
        _uiState.update { state ->
            val current = state.filterState.selectedLanguages
            val next = if (language in current) current - language else current + language
            state.copy(filterState = state.filterState.copy(selectedLanguages = next))
        }
        recomputeRecommendations(forceImmediate = true, enrichFilteredAfter = true)
    }

    fun clearLanguages() {
        if (_uiState.value.filterState.selectedLanguages.isEmpty()) return
        _uiState.update { state ->
            state.copy(filterState = state.filterState.copy(selectedLanguages = emptySet()))
        }
        recomputeRecommendations(forceImmediate = true)
    }

    fun toggleCountry(country: String) {
        _uiState.update { state ->
            val current = state.filterState.selectedCountries
            val next = if (country in current) current - country else current + country
            state.copy(filterState = state.filterState.copy(selectedCountries = next))
        }
        recomputeRecommendations(forceImmediate = true, enrichFilteredAfter = true)
    }

    fun clearCountries() {
        if (_uiState.value.filterState.selectedCountries.isEmpty()) return
        _uiState.update { state ->
            state.copy(filterState = state.filterState.copy(selectedCountries = emptySet()))
        }
        recomputeRecommendations(forceImmediate = true)
    }

    fun toggleGenre(genre: String) {
        _uiState.update { state ->
            val current = state.filterState.selectedGenres
            val next = if (genre in current) current - genre else current + genre
            state.copy(filterState = state.filterState.copy(selectedGenres = next))
        }
        recomputeRecommendations(forceImmediate = true, enrichFilteredAfter = true)
    }

    fun clearGenres() {
        if (_uiState.value.filterState.selectedGenres.isEmpty()) return
        _uiState.update { state ->
            state.copy(filterState = state.filterState.copy(selectedGenres = emptySet()))
        }
        recomputeRecommendations(forceImmediate = true)
    }

    fun setChannelSearchQuery(query: String) {
        _uiState.update { it.copy(channelSearchQuery = query) }
    }

    fun toggleChannelSelection(channelKey: String) {
        val current = _uiState.value.selectedChannelKeys
        val next = if (channelKey in current) current - channelKey else current + channelKey
        _uiState.update { it.copy(selectedChannelKeys = next) }
        viewModelScope.launch {
            preferencesStore.saveSelectedChannels(next)
        }
        recomputeRecommendations(forceImmediate = true, enrichChannelTimelinesAfter = channelKey in next)
    }

    fun clearSelectedChannels() {
        if (_uiState.value.selectedChannelKeys.isEmpty()) return
        _uiState.update { it.copy(selectedChannelKeys = emptySet(), channelTimelines = emptyList()) }
        viewModelScope.launch {
            preferencesStore.saveSelectedChannels(emptySet())
        }
    }

    fun showStatusBanner(message: String) {
        _uiState.update {
            it.copy(
                statusBanner = message,
                statusBannerIsSourceError = false
            )
        }
    }

    fun setTimeFilter(timeFilter: LocalTimeFilter) {
        _uiState.update { state ->
            state.copy(filterState = state.filterState.copy(timeFilter = timeFilter))
        }
        recomputeRecommendations(forceImmediate = true, enrichFilteredAfter = true)
    }

    fun adjustCustomHours(startHour: Int, endHour: Int) {
        _uiState.update { state ->
            state.copy(
                filterState = state.filterState.copy(
                    timeFilter = LocalTimeFilter.CUSTOM,
                    customStartHour = startHour.coerceIn(0, 23),
                    customEndHour = endHour.coerceIn(0, 24)
                )
            )
        }
        recomputeRecommendations(forceImmediate = true)
    }

    fun toggleIncludeEndedToday() {
        _uiState.update { state ->
            state.copy(
                filterState = state.filterState.copy(
                    includeEndedToday = !state.filterState.includeEndedToday
                )
            )
        }
        recomputeRecommendations(forceImmediate = true)
    }

    fun setMinimumRating(minRating: Double?) {
        _uiState.update { state ->
            state.copy(filterState = state.filterState.copy(minimumRating = minRating))
        }
        recomputeRecommendations(forceImmediate = true)
    }

    fun setSearchQuery(query: String) {
        _uiState.update { state ->
            state.copy(filterState = state.filterState.copy(searchQuery = query))
        }
        recomputeRecommendations(forceImmediate = true, enrichFilteredAfter = query.trim().length >= 3)
    }

    fun setSortOption(sortOption: SortOption) {
        _uiState.update { state ->
            state.copy(filterState = state.filterState.copy(sortOption = sortOption))
        }
        recomputeRecommendations(forceImmediate = true)
    }

    fun clearAllFilters() {
        _uiState.update { state ->
            state.copy(
                filterState = ProgramFilterState(sortOption = state.filterState.sortOption)
            )
        }
        recomputeRecommendations(forceImmediate = true)
    }

    fun toggleBookmark(programId: String) {
        val state = _uiState.value
        val matched = state.selectedProgram?.takeIf {
            it.program.id == programId || it.program.allAirings.any { a -> a.programId == programId }
        }
            ?: state.bundle.filteredAndSorted.firstOrNull {
                it.program.id == programId || it.program.allAirings.any { a -> a.programId == programId }
            }
            ?: state.bundle.topRecommended.firstOrNull {
                it.program.id == programId || it.program.allAirings.any { a -> a.programId == programId }
            }
            ?: state.channelTimelines.asSequence().flatMap { it.programs.asSequence() }.firstOrNull {
                it.program.id == programId || it.program.allAirings.any { a -> a.programId == programId }
            }
            ?: state.bookmarkedPrograms.firstOrNull {
                it.program.id == programId || it.program.allAirings.any { a -> a.programId == programId }
            }
        val groupIds = matched?.program?.allAirings?.map { it.programId }?.toSet() ?: setOf(programId)
        viewModelScope.launch {
            preferencesStore.toggleBookmarkGroup(programId, groupIds)
        }
    }

    fun saveOmdbApiKey(apiKey: String) {
        val clean = apiKey.trim()
        viewModelScope.launch {
            preferencesStore.saveOmdbApiKey(clean)
            omdbApiKey = clean
            _uiState.update {
                it.copy(
                    omdbApiKey = clean,
                    statusBanner = if (clean.isNotEmpty()) {
                        "Saved OMDb API key — enriching unrated shows with IMDb & Rotten Tomatoes scores."
                    } else {
                        "Cleared OMDb API key — using free built-in IMDb & Rotten Tomatoes lookup."
                    },
                    statusBannerIsSourceError = false
                )
            }
            if (cachedRawPrograms.isNotEmpty() && !_uiState.value.isSyncing) {
                launchRatingEnrichment(cachedRawPrograms)
            }
        }
    }

    fun addEpgSource(name: String, url: String) {
        val normalizedUrl = normalizeSourceUrl(url) ?: return
        val cleanName = name.trim().ifBlank { defaultSourceName(normalizedUrl) }

        val newSource = EpgSource(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            url = normalizedUrl,
            enabled = true,
            isBuiltInSample = false
        )

        val updated = _uiState.value.sources + newSource
        saveAndSyncSources(updated, "Added EPG link: $cleanName")
    }

    fun updateEpgSource(sourceId: String, name: String, url: String) {
        val normalizedUrl = normalizeSourceUrl(url) ?: return
        val cleanName = name.trim().ifBlank { defaultSourceName(normalizedUrl) }

        val updated = _uiState.value.sources.map { src ->
            if (src.id == sourceId) {
                src.copy(
                    name = cleanName,
                    url = normalizedUrl,
                    enabled = true,
                    lastError = null
                )
            } else {
                src
            }
        }
        saveAndSyncSources(updated, "Updated EPG link: $cleanName")
    }

    fun retryEpgSource(sourceId: String) {
        val updated = _uiState.value.sources.map { src ->
            if (src.id == sourceId) {
                src.copy(enabled = true, lastError = null)
            } else {
                src
            }
        }
        saveAndSyncSources(updated)
    }

    fun toggleSourceEnabled(sourceId: String) {
        val updated = _uiState.value.sources.map { src ->
            if (src.id == sourceId) src.copy(enabled = !src.enabled) else src
        }
        saveAndSyncSources(updated)
    }

    fun removeEpgSource(sourceId: String) {
        val updated = _uiState.value.sources.filterNot { it.id == sourceId }
        saveAndSyncSources(updated, "Removed EPG link")
    }

    fun refreshAllSources() {
        syncAllSources(_uiState.value.sources)
    }

    fun cancelSync() {
        syncJob?.cancel()
        syncJob = null
        val loadedCount = cachedRawPrograms.size
        _uiState.update {
            it.copy(
                isLoading = false,
                isSyncing = false,
                syncProgress = null,
                sourceProgress = emptyMap(),
                statusBanner = if (loadedCount > 0) {
                    "Sync stopped — keeping $loadedCount programs loaded so far."
                } else {
                    "EPG sync stopped."
                },
                statusBannerIsSourceError = false
            )
        }
        recomputeRecommendations(forceImmediate = true)
        if (loadedCount > 0) {
            launchRatingEnrichment(cachedRawPrograms)
        }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(statusBanner = null, statusBannerIsSourceError = false) }
    }

    private fun normalizeSourceUrl(url: String): String? {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) return null
        return if (cleanUrl.startsWith("http://", ignoreCase = true) ||
            cleanUrl.startsWith("https://", ignoreCase = true) ||
            cleanUrl.startsWith("sample://", ignoreCase = true)
        ) {
            cleanUrl
        } else {
            "https://$cleanUrl"
        }
    }

    private fun defaultSourceName(normalizedUrl: String): String =
        normalizedUrl.substringAfter("://").substringBefore('/').ifBlank { "Custom EPG Feed" }

    private fun saveAndSyncSources(sources: List<EpgSource>, banner: String? = null) {
        viewModelScope.launch {
            preferencesStore.saveSources(sources)
            _uiState.update {
                it.copy(
                    sources = sources,
                    statusBanner = banner,
                    statusBannerIsSourceError = false
                )
            }
            syncAllSources(sources)
        }
    }

    private fun syncAllSources(sources: List<EpgSource>) {
        syncJob?.cancel()
        enrichJob?.cancel()
        syncJob = viewModelScope.launch(Dispatchers.Default) {
            val now = Instant.now()
            val zoneId = ZoneId.systemDefault()
            val enabledCount = sources.count { it.enabled }

            _uiState.update {
                it.copy(
                    isLoading = false,
                    isSyncing = enabledCount > 0,
                    isEnrichingRatings = false,
                    syncProgress = if (enabledCount > 0) {
                        SyncProgressSummary(
                            completedFeeds = 0,
                            totalFeeds = enabledCount,
                            bytesRead = 0L,
                            totalBytes = null,
                            channelsFound = 0,
                            programsFound = 0,
                            programsScanned = 0
                        )
                    } else null,
                    now = now,
                    localZoneId = zoneId
                )
            }

            try {
                var lastRawReference: List<TvProgram>? = null
                repository.streamFetchAndParseSources(sources, now = now, zoneId = zoneId)
                    .collect { progress ->
                        val hadProgramsBefore = cachedRawPrograms.isNotEmpty()
                        val rawChanged = progress.programs !== lastRawReference
                        if (rawChanged) {
                            lastRawReference = progress.programs
                            cachedRawPrograms = ratingEnricher.applyCachedRatings(progress.programs)
                        }

                        val summary = if (progress.isFinished) null else buildSyncSummary(progress)
                        val failedCount = if (progress.isFinished) {
                            progress.updatedSources.count { it.enabled && it.lastError != null }
                        } else {
                            0
                        }
                        val banner = if (progress.isFinished) {
                            when {
                                failedCount > 0 -> "$failedCount EPG source(s) had sync errors."
                                progress.programs.isEmpty() -> "No programs loaded. Enable or add an XMLTV EPG link."
                                progress.trimmedForMemory ->
                                    "Large EPG optimized for device memory — showing ${formatCompactCount(progress.programs.size)} live & upcoming shows from ${formatCompactCount(progress.totalProgramsInWindowSeen)} today across ${formatCompactCount(progress.totalChannels)} channels."
                                else -> null
                            }
                        } else {
                            _uiState.value.statusBanner
                        }
                        val isErrorBanner = if (progress.isFinished) {
                            failedCount > 0
                        } else {
                            _uiState.value.statusBannerIsSourceError
                        }

                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                isSyncing = !progress.isFinished,
                                syncProgress = summary,
                                sourceProgress = if (progress.isFinished) emptyMap() else progress.sourceProgress,
                                sources = progress.updatedSources,
                                totalChannels = progress.totalChannels,
                                statusBanner = banner,
                                statusBannerIsSourceError = isErrorBanner
                            )
                        }

                        if (progress.isFinished) {
                            preferencesStore.saveSources(progress.updatedSources)
                            recomputeRecommendations(forceImmediate = true)
                            if (cachedRawPrograms.any { it.rating == null }) {
                                launchRatingEnrichment(cachedRawPrograms)
                            }
                        } else if (rawChanged) {
                            val isFirstBatch = !hadProgramsBefore && cachedRawPrograms.isNotEmpty()
                            recomputeRecommendations(forceImmediate = isFirstBatch)
                        }
                    }
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    private fun launchRatingEnrichment(
        targetPrograms: List<TvProgram>,
        maxTitles: Int = 40
    ) {
        enrichJob?.cancel()
        enrichJob = viewModelScope.launch(Dispatchers.Default) {
            if (targetPrograms.none { it.rating == null }) return@launch
            _uiState.update { it.copy(isEnrichingRatings = true) }
            try {
                ratingEnricher.enrichUnratedPrograms(
                    programs = targetPrograms,
                    now = _uiState.value.now,
                    maxTitles = maxTitles,
                    omdbApiKey = omdbApiKey,
                    onProgress = {
                        val updated = ratingEnricher.applyCachedRatings(cachedRawPrograms)
                        if (updated !== cachedRawPrograms) {
                            cachedRawPrograms = updated
                            recomputeRecommendations(forceImmediate = false)
                        }
                    }
                )
                val finalUpdated = ratingEnricher.applyCachedRatings(cachedRawPrograms)
                if (finalUpdated !== cachedRawPrograms) {
                    cachedRawPrograms = finalUpdated
                    recomputeRecommendations(forceImmediate = true)
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                _uiState.update { it.copy(isEnrichingRatings = false) }
            }
        }
    }

    private fun buildSyncSummary(progress: MultiSourceSyncProgress): SyncProgressSummary {
        val enabledIds = progress.updatedSources.filter { it.enabled }.map { it.id }.toSet()
        val activeProgress = progress.sourceProgress.values.filter { it.sourceId in enabledIds }

        val bytesRead = activeProgress.sumOf { it.bytesRead }
        val nonError = activeProgress.filter { it.phase != SourceSyncPhase.ERROR }
        val allHaveKnownTotal = nonError.isNotEmpty() && nonError.all { it.totalBytes != null && it.totalBytes > 0L }
        val totalBytes = if (allHaveKnownTotal) nonError.sumOf { it.totalBytes ?: 0L } else null

        val activeParsing = activeProgress.firstOrNull {
            it.phase == SourceSyncPhase.PARSING || it.phase == SourceSyncPhase.CONNECTING
        }
        val activeName = activeParsing?.let { p ->
            progress.updatedSources.firstOrNull { it.id == p.sourceId }?.name
        }

        return SyncProgressSummary(
            completedFeeds = progress.completedEnabledSources,
            totalFeeds = progress.totalEnabledSources,
            bytesRead = bytesRead,
            totalBytes = totalBytes,
            channelsFound = progress.totalChannels,
            programsFound = progress.programs.size,
            programsScanned = activeProgress.sumOf { it.programsScanned },
            activeFeedName = activeName
        )
    }

    private fun recomputeRecommendations(
        forceImmediate: Boolean = false,
        enrichFilteredAfter: Boolean = false,
        enrichChannelTimelinesAfter: Boolean = false
    ) {
        if (!forceImmediate) {
            if (recomputeJob?.isActive == true) return
            if (System.currentTimeMillis() - lastRecomputeEndMs < LIVE_RECOMPUTE_MIN_INTERVAL_MS) return
        } else {
            recomputeJob?.cancel()
        }

        val programsSnapshot = cachedRawPrograms
        val bookmarksSnapshot = bookmarkedIds
        val genresSnapshot = preferredGenres
        val state = _uiState.value

        recomputeJob = viewModelScope.launch(Dispatchers.Default) {
            val bundle = engine.buildTodayBundle(
                allPrograms = programsSnapshot,
                filterState = state.filterState,
                bookmarkedIds = bookmarksSnapshot,
                preferredGenres = genresSnapshot,
                now = state.now,
                zoneId = state.localZoneId
            )

            val availableChannels = if (cachedChannelsSourceRef === programsSnapshot && cachedAvailableChannels.isNotEmpty()) {
                cachedAvailableChannels
            } else {
                engine.extractDeduplicatedChannels(
                    allPrograms = programsSnapshot,
                    now = state.now
                ).also {
                    cachedChannelsSourceRef = programsSnapshot
                    cachedAvailableChannels = it
                }
            }
            val channelTimelines = engine.buildChannelTimelines(
                allPrograms = programsSnapshot,
                selectedChannelKeys = state.selectedChannelKeys,
                availableChannels = availableChannels,
                bookmarkedIds = bookmarksSnapshot,
                preferredGenres = genresSnapshot,
                now = state.now,
                zoneId = state.localZoneId
            )

            val bookmarked = if (bookmarksSnapshot.isEmpty()) {
                emptyList()
            } else {
                val todayGrouped = engine.groupDuplicatePrograms(
                    engine.filterProgramsForToday(programsSnapshot, state.now, state.localZoneId),
                    state.now
                )
                todayGrouped
                    .filter { engine.isProgramBookmarked(it, bookmarksSnapshot) }
                    .map { engine.scoreProgram(it, state.now, state.localZoneId, bookmarksSnapshot, genresSnapshot) }
                    .sortedBy { it.program.startTime }
            }

            val updatedSelected = state.selectedProgram?.let { current ->
                val currentIds = current.program.allAirings.map { it.programId }.toSet() + current.program.id
                fun matchesCurrent(rec: RecommendedProgram): Boolean =
                    rec.program.id in currentIds || rec.program.allAirings.any { it.programId in currentIds }

                bundle.filteredAndSorted.firstOrNull(::matchesCurrent)
                    ?: bundle.topRecommended.firstOrNull(::matchesCurrent)
                    ?: channelTimelines.asSequence().flatMap { it.programs.asSequence() }.firstOrNull(::matchesCurrent)
                    ?: bookmarked.firstOrNull(::matchesCurrent)
                    ?: current.copy(isBookmarked = engine.isProgramBookmarked(current.program, bookmarksSnapshot))
            }

            lastRecomputeEndMs = System.currentTimeMillis()
            _uiState.update {
                it.copy(
                    bundle = bundle,
                    availableChannels = availableChannels,
                    channelTimelines = channelTimelines,
                    bookmarkedPrograms = bookmarked,
                    selectedProgram = updatedSelected
                )
            }

            if ((enrichFilteredAfter || enrichChannelTimelinesAfter) &&
                !_uiState.value.isSyncing &&
                enrichJob?.isActive != true
            ) {
                val unratedTargets = if (enrichChannelTimelinesAfter) {
                    channelTimelines.flatMap { it.programs }.map { it.program }.filter { it.rating == null }
                } else {
                    bundle.filteredAndSorted.map { it.program }.filter { it.rating == null }
                }
                if (unratedTargets.isNotEmpty()) {
                    launchRatingEnrichment(unratedTargets, maxTitles = 18)
                }
            }
        }
    }

    companion object {
        private const val LIVE_RECOMPUTE_MIN_INTERVAL_MS = 1_200L
    }
}
