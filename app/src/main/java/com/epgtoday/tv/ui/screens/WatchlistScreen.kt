package com.epgtoday.tv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.epgtoday.tv.model.RecommendedProgram
import com.epgtoday.tv.ui.LocalAdaptiveLayout
import com.epgtoday.tv.ui.MainUiState
import com.epgtoday.tv.ui.components.ProgramCard
import com.epgtoday.tv.ui.theme.TvPalette

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun WatchlistScreen(
    state: MainUiState,
    onSelectProgram: (RecommendedProgram) -> Unit
) {
    val adaptive = LocalAdaptiveLayout.current

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = adaptive.horizontalPadding),
        contentPadding = PaddingValues(vertical = if (adaptive.isCompactPhone) 16.dp else 22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Today's Watchlist (${state.bookmarkedPrograms.size})",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = if (adaptive.isCompactPhone) 22.sp else 26.sp
                    )
                )
                Text(
                    text = "Saved programs for today in your local timezone. Bookmarking shows also boosts similar genres in your recommendations.",
                    color = TvPalette.TextMuted,
                    fontSize = 13.sp
                )
            }
        }

        if (state.bookmarkedPrograms.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(TvPalette.Surface)
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Your Watchlist is empty",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Open any recommended program and select 'Add to Watchlist' to track it for today.",
                        color = TvPalette.TextMuted
                    )
                }
            }
        } else {
            val cols = adaptive.gridColumns.coerceAtLeast(1)
            val rows = state.bookmarkedPrograms.chunked(cols)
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
    }
}
