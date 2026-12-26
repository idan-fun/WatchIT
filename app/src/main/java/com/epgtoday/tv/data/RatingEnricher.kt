package com.epgtoday.tv.data

import com.epgtoday.tv.model.TvProgram
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLEncoder
import java.text.Normalizer
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.round

@Serializable
data class ExternalRating(
    val imdbRating: Double? = null,
    val rottenTomatoesScore: Int? = null,
    val imdbId: String? = null,
    val fetchedEpochMillis: Long = System.currentTimeMillis()
) {
    val hasAnyScore: Boolean
        get() = imdbRating != null || rottenTomatoesScore != null
}

data class CleanedTitleQuery(
    val cleanTitle: String,
    val releaseYear: Int?,
    val cacheKey: String
)

/**
 * Enriches unrated EPG programs with **IMDb** and **Rotten Tomatoes** scores when the EPG feed
 * does not supply `<star-rating>` metadata.
 *
 * Works out of the box with zero API keys required:
 * 1. Resolves IMDb ratings & IMDb IDs (`tt...`) via Stremio Cinemeta's public catalog/meta API.
 * 2. Batches discovered IMDb IDs in a single Wikidata SPARQL query to retrieve Rotten Tomatoes
 *    Tomatometer scores (`P444` with reviewer `Q105584`).
 * 3. Optionally queries OMDb (`omdbapi.com`) if the user configures their own free OMDb API key
 *    in WatchIT settings for additional IMDb + Rotten Tomatoes coverage.
 * 4. Persists hits and misses in a compact JSON cache so repeated launches and filter switches
 *    apply ratings instantaneously with zero redundant network requests.
 */
