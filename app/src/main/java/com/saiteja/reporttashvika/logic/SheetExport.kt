package com.saiteja.reporttashvika.logic

import java.util.Base64

/**
 * Parsing for the Apps Script "exportXlsx" response — the REAL sheet
 * file, exported by Google itself (not an app-generated copy):
 * {"status":"ok","filename":"Weekly_Report.xlsx","base64":"..."}.
 * Pure JVM (regex extraction + java.util.Base64) so it is unit
 * tested; the base64 alphabet contains no quotes or escapes, so
 * field extraction by regex is safe here.
 */
object SheetExport {

    class ExportFile(val name: String, val bytes: ByteArray)

    private val statusRe = Regex(""""status"\s*:\s*"([^"]*)"""")
    private val filenameRe = Regex(""""filename"\s*:\s*"([^"]*)"""")
    private val base64Re = Regex(""""base64"\s*:\s*"([^"]*)"""")

    /** The decoded file, or null when the response is not a valid export. */
    fun parseResponse(json: String): ExportFile? {
        if (statusRe.find(json)?.groupValues?.get(1) != "ok") return null
        val b64 = base64Re.find(json)?.groupValues?.get(1)?.takeIf { it.isNotEmpty() } ?: return null
        val bytes = try {
            Base64.getMimeDecoder().decode(b64)
        } catch (_: Exception) {
            return null
        }
        // An .xlsx is a zip: it must start with "PK".
        if (bytes.size < 2 || bytes[0] != 'P'.code.toByte() || bytes[1] != 'K'.code.toByte()) {
            return null
        }
        // Basename only (stable fix v1.0.21): a response filename
        // must never act as a path.
        val name = filenameRe.find(json)?.groupValues?.get(1)
            ?.substringAfterLast('/')?.substringAfterLast('\\')
            ?.takeIf { it.isNotBlank() } ?: "Weekly_Report.xlsx"
        return ExportFile(name, bytes)
    }
}
