package com.epgtoday.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.EmojiFoodBeverage
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.epgtoday.tv.R
import com.epgtoday.tv.model.LocalTimeFilter
import com.epgtoday.tv.model.RecommendedProgram
import com.epgtoday.tv.model.SortOption
import com.epgtoday.tv.ui.components.ProgramDetailOverlay
import com.epgtoday.tv.ui.components.TipJarOverlay
import com.epgtoday.tv.ui.components.UniversalClickableSurface
import com.epgtoday.tv.ui.components.UniversalOutlinedButton
import com.epgtoday.tv.ui.screens.BrowseFilterScreen
import com.epgtoday.tv.ui.screens.ChannelsScreen
import com.epgtoday.tv.ui.screens.HomeScreen
import com.epgtoday.tv.ui.screens.SourcesScreen
import com.epgtoday.tv.ui.screens.WatchlistScreen
import com.epgtoday.tv.ui.theme.TvPalette

@Composable
fun EpgTvApp(viewModel: MainViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val adaptive = rememberAdaptiveLayoutInfo()
    val context = LocalContext.current
    val tiviMateInstalled = remember(context) { TiviMateLauncher.isInstalled(context) }

    EpgTvAppContent(
        state = state,
        adaptive = adaptive,
        showTiviMateAction = tiviMateInstalled || adaptive.isTv,
        onSelectDestination = viewModel::selectDestination,
        onSelectProgram = viewModel::openProgramDetails,
        onCloseProgramDetails = viewModel::closeProgramDetails,
        onToggleBookmark = viewModel::toggleBookmark,
        onToggleLanguage = viewModel::toggleLanguage,
        onClearLanguages = viewModel::clearLanguages,
        onToggleCountry = viewModel::toggleCountry,
        onClearCountries = viewModel::clearCountries,
        onToggleGenre = viewModel::toggleGenre,
        onClearGenres = viewModel::clearGenres,
        onSelectTimeFilter = viewModel::setTimeFilter,
        onAdjustCustomHours = viewModel::adjustCustomHours,
        onToggleIncludeEnded = viewModel::toggleIncludeEndedToday,
        onSelectMinRating = viewModel::setMinimumRating,
        onSearchQueryChanged = viewModel::setSearchQuery,
        onSelectSort = viewModel::setSortOption,
        onClearFilters = viewModel::clearAllFilters,
        onChannelSearchQueryChanged = viewModel::setChannelSearchQuery,
        onToggleChannel = viewModel::toggleChannelSelection,
        onClearSelectedChannels = viewModel::clearSelectedChannels,
        onAddSource = viewModel::addEpgSource,
        onUpdateSource = viewModel::updateEpgSource,
        onRetrySource = viewModel::retryEpgSource,
        onToggleSource = viewModel::toggleSourceEnabled,
        onRemoveSource = viewModel::removeEpgSource,
        onRefreshAll = viewModel::refreshAllSources,
        onCancelSync = viewModel::cancelSync,
        onSaveOmdbApiKey = viewModel::saveOmdbApiKey,
        onDismissBanner = viewModel::dismissBanner,
        onOpenInTiviMate = { channelName ->
            val message = TiviMateLauncher.launchWithChannel(context, channelName)
            viewModel.showStatusBanner(message)
        }
    )
}

