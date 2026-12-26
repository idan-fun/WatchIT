package com.epgtoday.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.epgtoday.tv.model.ProgramAiring
import com.epgtoday.tv.model.RecommendedProgram
import com.epgtoday.tv.model.TvProgram
import com.epgtoday.tv.ui.LocalAdaptiveLayout
import com.epgtoday.tv.ui.theme.TvPalette
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

fun formatTimeRange(program: TvProgram, zoneId: ZoneId): String {
    val start = TIME_FMT.format(program.localStart(zoneId))
    val end = TIME_FMT.format(program.localEnd(zoneId))
    return "$start – $end"
}

fun formatAiringTimeRange(airing: ProgramAiring, zoneId: ZoneId): String {
    val start = TIME_FMT.format(airing.localStart(zoneId))
    val end = TIME_FMT.format(airing.localEnd(zoneId))
    return "$start – $end"
}

fun formatCompactAiringsSummary(
    airings: List<ProgramAiring>,
    zoneId: ZoneId,
    maxVisible: Int = 3
): String {
    if (airings.isEmpty()) return ""
    val distinctChannels = airings.map { it.channelName }.distinct()
    if (distinctChannels.size == 1) {
        val shown = airings.take(maxVisible + 1).map { TIME_FMT.format(it.localStart(zoneId)) }
        val extra = airings.size - shown.size
        val suffix = if (extra > 0) " +$extra more" else ""
        return "${distinctChannels.first()}: ${shown.joinToString(", ")}$suffix"
    }
    val shown = airings.take(maxVisible).map { airing ->
        "${airing.channelName} ${TIME_FMT.format(airing.localStart(zoneId))}"
    }
    val extra = airings.size - shown.size
    val suffix = if (extra > 0) " • +$extra more" else ""
    return shown.joinToString(" • ") + suffix
}

fun genreGradient(genres: List<String>, seed: String): List<Color> {
    val primary = genres.firstOrNull()?.lowercase().orEmpty()
    return when {
        "sci-fi" in primary -> listOf(Color(0xFF0F2942), Color(0xFF1E1B4B))
        "movie" in primary -> listOf(Color(0xFF2B1B3D), Color(0xFF131B2E))
        "documentary" in primary -> listOf(Color(0xFF0D332B), Color(0xFF0F1E2E))
        "sports" in primary -> listOf(Color(0xFF123524), Color(0xFF1E293B))
        "comedy" in primary -> listOf(Color(0xFF3F2312), Color(0xFF1E1B2E))
        "thriller" in primary || "crime" in primary -> listOf(Color(0xFF3A1420), Color(0xFF111827))
        "news" in primary -> listOf(Color(0xFF1E293B), Color(0xFF0F172A))
        "animation" in primary -> listOf(Color(0xFF1E2452), Color(0xFF31173C))
        else -> {
            val palettes = listOf(
                listOf(Color(0xFF172554), Color(0xFF0F172A)),
                listOf(Color(0xFF1E293B), Color(0xFF134E4A)),
                listOf(Color(0xFF312E81), Color(0xFF0F172A))
            )
            palettes[abs(seed.hashCode()) % palettes.size]
        }
    }
}

@Composable
fun TvSelectableChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    UniversalClickableSurface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        containerColor = if (selected) TvPalette.Accent.copy(alpha = 0.22f) else TvPalette.SurfaceElevated,
        focusedContainerColor = if (selected) TvPalette.Accent else TvPalette.SurfaceHighlight,
        contentColor = if (selected) TvPalette.Accent else TvPalette.TextSecondary,
        focusedContentColor = if (selected) Color(0xFF041421) else TvPalette.TextPrimary,
        borderColor = if (selected) TvPalette.Accent else TvPalette.BorderSubtle,
        focusedBorderColor = TvPalette.Accent,
        borderWidth = 1.dp,
        focusedBorderWidth = 2.dp,
        focusedScale = 1.04f
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 13.sp
                ),
                maxLines = 1
            )
        }
    }
}

