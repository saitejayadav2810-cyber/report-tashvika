package com.saiteja.reporttashvika.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.saiteja.reporttashvika.logic.ReportLogic
import java.time.LocalDate
import java.util.UUID

/**
 * Local store — framework SQLite (the manual build pipeline cannot run
 * KSP/Room; same approach as Kharcha Book). The phone database is the
 * source of truth; the Sheet is a mirror. All methods are blocking;
 * the data set is tiny (a few hundred rows), callers use them directly.
 */
class ReportDb private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "reporttashvika.db", null, 3) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE entries (" +
                "id TEXT PRIMARY KEY, profile TEXT NOT NULL, row_type TEXT NOT NULL, " +
                "task TEXT NOT NULL DEFAULT '', priority TEXT NOT NULL DEFAULT 'Normal', " +
                "status TEXT NOT NULL DEFAULT 'Not Started', start_date TEXT NOT NULL DEFAULT '', " +
                "due_date TEXT, percent INTEGER NOT NULL DEFAULT 0, done INTEGER NOT NULL DEFAULT 0, " +
                "notes TEXT NOT NULL DEFAULT '', marker_label TEXT NOT NULL DEFAULT '', " +
                "sheet_row INTEGER NOT NULL DEFAULT 0, dirty INTEGER NOT NULL DEFAULT 1, " +
                "updated_at INTEGER NOT NULL DEFAULT 0)",
        )
        db.execSQL("CREATE INDEX idx_entries_profile_date ON entries(profile, start_date)")
        createTombstones(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createTombstones(db)
        if (oldVersion < 3) {
            // v3 (stable fix v1.0.21): tombstones also carry the
            // deleted row's sheet row, so an edited-then-deleted
            // row still matches its old Sheet row on pull.
            try {
                db.execSQL("ALTER TABLE tombstones ADD COLUMN sheet_row INTEGER NOT NULL DEFAULT 0")
            } catch (_: Exception) {
                // Column already present — nothing to do.
            }
        }
    }

    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Keep the newer schema: older builds ignore the extra
        // tombstone column, and dropping tables would lose data.
    }

    /**
     * Deletion tombstones (DB v2, app v1.0.8). A hard delete used to
     * be invisible to sync: the row vanished locally, nothing counted
     * as pending, so the next sync PULLED and the merge resurrected
     * the row from the Sheet — the user's delete never stuck, in the
     * app or the Sheet. Now deleting a row that reached the Sheet
     * leaves a tombstone (profile + type + date + text key); sync
     * pushes (the push omits the row, so the Sheet loses it), filters
     * tombstoned rows out of pulls, and clears tombstones only after
     * a push succeeds.
     */
    private fun createTombstones(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS tombstones (" +
                "profile TEXT NOT NULL, row_type TEXT NOT NULL, " +
                "start_date TEXT NOT NULL, text_key TEXT NOT NULL DEFAULT '', " +
                "sheet_row INTEGER NOT NULL DEFAULT 0, " +
                "PRIMARY KEY (profile, row_type, start_date, text_key))",
        )
    }

    /** One deleted row's identity, matched against pulled Sheet rows. */
    data class Tombstone(val rowType: String, val startDate: String, val textKey: String, val sheetRow: Int = 0)

    private fun textKeyOf(e: Entry): String =
        (if (e.isMarker) e.markerLabel else e.task).trim().lowercase()

    private fun values(e: Entry): ContentValues = ContentValues().apply {
        put("id", e.id); put("profile", e.profile); put("row_type", e.rowType)
        put("task", e.task); put("priority", e.priority); put("status", e.status)
        put("start_date", e.startDate); put("due_date", e.dueDate)
        put("percent", e.percent); put("done", if (e.done) 1 else 0)
        put("notes", e.notes); put("marker_label", e.markerLabel)
        put("sheet_row", e.sheetRow); put("dirty", if (e.dirty) 1 else 0)
        put("updated_at", e.updatedAt)
    }

    private fun cursorEntry(cur: Cursor): Entry = Entry(
        id = cur.getString(0), profile = cur.getString(1), rowType = cur.getString(2),
        task = cur.getString(3), priority = cur.getString(4), status = cur.getString(5),
        startDate = cur.getString(6), dueDate = cur.getString(7),
        percent = cur.getInt(8), done = cur.getInt(9) == 1,
        notes = cur.getString(10), markerLabel = cur.getString(11),
        sheetRow = cur.getInt(12), dirty = cur.getInt(13) == 1,
        updatedAt = cur.getLong(14),
    )

    private fun query(where: String, args: Array<String>): List<Entry> {
        val out = mutableListOf<Entry>()
        readableDatabase.rawQuery(
            "SELECT id, profile, row_type, task, priority, status, start_date, due_date, " +
                "percent, done, notes, marker_label, sheet_row, dirty, updated_at " +
                "FROM entries WHERE $where",
            args,
        ).use { cur ->
            while (cur.moveToNext()) out.add(cursorEntry(cur))
        }
        return out
    }

    fun save(e: Entry) {
        writableDatabase.insertWithOnConflict(
            "entries", null, values(e), SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun delete(id: String) {
        val db = writableDatabase
        // A row that reached the Sheet (sheet_row > 0) leaves a
        // tombstone so sync removes it from the Sheet too; a row
        // that was never pushed needs none. Tombstone + delete
        // commit together (stable fix v1.0.21).
        db.beginTransaction()
        try {
            get(id)?.let { e ->
                if (e.sheetRow > 0) {
                    val v = ContentValues().apply {
                        put("profile", e.profile); put("row_type", e.rowType)
                        put("start_date", e.startDate); put("text_key", textKeyOf(e))
                        put("sheet_row", e.sheetRow)
                    }
                    db.insertWithOnConflict("tombstones", null, v, SQLiteDatabase.CONFLICT_REPLACE)
                }
            }
            db.delete("entries", "id = ?", arrayOf(id))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Plain deletes for Sheet-driven removals (no tombstones). */
    fun deleteIds(ids: List<String>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (id in ids) db.delete("entries", "id = ?", arrayOf(id))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun tombstones(profile: String): List<Tombstone> {
        val out = mutableListOf<Tombstone>()
        readableDatabase.rawQuery(
            "SELECT row_type, start_date, text_key, sheet_row FROM tombstones WHERE profile = ?",
            arrayOf(profile),
        ).use { cur ->
            while (cur.moveToNext()) out.add(Tombstone(cur.getString(0), cur.getString(1), cur.getString(2), cur.getInt(3)))
        }
        return out
    }

    fun clearTombstones(profile: String) {
        writableDatabase.delete("tombstones", "profile = ?", arrayOf(profile))
    }

    /**
     * True when a pulled Sheet row is one the user deleted locally.
     * Stable fix (v1.0.21): match by sheet row identity as well as
     * text — a row edited on the phone and then deleted carries
     * new text, so text-only matching let its old Sheet row
     * resurrect. Sheet-row matches still require the same type
     * plus the same date or the same text, so a shifted Sheet row
     * number alone never hides a different row.
     */
    fun isTombstoned(e: Entry, tombs: List<Tombstone>): Boolean =
        tombs.any { t ->
            t.rowType == e.rowType && (
                (t.startDate == e.startDate && t.textKey == textKeyOf(e)) ||
                    (t.sheetRow > 0 && t.sheetRow == e.sheetRow &&
                        (t.startDate == e.startDate || t.textKey == textKeyOf(e)))
                )
        }

    fun get(id: String): Entry? =
        query("id = ?", arrayOf(id)).firstOrNull()

    fun all(profile: String): List<Entry> =
        ReportLogic.sheetOrder(query("profile = ?", arrayOf(profile)))

    fun count(profile: String): Int {
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM entries WHERE profile = ?", arrayOf(profile),
        ).use { cur -> cur.moveToFirst(); return cur.getInt(0) }
    }

    /** All entries (tasks + markers) whose start date falls in the Mon–Sun week. */
    fun week(profile: String, monday: LocalDate): List<Entry> {
        val from = monday.toString()
        val to = monday.plusDays(7).toString()
        val rows = query(
            "profile = ? AND start_date >= ? AND start_date < ?",
            arrayOf(profile, from, to),
        )
        return ReportLogic.sheetOrder(rows)
    }

    fun day(profile: String, date: LocalDate): List<Entry> =
        ReportLogic.sheetOrder(
            query("profile = ? AND start_date = ?", arrayOf(profile, date.toString())),
        )

    fun tasksBetween(profile: String, from: LocalDate, toExclusive: LocalDate): List<Entry> =
        query(
            "profile = ? AND row_type = 'task' AND start_date >= ? AND start_date < ?",
            arrayOf(profile, from.toString(), toExclusive.toString()),
        )

    /** Tasks AND day markers in a range (the Calendar month grid). */
    fun entriesBetween(profile: String, from: LocalDate, toExclusive: LocalDate): List<Entry> =
        query(
            "profile = ? AND start_date >= ? AND start_date < ?",
            arrayOf(profile, from.toString(), toExclusive.toString()),
        )

    /** Every marker stored for one date, synced rows first. */
    fun markersFor(profile: String, date: LocalDate): List<Entry> =
        query(
            "profile = ? AND row_type = 'day_marker' AND start_date = ?",
            arrayOf(profile, date.toString()),
        ).sortedWith(
            compareBy(
                { if (it.sheetRow > 0) 0 else 1 },
                { it.sheetRow },
                { it.updatedAt },
            ),
        )

    fun markerFor(profile: String, date: LocalDate): Entry? =
        markersFor(profile, date).firstOrNull()

    fun pendingCount(profile: String): Int {
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM entries WHERE profile = ? AND dirty = 1", arrayOf(profile),
        ).use { cur -> cur.moveToFirst(); return cur.getInt(0) }
    }

    /** After a successful full push: rows are clean and know their sheet row. */
    fun markAllClean(profile: String, ordered: List<Entry>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            ordered.forEachIndexed { idx, e ->
                // Stable fix (v1.0.21): only rows untouched since
                // the push snapshot go clean — an edit made while
                // the push was in flight stays dirty and pushes
                // on the next sync instead of being lost.
                db.execSQL(
                    "UPDATE entries SET dirty = 0, sheet_row = ? WHERE id = ? AND updated_at = ?",
                    arrayOf((idx + 3).toString(), e.id, e.updatedAt.toString()),
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Save a batch of entries in one transaction (pull-merge results). */
    fun upsertAll(entries: List<Entry>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (e in entries) {
                db.insertWithOnConflict("entries", null, values(e), SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** After a pull: the Sheet state replaces the profile's local rows. */
    fun replaceProfile(profile: String, fresh: List<Entry>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("entries", "profile = ?", arrayOf(profile))
            db.delete("tombstones", "profile = ?", arrayOf(profile))
            for (e in fresh) {
                db.insertWithOnConflict("entries", null, values(e), SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Remove every local row and tombstone. Used when a different
     * employee logs in on this phone, so one employee's local
     * rows can never sync into another employee's sheet.
     */
    fun clearAll() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("entries", null, null)
            db.delete("tombstones", null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        @Volatile private var instance: ReportDb? = null
        fun get(context: Context): ReportDb =
            instance ?: synchronized(this) {
                instance ?: ReportDb(context).also { instance = it }
            }
    }
}
