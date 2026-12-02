package com.saiteja.reporttashvika.logic

import com.saiteja.reporttashvika.data.Entry
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pure rules for ReportBuddy (guide section 4). No Android imports, so
 * every function here is covered by plain JVM unit tests.
 */
object ReportLogic {

    private val displayFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")
    private val sheetFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("d/M/yyyy")
    private val markerDateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd-MM-yyyy")

    // ---------- business rules ----------

    /** The (status, percent, done) triple after the guide's rules are applied. */
    data class Normalized(val status: String, val percent: Int, val done: Boolean)

    /**
     * Rule 1: Complete ⇒ 100% and Done on.
     * Rule 2: 100% ⇒ Complete (and Done on). Done on ⇒ Complete + 100%.
     * Anything else ⇒ Done off.
     */
    fun normalize(status: String, percent: Int, done: Boolean): Normalized {
        val snapped = snapPercent(percent)
        return when {
            status == Entry.STATUS_COMPLETE || snapped == 100 || done ->
                Normalized(Entry.STATUS_COMPLETE, 100, true)
            else -> Normalized(status, snapped, false)
        }
    }

    /** Percent only ever takes the five snap values. */
    fun snapPercent(percent: Int): Int =
        Entry.PERCENTS.minByOrNull { kotlin.math.abs(it - percent) } ?: 0

    /** Rule 3: due date may be empty, but never before the start date. */
    fun datesValid(start: LocalDate, due: LocalDate?): Boolean =
        due == null || !due.isBefore(start)

    // ---------- Add/Edit form transitions ----------
    // Applied ONLY inside click handlers, never during composition,
    // and no control is ever disabled — so after reaching Complete /
    // 100% every control still responds to the next tap (v1.0.1 bug
    // fix: the old save-style normalize() ran on every tap and forced
    // Complete/100/Done back on, swallowing the tap).

    data class FormState(val status: String, val percent: Int, val done: Boolean)

    /** % chip tap always applies. 100 ⇒ Complete + Done on, at that moment only. */
    fun onPercentPicked(state: FormState, picked: Int): FormState {
        val p = snapPercent(picked)
        return if (p == 100) {
            FormState(Entry.STATUS_COMPLETE, 100, true)
        } else {
            FormState(
                status = if (state.status == Entry.STATUS_COMPLETE) Entry.STATUS_IN_PROGRESS else state.status,
                percent = p,
                done = false,
            )
        }
    }

    /** Done switch toggles freely; off ⇒ In Progress, and 100% steps back to 75%. */
    fun onDoneToggled(state: FormState, on: Boolean): FormState =
        if (on) {
            FormState(Entry.STATUS_COMPLETE, 100, true)
        } else {
            FormState(
                status = Entry.STATUS_IN_PROGRESS,
                percent = if (state.percent == 100) 75 else state.percent,
                done = false,
            )
        }

    /** Status change: to Complete ⇒ 100% + Done on; away ⇒ Done off, 100% → 75%. */
    fun onStatusPicked(state: FormState, picked: String): FormState =
        if (picked == Entry.STATUS_COMPLETE) {
            FormState(Entry.STATUS_COMPLETE, 100, true)
        } else {
            FormState(
                status = picked,
                percent = if (state.percent == 100) 75 else state.percent,
                done = false,
            )
        }

    // ---------- weeks ----------

    /** Weeks run Monday–Sunday (guide section 1). */
    fun mondayOf(date: LocalDate): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun sundayOfWeek(date: LocalDate): LocalDate = mondayOf(date).plusDays(6)

    fun weekDates(monday: LocalDate): List<LocalDate> = (0L..6L).map { monday.plusDays(it) }

