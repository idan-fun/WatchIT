package com.epgtoday.tv.model

import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

@Serializable
data class EpgSource(
    val id: String,
    val name: String,
    val url: String,
    val enabled: Boolean = true,
    val isBuiltInSample: Boolean = false,
    val lastSyncedEpochMillis: Long? = null,
    val channelCount: Int = 0,
    val programCount: Int = 0,
    val lastError: String? = null
)

data class EpgChannel(
    val id: String,
    val displayName: String,
    val iconUrl: String? = null,
    val language: String? = null,
    val languageCode: String? = null,
    val country: String? = null,
    val countryCode: String? = null,
    val sourceId: String = ""
)

data class ProgramAiring(
    val programId: String,
    val channelId: String,
    val channelName: String,
    val channelIconUrl: String? = null,
    val startTime: Instant,
    val endTime: Instant
) {
    val durationMinutes: Long
        get() = Duration.between(startTime, endTime).toMinutes().coerceAtLeast(1)

    fun localStart(zoneId: ZoneId): ZonedDateTime = startTime.atZone(zoneId)

    fun localEnd(zoneId: ZoneId): ZonedDateTime = endTime.atZone(zoneId)

    fun isAiringAt(now: Instant): Boolean = !now.isBefore(startTime) && now.isBefore(endTime)

    fun hasEndedAt(now: Instant): Boolean = !now.isBefore(endTime)

    fun minutesRemaining(now: Instant): Long = Duration.between(now, endTime).toMinutes().coerceAtLeast(0L)

    fun minutesUntilStart(now: Instant): Long = Duration.between(now, startTime).toMinutes()
}

data class TvProgram(
    val id: String,
    val sourceId: String,
    val channelId: String,
    val channelName: String,
    val channelIconUrl: String? = null,
    val title: String,
    val subTitle: String? = null,
    val description: String? = null,
    val startTime: Instant,
    val endTime: Instant,
    val genres: List<String> = emptyList(),
    val language: String = "Unknown",
    val languageCode: String = "und",
    val country: String = "International",
    val countryCode: String = "INT",
    val rating: Double? = null,
    val imdbRating: Double? = null,
    val rottenTomatoesScore: Int? = null,
    val imdbId: String? = null,
    val ratingSource: String? = null,
    val parentalRating: String? = null,
    val posterUrl: String? = null,
    val releaseYear: Int? = null,
    val episodeNum: String? = null,
    val directors: List<String> = emptyList(),
    val actors: List<String> = emptyList(),
    val isPremiere: Boolean = false,
    val isNew: Boolean = false,
    val airings: List<ProgramAiring> = emptyList()
) {
    val durationMinutes: Long
        get() = Duration.between(startTime, endTime).toMinutes().coerceAtLeast(1)

    val allAirings: List<ProgramAiring>
        get() = airings.ifEmpty {
            listOf(
                ProgramAiring(
                    programId = id,
                    channelId = channelId,
                    channelName = channelName,
                    channelIconUrl = channelIconUrl,
                    startTime = startTime,
                    endTime = endTime
                )
            )
        }

    val distinctChannelNames: List<String>
        get() = allAirings.map { it.channelName }.distinct()

    companion object {
        fun combineExternalRating(imdbRating: Double?, rottenTomatoesScore: Int?): Double? {
            val validImdb = imdbRating?.takeIf { it in 0.1..10.0 }
            val validRt = rottenTomatoesScore?.takeIf { it in 1..100 }?.let { it / 10.0 }
            val raw = when {
                validImdb != null && validRt != null -> (validImdb + validRt) / 2.0
                validImdb != null -> validImdb
                validRt != null -> validRt
                else -> return null
            }
            return kotlin.math.round(raw * 10.0) / 10.0
        }

        fun formatRatingSource(imdbRating: Double?, rottenTomatoesScore: Int?): String? = when {
            imdbRating != null && rottenTomatoesScore != null -> "IMDb + RT"
            imdbRating != null -> "IMDb"
            rottenTomatoesScore != null -> "RT"
            else -> null
        }
    }

    fun localStart(zoneId: ZoneId): ZonedDateTime = startTime.atZone(zoneId)

    fun localEnd(zoneId: ZoneId): ZonedDateTime = endTime.atZone(zoneId)

    fun isAiringAt(now: Instant): Boolean = !now.isBefore(startTime) && now.isBefore(endTime)

    fun hasEndedAt(now: Instant): Boolean = !now.isBefore(endTime)

    fun progressFraction(now: Instant): Float {
        if (!isAiringAt(now)) return 0f
        val total = Duration.between(startTime, endTime).toMillis().coerceAtLeast(1L)
        val elapsed = Duration.between(startTime, now).toMillis().coerceIn(0L, total)
        return elapsed.toFloat() / total.toFloat()
    }

    fun minutesUntilStart(now: Instant): Long = Duration.between(now, startTime).toMinutes()

    fun minutesRemaining(now: Instant): Long = Duration.between(now, endTime).toMinutes().coerceAtLeast(0L)
}

