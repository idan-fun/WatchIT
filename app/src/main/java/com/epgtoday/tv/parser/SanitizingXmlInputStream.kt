package com.epgtoday.tv.parser

import java.io.BufferedInputStream
import java.io.InputStream

/**
 * Fast streaming byte-level XML 1.0 sanitizer designed for real-world IPTV XMLTV feeds.
 *
 * Handles common issues that cause strict Android Expat SAX parsers to abort:
 * 1. Strips UTF-8 BOM (EF BB BF) and any leading whitespace/garbage bytes before the first `<`.
 * 2. Replaces illegal XML 1.0 control bytes (< 0x20 except \t, \n, \r) with spaces.
 * 3. Translates common HTML entities (&nbsp;, &mdash;, &ndash;, &rsquo;, etc.) and escapes
 *    bare unescaped `&` (e.g. "Law & Order") to `&amp;` without disturbing valid XML entities
 *    or multibyte UTF-8 characters (all >= 0x80).
 */
class SanitizingXmlInputStream(source: InputStream) : InputStream() {

    private val input = if (source is BufferedInputStream) source else BufferedInputStream(source, 32 * 1024)
    private val pending = ArrayDeque<Int>(32)
    private var started = false
    private var eof = false

    override fun read(): Int {
        if (pending.isNotEmpty()) return pending.removeFirst()
        if (eof) return -1

        if (!started) {
            started = true
            skipBomAndLeadingJunk()
            if (pending.isNotEmpty()) return pending.removeFirst()
            if (eof) return -1
        }

        val b = input.read()
        if (b == -1) {
            eof = true
            return -1
        }
        return processByte(b)
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        var count = 0
        while (count < len) {
            val next = read()
            if (next == -1) {
                return if (count == 0) -1 else count
            }
            b[off + count] = next.toByte()
            count++
            // Avoid blocking waiting to fill the entire buffer once we have data ready
            if (pending.isEmpty() && input.available() == 0) break
        }
        return count
    }

    override fun close() {
        input.close()
    }

    private fun skipBomAndLeadingJunk() {
        // Peek up to 3 bytes for UTF-8 BOM (EF BB BF)
        input.mark(4)
        val b0 = input.read()
        val b1 = input.read()
        val b2 = input.read()
        if (b0 == -1) {
            eof = true
            return
        }
        if (!(b0 == 0xEF && b1 == 0xBB && b2 == 0xBF)) {
            input.reset()
        }

        // Skip leading whitespace / control noise before first '<' (PHP/WooCommerce often emits blank lines before <?xml)
        var skipped = 0
        while (skipped < 256) {
            val ch = input.read()
            if (ch == -1) {
                eof = true
                return
            }
            if (ch == '<'.code) {
                pending.addLast(ch)
                return
            }
            if (ch == ' '.code || ch == '\t'.code || ch == '\r'.code || ch == '\n'.code || ch < 0x20) {
                skipped++
                continue
            }
            // Non-whitespace non-'<' content (e.g. plain text error): pass through as-is
            pending.addLast(ch)
            return
        }
    }

    private fun processByte(b: Int): Int {
        // Replace illegal XML 1.0 control bytes with space
        if (b < 0x20 && b != 0x09 && b != 0x0A && b != 0x0D) {
            return 0x20
        }
        if (b != '&'.code) {
            return b
        }

        // Inspect potential XML entity after '&' (max 16 bytes ahead)
        input.mark(18)
        val lookahead = IntArray(16)
        var n = 0
        var foundSemicolon = -1
        while (n < lookahead.size) {
            val next = input.read()
            if (next == -1) break
            lookahead[n] = next
            n++
            if (next == ';'.code) {
                foundSemicolon = n - 1
                break
            }
            // Entity names cannot contain spaces, '<', '&', or control chars
            if (next <= 0x20 || next == '<'.code || next == '&'.code || next == '>'.code) {
                break
            }
        }

        if (foundSemicolon > 0) {
            val entityName = buildString(foundSemicolon) {
                for (i in 0 until foundSemicolon) append(lookahead[i].toChar())
            }
            if (isValidXmlEntity(entityName)) {
                // Keep valid XML entity intact
                for (i in 0 until n) pending.addLast(lookahead[i])
                return '&'.code
            }
            val htmlReplacement = HTML_ENTITY_REPLACEMENTS[entityName.lowercase()]
            if (htmlReplacement != null) {
                val utf8 = htmlReplacement.toByteArray(Charsets.UTF_8)
                for (byteVal in utf8) pending.addLast(byteVal.toInt() and 0xFF)
                return pending.removeFirst()
            }
        }

        // Not a valid XML entity (e.g. bare "Law & Order" or unknown HTML entity) -> escape '&' as "&amp;"
        input.reset()
        pending.addLast('a'.code)
        pending.addLast('m'.code)
        pending.addLast('p'.code)
        pending.addLast(';'.code)
        return '&'.code
    }

    companion object {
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
