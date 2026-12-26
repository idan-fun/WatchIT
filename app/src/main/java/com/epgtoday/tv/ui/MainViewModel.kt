package com.epgtoday.tv.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.epgtoday.tv.data.EpgRepository
import com.epgtoday.tv.data.PreferencesStore
import com.epgtoday.tv.domain.AvailableFilterFacets
import com.epgtoday.tv.domain.RecommendationEngine
import com.epgtoday.tv.domain.TodayRecommendationsBundle
import com.epgtoday.tv.model.EpgSource
import com.epgtoday.tv.model.LocalTimeFilter
import com.epgtoday.tv.model.ProgramFilterState
import com.epgtoday.tv.model.RecommendedProgram
import com.epgtoday.tv.model.SortOption
import com.epgtoday.tv.model.TvProgram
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

data class MainUiState(
    val isLoading: Boolean = true,
    val isSyncing: Boolean = false,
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

    private var cachedRawPrograms: List<TvProgram> = emptyList()
    private var bookmarkedIds: Set<String> = emptySet()
    private var preferredGenres: Set<String> = emptySet()
    private var recomputeJob: kotlinx.coroutines.Job? = null

    init {
        viewModelScope.launch {
            // Observe bookmarks and preferred genres
            launch {
                preferencesStore.bookmarksFlow.collect { ids ->
                    bookmarkedIds = ids
                    recomputeRecommendations()
                }
            }
            launch {
                preferencesStore.preferredGenresFlow.collect { genres ->
                    preferredGenres = genres
                    recomputeRecommendations()
                }
            }
            // Live local clock ticker every 30s so "On Now", progress bars, and local time stay accurate
            launch {
                while (true) {
                    delay(30_000L)
                    _uiState.update { it.copy(now = Instant.now(), localZoneId = ZoneId.systemDefault()) }
                    recomputeRecommendations()
                }
            }

            // Initial load of saved EPG sources
            val savedSources = preferencesStore.sourcesFlow.first()
            _uiState.update { it.copy(sources = savedSources) }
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
        recomputeRecommendations()
    }

    fun toggleCountry(country: String) {
        _uiState.update { state ->
            val current = state.filterState.selectedCountries
            val next = if (country in current) current - country else current + country
            state.copy(filterState = state.filterState.copy(selectedCountries = next))
        }
        recomputeRecommendations()
    }

    fun toggleGenre(genre: String) {
        _uiState.update { state ->
            val current = state.filterState.selectedGenres
            val next = if (genre in current) current - genre else current + genre
            state.copy(filterState = state.filterState.copy(selectedGenres = next))
        }
        recomputeRecommendations()
    }

    fun setTimeFilter(timeFilter: LocalTimeFilter) {
        _uiState.update { state ->
            state.copy(filterState = state.filterState.copy(timeFilter = timeFilter))
        }
        recomputeRecommendations()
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
        recomputeRecommendations()
    }

    fun toggleIncludeEndedToday() {
        _uiState.update { state ->
            state.copy(
                filterState = state.filterState.copy(
                    includeEndedToday = !state.filterState.includeEndedToday
                )
            )
        }
        recomputeRecommendations()
    }

    fun setMinimumRating(minRating: Double?) {
        _uiState.update { state ->
            state.copy(filterState = state.filterState.copy(minimumRating = minRating))
        }
        recomputeRecommendations()
    }

    fun setSearchQuery(query: String) {
        _uiState.update { state ->
            state.copy(filterState = state.filterState.copy(searchQuery = query))
        }
        recomputeRecommendations()
    }

    fun setSortOption(sortOption: SortOption) {
        _uiState.update { state ->
            state.copy(filterState = state.filterState.copy(sortOption = sortOption))
        }
        recomputeRecommendations()
    }

    fun clearAllFilters() {
        _uiState.update { state ->
            state.copy(
                filterState = ProgramFilterState(sortOption = state.filterState.sortOption)
            )
        }
        recomputeRecommendations()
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
        viewModelScope.launch {
            val now = Instant.now()
            val zoneId = ZoneId.systemDefault()
            _uiState.update { it.copy(isSyncing = true, now = now, localZoneId = zoneId) }

            val result = repository.fetchAndParseSources(sources, now = now, zoneId = zoneId)
            cachedRawPrograms = result.programs
            preferencesStore.saveSources(result.updatedSources)

            val failedCount = result.updatedSources.count { it.enabled && it.lastError != null }
            val banner = when {
                failedCount > 0 -> "$failedCount EPG source(s) had sync errors."
                result.programs.isEmpty() -> "No programs loaded. Enable or add an XMLTV EPG link."
                else -> null
            }

            _uiState.update {
                it.copy(
                    isLoading = false,
                    isSyncing = false,
                    sources = result.updatedSources,
                    totalChannels = result.totalChannels,
                    statusBanner = banner,
                    statusBannerIsSourceError = failedCount > 0
                )
            }
            recomputeRecommendations()
        }
    }

    private fun recomputeRecommendations() {
        recomputeJob?.cancel()
        val programsSnapshot = cachedRawPrograms
        val bookmarksSnapshot = bookmarkedIds
        val genresSnapshot = preferredGenres
        val state = _uiState.value

        recomputeJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            val bundle = engine.buildTodayBundle(
                allPrograms = programsSnapshot,
                filterState = state.filterState,
                bookmarkedIds = bookmarksSnapshot,
                preferredGenres = genresSnapshot,
                now = state.now,
                zoneId = state.localZoneId
            )

            val todayUnfiltered = engine.filterProgramsForToday(programsSnapshot, state.now, state.localZoneId)
            val bookmarked = todayUnfiltered
                .filter { it.id in bookmarksSnapshot }
                .map { engine.scoreProgram(it, state.now, state.localZoneId, bookmarksSnapshot, genresSnapshot) }
                .sortedBy { it.program.startTime }

            val updatedSelected = state.selectedProgram?.let { current ->
                bundle.filteredAndSorted.firstOrNull { it.program.id == current.program.id }
                    ?: bookmarked.firstOrNull { it.program.id == current.program.id }
                    ?: current.copy(isBookmarked = current.program.id in bookmarksSnapshot)
            }

            _uiState.update {
                it.copy(
                    bundle = bundle,
                    bookmarkedPrograms = bookmarked,
                    selectedProgram = updatedSelected
                )
            }
        }
    }
}
