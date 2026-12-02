package com.saiteja.reporttashvika.logic

import com.saiteja.reporttashvika.data.Entry
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportLogicTest {

    // ---------- business rules ----------

    @Test
    fun completeForces100AndDone() {
        val n = ReportLogic.normalize(Entry.STATUS_COMPLETE, 25, false)
        assertEquals(Entry.STATUS_COMPLETE, n.status)
        assertEquals(100, n.percent)
        assertTrue(n.done)
    }

    @Test
    fun percent100ForcesComplete() {
        val n = ReportLogic.normalize(Entry.STATUS_IN_PROGRESS, 100, false)
        assertEquals(Entry.STATUS_COMPLETE, n.status)
        assertEquals(100, n.percent)
        assertTrue(n.done)
    }

    @Test
    fun doneForcesComplete() {
        val n = ReportLogic.normalize(Entry.STATUS_IN_PROGRESS, 50, true)
        assertEquals(Entry.STATUS_COMPLETE, n.status)
        assertEquals(100, n.percent)
        assertTrue(n.done)
    }

    @Test
    fun ordinaryProgressUntouched() {
        val n = ReportLogic.normalize(Entry.STATUS_IN_PROGRESS, 75, false)
        assertEquals(Entry.STATUS_IN_PROGRESS, n.status)
        assertEquals(75, n.percent)
        assertFalse(n.done)
    }

    @Test
    fun percentSnapsToFiveValues() {
        assertEquals(75, ReportLogic.snapPercent(80))
        assertEquals(50, ReportLogic.snapPercent(62))
        assertEquals(0, ReportLogic.snapPercent(10))
        assertEquals(100, ReportLogic.snapPercent(97))
    }

    @Test
    fun dueBeforeStartRejected() {
        val start = LocalDate.of(2026, 11, 20)
        assertFalse(ReportLogic.datesValid(start, LocalDate.of(2026, 11, 19)))
        assertTrue(ReportLogic.datesValid(start, LocalDate.of(2026, 11, 20)))
        assertTrue(ReportLogic.datesValid(start, LocalDate.of(2026, 11, 21)))
        assertTrue(ReportLogic.datesValid(start, null))
    }

    // ---------- weeks ----------

    @Test
    fun weekRunsMondayToSunday() {
        // Sunday 22 Nov 2026 belongs to the week starting Mon 16 Nov.
        assertEquals(LocalDate.of(2026, 11, 16), ReportLogic.mondayOf(LocalDate.of(2026, 11, 22)))
        assertEquals(LocalDate.of(2026, 11, 16), ReportLogic.mondayOf(LocalDate.of(2026, 11, 16)))
        assertEquals(LocalDate.of(2026, 11, 16), ReportLogic.mondayOf(LocalDate.of(2026, 11, 18)))
        assertEquals(LocalDate.of(2026, 11, 22), ReportLogic.sundayOfWeek(LocalDate.of(2026, 11, 18)))
    }

    @Test
    fun mailWeekRangeFormats() {
        // Same month: only the Sunday side carries month + year.
        assertEquals(
            "16 to 22 November 2026",
            ReportLogic.mailWeekRange(LocalDate.of(2026, 11, 16)),
        )
        // Cross-month: both sides carry their month.
        assertEquals(
            "27 October to 2 November 2026",
            ReportLogic.mailWeekRange(LocalDate.of(2026, 10, 27)),
        )
        // Cross-year: both sides carry month + year.
        assertEquals(
            "29 December 2025 to 4 January 2026",
            ReportLogic.mailWeekRange(LocalDate.of(2025, 12, 29)),
        )
    }

    @Test
    fun weekLabelFormats() {
        assertEquals("16 – 22 November 2026", ReportLogic.weekLabel(LocalDate.of(2026, 11, 16)))
        // Cross-month: both months in full (v1.0.7).
        assertEquals("30 November – 6 December 2026", ReportLogic.weekLabel(LocalDate.of(2026, 11, 30)))
        // Cross-year: full date on both sides.
        assertEquals("29 December 2025 – 4 January 2026", ReportLogic.weekLabel(LocalDate.of(2025, 12, 29)))
    }

    // ---------- markers ----------

    @Test
    fun markerLabelsMatchSheetStyle() {
        assertEquals(
            "SUNDAY (22-11-2026)",
            ReportLogic.sundayMarkerLabel(LocalDate.of(2026, 11, 22)),
        )
        assertEquals(
            "28-05-2026( Holiday: Bakrid )",
            ReportLogic.holidayMarkerLabel(LocalDate.of(2026, 5, 28), "Bakrid"),
        )
        assertEquals(
            "13-06-2026( Holiday: Second Saturday )",
            ReportLogic.holidayMarkerLabel(LocalDate.of(2026, 6, 13), "Second Saturday"),
        )
    }

    @Test
    fun specialMarkerLabelsRoundTrip() {
        val date = LocalDate.of(2026, 11, 28)
        // v1.0.20: only the matter sits in the brackets.
        assertEquals(
            "28-11-2026( Travel to Delhi )",
            ReportLogic.specialMarkerLabel(date, "Travel to Delhi"),
        )
        assertEquals(
            "Travel to Delhi",
            ReportLogic.markerSpecialNote("28-11-2026( Travel to Delhi )"),
        )
        assertTrue(ReportLogic.isSpecialMarker("28-11-2026( Travel to Delhi )"))
        // The v1.0.19 "Special:" form still reads back as the
        // same note and rebuilds without the prefix.
        assertEquals(
            "Travel to Delhi",
            ReportLogic.markerSpecialNote("28-11-2026( Special: Travel to Delhi )"),
        )
        assertEquals(
            "28-11-2026( Travel to Delhi )",
            ReportLogic.specialMarkerLabel(
                date,
                ReportLogic.markerSpecialNote("28-11-2026( Special: Travel to Delhi )")!!,
            ),
        )
        // A Special marker is not a holiday, so it must reopen in
        // Special mode rather than as a holiday.
        assertEquals(null, ReportLogic.markerHolidayName("28-11-2026( Travel to Delhi )"))
        assertEquals(null, ReportLogic.markerHolidayName("28-11-2026( Special: Travel to Delhi )"))
        // Holiday-prefixed and legacy Second Saturday labels are
        // not Special days.
        assertEquals(null, ReportLogic.markerSpecialNote("28-05-2026( Holiday: Bakrid )"))
        assertEquals(null, ReportLogic.markerSpecialNote("13-06-2026( Second Saturday )"))
    }

    @Test
    fun markerHolidayNameExtractsEditableName() {
        // The user's case: "Holiday: Holiday" must come back as
        // "Holiday" so he can change it to "Sunday".
        assertEquals("Holiday", ReportLogic.markerHolidayName("22-11-2026( Holiday: Holiday )"))
        assertEquals("Bakrid", ReportLogic.markerHolidayName("28-05-2026( Holiday: Bakrid )"))
        // The legacy as-is Second Saturday label still reads as a holiday.
        assertEquals("Second Saturday", ReportLogic.markerHolidayName("13-06-2026( Second Saturday )"))
        // A SUNDAY marker is not a holiday label.
        assertEquals(null, ReportLogic.markerHolidayName("SUNDAY (22-11-2026)"))
        assertEquals(null, ReportLogic.markerHolidayName("not a marker"))
        // Round-trip: rebuilding from the extracted name reproduces
        // the label, so an edit that changes nothing changes nothing.
        val date = LocalDate.of(2026, 11, 22)
        for (label in listOf(
            "22-11-2026( Holiday: Sunday )",
            "22-11-2026( Holiday: Diwali )",
            "22-11-2026( Holiday: Second Saturday )",
        )) {
            assertEquals(label, ReportLogic.holidayMarkerLabel(date, ReportLogic.markerHolidayName(label)!!))
        }
    }

    // ---------- dedupe (v1.0.13) ----------

    private fun dupTask(id: String, date: String, sheetRow: Int, percent: Int = 75, notes: String = "n") =
        Entry(
            id = id, profile = Entry.PROFILE_EMPLOYEE, rowType = Entry.TYPE_TASK,
            task = "Went through company products", priority = Entry.PRIORITY_HIGH,
            status = Entry.STATUS_IN_PROGRESS, startDate = date, dueDate = date,
            percent = percent, done = false, notes = notes,
            sheetRow = sheetRow, dirty = false, updatedAt = 1L,
        )

    @Test
    fun dedupeCollapsesExactCopiesKeepingSyncedRow() {
        // The 18 Nov pile-up: ten identical copies, one kept.
        val copies = (1..10).map { dupTask("c$it", "2026-11-18", sheetRow = 5 + it) }
        val (kept, dropped) = ReportLogic.dedupeExact(copies)
        assertEquals(1, kept.size)
        assertEquals(9, dropped.size)
        assertEquals(6, kept[0].sheetRow) // lowest synced row wins
    }

    @Test
    fun dedupeNeverDropsDifferentRows() {
        val rows = listOf(
            dupTask("a", "2026-11-18", sheetRow = 6),
            dupTask("b", "2026-11-18", sheetRow = 7, percent = 100), // different %
            dupTask("c", "2026-11-18", sheetRow = 8, notes = "other"), // different notes
            dupTask("d", "2026-11-17", sheetRow = 4), // different date — kept (cross-date is a human call)
            dupTask("e", "2026-11-16", sheetRow = 3), // the original — kept
        )
        val (kept, dropped) = ReportLogic.dedupeExact(rows)
        assertEquals(5, kept.size)
        assertEquals(0, dropped.size)
    }

    @Test
    fun dedupeAllKeepsCrossDateRepeats() {
        // Stable fix (v1.0.21): identical work honestly repeated
        // on different days is legitimate daily work — the routine
        // guard collapses exact same-date copies only and never
        // deletes cross-date rows automatically.
        val rows = listOf(
            dupTask("a", "2026-11-16", sheetRow = 3),
            dupTask("b", "2026-11-17", sheetRow = 4),
            dupTask("c", "2026-11-18", sheetRow = 6),
        )
        val (kept, dropped) = ReportLogic.dedupeAll(rows)
        assertEquals(3, kept.size)
        assertEquals(0, dropped.size)
    }

    @Test
    fun dedupeAllKeepsGenuinelyDifferentEntries() {
        val rows = listOf(
            dupTask("a", "2026-11-16", sheetRow = 3),
            // Same text next day but progress moved — a real update.
            dupTask("b", "2026-11-17", sheetRow = 4, percent = 100),
            // Same text, different note — a real second entry.
            dupTask("c", "2026-11-18", sheetRow = 6, notes = "second visit"),
            // Start moved but due date stayed — offset changed.
            dupTask("d", "2026-11-17", sheetRow = 5).copy(dueDate = "2026-11-16"),
        )
        val (kept, dropped) = ReportLogic.dedupeAll(rows)
        assertEquals(4, kept.size)
        assertEquals(0, dropped.size)
    }

    // ---------- sheet conversions ----------

    @Test
    fun serialDatesConvert() {
        assertEquals(LocalDate.of(1899, 12, 31), ReportLogic.serialToDate(1.0))
        assertEquals(LocalDate.of(2023, 1, 1), ReportLogic.serialToDate(44927.0))
        assertEquals(LocalDate.of(2026, 11, 16), ReportLogic.serialToDate(46342.0))
    }

    @Test
    fun sheetDatesParseInEveryForm() {
        assertEquals(LocalDate.of(2026, 11, 16), ReportLogic.parseSheetDate("16/11/2026"))
        assertEquals(LocalDate.of(2026, 11, 16), ReportLogic.parseSheetDate(46342.0))
        assertEquals(LocalDate.of(2026, 11, 16), ReportLogic.parseSheetDate("46342"))
        assertEquals(LocalDate.of(2026, 11, 16), ReportLogic.parseSheetDate("2026-11-16"))
        assertEquals(LocalDate.of(2026, 11, 16), ReportLogic.parseSheetDate("2026-11-16T00:00:00.000Z"))
        // An IST midnight serialises to the previous UTC day — the
        // conversion must land back on the 16th, not the 15th.
        assertEquals(LocalDate.of(2026, 11, 16), ReportLogic.parseSheetDate("2026-11-15T18:30:00.000Z"))
        assertNull(ReportLogic.parseSheetDate("not a date"))
        assertNull(ReportLogic.parseSheetDate(""))
        assertNull(ReportLogic.parseSheetDate(null))
    }

    @Test
    fun percentsParseInEveryForm() {
        assertEquals(75, ReportLogic.parsePercent(0.75))
        assertEquals(75, ReportLogic.parsePercent("75%"))
        assertEquals(75, ReportLogic.parsePercent("75"))
        assertEquals(75, ReportLogic.parsePercent("0.75"))
        assertEquals(100, ReportLogic.parsePercent(1.0))
        assertEquals(50, ReportLogic.parsePercent(0.5))
        assertEquals(0, ReportLogic.parsePercent(null))
        assertEquals(0, ReportLogic.parsePercent(""))
    }

    @Test
    fun sheetCellsUseSheetFormats() {
        val task = Entry(
            id = "1", profile = Entry.PROFILE_EMPLOYEE, rowType = Entry.TYPE_TASK,
            task = "Did work", priority = Entry.PRIORITY_HIGH,
            status = Entry.STATUS_IN_PROGRESS,
            startDate = "2026-11-16", dueDate = "2026-11-17",
            percent = 75, done = false, notes = "note",
        )
        val cells = ReportLogic.sheetCells(task)
        assertEquals("Did work", cells[0])
        assertEquals("16/11/2026", cells[3])
        assertEquals("17/11/2026", cells[4])
        assertEquals(0.75, cells[5])
        assertEquals("", cells[6])
        val doneTask = task.copy(status = Entry.STATUS_COMPLETE, percent = 100, done = true)
        // Column G (DONE?) is blank BY DESIGN in his sheet — even for a
        // completed task, nothing is ever written into G.
        assertEquals("", ReportLogic.sheetCells(doneTask)[6])
        assertEquals(1.0, ReportLogic.sheetCells(doneTask)[5])
    }

    @Test
    fun markerRowsDetected() {
        assertTrue(
            ReportLogic.isMarkerRow(listOf("SUNDAY (22-11-2026)", "", "", null, "", "", "", "")),
        )
        assertFalse(
            ReportLogic.isMarkerRow(listOf("Task", "High", "Complete", "16/11/2026", "", 1.0, "Done", "")),
        )
        assertFalse(ReportLogic.isMarkerRow(listOf("", "", "", "", "", "", "", "")))
    }

    @Test
    fun statsAverageMatchesMockup() {
        // The mockup week: 75 + five 100s → average 96, 5 of 6 done.
        fun t(percent: Int, status: String) = Entry(
            id = percent.toString() + status, profile = Entry.PROFILE_EMPLOYEE,
            rowType = Entry.TYPE_TASK, task = "t", status = status, percent = percent,
            startDate = "2026-11-16",
        )
        val tasks = listOf(
            t(75, Entry.STATUS_IN_PROGRESS),
            t(100, Entry.STATUS_COMPLETE), t(100, Entry.STATUS_COMPLETE),
            t(100, Entry.STATUS_COMPLETE), t(100, Entry.STATUS_COMPLETE),
            t(100, Entry.STATUS_COMPLETE),
        )
        val s = ReportLogic.stats(tasks)
        assertEquals(6, s.total)
        assertEquals(5, s.complete)
        assertEquals(1, s.inProgress)
        assertEquals(96, s.avgPercent)
    }

    // ---------- task-details popup formats (v1.0.17) ----------

    @Test
    fun fullDisplayDateUsesFullMonthName() {
        assertEquals("21 November 2026", ReportLogic.fullDisplayDate("2026-11-21"))
        assertEquals("5 January 2027", ReportLogic.fullDisplayDate("2027-01-05"))
        assertEquals("", ReportLogic.fullDisplayDate(""))
    }

    @Test
    fun dateBadgeSubShowsWeekdayAndMonth() {
        // 21 Nov 2026 is a Saturday; 16 Nov 2026 is a Monday.
        assertEquals("SAT · NOV", ReportLogic.dateBadgeSub("2026-11-21"))
        assertEquals("MON · NOV", ReportLogic.dateBadgeSub("2026-11-16"))
        assertEquals("", ReportLogic.dateBadgeSub(""))
    }
}
