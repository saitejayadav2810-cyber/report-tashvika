package com.saiteja.reporttashvika.sync

import android.content.Context
import com.saiteja.reporttashvika.data.SettingsStore
import com.saiteja.reporttashvika.logic.AuthLogic
import org.json.JSONArray
import org.json.JSONObject

/**
 * Account calls to the Report Tashvika backend (apps-script/Code.gs).
 * Every call is blocking — call off the main thread. The backend
 * checks the employee ID + key on every request and routes to
 * that employee's own sheet; admin calls additionally require an
 * ADMIN role on the server side, never just in the app.
 */
object AuthApi {

    data class Session(
        val employeeId: String,
        val name: String,
        val mobile: String,
        val role: String,
        val sheetUrl: String,
        val mustChangeKey: Boolean,
        val keyMinLength: Int,
    )

    data class EmployeeRow(
        val employeeId: String,
        val name: String,
        val mobile: String,
        val role: String,
        val status: String,
        val sheetUrl: String,
        val mustChangeKey: Boolean,
        val lastSyncAt: String,
    )

    data class AdminState(
        val employees: List<EmployeeRow>,
        val openSignup: Boolean,
        val directSheetAccess: Boolean,
        val keyMinLength: Int,
    )

    sealed interface Result<out T> {
        data class Ok<T>(val value: T) : Result<T>
        data class Err(val message: String) : Result<Nothing>
    }

    private fun endpoint(settings: SettingsStore): String? =
        settings.endpointUrl.ifBlank { null }

    private fun call(context: Context, body: JSONObject): Result<JSONObject> {
        val settings = SettingsStore(context)
        val url = endpoint(settings)
            ?: return Result.Err("App backend is not configured in this build.")
        if (!SyncEngine.isOnline(context)) return Result.Err("No internet connection.")
        val text = try {
            SyncEngine.postJson(url, body.toString())
        } catch (t: Throwable) {
            return Result.Err(t.message ?: "Network error")
        }
        val json = try {
            JSONObject(text.trim())
        } catch (_: Exception) {
            return Result.Err("Backend returned a web page, not data. Check the deployment access is Anyone.")
        }
        if (json.optString("status") != "ok") {
            return Result.Err(
                json.optString("message", json.optString("code", "unknown error")),
            )
        }
        return Result.Ok(json)
    }

    private fun sessionFrom(json: JSONObject): Session {
        val s = json.optJSONObject("session") ?: JSONObject()
        val settings = json.optJSONObject("settings") ?: JSONObject()
        return Session(
            employeeId = s.optString("employeeId"),
            name = s.optString("name"),
            mobile = s.optString("mobile"),
            role = s.optString("role", AuthLogic.ROLE_EMPLOYEE),
            sheetUrl = s.optString("sheetUrl"),
            mustChangeKey = s.optBoolean("mustChangeKey", false),
            keyMinLength = settings.optInt("keyMinLength", AuthLogic.DEFAULT_KEY_MIN_LENGTH),
        )
    }

    private fun save(context: Context, session: Session, key: String) {
        SettingsStore(context).saveSession(
            employeeId = session.employeeId,
            name = session.name,
            mobile = session.mobile,
            role = session.role,
            sheetUrl = session.sheetUrl,
            mustChangeKey = session.mustChangeKey,
            keyMinLength = session.keyMinLength,
            key = key,
        )
    }

    fun signup(
        context: Context,
        name: String,
        employeeId: String,
        mobile: String,
        key: String,
    ): Result<Session> {
        val body = JSONObject()
            .put("action", "signup")
            .put("name", name.trim())
            .put("employeeId", AuthLogic.normalizeEmployeeId(employeeId))
            .put("mobile", AuthLogic.normalizeMobile(mobile))
            .put("key", key)
        return when (val r = call(context, body)) {
            is Result.Err -> r
            is Result.Ok -> {
                val session = sessionFrom(r.value)
                save(context, session, key)
                Result.Ok(session)
            }
        }
    }

    fun login(context: Context, employeeId: String, key: String): Result<Session> {
        val body = JSONObject()
            .put("action", "login")
            .put("employeeId", AuthLogic.normalizeEmployeeId(employeeId))
            .put("key", key)
        return when (val r = call(context, body)) {
            is Result.Err -> r
            is Result.Ok -> {
                val session = sessionFrom(r.value)
                save(context, session, key)
                Result.Ok(session)
            }
        }
    }

