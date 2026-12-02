package com.saiteja.reporttashvika.logic

import com.saiteja.reporttashvika.data.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pull-merge dedupe (v1.0.1 change 4): the first sync must link the
 * live Sheet's rows to the seeded local rows — same dates, his
 * original sheet wording vs the seed's corrected wording — and end
 * with 6 tasks + the Sunday marker, never duplicates.
 */
class SyncMergeTest {

    private fun task(id: String, date: String, text: String, sheetRow: Int = 0, dirty: Boolean = false) =
        Entry(
            id = id, profile = Entry.PROFILE_EMPLOYEE, rowType = Entry.TYPE_TASK,
            task = text, priority = Entry.PRIORITY_NORMAL, status = Entry.STATUS_COMPLETE,
            startDate = date, dueDate = date, percent = 100, done = true,
            sheetRow = sheetRow, dirty = dirty, updatedAt = 1L,
        )

    private fun marker(
        id: String,
        date: String,
        label: String,
        sheetRow: Int = 0,
        dirty: Boolean = false,
    ) =
        Entry(
            id = id, profile = Entry.PROFILE_EMPLOYEE, rowType = Entry.TYPE_MARKER,
            startDate = date, markerLabel = label, sheetRow = sheetRow,
            dirty = dirty, updatedAt = 1L,
        )

    /** The seeded week (corrected wording). */
    private fun seedWeek(): List<Entry> = listOf(
        task("s1", "2026-11-16", "Went through company products and understood the complete product line."),
        task("s2", "2026-11-17", "Video call with Sadhvi Ma'am regarding induction training and company overview."),
        task("s3", "2026-11-18", "Downloaded product pictures from the company website for use in e-commerce listings."),
        task("s4", "2026-11-19", "Organised the downloaded product images product-wise in separate folders for e-commerce listing."),
        task("s5", "2026-11-20", "Collected information about the current active production order from NutriHub and prepared a clear dispatch status report."),
        task("s6", "2026-11-21", "Followed up on the pending cookies production status."),
        marker("s7", "2026-11-22", "SUNDAY (22-11-2026)"),
    )

    /** The live Sheet's rows (his original wording, same dates). */
    private fun sheetWeek(): List<Entry> = listOf(
        task("r1", "2026-11-16", "Went through the Company Products and Understand the Company product line.", sheetRow = 3),
        task("r2", "2026-11-17", "Video call is with sadhvi maa'm regarding induction training and company over view.", sheetRow = 4),
        task("r3", "2026-11-18", "Downloaded produc picturs from the company website for e-commerce listing.", sheetRow = 5),
        task("r4", "2026-11-19", "Organised the downloaded product images product wise in separate folder for ecommerce listing.", sheetRow = 6),
        task("r5", "2026-11-20", "Collected update regarding the current active production order from Nutrihub and prepared a clear status report.", sheetRow = 7),
        task("r6", "2026-11-21", "Followed up on pending cookies production status and co ordinated with hr regarding train ticket.", sheetRow = 8),
        marker("r7", "2026-11-22", "SUNDAY (22-11-2026)", sheetRow = 9),
    )

    @Test
    fun firstSyncLinksSeedToSheetWithoutDuplicates() {
        val result = ReportLogic.mergePulled(seedWeek(), sheetWeek())
        assertEquals(7, result.linked)
        assertEquals(0, result.added)
        assertEquals(7, result.entries.size)
        assertEquals(6, result.entries.count { it.isTask })
        assertEquals(1, result.entries.count { it.isMarker })
        // Local ids survive (linked, not replaced).
        assertEquals(seedWeek().map { it.id }.toSet(), result.entries.map { it.id }.toSet())
        // Linked rows learn their sheet row.
        assertEquals(3, result.entries.first { it.id == "s1" }.sheetRow)
        assertEquals(9, result.entries.first { it.id == "s7" }.sheetRow)
    }