@Composable
fun EpgTvAppContent(
    state: MainUiState,
    adaptive: AdaptiveLayoutInfo,
    showTiviMateAction: Boolean,
    onSelectDestination: (TvDestination) -> Unit,
    onSelectProgram: (RecommendedProgram) -> Unit,
    onCloseProgramDetails: () -> Unit,
    onToggleBookmark: (String) -> Unit,
    onToggleLanguage: (String) -> Unit,
    onClearLanguages: () -> Unit,
    onToggleCountry: (String) -> Unit,
    onClearCountries: () -> Unit,
    onToggleGenre: (String) -> Unit,
    onClearGenres: () -> Unit,
    onSelectTimeFilter: (LocalTimeFilter) -> Unit,
    onAdjustCustomHours: (Int, Int) -> Unit,
    onToggleIncludeEnded: () -> Unit,
    onSelectMinRating: (Double?) -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onSelectSort: (SortOption) -> Unit,
    onClearFilters: () -> Unit,
    onChannelSearchQueryChanged: (String) -> Unit,
    onToggleChannel: (String) -> Unit,
    onClearSelectedChannels: () -> Unit,
    onAddSource: (name: String, url: String) -> Unit,
    onUpdateSource: (sourceId: String, name: String, url: String) -> Unit,
    onRetrySource: (String) -> Unit,
    onToggleSource: (String) -> Unit,
    onRemoveSource: (String) -> Unit,
    onRefreshAll: () -> Unit,
    onCancelSync: () -> Unit,
    onSaveOmdbApiKey: (String) -> Unit,
    onDismissBanner: () -> Unit,
    onOpenInTiviMate: (String) -> Unit
) {
    var showTipJar by remember { mutableStateOf(false) }
    var hasWindowFocus by remember { mutableStateOf(false) }
    val activeRailFocusRequester = remember { FocusRequester() }

    // On Google TV / Android TV, guarantee D-pad focus never drops into limbo when initial load
    // completes, when a streaming sync bar disappears, or when switching tabs / closing a dialog.
    LaunchedEffect(
        adaptive.isTv,
        state.isLoading,
        state.isSyncing,
        state.currentDestination,
        state.selectedProgram == null,
        showTipJar
    ) {
        if (adaptive.isTv && !state.isLoading && state.selectedProgram == null && !showTipJar && !hasWindowFocus) {
            runCatching { activeRailFocusRequester.requestFocus() }
        }
    }

    BackHandler(enabled = showTipJar || state.selectedProgram != null || state.currentDestination != TvDestination.HOME) {
        when {
            showTipJar -> showTipJar = false
            state.selectedProgram != null -> onCloseProgramDetails()
            state.currentDestination != TvDestination.HOME -> onSelectDestination(TvDestination.HOME)
        }
    }

    CompositionLocalProvider(LocalAdaptiveLayout provides adaptive) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(TvPalette.Canvas)
                .onFocusChanged { hasWindowFocus = it.hasFocus }
                .then(if (!adaptive.isTv) Modifier.statusBarsPadding() else Modifier)
        ) {
            if (adaptive.isCompactPhone) {
                Column(modifier = Modifier.fillMaxSize()) {
                    MainContentArea(
                        state = state,
                        showTiviMateAction = showTiviMateAction,
                        onSelectDestination = onSelectDestination,
                        onSelectProgram = onSelectProgram,
                        onToggleBookmark = onToggleBookmark,
                        onToggleLanguage = onToggleLanguage,
                        onClearLanguages = onClearLanguages,
                        onToggleCountry = onToggleCountry,
                        onClearCountries = onClearCountries,
                        onToggleGenre = onToggleGenre,
                        onClearGenres = onClearGenres,
                        onSelectTimeFilter = onSelectTimeFilter,
                        onAdjustCustomHours = onAdjustCustomHours,
                        onToggleIncludeEnded = onToggleIncludeEnded,
                        onSelectMinRating = onSelectMinRating,
                        onSearchQueryChanged = onSearchQueryChanged,
                        onSelectSort = onSelectSort,
                        onClearFilters = onClearFilters,
                        onChannelSearchQueryChanged = onChannelSearchQueryChanged,
                        onToggleChannel = onToggleChannel,
                        onClearSelectedChannels = onClearSelectedChannels,
                        onAddSource = onAddSource,
                        onUpdateSource = onUpdateSource,
                        onRetrySource = onRetrySource,
                        onToggleSource = onToggleSource,
                        onRemoveSource = onRemoveSource,
                        onRefreshAll = onRefreshAll,
                        onCancelSync = onCancelSync,
                        onSaveOmdbApiKey = onSaveOmdbApiKey,
                        onDismissBanner = onDismissBanner,
                        onOpenInTiviMate = onOpenInTiviMate,
                        onOpenTipJar = { showTipJar = true },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                    PhoneBottomNavBar(
                        current = state.currentDestination,
                        selectedChannelsCount = state.selectedChannelKeys.size,
                        activeFilterCount = state.filterState.activeFilterCount,
                        watchlistCount = state.bookmarkedPrograms.size,
                        sourcesCount = state.sources.count { it.enabled },
                        onSelect = onSelectDestination
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (!adaptive.isTv) Modifier.navigationBarsPadding() else Modifier)
                ) {
                    TvNavigationRail(
                        current = state.currentDestination,
                        isTv = adaptive.isTv,
                        selectedChannelsCount = state.selectedChannelKeys.size,
                        activeFilterCount = state.filterState.activeFilterCount,
                        watchlistCount = state.bookmarkedPrograms.size,
                        sourcesCount = state.sources.count { it.enabled },
                        activeItemFocusRequester = activeRailFocusRequester,
                        onSelect = onSelectDestination,
                        onOpenTipJar = { showTipJar = true }
                    )
                    MainContentArea(
                        state = state,
                        showTiviMateAction = showTiviMateAction,
                        onSelectDestination = onSelectDestination,
                        onSelectProgram = onSelectProgram,
                        onToggleBookmark = onToggleBookmark,
                        onToggleLanguage = onToggleLanguage,
                        onClearLanguages = onClearLanguages,
                        onToggleCountry = onToggleCountry,
                        onClearCountries = onClearCountries,
                        onToggleGenre = onToggleGenre,
                        onClearGenres = onClearGenres,
                        onSelectTimeFilter = onSelectTimeFilter,
                        onAdjustCustomHours = onAdjustCustomHours,
                        onToggleIncludeEnded = onToggleIncludeEnded,
                        onSelectMinRating = onSelectMinRating,
                        onSearchQueryChanged = onSearchQueryChanged,
                        onSelectSort = onSelectSort,
                        onClearFilters = onClearFilters,
                        onChannelSearchQueryChanged = onChannelSearchQueryChanged,
                        onToggleChannel = onToggleChannel,
                        onClearSelectedChannels = onClearSelectedChannels,
                        onAddSource = onAddSource,
                        onUpdateSource = onUpdateSource,
                        onRetrySource = onRetrySource,
                        onToggleSource = onToggleSource,
                        onRemoveSource = onRemoveSource,
                        onRefreshAll = onRefreshAll,
                        onCancelSync = onCancelSync,
                        onSaveOmdbApiKey = onSaveOmdbApiKey,
                        onDismissBanner = onDismissBanner,
                        onOpenInTiviMate = onOpenInTiviMate,
                        onOpenTipJar = { showTipJar = true },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .focusGroup()
                    )
                }
            }

            state.selectedProgram?.let { selected ->
                ProgramDetailOverlay(
                    recommended = selected,
                    now = state.now,
                    zoneId = state.localZoneId,
                    onToggleBookmark = { onToggleBookmark(selected.program.id) },
                    onClose = onCloseProgramDetails,
                    showTiviMateAction = showTiviMateAction,
                    onOpenInTiviMate = onOpenInTiviMate
                )
            }

            if (showTipJar) {
                TipJarOverlay(onClose = { showTipJar = false })
            }
        }
    }
}

