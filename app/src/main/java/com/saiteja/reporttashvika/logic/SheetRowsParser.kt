package com.saiteja.reporttashvika.logic

import com.saiteja.reporttashvika.data.Entry
import java.time.LocalDate
import java.util.UUID

/**
 * Sheet rows (title + headers + data, 8 cells each) → entries.
 * One parser for both two-way sources: the Google Sheet pull and
 * the storage live file, so both apply identical rules — marker
 * detection, date/percent parsing, column G ignored, and a pull
 * with unreadable rows reported instead of silently dropped.
 */
object SheetRowsParser {

    data class Parsed(val entries: List<Entry>, val skipped: Int)

    private val markerDateRegex = Regex("""(\d{1,2})-(\d{1,2})-(\d{4})""")

    fun parse(rows: List<List<Any?>>, profile: String, now: Long): Parsed {
        val fresh = mutableListOf<Entry>()
        var lastDate: LocalDate? = null
        var skipped = 0
        for (i in rows.indices) {
            val rowArr = rows[i]
            val cells: List<Any?> = (0..7).map { j -> rowArr.getOrNull(j) }
            if (cells.all { it == null || it.toString().isBlank() }) continue
            if (i == 0) continue // title row
            val first = cells[0]?.toString()?.trim().orEmpty()
            if (first.equals(Entry.SHEET_TITLE, ignoreCase = true)) continue
            if (Entry.HEADERS.all { h -> cells.any { (it?.toString()?.trim() ?: "").equals(h, true) } } &&
                first.equals("TASK", ignoreCase = true)
            ) {
                continue // header row
            }
            if (ReportLogic.isMarkerRow(cells)) {
                val date = markerDate(first) ?: lastDate
                if (date == null) {
                    skipped++
                    continue
                }
                fresh.add(
                    Entry(
                        id = UUID.randomUUID().toString(),
                        profile = profile,
                        rowType = Entry.TYPE_MARKER,
                        startDate = date.toString(),
                        markerLabel = first,
                        sheetRow = i + 1,
                        dirty = false,
                        updatedAt = now,
                    ),
                )
                lastDate = date
                continue
            }
            val start = ReportLogic.parseSheetDate(cells[3])
            if (start == null) {
                skipped++
                continue
            }
            val priority = Entry.PRIORITIES.firstOrNull {
                it.equals(cells[1]?.toString()?.trim(), ignoreCase = true)
            } ?: Entry.PRIORITY_NORMAL
            val statusRaw = Entry.STATUSES.firstOrNull {
                it.equals(cells[2]?.toString()?.trim(), ignoreCase = true)
            } ?: Entry.STATUS_NOT_STARTED
            val percent = ReportLogic.parsePercent(cells[5])
            // Column G stays completely empty by rule, so it is
            // ignored here too: Done comes only from Complete/100%.
            val norm = ReportLogic.normalize(statusRaw, percent, false)
            fresh.add(
                Entry(
                    id = UUID.randomUUID().toString(),
                    profile = profile,
                    rowType = Entry.TYPE_TASK,
                    task = first,
                    priority = priority,
                    status = norm.status,
                    startDate = start.toString(),
                    dueDate = ReportLogic.parseSheetDate(cells[4])?.toString(),
                    percent = norm.percent,
                    done = norm.done,
                    notes = cells[7]?.toString() ?: "",
                    sheetRow = i + 1,
                    dirty = false,
                    updatedAt = now,
                ),
            )
            lastDate = start
        }
        return Parsed(fresh, skipped)
    }

    /** Marker labels carry their date as dd-MM-yyyy somewhere in the text. */
    private fun markerDate(label: String): LocalDate? {
        val m = markerDateRegex.find(label) ?: return null
        return try {
            LocalDate.of(
                m.groupValues[3].toInt(),
                m.groupValues[2].toInt(),
                m.groupValues[1].toInt(),
            )
        } catch (_: Exception) {
            null
        }
    }
}
