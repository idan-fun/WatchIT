package com.epgtoday.tv.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.epgtoday.tv.R
import com.epgtoday.tv.model.RecommendedProgram
import com.epgtoday.tv.model.SortOption
import com.epgtoday.tv.ui.LocalAdaptiveLayout
import com.epgtoday.tv.ui.MainUiState
import com.epgtoday.tv.ui.components.HeroSpotlightBanner
import com.epgtoday.tv.ui.components.ProgramCard
import com.epgtoday.tv.ui.components.TvSelectableChip
import com.epgtoday.tv.ui.components.UniversalOutlinedButton
import com.epgtoday.tv.ui.theme.TvPalette
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val HEADER_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, MMM d • HH:mm")

@Composable
fun HomeScreen(
    state: MainUiState,
    onSelectProgram: (RecommendedProgram) -> Unit,
    onToggleBookmark: (String) -> Unit,
    onSelectSort: (SortOption) -> Unit,
    onOpenBrowseFilters: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenTipJar: () -> Unit
) {
    val adaptive = LocalAdaptiveLayout.current
    val localNowText = HEADER_DATE_FMT.format(state.now.atZone(state.localZoneId))
    val activeFilterCount = state.filterState.activeFilterCount

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = adaptive.horizontalPadding),
        contentPadding = PaddingValues(vertical = if (adaptive.isCompactPhone) 16.dp else 22.dp),
        verticalArrangement = Arrangement.spacedBy(if (adaptive.isCompactPhone) 18.dp else 22.dp)
    ) {
        item {
            if (adaptive.isCompactPhone) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.watchit_logo),
                            contentDescription = "WatchIT logo",
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "WatchIT — Today",
                                style = MaterialTheme.typography.headlineMedium.copy(fontSize = 21.sp)
                            )
                            Text(
                                text = "$localNowText (${state.localZoneId.id})\n${state.bundle.totalTodayCount} programs • ${state.totalChannels} channels",
                                color = TvPalette.TextMuted,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            UniversalOutlinedButton(onClick = onOpenBrowseFilters) {
                                val badge = if (activeFilterCount > 0) " ($activeFilterCount)" else ""
                                Text("Filters$badge")
                            }
                        }
                        item {
                            UniversalOutlinedButton(onClick = onOpenSources) {
                                val enabledCount = state.sources.count { it.enabled }
                                Text("EPG Links ($enabledCount)")
                            }
                        }
                        item {
                            UniversalOutlinedButton(onClick = onOpenTipJar) {
                                Text("\uD83C\uDF75 Buy Me a Tea")
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "What to Watch Today",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            text = "$localNowText (${state.localZoneId.id})  •  ${state.bundle.totalTodayCount} programs across ${state.totalChannels} channels",
                            color = TvPalette.TextMuted,
                            fontSize = 13.sp
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        UniversalOutlinedButton(onClick = onOpenBrowseFilters) {
                            val badge = if (activeFilterCount > 0) " ($activeFilterCount active)" else ""
                            Text("Filter & Sort$badge")
                        }
                        UniversalOutlinedButton(onClick = onOpenSources) {
                            val enabledCount = state.sources.count { it.enabled }
                            Text("EPG Links ($enabledCount)")
                        }
                    }
                }
            }
        }

        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Sort:",
                    color = TvPalette.TextMuted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SortOption.entries) { option ->
                        TvSelectableChip(
                            label = option.shortLabel,
                            selected = state.filterState.sortOption == option,
                            onClick = { onSelectSort(option) }
                        )
                    }
                }
            }
        }

        val hero = state.bundle.heroSpotlight
        if (hero != null) {
            item {
                HeroSpotlightBanner(
                    recommended = hero,
                    now = state.now,
                    zoneId = state.localZoneId,
                    onOpenDetails = { onSelectProgram(hero) },
                    onToggleBookmark = { onToggleBookmark(hero.program.id) }
                )
            }
        } else if (state.isSyncing && state.bundle.totalTodayCount == 0) {
            item {
                val summary = state.syncProgress
                Column(
                    modifier = Modifier.padding(vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Streaming EPG feeds...",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    val detailLine = if (summary != null && (summary.bytesRead > 0L || summary.channelsFound > 0 || summary.programsScanned > 0)) {
                        "Downloaded ${com.epgtoday.tv.ui.formatByteSize(summary.bytesRead)} • ${com.epgtoday.tv.ui.formatCompactCount(summary.channelsFound)} channels • ${com.epgtoday.tv.ui.formatCompactCount(summary.programsScanned)} entries scanned. Programs will appear automatically as today's broadcasts stream in."
                    } else {
                        "Connecting to your EPG feeds. Today's programs will appear automatically and update continuously as the guide streams in."
                    }
                    Text(
                        text = detailLine,
                        color = TvPalette.TextMuted
                    )
                    UniversalOutlinedButton(onClick = onOpenSources) {
                        Text("Open EPG Links")
                    }
                }
            }
        } else if (!state.isLoading) {
            item {
                Column(
                    modifier = Modifier.padding(vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "No programs match your current filters for today.",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = "Adjust your language, country, genre, or local time filters, or add an XMLTV EPG link.",
                        color = TvPalette.TextMuted
                    )
                }
            }
        }

        if (state.bundle.filteredAndSorted.isNotEmpty() &&
            (activeFilterCount > 0 || state.filterState.sortOption != SortOption.RECOMMENDED)
        ) {
            item {
                ProgramShelf(
                    title = "Your Filtered Picks — ${state.filterState.sortOption.label} (${state.bundle.filteredAndSorted.size})",
                    programs = state.bundle.filteredAndSorted,
                    now = state.now,
                    zoneId = state.localZoneId,
                    cardWidth = adaptive.shelfCardWidth,
                    onSelectProgram = onSelectProgram
                )
            }
        }

        if (state.bundle.topRecommended.isNotEmpty()) {
            item {
                ProgramShelf(
                    title = "Recommended For You Today",
                    programs = state.bundle.topRecommended,
                    now = state.now,
                    zoneId = state.localZoneId,
                    cardWidth = adaptive.shelfCardWidth,
                    onSelectProgram = onSelectProgram
                )
            }
        }

        if (state.bundle.onNowAndSoon.isNotEmpty()) {
            item {
                ProgramShelf(
                    title = "On Now & Starting Soon (Local Time)",
                    programs = state.bundle.onNowAndSoon,
                    now = state.now,
                    zoneId = state.localZoneId,
                    cardWidth = adaptive.shelfCardWidth,
                    onSelectProgram = onSelectProgram
                )
            }
        }

        if (state.bundle.topRatedToday.isNotEmpty()) {
            item {
                ProgramShelf(
                    title = "Highest Rated Today",
                    programs = state.bundle.topRatedToday,
                    now = state.now,
                    zoneId = state.localZoneId,
                    cardWidth = adaptive.shelfCardWidth,
                    onSelectProgram = onSelectProgram
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun ProgramShelf(
    title: String,
    programs: List<RecommendedProgram>,
    now: Instant,
    zoneId: ZoneId,
    cardWidth: Dp,
    onSelectProgram: (RecommendedProgram) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 19.sp)
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(end = 16.dp)
        ) {
            items(programs, key = { it.program.id }) { rec ->
                ProgramCard(
                    recommended = rec,
                    now = now,
                    zoneId = zoneId,
                    cardWidth = cardWidth,
                    onClick = { onSelectProgram(rec) }
                )
            }
        }
    }
}