class RatingEnricher(
    private val cacheFile: File? = null,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val cinemetaBaseUrl: String = DEFAULT_CINEMETA_BASE_URL,
    private val wikidataSparqlUrl: String = DEFAULT_WIKIDATA_SPARQL_URL,
    private val omdbBaseUrl: String = DEFAULT_OMDB_BASE_URL
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    private val cache = ConcurrentHashMap<String, ExternalRating>()
    @Volatile
    private var cacheLoaded = false

    /**
     * Loads any persisted ratings from disk and applies all currently cached IMDb / Rotten Tomatoes
     * scores to unrated [programs] without making network calls.
     */
    fun applyCachedRatings(programs: List<TvProgram>, nowMillis: Long = System.currentTimeMillis()): List<TvProgram> {
        ensureCacheLoaded(nowMillis)
        if (cache.isEmpty() || programs.isEmpty()) return programs

        var anyChanged = false
        val updated = ArrayList<TvProgram>(programs.size)
        val titleQueryCache = HashMap<String, CleanedTitleQuery?>(minOf(programs.size, 1024))
        for (p in programs) {
            if (p.rating != null) {
                updated.add(p)
                continue
            }
            val lookupKey = "${p.title}|${p.releaseYear ?: ""}"
            val query = titleQueryCache.getOrPut(lookupKey) {
                cleanTitleForLookup(p.title, p.releaseYear)
            }
            val cached = query?.let { cache[it.cacheKey] }?.takeIf { it.hasAnyScore && !isExpired(it, nowMillis) }
            val enriched = if (cached != null) applyExternalRating(p, cached) else p
            if (enriched !== p) anyChanged = true
            updated.add(enriched)
        }
        return if (anyChanged) updated else programs
    }

    /**
     * Enriches a single program on-demand (e.g., when the user opens Program Details for a show
     * that wasn't in the initial background batch).
     */
    suspend fun enrichSingleProgram(
        program: TvProgram,
        omdbApiKey: String? = null
    ): TvProgram = withContext(ioDispatcher) {
        if (program.rating != null) return@withContext program
        val nowMillis = System.currentTimeMillis()
        ensureCacheLoaded(nowMillis)

        val query = cleanTitleForLookup(program.title, program.releaseYear) ?: return@withContext program
        val cached = cache[query.cacheKey]?.takeIf { !isExpired(it, nowMillis) }
        if (cached != null) {
            return@withContext applyExternalRating(program, cached)
        }

        val resolved = fetchSingleRating(query, isLikelyMovie(program), omdbApiKey?.trim()?.takeIf { it.isNotEmpty() }, nowMillis)
        var finalRating = resolved
        if (resolved.imdbId != null && resolved.rottenTomatoesScore == null) {
            val rtMap = fetchRottenTomatoesBatch(listOf(resolved.imdbId))
            val rt = rtMap[resolved.imdbId]
            if (rt != null) {
                finalRating = resolved.copy(rottenTomatoesScore = rt)
            }
        }
        cache[query.cacheKey] = finalRating
        persistCache()
        applyExternalRating(program, finalRating)
    }

    /**
     * Prioritizes unrated, uncached movies & series in [programs], looks up their IMDb & Rotten
     * Tomatoes scores concurrently with polite rate-limiting, and invokes [onProgress] as batches
     * complete so recommendations update continuously.
     */
    suspend fun enrichUnratedPrograms(
        programs: List<TvProgram>,
        now: Instant = Instant.now(),
        maxTitles: Int = DEFAULT_MAX_TITLES_PER_PASS,
        omdbApiKey: String? = null,
        onProgress: suspend (Map<String, ExternalRating>) -> Unit = {}
    ): Map<String, ExternalRating> = withContext(ioDispatcher) {
        val nowMillis = System.currentTimeMillis()
        ensureCacheLoaded(nowMillis)

        // Pick top distinct unrated, uncached titles prioritized by live/upcoming relevance
        val candidatesByKey = LinkedHashMap<String, Pair<CleanedTitleQuery, TvProgram>>()
        val prioritizedPrograms = programs
            .asSequence()
            .filter { it.rating == null && !it.hasEndedAt(now) }
            .sortedByDescending { candidatePriority(it, now) }

        for (p in prioritizedPrograms) {
            if (candidatesByKey.size >= maxTitles) break
            val query = cleanTitleForLookup(p.title, p.releaseYear) ?: continue
            if (query.cacheKey in candidatesByKey) continue
            val existing = cache[query.cacheKey]
            if (existing != null && !isExpired(existing, nowMillis)) continue
            candidatesByKey[query.cacheKey] = query to p
        }

        if (candidatesByKey.isEmpty()) {
            return@withContext cache.toMap()
        }

        val cleanOmdbKey = omdbApiKey?.trim()?.takeIf { it.isNotEmpty() }
        val semaphore = Semaphore(MAX_CONCURRENT_REQUESTS)
        val newlyResolved = ConcurrentHashMap<String, ExternalRating>()
        val completedCounter = java.util.concurrent.atomic.AtomicInteger(0)

        // Phase 1: Look up IMDb scores (+ RT if OMDb key is configured) concurrently
        coroutineScope {
            candidatesByKey.values.map { (query, sampleProgram) ->
                async(ioDispatcher) {
                    semaphore.withPermit {
                        val rating = fetchSingleRating(
                            query = query,
                            preferMovie = isLikelyMovie(sampleProgram),
                            omdbApiKey = cleanOmdbKey,
                            nowMillis = nowMillis
                        )
                        cache[query.cacheKey] = rating
                        if (rating.hasAnyScore || rating.imdbId != null) {
                            newlyResolved[query.cacheKey] = rating
                        }
                        val done = completedCounter.incrementAndGet()
                        if (done % PROGRESS_EMIT_EVERY == 0 && newlyResolved.isNotEmpty()) {
                            onProgress(cache.toMap())
                        }
                    }
                }
            }.awaitAll()
        }

        if (newlyResolved.isNotEmpty()) {
            onProgress(cache.toMap())
        }

        // Phase 2: Batch-fetch Rotten Tomatoes scores from Wikidata for all IMDb IDs missing RT
        val keysNeedingRt = newlyResolved.entries
            .filter { (_, r) -> r.imdbId != null && r.rottenTomatoesScore == null }
        if (keysNeedingRt.isNotEmpty()) {
            val imdbIds = keysNeedingRt.mapNotNull { it.value.imdbId }.distinct()
            val rtScoresByImdb = fetchRottenTomatoesBatch(imdbIds)
            if (rtScoresByImdb.isNotEmpty()) {
                var anyRtMerged = false
                for ((key, rating) in keysNeedingRt) {
                    val rt = rating.imdbId?.let { rtScoresByImdb[it] }
                    if (rt != null) {
                        val merged = rating.copy(rottenTomatoesScore = rt)
                        cache[key] = merged
                        newlyResolved[key] = merged
                        anyRtMerged = true
                    }
                }
                if (anyRtMerged) {
                    onProgress(cache.toMap())
                }
            }
        }

        persistCache()
        cache.toMap()
    }

    private fun applyRatingIfUnrated(program: TvProgram, nowMillis: Long): TvProgram {
        // Never overwrite an EPG-supplied star rating
        if (program.rating != null && program.ratingSource == "EPG") return program
        // Skip if already enriched with both scores
        if (program.imdbRating != null && program.rottenTomatoesScore != null) return program
        // Only enrich programs that lacked an EPG rating (or are getting RT added to an existing IMDb enrichment)
        if (program.rating != null && program.imdbRating == null && program.rottenTomatoesScore == null) return program

        val query = cleanTitleForLookup(program.title, program.releaseYear) ?: return program
        val cached = cache[query.cacheKey]?.takeIf { !isExpired(it, nowMillis) && it.hasAnyScore } ?: return program
        return applyExternalRating(program, cached)
    }

    private fun applyExternalRating(program: TvProgram, ext: ExternalRating): TvProgram {
        if (!ext.hasAnyScore) return program
        val mergedImdb = program.imdbRating ?: ext.imdbRating
        val mergedRt = program.rottenTomatoesScore ?: ext.rottenTomatoesScore
        val combined = TvProgram.combineExternalRating(mergedImdb, mergedRt) ?: return program
        val source = TvProgram.formatRatingSource(mergedImdb, mergedRt)
        if (program.rating == combined &&
            program.imdbRating == mergedImdb &&
            program.rottenTomatoesScore == mergedRt &&
            program.imdbId == (program.imdbId ?: ext.imdbId)
        ) {
            return program
        }
        return program.copy(
            rating = combined,
            imdbRating = mergedImdb,
            rottenTomatoesScore = mergedRt,
            imdbId = program.imdbId ?: ext.imdbId,
            ratingSource = source
        )
    }

    private fun fetchSingleRating(
        query: CleanedTitleQuery,
        preferMovie: Boolean,
        omdbApiKey: String?,
        nowMillis: Long
    ): ExternalRating {
        // 1. Optional OMDb lookup (returns both IMDb + Rotten Tomatoes in a single call)
        if (omdbApiKey != null) {
            val omdbResult = fetchFromOmdb(query, omdbApiKey, nowMillis)
            if (omdbResult != null && omdbResult.hasAnyScore) {
                return omdbResult
            }
        }

        // 2. Zero-key Stremio Cinemeta lookup (returns exact IMDb rating + IMDb ID for movies & series)
        val types = if (preferMovie) arrayOf("movie", "series") else arrayOf("series", "movie")
        for (type in types) {
            val hit = fetchFromCinemeta(query, type, nowMillis)
            if (hit != null && (hit.hasAnyScore || hit.imdbId != null)) {
                return hit
            }
        }

        return ExternalRating(fetchedEpochMillis = nowMillis)
    }

    private fun fetchFromOmdb(
        query: CleanedTitleQuery,
        apiKey: String,
        nowMillis: Long
    ): ExternalRating? {
        return try {
            val encodedTitle = URLEncoder.encode(query.cleanTitle, "UTF-8")
            val yearParam = query.releaseYear?.let { "&y=$it" }.orEmpty()
            val url = "$omdbBaseUrl/?t=$encodedTitle$yearParam&apikey=${URLEncoder.encode(apiKey, "UTF-8")}"
            val body = executeGet(url) ?: return null
            val root = json.parseToJsonElement(body).jsonObject
            if (root["Response"]?.jsonPrimitive?.contentOrNull?.equals("True", ignoreCase = true) != true) {
                return null
            }
            val matchedTitle = root["Title"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val matchedYear = extractYear(root["Year"]?.jsonPrimitive?.contentOrNull)
            if (!isTitleMatch(query.cleanTitle, matchedTitle, query.releaseYear, matchedYear)) {
                return null
            }

            val imdbId = root["imdbID"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("tt") }
            val imdbRating = root["imdbRating"]?.jsonPrimitive?.contentOrNull
                ?.toDoubleOrNull()
                ?.takeIf { it in 0.5..10.0 }
                ?.let { round(it * 10.0) / 10.0 }

            var rtScore: Int? = null
            val ratingsArr = root["Ratings"]?.jsonArray
            if (ratingsArr != null) {
                for (el in ratingsArr) {
                    val obj = el.jsonObject
                    val src = obj["Source"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (src.equals("Rotten Tomatoes", ignoreCase = true)) {
                        rtScore = parsePercentScore(obj["Value"]?.jsonPrimitive?.contentOrNull)
                        break
                    }
                }
            }

            ExternalRating(
                imdbRating = imdbRating,
                rottenTomatoesScore = rtScore,
                imdbId = imdbId,
                fetchedEpochMillis = nowMillis
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchFromCinemeta(
        query: CleanedTitleQuery,
        type: String,
        nowMillis: Long
    ): ExternalRating? {
        return try {
            // URL path segment encoding: spaces as %20
            val encoded = URLEncoder.encode(query.cleanTitle, "UTF-8").replace("+", "%20")
            val searchUrl = "$cinemetaBaseUrl/catalog/$type/top/search=$encoded.json"
            val searchBody = executeGet(searchUrl) ?: return null
            val metas = json.parseToJsonElement(searchBody).jsonObject["metas"]?.jsonArray ?: return null

            var bestMatch: JsonObject? = null
            for (el in metas) {
                val obj = el.jsonObject
                val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val year = extractYear(obj["releaseInfo"]?.jsonPrimitive?.contentOrNull)
                if (isTitleMatch(query.cleanTitle, name, query.releaseYear, year)) {
                    bestMatch = obj
                    break
                }
            }
            val match = bestMatch ?: return null
            val imdbId = match["id"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.startsWith("tt") }
                ?: return null

            // Check if catalog already included imdbRating, otherwise fetch meta endpoint
            var imdbRating = match["imdbRating"]?.jsonPrimitive?.contentOrNull
                ?.toDoubleOrNull()
                ?.takeIf { it in 0.5..10.0 }

            if (imdbRating == null) {
                val metaUrl = "$cinemetaBaseUrl/meta/$type/$imdbId.json"
                val metaBody = executeGet(metaUrl)
                if (metaBody != null) {
                    val metaObj = json.parseToJsonElement(metaBody).jsonObject["meta"]?.jsonObject
                    imdbRating = metaObj?.get("imdbRating")?.jsonPrimitive?.contentOrNull
                        ?.toDoubleOrNull()
                        ?.takeIf { it in 0.5..10.0 }
                }
            }

            ExternalRating(
                imdbRating = imdbRating?.let { round(it * 10.0) / 10.0 },
                rottenTomatoesScore = null,
                imdbId = imdbId,
                fetchedEpochMillis = nowMillis
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Queries Wikidata SPARQL in batches of up to 35 IMDb IDs to fetch Rotten Tomatoes Tomatometer
     * scores (`P444` with reviewer `Q105584`) with zero API keys.
     */
    internal fun fetchRottenTomatoesBatch(imdbIds: List<String>): Map<String, Int> {
        val validIds = imdbIds.filter { REGEX_IMDB_ID.matches(it) }.distinct()
        if (validIds.isEmpty()) return emptyMap()

        val result = HashMap<String, Int>(validIds.size)
        for (chunk in validIds.chunked(WIKIDATA_BATCH_SIZE)) {
            try {
                val valuesClause = chunk.joinToString(" ") { "\"$it\"" }
                val sparql = "SELECT ?imdb ?score WHERE { " +
                    "VALUES ?imdb { $valuesClause } " +
                    "?item wdt:P345 ?imdb . " +
                    "?item p:P444 ?stmt . " +
                    "?stmt ps:P444 ?score . " +
                    "?stmt pq:P447 wd:Q105584 . }"
                val url = "$wikidataSparqlUrl?format=json&query=${URLEncoder.encode(sparql, "UTF-8")}"
                val body = executeGet(url, acceptHeader = "application/sparql-results+json") ?: continue
                val bindings = json.parseToJsonElement(body)
                    .jsonObject["results"]?.jsonObject
                    ?.get("bindings")?.jsonArray ?: continue

                // Prefer explicit percentage Tomatometer ("87%") over average rating ("8.1/10")
                val fallbackScores = HashMap<String, Int>()
                for (row in bindings) {
                    val obj = row.jsonObject
                    val imdb = obj["imdb"]?.jsonObject?.get("value")?.jsonPrimitive?.contentOrNull ?: continue
                    val rawScore = obj["score"]?.jsonObject?.get("value")?.jsonPrimitive?.contentOrNull ?: continue
                    val pct = parsePercentScore(rawScore)
                    if (pct != null) {
                        result[imdb] = pct
                    } else if (imdb !in result) {
                        parseFractionToPercent(rawScore)?.let { fallbackScores[imdb] = it }
                    }
                }
                for ((imdb, pct) in fallbackScores) {
                    result.putIfAbsent(imdb, pct)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Best-effort: never fail EPG browsing if Wikidata is temporarily slow/unreachable
            }
        }
        return result
    }

    private fun executeGet(url: String, acceptHeader: String = "application/json"): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", acceptHeader)
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            return response.body?.string()
        }
    }

    private fun ensureCacheLoaded(nowMillis: Long) {
        if (cacheLoaded) return
        synchronized(this) {
            if (cacheLoaded) return
            cacheLoaded = true
            val file = cacheFile ?: return
            if (!file.exists()) return
            try {
                val decoded = json.decodeFromString<Map<String, ExternalRating>>(file.readText())
                for ((k, v) in decoded) {
                    if (!isExpired(v, nowMillis)) {
                        cache[k] = v
                    }
                }
            } catch (_: Exception) {
                // Corrupt cache is safely ignored and overwritten on next persist
            }
        }
    }

    private fun persistCache() {
        val file = cacheFile ?: return
        synchronized(this) {
            try {
                val nowMillis = System.currentTimeMillis()
                val valid = cache.entries
                    .filter { !isExpired(it.value, nowMillis) }
                    .sortedByDescending { it.value.fetchedEpochMillis }
                    .take(MAX_CACHE_ENTRIES)
                    .associate { it.key to it.value }
                file.parentFile?.mkdirs()
                file.writeText(json.encodeToString(valid))
            } catch (_: Exception) {
                // Non-fatal
            }
        }
    }

    private fun isExpired(entry: ExternalRating, nowMillis: Long): Boolean {
        val ageMs = nowMillis - entry.fetchedEpochMillis
        val ttl = if (entry.hasAnyScore) CACHE_HIT_TTL_MS else CACHE_MISS_TTL_MS
        return ageMs > ttl
    }

    private fun isLikelyMovie(program: TvProgram): Boolean {
        if (!program.episodeNum.isNullOrBlank()) return false
        if (program.genres.any { it.equals("Movie", ignoreCase = true) }) return true
        return program.durationMinutes >= 75L && program.subTitle.isNullOrBlank()
    }

    private fun candidatePriority(p: TvProgram, now: Instant): Int {
        var score = 0
        if (p.isAiringAt(now)) score += 50
        else {
            val mins = p.minutesUntilStart(now)
            if (mins in 0..120) score += 45
            else if (mins <= 360) score += 25
        }
        if (p.genres.any { it in HIGH_VALUE_ENRICH_GENRES }) score += 35
        if (!p.description.isNullOrBlank()) score += 15
        if (p.releaseYear != null) score += 10
        if (p.isPremiere || p.isNew) score += 10
        if (p.durationMinutes >= 75L) score += 10
        return score
    }

    companion object {
        const val DEFAULT_CINEMETA_BASE_URL = "https://v3-cinemeta.strem.io"
        const val DEFAULT_WIKIDATA_SPARQL_URL = "https://query.wikidata.org/sparql"
        const val DEFAULT_OMDB_BASE_URL = "https://www.omdbapi.com"

        private const val USER_AGENT = "WatchIT/1.1 (Android TV EPG Guide; https://github.com/idan-fun/WatchIT)"
        private const val DEFAULT_MAX_TITLES_PER_PASS = 40
        private const val MAX_CONCURRENT_REQUESTS = 4
        private const val PROGRESS_EMIT_EVERY = 6
        private const val WIKIDATA_BATCH_SIZE = 35
        private const val MAX_CACHE_ENTRIES = 2_000
        private const val CACHE_HIT_TTL_MS = 7L * 24 * 60 * 60 * 1000
        private const val CACHE_MISS_TTL_MS = 24L * 60 * 60 * 1000

        private val HIGH_VALUE_ENRICH_GENRES = setOf(
            "Movie", "Drama", "Sci-Fi", "Thriller", "Comedy", "Action", "Crime", "Documentary", "Animation", "Horror"
        )

        private val REGEX_IMDB_ID = Regex("^tt\\d{5,10}$")
        private val REGEX_INLINE_YEAR = Regex("\\((19\\d{2}|20\\d{2})\\)")
        private val REGEX_BRACKET_TAGS = Regex("(?i)\\s*(\\[[^\\]]*]|\\((?:HD|SD|4K|UHD|R|Repeat|Live|New|Premiere|CC|Sub|Dub|D|S)\\))")
        private val REGEX_LEADING_PREFIX = Regex("(?i)^(?:NEW|LIVE|PREMIERE|MOVIE|FILM|REPEAT|ENCORE)\\s*[:\\-]\\s*")
        private val REGEX_EPISODE_SUFFIX = Regex("(?i)\\s*(?:[-–|]\\s*)?(?:S\\d{1,2}\\s*E\\d{1,3}|Season\\s+\\d+|Ep(?:isode)?\\.?\\s*\\d+).*$")
        private val REGEX_SPORTS_MATCH = Regex("(?i)\\b(?:vs\\.?|v\\.)\\b")
        private val REGEX_NON_ALNUM = Regex("[^\\p{L}\\p{Nd}]+")
        private val REGEX_COMBINING_MARKS = Regex("\\p{InCombiningDiacriticalMarks}+")
        private val REGEX_YEAR_DIGITS = Regex("(19\\d{2}|20\\d{2})")
        private val REGEX_PERCENT = Regex("(\\d{1,3})\\s*%")
        private val REGEX_FRACTION = Regex("(\\d{1,2}(?:\\.\\d+)?)\\s*/\\s*10")

        private val SKIP_EXACT_TITLES = setOf(
            "news", "local news", "world news", "evening news", "morning news", "breaking news",
            "weather", "teleshopping", "paid programming", "infomercial", "shopping",
            "to be announced", "tba", "tbd", "off air", "sign off", "no information",
            "no program information", "programming", "commercial", "sports", "sportscenter"
        )

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        fun cleanTitleForLookup(rawTitle: String, releaseYear: Int? = null): CleanedTitleQuery? {
            val trimmed = rawTitle.trim()
            if (trimmed.length < 2) return null

            var year = releaseYear
            if (year == null) {
                REGEX_INLINE_YEAR.find(trimmed)?.groupValues?.get(1)?.toIntOrNull()?.let { year = it }
            }

            val cleaned = trimmed
                .replace(REGEX_LEADING_PREFIX, "")
                .replace(REGEX_BRACKET_TAGS, "")
                .replace(REGEX_INLINE_YEAR, "")
                .replace(REGEX_EPISODE_SUFFIX, "")
                .trim()
                .trim('-', '–', ':', '|')
                .trim()

            if (cleaned.length < 2 || cleaned.length > 90) return null
            if (cleaned.all { it.isDigit() || it.isWhitespace() }) return null

            val lower = cleaned.lowercase()
            if (lower in SKIP_EXACT_TITLES) return null
            if (lower.startsWith("news ") || lower.endsWith(" news") || lower.contains("teleshopping") || lower.contains("paid program")) {
                return null
            }
            if (REGEX_SPORTS_MATCH.containsMatchIn(cleaned)) return null

            val cacheKey = "${normalizeForMatch(cleaned)}_${year ?: ""}"
            if (cacheKey.startsWith("_")) return null
            return CleanedTitleQuery(cleanTitle = cleaned, releaseYear = year, cacheKey = cacheKey)
        }

        fun isTitleMatch(
            queryTitle: String,
            candidateTitle: String,
            queryYear: Int?,
            candidateYear: Int?
        ): Boolean {
            if (queryYear != null && candidateYear != null && abs(queryYear - candidateYear) > 2) {
                return false
            }
            val normQuery = normalizeForMatch(queryTitle)
            val normCandidate = normalizeForMatch(candidateTitle)
            if (normQuery.isEmpty() || normCandidate.isEmpty()) return false
            if (normQuery == normCandidate) return true

            // Allow matching without leading "the "
            val qNoThe = normQuery.removePrefix("the ")
            val cNoThe = normCandidate.removePrefix("the ")
            if (qNoThe.length >= 3 && qNoThe == cNoThe) return true

            // If EPG title had a ": Episode Subtitle", match the show title before ':'
            if (':' in queryTitle) {
                val baseQuery = normalizeForMatch(queryTitle.substringBefore(':'))
                if (baseQuery.length >= 3 && (baseQuery == normCandidate || baseQuery.removePrefix("the ") == cNoThe)) {
                    return true
                }
            }
            return false
        }

        internal fun normalizeForMatch(raw: String): String {
            val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
                .replace(REGEX_COMBINING_MARKS, "")
            return decomposed.lowercase()
                .replace("&", " and ")
                .replace(REGEX_NON_ALNUM, " ")
                .trim()
        }

        private fun extractYear(raw: String?): Int? {
            if (raw.isNullOrBlank()) return null
            return REGEX_YEAR_DIGITS.find(raw)?.groupValues?.get(1)?.toIntOrNull()
        }

        private fun parsePercentScore(raw: String?): Int? {
            if (raw.isNullOrBlank()) return null
            val m = REGEX_PERCENT.find(raw) ?: return null
            return m.groupValues[1].toIntOrNull()?.takeIf { it in 1..100 }
        }

        private fun parseFractionToPercent(raw: String?): Int? {
            if (raw.isNullOrBlank()) return null
            val m = REGEX_FRACTION.find(raw) ?: return null
            val v = m.groupValues[1].toDoubleOrNull()?.takeIf { it in 0.5..10.0 } ?: return null
            return round(v * 10.0).toInt().coerceIn(1, 100)
        }
    }
}
