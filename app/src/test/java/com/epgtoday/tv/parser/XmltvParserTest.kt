package com.epgtoday.tv.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class XmltvParserTest {

    private val parser = XmltvParser()

    private val sampleXml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE tv SYSTEM "xmltv.dtd">
        <tv>
          <channel id="BBC1.uk">
            <display-name lang="en">BBC One</display-name>
            <icon src="https://example.com/bbc1.png" />
          </channel>
          <channel id="Kan11.il">
            <display-name lang="he">Kan 11</display-name>
          </channel>
          <programme start="20261226180000 +0000" stop="20261226193000 +0000" channel="BBC1.uk">
            <title lang="en">Planet Deep</title>
            <sub-title lang="en">Episode 1</sub-title>
            <desc lang="en">Ocean exploration documentary.</desc>
            <credits>
              <director>Jane Smith</director>
              <actor>David Atten</actor>
            </credits>
            <date>2026</date>
            <category lang="en">Documentaries</category>
            <category lang="en">Science Fiction</category>
            <star-rating><value>4.5/5</value></star-rating>
            <rating system="BBFC"><value>PG</value></rating>
            <premiere />
          </programme>
          <programme start="20261226200000 +0200" stop="20261226210000 +0200" channel="Kan11.il">
            <title lang="he">Kupa Rashit</title>
            <category>Comedy</category>
            <country>Israel</country>
            <star-rating><value>9.2/10</value></star-rating>
            <new />
          </programme>
        </tv>
    """.trimIndent()

    @Test
    fun `parses plain XMLTV including doctype, normalized rating, country inference, and genres`() {
        val result = parser.parse(ByteArrayInputStream(sampleXml.toByteArray()), "src-1")

        assertEquals(2, result.channels.size)
        assertEquals(2, result.programs.size)

        val bbcShow = result.programs[0]
        assertEquals("Planet Deep", bbcShow.title)
        assertEquals("BBC One", bbcShow.channelName)
        assertEquals("English", bbcShow.language)
        assertEquals("United Kingdom", bbcShow.country)
        assertEquals(9.0, bbcShow.rating!!, 0.01)
        assertEquals("PG", bbcShow.parentalRating)
        assertTrue(bbcShow.isPremiere)
        assertEquals(listOf("Documentary", "Sci-Fi"), bbcShow.genres)
        assertEquals("https://example.com/bbc1.png", bbcShow.posterUrl)
        assertEquals(Instant.parse("2026-12-26T18:00:00Z"), bbcShow.startTime)

        val kanShow = result.programs[1]
        assertEquals("Kupa Rashit", kanShow.title)
        assertEquals("Hebrew", kanShow.language)
        assertEquals("Israel", kanShow.country)
        assertEquals(9.2, kanShow.rating!!, 0.01)
        assertTrue(kanShow.isNew)
        assertEquals(Instant.parse("2026-12-26T18:00:00Z"), kanShow.startTime)
    }

    @Test
    fun `transparently decompresses GZIP and double-GZIP XMLTV streams`() {
        val once = ByteArrayOutputStream().apply {
            GZIPOutputStream(this).use { it.write(sampleXml.toByteArray(Charsets.UTF_8)) }
        }.toByteArray()

        val result1 = parser.parse(ByteArrayInputStream(once), "gz-src")
        assertEquals(2, result1.programs.size)

        val twice = ByteArrayOutputStream().apply {
            GZIPOutputStream(this).use { it.write(once) }
        }.toByteArray()

        val result2 = parser.parse(ByteArrayInputStream(twice), "gz2-src")
        assertEquals(2, result2.programs.size)
        assertEquals("Planet Deep", result2.programs[0].title)
    }

    @Test
    fun `transparently extracts XMLTV from ZIP archive`() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("guide.xml"))
            zos.write(sampleXml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        val result = parser.parse(ByteArrayInputStream(baos.toByteArray()), "zip-src")
        assertEquals(2, result.programs.size)
        assertEquals("Planet Deep", result.programs[0].title)
    }

    @Test
    fun `sanitizes UTF-8 BOM, leading whitespace, bare ampersands, HTML entities, and control chars`() {
        val dirtyXml = "\uFEFF\n\r  " + """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="US1.us"><display-name>A & B Network</display-name></channel>
              <programme start="20261226200000 +0000" stop="20261226210000 +0000" channel="US1.us">
                <title lang="en">Law & Order: Special&nbsp;Edition &mdash; קופה ראשית</title>
                <desc lang="en">R&B showcase${'\u000B'}with${'\u0000'}guests &rsquo;live&rsquo; &amp; uncut.</desc>
                <category>Action & Adventure</category>
              </programme>
            </tv>
        """.trimIndent()

        val result = parser.parse(ByteArrayInputStream(dirtyXml.toByteArray(Charsets.UTF_8)), "dirty")
        assertEquals(1, result.programs.size)
        val prog = result.programs[0]
        assertEquals("A & B Network", prog.channelName)
        assertEquals("Law & Order: Special Edition — קופה ראשית", prog.title)
        assertTrue(prog.description!!.contains("R&B showcase"))
        assertTrue(prog.description!!.contains("'live' & uncut."))
        assertEquals(listOf("Action"), prog.genres)
    }

    @Test
    fun `detects HTML error pages clearly instead of cryptic SAX failure`() {
        val html = "<!DOCTYPE html><html><head><title>403 Forbidden</title></head><body>Blocked</body></html>"
        try {
            parser.parse(ByteArrayInputStream(html.toByteArray(Charsets.UTF_8)), "html")
            fail("Expected IOException for HTML response")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("HTML", ignoreCase = true))
        }
    }

    @Test
    fun `recovers already parsed programs when XMLTV stream is truncated late in file`() {
        val truncated = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="BBC1.uk"><display-name>BBC One</display-name></channel>
              <programme start="20261226180000 +0000" stop="20261226190000 +0000" channel="BBC1.uk">
                <title lang="en">Recovered Show</title>
              </programme>
              <programme start="20261226190000 +0000" stop="20261226200000 +0000" channel="BBC1.uk">
                <title lang="en">Cut off mid-stream...
        """.trimIndent()

        val result = parser.parse(ByteArrayInputStream(truncated.toByteArray(Charsets.UTF_8)), "trunc")
        assertEquals(1, result.programs.size)
        assertEquals("Recovered Show", result.programs[0].title)
    }

    @Test
    fun `prunes out-of-window programmes during streaming parse`() {
        val multiDayXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="CH1.us"><display-name>Channel 1</display-name></channel>
              <programme start="20261220100000 +0000" stop="20261220110000 +0000" channel="CH1.us">
                <title>Old Show</title>
              </programme>
              <programme start="20261226180000 +0000" stop="20261226190000 +0000" channel="CH1.us">
                <title>Today Show</title>
              </programme>
              <programme start="20261230180000 +0000" stop="20261230190000 +0000" channel="CH1.us">
                <title>Future Show</title>
              </programme>
            </tv>
        """.trimIndent()

        val result = parser.parse(
            inputStream = ByteArrayInputStream(multiDayXml.toByteArray(Charsets.UTF_8)),
            sourceId = "windowed",
            keepWindowStart = Instant.parse("2026-12-26T00:00:00Z"),
            keepWindowEnd = Instant.parse("2026-12-27T00:00:00Z")
        )
        assertEquals(listOf("Today Show"), result.programs.map { it.title })
    }

    @Test
    fun `normalizes diverse star rating formats to 0-10 scale`() {
        assertEquals(8.5, XmltvParser.parseStarRating("8.5/10")!!, 0.001)
        assertEquals(8.0, XmltvParser.parseStarRating("4/5")!!, 0.001)
        assertEquals(8.8, XmltvParser.parseStarRating("88/100")!!, 0.001)
        assertEquals(7.5, XmltvParser.parseStarRating("3/4")!!, 0.001)
        assertEquals(9.0, XmltvParser.parseStarRating("4.5")!!, 0.001)
        assertEquals(8.4, XmltvParser.parseStarRating("8.4")!!, 0.001)
    }

    @Test
    fun `parses timestamps with offsets, Z suffix, ISO-8601, and UTC fallback`() {
        assertEquals(
            Instant.parse("2026-12-26T18:30:00Z"),
            XmltvParser.parseXmltvTimestamp("20261226203000 +0200")
        )
        assertEquals(
            Instant.parse("2026-12-26T18:30:00Z"),
            XmltvParser.parseXmltvTimestamp("20261226183000 Z")
        )
        assertEquals(
            Instant.parse("2026-12-26T18:30:00Z"),
            XmltvParser.parseXmltvTimestamp("20261226183000")
        )
        assertEquals(
            Instant.parse("2026-12-26T18:30:00Z"),
            XmltvParser.parseXmltvTimestamp("2026-12-26T20:30:00+02:00")
        )
    }

    @Test
    fun `built-in sample EPG generator produces valid parseable XMLTV for today`() {
        val now = Instant.parse("2026-12-26T14:00:00Z")
        val zone = ZoneId.of("Asia/Jerusalem")
        val xml = SampleEpgGenerator.generateXmltvForToday(now = now, zoneId = zone)

        val result = parser.parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)), "builtin")
        assertTrue(result.channels.size >= 8)
        assertTrue(result.programs.size >= 15)
        assertNotNull(result.programs.firstOrNull { it.language == "Hebrew" && it.country == "Israel" })
        assertNotNull(result.programs.firstOrNull { it.language == "English" && it.country == "United States" })
    }

    @Test
    fun `emits continuous incremental batches while streaming a large XMLTV feed`() {
        val sb = StringBuilder(256 * 1024)
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><tv>")
        for (c in 1..20) {
            sb.append("<channel id=\"CH$c.us\"><display-name>Channel $c</display-name></channel>")
        }
        // 400 in-window programmes + 800 out-of-window programmes
        for (i in 0 until 400) {
            val hour = (i % 20).toString().padStart(2, '0')
            val endHour = ((i % 20) + 1).toString().padStart(2, '0')
            sb.append(
                "<programme start=\"20261226${hour}0000 +0000\" stop=\"20261226${endHour}0000 +0000\" channel=\"CH${(i % 20) + 1}.us\">" +
                    "<title lang=\"en\">Show #$i &amp; Special</title>" +
                    "<desc>Live & direct broadcast $i</desc>" +
                    "</programme>"
            )
        }
        for (i in 0 until 800) {
            sb.append(
                "<programme start=\"20261220100000 +0000\" stop=\"20261220110000 +0000\" channel=\"CH1.us\">" +
                    "<title>Old Show $i</title></programme>"
            )
        }
        sb.append("</tv>")
        val bytes = sb.toString().toByteArray(Charsets.UTF_8)

        val updates = mutableListOf<XmltvStreamUpdate>()
        val result = parser.parse(
            inputStream = ByteArrayInputStream(bytes),
            sourceId = "large-src",
            keepWindowStart = Instant.parse("2026-12-26T00:00:00Z"),
            keepWindowEnd = Instant.parse("2026-12-27T00:00:00Z"),
            totalBytes = bytes.size.toLong(),
            onStreamUpdate = { updates.add(it) }
        )

        assertEquals(20, result.channels.size)
        assertEquals(400, result.programs.size)
        assertTrue("Expected multiple incremental streaming updates, got ${updates.size}", updates.size >= 3)
        assertTrue("Expected first batch to arrive quickly (<= 25 items)", updates.first().newPrograms.size in 1..25)
        assertEquals(400, updates.sumOf { it.newPrograms.size })
        assertEquals(400, result.programs.map { it.id }.toSet().size)
        assertTrue(updates.last().bytesRead > 0L)
        assertEquals(bytes.size.toLong(), updates.last().totalBytes)
    }

    @Test
    fun `aborts promptly when cooperative cancellation triggers mid-stream`() {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><tv>")
        sb.append("<channel id=\"CH1.us\"><display-name>Ch 1</display-name></channel>")
        for (i in 0 until 2000) {
            sb.append(
                "<programme start=\"20261226180000 +0000\" stop=\"20261226190000 +0000\" channel=\"CH1.us\">" +
                    "<title>Show $i</title></programme>"
            )
        }
        sb.append("</tv>")

        var cancelNow = false
        var batches = 0
        try {
            parser.parse(
                inputStream = ByteArrayInputStream(sb.toString().toByteArray(Charsets.UTF_8)),
                sourceId = "cancel-src",
                isCancelled = { cancelNow },
                onStreamUpdate = {
                    batches++
                    cancelNow = true
                }
            )
            fail("Expected CancellationException when cancelled mid-stream")
        } catch (_: kotlinx.coroutines.CancellationException) {
            assertTrue("Should abort after early batch, got $batches batches", batches in 1..3)
        }
    }

    @Test
    fun `fast timestamp parser handles compact offsets, colon offsets, short formats, and GMT`() {
        assertEquals(
            Instant.parse("2026-12-26T18:30:00Z"),
            XmltvParser.parseXmltvTimestamp("20261226203000+0200")
        )
        assertEquals(
            Instant.parse("2026-12-26T18:30:00Z"),
            XmltvParser.parseXmltvTimestamp("20261226203000 +02:00")
        )
        assertEquals(
            Instant.parse("2026-12-26T18:30:00Z"),
            XmltvParser.parseXmltvTimestamp("202612262030 +0200")
        )
        assertEquals(
            Instant.parse("2026-12-26T18:30:00Z"),
            XmltvParser.parseXmltvTimestamp("20261226183000 GMT")
        )
        assertEquals(
            Instant.parse("2026-12-26T18:30:00Z"),
            XmltvParser.parseXmltvTimestamp("20261226183000 UTC")
        )
    }

    @Test
    fun `extracts inline IMDb and Rotten Tomatoes scores from EPG descriptions when star-rating is missing`() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="Movie.us"><display-name>Cinema HD</display-name></channel>
              <programme start="20261226200000 +0000" stop="20261226220000 +0000" channel="Movie.us">
                <title lang="en">Interstellar</title>
                <desc lang="en">Sci-fi epic. IMDb: 8.7/10 | Rotten Tomatoes: 73%.</desc>
              </programme>
            </tv>
        """.trimIndent()

        val result = parser.parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)), "inline")
        val prog = result.programs.single()
        assertEquals(8.7, prog.imdbRating!!, 0.01)
        assertEquals(73, prog.rottenTomatoesScore)
        assertEquals(8.0, prog.rating!!, 0.01) // avg(8.7, 7.3) = 8.0
        assertEquals("IMDb + RT", prog.ratingSource)
    }
}