@Composable
fun ProgramCard(
    recommended: RecommendedProgram,
    now: Instant,
    zoneId: ZoneId,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp? = 280.dp
) {
    val program = recommended.program
    val isLive = program.isAiringAt(now)
    val isEnded = program.hasEndedAt(now)
    val gradientColors = genreGradient(program.genres, program.title)
    val airings = program.allAirings
    val distinctChannels = program.distinctChannelNames

    val sizeModifier = if (cardWidth != null) {
        modifier.width(cardWidth).height(234.dp)
    } else {
        modifier.fillMaxWidth().height(234.dp)
    }

    UniversalClickableSurface(
        onClick = onClick,
        modifier = sizeModifier,
        shape = RoundedCornerShape(14.dp),
        containerColor = TvPalette.Surface,
        focusedContainerColor = TvPalette.SurfaceElevated,
        borderColor = TvPalette.BorderSubtle,
        focusedBorderColor = TvPalette.Accent,
        borderWidth = 1.dp,
        focusedBorderWidth = 2.5.dp,
        focusedScale = 1.03f
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top visual backdrop area
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
                    .background(Brush.linearGradient(gradientColors))
            ) {
                if (!program.posterUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = program.posterUrl,
                        contentDescription = program.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Black.copy(alpha = 0.25f), Color.Black.copy(alpha = 0.72f))
                                )
                            )
                    )
                }

                // Top badges row: Channel pill (left, ellipsized before colliding) + Rating pill (right)
                val channelBadgeText = if (distinctChannels.size > 1) {
                    "${program.channelName} +${distinctChannels.size - 1} ch"
                } else {
                    program.channelName
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(end = 6.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tv,
                            contentDescription = null,
                            tint = TvPalette.Accent,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = channelBadgeText,
                            color = TvPalette.TextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Rating pill (top-right): shows IMDb & Rotten Tomatoes when enriched, or EPG star rating
                    if (program.imdbRating != null || program.rottenTomatoesScore != null || program.rating != null) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.Black.copy(alpha = 0.72f))
                                .padding(horizontal = 7.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (program.imdbRating != null || program.rottenTomatoesScore != null) {
                                program.imdbRating?.let { imdb ->
                                    Text(
                                        text = "IMDb ${String.format(java.util.Locale.US, "%.1f", imdb)}",
                                        color = TvPalette.Gold,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                program.rottenTomatoesScore?.let { rt ->
                                    Text(
                                        text = "\uD83C\uDF45 $rt%",
                                        color = if (rt >= 60) TvPalette.LiveGreen else TvPalette.DangerRed,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            } else {
                                program.rating?.let { rating ->
                                    Icon(
                                        imageVector = Icons.Default.Star,
                                        contentDescription = null,
                                        tint = TvPalette.Gold,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = String.format(java.util.Locale.US, "%.1f", rating),
                                        color = TvPalette.Gold,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }

                // Bottom status / reason badge
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    when {
                        isLive -> StatusPill("LIVE • ${program.minutesRemaining(now)}m left", TvPalette.LiveGreen)
                        isEnded -> StatusPill("ENDED", TvPalette.TextMuted)
                        program.minutesUntilStart(now) in 0..90 -> {
                            StatusPill("IN ${program.minutesUntilStart(now)}m", TvPalette.Accent)
                        }
                        recommended.reasons.isNotEmpty() -> {
                            StatusPill(recommended.reasons.first(), TvPalette.AccentDark)
                        }
                    }
                    if (recommended.isBookmarked) {
                        Icon(
                            imageVector = Icons.Default.Bookmark,
                            contentDescription = "Bookmarked",
                            tint = TvPalette.Gold,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                // Live progress bar at bottom edge of image
                if (isLive) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .height(3.dp)
                            .background(Color.White.copy(alpha = 0.25f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(program.progressFraction(now))
                                .background(TvPalette.LiveGreen)
                        )
                    }
                }
            }

            // Bottom metadata area
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = program.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            tint = TvPalette.Accent,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = formatTimeRange(program, zoneId),
                            color = TvPalette.Accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        Text(
                            text = if (airings.size > 1) "• ${airings.size} times" else "• ${program.durationMinutes}m",
                            color = if (airings.size > 1) TvPalette.Gold else TvPalette.TextMuted,
                            fontSize = 12.sp,
                            fontWeight = if (airings.size > 1) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1
                        )
                    }
                    if (airings.size > 1) {
                        Text(
                            text = formatCompactAiringsSummary(airings, zoneId, maxVisible = 3),
                            color = TvPalette.TextSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Text(
                    text = listOfNotNull(
                        program.genres.take(2).joinToString(" / ").takeIf { it.isNotBlank() },
                        program.language.takeIf { it != "Unknown" },
                        program.country.takeIf { it != "International" }
                    ).joinToString(" • "),
                    color = TvPalette.TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun StatusPill(text: String, color: Color) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.24f))
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = text,
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HeroSpotlightBanner(
    recommended: RecommendedProgram,
    now: Instant,
    zoneId: ZoneId,
    onOpenDetails: () -> Unit,
    onToggleBookmark: () -> Unit,
    modifier: Modifier = Modifier
) {
    val adaptive = LocalAdaptiveLayout.current
    val program = recommended.program
    val gradient = genreGradient(program.genres, program.title)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = if (adaptive.isCompactPhone) 190.dp else 220.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(
                        TvPalette.SurfaceElevated,
                        gradient.first(),
                        gradient.last()
                    )
                )
            )
            .padding(if (adaptive.isCompactPhone) 16.dp else 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(if (adaptive.isCompactPhone) 1f else 0.78f)
                .align(Alignment.CenterStart),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val heroAirings = program.allAirings
            val heroChannels = program.distinctChannelNames
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill("TOP PICK TODAY • ${recommended.score.toInt()}% MATCH", TvPalette.Accent)
                if (program.isAiringAt(now)) {
                    StatusPill("LIVE NOW", TvPalette.LiveGreen)
                }
                if (heroAirings.size > 1) {
                    val countLabel = if (heroChannels.size > 1) {
                        "${heroAirings.size} AIRINGS • ${heroChannels.size} CHANNELS"
                    } else {
                        "${heroAirings.size} AIRINGS TODAY"
                    }
                    StatusPill(countLabel, TvPalette.AccentDark)
                }
                if (program.imdbRating != null || program.rottenTomatoesScore != null) {
                    program.imdbRating?.let { imdb ->
                        StatusPill("IMDb ${String.format(java.util.Locale.US, "%.1f", imdb)} / 10", TvPalette.Gold)
                    }
                    program.rottenTomatoesScore?.let { rt ->
                        StatusPill("\uD83C\uDF45 $rt% RT", if (rt >= 60) TvPalette.LiveGreen else TvPalette.DangerRed)
                    }
                } else {
                    program.rating?.let { rating ->
                        StatusPill("★ ${String.format(java.util.Locale.US, "%.1f", rating)} / 10", TvPalette.Gold)
                    }
                }
            }

            Text(
                text = program.title,
                style = MaterialTheme.typography.displaySmall.copy(
                    fontSize = if (adaptive.isCompactPhone) 22.sp else 28.sp,
                    lineHeight = if (adaptive.isCompactPhone) 28.sp else 34.sp
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = buildString {
                    append(program.channelName)
                    append("  •  ")
                    append(formatTimeRange(program, zoneId))
                    append("  •  ")
                    append(program.genres.joinToString(", "))
                    append("  •  ")
                    append("${program.language} (${program.country})")
                },
                color = TvPalette.Accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = if (adaptive.isCompactPhone) 2 else 1,
                overflow = TextOverflow.Ellipsis
            )

            if (heroAirings.size > 1) {
                Text(
                    text = "Times & Channels: ${formatCompactAiringsSummary(heroAirings, zoneId, maxVisible = 4)}",
                    color = TvPalette.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!program.description.isNullOrBlank()) {
                Text(
                    text = program.description,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (adaptive.isCompactPhone) 3 else 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                UniversalPrimaryButton(onClick = onOpenDetails) {
                    Text("Program Details", fontWeight = FontWeight.Bold)
                }

                UniversalOutlinedButton(onClick = onToggleBookmark) {
                    Icon(
                        imageVector = if (recommended.isBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (recommended.isBookmarked) "Saved" else "Watchlist")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProgramDetailOverlay(
    recommended: RecommendedProgram,
    now: Instant,
    zoneId: ZoneId,
    onToggleBookmark: () -> Unit,
    onClose: () -> Unit,
    showTiviMateAction: Boolean = false,
    onOpenInTiviMate: ((String) -> Unit)? = null
) {
    val adaptive = LocalAdaptiveLayout.current
    val program = recommended.program
    val gradient = genreGradient(program.genres, program.title)
    val airings = program.allAirings
    val distinctChannels = program.distinctChannelNames
    val primaryActionFocusRequester = remember { FocusRequester() }

    LaunchedEffect(program.id) {
        runCatching { primaryActionFocusRequester.requestFocus() }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.82f))
                .padding(if (adaptive.isCompactPhone) 14.dp else 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(if (adaptive.isCompactPhone) 0.98f else 0.86f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Brush.verticalGradient(listOf(gradient.first(), TvPalette.Surface)))
                    .padding(if (adaptive.isCompactPhone) 16.dp else 22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Pinned Top Header (always visible on TV regardless of description or airing list length)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    FlowRow(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusPill("${recommended.score.toInt()}% MATCH", TvPalette.Accent)
                        if (program.isAiringAt(now)) {
                            StatusPill("ON NOW • ${program.minutesRemaining(now)}m left", TvPalette.LiveGreen)
                        } else if (program.hasEndedAt(now)) {
                            StatusPill("ENDED TODAY", TvPalette.TextMuted)
                        } else {
                            StatusPill("STARTS ${TIME_FMT.format(program.localStart(zoneId))}", TvPalette.AccentDark)
                        }
                        if (program.imdbRating != null || program.rottenTomatoesScore != null) {
                            program.imdbRating?.let { imdb ->
                                StatusPill("IMDb ${String.format(java.util.Locale.US, "%.1f", imdb)} / 10", TvPalette.Gold)
                            }
                            program.rottenTomatoesScore?.let { rt ->
                                StatusPill("\uD83C\uDF45 $rt% Rotten Tomatoes", if (rt >= 60) TvPalette.LiveGreen else TvPalette.DangerRed)
                            }
                        } else {
                            program.rating?.let {
                                StatusPill("★ ${String.format(java.util.Locale.US, "%.1f", it)} / 10", TvPalette.Gold)
                            }
                        }
                        program.parentalRating?.let {
                            StatusPill(it, TvPalette.TextMuted)
                        }
                    }

                    UniversalOutlinedButton(onClick = onClose) {
                        Icon(Icons.Default.Close, contentDescription = "Close", modifier = Modifier.size(16.dp))
                        if (!adaptive.isCompactPhone) {
                            Spacer(Modifier.width(6.dp))
                            Text("Close", maxLines = 1, softWrap = false)
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = program.title,
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontSize = if (adaptive.isCompactPhone) 22.sp else 28.sp,
                            lineHeight = if (adaptive.isCompactPhone) 28.sp else 34.sp
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (!program.subTitle.isNullOrBlank()) {
                        Text(
                            text = program.subTitle,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontSize = if (adaptive.isCompactPhone) 15.sp else 18.sp
                            ),
                            color = TvPalette.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // 2. Scrollable Middle Details Body
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(TvPalette.Canvas.copy(alpha = 0.65f))
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DetailMetaColumn(
                            label = if (distinctChannels.size > 1) "Channels (${distinctChannels.size})" else "Channel",
                            value = distinctChannels.joinToString(", ")
                        )
                        DetailMetaColumn(
                            label = if (airings.size > 1) "Next / Primary Time" else "Local Time",
                            value = "${formatTimeRange(program, zoneId)} (${program.durationMinutes}m)"
                        )
                        DetailMetaColumn("Language", program.language)
                        DetailMetaColumn("Country", program.country)
                        DetailMetaColumn("Genres", program.genres.joinToString(", "))
                    }

                    // Full list of broadcast times & channels when airing multiple times or on multiple channels
                    if (airings.size > 1) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(TvPalette.Canvas.copy(alpha = 0.65f))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "ALL BROADCAST TIMES & CHANNELS TODAY (${airings.size})",
                                color = TvPalette.Accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                airings.forEach { airing ->
                                    val airingLive = airing.isAiringAt(now)
                                    val airingEnded = airing.hasEndedAt(now)
                                    val dotColor = when {
                                        airingLive -> TvPalette.LiveGreen
                                        airingEnded -> TvPalette.TextMuted
                                        else -> TvPalette.Accent
                                    }
                                    val statusSuffix = when {
                                        airingLive -> " • LIVE (${airing.minutesRemaining(now)}m left)"
                                        airingEnded -> " • Ended"
                                        else -> ""
                                    }
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(TvPalette.SurfaceElevated)
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(dotColor)
                                        )
                                        Text(
                                            text = "${airing.channelName}  •  ${formatAiringTimeRange(airing, zoneId)}$statusSuffix",
                                            color = if (airingEnded) TvPalette.TextMuted else TvPalette.TextPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = if (airingLive) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (recommended.reasons.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Why Recommended:",
                                color = TvPalette.TextMuted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                            recommended.reasons.forEach { reason ->
                                StatusPill(reason, TvPalette.AccentDark)
                            }
                        }
                    }

                    if (!program.description.isNullOrBlank()) {
                        Text(
                            text = program.description,
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
                            color = TvPalette.TextPrimary
                        )
                    }

                    if (program.directors.isNotEmpty() || program.actors.isNotEmpty() || program.releaseYear != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            program.releaseYear?.let {
                                Text("Release Year: $it", color = TvPalette.TextMuted, fontSize = 13.sp)
                            }
                            if (program.directors.isNotEmpty()) {
                                Text("Director: ${program.directors.joinToString(", ")}", color = TvPalette.TextMuted, fontSize = 13.sp)
                            }
                            if (program.actors.isNotEmpty()) {
                                Text("Cast: ${program.actors.joinToString(", ")}", color = TvPalette.TextMuted, fontSize = 13.sp)
                            }
                        }
                    }
                }

                // 3. Pinned Bottom Action Bar (always visible & reachable on 1080p TV without scrolling)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(TvPalette.BorderSubtle.copy(alpha = 0.7f))
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    UniversalPrimaryButton(
                        onClick = onToggleBookmark,
                        modifier = Modifier.focusRequester(primaryActionFocusRequester),
                        containerColor = if (recommended.isBookmarked) TvPalette.Gold else TvPalette.Accent,
                        contentColor = Color(0xFF041421)
                    ) {
                        Icon(
                            imageVector = if (recommended.isBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (recommended.isBookmarked) "Remove from Watchlist" else "Add to Watchlist",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    if (showTiviMateAction && onOpenInTiviMate != null) {
                        UniversalOutlinedButton(onClick = { onOpenInTiviMate(program.channelName) }) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Open TiviMate", maxLines = 1, softWrap = false)
                        }
                    }

                    UniversalOutlinedButton(onClick = onClose) {
                        Text("Back to Guide", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailMetaColumn(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text = label.uppercase(), color = TvPalette.TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Text(
            text = value,
            color = TvPalette.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
