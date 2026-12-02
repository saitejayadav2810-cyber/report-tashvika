package com.saiteja.reporttashvika.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.saiteja.reporttashvika.logic.ReportLogic
import com.saiteja.reporttashvika.logic.SheetRowsParser
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

/**
 * Storage live file: a real .xlsx in the user-picked
 * "Report Tashvika" folder in phone storage, plus timestamped
 * backups. The live file is two-way like the Google Sheet:
 * app/Sheet changes rewrite it at once, and edits made to it in
 * a spreadsheet app are imported back (dirty phone rows win,
 * unreadable files change nothing) and then pushed to the Sheet
 * by the normal sync. Android requires one folder pick (SAF) —
 * apps cannot silently create folders at the storage root.
 */
object StorageSync {

    private const val XLSX_MIME =
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    private const val DIR_MIME = DocumentsContract.Document.MIME_TYPE_DIR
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
        if (!settings.storageEnabled || !settings.isLoggedIn) return false
        return try {
            val bytes = XlsxWriter.build(ReportDb.get(context).all(Entry.PROFILE_EMPLOYEE))
            val tree = Uri.parse(settings.storageTreeUri)
            val rootId = DocumentsContract.getTreeDocumentId(tree)
            val existing = findChild(context, tree, rootId, liveFileName(settings))
            val fileUri = existing ?: DocumentsContract.createDocument(
                context.contentResolver,
                DocumentsContract.buildDocumentUriUsingTree(tree, rootId),
                XLSX_MIME,
                liveFileName(settings),
            ) ?: return fail(settings, "Could not create the live file.")
            context.contentResolver.openOutputStream(fileUri, "wt")?.use { it.write(bytes) }
                ?: return fail(settings, "Could not write the live file.")
            settings.storageLastHash = sha256(bytes)
            settings.storageLastError = ""
            maybeBackup(context, settings, tree, rootId, bytes)
            true
        } catch (t: Throwable) {
            fail(settings, t.message ?: "Storage write failed.")
        }
    }

    /** Manual backup now. Blocking. Returns a status line. */
    fun backupNow(context: Context): String {
        val settings = SettingsStore(context)
        if (!settings.storageEnabled) return "Enable the storage folder first."
        if (!settings.isLoggedIn) return "Log in first."
        return try {
            val bytes = XlsxWriter.build(ReportDb.get(context).all(Entry.PROFILE_EMPLOYEE))
            val tree = Uri.parse(settings.storageTreeUri)
            val rootId = DocumentsContract.getTreeDocumentId(tree)
            writeBackup(context, settings, tree, rootId, bytes)
            settings.storageLastError = ""
            "Backup saved in the Report Tashvika folder."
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
        if (!settings.storageEnabled || !settings.isLoggedIn) return false
        return try {
            val tree = Uri.parse(settings.storageTreeUri)
            val rootId = DocumentsContract.getTreeDocumentId(tree)
            val fileUri = findChild(context, tree, rootId, liveFileName(settings)) ?: return false
            val bytes = context.contentResolver.openInputStream(fileUri)?.use { it.readBytes() }
                ?: return false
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
            // Rewrite so the file matches the merged state and the
            // hash stops re-importing the same edit.
            writeLive(context)
            merged.added > 0 || merged.removed > 0 || db.pendingCount(Entry.PROFILE_EMPLOYEE) > 0
        } catch (t: Throwable) {
            fail(settings, t.message ?: "Live file import failed.")
        }
    }

    private fun maybeBackup(
        context: Context,
        settings: SettingsStore,
        tree: Uri,
        rootId: String,
        bytes: ByteArray,
    ) {
        val now = System.currentTimeMillis()
        if (now - settings.storageLastBackupAt < BACKUP_EVERY_MS) return
        try {
            writeBackup(context, settings, tree, rootId, bytes)
        } catch (_: Throwable) {
            // A failed backup never blocks the live file.
        }
    }

    private fun writeBackup(
        context: Context,
        settings: SettingsStore,
        tree: Uri,
        rootId: String,
        bytes: ByteArray,
    ) {
        val backupsId = findChildId(context, tree, rootId, "Backups") ?: run {
            val created = DocumentsContract.createDocument(
                context.contentResolver,
                DocumentsContract.buildDocumentUriUsingTree(tree, rootId),
                DIR_MIME,
                "Backups",
            ) ?: throw IllegalStateException("Could not create Backups folder.")
            DocumentsContract.getDocumentId(created)
        }
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
        val name = "Report_Tashvika_${settings.employeeId}_Backup_$stamp.xlsx"
        val uri = DocumentsContract.createDocument(
            context.contentResolver,
            DocumentsContract.buildDocumentUriUsingTree(tree, backupsId),
            XLSX_MIME,
            name,
        ) ?: throw IllegalStateException("Could not create backup file.")
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
            ?: throw IllegalStateException("Could not write backup file.")
        settings.storageLastBackupAt = System.currentTimeMillis()
        pruneBackups(context, tree, backupsId)
    }

    private fun pruneBackups(context: Context, tree: Uri, backupsId: String) {
        val children = listChildren(context, tree, backupsId)
            .filter { it.first.endsWith(".xlsx") }
            .sortedBy { it.first }
        val extra = children.size - BACKUP_KEEP
        if (extra <= 0) return
        children.take(extra).forEach { (_, docId) ->
            try {
                DocumentsContract.deleteDocument(
                    context.contentResolver,
                    DocumentsContract.buildDocumentUriUsingTree(tree, docId),
                )
            } catch (_: Exception) {
            }
        }
    }

    /** (display name, document id) pairs under a tree folder. */
    private fun listChildren(context: Context, tree: Uri, parentId: String): List<Pair<String, String>> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val out = mutableListOf<Pair<String, String>>()
        context.contentResolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            ),
            null,
            null,
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(0) ?: continue
                val id = cursor.getString(1) ?: continue
                out.add(name to id)
            }
        }
        return out
    }

    private fun findChildId(context: Context, tree: Uri, parentId: String, name: String): String? =
        listChildren(context, tree, parentId).firstOrNull { it.first == name }?.second

    private fun findChild(context: Context, tree: Uri, parentId: String, name: String): Uri? =
        findChildId(context, tree, parentId, name)?.let {
            DocumentsContract.buildDocumentUriUsingTree(tree, it)
        }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun fail(settings: SettingsStore, message: String): Boolean {
        settings.storageLastError = message
        return false
    }
}
