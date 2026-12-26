package com.epgtoday.tv.parser

import java.io.InputStream

/**
 * High-throughput streaming byte-level XML 1.0 sanitizer designed for large IPTV XMLTV feeds.
 *
 * Uses an internal unsynchronized 64 KB byte buffer with a tight fast-path loop for clean bytes,
 * avoiding per-byte synchronized stream calls and boxing allocations on 50-200 MB XML streams.
 *
 * Handles common issues that cause strict Android Expat SAX parsers to abort:
 * 1. Strips UTF-8 BOM (EF BB BF) and any leading whitespace/garbage bytes before the first `<`.
 * 2. Replaces illegal XML 1.0 control bytes (< 0x20 except \t, \n, \r) with spaces.
 * 3. Translates common HTML entities (&nbsp;, &mdash;, &ndash;, &rsquo;, etc.) and escapes
 *    bare unescaped `&` (e.g. "Law & Order") to `&amp;` without disturbing valid XML entities
 *    or multibyte UTF-8 characters (all >= 0x80).
 */
class SanitizingXmlInputStream(private val source: InputStream) : InputStream() {

    private val inBuf = ByteArray(64 * 1024)
    private var inPos = 0
    private var inLimit = 0
    private var sourceEof = false

    private val pendingBuf = ByteArray(32)
    private var pendingPos = 0
    private var pendingLen = 0

    private var started = false
    private val singleByte = ByteArray(1)

    override fun read(): Int {
        val n = read(singleByte, 0, 1)
        return if (n == -1) -1 else (singleByte[0].toInt() and 0xFF)
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0

        if (!started) {
            started = true
            skipBomAndLeadingJunk()
        }

        var written = 0

        // 1. Drain any pending bytes from a previous entity expansion
        if (pendingPos < pendingLen) {
            val toCopy = minOf(len, pendingLen - pendingPos)
            System.arraycopy(pendingBuf, pendingPos, b, off, toCopy)
            pendingPos += toCopy
            written += toCopy
            if (written == len) return written
        }

        // 2. Ensure input buffer has bytes ready
        if (inPos >= inLimit) {
            if (!fillBuffer()) {
                return if (written > 0) written else -1
            }
        }

        // 3. Tight fast-path scan over buffered bytes
        while (written < len && inPos < inLimit) {
            val raw = inBuf[inPos].toInt() and 0xFF
            if (raw >= 0x20 && raw != AMP_BYTE) {
                b[off + written] = raw.toByte()
                written++
                inPos++
            } else if (raw < 0x20) {
                val safe = if (raw == 0x09 || raw == 0x0A || raw == 0x0D) raw else 0x20
                b[off + written] = safe.toByte()
                written++
                inPos++
            } else {
                // raw == '&'
                inPos++ // consume '&'
                processAmpersand()
                val toCopy = minOf(len - written, pendingLen - pendingPos)
                if (toCopy > 0) {
                    System.arraycopy(pendingBuf, pendingPos, b, off + written, toCopy)
                    pendingPos += toCopy
                    written += toCopy
                }
            }
        }

        return if (written > 0) written else -1
    }

    override fun close() {
        source.close()
    }

    private fun fillBuffer(): Boolean {
        if (sourceEof) return false
        inPos = 0
        inLimit = 0
        while (true) {
            val n = source.read(inBuf, 0, inBuf.size)
            if (n < 0) {
                sourceEof = true
                return false
            }
            if (n > 0) {
                inLimit = n
                return true
            }
        }
    }

    private fun ensureBuffered(minBytes: Int) {
        val available = inLimit - inPos
        if (available >= minBytes || sourceEof) return
        if (inPos > 0) {
            if (available > 0) {
                System.arraycopy(inBuf, inPos, inBuf, 0, available)
            }
            inPos = 0
            inLimit = available
        }
        while (inLimit < minBytes && !sourceEof) {
            val n = source.read(inBuf, inLimit, inBuf.size - inLimit)
            if (n < 0) {
                sourceEof = true
                break
            }
            inLimit += n
        }
    }

