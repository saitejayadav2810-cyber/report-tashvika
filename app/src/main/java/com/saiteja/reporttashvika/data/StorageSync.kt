package com.saiteja.reporttashvika.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.saiteja.reporttashvika.logic.ReportLogic
import com.saiteja.reporttashvika.logic.SheetRowsParser
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

/**
 * Storage live file, fully automatic: the app creates and keeps
 * `Download/Report Tashvika/Report_Tashvika_<EmployeeID>_Live.xlsx`
 * plus timestamped backups, with no folder picker and no storage
 * permission prompt (MediaStore on Android 10+). The live file
 * is two-way like the Google Sheet: app/Sheet changes rewrite
 * it at once, and edits made to it in a spreadsheet app are
 * imported back (dirty phone rows win, unreadable files change
 * nothing) and then pushed to the Sheet by the normal sync.
 */
object StorageSync {

    private const val XLSX_MIME =
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    private const val FOLDER = "Report Tashvika"
    private const val BACKUP_KEEP = 10
    private const val BACKUP_EVERY_MS = 6L * 60 * 60 * 1000

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "reporttashvika-storage").apply { isDaemon = true }
    }

    fun liveFileName(settings: SettingsStore): String =
        "Report_Tashvika_${settings.employeeId.ifBlank { "Employee" }}_Live.xlsx"

    /** Fire-and-forget live-file rewrite after a local save/delete. */
    fun writeLiveAsync(context: Context) {
        val app = context.applicationContext
        executor.execute {
            try {
                writeLive(app)
            } catch (_: Throwable) {
            }
        }
    }

    /** Rewrite the live file from the local database. Blocking. */
    fun writeLive(context: Context): Boolean {
        val settings = SettingsStore(context)
        if (!settings.isLoggedIn) return false
        return try {
            val bytes = XlsxWriter.build(ReportDb.get(context).all(Entry.PROFILE_EMPLOYEE))
            if (!writeBytes(context, liveFileName(settings), bytes, backup = false)) {
                return fail(settings, "Could not write the live file.")
            }
            settings.storageLastHash = sha256(bytes)
            settings.storageLastError = ""
            maybeBackup(context, settings, bytes)
            true
        } catch (t: Throwable) {
            fail(settings, t.message ?: "Storage write failed.")
        }
    }

    /** Manual backup now. Blocking. Returns a status line. */
    fun backupNow(context: Context): String {
        val settings = SettingsStore(context)
        if (!settings.isLoggedIn) return "Log in first."
        return try {
            val bytes = XlsxWriter.build(ReportDb.get(context).all(Entry.PROFILE_EMPLOYEE))
            writeBackup(context, settings, bytes)
            settings.storageLastError = ""
            "Backup saved in Download/Report Tashvika/Backups."
        } catch (t: Throwable) {
            fail(settings, t.message ?: "Backup failed.")
            "Backup failed: ${settings.storageLastError}"
        }
    }

    /**
     * Import live-file edits made outside the app. Blocking.
     * True when local data changed (caller then syncs to Sheet).
     */
    fun importIfChanged(context: Context): Boolean {
        val settings = SettingsStore(context)
        if (!settings.isLoggedIn) return false
        return try {
            val bytes = readBytes(context, liveFileName(settings)) ?: return false
            if (sha256(bytes) == settings.storageLastHash) return false
            val rows = XlsxReader.readRows(bytes)
            if (rows.isEmpty()) {
                return fail(settings, "Live file could not be read; nothing was changed.")
            }
            val parsed = SheetRowsParser.parse(rows, Entry.PROFILE_EMPLOYEE, System.currentTimeMillis())
            if (parsed.skipped > 0) {
                return fail(settings, "Live file had ${parsed.skipped} unreadable row(s); nothing was changed.")
            }
            val db = ReportDb.get(context)
            val tombs = db.tombstones(Entry.PROFILE_EMPLOYEE)
            val fresh = if (tombs.isEmpty()) parsed.entries else parsed.entries.filterNot { db.isTombstoned(it, tombs) }
            val (keptLocal, droppedLocal) = ReportLogic.dedupeAll(db.all(Entry.PROFILE_EMPLOYEE))
            val (keptFresh, _) = ReportLogic.dedupeAll(fresh)
            if (droppedLocal.isNotEmpty()) db.deleteIds(droppedLocal.map { it.id })
            val merged = ReportLogic.mergeTwoWay(keptLocal, keptFresh)
            if (merged.removed >= 3 && merged.removed > keptFresh.size) {
                return fail(settings, "Live file looked incomplete; nothing was changed.")
            }
            val mergedIds = merged.entries.map { it.id }.toSet()
            val removedIds = keptLocal.filter { it.id !in mergedIds }.map { it.id }
            if (removedIds.isNotEmpty()) db.deleteIds(removedIds)
            db.upsertAll(merged.entries)
            settings.storageLastError = ""
            writeLive(context)
            merged.added > 0 || merged.removed > 0 || db.pendingCount(Entry.PROFILE_EMPLOYEE) > 0
        } catch (t: Throwable) {
            fail(settings, t.message ?: "Live file import failed.")
        }
    }

    private fun maybeBackup(context: Context, settings: SettingsStore, bytes: ByteArray) {
        val now = System.currentTimeMillis()
        if (now - settings.storageLastBackupAt < BACKUP_EVERY_MS) return
        try {
            writeBackup(context, settings, bytes)
        } catch (_: Throwable) {
            // A failed backup never blocks the live file.
        }
    }

    private fun writeBackup(context: Context, settings: SettingsStore, bytes: ByteArray) {
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
        val name = "Report_Tashvika_${settings.employeeId}_Backup_$stamp.xlsx"
        if (!writeBytes(context, name, bytes, backup = true)) {
            throw IllegalStateException("Could not write backup file.")
        }
        settings.storageLastBackupAt = System.currentTimeMillis()
        pruneBackups(context)
    }

    // ---------- MediaStore (Android 10+) / legacy file fallback ----------

    private fun relativePath(backup: Boolean): String =
        if (backup) "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER/Backups"
        else "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER"

    private fun findUri(context: Context, name: String, backup: Boolean): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val projection = arrayOf(MediaStore.Downloads._ID)
        val selection = "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} = ?"
        val args = arrayOf(name, relativePath(backup) + "/")
        context.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            args,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                return Uri.withAppendedPath(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    cursor.getLong(0).toString(),
                )
            }
        }
        return null
    }

    private fun writeBytes(context: Context, name: String, bytes: ByteArray, backup: Boolean): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            var uri = findUri(context, name, backup)
            if (uri == null) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, XLSX_MIME)
                    put(MediaStore.Downloads.RELATIVE_PATH, relativePath(backup))
                }
                uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
            }
            val fd = resolver.openFileDescriptor(uri, "wt") ?: return false
            fd.use { FileOutputStream(it.fileDescriptor).use { out -> out.write(bytes) } }
            return true
        }
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), if (backup) "$FOLDER/Backups" else FOLDER)
        if (!dir.exists()) dir.mkdirs()
        File(dir, name).writeBytes(bytes)
        return true
    }

    private fun readBytes(context: Context, name: String): ByteArray? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val uri = findUri(context, name, backup = false) ?: return null
            return context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }
        val file = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "$FOLDER/$name")
        return if (file.exists()) file.readBytes() else null
    }

    private fun pruneBackups(context: Context) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val projection = arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME)
                val selection = "${MediaStore.Downloads.RELATIVE_PATH} = ?"
                val args = arrayOf(relativePath(backup = true) + "/")
                val items = mutableListOf<Pair<String, Uri>>()
                context.contentResolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    args,
                    null,
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(0)
                        val name = cursor.getString(1) ?: continue
                        if (name.endsWith(".xlsx")) {
                            items.add(
                                name to Uri.withAppendedPath(
                                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                                    id.toString(),
                                ),
                            )
                        }
                    }
                }
                items.sortedBy { it.first }.dropLast(BACKUP_KEEP).forEach { (_, uri) ->
                    try {
                        context.contentResolver.delete(uri, null, null)
                    } catch (_: Exception) {
                    }
                }
            } else {
                val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "$FOLDER/Backups")
                dir.listFiles { f -> f.name.endsWith(".xlsx") }
                    ?.sortedBy { it.name }
                    ?.dropLast(BACKUP_KEEP)
                    ?.forEach { it.delete() }
            }
        } catch (_: Throwable) {
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun fail(settings: SettingsStore, message: String): Boolean {
        settings.storageLastError = message
        return false
    }
}
