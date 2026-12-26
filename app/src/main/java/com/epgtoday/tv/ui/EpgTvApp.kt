package com.epgtoday.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.epgtoday.tv.R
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
    val showTiviMateAction = tiviMateInstalled || adaptive.isTv
    var showTipJar by remember { mutableStateOf(false) }

    val handleOpenInTiviMate: (String) -> Unit = { channelName ->
        val message = TiviMateLauncher.launchWithChannel(context, channelName)
        viewModel.showStatusBanner(message)
    }

    BackHandler(enabled = showTipJar || state.selectedProgram != null || state.currentDestination != TvDestination.HOME) {
        when {
            showTipJar -> showTipJar = false
            state.selectedProgram != null -> viewModel.closeProgramDetails()
            state.currentDestination != TvDestination.HOME -> viewModel.selectDestination(TvDestination.HOME)
        }
    }

    CompositionLocalProvider(LocalAdaptiveLayout provides adaptive) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(TvPalette.Canvas)
                .then(if (!adaptive.isTv) Modifier.statusBarsPadding() else Modifier)
        ) {
            if (adaptive.isCompactPhone) {
                Column(modifier = Modifier.fillMaxSize()) {
                    MainContentArea(
                        state = state,
                        viewModel = viewModel,
                        showTiviMateAction = showTiviMateAction,
                        onOpenInTiviMate = handleOpenInTiviMate,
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
                        onSelect = viewModel::selectDestination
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
                        onSelect = viewModel::selectDestination,
                        onOpenTipJar = { showTipJar = true }
                    )
                    MainContentArea(
                        state = state,
                        viewModel = viewModel,
                        showTiviMateAction = showTiviMateAction,
                        onOpenInTiviMate = handleOpenInTiviMate,
                        onOpenTipJar = { showTipJar = true },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            }

            state.selectedProgram?.let { selected ->
                ProgramDetailOverlay(
                    recommended = selected,
                    now = state.now,
                    zoneId = state.localZoneId,
                    onToggleBookmark = { viewModel.toggleBookmark(selected.program.id) },
                    onClose = viewModel::closeProgramDetails,
                    showTiviMateAction = showTiviMateAction,
                    onOpenInTiviMate = handleOpenInTiviMate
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
    viewModel: MainViewModel,
    showTiviMateAction: Boolean,
    onOpenInTiviMate: (String) -> Unit,
    onOpenTipJar: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        if (state.isSyncing) {
            LiveSyncProgressBar(
                summary = state.syncProgress,
                onCancelSync = viewModel::cancelSync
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
                        UniversalOutlinedButton(onClick = { viewModel.selectDestination(TvDestination.SOURCES) }) {
                            Text("View EPG")
                        }
                    }
                    UniversalOutlinedButton(onClick = viewModel::dismissBanner) {
                        Text("Dismiss")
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
                        onSelectProgram = viewModel::openProgramDetails,
                        onToggleBookmark = viewModel::toggleBookmark,
                        onSelectSort = viewModel::setSortOption,
                        onOpenBrowseFilters = { viewModel.selectDestination(TvDestination.BROWSE) },
                        onOpenSources = { viewModel.selectDestination(TvDestination.SOURCES) },
                        onOpenTipJar = onOpenTipJar
                    )

                    TvDestination.CHANNELS -> ChannelsScreen(
                        state = state,
                        showTiviMateAction = showTiviMateAction,
                        onSearchQueryChanged = viewModel::setChannelSearchQuery,
                        onToggleChannel = viewModel::toggleChannelSelection,
                        onClearSelectedChannels = viewModel::clearSelectedChannels,
                        onSelectProgram = viewModel::openProgramDetails,
                        onOpenInTiviMate = onOpenInTiviMate
                    )

                    TvDestination.BROWSE -> BrowseFilterScreen(
                        state = state,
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
                        onSelectProgram = viewModel::openProgramDetails
                    )

                    TvDestination.SOURCES -> SourcesScreen(
                        state = state,
                        onAddSource = viewModel::addEpgSource,
                        onUpdateSource = viewModel::updateEpgSource,
                        onRetrySource = viewModel::retryEpgSource,
                        onToggleSource = viewModel::toggleSourceEnabled,
                        onRemoveSource = viewModel::removeEpgSource,
                        onRefreshAll = viewModel::refreshAllSources,
                        onCancelSync = viewModel::cancelSync,
                        onSaveOmdbApiKey = viewModel::saveOmdbApiKey
                    )

                    TvDestination.WATCHLIST -> WatchlistScreen(
                        state = state,
                        onSelectProgram = viewModel::openProgramDetails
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
                        maxLines = 1
                    )
                }
            }
            UniversalOutlinedButton(onClick = onCancelSync) {
                Text("Stop", fontSize = 12.sp)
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
    onSelect: (TvDestination) -> Unit,
    onOpenTipJar: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(196.dp)
            .fillMaxHeight()
            .background(TvPalette.Surface)
            .padding(horizontal = 14.dp, vertical = 22.dp),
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
                    )
                )
                Text(
                    text = if (isTv) "Google TV Guide" else "TV & Phone Guide",
                    color = TvPalette.TextMuted,
                    fontSize = 11.sp
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        RailNavItem(
            icon = Icons.Default.Home,
            label = TvDestination.HOME.label,
            badge = null,
            selected = current == TvDestination.HOME,
            onClick = { onSelect(TvDestination.HOME) }
        )

        RailNavItem(
            icon = Icons.Default.Tv,
            label = TvDestination.CHANNELS.label,
            badge = selectedChannelsCount.takeIf { it > 0 }?.toString(),
            selected = current == TvDestination.CHANNELS,
            onClick = { onSelect(TvDestination.CHANNELS) }
        )

        RailNavItem(
            icon = Icons.Default.FilterList,
            label = TvDestination.BROWSE.label,
            badge = activeFilterCount.takeIf { it > 0 }?.toString(),
            selected = current == TvDestination.BROWSE,
            onClick = { onSelect(TvDestination.BROWSE) }
        )

        RailNavItem(
            icon = Icons.Default.Link,
            label = TvDestination.SOURCES.label,
            badge = sourcesCount.toString(),
            selected = current == TvDestination.SOURCES,
            onClick = { onSelect(TvDestination.SOURCES) }
        )

        RailNavItem(
            icon = Icons.Default.Bookmark,
            label = TvDestination.WATCHLIST.label,
            badge = watchlistCount.takeIf { it > 0 }?.toString(),
            selected = current == TvDestination.WATCHLIST,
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
    onClick: () -> Unit
) {
    UniversalClickableSurface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    text = label,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                )
            }
            if (badge != null) {
                Text(
                    text = badge,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
