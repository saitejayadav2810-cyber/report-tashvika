package com.saiteja.reporttashvika.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import android.content.Intent
import android.net.Uri
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saiteja.reporttashvika.data.Entry
import com.saiteja.reporttashvika.data.Exporter
import com.saiteja.reporttashvika.data.ReportDb
import com.saiteja.reporttashvika.data.SettingsStore
import com.saiteja.reporttashvika.logic.ReportLogic
import com.saiteja.reporttashvika.sync.SyncEngine
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Export & share (guide screen 6), rebuilt in v1.0.3: connected-sheet
 * card, current-week preview, and one actions card — Download, Email,
 * Share, Sync Now, Open Sheet (Copy as Text was replaced by Open
 * Sheet in v1.0.16, at his order). All file/network work runs on
 * Dispatchers.IO inside a coroutine scope and every result is
 * reported in a popup dialog; no raw threads writing Compose state
 * (the v1.0.1/1.0.2 ghosting and the download closing the app came
 * from that). Download, Email and Share all use the actual Google
 * Sheet file fetched through the script; offline, a local copy is
 * used and the dialog says so.
 */
@Composable
fun ExportScreen(
    db: ReportDb,
    settings: SettingsStore,
    profile: String,
    version: Int,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    /** Which action is running: "download" | "email" | "share" | "sync" | null. */
    var running by remember { mutableStateOf<String?>(null) }
    /** Week picker popup for the mail (v1.0.6). */
    var emailWeekPicker by remember { mutableStateOf(false) }
    /** (title, message) shown in the result popup. */
    var result by remember { mutableStateOf<Pair<String, String>?>(null) }

    val monday = ReportLogic.mondayOf(LocalDate.now())

    val connected = settings.syncConfigured(profile)
    val lastSync = settings.lastSyncAt

    fun fullEntries(): List<Entry> = db.all(profile)

    /**
     * The sheet file bytes to act on: the real Google Sheet file.
     * Cached against [version] (v1.0.11 fix): the old session-wide
     * cache kept serving the FIRST fetched file even after later
     * syncs changed the Sheet, so Download/Email/Share could send
     * a stale copy. Any change or sync bumps the version and the
     * file is fetched fresh. Null = fetch failed (offline).
     */
    var cachedFile by remember { mutableStateOf<Pair<Int, Pair<String, ByteArray>>?>(null) }

    suspend fun sheetBytes(): Pair<String, ByteArray>? {
        cachedFile?.let { if (it.first == version) return it.second }
        val file = withContext(Dispatchers.IO) { SyncEngine.fetchSheetExport(context, profile) }
            ?: return null
        val pair = file.name to file.bytes
        cachedFile = version to pair
        return pair
    }

    fun runDownload() {
        if (running != null) return
        running = "download"
        scope.launch {
            val real = sheetBytes()
            if (real != null) {
                val saved = withContext(Dispatchers.IO) {
                    Exporter.saveBytesToDownloads(
                        context, real.first,
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        real.second,
                    )
                }
                result = if (saved != null) {
                    "Downloaded" to "$saved is saved in your Downloads folder."
                } else {
                    "Download failed" to "The file could not be saved. Check the phone's storage and try again."
                }
            } else {
                val name = withContext(Dispatchers.IO) { Exporter.downloadXlsx(context, fullEntries()) }
                result = if (name != null) {
                    "Offline copy downloaded" to "$name is saved in your Downloads folder. It was built on this phone because the sheet could not be reached."
                } else {
                    "Download failed" to "The file could not be saved. Check the phone's storage and try again."
                }
            }
            running = null
            onChanged()
        }
    }

    fun runEmail(forMonday: LocalDate) {
        if (running != null) return
        running = "email"
        scope.launch {
            val real = sheetBytes()
            // The user's approved short mail (v1.0.5), with the
            // chosen week's days and dates filled in automatically
            // (week picked in the popup, v1.0.6).
            val range = ReportLogic.mailWeekRange(forMonday)
            val subject = "Weekly Report – $range"
            val signature = buildString {
                append(settings.employeeName.ifBlank { "Employee" })
                if (settings.designation.isNotBlank()) append("\n").append(settings.designation)
                append("\nTashvika India Food Pvt Ltd")
            }
            val body = "Respected Ma'am,\n\nI have attached my weekly report for the week of $range. Kindly review it at your convenience.\n\nThank you.\n\nRegards,\n$signature"
            val sent = if (real != null) {
                Exporter.mailBytes(context, real.first, real.second, subject, body)
            } else {
                val bytes = withContext(Dispatchers.IO) {
                    com.saiteja.reporttashvika.data.XlsxWriter.build(fullEntries())
                }
                Exporter.mailBytes(context, Exporter.XLSX_NAME, bytes, subject, body)
            }
            if (!sent) {
                result = "No mail app found" to "No email app answered on this phone. Use Share instead, or install a mail app."
            }
            running = null
            onChanged()
        }
    }

    fun runShare() {
        if (running != null) return
        running = "share"
        scope.launch {
            val real = sheetBytes()
            // File writing on IO, chooser on Main (stable fix):
            // a cache-write failure reports instead of crashing.
            val uri = withContext(Dispatchers.IO) {
                if (real != null) {
                    Exporter.writeShareFile(context, real.first, real.second)
                } else {
                    Exporter.writeShareFile(
                        context, Exporter.XLSX_NAME,
                        com.saiteja.reporttashvika.data.XlsxWriter.build(fullEntries()),
                    )
                }
            }
            if (uri == null) {
                result = "Share failed" to "The file could not be prepared for sharing. Try Download instead."
            } else {
                Exporter.launchShare(
                    context, uri,
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    if (real != null) "Share sheet file" else "Share weekly report",
                )
            }
            running = null
            onChanged()
        }
    }

    fun runSync() {
        if (running != null) return
        running = "sync"
        scope.launch {
            val message = withContext(Dispatchers.IO) { SyncEngine.syncNow(context, profile) }
            result = "Sync" to message
            running = null
            onChanged()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Text(
            "Export & share", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Rb.Text,
            modifier = Modifier.padding(top = 14.dp),
        )
        Spacer(Modifier.height(12.dp))

        // --- connected sheet card ---
        RbCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = if (connected) Rb.StatusComplete else Rb.Danger,
                    modifier = Modifier.padding(end = 10.dp),
                )
                Column {
                    Text(
                        "Weekly Report - Employee",
                        fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Rb.Text,
                    )
                    Text(
                        when {
                            !connected -> "Not connected — check the Sheet ID in Settings."
                            lastSync > 0 -> "Connected · Last synced " + Instant.ofEpochMilli(lastSync)
                                .atZone(ZoneId.systemDefault())
                                .format(DateTimeFormatter.ofPattern("d MMM, h:mm a"))
                            else -> "Connected"
                        },
                        color = Rb.Muted, fontSize = 12.sp,
                    )
                }
            }
        }

        // No preview table (removed in v1.0.4 on the user's
        // instruction) — the sheet card above and the actions below
        // are the whole screen.
        Spacer(Modifier.height(16.dp))
        RbLabel("Actions")
        Spacer(Modifier.height(6.dp))

        // --- actions card ---
        RbCard {
            RbActionRow(
                icon = RbDownloadIcon,
                title = "Download Sheet (Excel)",
                subtitle = "Save the actual Google Sheet file to Downloads",
                busy = running == "download",
                enabled = running == null,
                onClick = ::runDownload,
            )
            HorizontalDivider(color = Rb.Border)
            RbActionRow(
                icon = Icons.Filled.Email,
                title = "Email Sheet File",
                subtitle = "Open your mail app with the Excel file attached",
                busy = running == "email",
                enabled = running == null,
                onClick = { if (running == null) emailWeekPicker = true },
            )
            HorizontalDivider(color = Rb.Border)
            RbActionRow(
                icon = Icons.Filled.Share,
                title = "Share Sheet File",
                subtitle = "Send the Excel file to any app",
                busy = running == "share",
                enabled = running == null,
                onClick = ::runShare,
            )
            HorizontalDivider(color = Rb.Border)
            RbActionRow(
                icon = Icons.Filled.Refresh,
                title = "Sync Now",
                subtitle = "Push and pull the latest sheet changes",
                busy = running == "sync",
                enabled = running == null,
                onClick = ::runSync,
            )
            HorizontalDivider(color = Rb.Border)
            RbActionRow(
                icon = RbOpenInNewIcon,
                title = "Open Sheet",
                subtitle = "Open the Google Sheet directly to view it",
                busy = false,
                enabled = running == null,
                onClick = {
                    // Refresh first so a backend relink opens
                    // the current sheet immediately.
                    if (running == null) {
                        running = "openSheet"
                        scope.launch {
                            withContext(Dispatchers.IO) { SyncEngine.syncNow(context, profile) }
                            running = null
                            val sheetUrl = SettingsStore(context).sheetUrl
                            if (sheetUrl.isEmpty()) {
                                result = "Sheet not ready" to
                                    "Your sheet link arrives after the first sync."
                            } else {
                                val intent = Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse(sheetUrl),
                                )
                                runCatching { context.startActivity(intent) }
                                    .onFailure {
                                        result = "Could not open" to
                                            "No browser or Sheets app could open the sheet link."
                                    }
                            }
                        }
                    }
                },
            )
        }
        Spacer(Modifier.height(24.dp))
    }

    result?.let { (title, message) ->
        RbResultDialog(title = title, message = message, onDismiss = { result = null })
    }

    if (emailWeekPicker) {
        val thisMonday = ReportLogic.mondayOf(LocalDate.now())
        RbChoiceDialog(
            title = "Mail for which week?",
            choices = listOf(
                RbChoice("last", "Last week", ReportLogic.mailWeekRange(thisMonday.minusWeeks(1))),
                RbChoice("this", "This week", ReportLogic.mailWeekRange(thisMonday)),
                RbChoice("next", "Next week", ReportLogic.mailWeekRange(thisMonday.plusWeeks(1))),
            ),
            selected = "this",
            onPick = { choice ->
                emailWeekPicker = false
                runEmail(
                    when (choice.value) {
                        "last" -> thisMonday.minusWeeks(1)
                        "next" -> thisMonday.plusWeeks(1)
                        else -> thisMonday
                    },
                )
            },
            onDismiss = { emailWeekPicker = false },
        )
    }
}