    /** "16 – 22 Nov 2026" inside one month, "30 Nov – 6 Dec 2026" across months. */
    fun weekLabel(monday: LocalDate): String {
        val sunday = monday.plusDays(6)
        val full = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)
        return when {
            // Cross-year: full date on both sides.
            monday.year != sunday.year ->
                "${monday.format(full)} – ${sunday.format(full)}"
            // Cross-month (v1.0.7, on the user's instruction): BOTH
            // months named in full, so a week spanning two months
            // can never be misread — "30 November – 6 December 2026",
            // never a bare "30 – 6 December".
            monday.month != sunday.month ->
                "${monday.format(DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH))} – ${sunday.format(full)}"
            else ->
                "${monday.dayOfMonth} – ${sunday.format(full)}"
        }
    }

    /**
     * Full-word week range for the weekly-report mail (v1.0.5, the
     * mail text the user approved, embedded in the app): same month
     * "16 to 22 November 2026", cross-month "27 October to
     * 2 November 2026", cross-year "29 December 2025 to
     * 4 January 2026". Computed from the week's Monday every time,
     * so the mail always carries the correct days and dates.
     */
    fun mailWeekRange(monday: LocalDate): String {
        val sunday = monday.plusDays(6)
        val full = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)
        return when {
            monday.year != sunday.year ->
                "${monday.format(full)} to ${sunday.format(full)}"
            monday.month != sunday.month ->
                "${monday.format(DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH))} to ${sunday.format(full)}"
            else ->
                "${monday.dayOfMonth} to ${sunday.format(full)}"
        }
    }

    fun isSunday(date: LocalDate): Boolean = date.dayOfWeek == DayOfWeek.SUNDAY

    // ---------- marker rows ----------

    /** Automatic Sunday separator text, e.g. "SUNDAY (22-11-2026)". */
    fun sundayMarkerLabel(sunday: LocalDate): String =
        "SUNDAY (${sunday.format(markerDateFmt)})"

    /**
     * Holiday separator text in the sheet's own style:
     * "28-05-2026( Holiday: Bakrid )". Holidays always carry the
     * Holiday: prefix (v1.0.20), because Special days now carry
     * only the user's matter in brackets; the prefix is what keeps
     * the two marker kinds distinct after a Sheet pull.
     */
    fun holidayMarkerLabel(date: LocalDate, name: String): String {
        val clean = name.trim()
        if (clean.isEmpty()) return date.format(markerDateFmt)
        val labelled = if (clean.startsWith("Holiday:", ignoreCase = true)) {
            clean
        } else {
            "Holiday: $clean"
        }
        return "${date.format(markerDateFmt)}( $labelled )"
    }

    /**
     * Special-day separator text (v1.0.20): the date first, then
     * only the user's matter in brackets, e.g.
     * "28-11-2026( Travel to Delhi )". No "Special:" word is
     * written, on the user's instruction; a dated bracket label
     * without the Holiday: prefix is a Special day.
     */
    fun specialMarkerLabel(date: LocalDate, note: String): String {
        val clean = note.trim()
        if (clean.isEmpty()) return date.format(markerDateFmt)
        return "${date.format(markerDateFmt)}( $clean )"
    }

    /** The bracketed text inside a dated marker label, if it has one. */
    private fun markerInner(label: String): String? {
        val m = Regex("""^\d{1,2}-\d{1,2}-\d{4}\s*\(\s*(.+?)\s*\)$""")
            .matchEntire(label.trim()) ?: return null
        return m.groupValues[1].trim().ifBlank { null }
    }

    /** The editable note inside a Special marker, or null if it is not one. */
    fun markerSpecialNote(label: String): String? {
        val inner = markerInner(label) ?: return null
        if (inner.startsWith("Holiday:", ignoreCase = true)) return null
        if (inner.equals("Second Saturday", ignoreCase = true)) return null
        // v1.0.19 wrote a "Special:" prefix; v1.0.20 writes only
        // the matter. Both forms read back as the same note.
        val note = if (inner.startsWith("Special:", ignoreCase = true)) {
            inner.substringAfter(':').trim()
        } else {
            inner
        }
        return note.ifBlank { null }
    }

    /** True when a marker label is a Special day rather than a holiday/Sunday. */
    fun isSpecialMarker(label: String): Boolean = markerSpecialNote(label) != null

    /** True when an entry is a Special day marker. */
    fun isSpecialMarker(entry: Entry): Boolean =
        entry.isMarker && isSpecialMarker(entry.markerLabel)

    /** True when a marker label is an automatic Sunday separator. */
    fun isSundayMarker(label: String): Boolean =
        label.trim().startsWith("SUNDAY (", ignoreCase = true)

    /**
     * Rewrite Special marker labels to the current form (v1.0.20:
     * matter only, no "Special:" prefix). A changed label is
     * marked dirty so the next push rewrites the Sheet row with
     * the new text and the light-orange fill.
     */
    fun normalizeSpecialMarkers(entries: List<Entry>): List<Entry> =
        entries.map { e ->
            if (!e.isMarker) {
                e
            } else {
                val note = markerSpecialNote(e.markerLabel)
                val date = runCatching { LocalDate.parse(e.startDate) }.getOrNull()
                if (note == null || date == null) {
                    e
                } else {
                    val normalized = specialMarkerLabel(date, note)
                    if (normalized == e.markerLabel) e else e.copy(markerLabel = normalized, dirty = true)
                }
            }
        }

    /**
     * Inverse of [holidayMarkerLabel] for the edit form (v1.0.12):
     * the editable name inside a holiday marker's text —
     * "22-11-2026( Holiday: Sunday )" gives "Sunday". Since
     * v1.0.20 a dated bracket label without the Holiday: prefix
     * is a Special day, so only Holiday:-prefixed labels (and the
     * legacy "Second Saturday" label) count as holidays here.
     * Returns null for anything else (e.g. a SUNDAY marker or a
     * Special marker), so the form starts with an empty holiday
     * name.
     */
    fun markerHolidayName(label: String): String? {
        val inner = markerInner(label) ?: return null
        if (inner.equals("Second Saturday", ignoreCase = true)) return inner
        if (!inner.startsWith("Holiday:", ignoreCase = true)) return null
        return inner.substringAfter(':').trim().ifBlank { null }
    }

    // ---------- sheet formats ----------

    /** App date → sheet cell text, e.g. 2026-11-16 → "16/11/2026". */
    fun sheetDate(iso: String): String {
        if (iso.isBlank()) return ""
        return try {
            LocalDate.parse(iso).format(sheetFmt)
        } catch (_: Exception) {
            ""
        }
    }

    /** ISO date → display text, e.g. "16 Nov 2026". */
    fun displayDate(iso: String): String {
        if (iso.isBlank()) return ""
        return try {
            LocalDate.parse(iso).format(displayFmt)
        } catch (_: Exception) {
            iso
        }
    }

    private val fullDisplayFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy")

    /** ISO date → full display text, e.g. "21 November 2026" (task-details hero, v1.0.17). */
    fun fullDisplayDate(iso: String): String {
        if (iso.isBlank()) return ""
        return try {
            LocalDate.parse(iso).format(fullDisplayFmt)
        } catch (_: Exception) {
            iso
        }
    }

    /** ISO date → the task-details date-badge sub-line, e.g. "SAT · NOV" (v1.0.17). */
    fun dateBadgeSub(iso: String): String {
        if (iso.isBlank()) return ""
        return try {
            val d = LocalDate.parse(iso)
            val wd = d.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH)
            val mo = d.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH)
            (wd + " · " + mo).uppercase(Locale.ENGLISH)
        } catch (_: Exception) {
            ""
        }
    }

    /** 75 → 0.75 (the Sheet stores percent as a decimal). */
    fun percentDecimal(percent: Int): Double = percent / 100.0

    /**
     * A % COMPLETE cell coming back from the Sheet: may be a decimal
     * (0.75), a plain number (75), or text ("75%", "0.75"). Always
     * returns one of the five snap values.
     */
    fun parsePercent(raw: Any?): Int {
        if (raw == null) return 0
        val value: Double = when (raw) {
            is Number -> raw.toDouble()
            else -> {
                val s = raw.toString().trim().removeSuffix("%").trim()
                s.toDoubleOrNull() ?: return 0
            }
        }
        val pct = if (value <= 1.0) value * 100 else value
        return snapPercent(pct.roundToInt())
    }

    /**
     * A date cell coming back from the Sheet. Handles:
     *  - spreadsheet serial numbers (days since 30 Dec 1899), as Number or numeric text
     *  - "d/M/yyyy" text (what this app writes)
     *  - ISO "yyyy-MM-dd" and ISO datetimes (Apps Script serialises Date cells to ISO)
     * Returns null when nothing parses.
     */
    fun parseSheetDate(raw: Any?): LocalDate? {
        if (raw == null) return null
        if (raw is Number) return serialToDate(raw.toDouble())
        val s = raw.toString().trim()
        if (s.isEmpty()) return null
        // Pure number text = serial.
        s.toDoubleOrNull()?.let { return serialToDate(it) }
        // ISO date or datetime.
        if (s.length >= 10 && s[4] == '-' && s[7] == '-') {
            if (s.contains('T')) {
                // A datetime is an instant. The Sheet's dates are IST
                // midnights, which serialise to the previous UTC day —
                // taking the raw date part lands one day early. Convert
                // to Asia/Kolkata first.
                try {
                    return java.time.Instant.parse(s)
                        .atZone(java.time.ZoneId.of("Asia/Kolkata"))
                        .toLocalDate()
                } catch (_: Exception) {
                    try {
                        return java.time.OffsetDateTime.parse(s)
                            .atZoneSameInstant(java.time.ZoneId.of("Asia/Kolkata"))
                            .toLocalDate()
                    } catch (_: Exception) {
                        // fall through
                    }
                }
            }
            try {
                return LocalDate.parse(s.substring(0, 10))
            } catch (_: Exception) {
                // fall through
            }
        }
        // d/M/yyyy (also dd/MM/yyyy).
        val parts = s.split('/')
        if (parts.size == 3) {
            val d = parts[0].trim().toIntOrNull()
            val m = parts[1].trim().toIntOrNull()
            val y = parts[2].trim().toIntOrNull()
            if (d != null && m != null && y != null) {
                return try {
                    LocalDate.of(y, m, d)
                } catch (_: Exception) {
                    null
                }
            }
        }
        return null
    }

    /** Spreadsheet serial → date. Serial 1 = 31 Dec 1899; epoch base 30 Dec 1899. */
    fun serialToDate(serial: Double): LocalDate =
        LocalDate.of(1899, 12, 30).plusDays(serial.toLong())

    // ---------- sheet row classification / building ----------

    /** A pulled row is a day marker when only column A carries text. */
    fun isMarkerRow(cells: List<Any?>): Boolean {
        val a = cells.getOrNull(0)?.toString()?.trim().orEmpty()
        if (a.isEmpty()) return false
        return (1..7).all { cells.getOrNull(it)?.toString()?.trim().isNullOrEmpty() }
    }

    /**
     * One entry → the 8 sheet cells (dates as d/M/yyyy text, percent
     * as decimal). Column G (DONE?) is ALWAYS blank — in his sheet G
     * is kept empty for alignment, and nothing must ever be written
     * into it. The Done state lives only in STATUS (Complete), the
     * % (100) and the app's own Done switch.
     */
    fun sheetCells(e: Entry): List<Any> {
        if (e.isMarker) {
            return listOf(e.markerLabel, "", "", "", "", "", "", "")
        }
        return listOf(
            e.task,
            e.priority,
            e.status,
            sheetDate(e.startDate),
            e.dueDate?.let { sheetDate(it) } ?: "",
            percentDecimal(e.percent),
            "",
            e.notes,
        )
    }

    /** Sheet order: by start date, tasks before a same-day marker, then creation order. */
    fun sheetOrder(entries: List<Entry>): List<Entry> =
        entries.sortedWith(compareBy({ it.startDate }, { if (it.isMarker) 1 else 0 }, { it.updatedAt }))

    // ---------- pull merge (first-launch sync safety) ----------

    /** Text comparison key: lowercase, punctuation stripped, spaces collapsed. */
    fun textKey(s: String): String =
        s.lowercase().map { if (it.isLetterOrDigit()) it else ' ' }
            .joinToString("").split(Regex("\\s+")).filter { it.isNotEmpty() }
            .joinToString(" ")

    /** Jaccard similarity of the word sets of two texts, 0.0–1.0. */
    fun textOverlap(a: String, b: String): Double {
        val wa = textKey(a).split(' ').filter { it.isNotEmpty() }.toSet()
        val wb = textKey(b).split(' ').filter { it.isNotEmpty() }.toSet()
        if (wa.isEmpty() || wb.isEmpty()) return 0.0
        return wa.intersect(wb).size.toDouble() / wa.union(wb).size.toDouble()
    }

    data class MergeResult(val entries: List<Entry>, val linked: Int, val added: Int, val removed: Int = 0)

    /**
     * Merge rows pulled from the Sheet into the local rows without
     * duplicating or wiping anything. A remote row links to a local
     * row when row type and start date agree and the text matches —
     * exactly, or (when it is the only candidate that day, or the
     * word overlap is strong) approximately: his sheet rows carry his
     * original wording while the app seed carries the corrected
     * wording of the same tasks. Linked rows keep the local content
     * (the phone is the source of truth) and gain the remote sheet
     * row; if the content differs they stay dirty so the difference
     * pushes up on the next push. Remote rows with no local match are
     * added; local rows with no remote match are kept untouched.
     */
    fun mergePulled(local: List<Entry>, remote: List<Entry>): MergeResult {
        val unmatched = local.toMutableList()
        val merged = mutableListOf<Entry>()
        var linked = 0
        var added = 0
        for (r in remote) {
            val match = findMatch(r, unmatched)
            if (match == null) {
                merged.add(r)
                added++
            } else {
                unmatched.remove(match)
                merged.add(
                    match.copy(
                        sheetRow = r.sheetRow,
                        dirty = match.dirty || contentDiffers(match, r),
                    ),
                )
                linked++
            }
        }
        merged.addAll(unmatched)
        return MergeResult(sheetOrder(normalizeSpecialMarkers(merged)), linked, added)
    }

    /** The local row a pulled Sheet row belongs to, if any. */
    private fun findMatch(r: Entry, unmatched: List<Entry>): Entry? {
        val candidates = unmatched.filter {
            it.rowType == r.rowType && it.startDate == r.startDate
        }
        // Stable fix (v1.0.21): a lone same-date candidate no
        // longer links on date alone — a dirty phone row must
        // never absorb a different Sheet-side addition. Text must
        // match exactly or overlap strongly. A CLEAN row carrying
        // this Sheet row number is the same Sheet row edited in
        // the Sheet, so it still links by sheet row.
        val byDateAndText = when {
            candidates.isEmpty() -> null
            else -> candidates.firstOrNull { textKey(it.matchText()) == textKey(r.matchText()) }
                ?: candidates.maxByOrNull { textOverlap(it.matchText(), r.matchText()) }
                    ?.takeIf { textOverlap(it.matchText(), r.matchText()) >= 0.3 }
        }
        if (byDateAndText != null) return byDateAndText
        val bySheetRowClean = candidates.firstOrNull {
            !it.dirty && it.sheetRow > 0 && it.sheetRow == r.sheetRow
        }
        if (bySheetRowClean != null) return bySheetRowClean

        // Date/text-move fallback (v1.0.19 bug fix): if the phone
        // moved a synced row to another date (or rewrote its text)
        // before syncing, date+text matching misses it and the old
        // Sheet row would be re-added beside the moved row. A dirty
        // local row still carrying this Sheet row number is that
        // same row, so link it and let the phone's edit win.
        return unmatched.firstOrNull {
            it.rowType == r.rowType && it.dirty && it.sheetRow > 0 && it.sheetRow == r.sheetRow
        }
    }

    /**
     * Two-way merge (v1.0.9, on the user's instruction — "if I add
     * any day in sheet it should update in app also"). Same matching
     * as [mergePulled], different conflict rules:
     * - a matched CLEAN local row takes the Sheet's content, so
     *   edits typed in the Sheet flow into the app;
     * - a matched DIRTY local row keeps the phone's content (it has
     *   unsynced work) and pushes after the merge;
     * - an unmatched Sheet row is added (Sheet-side additions);
     * - an unmatched local row that was synced before (sheetRow > 0)
     *   and is clean was deleted in the Sheet, so it is dropped
     *   here too (counted in [MergeResult.removed]); dirty or
     *   never-pushed local rows always survive.
     */
    fun mergeTwoWay(local: List<Entry>, remote: List<Entry>): MergeResult {
        val unmatched = local.toMutableList()
        val merged = mutableListOf<Entry>()
        var linked = 0
        var added = 0
        for (r in remote) {
            val match = findMatch(r, unmatched)
            if (match == null) {
                merged.add(r)
                added++
            } else {
                unmatched.remove(match)
                merged.add(
                    if (match.dirty) {
                        match.copy(sheetRow = r.sheetRow)
                    } else {
                        r.copy(id = match.id, dirty = false)
                    },
                )
                linked++
            }
        }
        var removed = 0
        for (l in unmatched) {
            if (!l.dirty && l.sheetRow > 0) {
                removed++
            } else {
                merged.add(l)
            }
        }
        return MergeResult(sheetOrder(normalizeSpecialMarkers(merged)), linked, added, removed)
    }

    private fun Entry.matchText(): String = if (isMarker) markerLabel else task

    /**
     * Exact-duplicate collapse (v1.0.13). The removed Carry
     * forward button multiplied rows: each tap copied a day's
     * unfinished tasks to the next day, and taps on consecutive
     * days compounded them — the Sheet check on 22 Nov 2026 found
     * the 16 Nov products task 12 times (once on 16 Nov, once on
     * 17 Nov, TEN times on 18 Nov). Two rows are duplicates only
     * when EVERY sheet-visible field agrees — type, date, text,
     * priority, status, due date, %, done, notes — so a genuinely
     * different row is never dropped. Within a duplicate set the
     * synced row (sheetRow > 0, lowest row) is kept. Cross-date
     * copies are NOT touched: a task legitimately spanning two
     * days looks the same, and deleting those automatically
     * would be a blind edit. Returns (kept, dropped).
     */
    fun dedupeExact(entries: List<Entry>): Pair<List<Entry>, List<Entry>> {
        fun key(e: Entry): String = listOf(
            e.rowType, e.startDate, e.matchText(), e.priority, e.status,
            e.dueDate ?: "", e.percent.toString(), e.done.toString(), e.notes,
        ).joinToString("")
        val kept = mutableListOf<Entry>()
        val dropped = mutableListOf<Entry>()
        for ((_, group) in entries.groupBy { key(it) }) {
            if (group.size == 1) {
                kept.add(group[0])
            } else {
                val ordered = group.sortedWith(
                    compareBy({ if (it.sheetRow > 0) 0 else 1 }, { it.sheetRow }, { it.updatedAt }),
                )
                kept.add(ordered.first())
                dropped.addAll(ordered.drop(1))
            }
        }
        return kept to dropped
    }

    /**
     * Cross-date copy collapse (v1.0.14, on the user's explicit
     * rule — stated twice on 22 Nov 2026: the same work "should
     * have only 1 entry"). [dedupeExact] cleaned the same-date
     * pile-up (18 Nov: 10 → 1), but the Carry forward copies on
     * OTHER dates survived it: the products task sat on 16, 17
     * and 18 Nov, identical in every field except the dates the
     * button itself had shifted. A group counts as copies only
     * when text, priority, status, %, done and notes ALL agree
     * AND the due-minus-start offset is the same (a genuine
     * follow-up entry moves the start but keeps the due date, so
     * its offset changes and it is kept). The earliest date —
     * the original entry — is kept.
     */
    fun dedupeCarryCopies(entries: List<Entry>): Pair<List<Entry>, List<Entry>> {
        fun key(e: Entry): String {
            val start = runCatching { LocalDate.parse(e.startDate) }.getOrNull()
            val due = e.dueDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: start
            val offset = if (start != null && due != null) {
                java.time.temporal.ChronoUnit.DAYS.between(start, due).toString()
            } else {
                "?"
            }
            return listOf(
                e.rowType, textKey(e.matchText()), e.priority, e.status,
                e.percent.toString(), e.done.toString(), e.notes, offset,
            ).joinToString("\u0001")
        }
        val kept = mutableListOf<Entry>()
        val dropped = mutableListOf<Entry>()
        for ((_, group) in entries.groupBy { key(it) }) {
            val dates = group.map { it.startDate }.distinct()
            if (group.size == 1 || dates.size == 1) {
                kept.addAll(group)
            } else {
                val ordered = group.sortedWith(
                    compareBy(
                        { it.startDate },
                        { if (it.sheetRow > 0) 0 else 1 },
                        { it.sheetRow },
                        { it.updatedAt },
                    ),
                )
                kept.add(ordered.first())
                dropped.addAll(ordered.drop(1))
            }
        }
        return kept to dropped
    }

    /**
     * Routine duplicate guard (stable fix v1.0.21): exact
     * same-date duplicates only. The cross-date carry-copy
     * collapse no longer runs during sync/push — the Carry
     * forward button that created those copies is long removed
     * and its pile-up was cleaned in v1.0.14, while identical
     * work honestly repeated on different days is legitimate
     * daily work and must never be deleted automatically.
     * [dedupeCarryCopies] stays available for a future manual,
     * user-confirmed cleanup only.
     */
    fun dedupeAll(entries: List<Entry>): Pair<List<Entry>, List<Entry>> =
        dedupeExact(entries)

    /** True when a linked pair's sheet-visible content differs. */
    private fun contentDiffers(local: Entry, remote: Entry): Boolean {
        if (local.isMarker) return textKey(local.markerLabel) != textKey(remote.markerLabel)
        return local.task != remote.task ||
            local.priority != remote.priority ||
            local.status != remote.status ||
            local.startDate != remote.startDate ||
            local.dueDate != remote.dueDate ||
            local.percent != remote.percent ||
            local.done != remote.done ||
            local.notes != remote.notes
    }

    // ---------- stats ----------

    data class Stats(
        val total: Int,
        val complete: Int,
        val inProgress: Int,
        val deferred: Int,
        val avgPercent: Int,
    )

    fun stats(tasks: List<Entry>): Stats {
        if (tasks.isEmpty()) return Stats(0, 0, 0, 0, 0)
        return Stats(
            total = tasks.size,
            complete = tasks.count { it.status == Entry.STATUS_COMPLETE },
            inProgress = tasks.count { it.status == Entry.STATUS_IN_PROGRESS },
            deferred = tasks.count { it.status == Entry.STATUS_DEFERRED },
            // Rounded, not truncated: the mockup week (75 + 5×100) shows 96%.
            avgPercent = (tasks.sumOf { it.percent }.toDouble() / tasks.size).roundToInt(),
        )
    }
}
