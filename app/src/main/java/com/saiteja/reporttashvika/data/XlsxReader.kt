package com.saiteja.reporttashvika.data

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/**
 * Minimal .xlsx reader for the storage live file: reads the first
 * worksheet into 8-column rows (A..H). Handles shared strings,
 * inline strings, plain numbers and cached formula text — the
 * forms Excel, Google Sheets export and this app's own writer
 * produce. Pure JVM so unit tests cover the round trip.
 */
object XlsxReader {

    /** Rows of 8 cells (null = empty). Empty list when unreadable. */
    fun readRows(bytes: ByteArray): List<List<Any?>> {
        val parts = unzip(bytes) ?: return emptyList()
        val shared = parts["xl/sharedStrings.xml"]?.let { parseSharedStrings(it) } ?: emptyList()
        val sheetName = parts.keys.firstOrNull { it.startsWith("xl/worksheets/") && it.endsWith(".xml") }
            ?: return emptyList()
        val xml = parts[sheetName] ?: return emptyList()
        return parseSheet(xml, shared)
    }

    private fun unzip(bytes: ByteArray): Map<String, String>? = try {
        val out = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    out[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
                }
                entry = zip.nextEntry
            }
        }
        out
    } catch (_: Exception) {
        null
    }

    private fun unesc(s: String): String = s
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")

    private fun textsIn(fragment: String): String {
        val sb = StringBuilder()
        var i = 0
        while (true) {
            val start = fragment.indexOf("<t", i)
            if (start < 0) break
            val openEnd = fragment.indexOf('>', start)
            if (openEnd < 0) break
            val end = fragment.indexOf("</t>", openEnd)
            if (end < 0) break
            sb.append(unesc(fragment.substring(openEnd + 1, end)))
            i = end + 4
        }
        return sb.toString()
    }

    private fun parseSharedStrings(xml: String): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (true) {
            val start = xml.indexOf("<si>", i)
            if (start < 0) break
            val end = xml.indexOf("</si>", start)
            if (end < 0) break
            out.add(textsIn(xml.substring(start, end)))
            i = end + 5
        }
        return out
    }

    private fun colIndex(ref: String): Int {
        var col = 0
        for (ch in ref) {
            if (ch.isLetter()) {
                col = col * 26 + (ch.uppercaseChar() - 'A' + 1)
            } else {
                break
            }
        }
        return col - 1
    }

    private fun parseSheet(xml: String, shared: List<String>): List<List<Any?>> {
        val rows = mutableListOf<List<Any?>>()
        var i = 0
        while (true) {
            val rowStart = xml.indexOf("<row", i)
            if (rowStart < 0) break
            val rowEnd = xml.indexOf("</row>", rowStart)
            if (rowEnd < 0) break
            val rowXml = xml.substring(rowStart, rowEnd)
            val cells = MutableList<Any?>(8) { null }
            var j = 0
            while (true) {
                val cStart = rowXml.indexOf("<c ", j)
                if (cStart < 0) break
                val cEnd = rowXml.indexOf("</c>", cStart)
                if (cEnd < 0) break
                val cellXml = rowXml.substring(cStart, cEnd)
                val ref = Regex("""r="([A-Z]+\d+)"""").find(cellXml)?.groupValues?.get(1)
                val col = ref?.let { colIndex(it) } ?: -1
                if (col in 0..7) {
                    cells[col] = cellValue(cellXml, shared)
                }
                j = cEnd + 4
            }
            rows.add(cells)
            i = rowEnd + 6
        }
        return rows
    }

    private fun cellValue(cellXml: String, shared: List<String>): Any? {
        val type = Regex("""t="([^"]+)"""").find(cellXml)?.groupValues?.get(1)
        return when (type) {
            "s" -> {
                val idx = Regex("""<v>([^<]*)</v>""").find(cellXml)?.groupValues?.get(1)
                    ?.trim()?.toIntOrNull()
                idx?.let { shared.getOrNull(it) }
            }
            "inlineStr" -> textsIn(cellXml).ifEmpty { null }
            "str" -> Regex("""<v>([^<]*)</v>""").find(cellXml)?.groupValues?.get(1)
                ?.let { unesc(it) }
            else -> {
                val raw = Regex("""<v>([^<]*)</v>""").find(cellXml)?.groupValues?.get(1)?.trim()
                raw?.toDoubleOrNull() ?: raw
            }
        }
    }
}
