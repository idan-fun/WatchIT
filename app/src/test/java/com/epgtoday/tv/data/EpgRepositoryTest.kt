package com.epgtoday.tv.data

import com.epgtoday.tv.model.EpgSource
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneId
import java.util.zip.GZIPOutputStream

class EpgRepositoryTest {

    @Test
    fun `fetches multiple EPG links concurrently, deduplicates richer entry, and isolates failed feeds`() = runTest {
        val server = MockWebServer()
        val feedA = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="HBO.us"><display-name>HBO</display-name></channel>
              <programme start="20261226200000 +0000" stop="20261226220000 +0000" channel="HBO.us">
                <title lang="en">Orbital Horizon</title>
              </programme>
            </tv>
        """.trimIndent()

        val feedB = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="HBO.us"><display-name>HBO Cinema</display-name></channel>
              <programme start="20261226200000 +0000" stop="20261226220000 +0000" channel="HBO.us">
                <title lang="en">Orbital Horizon</title>
                <desc lang="en">Detailed sci-fi rescue mission.</desc>
                <category>Sci-Fi</category>
                <star-rating><value>9.4/10</value></star-rating>
              </programme>
            </tv>
        """.trimIndent()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/a.xml" -> MockResponse().setResponseCode(200).setBody(feedA)
                "/b.xml" -> MockResponse().setResponseCode(200).setBody(feedB)
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        try {
            val sources = listOf(
                EpgSource(id = "a", name = "Feed A", url = server.url("/a.xml").toString()),
                EpgSource(id = "b", name = "Feed B", url = server.url("/b.xml").toString()),
                EpgSource(id = "c", name = "Broken Feed", url = server.url("/broken.xml").toString())
            )

            val repo = EpgRepository()
            val result = repo.fetchAndParseSources(
                sources = sources,
                now = Instant.parse("2026-12-26T12:00:00Z"),
                zoneId = ZoneId.of("UTC")
            )

            assertEquals(1, result.programs.size)
            assertEquals(9.4, result.programs[0].rating!!, 0.01)
            assertEquals("Detailed sci-fi rescue mission.", result.programs[0].description)

            val brokenStatus = result.updatedSources.first { it.id == "c" }
            assertNotNull(brokenStatus.lastError)
            assertNull(result.updatedSources.first { it.id == "a" }.lastError)
            assertNull(result.updatedSources.first { it.id == "b" }.lastError)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `handles shortlink redirect with cookie, gzip payload without gz extension, and 403 User-Agent fallback`() = runTest {
        val server = MockWebServer()
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="Sky.uk"><display-name>Sky Cinema</display-name></channel>
              <programme start="20261226200000 +0000" stop="20261226213000 +0000" channel="Sky.uk">
                <title lang="en">Redirected & Gzipped Movie</title>
                <star-rating><value>8.7/10</value></star-rating>
              </programme>
            </tv>
        """.trimIndent()

        val gzippedBytes = ByteArrayOutputStream().apply {
            GZIPOutputStream(this).use { it.write(xml.toByteArray(Charsets.UTF_8)) }
        }.toByteArray()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val ua = request.getHeader("User-Agent").orEmpty()
                return when (request.path) {
                    "/shortlink" -> {
                        if (!ua.contains("TiviMate")) {
                            MockResponse().setResponseCode(403)
                        } else {
                            MockResponse()
                                .setResponseCode(302)
                                .addHeader("Set-Cookie", "epg_token=ok123; Path=/")
                                .addHeader("Location", "/download?file=99")
                        }
                    }
                    "/download?file=99" -> {
                        val cookie = request.getHeader("Cookie").orEmpty()
                        if (!cookie.contains("epg_token=ok123")) {
                            MockResponse().setResponseCode(403)
                        } else {
                            MockResponse()
                                .setResponseCode(200)
                                .addHeader("Content-Type", "application/octet-stream")
                                .addHeader("Content-Disposition", "attachment; filename=\"guide.xml.gz\"")
                                .setBody(Buffer().write(gzippedBytes))
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val repo = EpgRepository()
            val result = repo.fetchAndParseSources(
                sources = listOf(EpgSource(id = "short", name = "Shortlink EPG", url = server.url("/shortlink").toString())),
                now = Instant.parse("2026-12-26T12:00:00Z"),
                zoneId = ZoneId.of("UTC")
            )

            val status = result.updatedSources.first()
            assertNull("Expected no sync error, got: ${status.lastError}", status.lastError)
            assertEquals(1, result.programs.size)
            assertEquals("Redirected & Gzipped Movie", result.programs[0].title)
            assertEquals(8.7, result.programs[0].rating!!, 0.01)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `formats DNS, timeout, SSL, and malformed URL errors with actionable hints`() {
        val dnsMsg = EpgRepository.formatSyncError(
            java.net.UnknownHostException("Unable to resolve host \"bad.example.invalid\""),
            "https://bad.example.invalid/feed.xml.gz"
        )
        assertEquals(
            "Domain not found (bad.example.invalid) — check the URL for typos or your DNS/internet connection",
            dnsMsg
        )

        val timeoutMsg = EpgRepository.formatSyncError(
            java.net.SocketTimeoutException("timeout"),
            "https://example.com/feed.xml"
        )
        assertEquals(
            "Connection timed out — server took too long to respond. Tap Retry to try again.",
            timeoutMsg
        )

        val sslMsg = EpgRepository.formatSyncError(
            javax.net.ssl.SSLHandshakeException("handshake failed"),
            "https://example.com/feed.xml"
        )
        assertEquals(
            "Secure connection (SSL/TLS) failed — check the URL or device clock.",
            sslMsg
        )

        val invalidUrlMsg = EpgRepository.formatSyncError(
            IllegalArgumentException("Expected URL scheme 'http' or 'https'"),
            "not a url"
        )
        assertEquals(
            "Invalid URL format — tap Edit to check for typos or spaces.",
            invalidUrlMsg
        )
    }

    @Test
    fun `streams fast feed programs immediately without waiting for slow large feed`() = runTest {
        val server = MockWebServer()
        val fastXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="Fast.us"><display-name>Fast TV</display-name></channel>
              <programme start="20261226200000 +0000" stop="20261226210000 +0000" channel="Fast.us">
                <title lang="en">Instant Show</title>
              </programme>
            </tv>
        """.trimIndent()

        val largeXml = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><tv>")
            append("<channel id=\"Slow.uk\"><display-name>Large Guide</display-name></channel>")
            for (i in 1..60) {
                append(
                    "<programme start=\"20261226180000 +0000\" stop=\"20261226190000 +0000\" channel=\"Slow.uk\">" +
                        "<title lang=\"en\">Large Stream Show $i</title></programme>"
                )
            }
            append("</tv>")
        }

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/fast.xml" -> MockResponse().setResponseCode(200).setBody(fastXml)
                "/slow.xml" -> MockResponse()
                    .setResponseCode(200)
                    .setBody(largeXml)
                    .throttleBody(4096, 120, java.util.concurrent.TimeUnit.MILLISECONDS)
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        try {
            val repo = EpgRepository()
            val sources = listOf(
                EpgSource(id = "fast", name = "Fast Feed", url = server.url("/fast.xml").toString()),
                EpgSource(id = "slow", name = "Large Slow Feed", url = server.url("/slow.xml").toString())
            )

            val emissions = mutableListOf<MultiSourceSyncProgress>()
            repo.streamFetchAndParseSources(
                sources = sources,
                now = Instant.parse("2026-12-26T12:00:00Z"),
                zoneId = ZoneId.of("UTC")
            ).collect { emissions.add(it) }

            val intermediateWithFastProgram = emissions.firstOrNull { !it.isFinished && it.programs.any { p -> p.title == "Instant Show" } }
            assertNotNull("Expected fast feed program to appear before slow feed finished", intermediateWithFastProgram)

            val finalEmission = emissions.last()
            assertEquals(true, finalEmission.isFinished)
            assertEquals(61, finalEmission.programs.size)
            assertEquals(2, finalEmission.totalChannels)
            assertEquals(2, finalEmission.completedEnabledSources)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `bounds memory on huge feeds by evicting ended broadcasts and keeping A-Z channel diversity`() = runTest {
        val server = MockWebServer()
        // 300 channels x 4 shows today (2 ended earlier, 2 live/upcoming) = 1,200 today programmes
        val hugeXml = buildString(256 * 1024) {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><tv>")
            for (c in 1..300) {
                append("<channel id=\"CH$c.us\"><display-name>Channel $c</display-name></channel>")
            }
            for (c in 1..300) {
                // 2 ended shows earlier today (08:00-09:00, 09:00-10:00)
                append("<programme start=\"20261226080000 +0000\" stop=\"20261226090000 +0000\" channel=\"CH$c.us\"><title>Old Morning $c</title></programme>")
                append("<programme start=\"20261226090000 +0000\" stop=\"20261226100000 +0000\" channel=\"CH$c.us\"><title>Old Late Morning $c</title></programme>")
                // 1 live show right now (13:30-15:00)
                append("<programme start=\"20261226133000 +0000\" stop=\"20261226150000 +0000\" channel=\"CH$c.us\"><title>Live Show $c</title><star-rating><value>8.5/10</value></star-rating></programme>")
                // 1 prime-time upcoming show (20:00-21:00)
                append("<programme start=\"20261226200000 +0000\" stop=\"20261226210000 +0000\" channel=\"CH$c.us\"><title>Prime Show $c</title></programme>")
            }
            append("</tv>")
        }

        server.enqueue(MockResponse().setResponseCode(200).setBody(hugeXml))
        server.start()
        try {
            // Tight cap of 400 programs forces memory-bounded eviction
            val repo = EpgRepository(maxProgramsInMemory = 400)
            val now = Instant.parse("2026-12-26T14:00:00Z")
            val result = repo.fetchAndParseSources(
                sources = listOf(EpgSource(id = "huge", name = "Huge Feed", url = server.url("/huge.xml").toString())),
                now = now,
                zoneId = ZoneId.of("UTC")
            )

            assertNull("Expected no OOM/error, got: ${result.updatedSources.first().lastError}", result.updatedSources.first().lastError)
            assertEquals(true, result.trimmedForMemory)
            assertEquals(300, result.totalChannels)
            assertEquals(true, result.programs.size <= 400)
            // Ended shows should have been evicted in favor of live & upcoming broadcasts
            assertEquals(0, result.programs.count { it.hasEndedAt(now) })
            // Late channels near end of feed (CH250..CH300) should still be represented!
            assertEquals(true, result.programs.any { it.channelId == "CH300.us" })
        } finally {
            server.shutdown()
        }
    }
}
