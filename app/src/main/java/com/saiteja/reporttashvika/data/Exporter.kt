package com.saiteja.reporttashvika.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.saiteja.reporttashvika.logic.ReportLogic
import com.saiteja.reporttashvika.logic.SheetExport
import java.io.File

/** XLSX download (MediaStore), file sharing, and plain-text copies. */
object Exporter {

    const val XLSX_NAME = "Weekly_Report.xlsx"

    /**
     * The real sheet file fetched from the script during this app
     * session (Export screen download). Share reuses it so the user
     * shares the same actual Sheet file, not a local copy.
     */
    @Volatile var lastSheetFile: SheetExport.ExportFile? = null
    private const val XLSX_MIME =
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    /** Plain basename, so a supplied name can never act as a path. */
    private fun safeName(fileName: String): String =
        File(fileName).name.ifBlank { XLSX_NAME }

    /** Save bytes into the phone's Downloads folder. Returns the file name or null. */
    fun saveBytesToDownloads(context: Context, fileName: String, mime: String, bytes: ByteArray): String? {
        val name = safeName(fileName)
        var uri: android.net.Uri? = null
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return null
                val stream = context.contentResolver.openOutputStream(uri)
                if (stream == null) {
                    // Stable fix: remove the empty Downloads entry
                    // instead of leaving a zero-byte file behind.
                    try {
                        context.contentResolver.delete(uri, null, null)
                    } catch (_: Exception) {
                    }
                    return null
                }
                stream.use { it.write(bytes) }
                name
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                File(dir, name).writeBytes(bytes)
                name
            }
        } catch (_: Exception) {
            uri?.let {
                try {
                    context.contentResolver.delete(it, null, null)
                } catch (_: Exception) {
                }
            }
            null
        }
    }

    /** Write share bytes to the cache (call on IO). Null = failed. */
    fun writeShareFile(context: Context, fileName: String, bytes: ByteArray): android.net.Uri? {
        return try {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(dir, safeName(fileName))
            file.writeBytes(bytes)
            FileProvider.getUriForFile(context, "com.saiteja.reporttashvika.fileprovider", file)
        } catch (_: Exception) {
            null
        }
    }

    /** Open the system chooser for a prepared share file (Main thread). */
    fun launchShare(context: Context, uri: android.net.Uri, mime: String, title: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }

    /**
     * Share bytes as a file through the system chooser. Returns
     * false on failure instead of crashing (stable fix v1.0.21).
     */
    fun shareBytes(context: Context, fileName: String, mime: String, bytes: ByteArray, title: String): Boolean {
        val uri = writeShareFile(context, fileName, bytes) ?: return false
        return try {
            launchShare(context, uri, mime, title)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Open the mail app with the file attached (v1.0.3, on the user's
     * request — direct mail with the same Excel file Share uses).
     * The recipient is left blank: his reports go to Gayatri Ma'am,
     * whose email ID he is still confirming; the mail app keeps her
     * on top once he sends the first one. Returns false when no mail
     * app is installed.
     */
    fun mailBytes(context: Context, fileName: String, bytes: ByteArray, subject: String, body: String): Boolean {
        return try {
            val uri = writeShareFile(context, fileName, bytes) ?: return false
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "message/rfc822"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, body)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Send by email"))
            true
        } catch (_: Exception) {
            false
        }
    }

    fun downloadXlsx(context: Context, entries: List<Entry>): String? =
        saveBytesToDownloads(context, XLSX_NAME, XLSX_MIME, XlsxWriter.build(entries))

    fun shareXlsx(context: Context, entries: List<Entry>): Boolean =
        shareBytes(context, XLSX_NAME, XLSX_MIME, XlsxWriter.build(entries), "Share weekly report")
}
