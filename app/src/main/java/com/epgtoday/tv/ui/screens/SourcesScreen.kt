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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.epgtoday.tv.data.SourceSyncPhase
import com.epgtoday.tv.data.SourceSyncProgress
import com.epgtoday.tv.model.EpgSource
import com.epgtoday.tv.ui.LocalAdaptiveLayout
import com.epgtoday.tv.ui.MainUiState
import com.epgtoday.tv.ui.components.StatusPill
import com.epgtoday.tv.ui.components.TvSelectableChip
import com.epgtoday.tv.ui.components.UniversalOutlinedButton
import com.epgtoday.tv.ui.components.UniversalPrimaryButton
import com.epgtoday.tv.ui.formatByteSize
import com.epgtoday.tv.ui.formatCompactCount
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

@Composable
fun SourcesScreen(
    state: MainUiState,
    onAddSource: (name: String, url: String) -> Unit,
    onUpdateSource: (sourceId: String, name: String, url: String) -> Unit,
    onRetrySource: (String) -> Unit,
    onToggleSource: (String) -> Unit,
    onRemoveSource: (String) -> Unit,
    onRefreshAll: () -> Unit,
    onCancelSync: () -> Unit,
    onSaveOmdbApiKey: (String) -> Unit
) {
    val adaptive = LocalAdaptiveLayout.current
    val focusManager = LocalFocusManager.current
    var nameInput by remember { mutableStateOf("") }
    var urlInput by remember { mutableStateOf("") }
    var urlError by remember { mutableStateOf<String?>(null) }

    fun submitNewFeed() {
        val trimmedUrl = urlInput.trim()
        if (trimmedUrl.isBlank()) {
            urlError = "Please enter an XMLTV EPG URL (e.g. https://.../guide.xml.gz)"
            return
        }
        urlError = null
        onAddSource(nameInput, trimmedUrl)
        nameInput = ""
        urlInput = ""
        focusManager.clearFocus()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = adaptive.horizontalPadding),
        contentPadding = PaddingValues(vertical = if (adaptive.isCompactPhone) 16.dp else 22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            if (adaptive.isCompactPhone) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "EPG Links Manager",
                        style = MaterialTheme.typography.headlineMedium.copy(fontSize = 22.sp)
                    )
                    Text(
                        text = "Add one or more XMLTV EPG URLs (.xml or .xml.gz). Feeds stream continuously as they parse.",
                        color = TvPalette.TextMuted,
                        fontSize = 12.sp
                    )
                    UniversalPrimaryButton(
                        onClick = if (state.isSyncing) onCancelSync else onRefreshAll,
                        containerColor = if (state.isSyncing) TvPalette.SurfaceElevated else TvPalette.Accent,
                        contentColor = if (state.isSyncing) TvPalette.TextPrimary else androidx.compose.ui.graphics.Color(0xFF041421)
                    ) {
                        Icon(
                            imageVector = if (state.isSyncing) Icons.Default.Close else Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (state.isSyncing) "Stop Sync" else "Refresh All Feeds",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "EPG Links Manager",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            text = "Add one or more XMLTV EPG URLs (.xml or .xml.gz). All enabled feeds stream concurrently and update live.",
                            color = TvPalette.TextMuted,
                            fontSize = 13.sp
                        )
                    }

                    UniversalPrimaryButton(
                        onClick = if (state.isSyncing) onCancelSync else onRefreshAll,
                        containerColor = if (state.isSyncing) TvPalette.SurfaceElevated else TvPalette.Accent,
                        contentColor = if (state.isSyncing) TvPalette.TextPrimary else androidx.compose.ui.graphics.Color(0xFF041421)
                    ) {
                        Icon(
                            imageVector = if (state.isSyncing) Icons.Default.Close else Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (state.isSyncing) "Stop Sync" else "Refresh All Feeds",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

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
                    unfocusedBorderColor = TvPalette.BorderSubtle,
                    errorBorderColor = TvPalette.DangerRed
                )

                if (adaptive.isCompactPhone) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        singleLine = true,
                        label = { Text("Feed Label (optional)", color = TvPalette.TextMuted) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        colors = textFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = {
                            urlInput = it
                            if (urlError != null) urlError = null
                        },
                        singleLine = true,
                        isError = urlError != null,
                        label = { Text("https://example.com/guide.xml or .xml.gz", color = TvPalette.TextMuted) },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { submitNewFeed() }),
                        colors = textFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    urlError?.let { err ->
                        Text(text = err, color = TvPalette.DangerRed, fontSize = 12.sp)
                    }
                    UniversalPrimaryButton(
                        onClick = ::submitNewFeed,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add & Parse", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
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
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            colors = textFieldColors,
                            modifier = Modifier.weight(0.8f)
                        )

                        OutlinedTextField(
                            value = urlInput,
                            onValueChange = {
                                urlInput = it
                                if (urlError != null) urlError = null
                            },
                            singleLine = true,
                            isError = urlError != null,
                            label = { Text("https://example.com/guide.xml or .xml.gz", color = TvPalette.TextMuted) },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = { submitNewFeed() }),
                            colors = textFieldColors,
                            modifier = Modifier.weight(1.7f)
                        )

                        UniversalPrimaryButton(onClick = ::submitNewFeed) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add & Parse", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                    }
                    urlError?.let { err ->
                        Text(text = err, color = TvPalette.DangerRed, fontSize = 12.sp)
                    }
                }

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

        item {
            Text(
                text = "Configured EPG Sources (${state.sources.size})",
                style = MaterialTheme.typography.headlineSmall
            )
        }

        items(state.sources, key = { it.id }) { source ->
            SourceRowCard(
                source = source,
                liveProgress = state.sourceProgress[source.id],
                zoneId = state.localZoneId,
                compact = adaptive.isCompactPhone,
                isSyncing = state.isSyncing,
                onSaveEdit = { newName, newUrl -> onUpdateSource(source.id, newName, newUrl) },
                onRetry = { onRetrySource(source.id) },
                onToggle = { onToggleSource(source.id) },
                onRemove = { onRemoveSource(source.id) }
            )
        }

        item {
            RatingsEnrichmentCard(
                savedKey = state.omdbApiKey,
                isEnriching = state.isEnrichingRatings,
                compact = adaptive.isCompactPhone,
                onSaveKey = onSaveOmdbApiKey
            )
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RatingsEnrichmentCard(
    savedKey: String,
    isEnriching: Boolean,
    compact: Boolean,
    onSaveKey: (String) -> Unit
) {
    val focusManager = LocalFocusManager.current
    var keyInput by remember(savedKey) { mutableStateOf(savedKey) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(TvPalette.Surface)
            .padding(if (compact) 16.dp else 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "IMDb & Rotten Tomatoes Ratings",
                style = MaterialTheme.typography.titleMedium
            )
            StatusPill(
                text = if (isEnriching) "ENRICHING" else "AUTO-ENABLED",
                color = if (isEnriching) TvPalette.Gold else TvPalette.LiveGreen
            )
        }

        Text(
            text = "When an EPG feed omits star ratings, WatchIT automatically looks up IMDb and Rotten Tomatoes scores in the background (and on demand when opening any show) with no API key required.",
            color = TvPalette.TextMuted,
            fontSize = 12.sp
        )

        OutlinedTextField(
            value = keyInput,
            onValueChange = { keyInput = it },
            singleLine = true,
            label = { Text("Optional OMDb API Key (for extra RT & IMDb coverage)", color = TvPalette.TextMuted) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                focusManager.clearFocus()
                onSaveKey(keyInput)
            }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = TvPalette.TextPrimary,
                unfocusedTextColor = TvPalette.TextPrimary,
                focusedBorderColor = TvPalette.Accent,
                unfocusedBorderColor = TvPalette.BorderSubtle
            ),
            modifier = Modifier.fillMaxWidth()
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            UniversalOutlinedButton(
                onClick = {
                    focusManager.clearFocus()
                    onSaveKey(keyInput)
                }
            ) {
                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Save Key")
            }
            if (savedKey.isNotBlank()) {
                UniversalOutlinedButton(
                    onClick = {
                        keyInput = ""
                        focusManager.clearFocus()
                        onSaveKey("")
                    }
                ) {
                    Text("Clear Key")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceRowCard(
    source: EpgSource,
    liveProgress: SourceSyncProgress?,
    zoneId: ZoneId,
    compact: Boolean,
    isSyncing: Boolean,
    onSaveEdit: (name: String, url: String) -> Unit,
    onRetry: () -> Unit,
    onToggle: () -> Unit,
    onRemove: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    var isEditing by remember(source.id) { mutableStateOf(false) }
    var editName by remember(source.id, source.name) { mutableStateOf(source.name) }
    var editUrl by remember(source.id, source.url) { mutableStateOf(source.url) }
    var editError by remember(source.id) { mutableStateOf<String?>(null) }

    val isLiveSyncing = liveProgress != null &&
        (liveProgress.phase == SourceSyncPhase.CONNECTING || liveProgress.phase == SourceSyncPhase.PARSING)

    val statusLine = when {
        liveProgress?.phase == SourceSyncPhase.CONNECTING -> "Connecting to EPG server..."
        liveProgress?.phase == SourceSyncPhase.PARSING -> {
            val parts = mutableListOf<String>()
            if (liveProgress.totalBytes != null && liveProgress.totalBytes > 0L) {
                parts.add("${formatByteSize(liveProgress.bytesRead)} / ${formatByteSize(liveProgress.totalBytes)}")
            } else if (liveProgress.bytesRead > 0L) {
                parts.add(formatByteSize(liveProgress.bytesRead))
            }
            parts.add("${formatCompactCount(liveProgress.channelsFound)} channels")
            parts.add("${formatCompactCount(liveProgress.programsFound)} today's shows")
            if (liveProgress.programsScanned > liveProgress.programsFound) {
                parts.add("${formatCompactCount(liveProgress.programsScanned)} scanned")
            }
            "Streaming live • ${parts.joinToString(" • ")}"
        }
        source.lastError != null -> "Error: ${source.lastError}"
        source.lastSyncedEpochMillis != null -> {
            val syncedAt = SYNC_FMT.format(Instant.ofEpochMilli(source.lastSyncedEpochMillis).atZone(zoneId))
            "${formatCompactCount(source.channelCount)} channels  •  ${formatCompactCount(source.programCount)} programs  •  Synced at $syncedAt"
        }
        else -> "Pending sync"
    }

    val statusColor = when {
        isLiveSyncing -> TvPalette.Accent
        source.lastError != null -> TvPalette.DangerRed
        else -> TvPalette.TextMuted
    }

    val liveFraction = liveProgress?.let { p ->
        p.totalBytes?.takeIf { it > 0L }?.let { (p.bytesRead.toFloat() / it.toFloat()).coerceIn(0f, 1f) }
    }

    fun submitEdit() {
        val trimmedUrl = editUrl.trim()
        if (trimmedUrl.isBlank()) {
            editError = "Please enter an XMLTV EPG URL (e.g. https://.../guide.xml.gz)"
            return
        }
        editError = null
        isEditing = false
        focusManager.clearFocus()
        onSaveEdit(editName, trimmedUrl)
    }

    if (isEditing) {
        val textFieldColors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = TvPalette.TextPrimary,
            unfocusedTextColor = TvPalette.TextPrimary,
            focusedBorderColor = TvPalette.Accent,
            unfocusedBorderColor = TvPalette.BorderSubtle,
            errorBorderColor = TvPalette.DangerRed
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(TvPalette.Surface)
                .padding(if (compact) 16.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Edit EPG Source",
                style = MaterialTheme.typography.titleMedium
            )
            OutlinedTextField(
                value = editName,
                onValueChange = { editName = it },
                singleLine = true,
                label = { Text("Feed Label (optional)", color = TvPalette.TextMuted) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                colors = textFieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = editUrl,
                onValueChange = {
                    editUrl = it
                    if (editError != null) editError = null
                },
                singleLine = true,
                isError = editError != null,
                label = { Text("XMLTV EPG URL", color = TvPalette.TextMuted) },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { submitEdit() }),
                colors = textFieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            editError?.let { err ->
                Text(text = err, color = TvPalette.DangerRed, fontSize = 12.sp)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                UniversalPrimaryButton(onClick = ::submitEdit) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Save & Sync", fontWeight = FontWeight.Bold)
                }
                UniversalOutlinedButton(
                    onClick = {
                        editName = source.name
                        editUrl = source.url
                        editError = null
                        isEditing = false
                        focusManager.clearFocus()
                    }
                ) {
                    Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Cancel")
                }
            }
        }
        return
    }

    @Composable
    fun ActionButtons() {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (source.enabled) {
                if (source.lastError != null) {
                    UniversalPrimaryButton(
                        onClick = onRetry,
                        enabled = !isSyncing
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isSyncing) "Syncing..." else "Retry", fontWeight = FontWeight.Bold)
                    }
                } else {
                    UniversalOutlinedButton(
                        onClick = onRetry,
                        enabled = !isSyncing
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Retry")
                    }
                }
            }
            if (!source.isBuiltInSample) {
                UniversalOutlinedButton(
                    onClick = {
                        editName = source.name
                        editUrl = source.url
                        editError = null
                        isEditing = true
                    }
                ) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Edit")
                }
            }
            UniversalOutlinedButton(onClick = onToggle) {
                Text(if (source.enabled) "Disable" else "Enable")
            }
            UniversalOutlinedButton(onClick = onRemove) {
                Icon(Icons.Default.Delete, contentDescription = "Remove", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Remove")
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(TvPalette.Surface)
            .padding(if (compact) 16.dp else 18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(text = source.name, style = MaterialTheme.typography.titleMedium)
            SourceStatusBadge(source, liveProgress)
        }
        Text(
            text = source.url,
            color = TvPalette.Accent,
            fontSize = 12.sp,
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
        Text(
            text = statusLine,
            color = statusColor,
            fontSize = 12.sp
        )
        if (isLiveSyncing) {
            if (liveFraction != null) {
                LinearProgressIndicator(
                    progress = { liveFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = TvPalette.Accent,
                    trackColor = TvPalette.SurfaceHighlight
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = TvPalette.Accent,
                    trackColor = TvPalette.SurfaceHighlight
                )
            }
        }
        ActionButtons()
    }
}

@Composable
private fun SourceStatusBadge(source: EpgSource, liveProgress: SourceSyncProgress?) {
    when {
        !source.enabled -> StatusPill("DISABLED", TvPalette.TextMuted)
        liveProgress?.phase == SourceSyncPhase.CONNECTING -> StatusPill("CONNECTING", TvPalette.Accent)
        liveProgress?.phase == SourceSyncPhase.PARSING -> StatusPill("STREAMING", TvPalette.Accent)
        source.lastError != null -> StatusPill("SYNC ERROR", TvPalette.DangerRed)
        source.lastSyncedEpochMillis != null -> StatusPill("ACTIVE", TvPalette.LiveGreen)
    }
}
