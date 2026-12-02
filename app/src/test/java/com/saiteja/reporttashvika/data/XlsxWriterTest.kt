package com.saiteja.reporttashvika.data

import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream
import org.junit.Assert.assertTrue
import org.junit.Test

class XlsxWriterTest {

    private fun entries(): List<Entry> = listOf(
        Entry(
            id = "1", profile = Entry.PROFILE_EMPLOYEE, rowType = Entry.TYPE_TASK,
            task = "Went through company products", priority = Entry.PRIORITY_HIGH,
            status = Entry.STATUS_IN_PROGRESS, startDate = "2026-11-16",
            dueDate = "2026-11-16", percent = 75, notes = "Collected details",
        ),
        Entry(
            id = "2", profile = Entry.PROFILE_EMPLOYEE, rowType = Entry.TYPE_TASK,
            task = "Video call with Sadhvi Ma'am", priority = Entry.PRIORITY_HIGH,
            status = Entry.STATUS_COMPLETE, startDate = "2026-11-17",
            dueDate = "2026-11-17", percent = 100, done = true,
        ),
        Entry(
            id = "3", profile = Entry.PROFILE_EMPLOYEE, rowType = Entry.TYPE_MARKER,
            startDate = "2026-11-22", markerLabel = "SUNDAY (22-11-2026)",
        ),
        Entry(
            id = "4", profile = Entry.PROFILE_EMPLOYEE, rowType = Entry.TYPE_MARKER,
            startDate = "2026-11-28", markerLabel = "28-11-2026( Travel to Delhi )",
        ),
    )

    private fun unzip(bytes: ByteArray): Map<String, String> {
        val out = HashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                out[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
                entry = zip.nextEntry
            }
        }
        return out
    }

    @Test
    fun xlsxHasAllParts() {
        val parts = unzip(XlsxWriter.build(entries()))
        for (name in listOf(
            "[Content_Types].xml", "_rels/.rels", "xl/workbook.xml",
            "xl/_rels/workbook.xml.rels", "xl/worksheets/sheet1.xml", "xl/styles.xml",
        )) {
            assertTrue("missing part $name", parts.containsKey(name))
        }
    }

    @Test
    fun xlsxSheetStructure() {
        val parts = unzip(XlsxWriter.build(entries()))
        val sheet = parts.getValue("xl/worksheets/sheet1.xml")

        // Title + all 8 headers, exact.
        assertTrue(sheet.contains("To-do List"))
        for (h in Entry.HEADERS) {
            assertTrue("header $h missing", sheet.contains(">$h<"))
        }
        // Title row merged; Sunday marker (data row 3 → sheet row 5)
        // and Special marker (data row 4 → sheet row 6) merged A:H.
        assertTrue(sheet.contains("""<mergeCell ref="A1:H1"/>"""))
        assertTrue(sheet.contains("""<mergeCell ref="A5:H5"/>"""))
        assertTrue(sheet.contains("""<mergeCell ref="A6:H6"/>"""))
        // Marker labels present; task text present; dates as d/m/yyyy text.
        assertTrue(sheet.contains("SUNDAY (22-11-2026)"))
        assertTrue(sheet.contains("28-11-2026( Travel to Delhi )"))
        assertTrue(sheet.contains("Went through company products"))
        assertTrue(sheet.contains("16/11/2026"))
        // Percent written as a decimal number.
        assertTrue(sheet.contains("<v>0.75</v>"))
        assertTrue(sheet.contains("<v>1.0</v>"))
        // Holiday yellow and Special light-orange fills live in styles.
        assertTrue(parts.getValue("xl/styles.xml").contains("FFFFFF00"))
        assertTrue(parts.getValue("xl/styles.xml").contains("FFF8CBAD"))
    }

    @Test
    fun xlsxOpensInOpenpyxl() {
        // Written to /tmp; the build machine verifies it with openpyxl
        // after the test run (see run_tests-reportbuddy.sh notes).
        val f = File("/tmp/Weekly_Report_test.xlsx")
        f.writeBytes(XlsxWriter.build(entries()))
        assertTrue(f.length() > 0)
    }
}
