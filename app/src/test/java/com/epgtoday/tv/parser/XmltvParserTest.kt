package com.epgtoday.tv.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneId
import java.util.zip.GZIPOutputStream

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
        assertEquals("United Kingdom", bbcShow.country) // inferred from BBC1.uk
        assertEquals(9.0, bbcShow.rating!!, 0.01) // 4.5/5 normalized to 9.0/10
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
        assertEquals(Instant.parse("2026-12-26T18:00:00Z"), kanShow.startTime) // 20:00 +02:00 == 18:00Z
    }

    @Test
    fun `transparently decompresses GZIP XMLTV streams`() {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { gz ->
            gz.write(sampleXml.toByteArray(Charsets.UTF_8))
        }

        val result = parser.parse(ByteArrayInputStream(baos.toByteArray()), "gz-src")
        assertEquals(2, result.programs.size)
        assertEquals("Planet Deep", result.programs[0].title)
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
    fun `parses timestamps with offsets, Z suffix, and UTC fallback`() {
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
}
