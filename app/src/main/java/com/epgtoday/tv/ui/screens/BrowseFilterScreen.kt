package com.epgtoday.tv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.epgtoday.tv.model.LocalTimeFilter
import com.epgtoday.tv.model.RecommendedProgram
import com.epgtoday.tv.model.SortOption
import com.epgtoday.tv.ui.LocalAdaptiveLayout
import com.epgtoday.tv.ui.MainUiState
import com.epgtoday.tv.ui.components.ProgramCard
import com.epgtoday.tv.ui.components.TvSelectableChip
import com.epgtoday.tv.ui.theme.TvPalette
import java.time.format.DateTimeFormatter

private val CLOCK_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BrowseFilterScreen(
    state: MainUiState,
    onToggleLanguage: (String) -> Unit,
    onToggleCountry: (String) -> Unit,
    onToggleGenre: (String) -> Unit,
    onSelectTimeFilter: (LocalTimeFilter) -> Unit,
    onAdjustCustomHours: (Int, Int) -> Unit,
    onToggleIncludeEnded: () -> Unit,
    onSelectMinRating: (Double?) -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onSelectSort: (SortOption) -> Unit,
    onClearFilters: () -> Unit,
    onSelectProgram: (RecommendedProgram) -> Unit
) {
    val adaptive = LocalAdaptiveLayout.current
    val filter = state.filterState
    val facets = state.bundle.facets
    val results = state.bundle.filteredAndSorted
    val localClock = CLOCK_FMT.format(state.now.atZone(state.localZoneId))

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = adaptive.horizontalPadding),
        contentPadding = PaddingValues(vertical = if (adaptive.isCompactPhone) 16.dp else 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        item {
            if (adaptive.isCompactPhone) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Filter & Sort Today",
                        style = MaterialTheme.typography.headlineMedium.copy(fontSize = 22.sp)
                    )
                    Text(
                        text = "Local time: $localClock (${state.localZoneId.id}) • ${results.size}/${state.bundle.totalTodayCount} programs",
                        color = TvPalette.TextMuted,
                        fontSize = 12.sp
                    )
                    if (filter.activeFilterCount > 0) {
                        OutlinedButton(onClick = onClearFilters) {
                            Text("Clear Filters (${filter.activeFilterCount})")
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
                            text = "Filter & Sort Today's Programs",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            text = "Local time: $localClock (${state.localZoneId.id})  •  Showing ${results.size} of ${state.bundle.totalTodayCount} programs today",
                            color = TvPalette.TextMuted,
                            fontSize = 13.sp
                        )
                    }

                    if (filter.activeFilterCount > 0) {
                        OutlinedButton(onClick = onClearFilters) {
                            Text("Clear All Filters (${filter.activeFilterCount})")
                        }
                    }
                }
            }
        }

        // Filter Panel Card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(TvPalette.Surface)
                    .padding(if (adaptive.isCompactPhone) 14.dp else 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Sort Options
                FilterRowSection(title = "SORT BY") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(SortOption.entries) { option ->
                            TvSelectableChip(
                                label = option.label,
                                selected = filter.sortOption == option,
                                onClick = { onSelectSort(option) }
                            )
                        }
                    }
                }

                // Local Time Window
                FilterRowSection(title = "LOCAL TIME (${state.localZoneId.id})") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(LocalTimeFilter.entries) { tf ->
                            val label = if (tf == LocalTimeFilter.CUSTOM) {
                                "Custom (${String.format("%02d", filter.customStartHour)}:00–${String.format("%02d", filter.customEndHour)}:00)"
                            } else {
                                "${tf.label} (${tf.subtitle})"
                            }
                            TvSelectableChip(
                                label = label,
                                selected = filter.timeFilter == tf,
                                onClick = { onSelectTimeFilter(tf) }
                            )
                        }
                        item {
                            TvSelectableChip(
                                label = if (filter.includeEndedToday) "Showing Ended Earlier" else "Include Ended Earlier",
                                selected = filter.includeEndedToday,
                                onClick = onToggleIncludeEnded
                            )
                        }
                    }
                }

                // Custom Hour Steppers (wraps nicely on narrow phones)
                if (filter.timeFilter == LocalTimeFilter.CUSTOM) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(TvPalette.SurfaceElevated)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Custom Local Window:",
                            color = TvPalette.Accent,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                        HourStepper(
                            label = "From",
                            hour = filter.customStartHour,
                            onChange = { next -> onAdjustCustomHours(next, filter.customEndHour) }
                        )
                        HourStepper(
                            label = "To",
                            hour = filter.customEndHour,
                            maxHour = 24,
                            onChange = { next -> onAdjustCustomHours(filter.customStartHour, next) }
                        )
                    }
                }

                // Language Filter
                if (facets.languages.isNotEmpty()) {
                    FilterRowSection(title = "LANGUAGE") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(facets.languages) { lang ->
                                TvSelectableChip(
                                    label = lang,
                                    selected = lang in filter.selectedLanguages,
                                    onClick = { onToggleLanguage(lang) }
                                )
                            }
                        }
                    }
                }

                // Country Filter
                if (facets.countries.isNotEmpty()) {
                    FilterRowSection(title = "COUNTRY") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(facets.countries) { country ->
                                TvSelectableChip(
                                    label = country,
                                    selected = country in filter.selectedCountries,
                                    onClick = { onToggleCountry(country) }
                                )
                            }
                        }
                    }
                }

                // Genre Filter
                if (facets.genres.isNotEmpty()) {
                    FilterRowSection(title = "GENRE") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(facets.genres) { genre ->
                                TvSelectableChip(
                                    label = genre,
                                    selected = genre in filter.selectedGenres,
                                    onClick = { onToggleGenre(genre) }
                                )
                            }
                        }
                    }
                }

                // Min Rating & Search (stacked on compact phone, side-by-side on TV/tablet)
                val thresholds = listOf(null to "Any", 7.0 to "7.0+ ★", 8.0 to "8.0+ ★", 8.5 to "8.5+ ★", 9.0 to "9.0+ ★")
                if (adaptive.isCompactPhone) {
                    FilterRowSection(title = "MINIMUM RATING") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(thresholds) { (value, label) ->
                                TvSelectableChip(
                                    label = label,
                                    selected = filter.minimumRating == value,
                                    onClick = { onSelectMinRating(value) }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = filter.searchQuery,
                        onValueChange = onSearchQueryChanged,
                        singleLine = true,
                        label = { Text("Search title, channel, cast...", color = TvPalette.TextMuted) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TvPalette.TextPrimary,
                            unfocusedTextColor = TvPalette.TextPrimary,
                            focusedBorderColor = TvPalette.Accent,
                            unfocusedBorderColor = TvPalette.BorderSubtle
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1.2f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "MINIMUM RATING",
                                color = TvPalette.TextMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(thresholds) { (value, label) ->
                                    TvSelectableChip(
                                        label = label,
                                        selected = filter.minimumRating == value,
                                        onClick = { onSelectMinRating(value) }
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = filter.searchQuery,
                            onValueChange = onSearchQueryChanged,
                            singleLine = true,
                            label = { Text("Search title, channel, cast...", color = TvPalette.TextMuted) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = TvPalette.TextPrimary,
                                unfocusedTextColor = TvPalette.TextPrimary,
                                focusedBorderColor = TvPalette.Accent,
                                unfocusedBorderColor = TvPalette.BorderSubtle
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Results Section Header
        item {
            Text(
                text = "Results (${results.size}) — ${filter.sortOption.label}",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = if (adaptive.isCompactPhone) 18.sp else 21.sp
                )
            )
        }

        if (results.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(TvPalette.Surface)
                        .padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "No matching TV programs found",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Try broadening your local time window, clearing a country/language/genre filter, or toggling 'Include Ended Earlier'.",
                        color = TvPalette.TextMuted
                    )
                }
            }
        } else {
            val cols = adaptive.gridColumns.coerceAtLeast(1)
            val rows = results.chunked(cols)
            items(rows) { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    rowItems.forEach { rec ->
                        ProgramCard(
                            recommended = rec,
                            now = state.now,
                            zoneId = state.localZoneId,
                            cardWidth = null,
                            onClick = { onSelectProgram(rec) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(cols - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun FilterRowSection(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            color = TvPalette.TextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
        content()
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun HourStepper(
    label: String,
    hour: Int,
    maxHour: Int = 23,
    onChange: (Int) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(text = "$label:", color = TvPalette.TextSecondary, fontSize = 13.sp)
        OutlinedButton(onClick = { onChange((hour - 1).coerceAtLeast(0)) }) {
            Text("-")
        }
        Text(
            text = String.format("%02d:00", hour),
            color = TvPalette.TextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp
        )
        OutlinedButton(onClick = { onChange((hour + 1).coerceAtMost(maxHour)) }) {
            Text("+")
        }
    }
}
