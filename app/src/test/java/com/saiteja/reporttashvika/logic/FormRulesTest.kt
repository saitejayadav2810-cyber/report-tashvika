package com.saiteja.reporttashvika.logic

import com.saiteja.reporttashvika.data.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Add/Edit coupling rules (v1.0.1 bug fix): reaching Complete / 100%
 * must never stick — every later tap still applies. The transitions
 * run only in click handlers, so these tests simulate tap sequences.
 */
class FormRulesTest {

    private fun state(status: String, percent: Int, done: Boolean) =
        ReportLogic.FormState(status, percent, done)

    @Test
    fun set100ThenSet50Responds() {
        var s = state(Entry.STATUS_NOT_STARTED, 0, false)
        s = ReportLogic.onPercentPicked(s, 100)
        assertEquals(Entry.STATUS_COMPLETE, s.status)
        assertEquals(100, s.percent)
        assertTrue(s.done)

        // The stuck bug: this tap used to be swallowed.
        s = ReportLogic.onPercentPicked(s, 50)
        assertEquals(50, s.percent)
        assertEquals(Entry.STATUS_IN_PROGRESS, s.status)
        assertFalse(s.done)

        // And the controls still respond after that.
        s = ReportLogic.onPercentPicked(s, 25)
        assertEquals(25, s.percent)
        assertEquals(Entry.STATUS_IN_PROGRESS, s.status)
        assertFalse(s.done)
    }

    @Test
    fun completeThenDoneOffResponds() {
        var s = state(Entry.STATUS_NOT_STARTED, 0, false)
        s = ReportLogic.onStatusPicked(s, Entry.STATUS_COMPLETE)
        assertEquals(Entry.STATUS_COMPLETE, s.status)
        assertEquals(100, s.percent)
        assertTrue(s.done)

        s = ReportLogic.onDoneToggled(s, false)
        assertEquals(Entry.STATUS_IN_PROGRESS, s.status)
        assertEquals(75, s.percent)
        assertFalse(s.done)

        // Switch still toggles back on afterwards.
        s = ReportLogic.onDoneToggled(s, true)
        assertEquals(Entry.STATUS_COMPLETE, s.status)
        assertEquals(100, s.percent)
        assertTrue(s.done)
    }

    @Test
    fun statusAwayFromCompleteStepsPercentBack() {
        var s = state(Entry.STATUS_COMPLETE, 100, true)
        s = ReportLogic.onStatusPicked(s, Entry.STATUS_DEFERRED)
        assertEquals(Entry.STATUS_DEFERRED, s.status)
        assertEquals(75, s.percent)
        assertFalse(s.done)
    }

    @Test
    fun percentBelow100KeepsNonCompleteStatus() {
        var s = state(Entry.STATUS_DEFERRED, 100, true)
        s = ReportLogic.onPercentPicked(s, 75)
        assertEquals(Entry.STATUS_DEFERRED, s.status)
        assertEquals(75, s.percent)
        assertFalse(s.done)
    }
}
