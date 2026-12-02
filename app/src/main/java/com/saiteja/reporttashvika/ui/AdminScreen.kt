package com.saiteja.reporttashvika.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import com.saiteja.reporttashvika.data.SettingsStore
import com.saiteja.reporttashvika.logic.AuthLogic
import com.saiteja.reporttashvika.sync.AdminStateCache
import com.saiteja.reporttashvika.sync.AuthApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Admin controls, unlocked only for ADMIN logins. The backend
 * re-checks the admin role on every call, so this screen is a
 * convenience — never the security boundary. Admins can add
 * employees/admins, edit details, disable accounts, reset a
 * forgotten key to a temporary key (the employee then saves
 * their own key), open any employee sheet, and change the
 * signup/access settings.
 */
@Composable
fun AdminScreen(
    settings: SettingsStore,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(AdminStateCache.state) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<String, String>?>(null) }
    var editing by remember { mutableStateOf<AuthApi.EmployeeRow?>(null) }
    var resetting by remember { mutableStateOf<AuthApi.EmployeeRow?>(null) }
    var adding by remember { mutableStateOf(false) }

    fun apply(resultState: AuthApi.Result<AuthApi.AdminState>, success: String? = null) {
        busy = false
        when (resultState) {
            is AuthApi.Result.Ok -> {
                AdminStateCache.state = resultState.value
                state = resultState.value
                error = ""
                if (success != null) result = "Done" to success
                onChanged()
            }
            is AuthApi.Result.Err -> error = resultState.message
        }
    }

    fun load() {
        if (busy) return
        // With cached data on screen, refresh silently in the
        // background instead of blanking the tab.
        busy = state == null
        scope.launch {
            val r = withContext(Dispatchers.IO) { AuthApi.adminList(context) }
            apply(r)
        }
    }

    LaunchedEffect(Unit) { load() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Text(
            "Admin",
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = Rb.Text,
            modifier = Modifier.padding(top = 14.dp),
        )
        Text(
            "Logged in as ${settings.employeeName} (${settings.employeeId})",
            color = Rb.Muted,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(14.dp))

        if (error.isNotEmpty()) {
            Text(error, color = Rb.Danger, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
        }

        val current = state
        if (current == null) {
            RbCard {
                Text(if (busy) "Loading employees…" else "No admin data yet.", color = Rb.Text, fontSize = 14.sp)
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { load() },
                    colors = ButtonDefaults.buttonColors(containerColor = Rb.Primary),
                    shape = RoundedCornerShape(10.dp),
                ) { Text("Reload") }
            }
            Spacer(Modifier.height(24.dp))
            return@Column
        }

        RbLabel("App settings")
        Spacer(Modifier.height(6.dp))
        RbCard {
            SettingSwitch(
                label = "Open signup",
                subtitle = "Anyone with the app can create an account",
                checked = current.openSignup,
                enabled = !busy,
            ) { value ->
                busy = true
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        AuthApi.adminSetSettings(context, value, current.directSheetAccess, current.keyMinLength)
                    }
                    apply(r)
                }
            }
            SettingSwitch(
                label = "Direct sheet access",
                subtitle = "Employees can open and edit only their own sheet",
                checked = current.directSheetAccess,
                enabled = !busy,
            ) { value ->
                busy = true
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        AuthApi.adminSetSettings(context, current.openSignup, value, current.keyMinLength)
                    }
                    apply(r)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Minimum key length", fontSize = 15.sp, color = Rb.Text)
                    Text("Applies to new and changed keys", color = Rb.Muted, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        val next = (current.keyMinLength - 1).coerceAtLeast(4)
                        busy = true
                        scope.launch {
                            val r = withContext(Dispatchers.IO) {
                                AuthApi.adminSetSettings(context, current.openSignup, current.directSheetAccess, next)
                            }
                            apply(r)
                        }
                    },
                    enabled = !busy,
                ) { Text("-") }
                Text(
                    current.keyMinLength.toString(),
                    modifier = Modifier.padding(horizontal = 10.dp),
                    fontWeight = FontWeight.Bold,
                    color = Rb.Text,
                )
                OutlinedButton(
                    onClick = {
                        val next = (current.keyMinLength + 1).coerceAtMost(64)
                        busy = true
                        scope.launch {
                            val r = withContext(Dispatchers.IO) {
                                AuthApi.adminSetSettings(context, current.openSignup, current.directSheetAccess, next)
                            }
                            apply(r)
                        }
                    },
                    enabled = !busy,
                ) { Text("+") }
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                RbLabel("Employees")
                Text("Tap Edit to change role or access.", color = Rb.Muted, fontSize = 12.sp)
            }
            Button(
                onClick = { adding = true },
                colors = ButtonDefaults.buttonColors(containerColor = Rb.Primary),
                shape = RoundedCornerShape(10.dp),
            ) { Text("Add") }
        }
        Spacer(Modifier.height(6.dp))

        for (employee in current.employees) {
            RbCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(employee.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Rb.Text)
                        Text(
                            "${employee.employeeId} · ${employee.mobile}",
                            color = Rb.Muted,
                            fontSize = 12.sp,
                        )
                        if (employee.lastSyncAt.isNotBlank()) {
                            Text("Last sync: ${employee.lastSyncAt}", color = Rb.Muted, fontSize = 12.sp)
                        }
                    }
                    RbChip(
                        employee.role,
                        if (employee.role == AuthLogic.ROLE_ADMIN) Rb.PrimaryText else Rb.Muted,
                    )
                    Spacer(Modifier.padding(horizontal = 3.dp))
                    RbChip(
                        employee.status,
                        if (employee.status == "ACTIVE") Rb.StatusComplete else Rb.Danger,
                    )
                }
                if (employee.mustChangeKey) {
                    Spacer(Modifier.height(6.dp))
                    Text("Temporary key active — employee must set own key.", color = Rb.Muted, fontSize = 12.sp)
                }
                Spacer(Modifier.height(10.dp))
                Row {
                    OutlinedButton(
                        onClick = { editing = employee },
                        modifier = Modifier.weight(1f).height(42.dp),
                        shape = RoundedCornerShape(10.dp),
                    ) { Text("Edit", maxLines = 1, fontSize = 13.sp) }
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    OutlinedButton(
                        onClick = { resetting = employee },
                        modifier = Modifier.weight(1f).height(42.dp),
                        shape = RoundedCornerShape(10.dp),
                    ) { Text("Reset key", maxLines = 1, fontSize = 13.sp) }
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    OutlinedButton(
                        onClick = {
                            if (employee.sheetUrl.isBlank()) {
                                result = "Open sheet" to "Sheet link is not ready yet."
                            } else {
                                try {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(employee.sheetUrl)),
                                    )
                                } catch (_: Exception) {
                                    result = "Open sheet" to "No browser or Sheets app could open the sheet link."
                                }
                            }
                        },
                        modifier = Modifier.weight(1f).height(42.dp),
                        shape = RoundedCornerShape(10.dp),
                    ) { Text("Sheet", maxLines = 1, fontSize = 13.sp) }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        Spacer(Modifier.height(24.dp))
    }

    if (adding) {
        EmployeeDialog(
            title = "Add employee",
            initial = null,
            keyMinLength = state?.keyMinLength ?: settings.keyMinLength,
            onDismiss = { adding = false },
            onSave = { name, employeeId, mobile, designation, tempKey, role, _ ->
                adding = false
                busy = true
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        AuthApi.adminCreateEmployee(context, name, employeeId, mobile, designation, tempKey, role)
                    }
                    apply(r, "Share this temporary key with $name: $tempKey\nThey will set their own key after login.")
                }
            },
        )
    }

    editing?.let { employee ->
        EmployeeDialog(
            title = "Edit employee",
            initial = employee,
            keyMinLength = state?.keyMinLength ?: settings.keyMinLength,
            onDismiss = { editing = null },
            onSave = { name, _, mobile, designation, _, role, status ->
                editing = null
                busy = true
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        AuthApi.adminUpdateEmployee(context, employee.employeeId, name, mobile, designation, role, status)
                    }
                    apply(r, "Employee updated.")
                }
            },
        )
    }

    resetting?.let { employee ->
        var tempKey by remember(employee.employeeId) { mutableStateOf("") }
        var localError by remember(employee.employeeId) { mutableStateOf("") }
        RbDialog(
            title = "Reset key",
            onDismiss = { resetting = null },
            confirmText = "Save temporary key",
            onConfirm = {
                val validation = AuthLogic.keyError(tempKey, state?.keyMinLength ?: settings.keyMinLength)
                if (validation != null) {
                    localError = validation
                } else {
                    val target = employee
                    resetting = null
                    busy = true
                    scope.launch {
                        val r = withContext(Dispatchers.IO) {
                            AuthApi.adminResetKey(context, target.employeeId, tempKey)
                        }
                        apply(r, "Share this temporary key with ${target.name}: $tempKey\nThey will set their own key after login.")
                    }
                }
            },
        ) {
            Column {
                Text(
                    "Set a temporary key for ${employee.name}. Share it with them directly.",
                    color = Rb.Muted,
                    fontSize = 13.sp,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = tempKey,
                    onValueChange = { tempKey = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Temporary key") },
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

    result?.let { (title, message) ->
        RbResultDialog(title = title, message = message, onDismiss = { result = null })
    }
}

@Composable
private fun SettingSwitch(
    label: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, fontSize = 15.sp, color = Rb.Text)
            Text(subtitle, color = Rb.Muted, fontSize = 12.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun EmployeeDialog(
    title: String,
    initial: AuthApi.EmployeeRow?,
    keyMinLength: Int,
    onDismiss: () -> Unit,
    onSave: (name: String, employeeId: String, mobile: String, designation: String, tempKey: String, role: String, status: String) -> Unit,
) {
    var name by remember(initial?.employeeId) { mutableStateOf(initial?.name ?: "") }
    var employeeId by remember(initial?.employeeId) { mutableStateOf(initial?.employeeId ?: "") }
    var mobile by remember(initial?.employeeId) { mutableStateOf(initial?.mobile ?: "") }
    var designation by remember(initial?.employeeId) { mutableStateOf(initial?.designation ?: "") }
    var tempKey by remember(initial?.employeeId) { mutableStateOf("") }
    var role by remember(initial?.employeeId) { mutableStateOf(initial?.role ?: AuthLogic.ROLE_EMPLOYEE) }
    var status by remember(initial?.employeeId) { mutableStateOf(initial?.status ?: "ACTIVE") }
    var localError by remember(initial?.employeeId) { mutableStateOf("") }

    RbDialog(
        title = title,
        onDismiss = onDismiss,
        confirmText = "Save",
        onConfirm = {
            val validation = if (initial == null) {
                AuthLogic.signupError(name, employeeId, mobile, designation, tempKey, tempKey, keyMinLength)
            } else {
                AuthLogic.nameError(name) ?: AuthLogic.mobileError(mobile) ?: AuthLogic.designationError(designation)
            }
            if (validation != null) {
                localError = validation
            } else {
                onSave(name, employeeId, mobile, designation, tempKey, role, status)
            }
        },
    ) {
        Column {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Full name") },
                singleLine = true,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = employeeId,
                onValueChange = { employeeId = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Employee ID") },
                singleLine = true,
                enabled = initial == null,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = mobile,
                onValueChange = { mobile = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Mobile number") },
                singleLine = true,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = designation,
                onValueChange = { designation = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Designation") },
                singleLine = true,
            )
            if (initial == null) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = tempKey,
                    onValueChange = { tempKey = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Temporary key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
            }
            Spacer(Modifier.height(12.dp))
            Text("Role", color = Rb.Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Row {
                RoleButton("Employee", role == AuthLogic.ROLE_EMPLOYEE, Modifier.weight(1f)) {
                    role = AuthLogic.ROLE_EMPLOYEE
                }
                RoleButton("Admin", role == AuthLogic.ROLE_ADMIN, Modifier.weight(1f)) {
                    role = AuthLogic.ROLE_ADMIN
                }
            }
            if (initial != null) {
                Spacer(Modifier.height(10.dp))
                Text("Status", color = Rb.Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row {
                    RoleButton("Active", status == "ACTIVE", Modifier.weight(1f)) { status = "ACTIVE" }
                    RoleButton("Disabled", status == "DISABLED", Modifier.weight(1f)) { status = "DISABLED" }
                }
            }
            if (localError.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(localError, color = Rb.Danger, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun RoleButton(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    if (selected) {
        Button(
            onClick = onClick,
            modifier = modifier.padding(horizontal = 2.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Rb.Primary),
            shape = RoundedCornerShape(10.dp),
        ) { Text(text, fontSize = 13.sp) }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier.padding(horizontal = 2.dp),
            shape = RoundedCornerShape(10.dp),
        ) { Text(text, fontSize = 13.sp, color = Rb.Text) }
    }
}
