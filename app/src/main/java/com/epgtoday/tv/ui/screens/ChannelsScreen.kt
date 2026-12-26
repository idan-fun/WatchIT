package com.epgtoday.tv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.epgtoday.tv.model.ChannelOption
import com.epgtoday.tv.model.ChannelTimeline
import com.epgtoday.tv.model.RecommendedProgram
import com.epgtoday.tv.ui.LocalAdaptiveLayout
import com.epgtoday.tv.ui.MainUiState
import com.epgtoday.tv.ui.components.StatusPill
import com.epgtoday.tv.ui.components.TvSelectableChip
import com.epgtoday.tv.ui.components.UniversalClickableSurface
import com.epgtoday.tv.ui.components.UniversalOutlinedButton
import com.epgtoday.tv.ui.components.formatTimeRange
import com.epgtoday.tv.ui.theme.TvPalette
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TIMELINE_CLOCK_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private const val MAX_VISIBLE_CHANNEL_PICKER_ITEMS = 80

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChannelsScreen(
    state: MainUiState,
    showTiviMateAction: Boolean,
    onSearchQueryChanged: (String) -> Unit,
    onToggleChannel: (String) -> Unit,
    onClearSelectedChannels: () -> Unit,
    onSelectProgram: (RecommendedProgram) -> Unit,
    onOpenInTiviMate: (String) -> Unit
) {
    val adaptive = LocalAdaptiveLayout.current
    val localClock = TIMELINE_CLOCK_FMT.format(state.now.atZone(state.localZoneId))

    val channelsByKey = remember(state.availableChannels) {
        state.availableChannels.associateBy { it.channelKey }
    }

    val selectedChannels = remember(state.selectedChannelKeys, channelsByKey) {
        state.selectedChannelKeys
            .mapNotNull { channelsByKey[it] }
            .sortedBy { it.displayName.lowercase() }
    }

    val filteredChannels = remember(state.availableChannels, state.channelSearchQuery) {
        val q = state.channelSearchQuery.trim().lowercase()
        if (q.isEmpty()) {
            state.availableChannels
        } else {
            val prefixMatches = ArrayList<ChannelOption>()
            val containsMatches = ArrayList<ChannelOption>()
            for (ch in state.availableChannels) {
                val lowerName = ch.displayName.lowercase()
                when {
                    lowerName.startsWith(q) -> prefixMatches.add(ch)
                    lowerName.contains(q) || ch.channelKey.contains(q) -> containsMatches.add(ch)
                }
            }
            prefixMatches + containsMatches
        }
    }

    val visiblePickerChannels = remember(filteredChannels) {
        filteredChannels.take(MAX_VISIBLE_CHANNEL_PICKER_ITEMS)
    }

    val mergedDuplicatesSaved = remember(state.availableChannels) {
        state.availableChannels.sumOf { (it.mergedVariants - 1).coerceAtLeast(0) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = adaptive.horizontalPadding),
        contentPadding = PaddingValues(vertical = if (adaptive.isCompactPhone) 16.dp else 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            if (adaptive.isCompactPhone) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Channels Timeline",
                        style = MaterialTheme.typography.headlineMedium.copy(fontSize = 22.sp)
                    )
                    Text(
                        text = buildChannelSubtitle(
                            uniqueCount = state.availableChannels.size,
                            mergedDuplicates = mergedDuplicatesSaved,
                            localClock = localClock,
                            zoneId = state.localZoneId.id
                        ),
                        color = TvPalette.TextMuted,
                        fontSize = 12.sp
                    )
                    if (state.selectedChannelKeys.isNotEmpty()) {
                        UniversalOutlinedButton(onClick = onClearSelectedChannels) {
                            Text("Clear Selected (${state.selectedChannelKeys.size})")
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
                            text = "Channels Timeline",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            text = buildChannelSubtitle(
                                uniqueCount = state.availableChannels.size,
                                mergedDuplicates = mergedDuplicatesSaved,
                                localClock = localClock,
                                zoneId = state.localZoneId.id
                            ),
                            color = TvPalette.TextMuted,
                            fontSize = 13.sp
                        )
                    }

                    if (state.selectedChannelKeys.isNotEmpty()) {
                        UniversalOutlinedButton(onClick = onClearSelectedChannels) {
                            Text("Clear Selected (${state.selectedChannelKeys.size})")
                        }
                    }
                }
            }
        }

        // Channel search & multi-select picker box
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(TvPalette.Surface)
                    .padding(if (adaptive.isCompactPhone) 14.dp else 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = state.channelSearchQuery,
                        onValueChange = onSearchQueryChanged,
                        singleLine = true,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                tint = TvPalette.Accent
                            )
                        },
                        label = {
                            Text(
                                "Type channel name to filter & select multiple...",
                                color = TvPalette.TextMuted
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TvPalette.TextPrimary,
                            unfocusedTextColor = TvPalette.TextPrimary,
                            focusedBorderColor = TvPalette.Accent,
                            unfocusedBorderColor = TvPalette.BorderSubtle
                        ),
                        modifier = Modifier.weight(1f)
                    )

                    if (state.channelSearchQuery.isNotEmpty()) {
                        UniversalOutlinedButton(onClick = { onSearchQueryChanged("") }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear search",
                                modifier = Modifier.size(16.dp)
                            )
                            if (!adaptive.isCompactPhone) {
                                Spacer(Modifier.width(6.dp))
                                Text("Clear")
                            }
                        }
                    }
                }

                if (selectedChannels.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "SELECTED CHANNELS (${selectedChannels.size}) — TAP TO REMOVE",
                            color = TvPalette.Accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(
                                items = selectedChannels,
                                key = { "selected_${it.channelKey}" }
                            ) { channel ->
                                TvSelectableChip(
                                    label = "${channel.displayName} (${channel.upcomingCount})",
                                    selected = true,
                                    onClick = { onToggleChannel(channel.channelKey) }
                                )
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val pickerHeader = if (state.channelSearchQuery.isBlank()) {
                        "SELECT CHANNELS (${state.availableChannels.size} UNIQUE)"
                    } else {
                        "MATCHING CHANNELS (${filteredChannels.size})"
                    }
                    Text(
                        text = pickerHeader,
                        color = TvPalette.TextMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )

                    if (visiblePickerChannels.isEmpty()) {
                        Text(
                            text = if (state.availableChannels.isEmpty()) {
                                "No channels loaded yet. Add or sync an XMLTV EPG feed."
                            } else {
                                "No channels match \"${state.channelSearchQuery}\"."
                            },
                            color = TvPalette.TextMuted,
                            fontSize = 13.sp
                        )
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(
                                items = visiblePickerChannels,
                                key = { "pick_${it.channelKey}" }
                            ) { channel ->
                                val isSelected = channel.channelKey in state.selectedChannelKeys
                                TvSelectableChip(
                                    label = "${channel.displayName} (${channel.upcomingCount})",
                                    selected = isSelected,
                                    onClick = { onToggleChannel(channel.channelKey) }
                                )
                            }
                        }
                        if (filteredChannels.size > MAX_VISIBLE_CHANNEL_PICKER_ITEMS) {
                            Text(
                                text = "Showing first $MAX_VISIBLE_CHANNEL_PICKER_ITEMS of ${filteredChannels.size} deduplicated channels — keep typing to narrow down.",
                                color = TvPalette.TextMuted,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }

        // Timeline Results
        if (state.channelTimelines.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(TvPalette.Surface)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = if (state.selectedChannelKeys.isEmpty()) {
                            "Choose channels above to view their upcoming timeline"
                        } else {
                            "No upcoming shows found for the selected channels"
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Select one or multiple channels using the search box above. Duplicate channel variants (HD / FHD / 4K / SD) are automatically merged into one clean timeline per channel.",
                        color = TvPalette.TextMuted,
                        fontSize = 13.sp
                    )

                    val quickSuggestions = remember(state.availableChannels) {
                        state.availableChannels
                            .sortedByDescending { (if (it.currentProgramTitle != null) 1000 else 0) + it.upcomingCount }
                            .take(8)
                    }
                    if (state.selectedChannelKeys.isEmpty() && quickSuggestions.isNotEmpty()) {
                        Text(
                            text = "QUICK PICK LIVE CHANNELS",
                            color = TvPalette.Accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            quickSuggestions.forEach { channel ->
                                TvSelectableChip(
                                    label = channel.displayName,
                                    selected = false,
                                    onClick = { onToggleChannel(channel.channelKey) }
                                )
                            }
                        }
                    }
                }
            }
        } else {
            item {
                Text(
                    text = "Next Shows Timeline (${state.channelTimelines.size} ${if (state.channelTimelines.size == 1) "channel" else "channels"})",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = if (adaptive.isCompactPhone) 18.sp else 21.sp
                    )
                )
            }

            items(
                items = state.channelTimelines,
                key = { "timeline_${it.channel.channelKey}" }
            ) { timeline ->
                ChannelTimelineRowCard(
                    timeline = timeline,
                    now = state.now,
                    zoneId = state.localZoneId,
                    showTiviMateAction = showTiviMateAction,
                    onSelectProgram = onSelectProgram,
                    onRemoveChannel = { onToggleChannel(timeline.channel.channelKey) },
                    onOpenInTiviMate = { onOpenInTiviMate(timeline.channel.displayName) }
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun ChannelTimelineRowCard(
    timeline: ChannelTimeline,
    now: Instant,
    zoneId: ZoneId,
    showTiviMateAction: Boolean,
    onSelectProgram: (RecommendedProgram) -> Unit,
    onRemoveChannel: () -> Unit,
    onOpenInTiviMate: () -> Unit
) {
    val adaptive = LocalAdaptiveLayout.current
    val channel = timeline.channel

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(TvPalette.Surface)
            .padding(if (adaptive.isCompactPhone) 14.dp else 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Channel Header Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(TvPalette.SurfaceElevated),
                    contentAlignment = Alignment.Center
                ) {
                    if (!channel.iconUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = channel.iconUrl,
                            contentDescription = channel.displayName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(4.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Tv,
                            contentDescription = null,
                            tint = TvPalette.Accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = channel.displayName,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = if (adaptive.isCompactPhone) 16.sp else 18.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val metaParts = buildList {
                        add("${timeline.programs.size} next shows")
                        if (channel.language != "Unknown") add(channel.language)
                        if (channel.mergedVariants > 1) {
                            add("${channel.mergedVariants} duplicate feeds merged")
                        }
                    }
                    Text(
                        text = metaParts.joinToString(" • "),
                        color = TvPalette.TextMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showTiviMateAction) {
                    UniversalOutlinedButton(onClick = onOpenInTiviMate) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Open in TiviMate",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (adaptive.isCompactPhone) "TiviMate" else "Open TiviMate", fontSize = 12.sp)
                    }
                }
                UniversalOutlinedButton(onClick = onRemoveChannel) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Remove channel",
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }

        // Chronological Horizontal Timeline of Live & Upcoming Shows
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 2.dp)
        ) {
            items(
                items = timeline.programs,
                key = { "slot_${channel.channelKey}_${it.program.id}_${it.program.startTime.epochSecond}" }
            ) { recommended ->
                TimelineShowTile(
                    recommended = recommended,
                    now = now,
                    zoneId = zoneId,
                    tileWidth = if (adaptive.isCompactPhone) 224.dp else 258.dp,
                    onClick = { onSelectProgram(recommended) }
                )
            }
        }
    }
}

@Composable
private fun TimelineShowTile(
    recommended: RecommendedProgram,
    now: Instant,
    zoneId: ZoneId,
    tileWidth: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit
) {
    val program = recommended.program
    val isLive = program.isAiringAt(now)
    val minsUntil = program.minutesUntilStart(now)
    val dotColor = when {
        isLive -> TvPalette.LiveGreen
        minsUntil in 0..90 -> TvPalette.Accent
        else -> TvPalette.TextMuted
    }

    UniversalClickableSurface(
        onClick = onClick,
        modifier = Modifier
            .width(tileWidth)
            .height(152.dp),
        shape = RoundedCornerShape(14.dp),
        containerColor = if (isLive) TvPalette.SurfaceElevated else TvPalette.Canvas.copy(alpha = 0.72f),
        focusedContainerColor = TvPalette.SurfaceHighlight,
        borderColor = if (isLive) TvPalette.LiveGreen.copy(alpha = 0.65f) else TvPalette.BorderSubtle,
        focusedBorderColor = TvPalette.Accent,
        borderWidth = if (isLive) 1.5.dp else 1.dp,
        focusedBorderWidth = 2.5.dp,
        focusedScale = 1.03f
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Live progress bar across top edge if currently broadcasting
            if (isLive) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.White.copy(alpha = 0.2f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(program.progressFraction(now))
                            .background(TvPalette.LiveGreen)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top Timeline Node & Time Range
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                tint = if (isLive) TvPalette.LiveGreen else TvPalette.Accent,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = formatTimeRange(program, zoneId),
                                color = if (isLive) TvPalette.LiveGreen else TvPalette.Accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }

                        if (isLive) {
                            StatusPill("LIVE • ${program.minutesRemaining(now)}m", TvPalette.LiveGreen)
                        } else if (minsUntil in 0..90) {
                            StatusPill("IN ${minsUntil}m", TvPalette.Accent)
                        } else {
                            Text(
                                text = "${program.durationMinutes}m",
                                color = TvPalette.TextMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    // Show Title & Subtitle
                    Text(
                        text = program.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 14.sp,
                            lineHeight = 19.sp
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (!program.subTitle.isNullOrBlank()) {
                        Text(
                            text = program.subTitle,
                            color = TvPalette.TextMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Bottom row: Genre + IMDb/RT/Star rating + Bookmark
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = program.genres.take(2).joinToString(" / ").ifBlank { "TV" },
                        color = TvPalette.TextMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 6.dp)
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (program.imdbRating != null || program.rottenTomatoesScore != null) {
                            program.imdbRating?.let { imdb ->
                                Text(
                                    text = "IMDb ${String.format(java.util.Locale.US, "%.1f", imdb)}",
                                    color = TvPalette.Gold,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            program.rottenTomatoesScore?.let { rt ->
                                Text(
                                    text = "\uD83C\uDF45 $rt%",
                                    color = if (rt >= 60) TvPalette.LiveGreen else TvPalette.DangerRed,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        } else {
                            program.rating?.let { rating ->
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = null,
                                    tint = TvPalette.Gold,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = String.format(java.util.Locale.US, "%.1f", rating),
                                    color = TvPalette.Gold,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        if (recommended.isBookmarked) {
                            Icon(
                                imageVector = Icons.Default.Bookmark,
                                contentDescription = "Bookmarked",
                                tint = TvPalette.Gold,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun buildChannelSubtitle(
    uniqueCount: Int,
    mergedDuplicates: Int,
    localClock: String,
    zoneId: String
): String {
    val dedupText = if (mergedDuplicates > 0) {
        "$uniqueCount unique channels ($mergedDuplicates duplicates merged)"
    } else {
        "$uniqueCount channels available"
    }
    return "$dedupText  •  Local time: $localClock ($zoneId)"
}
