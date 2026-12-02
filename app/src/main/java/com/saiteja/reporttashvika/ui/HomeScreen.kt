package com.saiteja.reporttashvika.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saiteja.reporttashvika.data.Entry
import com.saiteja.reporttashvika.data.ReportDb
import com.saiteja.reporttashvika.data.SettingsStore
import com.saiteja.reporttashvika.data.StorageSync
import com.saiteja.reporttashvika.logic.ReportLogic
import com.saiteja.reporttashvika.sync.SyncEngine
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Filter chip with a long-press dropdown (v1.0.10, on the user's
 * instruction): tap applies the chip's filter, long-press opens a
 * menu of the remaining options in its family (priorities or
 * statuses) and the chip takes the picked value as its label.
 * Styled to match the Material FilterChips used before.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RbFilterChip(
    label: String,
    selected: Boolean,
    showArrow: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) Rb.Primary else Rb.Surface)
            .border(
                1.dp,
                if (selected) Rb.Primary else Rb.Border,
                RoundedCornerShape(8.dp),
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label, fontSize = 14.sp,
            color = if (selected) Color.White else Rb.Text,
        )
        if (showArrow) {
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = "More options — long-press",
                tint = if (selected) Color.White else Rb.Muted,
                modifier = Modifier.size(16.dp).padding(start = 2.dp),
            )
        }
    }
}

/**
 * Home / weekly dashboard: premium gradient header band (title,
 * sync button with pending count, status line), week selector,
 * filter chips, task cards and the Sunday/holiday/Special rows.
 * Single profile (Employee) since v1.0.1 — no profile switcher.
 * No progress stats anywhere (the user had the Home progress card
 * removed in v1.0.1 and the whole Progress page removed in
 * v1.0.15 — do not re-add either).
 */
