package com.epgtoday.tv.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.epgtoday.tv.data.RatingEnricher
import com.epgtoday.tv.domain.RecommendationEngine
import com.epgtoday.tv.model.EpgSource
import com.epgtoday.tv.model.ProgramFilterState
import com.epgtoday.tv.model.RecommendedProgram
import com.epgtoday.tv.model.SortOption
import com.epgtoday.tv.model.TvProgram
import com.epgtoday.tv.ui.components.ProgramCard
import com.epgtoday.tv.ui.theme.EpgTvTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class TvAndPhoneUiUsabilityTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val engine = RecommendationEngine()
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val today = LocalDate.of(2026, 12, 26)
    private val now = ZonedDateTime.of(today, LocalTime.of(14, 0), zone).toInstant()

    private val tvLayout = AdaptiveLayoutInfo(
        isTv = true,
        isCompactPhone = false,
        gridColumns = 3,
        horizontalPadding = 28.dp,
        shelfCardWidth = 280.dp
    )

    private val phoneLayout = AdaptiveLayoutInfo(
        isTv = false,
        isCompactPhone = true,
        gridColumns = 1,
        horizontalPadding = 16.dp,
        shelfCardWidth = 244.dp
    )

    private fun samplePrograms(): List<TvProgram> {
        fun prog(
            id: String,
            chId: String,
            chName: String,
            title: String,
            startHour: Int,
            durationMin: Long = 90,
            lang: String = "English",
            country: String = "United States",
            genres: List<String> = listOf("Movie", "Drama"),
            rating: Double? = 8.4,
            imdb: Double? = null,
            rt: Int? = null
        ): TvProgram {
            val start = ZonedDateTime.of(today, LocalTime.of(startHour, 0), zone).toInstant()
            return TvProgram(
                id = id,
                sourceId = "src1",
                channelId = chId,
                channelName = chName,
                title = title,
                description = "Detailed synopsis for $title.",
                startTime = start,
                endTime = start.plusSeconds(durationMin * 60),
                genres = genres,
                language = lang,
                languageCode = lang.take(2).lowercase(),
                country = country,
                countryCode = country.take(2).uppercase(),
                rating = rating,
                imdbRating = imdb,
                rottenTomatoesScore = rt
            )
        }

        return listOf(
            prog("p1", "hbo.1", "HBO", "Orbital Horizon", 13, 120, rating = 9.1, imdb = 9.1, rt = 94),
            prog("p2", "hbo.hd", "HBO HD", "Orbital Horizon", 13, 120, rating = 9.1, imdb = 9.1, rt = 94),
            prog("p3", "hbo.fhd", "HBO [FHD]", "Evening Drama", 16, 60, rating = 8.2),
            prog("p4", "hbo.4k", "HBO (4K)", "Late Thriller", 20, 120, rating = 8.7),
            prog("p5", "espn.1", "ESPN HD", "Championship Match", 15, 120, genres = listOf("Sports"), rating = 8.5),
            prog("p6", "kan.1", "Kan 11 HD", "Checkout", 19, 45, lang = "Hebrew", country = "Israel", genres = listOf("Comedy"), rating = 9.2)
        )
    }

    private fun buildUiState(
        destination: TvDestination = TvDestination.HOME,
        filterState: ProgramFilterState = ProgramFilterState(),
        selectedChannelKeys: Set<String> = emptySet(),
        channelSearchQuery: String = "",
        isLoading: Boolean = false,
        isSyncing: Boolean = false,
        selectedProgram: RecommendedProgram? = null
    ): MainUiState {
        val raw = samplePrograms()
        val bundle = engine.buildTodayBundle(raw, filterState, now = now, zoneId = zone)
        val channels = engine.extractDeduplicatedChannels(raw, now)
        val timelines = engine.buildChannelTimelines(raw, selectedChannelKeys, channels, now = now, zoneId = zone)
        return MainUiState(
            isLoading = isLoading,
            isSyncing = isSyncing,
            syncProgress = if (isSyncing) {
                SyncProgressSummary(
                    completedFeeds = 0,
                    totalFeeds = 1,
                    bytesRead = 25_000_000L,
                    totalBytes = 100_000_000L,
                    channelsFound = 1200,
                    programsFound = 4500,
                    programsScanned = 45000,
                    activeFeedName = "Test Feed"
                )
            } else null,
            currentDestination = destination,
            sources = listOf(
                EpgSource(
                    id = "src1",
                    name = "Built-in Demo EPG",
                    url = "https://example.com/very/long/xmltv/feed/path/guide.xml.gz",
                    enabled = true,
                    channelCount = 6,
                    programCount = 6,
                    lastSyncedEpochMillis = now.toEpochMilli()
                )
            ),
            filterState = filterState,
            bundle = bundle,
            availableChannels = channels,
            selectedChannelKeys = selectedChannelKeys,
            channelSearchQuery = channelSearchQuery,
            channelTimelines = timelines,
            selectedProgram = selectedProgram,
            totalChannels = channels.size,
            now = now,
            localZoneId = zone
        )
    }

    private fun renderApp(
        stateProvider: () -> MainUiState,
        adaptive: AdaptiveLayoutInfo = tvLayout,
        onSelectDestination: (TvDestination) -> Unit = {},
        onSelectProgram: (RecommendedProgram) -> Unit = {},
        onCloseProgramDetails: () -> Unit = {},
        onSelectSort: (SortOption) -> Unit = {},
        onClearFilters: () -> Unit = {},
        onToggleChannel: (String) -> Unit = {},
        onChannelSearch: (String) -> Unit = {},
        onAddSource: (String, String) -> Unit = { _, _ -> },
        onRefreshAll: () -> Unit = {},
        onCancelSync: () -> Unit = {},
        onOpenInTiviMate: (String) -> Unit = {}
    ) {
        composeRule.setContent {
            EpgTvTheme {
                EpgTvAppContent(
                    state = stateProvider(),
                    adaptive = adaptive,
                    showTiviMateAction = adaptive.isTv,
                    onSelectDestination = onSelectDestination,
                    onSelectProgram = onSelectProgram,
                    onCloseProgramDetails = onCloseProgramDetails,
                    onToggleBookmark = {},
                    onToggleLanguage = {},
                    onClearLanguages = {},
                    onToggleCountry = {},
                    onClearCountries = {},
                    onToggleGenre = {},
                    onClearGenres = {},
                    onSelectTimeFilter = {},
                    onAdjustCustomHours = { _, _ -> },
                    onToggleIncludeEnded = {},
                    onSelectMinRating = {},
                    onSearchQueryChanged = {},
                    onSelectSort = onSelectSort,
                    onClearFilters = onClearFilters,
                    onChannelSearchQueryChanged = onChannelSearch,
                    onToggleChannel = onToggleChannel,
                    onClearSelectedChannels = {},
                    onAddSource = onAddSource,
                    onUpdateSource = { _, _, _ -> },
                    onRetrySource = {},
                    onToggleSource = {},
                    onRemoveSource = {},
                    onRefreshAll = onRefreshAll,
                    onCancelSync = onCancelSync,
                    onSaveOmdbApiKey = {},
                    onDismissBanner = {},
                    onOpenInTiviMate = onOpenInTiviMate
                )
            }
        }
    }

    private fun assertCompactHorizontalButton(node: SemanticsNodeInteraction, label: String) {
        val bounds = node.getUnclippedBoundsInRoot()
        assertTrue("$label width should be > 40dp, was ${bounds.width}", bounds.width > 40.dp)
        assertTrue("$label height should be compact (< 72dp, not full-column!), was ${bounds.height}", bounds.height < 72.dp)
        assertTrue("$label should be wider than tall (${bounds.width} vs ${bounds.height})", bounds.width > bounds.height)
    }

    @Test
    fun tvHome_hasNoRedundantTopButtons_andNoDuplicatedSortBar_andCompactRailItems() {
        val state = buildUiState(destination = TvDestination.HOME)
        renderApp(stateProvider = { state }, adaptive = tvLayout)

        composeRule.onNodeWithText("What to Watch Today").assertIsDisplayed()

        // Filter & Sort and EPG Links appear ONLY ONCE (in the left TV Navigation Rail), NOT duplicated on Home top bar!
        composeRule.onAllNodesWithText("Filter & Sort", substring = true).assertCountEquals(1)
        composeRule.onAllNodesWithText("EPG Links", substring = true).assertCountEquals(1)

        // No duplicated sort bar on Home!
        composeRule.onAllNodesWithText("Sort:", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("Rating ↓", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("Time ↑", substring = true).assertCountEquals(0)

        // Every TV rail nav item fits cleanly in a single compact row (button < 60dp, inner text < 32dp)
        listOf("Today", "Channels", "Filter & Sort", "EPG Links", "Watchlist", "Buy Me a Tea").forEach { label ->
            val buttonNode = composeRule.onAllNodesWithText(label)[0]
            buttonNode.assertIsDisplayed()
            val buttonBounds = buttonNode.getUnclippedBoundsInRoot()
            assertTrue("TV rail item '$label' should be inside left rail (< 220dp), left=${buttonBounds.left}", buttonBounds.left < 220.dp)
            assertTrue("TV rail item '$label' button should be compact (< 60dp), was ${buttonBounds.height}", buttonBounds.height < 60.dp)
            val textBounds = composeRule.onAllNodesWithText(label, useUnmergedTree = true)[0].getUnclippedBoundsInRoot()
            assertTrue("TV rail item '$label' text should be single-line (< 32dp), was ${textBounds.height}", textBounds.height < 32.dp)
        }
    }

    @Test
    fun tvEpgSourcesPage_refreshAndAddButtonsAreCompactHorizontal_neverFullColumn() {
        var refreshClicks = 0
        var cancelClicks = 0
        var state by mutableStateOf(buildUiState(destination = TvDestination.SOURCES, isSyncing = false))

        renderApp(
            stateProvider = { state },
            adaptive = tvLayout,
            onRefreshAll = { refreshClicks++ },
            onCancelSync = { cancelClicks++ }
        )

        // Refresh All Feeds must NOT be squeezed into a tall vertical column on TV!
        val refreshBtn = composeRule.onNodeWithText("Refresh All Feeds")
        refreshBtn.assertIsDisplayed()
        assertCompactHorizontalButton(refreshBtn, "Refresh All Feeds")
        refreshBtn.performClick()
        assertEquals(1, refreshClicks)

        // Add & Parse button must also be compact horizontal
        val addBtn = composeRule.onNodeWithText("Add & Parse")
        addBtn.assertIsDisplayed()
        assertCompactHorizontalButton(addBtn, "Add & Parse")

        // Transition into live syncing: Stop Sync & Stop must also be compact horizontal and responsive
        state = buildUiState(destination = TvDestination.SOURCES, isSyncing = true)
        composeRule.waitForIdle()

        val stopSyncBtn = composeRule.onNodeWithText("Stop Sync")
        stopSyncBtn.assertIsDisplayed()
        assertCompactHorizontalButton(stopSyncBtn, "Stop Sync")
        stopSyncBtn.performClick()
        assertEquals(1, cancelClicks)

        val progressBarStop = composeRule.onNodeWithText("Stop")
        progressBarStop.assertIsDisplayed()
        assertCompactHorizontalButton(progressBarStop, "LiveSync Stop")
    }

    @Test
    fun tvFilterScreen_hasNoDuplicatedRatingOrTimeSortChips_andShowsAnyFirst_andCompactClearButton() {
        var currentSort by mutableStateOf(SortOption.RECOMMENDED)
        var state by mutableStateOf(
            buildUiState(
                destination = TvDestination.BROWSE,
                filterState = ProgramFilterState(
                    selectedLanguages = setOf("English"),
                    sortOption = SortOption.RECOMMENDED
                )
            )
        )

        renderApp(
            stateProvider = { state },
            adaptive = tvLayout,
            onSelectSort = { next ->
                currentSort = next
                state = buildUiState(
                    destination = TvDestination.BROWSE,
                    filterState = state.filterState.copy(sortOption = next)
                )
            }
        )

        // Exactly 1 Recommended, 1 Rating, and 1 Broadcast Time sort chip (no duplicated Rating/Time options!)
        composeRule.onAllNodesWithText("Recommended", substring = false).assertCountEquals(1)
        composeRule.onAllNodesWithText("Rating", substring = true).assertCountEquals(1)
        composeRule.onAllNodesWithText("Broadcast Time", substring = true).assertCountEquals(1)

        // Clicking Rating selects RATING_DESC, clicking again flips to RATING_ASC
        composeRule.onNodeWithText("Rating").performClick()
        assertEquals(SortOption.RATING_DESC, currentSort)
        composeRule.onNodeWithText("Rating ↓ High–Low").assertIsDisplayed().performClick()
        assertEquals(SortOption.RATING_ASC, currentSort)
        composeRule.onNodeWithText("Rating ↑ Low–High").assertIsDisplayed()

        // Clicking Broadcast Time selects TIME_ASC, clicking again flips to TIME_DESC
        composeRule.onNodeWithText("Broadcast Time").performClick()
        assertEquals(SortOption.TIME_ASC, currentSort)
        composeRule.onNodeWithText("Broadcast Time ↑ Earliest").assertIsDisplayed().performClick()
        assertEquals(SortOption.TIME_DESC, currentSort)
        composeRule.onNodeWithText("Broadcast Time ↓ Latest").assertIsDisplayed()

        // "Any" chips are present across categories (Language, Country, Genre, Minimum Rating)
        assertTrue(composeRule.onAllNodesWithText("Any").fetchSemanticsNodes().size >= 3)

        // Clear Filters button on TV must stay compact horizontal
        val clearBtn = composeRule.onNodeWithText("Clear Filters (1)")
        clearBtn.assertIsDisplayed()
        assertCompactHorizontalButton(clearBtn, "Clear Filters")
    }

    @Test
    fun tvChannelsScreen_hasNoRedundantPickerBelowSearch_deduplicatesChannels_andSupportsTiviMate() {
        var tiviMateTarget: String? = null
        var state by mutableStateOf(
            buildUiState(
                destination = TvDestination.CHANNELS,
                selectedChannelKeys = emptySet(),
                channelSearchQuery = ""
            )
        )

        renderApp(
            stateProvider = { state },
            adaptive = tvLayout,
            onToggleChannel = { key ->
                val next = if (key in state.selectedChannelKeys) state.selectedChannelKeys - key else state.selectedChannelKeys + key
                state = buildUiState(destination = TvDestination.CHANNELS, selectedChannelKeys = next, channelSearchQuery = state.channelSearchQuery)
            },
            onOpenInTiviMate = { tiviMateTarget = it }
        )

        // No redundant QUICK PICK LIVE CHANNELS block!
        composeRule.onAllNodesWithText("QUICK PICK LIVE CHANNELS").assertCountEquals(0)

        // HBO / HBO HD / HBO [FHD] / HBO (4K) deduplicated into a single chip "HBO (3)"
        composeRule.onAllNodesWithText("HBO", substring = true).assertCountEquals(1)
        composeRule.onNodeWithText("HBO (3)").assertIsDisplayed().performClick()

        // Once HBO is selected and search is empty, the unfiltered SELECT CHANNELS picker row disappears (no redundancy!)
        composeRule.onAllNodesWithText("SELECT CHANNELS", substring = true).assertCountEquals(0)
        composeRule.onNodeWithText("SELECTED CHANNELS (1)", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Next Shows Timeline (1 channel)").assertIsDisplayed()

        // Open TiviMate button is compact and fires callback with clean channel name
        val tiviMateBtn = composeRule.onNodeWithText("Open TiviMate")
        tiviMateBtn.assertIsDisplayed()
        assertCompactHorizontalButton(tiviMateBtn, "Open TiviMate")
        tiviMateBtn.performClick()
        assertEquals("HBO", tiviMateTarget)

        // Typing a search query brings back MATCHING CHANNELS so user can add more channels
        state = buildUiState(
            destination = TvDestination.CHANNELS,
            selectedChannelKeys = state.selectedChannelKeys,
            channelSearchQuery = "espn"
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("MATCHING CHANNELS (1)").assertIsDisplayed()
        composeRule.onNodeWithText("ESPN (1)").assertIsDisplayed()
    }

    @Test
    fun tvProgramCard_longChannelNameDoesNotOverlapRatingPill() {
        val longChannelProgram = TvProgram(
            id = "overlap_test",
            sourceId = "s1",
            channelId = "natgeo",
            channelName = "National Geographic Wild International Documentary HD",
            title = "Planet Earth",
            startTime = now.minusSeconds(600),
            endTime = now.plusSeconds(3000),
            genres = listOf("Documentary"),
            rating = 8.9,
            imdbRating = 8.9,
            rottenTomatoesScore = 95
        )
        val rec = RecommendedProgram(longChannelProgram, 92.0, listOf("Airing Now"))

        composeRule.setContent {
            EpgTvTheme {
                CompositionLocalProvider(LocalAdaptiveLayout provides tvLayout) {
                    ProgramCard(
                        recommended = rec,
                        now = now,
                        zoneId = zone,
                        onClick = {},
                        cardWidth = 280.dp
                    )
                }
            }
        }

        val channelBounds = composeRule.onNodeWithText("National Geographic", substring = true, useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val ratingBounds = composeRule.onNodeWithText("IMDb 8.9", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()

        assertTrue(
            "Channel pill (${channelBounds.right}) must not overlap IMDb rating pill (${ratingBounds.left})",
            channelBounds.right <= ratingBounds.left
        )
    }

    @Test
    fun tvOverlays_andPostSyncTabSwitching_remainFullyResponsive() {
        var state by mutableStateOf(buildUiState(destination = TvDestination.HOME, isSyncing = true))
        renderApp(
            stateProvider = { state },
            adaptive = tvLayout,
            onSelectDestination = { dest -> state = state.copy(currentDestination = dest) },
            onSelectProgram = { rec -> state = state.copy(selectedProgram = rec) },
            onCloseProgramDetails = { state = state.copy(selectedProgram = null) }
        )

        // Simulate EPG sync finishing on TV
        state = buildUiState(destination = TvDestination.HOME, isSyncing = false)
        composeRule.waitForIdle()

        // Navigate across every tab via the rail after EPG finishes loading — must react immediately!
        composeRule.onNodeWithText("Channels").performClick()
        assertEquals(TvDestination.CHANNELS, state.currentDestination)
        composeRule.onNodeWithText("Channels Timeline").assertIsDisplayed()

        composeRule.onNodeWithText("Filter & Sort").performClick()
        assertEquals(TvDestination.BROWSE, state.currentDestination)
        composeRule.onNodeWithText("Filter & Sort Today's Programs").assertIsDisplayed()

        composeRule.onNodeWithText("EPG Links").performClick()
        assertEquals(TvDestination.SOURCES, state.currentDestination)
        composeRule.onNodeWithText("EPG Links Manager").assertIsDisplayed()

        composeRule.onNodeWithText("Watchlist").performClick()
        assertEquals(TvDestination.WATCHLIST, state.currentDestination)
        composeRule.onNodeWithText("Today's Watchlist (0)").assertIsDisplayed()

        // Open ProgramDetailOverlay modal and verify clean close
        composeRule.onNodeWithText("Today").performClick()
        composeRule.onNodeWithText("Program Details").performClick()
        composeRule.onNodeWithText("Add to Watchlist").assertIsDisplayed()
        assertCompactHorizontalButton(composeRule.onNodeWithText("Add to Watchlist"), "Add to Watchlist")
        composeRule.onNodeWithText("Back to Guide").performClick()
        assertEquals(null, state.selectedProgram)

        // Open TipJarOverlay modal and verify clean close
        composeRule.onNodeWithText("Buy Me a Tea").performClick()
        composeRule.onNodeWithText("Copy Link").assertIsDisplayed()
        assertCompactHorizontalButton(composeRule.onNodeWithText("Copy Link"), "Copy Link")
        composeRule.onAllNodesWithText("Close")[0].performClick()
    }

    @Test
    fun largeEpgRatingApplication_isFastAndNeverStallsMainThread() {
        val enricher = RatingEnricher(cacheFile = null)
        val startInstant = now
        val fiveThousandShows = List(5_000) { idx ->
            TvProgram(
                id = "mass_$idx",
                sourceId = "s1",
                channelId = "ch_${idx % 500}",
                channelName = "Channel ${idx % 500} HD",
                title = "Show Title ${idx % 200} (2024) [HD]",
                startTime = startInstant.plusSeconds((idx % 10) * 3600L),
                endTime = startInstant.plusSeconds(((idx % 10) + 1) * 3600L),
                rating = null
            )
        }

        val t0 = System.nanoTime()
        val result = enricher.applyCachedRatings(fiveThousandShows)
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L

        assertEquals(5_000, result.size)
        assertTrue("applyCachedRatings on 5,000 programs took ${elapsedMs}ms (must be < 300ms)", elapsedMs < 300L)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w390dp-h844dp-port-xxhdpi")
    fun phoneUi_homeHasNoRedundantFilterOrEpgButtons_andChannelsHasNoRedundantSection() {
        var state by mutableStateOf(buildUiState(destination = TvDestination.HOME))
        renderApp(
            stateProvider = { state },
            adaptive = phoneLayout,
            onSelectDestination = { dest -> state = state.copy(currentDestination = dest) },
            onToggleChannel = { key ->
                val next = if (key in state.selectedChannelKeys) state.selectedChannelKeys - key else state.selectedChannelKeys + key
                state = buildUiState(destination = TvDestination.CHANNELS, selectedChannelKeys = next)
            }
        )

        // Phone Home has compact Tea button, NOT redundant Filters / EPG Links buttons on top
        composeRule.onNodeWithText("WatchIT — Today").assertIsDisplayed()
        composeRule.onNodeWithText("\uD83C\uDF75 Tea").assertIsDisplayed()
        composeRule.onAllNodesWithText("Filters", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("EPG Links", substring = true).assertCountEquals(0)

        // Bottom nav has all 5 tabs; switch to Channels
        composeRule.onNodeWithText("Channels").performClick()
        assertEquals(TvDestination.CHANNELS, state.currentDestination)
        composeRule.onAllNodesWithText("QUICK PICK LIVE CHANNELS").assertCountEquals(0)

        // Select HBO -> unfiltered SELECT CHANNELS picker hides cleanly on phone too
        composeRule.onNodeWithText("HBO (3)").performClick()
        composeRule.onAllNodesWithText("SELECT CHANNELS", substring = true).assertCountEquals(0)
        composeRule.onNodeWithText("Next Shows Timeline (1 channel)").assertIsDisplayed()
    }
}
