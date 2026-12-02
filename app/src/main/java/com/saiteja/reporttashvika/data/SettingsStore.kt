package com.saiteja.reporttashvika.data

import android.content.Context
import android.content.pm.PackageManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.saiteja.reporttashvika.logic.AuthLogic
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Settings + login session in SharedPreferences.
 *
 * The employee key is encrypted with AES-GCM using an Android
 * Keystore key and is never logged. The backend endpoint comes
 * from the APK manifest meta-data (injected at build time, never
 * committed to the public repo); a Settings override is kept for
 * contributors testing their own deployment.
 *
 * No sheet ID or master token is stored: the backend routes
 * every request by employee ID + key to that employee's own
 * sheet, so the app never learns another employee's sheet.
 */
class SettingsStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext
        .getSharedPreferences("reporttashvika_settings", Context.MODE_PRIVATE)

    // ----- encrypted employee key -----

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return gen.generateKey()
    }

    /** Encrypted key text, or null when encryption failed. */
    private fun encrypt(plain: String): String? {
        if (plain.isEmpty()) return ""
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            Base64.encodeToString(cipher.iv + data, Base64.NO_WRAP)
        } catch (_: Throwable) {
            null
        }
    }

    private fun decrypt(stored: String?): String {
        if (stored.isNullOrEmpty()) return ""
        return try {
            val raw = Base64.decode(stored, Base64.NO_WRAP)
            val iv = raw.copyOfRange(0, 12)
            val data = raw.copyOfRange(12, raw.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(data), Charsets.UTF_8)
        } catch (_: Throwable) {
            ""
        }
    }

    var employeeKey: String
        get() = try {
            decrypt(prefs.getString("employee_key_enc", ""))
        } catch (_: Throwable) {
            ""
        }
        set(v) {
            try {
                if (v.isEmpty()) {
                    prefs.edit().putString("employee_key_enc", "").apply()
                    return
                }
                // An encryption failure keeps the previously saved
                // key instead of silently clearing it.
                val enc = encrypt(v) ?: return
                prefs.edit().putString("employee_key_enc", enc).apply()
            } catch (_: Throwable) {
                // Settings writes must never crash the caller.
            }
        }

    // ----- backend endpoint -----

    private fun manifestEndpoint(): String = try {
        val info = appContext.packageManager.getApplicationInfo(
            appContext.packageName,
            PackageManager.GET_META_DATA,
        )
        info.metaData?.getString(META_ENDPOINT)?.trim().orEmpty()
    } catch (_: Throwable) {
        ""
    }

    /** Effective endpoint: a contributor override wins, else the build's. */
    val endpointUrl: String
        get() {
            val override = prefs.getString("endpoint_override", "")?.trim().orEmpty()
            if (override.isNotEmpty()) return override
            val built = manifestEndpoint()
            return if (built == PLACEHOLDER) "" else built
        }

    var endpointOverride: String
        get() = prefs.getString("endpoint_override", "") ?: ""
        set(v) = prefs.edit().putString("endpoint_override", v.trim()).apply()

    // ----- login session -----

    var employeeId: String
        get() = prefs.getString("employee_id", "") ?: ""
        set(v) = prefs.edit().putString("employee_id", AuthLogic.normalizeEmployeeId(v)).apply()

    var employeeName: String
        get() = prefs.getString("employee_name", "") ?: ""
        set(v) = prefs.edit().putString("employee_name", v.trim()).apply()

    var designation: String
        get() = prefs.getString("designation", "") ?: ""
        set(v) = prefs.edit().putString("designation", v.trim()).apply()

    var mobile: String
        get() = prefs.getString("mobile", "") ?: ""
        set(v) = prefs.edit().putString("mobile", AuthLogic.normalizeMobile(v)).apply()

    var role: String
        get() = prefs.getString("role", AuthLogic.ROLE_EMPLOYEE) ?: AuthLogic.ROLE_EMPLOYEE
        set(v) = prefs.edit().putString("role", v).apply()

    /** Own sheet link, returned by the backend after key login. */
    var sheetUrl: String
        get() = prefs.getString("sheet_url", "") ?: ""
        set(v) = prefs.edit().putString("sheet_url", v.trim()).apply()

    var mustChangeKey: Boolean
        get() = prefs.getBoolean("must_change_key", false)
        set(v) = prefs.edit().putBoolean("must_change_key", v).apply()

    var keyMinLength: Int
        get() = prefs.getInt("key_min_length", AuthLogic.DEFAULT_KEY_MIN_LENGTH)
        set(v) = prefs.edit().putInt("key_min_length", v.coerceIn(4, 64)).apply()

    /** Last employee who used this phone, so a switch clears local rows. */
    var lastEmployeeId: String
        get() = prefs.getString("last_employee_id", "") ?: ""
        set(v) = prefs.edit().putString("last_employee_id", AuthLogic.normalizeEmployeeId(v)).apply()

    val isLoggedIn: Boolean
        get() = employeeId.isNotEmpty() && employeeKey.isNotEmpty()

    val isAdmin: Boolean
        get() = isLoggedIn && role == AuthLogic.ROLE_ADMIN

    /** Sync can run when logged in and the backend endpoint is known. */
    fun syncConfigured(profile: String = Entry.PROFILE_EMPLOYEE): Boolean =
        isLoggedIn && endpointUrl.isNotEmpty()

    /** Save a verified session from a backend login/signup response. */
    fun saveSession(
        employeeId: String,
        name: String,
        mobile: String,
        designation: String = "",
        role: String,
        sheetUrl: String,
        mustChangeKey: Boolean,
        keyMinLength: Int,
        key: String,
    ) {
        this.employeeId = employeeId
        this.employeeName = name
        this.mobile = mobile
        this.designation = designation
        this.role = role
        this.sheetUrl = sheetUrl
        this.mustChangeKey = mustChangeKey
        this.keyMinLength = keyMinLength
        this.employeeKey = key
    }

    /** Log out: session gone, theme/sync choices stay. */
    fun clearSession() {
        lastEmployeeId = employeeId
        employeeId = ""
        employeeName = ""
        mobile = ""
        role = AuthLogic.ROLE_EMPLOYEE
        sheetUrl = ""
        mustChangeKey = false
        storageLastHash = ""
        employeeKey = ""
        lastSyncError = ""
    }

    // ----- storage live file -----

    /** SAF tree URI of the user-picked "Report Tashvika" storage folder. */
    var storageTreeUri: String
        get() = prefs.getString("storage_tree_uri", "") ?: ""
        set(v) = prefs.edit().putString("storage_tree_uri", v.trim()).apply()

    /** Storage is automatic (Download/Report Tashvika); always on. */
    val storageEnabled: Boolean
        get() = true

    /** SHA-256 of the live file as last written by this app. */
    var storageLastHash: String
        get() = prefs.getString("storage_last_hash", "") ?: ""
        set(v) = prefs.edit().putString("storage_last_hash", v).apply()

    var storageLastBackupAt: Long
        get() = prefs.getLong("storage_last_backup_at", 0L)
        set(v) = prefs.edit().putLong("storage_last_backup_at", v).apply()

    var storageLastError: String
        get() = prefs.getString("storage_last_error", "") ?: ""
        set(v) = prefs.edit().putString("storage_last_error", v).apply()

    // ----- plain settings -----

    var syncMode: String // AUTO | MANUAL
        get() = prefs.getString("sync_mode", MODE_AUTO) ?: MODE_AUTO
        set(v) = prefs.edit().putString("sync_mode", v).apply()

    var themeMode: String // SYSTEM | LIGHT | DARK
        get() = prefs.getString("theme_mode", THEME_SYSTEM) ?: THEME_SYSTEM
        set(v) = prefs.edit().putString("theme_mode", v).apply()

    var lastSyncAt: Long
        get() = prefs.getLong("last_sync_at", 0L)
        set(v) = prefs.edit().putLong("last_sync_at", v).apply()

    var lastSyncError: String
        get() = prefs.getString("last_sync_error", "") ?: ""
        set(v) = prefs.edit().putString("last_sync_error", v).apply()

    companion object {
        private const val KEY_ALIAS = "reporttashvika_aes_key"
        private const val META_ENDPOINT = "com.saiteja.reporttashvika.ENDPOINT_URL"
        private const val PLACEHOLDER = "REPLACE_WITH_DEPLOYMENT_URL"
        const val MODE_AUTO = "AUTO"
        const val MODE_MANUAL = "MANUAL"
        const val THEME_SYSTEM = "SYSTEM"
        const val THEME_LIGHT = "LIGHT"
        const val THEME_DARK = "DARK"
    }
}
