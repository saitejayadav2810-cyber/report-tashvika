package com.saiteja.reporttashvika.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saiteja.reporttashvika.data.ReportDb
import com.saiteja.reporttashvika.data.SettingsStore
import com.saiteja.reporttashvika.data.StorageSync
import com.saiteja.reporttashvika.logic.AuthLogic
import com.saiteja.reporttashvika.sync.AuthApi
import com.saiteja.reporttashvika.sync.SyncEngine
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings for the logged-in employee: account, own-sheet access,
 * key change, sync and appearance. No sheet ID, token or backend
 * URL is shown in normal use — the backend routes by employee
 * ID + key. A backend override stays under Advanced for
 * contributors testing their own deployment.
 */
@Composable
fun SettingsScreen(
    db: ReportDb,
    settings: SettingsStore,
    profile: String,
    version: Int,
    onChanged: () -> Unit,
    onLogout: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var picker by remember { mutableStateOf<String?>(null) }
    var pendingTheme by remember { mutableStateOf<String?>(null) }
    var pendingMode by remember { mutableStateOf<String?>(null) }
    var changeKeyOpen by remember { mutableStateOf(false) }
    var logoutOpen by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<String, String>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var endpointOverride by remember { mutableStateOf(settings.endpointOverride) }
    var storageTick by remember { mutableStateOf(0) }
    val storagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            } catch (_: Exception) {
            }
            settings.storageTreeUri = uri.toString()
            storageTick++
            scope.launch {
                val ok = withContext(Dispatchers.IO) { StorageSync.writeLive(context) }
                result = "Storage folder" to if (ok) {
                    "Live file saved in your Report Tashvika folder."
                } else {
                    settings.storageLastError.ifBlank { "Could not write the live file." }
                }
                onChanged()
            }
        }
    }

    LaunchedEffect(picker, pendingTheme, pendingMode) {
        if (picker == null) {
            pendingTheme?.let {
                settings.themeMode = it
                pendingTheme = null
                onChanged()
            }
            pendingMode?.let {
                settings.syncMode = it
                pendingMode = null
                onChanged()
            }
        }
    }

    val pending = remember(version, profile) { db.pendingCount(profile) }
    val lastSync = settings.lastSyncAt

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Text(
            "Settings",
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = Rb.Text,
            modifier = Modifier.padding(top = 14.dp),
        )
        Spacer(Modifier.height(14.dp))

        RbLabel("Account")
        Spacer(Modifier.height(6.dp))
        RbCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = Rb.StatusComplete,
                    modifier = Modifier.padding(end = 10.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        settings.employeeName.ifBlank { "Employee" },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Rb.Text,
                    )
                    Text(
                        "${settings.employeeId} · ${settings.mobile}",
                        color = Rb.Muted,
                        fontSize = 12.sp,
                    )
                    Text(
                        if (settings.isAdmin) "Admin account" else "Employee account",
                        color = Rb.Muted,
                        fontSize = 12.sp,
                    )
                }
                RbChip(
                    settings.role,
                    if (settings.isAdmin) Rb.PrimaryText else Rb.Muted,
                )
            }
            HorizontalDivider(color = Rb.Border, modifier = Modifier.padding(vertical = 8.dp))
            RbSettingRow(label = "Open my Sheet", value = "Open") {
                if (settings.sheetUrl.isBlank()) {
                    result = "Open my Sheet" to "Sheet link arrives after the first sync."
                } else {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(settings.sheetUrl)))
                    }.onFailure {
                        result = "Could not open" to "No browser or Sheets app could open the sheet link."
                    }
                }
            }
            RbSettingRow(label = "Change key", value = "Change") { changeKeyOpen = true }
            Text(
                "Forgot your key? Ask an admin to reset it. After a reset, set your own key here.",
                color = Rb.Muted,
                fontSize = 12.sp,
            )
        }

        Spacer(Modifier.height(16.dp))
        RbLabel("Sync")
        Spacer(Modifier.height(6.dp))
        RbCard {
            RbSettingRow(
                label = "Sync mode",
                value = if (settings.syncMode == SettingsStore.MODE_MANUAL) "Manual" else "Auto",
                onClick = { picker = "mode" },
            )
            Text(
                "Auto syncs both ways on every save, on app launch, and every 45 seconds while the app is open.",
                color = Rb.Muted,
                fontSize = 12.sp,
            )
            HorizontalDivider(color = Rb.Border, modifier = Modifier.padding(vertical = 10.dp))
            Text(
                if (pending == 0) "No pending changes" else "Changes waiting to sync",
                fontSize = 14.sp,
                color = Rb.Text,
            )
            Text(
                if (lastSync > 0) {
                    "Last synced " + Instant.ofEpochMilli(lastSync)
                        .atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern("d MMM, h:mm a"))
                } else {
                    "Never synced"
                },
                color = Rb.Muted,
                fontSize = 12.sp,
            )
            if (settings.lastSyncError.isNotEmpty()) {
                Text(settings.lastSyncError, color = Rb.Danger, fontSize = 12.sp)
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    if (busy) return@Button
                    busy = true
                    scope.launch {
                        val message = withContext(Dispatchers.IO) {
                            SyncEngine.syncNow(context, profile)
                        }
                        busy = false
                        result = "Sync" to message
                        onChanged()
                    }
                },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Rb.Primary),
            ) { Text(if (busy) "Syncing…" else "Sync Now") }
        }

        Spacer(Modifier.height(16.dp))
        RbLabel("Storage folder")
        Spacer(Modifier.height(6.dp))
        RbCard {
            val storageOn = remember(storageTick, version) { settings.storageEnabled }
            Text(
                if (storageOn) "Live file is on" else "Live file is off",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = Rb.Text,
            )
            Text(
                "Pick or create a folder named Report Tashvika in phone storage. The app keeps your live Excel file and backups there. Edits to the live file sync back here and to your sheet.",
                color = Rb.Muted,
                fontSize = 12.sp,
            )
            if (settings.storageLastError.isNotEmpty()) {
                Text(settings.storageLastError, color = Rb.Danger, fontSize = 12.sp)
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { storagePicker.launch(null) },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Rb.Primary),
            ) { Text(if (storageOn) "Change storage folder" else "Enable storage folder") }
            if (storageOn) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        if (busy) return@OutlinedButton
                        busy = true
                        scope.launch {
                            val message = withContext(Dispatchers.IO) { StorageSync.backupNow(context) }
                            busy = false
                            result = "Backup" to message
                            onChanged()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Backup now") }
            }
        }

        Spacer(Modifier.height(16.dp))
        RbLabel("Appearance")
        Spacer(Modifier.height(6.dp))
        RbCard {
            RbSettingRow(
                label = "Theme",
                value = when (settings.themeMode) {
                    SettingsStore.THEME_LIGHT -> "Light"
                    SettingsStore.THEME_DARK -> "Dark"
                    else -> "System"
                },
                onClick = { picker = "theme" },
            )
        }

        Spacer(Modifier.height(16.dp))
        RbLabel("Column mapping")
        Spacer(Modifier.height(6.dp))
        RbCard {
            val rows = listOf(
                "A" to "TASK", "B" to "PRIORITY", "C" to "STATUS", "D" to "START DATE",
                "E" to "DUE DATE", "F" to "% COMPLETE", "G" to "(always empty)", "H" to "NOTES",
            )
            for ((col, name) in rows) {
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Text(col, modifier = Modifier.weight(0.3f), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Rb.PrimaryText)
                    Text(name, modifier = Modifier.weight(1f), fontSize = 13.sp, color = Rb.Text)
                }
            }
            Text(
                "Row 1 is the merged title \"To-do List\". Sunday and holiday rows are merged A:H with the yellow fill; Special rows are merged A:H with the light-orange fill.",
                color = Rb.Muted,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        Spacer(Modifier.height(16.dp))
        RbLabel("Advanced")
        Spacer(Modifier.height(6.dp))
        RbCard {
            Text(
                "Backend URL override for contributors. Leave empty to use this build's backend.",
                color = Rb.Muted,
                fontSize = 12.sp,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = endpointOverride,
                onValueChange = { endpointOverride = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Backend URL override") },
                singleLine = true,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    settings.endpointOverride = endpointOverride
                    result = "Settings saved" to "Backend override saved. Log in again if you changed the backend."
                    onChanged()
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save override") }
        }

        Spacer(Modifier.height(16.dp))
        OutlinedButton(
            onClick = { logoutOpen = true },
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) { Text("Log out", color = Rb.Danger) }
        Spacer(Modifier.height(24.dp))
    }

    when (picker) {
        "theme" -> RbChoiceDialog(
            title = "Theme",
            choices = listOf(
                RbChoice(SettingsStore.THEME_SYSTEM, "System", "Follow the phone's setting"),
                RbChoice(SettingsStore.THEME_LIGHT, "Light", "Always use the light theme"),
                RbChoice(SettingsStore.THEME_DARK, "Dark", "Always use the dark theme"),
            ),
            selected = settings.themeMode,
            onPick = { choice ->
                pendingTheme = choice.value
                picker = null
            },
            onDismiss = { picker = null },
        )
        "mode" -> RbChoiceDialog(
            title = "Sync mode",
            choices = listOf(
                RbChoice(SettingsStore.MODE_AUTO, "Auto", "Sync on save and on launch"),
                RbChoice(SettingsStore.MODE_MANUAL, "Manual", "Sync only from Sync Now"),
            ),
            selected = settings.syncMode,
            onPick = { choice ->
                pendingMode = choice.value
                picker = null
            },
            onDismiss = { picker = null },
        )
    }

    if (changeKeyOpen) {
        var currentKey by remember { mutableStateOf("") }
        var newKey by remember { mutableStateOf("") }
        var confirmKey by remember { mutableStateOf("") }
        var localError by remember { mutableStateOf("") }
        RbDialog(
            title = "Change key",
            onDismiss = { changeKeyOpen = false },
            confirmText = "Save key",
            onConfirm = {
                val validation = AuthLogic.changeKeyError(
                    currentKey,
                    newKey,
                    confirmKey,
                    settings.keyMinLength,
                )
                if (validation != null) {
                    localError = validation
                } else {
                    changeKeyOpen = false
                    busy = true
                    scope.launch {
                        val r = withContext(Dispatchers.IO) {
                            AuthApi.changeKey(context, currentKey, newKey)
                        }
                        busy = false
                        result = when (r) {
                            is AuthApi.Result.Ok -> "Key changed" to "Your new key is saved."
                            is AuthApi.Result.Err -> "Key change failed" to r.message
                        }
                        onChanged()
                    }
                }
            },
        ) {
            Column {
                OutlinedTextField(
                    value = currentKey,
                    onValueChange = { currentKey = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Current key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = newKey,
                    onValueChange = { newKey = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("New key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = confirmKey,
                    onValueChange = { confirmKey = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Confirm new key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                if (localError.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(localError, color = Rb.Danger, fontSize = 13.sp)
                }
            }
        }
    }

    if (logoutOpen) {
        RbDialog(
            title = "Log out?",
            onDismiss = { logoutOpen = false },
            confirmText = "Log out",
            onConfirm = {
                logoutOpen = false
                onLogout()
            },
        ) {
            Text(
                "Local rows on this phone will be cleared. Your sheet stays safe online.",
                color = Rb.Text,
                fontSize = 14.sp,
            )
        }
    }

    result?.let { (title, message) ->
        RbResultDialog(title = title, message = message, onDismiss = { result = null })
    }
}
