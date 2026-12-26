package com.epgtoday.tv.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.epgtoday.tv.data.EpgRepository
import com.epgtoday.tv.data.MultiSourceSyncProgress
import com.epgtoday.tv.data.PreferencesStore
import com.epgtoday.tv.data.SourceSyncPhase
import com.epgtoday.tv.data.SourceSyncProgress
import com.epgtoday.tv.domain.AvailableFilterFacets
import com.epgtoday.tv.domain.RecommendationEngine
import com.epgtoday.tv.domain.TodayRecommendationsBundle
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
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

enum class TvDestination(val label: String) {
    HOME("Today"),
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
    val syncProgress: SyncProgressSummary? = null,
    val sourceProgress: Map<String, SourceSyncProgress> = emptyMap(),
    val currentDestination: TvDestination = TvDestination.HOME,
    val sources: List<EpgSource> = emptyList(),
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
    private val engine = RecommendationEngine()

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    @Volatile
    private var cachedRawPrograms: List<TvProgram> = emptyList()
    private var bookmarkedIds: Set<String> = emptySet()
    private var preferredGenres: Set<String> = emptySet()

    private var syncJob: Job? = null
    private var recomputeJob: Job? = null
    private var lastRecomputeEndMs: Long = 0L

    init {
        viewModelScope.launch {
            // Observe bookmarks and preferred genres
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
    }

    fun closeProgramDetails() {
        _uiState.update { it.copy(selectedProgram = null) }
    }

    fun toggleLanguage(language: String) {
        _uiState.update { state ->
            val current = state.filterState.selectedLanguages
            val next = if (language in current) current - language else current + language
            state.copy(filterState = state.filterState.copy(selectedLanguages = next))
        }
        recomputeRecommendations(forceImmediate = true)
    }

    fun toggleCountry(country: String) {
        _uiState.update { state ->
            val current = state.filterState.selectedCountries
            val next = if (country in current) current - country else current + country
            state.copy(filterState = state.filterState.copy(selectedCountries = next))
        }
        recomputeRecommendations(forceImmediate = true)
    }

    fun toggleGenre(genre: String) {
        _uiState.update { state ->
            val current = state.filterState.selectedGenres
            val next = if (genre in current) current - genre else current + genre
            state.copy(filterState = state.filterState.copy(selectedGenres = next))
        }
        recomputeRecommendations(forceImmediate = true)
    }

    fun setTimeFilter(timeFilter: LocalTimeFilter) {
        _uiState.update { state ->
            state.copy(filterState = state.filterState.copy(timeFilter = timeFilter))
        }
        recomputeRecommendations(forceImmediate = true)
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
        recomputeRecommendations(forceImmediate = true)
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
        viewModelScope.launch {
            preferencesStore.toggleBookmark(programId)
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
        syncJob = viewModelScope.launch {
            val now = Instant.now()
            val zoneId = ZoneId.systemDefault()
            val enabledCount = sources.count { it.enabled }

            _uiState.update {
                it.copy(
                    isLoading = false,
                    isSyncing = enabledCount > 0,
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
                repository.streamFetchAndParseSources(sources, now = now, zoneId = zoneId)
                    .collect { progress ->
                        val previousPrograms = cachedRawPrograms
                        val hadProgramsBefore = previousPrograms.isNotEmpty()
                        cachedRawPrograms = progress.programs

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
                        } else if (progress.programs !== previousPrograms) {
                            val isFirstBatch = !hadProgramsBefore && progress.programs.isNotEmpty()
                            recomputeRecommendations(forceImmediate = isFirstBatch)
                        }
                    }
            } catch (ce: CancellationException) {
                throw ce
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

    private fun recomputeRecommendations(forceImmediate: Boolean = false) {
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

            val bookmarked = if (bookmarksSnapshot.isEmpty()) {
                emptyList()
            } else {
                val todayUnfiltered = engine.filterProgramsForToday(programsSnapshot, state.now, state.localZoneId)
                todayUnfiltered
                    .filter { it.id in bookmarksSnapshot }
                    .map { engine.scoreProgram(it, state.now, state.localZoneId, bookmarksSnapshot, genresSnapshot) }
                    .sortedBy { it.program.startTime }
            }

            val updatedSelected = state.selectedProgram?.let { current ->
                bundle.filteredAndSorted.firstOrNull { it.program.id == current.program.id }
                    ?: bookmarked.firstOrNull { it.program.id == current.program.id }
                    ?: current.copy(isBookmarked = current.program.id in bookmarksSnapshot)
            }

            lastRecomputeEndMs = System.currentTimeMillis()
            _uiState.update {
                it.copy(
                    bundle = bundle,
                    bookmarkedPrograms = bookmarked,
                    selectedProgram = updatedSelected
                )
            }
        }
    }

    companion object {
        private const val LIVE_RECOMPUTE_MIN_INTERVAL_MS = 500L
    }
}
