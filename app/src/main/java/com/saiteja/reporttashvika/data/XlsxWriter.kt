package com.saiteja.reporttashvika.data

import com.saiteja.reporttashvika.logic.ReportLogic
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Minimal self-contained .xlsx writer (a zip of XML parts — no POI in
 * the offline dependency set). Produces exactly the sheet layout the
 * user already has:
 *   row 1: merged title "To-do List"
 *   row 2: the 8 headers
 *   then every entry in sheet order; holiday/Sunday marker rows
 *   merged A:H with the yellow fill #FFFF00 and Special marker rows
 *   merged A:H with the light-orange fill #F8CBAD.
 * Pure JVM (java.util.zip only) so unit tests can verify the structure.
 */
object XlsxWriter {

    private const val TITLE_STYLE = 1 // bold, centred
    private const val HEADER_STYLE = 2 // bold
    private const val MARKER_STYLE = 3 // bold, centred, yellow fill
    private const val PERCENT_STYLE = 4 // 0% number format
    private const val SPECIAL_MARKER_STYLE = 5 // bold, centred, light-orange fill

    fun build(entries: List<Entry>): ByteArray {
        val ordered = ReportLogic.sheetOrder(entries)
        val sheetXml = sheetXml(ordered)
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.put("xl/worksheets/sheet1.xml", sheetXml)
            zip.put("xl/styles.xml", STYLES_XML)
            zip.put("xl/workbook.xml", WORKBOOK_XML)
            zip.put("xl/_rels/workbook.xml.rels", WORKBOOK_RELS_XML)
            zip.put("_rels/.rels", ROOT_RELS_XML)
            zip.put("[Content_Types].xml", CONTENT_TYPES_XML)
        }
        return out.toByteArray()
    }

    private fun ZipOutputStream.put(name: String, content: String) {
        putNextEntry(ZipEntry(name))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun esc(s: String): String = s
        .filter { it == '\t' || it == '\n' || it == '\r' || it >= ' ' }
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun colName(index: Int): String = ('A' + index).toString()

    private fun textCell(ref: String, value: String, style: Int = 0): String {
        if (value.isEmpty()) return ""
        val styleAttr = if (style > 0) " s=\"$style\"" else ""
        return "<c r=\"$ref\" t=\"inlineStr\"$styleAttr><is><t xml:space=\"preserve\">${esc(value)}</t></is></c>"
    }

    private fun sheetXml(ordered: List<Entry>): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("<sheetData>")

        // Row 1: merged title.
        sb.append("""<row r="1">""")
        sb.append(textCell("A1", Entry.SHEET_TITLE, TITLE_STYLE))
        sb.append("</row>")

        // Row 2: headers.
        sb.append("""<row r="2">""")
        Entry.HEADERS.forEachIndexed { i, h ->
            sb.append(textCell("${colName(i)}2", h, HEADER_STYLE))
        }
        sb.append("</row>")

        // Data rows from row 3.
        val merges = mutableListOf("A1:H1")
        ordered.forEachIndexed { idx, e ->
            val r = idx + 3
            sb.append("""<row r="$r">""")
            if (e.isMarker) {
                merges.add("A$r:H$r")
                val style = if (ReportLogic.isSpecialMarker(e)) SPECIAL_MARKER_STYLE else MARKER_STYLE
                sb.append(textCell("A$r", e.markerLabel, style))
            } else {
                val cells = ReportLogic.sheetCells(e)
                cells.forEachIndexed { i, v ->
                    val ref = "${colName(i)}$r"
                    when {
                        i == 5 -> { // % COMPLETE as a decimal number with % format
                            val d = (v as? Number)?.toDouble() ?: 0.0
                            sb.append("""<c r="$ref" s="$PERCENT_STYLE"><v>$d</v></c>""")
                        }
                        else -> sb.append(textCell(ref, v.toString()))
                    }
                }
            }
            sb.append("</row>")
        }

        sb.append("</sheetData>")
        if (merges.isNotEmpty()) {
            sb.append("""<mergeCells count="${merges.size}">""")
            for (m in merges) sb.append("""<mergeCell ref="$m"/>""")
            sb.append("</mergeCells>")
        }
        sb.append("</worksheet>")
        return sb.toString()
    }

    private const val STYLES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<numFmts count="1"><numFmt numFmtId="164" formatCode="0%"/></numFmts>
<fonts count="2">
<font><sz val="11"/><name val="Calibri"/></font>
<font><b/><sz val="11"/><name val="Calibri"/></font>
</fonts>
<fills count="4">
<fill><patternFill patternType="none"/></fill>
<fill><patternFill patternType="gray125"/></fill>
<fill><patternFill patternType="solid"><fgColor rgb="FFFFFF00"/><bgColor rgb="FFFFFF00"/></patternFill></fill>
<fill><patternFill patternType="solid"><fgColor rgb="FFF8CBAD"/><bgColor rgb="FFF8CBAD"/></patternFill></fill>
</fills>
<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="6">
<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
<xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"><alignment horizontal="center"/></xf>
<xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/>
<xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"><alignment horizontal="center"/></xf>
<xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>
<xf numFmtId="0" fontId="1" fillId="3" borderId="0" xfId="0" applyFont="1" applyFill="1"><alignment horizontal="center"/></xf>
</cellXfs>
</styleSheet>"""

    private const val WORKBOOK_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheets><sheet name="Sheet1" sheetId="1" r:id="rId1"/></sheets>
</workbook>"""

    private const val WORKBOOK_RELS_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

    private const val ROOT_RELS_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

    private const val CONTENT_TYPES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
</Types>"""
}
