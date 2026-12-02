package com.saiteja.reporttashvika.data

import com.saiteja.reporttashvika.logic.SheetRowsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class XlsxReaderTest {

    @Test
    fun writerReaderRoundTripKeepsRows() {
        val task = Entry(
            id = "t1",
            profile = Entry.PROFILE_EMPLOYEE,
            rowType = Entry.TYPE_TASK,
            task = "Visited market",
            priority = Entry.PRIORITY_HIGH,
            status = Entry.STATUS_IN_PROGRESS,
            startDate = "2026-12-02",
            dueDate = "2026-12-03",
            percent = 50,
            done = false,
            notes = "Note text",
            sheetRow = 3,
            dirty = false,
            updatedAt = 1L,
        )
        val marker = Entry(
            id = "m1",
            profile = Entry.PROFILE_EMPLOYEE,
            rowType = Entry.TYPE_MARKER,
            startDate = "2026-12-06",
            markerLabel = "SUNDAY (06-12-2026)",
            sheetRow = 4,
            dirty = false,
            updatedAt = 1L,
        )
        val rows = XlsxReader.readRows(XlsxWriter.build(listOf(task, marker)))
        assertEquals(4, rows.size)
        val parsed = SheetRowsParser.parse(rows, Entry.PROFILE_EMPLOYEE, 99L)
        assertEquals(0, parsed.skipped)
        assertEquals(2, parsed.entries.size)
        val readTask = parsed.entries.first { it.isTask }
        assertEquals("Visited market", readTask.task)
        assertEquals("2026-12-02", readTask.startDate)
        assertEquals(50, readTask.percent)
        assertTrue(parsed.entries.any { it.isMarker && it.startDate == "2026-12-06" })
    }

    @Test
    fun unreadableBytesReturnEmpty() {
        assertTrue(XlsxReader.readRows(byteArrayOf(1, 2, 3)).isEmpty())
    }
}
