package com.saiteja.reporttashvika.data

/**
 * One row of the weekly-report sheet. A row is either a task (columns
 * A–H filled) or a day_marker (one merged coloured row, e.g. a Sunday
 * or a holiday). Mirrors guide section 4.
 */
data class Entry(
    val id: String,
    val profile: String,
    val rowType: String, // TYPE_TASK | TYPE_MARKER
    val task: String = "",
    val priority: String = PRIORITY_NORMAL,
    val status: String = STATUS_NOT_STARTED,
    val startDate: String = "", // ISO yyyy-MM-dd (for markers: the marker's date)
    val dueDate: String? = null, // ISO yyyy-MM-dd
    val percent: Int = 0, // 0 / 25 / 50 / 75 / 100
    val done: Boolean = false,
    val notes: String = "",
    val markerLabel: String = "", // full merged-row text, markers only
    val sheetRow: Int = 0, // 1-based row in the Sheet, 0 = never pushed
    val dirty: Boolean = true,
    val updatedAt: Long = 0L,
) {
    val isTask: Boolean get() = rowType == TYPE_TASK
    val isMarker: Boolean get() = rowType == TYPE_MARKER

    companion object {
        const val TYPE_TASK = "task"
        const val TYPE_MARKER = "day_marker"

        // v1.0.1: single profile only — the Internship profile was removed.
        const val PROFILE_EMPLOYEE = "Employee"

        const val PRIORITY_LOW = "Low"
        const val PRIORITY_NORMAL = "Normal"
        const val PRIORITY_HIGH = "High"
        val PRIORITIES = listOf(PRIORITY_LOW, PRIORITY_NORMAL, PRIORITY_HIGH)

        const val STATUS_NOT_STARTED = "Not Started"
        const val STATUS_IN_PROGRESS = "In Progress"
        const val STATUS_DEFERRED = "Deferred"
        const val STATUS_COMPLETE = "Complete"
        val STATUSES = listOf(STATUS_NOT_STARTED, STATUS_IN_PROGRESS, STATUS_DEFERRED, STATUS_COMPLETE)

        val PERCENTS = listOf(0, 25, 50, 75, 100)

        const val SHEET_TITLE = "To-do List"
        // Column G is COMPLETELY empty — header included — since
        // 22 Nov 2026, on the user's explicit instruction ("remove
        // done text from g column"). It stays in the layout only
        // for alignment with his template.
        val HEADERS = listOf("TASK", "PRIORITY", "STATUS", "START DATE", "DUE DATE", "% COMPLETE", "", "NOTES")
    }
}
