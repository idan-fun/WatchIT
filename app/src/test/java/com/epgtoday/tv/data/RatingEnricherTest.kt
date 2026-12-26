package com.epgtoday.tv.data

import com.epgtoday.tv.domain.RecommendationEngine
import com.epgtoday.tv.model.TvProgram
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.ZoneId

class RatingEnricherTest {

    private fun sampleProgram(
        id: String,
        title: String,
        rating: Double? = null,
        ratingSource: String? = if (rating != null) "EPG" else null,
        genres: List<String> = listOf("Movie"),
        releaseYear: Int? = null
    ): TvProgram {
        val start = Instant.parse("2026-12-26T20:00:00Z")
        return TvProgram(
            id = id,
            sourceId = "src",
            channelId = "HBO.us",
            channelName = "HBO",
            title = title,
            startTime = start,
            endTime = start.plusSeconds(7200),
            genres = genres,
            rating = rating,
            ratingSource = ratingSource,
            releaseYear = releaseYear
        )
    }

    @Test
    fun `cleans EPG title noise and skips non-catalog filler broadcasts`() {
        val cleaned = RatingEnricher.cleanTitleForLookup("NEW: Inception (2010) [HD]")
        assertNotNull(cleaned)
        assertEquals("Inception", cleaned!!.cleanTitle)
        assertEquals(2010, cleaned.releaseYear)

        val series = RatingEnricher.cleanTitleForLookup("Breaking Bad - S03E07 (Repeat)")
        assertNotNull(series)
        assertEquals("Breaking Bad", series!!.cleanTitle)

        assertNull(RatingEnricher.cleanTitleForLookup("Evening News"))
        assertNull(RatingEnricher.cleanTitleForLookup("Lakers vs. Celtics"))
        assertNull(RatingEnricher.cleanTitleForLookup("Teleshopping"))
        assertNull(RatingEnricher.cleanTitleForLookup("TBA"))
    }

    @Test
    fun `matches titles strictly while handling leading articles and year bounds`() {
        assertTrue(RatingEnricher.isTitleMatch("The Dark Knight", "Dark Knight", 2008, 2008))
        assertTrue(RatingEnricher.isTitleMatch("Breaking Bad: Fly", "Breaking Bad", null, 2008))
        assertFalse(RatingEnricher.isTitleMatch("Inception", "Inception: The Cobol Job", 2010, 2010))
        assertFalse(RatingEnricher.isTitleMatch("Dune", "Dune", 2021, 1984))
    }

    @Test
    fun `enriches unrated shows via Cinemeta IMDb + batched Wikidata Rotten Tomatoes without overwriting EPG ratings`() = runTest {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/catalog/movie/top/search=Inception") -> MockResponse().setResponseCode(200).setBody(
                        """{"metas":[{"id":"tt1375666","name":"Inception","releaseInfo":"2010"}]}"""
                    )
                    path == "/meta/movie/tt1375666.json" -> MockResponse().setResponseCode(200).setBody(
                        """{"meta":{"id":"tt1375666","name":"Inception","imdbRating":"8.8"}}"""
                    )
                    path.startsWith("/sparql") -> MockResponse().setResponseCode(200).setBody(
                        """{"results":{"bindings":[
                            {"imdb":{"value":"tt1375666"},"score":{"value":"8.1/10"}},
                            {"imdb":{"value":"tt1375666"},"score":{"value":"87%"}}
                        ]}}"""
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        val tempCache = File.createTempFile("watchit_ratings_test", ".json").apply { deleteOnExit() }
        try {
            val baseUrl = server.url("").toString().trimEnd('/')
            val enricher = RatingEnricher(
                cacheFile = tempCache,
                cinemetaBaseUrl = baseUrl,
                wikidataSparqlUrl = "$baseUrl/sparql"
            )

            val unratedMovie = sampleProgram("p1", "Inception (2010)", rating = null)
            val epgRatedShow = sampleProgram("p2", "Inception (2010)", rating = 9.5, ratingSource = "EPG")
            val programs = listOf(unratedMovie, epgRatedShow)

            enricher.enrichUnratedPrograms(
                programs = programs,
                now = Instant.parse("2026-12-26T18:00:00Z")
            )

            val enriched = enricher.applyCachedRatings(programs)
            val p1 = enriched.first { it.id == "p1" }
            val p2 = enriched.first { it.id == "p2" }

            assertEquals(8.8, p1.imdbRating!!, 0.01)
            assertEquals(87, p1.rottenTomatoesScore)
            assertEquals(8.8, p1.rating!!, 0.01) // avg(8.8, 8.7) rounded to 1 decimal = 8.8
            assertEquals("IMDb + RT", p1.ratingSource)
            assertEquals("tt1375666", p1.imdbId)

            // EPG-provided rating must stay untouched!
            assertEquals(9.5, p2.rating!!, 0.01)
            assertEquals("EPG", p2.ratingSource)
            assertNull(p2.imdbRating)

            // RecommendationEngine should include IMDb & RT reason and boost score
            val engine = RecommendationEngine()
            val rec = engine.scoreProgram(p1, Instant.parse("2026-12-26T18:00:00Z"), ZoneId.of("UTC"))
            assertTrue("Expected IMDb + RT reason, got: ${rec.reasons}", rec.reasons.any { "IMDb 8.8" in it && "RT 87%" in it })

            // New enricher loading persisted cache applies scores with zero network calls
            val requestsBefore = server.requestCount
            val cachedEnricher = RatingEnricher(
                cacheFile = tempCache,
                cinemetaBaseUrl = baseUrl,
                wikidataSparqlUrl = "$baseUrl/sparql"
            )
            val fromDisk = cachedEnricher.applyCachedRatings(listOf(unratedMovie))
            assertEquals(8.8, fromDisk[0].imdbRating!!, 0.01)
            assertEquals(87, fromDisk[0].rottenTomatoesScore)
            assertEquals(requestsBefore, server.requestCount)
        } finally {
            server.shutdown()
            tempCache.delete()
        }
    }

    @Test
    fun `supports optional OMDb API key for direct IMDb and Rotten Tomatoes scores`() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{
                    "Response":"True",
                    "Title":"The Dark Knight",
                    "Year":"2008",
                    "imdbID":"tt0468569",
                    "imdbRating":"9.0",
                    "Ratings":[
                        {"Source":"Internet Movie Database","Value":"9.0/10"},
                        {"Source":"Rotten Tomatoes","Value":"94%"}
                    ]
                }"""
            )
        )
        server.start()
        try {
            val baseUrl = server.url("").toString().trimEnd('/')
            val enricher = RatingEnricher(
                cinemetaBaseUrl = "$baseUrl/unused",
                wikidataSparqlUrl = "$baseUrl/unused",
                omdbBaseUrl = baseUrl
            )
            val show = sampleProgram("dk", "The Dark Knight", releaseYear = 2008)
            val enriched = enricher.enrichSingleProgram(show, omdbApiKey = "demo-test-key")

            assertEquals(9.0, enriched.imdbRating!!, 0.01)
            assertEquals(94, enriched.rottenTomatoesScore)
            assertEquals(9.2, enriched.rating!!, 0.01) // avg(9.0, 9.4) = 9.2
            assertEquals("IMDb + RT", enriched.ratingSource)
        } finally {
            server.shutdown()
        }
    }
}