data class RecommendedProgram(
    val program: TvProgram,
    val score: Double,
    val reasons: List<String>,
    val isBookmarked: Boolean = false
)

data class ChannelOption(
    val channelKey: String,
    val displayName: String,
    val iconUrl: String? = null,
    val language: String = "Unknown",
    val country: String = "International",
    val upcomingCount: Int = 0,
    val mergedVariants: Int = 1,
    val currentProgramTitle: String? = null
)

data class ChannelTimeline(
    val channel: ChannelOption,
    val programs: List<RecommendedProgram>
)

enum class LocalTimeFilter(val label: String, val subtitle: String) {
    ALL_TODAY("All Today", "Full schedule for today"),
    ON_NOW("On Now", "Currently broadcasting"),
    NEXT_2_HOURS("Next 2 Hours", "Live or starting within 2h"),
    MORNING("Morning", "06:00 – 12:00"),
    AFTERNOON("Afternoon", "12:00 – 17:00"),
    EVENING("Prime Time", "17:00 – 22:00"),
    LATE_NIGHT("Late Night", "22:00 – 06:00"),
    CUSTOM("Custom Window", "Choose local hours")
}

enum class SortOption(val label: String, val shortLabel: String) {
    RECOMMENDED("Recommended for You", "Recommended"),
    RATING_DESC("Rating: High to Low", "Rating ↓"),
    RATING_ASC("Rating: Low to High", "Rating ↑"),
    TIME_ASC("Broadcast Time: Earliest", "Time ↑"),
    TIME_DESC("Broadcast Time: Latest", "Time ↓")
}

data class ProgramFilterState(
    val selectedLanguages: Set<String> = emptySet(),
    val selectedCountries: Set<String> = emptySet(),
    val selectedGenres: Set<String> = emptySet(),
    val timeFilter: LocalTimeFilter = LocalTimeFilter.ALL_TODAY,
    val customStartHour: Int = 18,
    val customEndHour: Int = 23,
    val includeEndedToday: Boolean = false,
    val minimumRating: Double? = null,
    val searchQuery: String = "",
    val sortOption: SortOption = SortOption.RECOMMENDED
) {
    val activeFilterCount: Int
        get() = selectedLanguages.size +
            selectedCountries.size +
            selectedGenres.size +
            (if (timeFilter != LocalTimeFilter.ALL_TODAY) 1 else 0) +
            (if (minimumRating != null) 1 else 0) +
            (if (searchQuery.isNotBlank()) 1 else 0)
}

data class EpgParseResult(
    val channels: List<EpgChannel>,
    val programs: List<TvProgram>,
    val totalChannelCount: Int = channels.size,
    val totalProgramsInWindow: Int = programs.size,
    val totalProgramsScanned: Int = programs.size
)