    @Test
    fun wordingDifferenceStaysDirtySoItPushesUpLater() {
        val result = ReportLogic.mergePulled(seedWeek(), sheetWeek())
        // Seed text != sheet text, so the linked task stays dirty.
        assertTrue(result.entries.first { it.id == "s1" }.dirty)
        // The marker text is identical, so it stays clean.
        assertFalse(result.entries.first { it.id == "s7" }.dirty)
    }

    @Test
    fun unmatchedRemoteRowIsAddedAndUnmatchedLocalRowIsKept() {
        val local = seedWeek() + task("s8", "2026-11-23", "Local only task.")
        val remote = sheetWeek() + task("r8", "2026-11-24", "Sheet only task.", sheetRow = 10)
        val result = ReportLogic.mergePulled(local, remote)
        assertEquals(7, result.linked)
        assertEquals(1, result.added)
        assertEquals(9, result.entries.size)
        assertTrue(result.entries.any { it.id == "s8" })
        assertTrue(result.entries.any { it.id == "r8" })
    }

    @Test
    fun emptyRemoteChangesNothing() {
        val local = seedWeek()
        val result = ReportLogic.mergePulled(local, emptyList())
        assertEquals(0, result.linked)
        assertEquals(0, result.added)
        assertEquals(local.map { it.id }.toSet(), result.entries.map { it.id }.toSet())
    }

    // ---- Two-way merge (v1.0.9) ----

    @Test
    fun twoWaySheetEditUpdatesCleanLocalRow() {
        val local = listOf(task("a", "2026-11-16", "Old text.", sheetRow = 3))
        val remote = listOf(task("x", "2026-11-16", "Edited in the sheet.", sheetRow = 3))
        val result = ReportLogic.mergeTwoWay(local, remote)
        assertEquals(1, result.linked)
        assertEquals(0, result.added)
        assertEquals(0, result.removed)
        val row = result.entries.single()
        assertEquals("a", row.id)
        assertEquals("Edited in the sheet.", row.task)
        assertFalse(row.dirty)
    }

    @Test
    fun twoWayDirtyRowDoesNotAbsorbDifferentSheetAddition() {
        // Stable fix (v1.0.21): same date, different work — the
        // dirty phone row and the Sheet-side addition both survive;
        // a lone same-date candidate never links on date alone.
        val local = listOf(task("a", "2026-11-16", "Phone new work.", sheetRow = 3, dirty = true))
        val remote = listOf(task("x", "2026-11-16", "Sheet added work.", sheetRow = 4))
        val result = ReportLogic.mergeTwoWay(local, remote)
        assertEquals(0, result.linked)
        assertEquals(1, result.added)
        assertEquals(0, result.removed)
        assertEquals(2, result.entries.size)
        assertTrue(result.entries.first { it.id == "a" }.dirty)
    }

    @Test
    fun twoWayDirtyLocalRowWinsOverSheetEdit() {
        val local = listOf(task("a", "2026-11-16", "Phone edit, not synced.", sheetRow = 3, dirty = true))
        val remote = listOf(task("x", "2026-11-16", "Sheet edit.", sheetRow = 3))
        val result = ReportLogic.mergeTwoWay(local, remote)
        val row = result.entries.single()
        assertEquals("Phone edit, not synced.", row.task)
        assertTrue(row.dirty)
        assertEquals(3, row.sheetRow)
    }

    @Test
    fun twoWaySheetDeletionRemovesCleanSyncedRow() {
        val local = listOf(
            task("a", "2026-11-16", "Kept.", sheetRow = 3),
            task("b", "2026-11-17", "Deleted in the sheet.", sheetRow = 4),
        )
        val remote = listOf(task("x", "2026-11-16", "Kept.", sheetRow = 3))
        val result = ReportLogic.mergeTwoWay(local, remote)
        assertEquals(1, result.removed)
        assertEquals(listOf("a"), result.entries.map { it.id })
    }

    @Test
    fun twoWayDirtyRowAbsentFromSheetSurvives() {
        val local = listOf(task("a", "2026-11-16", "Not yet pushed.", sheetRow = 3, dirty = true))
        val result = ReportLogic.mergeTwoWay(local, emptyList())
        assertEquals(0, result.removed)
        assertEquals(1, result.entries.size)
    }