@Composable
private fun MainContentArea(
    state: MainUiState,
    showTiviMateAction: Boolean,
    onSelectDestination: (TvDestination) -> Unit,
    onSelectProgram: (RecommendedProgram) -> Unit,
    onToggleBookmark: (String) -> Unit,
    onToggleLanguage: (String) -> Unit,
    onClearLanguages: () -> Unit,
    onToggleCountry: (String) -> Unit,
    onClearCountries: () -> Unit,
    onToggleGenre: (String) -> Unit,
    onClearGenres: () -> Unit,
    onSelectTimeFilter: (LocalTimeFilter) -> Unit,
    onAdjustCustomHours: (Int, Int) -> Unit,
    onToggleIncludeEnded: () -> Unit,
    onSelectMinRating: (Double?) -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onSelectSort: (SortOption) -> Unit,
    onClearFilters: () -> Unit,
    onChannelSearchQueryChanged: (String) -> Unit,
    onToggleChannel: (String) -> Unit,
    onClearSelectedChannels: () -> Unit,
    onAddSource: (name: String, url: String) -> Unit,
    onUpdateSource: (sourceId: String, name: String, url: String) -> Unit,
    onRetrySource: (String) -> Unit,
    onToggleSource: (String) -> Unit,
    onRemoveSource: (String) -> Unit,
    onRefreshAll: () -> Unit,
    onCancelSync: () -> Unit,
    onSaveOmdbApiKey: (String) -> Unit,
    onDismissBanner: () -> Unit,
    onOpenInTiviMate: (String) -> Unit,
    onOpenTipJar: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        if (state.isSyncing) {
            LiveSyncProgressBar(
                summary = state.syncProgress,
                onCancelSync = onCancelSync
            )
        } else if (state.isEnrichingRatings) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TvPalette.SurfaceElevated)
            ) {
                Text(
                    text = "Fetching IMDb & Rotten Tomatoes scores for unrated shows...",
                    color = TvPalette.Gold,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = TvPalette.Gold,
                    trackColor = TvPalette.SurfaceHighlight
                )
            }
        }

        val showBanner = state.statusBanner != null &&
            !(state.statusBannerIsSourceError && state.currentDestination == TvDestination.SOURCES)
        if (showBanner) {
            val message = state.statusBanner.orEmpty()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TvPalette.SurfaceElevated)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = message,
                    color = TvPalette.Gold,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.statusBannerIsSourceError) {
                        UniversalOutlinedButton(onClick = { onSelectDestination(TvDestination.SOURCES) }) {
                            Text("View EPG", maxLines = 1, softWrap = false)
                        }
                    }
                    UniversalOutlinedButton(onClick = onDismissBanner) {
                        Text("Dismiss", maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (state.isLoading) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(color = TvPalette.Accent)
                    Text(
                        "Loading WatchIT...",
                        color = TvPalette.TextSecondary
                    )
                }
            } else {
                when (state.currentDestination) {
                    TvDestination.HOME -> HomeScreen(
                        state = state,
                        onSelectProgram = onSelectProgram,
                        onToggleBookmark = onToggleBookmark,
                        onOpenSources = { onSelectDestination(TvDestination.SOURCES) },
                        onOpenTipJar = onOpenTipJar
                    )

                    TvDestination.CHANNELS -> ChannelsScreen(
                        state = state,
                        showTiviMateAction = showTiviMateAction,
                        onSearchQueryChanged = onChannelSearchQueryChanged,
                        onToggleChannel = onToggleChannel,
                        onClearSelectedChannels = onClearSelectedChannels,
                        onSelectProgram = onSelectProgram,
                        onOpenInTiviMate = onOpenInTiviMate
                    )

                    TvDestination.BROWSE -> BrowseFilterScreen(
                        state = state,
                        onToggleLanguage = onToggleLanguage,
                        onClearLanguages = onClearLanguages,
                        onToggleCountry = onToggleCountry,
                        onClearCountries = onClearCountries,
                        onToggleGenre = onToggleGenre,
                        onClearGenres = onClearGenres,
                        onSelectTimeFilter = onSelectTimeFilter,
                        onAdjustCustomHours = onAdjustCustomHours,
                        onToggleIncludeEnded = onToggleIncludeEnded,
                        onSelectMinRating = onSelectMinRating,
                        onSearchQueryChanged = onSearchQueryChanged,
                        onSelectSort = onSelectSort,
                        onClearFilters = onClearFilters,
                        onSelectProgram = onSelectProgram
                    )

                    TvDestination.SOURCES -> SourcesScreen(
                        state = state,
                        onAddSource = onAddSource,
                        onUpdateSource = onUpdateSource,
                        onRetrySource = onRetrySource,
                        onToggleSource = onToggleSource,
                        onRemoveSource = onRemoveSource,
                        onRefreshAll = onRefreshAll,
                        onCancelSync = onCancelSync,
                        onSaveOmdbApiKey = onSaveOmdbApiKey
                    )

                    TvDestination.WATCHLIST -> WatchlistScreen(
                        state = state,
                        onSelectProgram = onSelectProgram
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveSyncProgressBar(
    summary: SyncProgressSummary?,
    onCancelSync: () -> Unit
) {
    val headline = if (summary == null || (summary.bytesRead == 0L && summary.channelsFound == 0 && summary.programsScanned == 0)) {
        val feedLabel = summary?.activeFeedName?.let { ": $it" }.orEmpty()
        "Connecting to EPG feed$feedLabel..."
    } else {
        val parts = mutableListOf<String>()
        if (summary.totalFeeds > 1) {
            parts.add("Feeds ${summary.completedFeeds}/${summary.totalFeeds}")
        }
        val bytesPart = if (summary.totalBytes != null && summary.totalBytes > 0L) {
            "${formatByteSize(summary.bytesRead)} / ${formatByteSize(summary.totalBytes)}"
        } else if (summary.bytesRead > 0L) {
            formatByteSize(summary.bytesRead)
        } else {
            null
        }
        bytesPart?.let { parts.add(it) }
        if (summary.channelsFound > 0) parts.add("${formatCompactCount(summary.channelsFound)} ch")
        if (summary.programsFound > 0) {
            parts.add("${formatCompactCount(summary.programsFound)} today")
        } else if (summary.programsScanned > 0) {
            parts.add("${formatCompactCount(summary.programsScanned)} scanned")
        }
        "Streaming EPG • ${parts.joinToString(" • ")}"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(TvPalette.SurfaceElevated)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = headline,
                    color = TvPalette.Accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2
                )
                if (summary != null && summary.programsFound > 0) {
                    Text(
                        text = "Updating continuously — browse while streaming finishes",
                        color = TvPalette.TextMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            UniversalOutlinedButton(onClick = onCancelSync) {
                Text("Stop", fontSize = 12.sp, maxLines = 1, softWrap = false)
            }
        }
        val fraction = summary?.fraction
        if (fraction != null) {
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                color = TvPalette.Accent,
                trackColor = TvPalette.SurfaceHighlight
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                color = TvPalette.Accent,
                trackColor = TvPalette.SurfaceHighlight
            )
        }
    }
}

fun formatByteSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(java.util.Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(java.util.Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(java.util.Locale.US, "%.2f GB", gb)
}

fun formatCompactCount(count: Int): String {
    return java.text.NumberFormat.getIntegerInstance(java.util.Locale.US).format(count)
}

@Composable
private fun PhoneBottomNavBar(
    current: TvDestination,
    selectedChannelsCount: Int,
    activeFilterCount: Int,
    watchlistCount: Int,
    sourcesCount: Int,
    onSelect: (TvDestination) -> Unit
) {
    val items = listOf(
        Triple(TvDestination.HOME, Icons.Default.Home, null),
        Triple(TvDestination.CHANNELS, Icons.Default.Tv, selectedChannelsCount.takeIf { it > 0 }?.toString()),
        Triple(TvDestination.BROWSE, Icons.Default.FilterList, activeFilterCount.takeIf { it > 0 }?.toString()),
        Triple(TvDestination.SOURCES, Icons.Default.Link, sourcesCount.toString()),
        Triple(TvDestination.WATCHLIST, Icons.Default.Bookmark, watchlistCount.takeIf { it > 0 }?.toString())
    )

    NavigationBar(
        containerColor = TvPalette.Surface,
        contentColor = TvPalette.TextPrimary,
        modifier = Modifier.navigationBarsPadding()
    ) {
        items.forEach { (dest, icon, badge) ->
            val selected = current == dest
            NavigationBarItem(
                selected = selected,
                onClick = { onSelect(dest) },
                icon = {
                    BadgedBox(
                        badge = {
                            if (badge != null) {
                                Badge(
                                    containerColor = TvPalette.Accent,
                                    contentColor = Color(0xFF041421)
                                ) {
                                    Text(badge, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = dest.label,
                            tint = if (selected) TvPalette.Accent else TvPalette.TextMuted
                        )
                    }
                },
                label = {
                    Text(
                        text = when (dest) {
                            TvDestination.HOME -> "Today"
                            TvDestination.CHANNELS -> "Channels"
                            TvDestination.BROWSE -> "Filter"
                            TvDestination.SOURCES -> "EPG"
                            TvDestination.WATCHLIST -> "Saved"
                        },
                        color = if (selected) TvPalette.Accent else TvPalette.TextMuted,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    indicatorColor = TvPalette.Accent.copy(alpha = 0.18f)
                )
            )
        }
    }
}

@Composable
private fun TvNavigationRail(
    current: TvDestination,
    isTv: Boolean,
    selectedChannelsCount: Int,
    activeFilterCount: Int,
    watchlistCount: Int,
    sourcesCount: Int,
    activeItemFocusRequester: FocusRequester,
    onSelect: (TvDestination) -> Unit,
    onOpenTipJar: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(212.dp)
            .fillMaxHeight()
            .background(TvPalette.Surface)
            .padding(horizontal = 14.dp, vertical = 22.dp)
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.watchit_logo),
                contentDescription = "WatchIT logo",
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
            Column {
                Text(
                    text = "WatchIT",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp
                    ),
                    maxLines = 1
                )
                Text(
                    text = if (isTv) "Google TV Guide" else "TV & Phone Guide",
                    color = TvPalette.TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        RailNavItem(
            icon = Icons.Default.Home,
            label = TvDestination.HOME.label,
            badge = null,
            selected = current == TvDestination.HOME,
            modifier = if (current == TvDestination.HOME) Modifier.focusRequester(activeItemFocusRequester) else Modifier,
            onClick = { onSelect(TvDestination.HOME) }
        )

        RailNavItem(
            icon = Icons.Default.Tv,
            label = TvDestination.CHANNELS.label,
            badge = selectedChannelsCount.takeIf { it > 0 }?.toString(),
            selected = current == TvDestination.CHANNELS,
            modifier = if (current == TvDestination.CHANNELS) Modifier.focusRequester(activeItemFocusRequester) else Modifier,
            onClick = { onSelect(TvDestination.CHANNELS) }
        )

        RailNavItem(
            icon = Icons.Default.FilterList,
            label = TvDestination.BROWSE.label,
            badge = activeFilterCount.takeIf { it > 0 }?.toString(),
            selected = current == TvDestination.BROWSE,
            modifier = if (current == TvDestination.BROWSE) Modifier.focusRequester(activeItemFocusRequester) else Modifier,
            onClick = { onSelect(TvDestination.BROWSE) }
        )

        RailNavItem(
            icon = Icons.Default.Link,
            label = TvDestination.SOURCES.label,
            badge = sourcesCount.toString(),
            selected = current == TvDestination.SOURCES,
            modifier = if (current == TvDestination.SOURCES) Modifier.focusRequester(activeItemFocusRequester) else Modifier,
            onClick = { onSelect(TvDestination.SOURCES) }
        )

        RailNavItem(
            icon = Icons.Default.Bookmark,
            label = TvDestination.WATCHLIST.label,
            badge = watchlistCount.takeIf { it > 0 }?.toString(),
            selected = current == TvDestination.WATCHLIST,
            modifier = if (current == TvDestination.WATCHLIST) Modifier.focusRequester(activeItemFocusRequester) else Modifier,
            onClick = { onSelect(TvDestination.WATCHLIST) }
        )

        Spacer(Modifier.weight(1f))

        RailNavItem(
            icon = Icons.Default.EmojiFoodBeverage,
            label = "Buy Me a Tea",
            badge = "\uD83C\uDF75",
            selected = false,
            onClick = onOpenTipJar
        )
    }
}

@Composable
private fun RailNavItem(
    icon: ImageVector,
    label: String,
    badge: String?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    UniversalClickableSurface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        containerColor = if (selected) TvPalette.Accent.copy(alpha = 0.2f) else Color.Transparent,
        focusedContainerColor = TvPalette.Accent,
        contentColor = if (selected) TvPalette.Accent else TvPalette.TextSecondary,
        focusedContentColor = Color(0xFF041421),
        borderColor = Color.Transparent,
        focusedBorderColor = Color.White,
        borderWidth = 0.dp,
        focusedBorderWidth = 2.dp,
        focusedScale = 1.03f
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    text = label,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (badge != null) {
                Text(
                    text = badge,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}