    private fun skipBomAndLeadingJunk() {
        ensureBuffered(4)
        if (inLimit - inPos >= 3 &&
            (inBuf[inPos].toInt() and 0xFF) == 0xEF &&
            (inBuf[inPos + 1].toInt() and 0xFF) == 0xBB &&
            (inBuf[inPos + 2].toInt() and 0xFF) == 0xBF
        ) {
            inPos += 3
        }

        // Skip leading whitespace / control noise before first '<' (PHP/WooCommerce often emits blank lines before <?xml)
        var skipped = 0
        while (skipped < 256) {
            if (inPos >= inLimit && !fillBuffer()) return
            val ch = inBuf[inPos].toInt() and 0xFF
            if (ch == '<'.code) {
                return // leave '<' at inPos for normal reading
            }
            if (ch == ' '.code || ch == '\t'.code || ch == '\r'.code || ch == '\n'.code || ch < 0x20) {
                inPos++
                skipped++
                continue
            }
            // Non-whitespace non-'<' content: leave at inPos as-is
            return
        }
    }

    private fun processAmpersand() {
        ensureBuffered(MAX_ENTITY_LOOKAHEAD)
        val avail = minOf(MAX_ENTITY_LOOKAHEAD, inLimit - inPos)
        var semiIdx = -1
        for (i in 0 until avail) {
            val next = inBuf[inPos + i].toInt() and 0xFF
            if (next == ';'.code) {
                semiIdx = i
                break
            }
            if (next <= 0x20 || next == '<'.code || next == AMP_BYTE || next == '>'.code) {
                break
            }
        }

        pendingPos = 0
        pendingLen = 0

        if (semiIdx > 0) {
            val entityName = String(inBuf, inPos, semiIdx, Charsets.ISO_8859_1)
            if (isValidXmlEntity(entityName)) {
                // Emit '&' + entityName + ';' intact
                pendingBuf[0] = AMP_BYTE.toByte()
                System.arraycopy(inBuf, inPos, pendingBuf, 1, semiIdx + 1)
                pendingLen = semiIdx + 2
                inPos += semiIdx + 1
                return
            }
            val htmlReplacement = HTML_ENTITY_REPLACEMENTS[entityName.lowercase()]
            if (htmlReplacement != null) {
                val utf8 = htmlReplacement.toByteArray(Charsets.UTF_8)
                System.arraycopy(utf8, 0, pendingBuf, 0, utf8.size)
                pendingLen = utf8.size
                inPos += semiIdx + 1
                return
            }
        }

        // Bare '&' or unknown HTML entity -> emit "&amp;" and leave following bytes untouched
        pendingBuf[0] = '&'.code.toByte()
        pendingBuf[1] = 'a'.code.toByte()
        pendingBuf[2] = 'm'.code.toByte()
        pendingBuf[3] = 'p'.code.toByte()
        pendingBuf[4] = ';'.code.toByte()
        pendingLen = 5
    }

    companion object {
        private const val AMP_BYTE = '&'.code
        private const val MAX_ENTITY_LOOKAHEAD = 16

        private val VALID_NAMED_XML = setOf("amp", "lt", "gt", "quot", "apos")

        private val HTML_ENTITY_REPLACEMENTS: Map<String, String> = mapOf(
            "nbsp" to " ",
            "ndash" to "-",
            "mdash" to "—",
            "hellip" to "...",
            "lsquo" to "'",
            "rsquo" to "'",
            "ldquo" to "\"",
            "rdquo" to "\"",
            "bull" to "•",
            "middot" to "·",
            "copy" to "©",
            "reg" to "®",
            "trade" to "™",
            "euro" to "€",
            "pound" to "£",
            "deg" to "°",
            "times" to "×"
        )

        private fun isValidXmlEntity(name: String): Boolean {
            if (name in VALID_NAMED_XML) return true
            if (name.startsWith("#x") || name.startsWith("#X")) {
                val hex = name.substring(2)
                val codePoint = hex.toIntOrNull(16) ?: return false
                return isValidXmlCharCodePoint(codePoint)
            }
            if (name.startsWith("#")) {
                val dec = name.substring(1)
                val codePoint = dec.toIntOrNull(10) ?: return false
                return isValidXmlCharCodePoint(codePoint)
            }
            return false
        }

        private fun isValidXmlCharCodePoint(cp: Int): Boolean {
            return cp == 0x9 || cp == 0xA || cp == 0xD ||
                (cp in 0x20..0xD7FF) ||
                (cp in 0xE000..0xFFFD) ||
                (cp in 0x10000..0x10FFFF)
        }
    }
}