    @Test
    fun twoWayNeverPushedRowAbsentFromSheetSurvives() {
        val local = listOf(task("a", "2026-11-16", "Local only.", sheetRow = 0))
        val result = ReportLogic.mergeTwoWay(local, emptyList())
        assertEquals(0, result.removed)
        assertEquals(1, result.entries.size)
    }

    @Test
    fun twoWaySheetAdditionFlowsIn() {
        val local = listOf(task("a", "2026-11-16", "Kept.", sheetRow = 3))
        val remote = listOf(
            task("x", "2026-11-16", "Kept.", sheetRow = 3),
            task("y", "2026-11-23", "Added in the sheet.", sheetRow = 4),
        )
        val result = ReportLogic.mergeTwoWay(local, remote)
        assertEquals(1, result.added)
        assertEquals(2, result.entries.size)
        assertTrue(result.entries.any { it.task == "Added in the sheet." })
    }

    @Test
    fun twoWayDirtyMarkerDateMoveDoesNotResurrectOldSheetMarker() {
        val local = listOf(
            marker(
                "a", "2026-11-29", "29-11-2026( Special: Travel to Delhi )",
                sheetRow = 9, dirty = true,
            ),
        )
        val remote = listOf(
            marker("x", "2026-11-28", "28-11-2026( Holiday: Sunday )", sheetRow = 9),
        )
        val result = ReportLogic.mergeTwoWay(local, remote)
        assertEquals(1, result.linked)
        assertEquals(0, result.added)
        assertEquals(0, result.removed)
        val row = result.entries.single()
        assertEquals("a", row.id)
        assertEquals("2026-11-29", row.startDate)
        assertEquals("29-11-2026( Travel to Delhi )", row.markerLabel)
        assertTrue(row.dirty)
    }

    @Test
    fun twoWayLegacySpecialLabelNormalizesAndPushes() {
        val local = listOf(
            marker(
                "a", "2026-11-28", "28-11-2026( Special: Travel to Delhi )",
                sheetRow = 15, dirty = false,
            ),
        )
        val remote = listOf(
            marker(
                "x", "2026-11-28", "28-11-2026( Special: Travel to Delhi )",
                sheetRow = 15,
            ),
        )
        val result = ReportLogic.mergeTwoWay(local, remote)
        val row = result.entries.single()
        assertEquals("28-11-2026( Travel to Delhi )", row.markerLabel)
        assertTrue(row.dirty)
        assertEquals(15, row.sheetRow)
    }

    @Test
    fun twoWayDirtyTaskDateMoveDoesNotResurrectOldSheetTask() {
        val local = listOf(task("a", "2026-11-17", "Moved on the phone.", sheetRow = 3, dirty = true))
        val remote = listOf(task("x", "2026-11-16", "Old sheet date.", sheetRow = 3))
        val result = ReportLogic.mergeTwoWay(local, remote)
        assertEquals(1, result.linked)
        assertEquals(0, result.added)
        assertEquals(0, result.removed)
        val row = result.entries.single()
        assertEquals("a", row.id)
        assertEquals("2026-11-17", row.startDate)
        assertTrue(row.dirty)
    }

    @Test
    fun exactTextMatchPreferredAmongSameDayCandidates() {
        val local = listOf(
            task("a", "2026-11-16", "Prepare the weekly report draft."),
            task("b", "2026-11-16", "Call the vendor about pricing."),
        )
        val remote = listOf(
            task("x", "2026-11-16", "Call the vendor about pricing.", sheetRow = 3),
        )
        val result = ReportLogic.mergePulled(local, remote)
        assertEquals(1, result.linked)
        assertEquals(0, result.added)
        assertEquals(3, result.entries.first { it.id == "b" }.sheetRow)
        assertEquals(0, result.entries.first { it.id == "a" }.sheetRow)
    }
}