@Composable
fun HomeScreen(
    context: android.content.Context,
    db: ReportDb,
    settings: SettingsStore,
    profile: String,
    version: Int,
    onEditTask: (Entry) -> Unit,
    onChanged: () -> Unit,
) {
    var monday by remember { mutableStateOf(ReportLogic.mondayOf(LocalDate.now())) }
    // Two filter families (v1.0.10): a priority and a status, each
    // picked from its chip's long-press dropdown. Null = no filter
    // in that family. The chips keep their familiar default labels
    // (High / In Progress) until the user picks another value.
    var priorityFilter by remember { mutableStateOf<String?>(null) }
    var statusFilter by remember { mutableStateOf<String?>(null) }
    var syncMsg by remember { mutableStateOf("") }
    // Task-details popup (v1.0.17): a single tap on a task row
    // opens this read-only popup; the edit form opens only from
    // the popup's "Edit task" button. Markers keep tap-to-edit.
    var detailsEntry by remember { mutableStateOf<Entry?>(null) }
    val scope = rememberCoroutineScope()
    var storageTick by remember { mutableStateOf(0) }
    val storagePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            } catch (_: Exception) {
            }
            settings.storageTreeUri = uri.toString()
            storageTick++
            scope.launch {
                withContext(Dispatchers.IO) { StorageSync.writeLive(context) }
                onChanged()
            }
        }
    }

    // Day markers (Sundays/holidays/Special days) come only from the
    // Sheet or from the user adding one — the app never creates them
    // on its own.

    val weekEntries = remember(version, monday, profile) { db.week(profile, monday) }
    val tasks = weekEntries.filter { it.isTask }
    val pending = remember(version, profile) { db.pendingCount(profile) }

    val visible = remember(weekEntries, priorityFilter, statusFilter) {
        weekEntries.filter { e ->
            e.isMarker || (
                (priorityFilter == null || e.priority == priorityFilter) &&
                    (statusFilter == null || e.status == statusFilter)
                )
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        // --- premium gradient header band (v1.0.4): title, sync
        // button with pending badge, one status line. No progress
        // stats here — he removed them from the app entirely. ---
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
                .shadow(4.dp, RoundedCornerShape(16.dp))
                .clip(RoundedCornerShape(16.dp))
                .background(Rb.headerBrush())
                .padding(horizontal = 14.dp, vertical = 9.dp),
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text((settings.employeeName.ifBlank { "Report Tashvika" }.uppercase() + " DAILY REPORT"), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Spacer(Modifier.weight(1f))
                    BadgedBox(
                        badge = {
                            if (pending > 0) Badge(containerColor = Rb.Accent)
                        },
                    ) {
                        IconButton(onClick = {
                            if (syncMsg == "Syncing…") return@IconButton
                            syncMsg = "Syncing…"
                            scope.launch {
                                val msg = withContext(Dispatchers.IO) {
                                    SyncEngine.syncNow(context, profile)
                                }
                                syncMsg = msg
                                onChanged()
                            }
                        }) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Sync now", tint = Color.White)
                        }
                    }
                }
                Text(
                    when {
                        syncMsg.isNotEmpty() -> syncMsg
                        pending > 0 -> "Changes waiting to sync"
                        else -> "All changes synced"
                    },
                    color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp,
                )
            }
        }

        val storageOn = remember(storageTick, version) { settings.storageEnabled }
        if (!storageOn) {
            Spacer(Modifier.height(8.dp))
            RbCard {
                Text(
                    "Storage live file is off",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Rb.Text,
                )
                Text(
                    "Create a Report Tashvika folder in phone storage to keep your live Excel file and backups there.",
                    color = Rb.Muted,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(8.dp))
                androidx.compose.material3.Button(
                    onClick = { storagePicker.launch(null) },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Rb.Primary),
                ) { Text("Enable storage folder") }
            }
        }

        Spacer(Modifier.height(8.dp))

        // --- week selector (slimmed in v1.0.10 with the header
        // band, at the user's instruction, so the full week's list
        // fits on screen) ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Rb.Surface)
                .border(1.dp, Rb.Border, RoundedCornerShape(10.dp))
                .padding(horizontal = 4.dp, vertical = 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { monday = monday.minusWeeks(1) },
                modifier = Modifier.size(36.dp),
            ) {
                Icon(Icons.Filled.KeyboardArrowLeft, contentDescription = "Previous week", tint = Rb.Muted)
            }
            Text(
                ReportLogic.weekLabel(monday),
                modifier = Modifier.weight(1f),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = Rb.Text,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            IconButton(
                onClick = { monday = monday.plusWeeks(1) },
                modifier = Modifier.size(36.dp),
            ) {
                Icon(Icons.Filled.KeyboardArrowRight, contentDescription = "Next week", tint = Rb.Muted)
            }
        }

        Spacer(Modifier.height(8.dp))

        // --- filter chips (v1.0.10): All resets both families.
        // The priority and status chips apply their shown value on
        // tap (tap again to clear) and open a dropdown of the
        // remaining values on long-press — Low, Normal, Not
        // Started and Deferred are all reachable now. ---
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RbFilterChip(
                label = "All",
                selected = priorityFilter == null && statusFilter == null,
                showArrow = false,
                onClick = { priorityFilter = null; statusFilter = null },
            )
            var priorityMenu by remember { mutableStateOf(false) }
            Box {
                RbFilterChip(
                    label = priorityFilter ?: Entry.PRIORITY_HIGH,
                    selected = priorityFilter != null,
                    showArrow = true,
                    onClick = {
                        priorityFilter =
                            if (priorityFilter == (priorityFilter ?: Entry.PRIORITY_HIGH)) null
                            else priorityFilter ?: Entry.PRIORITY_HIGH
                    },
                    onLongClick = { priorityMenu = true },
                )
                DropdownMenu(expanded = priorityMenu, onDismissRequest = { priorityMenu = false }) {
                    for (p in Entry.PRIORITIES) {
                        DropdownMenuItem(
                            text = { Text(p) },
                            onClick = { priorityFilter = p; priorityMenu = false },
                        )
                    }
                }
            }
            var statusMenu by remember { mutableStateOf(false) }
            Box {
                RbFilterChip(
                    label = statusFilter ?: Entry.STATUS_IN_PROGRESS,
                    selected = statusFilter != null,
                    showArrow = true,
                    onClick = {
                        statusFilter =
                            if (statusFilter == (statusFilter ?: Entry.STATUS_IN_PROGRESS)) null
                            else statusFilter ?: Entry.STATUS_IN_PROGRESS
                    },
                    onLongClick = { statusMenu = true },
                )
                DropdownMenu(expanded = statusMenu, onDismissRequest = { statusMenu = false }) {
                    for (s in Entry.STATUSES) {
                        DropdownMenuItem(
                            text = { Text(s) },
                            onClick = { statusFilter = s; statusMenu = false },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // --- the week's rows ---
        if (tasks.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                Text("No tasks yet this week. Tap + to add one.", color = Rb.Muted, fontSize = 14.sp)
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(visible, key = { it.id }) { entry ->
                // animateItem (v1.0.6): rows glide when the list
                // changes instead of snapping.
                Box(modifier = Modifier.animateItem()) {
                    if (entry.isMarker) {
                        MarkerRow(entry) { onEditTask(entry) }
                    } else {
                        TaskCard(entry) { detailsEntry = entry }
                    }
                }
            }
            item { Spacer(Modifier.height(84.dp)) } // room for the FAB
        }
    }

    detailsEntry?.let { entry ->
        TaskDetailsDialog(
            entry = entry,
            onEdit = { detailsEntry = null; onEditTask(entry) },
            onDismiss = { detailsEntry = null },
        )
    }
}
