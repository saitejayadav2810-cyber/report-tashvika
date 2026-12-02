package com.saiteja.reporttashvika.logic

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Parsing of the script's exportXlsx response (v1.0.1 change 2). */
class SheetExportTest {

    private fun response(status: String, name: String?, payload: ByteArray): String {
        val b64 = Base64.getEncoder().encodeToString(payload)
        val namePart = if (name != null) """"filename":"$name",""" else ""
        return """{"status":"$status",$namePart"base64":"$b64"}"""
    }

    @Test
    fun validExportParsesNameAndBytes() {
        val payload = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4, 10, 20)
        val file = SheetExport.parseResponse(response("ok", "Weekly_Report.xlsx", payload))
        assertNotNull(file)
        assertEquals("Weekly_Report.xlsx", file!!.name)
        assertTrue(payload.contentEquals(file.bytes))
    }

    @Test
    fun missingFilenameFallsBackToDefault() {
        val payload = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4)
        val file = SheetExport.parseResponse(response("ok", null, payload))
        assertNotNull(file)
        assertEquals("Weekly_Report.xlsx", file!!.name)
    }

    @Test
    fun errorStatusIsRejected() {
        val payload = byteArrayOf('P'.code.toByte(), 'K'.code.toByte())
        assertNull(SheetExport.parseResponse(response("error", "Weekly_Report.xlsx", payload)))
        assertNull(SheetExport.parseResponse("""{"status":"error","code":"AUTH"}"""))
    }

    @Test
    fun nonZipPayloadIsRejected() {
        val payload = "this is not a spreadsheet".toByteArray()
        assertNull(SheetExport.parseResponse(response("ok", "Weekly_Report.xlsx", payload)))
    }

    @Test
    fun garbageIsRejected() {
        assertNull(SheetExport.parseResponse("<html>not json</html>"))
        assertNull(SheetExport.parseResponse(""))
    }
}