    /**
     * First-admin claim: the setup code lives only in the backend
     * project's script properties (owner-only). The claim creates
     * the first ADMIN and links the owner's existing ReportBuddy
     * sheet when the backend was set up with it.
     */
    fun adminSetup(
        context: Context,
        setupCode: String,
        name: String,
        employeeId: String,
        mobile: String,
        key: String,
    ): Result<Session> {
        val body = JSONObject()
            .put("action", "adminSetup")
            .put("setupCode", setupCode.trim())
            .put("name", name.trim())
            .put("employeeId", AuthLogic.normalizeEmployeeId(employeeId))
            .put("mobile", AuthLogic.normalizeMobile(mobile))
            .put("key", key)
        return when (val r = call(context, body)) {
            is Result.Err -> r
            is Result.Ok -> {
                val session = sessionFrom(r.value)
                save(context, session, key)
                Result.Ok(session)
            }
        }
    }

    fun changeKey(context: Context, currentKey: String, newKey: String): Result<Session> {
        val settings = SettingsStore(context)
        val body = JSONObject()
            .put("action", "changeKey")
            .put("employeeId", settings.employeeId)
            .put("key", currentKey)
            .put("newKey", newKey)
        return when (val r = call(context, body)) {
            is Result.Err -> r
            is Result.Ok -> {
                val session = sessionFrom(r.value)
                save(context, session, newKey)
                Result.Ok(session)
            }
        }
    }

    private fun adminBody(context: Context, action: String): JSONObject {
        val settings = SettingsStore(context)
        return JSONObject()
            .put("action", action)
            .put("employeeId", settings.employeeId)
            .put("key", settings.employeeKey)
    }

    private fun adminStateFrom(json: JSONObject): AdminState {
        val arr: JSONArray = json.optJSONArray("employees") ?: JSONArray()
        val employees = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            EmployeeRow(
                employeeId = o.optString("employeeId"),
                name = o.optString("name"),
                mobile = o.optString("mobile"),
                role = o.optString("role", AuthLogic.ROLE_EMPLOYEE),
                status = o.optString("status", "ACTIVE"),
                sheetUrl = o.optString("sheetUrl"),
                mustChangeKey = o.optBoolean("mustChangeKey", false),
                lastSyncAt = o.optString("lastSyncAt"),
            )
        }
        val settings = json.optJSONObject("settings") ?: JSONObject()
        return AdminState(
            employees = employees,
            openSignup = settings.optBoolean("openSignup", true),
            directSheetAccess = settings.optBoolean("directSheetAccess", true),
            keyMinLength = settings.optInt("keyMinLength", AuthLogic.DEFAULT_KEY_MIN_LENGTH),
        )
    }

    fun adminList(context: Context): Result<AdminState> =
        when (val r = call(context, adminBody(context, "adminList"))) {
            is Result.Err -> r
            is Result.Ok -> Result.Ok(adminStateFrom(r.value))
        }

    fun adminCreateEmployee(
        context: Context,
        name: String,
        employeeId: String,
        mobile: String,
        tempKey: String,
        role: String,
    ): Result<AdminState> {
        val body = adminBody(context, "adminCreateEmployee")
            .put("name", name.trim())
            .put("newEmployeeId", AuthLogic.normalizeEmployeeId(employeeId))
            .put("mobile", AuthLogic.normalizeMobile(mobile))
            .put("tempKey", tempKey)
            .put("role", role)
        return when (val r = call(context, body)) {
            is Result.Err -> r
            is Result.Ok -> Result.Ok(adminStateFrom(r.value))
        }
    }

    fun adminUpdateEmployee(
        context: Context,
        employeeId: String,
        name: String,
        mobile: String,
        role: String,
        status: String,
    ): Result<AdminState> {
        val body = adminBody(context, "adminUpdateEmployee")
            .put("targetEmployeeId", AuthLogic.normalizeEmployeeId(employeeId))
            .put("name", name.trim())
            .put("mobile", AuthLogic.normalizeMobile(mobile))
            .put("role", role)
            .put("status", status)
        return when (val r = call(context, body)) {
            is Result.Err -> r
            is Result.Ok -> Result.Ok(adminStateFrom(r.value))
        }
    }

    fun adminResetKey(context: Context, employeeId: String, tempKey: String): Result<AdminState> {
        val body = adminBody(context, "adminResetKey")
            .put("targetEmployeeId", AuthLogic.normalizeEmployeeId(employeeId))
            .put("tempKey", tempKey)
        return when (val r = call(context, body)) {
            is Result.Err -> r
            is Result.Ok -> Result.Ok(adminStateFrom(r.value))
        }
    }

    fun adminSetSettings(
        context: Context,
        openSignup: Boolean,
        directSheetAccess: Boolean,
        keyMinLength: Int,
    ): Result<AdminState> {
        val body = adminBody(context, "adminSetSettings")
            .put("openSignup", openSignup)
            .put("directSheetAccess", directSheetAccess)
            .put("keyMinLength", keyMinLength)
        return when (val r = call(context, body)) {
            is Result.Err -> r
            is Result.Ok -> Result.Ok(adminStateFrom(r.value))
        }
    }
}
