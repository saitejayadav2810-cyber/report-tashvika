package com.saiteja.reporttashvika.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saiteja.reporttashvika.data.SettingsStore
import com.saiteja.reporttashvika.logic.AuthLogic
import com.saiteja.reporttashvika.sync.AuthApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Login, open signup and first-admin setup. Signup needs only
 * name, employee ID, mobile and a self-created key; the backend
 * creates the employee's private sheet on signup. Forgot keys
 * are reset by an admin — there is no OTP path by design.
 */
@Composable
fun AuthScreen(
    settings: SettingsStore,
    onAuthenticated: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by rememberSaveable { mutableStateOf("login") } // login | signup | admin
    var name by rememberSaveable { mutableStateOf("") }
    var employeeId by rememberSaveable { mutableStateOf("") }
    var mobile by rememberSaveable { mutableStateOf("") }
    var key by rememberSaveable { mutableStateOf("") }
    var confirmKey by rememberSaveable { mutableStateOf("") }
    var setupCode by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun run(action: () -> AuthApi.Result<AuthApi.Session>) {
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            val result = withContext(Dispatchers.IO) { action() }
            busy = false
            when (result) {
                is AuthApi.Result.Ok -> onAuthenticated()
                is AuthApi.Result.Err -> error = result.message
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .shadow(4.dp, RoundedCornerShape(16.dp))
                .clip(RoundedCornerShape(16.dp))
                .background(Rb.headerBrush())
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Column {
                Text(
                    "REPORT TASHVIKA",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    "Your daily work report, saved to your own sheet.",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 12.sp,
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            ModeButton("Login", mode == "login", Modifier.weight(1f)) { mode = "login"; error = "" }
            Spacer(Modifier.height(0.dp))
            ModeButton("Sign up", mode == "signup", Modifier.weight(1f)) { mode = "signup"; error = "" }
            ModeButton("Admin setup", mode == "admin", Modifier.weight(1f)) { mode = "admin"; error = "" }
        }

        Spacer(Modifier.height(14.dp))
        RbCard {
            if (mode == "admin") {
                Text(
                    "First admin only. Enter the setup code from the backend script properties, then create the admin login.",
                    color = Rb.Muted,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(10.dp))
                AuthField(setupCode, { setupCode = it }, "Admin setup code", password = true)
                Spacer(Modifier.height(10.dp))
            }
            if (mode != "login") {
                AuthField(name, { name = it }, "Full name")
                Spacer(Modifier.height(10.dp))
            }
            AuthField(employeeId, { employeeId = it }, "Employee ID")
            Spacer(Modifier.height(10.dp))
            if (mode != "login") {
                AuthField(mobile, { mobile = it }, "Mobile number", keyboardType = KeyboardType.Phone)
                Spacer(Modifier.height(10.dp))
            }
            AuthField(
                key,
                { key = it },
                if (mode == "login") "Key" else "Create your key",
                password = true,
            )
            if (mode != "login") {
                Spacer(Modifier.height(10.dp))
                AuthField(confirmKey, { confirmKey = it }, "Confirm key", password = true)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Keep this key safe. If you forget it, ask an admin to reset it.",
                    color = Rb.Muted,
                    fontSize = 12.sp,
                )
            }
            if (error.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(error, color = Rb.Danger, fontSize = 13.sp)
            }
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    val min = settings.keyMinLength
                    val validation = when (mode) {
                        "login" -> AuthLogic.loginError(employeeId, key)
                        "admin" -> if (setupCode.isBlank()) {
                            "Enter the admin setup code."
                        } else {
                            AuthLogic.signupError(name, employeeId, mobile, key, confirmKey, min)
                        }
                        else -> AuthLogic.signupError(name, employeeId, mobile, key, confirmKey, min)
                    }
                    if (validation != null) {
                        error = validation
                        return@Button
                    }
                    when (mode) {
                        "login" -> run { AuthApi.login(context, employeeId, key) }
                        "admin" -> run {
                            AuthApi.adminSetup(context, setupCode, name, employeeId, mobile, key)
                        }
                        else -> run { AuthApi.signup(context, name, employeeId, mobile, key) }
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Rb.Primary),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(
                    when {
                        busy -> "Please wait…"
                        mode == "login" -> "Login"
                        mode == "admin" -> "Create admin login"
                        else -> "Create account"
                    },
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (mode == "login") {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Forgot your key? Ask an admin to reset it.",
                    color = Rb.Muted,
                    fontSize = 12.sp,
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun ModeButton(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    if (selected) {
        Button(
            onClick = onClick,
            modifier = modifier.padding(horizontal = 2.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Rb.Primary),
            shape = RoundedCornerShape(10.dp),
        ) { Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier.padding(horizontal = 2.dp),
            shape = RoundedCornerShape(10.dp),
        ) { Text(text, fontSize = 13.sp, color = Rb.Text) }
    }
}

@Composable
private fun AuthField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
    )
}

/**
 * Forced key change after an admin reset: the temporary key the
 * admin shared works once, then the employee saves their own key.
 */
@Composable
fun ChangeKeyScreen(
    settings: SettingsStore,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var currentKey by rememberSaveable { mutableStateOf("") }
    var newKey by rememberSaveable { mutableStateOf("") }
    var confirmKey by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(20.dp))
        Text("Set your own key", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Rb.Text)
        Spacer(Modifier.height(6.dp))
        Text(
            "Your key was reset by an admin. Enter the temporary key once, then save your own key.",
            color = Rb.Muted,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(14.dp))
        RbCard {
            AuthField(currentKey, { currentKey = it }, "Temporary key", password = true)
            Spacer(Modifier.height(10.dp))
            AuthField(newKey, { newKey = it }, "New key", password = true)
            Spacer(Modifier.height(10.dp))
            AuthField(confirmKey, { confirmKey = it }, "Confirm new key", password = true)
            if (error.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(error, color = Rb.Danger, fontSize = 13.sp)
            }
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    if (busy) return@Button
                    val validation = AuthLogic.changeKeyError(
                        currentKey,
                        newKey,
                        confirmKey,
                        settings.keyMinLength,
                    )
                    if (validation != null) {
                        error = validation
                        return@Button
                    }
                    busy = true
                    error = ""
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            AuthApi.changeKey(context, currentKey, newKey)
                        }
                        busy = false
                        when (result) {
                            is AuthApi.Result.Ok -> onDone()
                            is AuthApi.Result.Err -> error = result.message
                        }
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Rb.Primary),
                shape = RoundedCornerShape(12.dp),
            ) { Text(if (busy) "Saving…" else "Save my key", fontWeight = FontWeight.SemiBold) }
        }
        Spacer(Modifier.height(24.dp))
    }
}
