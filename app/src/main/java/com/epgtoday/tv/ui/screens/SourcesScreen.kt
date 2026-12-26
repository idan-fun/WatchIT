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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.epgtoday.tv.model.EpgSource
import com.epgtoday.tv.ui.LocalAdaptiveLayout
import com.epgtoday.tv.ui.MainUiState
import com.epgtoday.tv.ui.components.StatusPill
import com.epgtoday.tv.ui.components.TvSelectableChip
import com.epgtoday.tv.ui.theme.TvPalette
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val SYNC_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

private data class QuickPresetFeed(val name: String, val url: String)

private val QUICK_PRESETS = listOf(
    QuickPresetFeed(
        name = "EPGShare01 — United States",
        url = "https://epgshare01.online/epgshare01/epg_ripper_US1.xml.gz"
    ),
    QuickPresetFeed(
        name = "EPGShare01 — United Kingdom",
        url = "https://epgshare01.online/epgshare01/epg_ripper_UK1.xml.gz"
    ),
    QuickPresetFeed(
        name = "EPGShare01 — Israel",
        url = "https://epgshare01.online/epgshare01/epg_ripper_IL1.xml.gz"
    ),
    QuickPresetFeed(
        name = "EPGShare01 — France",
        url = "https://epgshare01.online/epgshare01/epg_ripper_FR1.xml.gz"
    ),
    QuickPresetFeed(
        name = "EPGShare01 — Germany",
        url = "https://epgshare01.online/epgshare01/epg_ripper_DE1.xml.gz"
    )
)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SourcesScreen(
    state: MainUiState,
    onAddSource: (name: String, url: String) -> Unit,
    onToggleSource: (String) -> Unit,
    onRemoveSource: (String) -> Unit,
    onRefreshAll: () -> Unit
) {
    val adaptive = LocalAdaptiveLayout.current
    var nameInput by remember { mutableStateOf("") }
    var urlInput by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = adaptive.horizontalPadding),
        contentPadding = PaddingValues(vertical = if (adaptive.isCompactPhone) 16.dp else 22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        item {
            if (adaptive.isCompactPhone) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "EPG Links Manager",
                        style = MaterialTheme.typography.headlineMedium.copy(fontSize = 22.sp)
                    )
                    Text(
                        text = "Add one or more XMLTV EPG URLs (.xml or .xml.gz). Enabled feeds are parsed concurrently.",
                        color = TvPalette.TextMuted,
                        fontSize = 12.sp
                    )
                    Button(
                        onClick = onRefreshAll,
                        colors = ButtonDefaults.colors(
                            containerColor = TvPalette.Accent,
                            contentColor = Color(0xFF041421)
                        )
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.isSyncing) "Syncing..." else "Refresh All Feeds", fontWeight = FontWeight.Bold)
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
                            text = "EPG Links Manager",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            text = "Add one or more XMLTV EPG URLs (.xml or .xml.gz). All enabled feeds are parsed concurrently and merged.",
                            color = TvPalette.TextMuted,
                            fontSize = 13.sp
                        )
                    }

                    Button(
                        onClick = onRefreshAll,
                        colors = ButtonDefaults.colors(
                            containerColor = TvPalette.Accent,
                            contentColor = Color(0xFF041421)
                        )
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.isSyncing) "Syncing..." else "Refresh All Feeds", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Add New EPG Link Card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(TvPalette.Surface)
                    .padding(if (adaptive.isCompactPhone) 16.dp else 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Add XMLTV EPG Link",
                    style = MaterialTheme.typography.titleMedium
                )

                val textFieldColors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TvPalette.TextPrimary,
                    unfocusedTextColor = TvPalette.TextPrimary,
                    focusedBorderColor = TvPalette.Accent,
                    unfocusedBorderColor = TvPalette.BorderSubtle
                )

                if (adaptive.isCompactPhone) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        singleLine = true,
                        label = { Text("Feed Label (optional)", color = TvPalette.TextMuted) },
                        colors = textFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        singleLine = true,
                        label = { Text("https://example.com/guide.xml or .xml.gz", color = TvPalette.TextMuted) },
                        colors = textFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            if (urlInput.isNotBlank()) {
                                onAddSource(nameInput, urlInput)
                                nameInput = ""
                                urlInput = ""
                            }
                        },
                        colors = ButtonDefaults.colors(
                            containerColor = TvPalette.Accent,
                            contentColor = Color(0xFF041421)
                        )
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add & Parse", fontWeight = FontWeight.Bold)
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = nameInput,
                            onValueChange = { nameInput = it },
                            singleLine = true,
                            label = { Text("Feed Label (optional)", color = TvPalette.TextMuted) },
                            colors = textFieldColors,
                            modifier = Modifier.weight(0.8f)
                        )

                        OutlinedTextField(
                            value = urlInput,
                            onValueChange = { urlInput = it },
                            singleLine = true,
                            label = { Text("https://example.com/guide.xml or .xml.gz", color = TvPalette.TextMuted) },
                            colors = textFieldColors,
                            modifier = Modifier.weight(1.7f)
                        )

                        Button(
                            onClick = {
                                if (urlInput.isNotBlank()) {
                                    onAddSource(nameInput, urlInput)
                                    nameInput = ""
                                    urlInput = ""
                                }
                            },
                            colors = ButtonDefaults.colors(
                                containerColor = TvPalette.Accent,
                                contentColor = Color(0xFF041421)
                            )
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add & Parse", fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Quick-add public XMLTV feeds
                Text(
                    text = if (adaptive.isTv) {
                        "Quick-Add Public XMLTV Presets (or paste any custom URL above using Google TV phone remote):"
                    } else {
                        "Quick-Add Public XMLTV Presets (or paste any custom .xml / .xml.gz link above):"
                    },
                    color = TvPalette.TextMuted,
                    fontSize = 12.sp
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(QUICK_PRESETS) { preset ->
                        val alreadyAdded = state.sources.any { it.url.equals(preset.url, ignoreCase = true) }
                        TvSelectableChip(
                            label = if (alreadyAdded) "${preset.name} (Added)" else "+ ${preset.name}",
                            selected = alreadyAdded,
                            onClick = {
                                if (!alreadyAdded) {
                                    onAddSource(preset.name, preset.url)
                                }
                            }
                        )
                    }
                }
            }
        }

        // Configured Sources List
        item {
            Text(
                text = "Configured EPG Sources (${state.sources.size})",
                style = MaterialTheme.typography.headlineSmall
            )
        }

        items(state.sources, key = { it.id }) { source ->
            SourceRowCard(
                source = source,
                zoneId = state.localZoneId,
                compact = adaptive.isCompactPhone,
                onToggle = { onToggleSource(source.id) },
                onRemove = { onRemoveSource(source.id) }
            )
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SourceRowCard(
    source: EpgSource,
    zoneId: ZoneId,
    compact: Boolean,
    onToggle: () -> Unit,
    onRemove: () -> Unit
) {
    val statusLine = when {
        source.lastError != null -> "Error: ${source.lastError}"
        source.lastSyncedEpochMillis != null -> {
            val syncedAt = SYNC_FMT.format(Instant.ofEpochMilli(source.lastSyncedEpochMillis).atZone(zoneId))
            "${source.channelCount} channels  •  ${source.programCount} programs  •  Synced at $syncedAt"
        }
        else -> "Pending sync"
    }

    if (compact) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(TvPalette.Surface)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(text = source.name, style = MaterialTheme.typography.titleMedium)
                SourceStatusBadge(source)
            }
            Text(text = source.url, color = TvPalette.Accent, fontSize = 12.sp)
            Text(
                text = statusLine,
                color = if (source.lastError != null) TvPalette.DangerRed else TvPalette.TextMuted,
                fontSize = 12.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onToggle) {
                    Text(if (source.enabled) "Disable" else "Enable")
                }
                OutlinedButton(onClick = onRemove) {
                    Icon(Icons.Default.Delete, contentDescription = "Remove", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Remove")
                }
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(TvPalette.Surface)
                .padding(18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f).padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = source.name,
                        style = MaterialTheme.typography.titleMedium
                    )
                    SourceStatusBadge(source)
                }

                Text(
                    text = source.url,
                    color = TvPalette.Accent,
                    fontSize = 12.sp
                )

                Text(
                    text = statusLine,
                    color = if (source.lastError != null) TvPalette.DangerRed else TvPalette.TextMuted,
                    fontSize = 12.sp
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onToggle) {
                    Text(if (source.enabled) "Disable" else "Enable")
                }
                OutlinedButton(onClick = onRemove) {
                    Icon(Icons.Default.Delete, contentDescription = "Remove", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Remove")
                }
            }
        }
    }
}

@Composable
private fun SourceStatusBadge(source: EpgSource) {
    when {
        !source.enabled -> StatusPill("DISABLED", TvPalette.TextMuted)
        source.lastError != null -> StatusPill("SYNC ERROR", TvPalette.DangerRed)
        source.lastSyncedEpochMillis != null -> StatusPill("ACTIVE", TvPalette.LiveGreen)
    }
}
