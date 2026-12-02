package com.saiteja.reporttashvika.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.saiteja.reporttashvika.data.Entry
import com.saiteja.reporttashvika.data.ReportDb
import com.saiteja.reporttashvika.data.SettingsStore
import com.saiteja.reporttashvika.data.StorageSync
import com.saiteja.reporttashvika.logic.ReportLogic
import com.saiteja.reporttashvika.logic.SheetRowsParser
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONObject

/**
 * Sheet sync through the Report Tashvika Apps Script web app
 * (see apps-script/Code.gs). Every request carries the logged-in
 * employee ID + key; the backend checks them and routes to that
 * employee's own sheet. The app never sends or learns a sheet ID,
 * so one employee's app can never reach another employee's sheet.
 *
 * Model (v1.0.9): two-way. Every sync pulls first and merges with
 * ReportLogic.mergeTwoWay — Sheet-side additions, edits and
 * deletions flow into the app, while rows the phone has edited but
 * not yet synced (dirty) keep the phone's content — then pushes
 * the merged state when the phone has work pending (dirty rows or
 * deletion tombstones). An empty remote sheet never wipes local
 * data — local wins and is pushed up instead. A failed pull stops
 * the sync before any push, so a push can never clobber Sheet
 * edits the phone has not seen.
 */
object SyncEngine {

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "reporttashvika-sync").apply { isDaemon = true }
    }
    // Atomic guard (stable fix v1.0.21): check-and-set in one step,
    // so two sync entry points can never both pass the gate.
    private val running = AtomicBoolean(false)

    /**
     * Realtime UI hook (v1.0.8): MainActivity registers this so ANY
     * finished sync — including the silent background one — reloads
     * the screens from the database at once. Before this, a
     * background pull-merge changed the database but the screens
     * kept showing the pre-sync copy until something else refreshed
     * them, which read as "Home is not updating".
     */
    @Volatile var onSyncFinished: (() -> Unit)? = null

    private fun notifyFinished() {
        try {
            onSyncFinished?.invoke()
        } catch (_: Throwable) {
        }
    }

    fun isOnline(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Throwable) {
            false
        }
    }

    /** Fire-and-forget sync after a save / on launch (Auto mode only). */
    fun trigger(context: Context) {
        try {
            val app = context.applicationContext
            val settings = SettingsStore(app)
            if (settings.syncMode != SettingsStore.MODE_AUTO) return
            if (!settings.syncConfigured(Entry.PROFILE_EMPLOYEE)) return
            executor.execute {
                try {
                    syncAuto(app, Entry.PROFILE_EMPLOYEE)
                } catch (_: Throwable) {
                    // Background sync must never crash a caller.
                }
            }
        } catch (_: Throwable) {
        }
    }

    /** Blocking sync for the Sync Now / Push buttons. Returns a status line. */
    fun syncNow(context: Context, profile: String): String {
        val settings = SettingsStore(context)
        if (!settings.syncConfigured(profile)) {
            return "Log in first."
        }
        if (!isOnline(context)) return "No internet connection."
        return syncAuto(context.applicationContext, profile)
    }

    /** Blocking explicit push (Export screen's Push to Google Sheet). */
    fun pushNow(context: Context, profile: String): String {
        val settings = SettingsStore(context)
        if (!settings.syncConfigured(profile)) {
            return "Log in first."
        }
        if (!isOnline(context)) return "No internet connection."
        if (!running.compareAndSet(false, true)) return "Sync already running."
        return try {
            doPush(context.applicationContext, profile)
        } catch (t: Throwable) {
            val msg = t.message ?: "unknown error"
            settings.lastSyncError = msg
            "Sync failed: $msg"
        } finally {
            running.set(false)
            notifyFinished()
        }
    }

    /**
     * Download the REAL sheet file (the script's "exportXlsx" action —
     * Google's own export of the actual Sheet, with its formatting).
     * Blocking; call off the main thread. Null = failed (offline, not
     * configured, or a bad response) — callers fall back to the local
     * XLSX writer and say so.
     */
    fun fetchSheetExport(context: Context, profile: String): com.saiteja.reporttashvika.logic.SheetExport.ExportFile? {
        val settings = SettingsStore(context)
        if (!settings.syncConfigured(profile)) return null
        if (!isOnline(context)) return null
        val body = JSONObject()
            .put("employeeId", settings.employeeId)
            .put("key", settings.employeeKey)
            .put("action", "exportXlsx")
        val text = try {
            postJson(settings.endpointUrl, body.toString())
        } catch (_: Throwable) {
            return null
        }
        return com.saiteja.reporttashvika.logic.SheetExport.parseResponse(text)
    }

    // ---------- core ----------

    private fun syncAuto(context: Context, profile: String): String {
        if (!running.compareAndSet(false, true)) return "Sync already running."
        try {
            return syncAutoInner(context, profile)
        } catch (t: Throwable) {
            val msg = t.message ?: "unknown error"
            try {
                SettingsStore(context).lastSyncError = msg
            } catch (_: Throwable) {
            }
            return "Sync failed: $msg"
        } finally {
            running.set(false)
            notifyFinished()
        }
    }

    private fun syncAutoInner(context: Context, profile: String): String {
            val db = ReportDb.get(context)
            val settings = SettingsStore(context)
            // Two-way sync (v1.0.9): ALWAYS pull first and merge,
            // so Sheet-side additions, edits and deletions flow
            // into the app BEFORE anything is pushed — pushing
            // first would clobber Sheet edits with the phone's
            // older copy. If the pull fails, nothing is pushed
            // either; the error is reported and the next sync
            // retries. Tombstoned rows are filtered out so a
            // phone-side delete can never be resurrected.
            val raw = fetchRemote(context, profile) ?: return lastError(settings)
            val tombs = db.tombstones(profile)
            val fresh = if (tombs.isEmpty()) raw else raw.filterNot { db.isTombstoned(it, tombs) }
            // An empty Sheet never wipes the phone: push up instead.
            if (fresh.isEmpty() && db.count(profile) > 0) return doPush(context, profile)
            // Duplicate guard (v1.0.13): the removed Carry forward
            // button had multiplied identical rows on both sides
            // (the products task sat on 18 Nov ten times). Collapse
            // exact duplicates BEFORE the merge — otherwise the
            // merge would match one copy and re-add the rest as
            // "Sheet-side additions" — and force a push afterwards
            // so the Sheet is rewritten with single copies.
            val (keptLocal, droppedLocal) = ReportLogic.dedupeAll(db.all(profile))
            val (keptFresh, droppedFresh) = ReportLogic.dedupeAll(fresh)
            if (droppedLocal.isNotEmpty()) db.deleteIds(droppedLocal.map { it.id })
            val deduped = droppedLocal.any { it.sheetRow > 0 } || droppedFresh.isNotEmpty()
            val localAll = keptLocal
            val merged = ReportLogic.mergeTwoWay(localAll, keptFresh)
            // Safety net: a pull that would remove most of the
            // local copy is treated as a bad read — change nothing.
            if (merged.removed >= 3 && merged.removed > keptFresh.size) {
                settings.lastSyncError = "Sheet pull looked incomplete; nothing was changed."
                return lastError(settings)
            }
            // Stable fix (v1.0.21): rows edited while this sync
            // was merging keep their newer phone content — the
            // merge snapshot must never overwrite or delete them.
            val snapshotById = localAll.associateBy { it.id }
            val changedIds = db.all(profile)
                .filter { snapshotById[it.id]?.updatedAt != it.updatedAt }
                .map { it.id }
                .toSet()
            val mergedIds = merged.entries.map { it.id }.toSet()
            val removedIds = localAll
                .filter { it.id !in mergedIds && it.id !in changedIds }
                .map { it.id }
            if (removedIds.isNotEmpty()) db.deleteIds(removedIds)
            db.upsertAll(merged.entries.filter { it.id !in changedIds })
            // Phone-side work the merge kept (dirty rows, pending
            // deletions) pushes the merged state up to the Sheet —
            // and so does a dedupe that dropped rows, so the Sheet
            // is rewritten without its copies.
            if (deduped || db.pendingCount(profile) > 0 || tombs.isNotEmpty()) {
                return doPush(context, profile)
            }
            settings.lastSyncAt = System.currentTimeMillis()
            settings.lastSyncError = ""
            StorageSync.writeLive(context)
            return "Synced both ways: ${merged.added} new from the Sheet, ${merged.removed} removed."
    }

    private fun doPush(context: Context, profile: String): String {
        val db = ReportDb.get(context)
        val settings = SettingsStore(context)
        // Last-line duplicate guard (v1.0.13): whatever path a push
        // takes (auto sync, Sync Now, the Export Push button), the
        // Sheet only ever receives one copy of any row.
        val (keptAll, droppedAll) = ReportLogic.dedupeAll(db.all(profile))
        if (droppedAll.isNotEmpty()) db.deleteIds(droppedAll.map { it.id })
        val ordered = ReportLogic.sheetOrder(keptAll)
        val rows = JSONArray()
        rows.put(JSONArray().put(Entry.SHEET_TITLE))
        rows.put(JSONArray(Entry.HEADERS))
        val markers = JSONArray()
        val specialMarkers = JSONArray()
        ordered.forEachIndexed { idx, e ->
            val arr = JSONArray()
            for (cell in ReportLogic.sheetCells(e)) arr.put(cell)
            rows.put(arr)
            if (e.isMarker) {
                markers.put(idx + 3) // data starts at sheet row 3
                if (ReportLogic.isSpecialMarker(e)) specialMarkers.put(idx + 3)
            }
        }
        val body = JSONObject()
            .put("action", "push")
            .put("rows", rows)
            .put("markers", markers)
            .put("specialMarkers", specialMarkers)
        val json = try {
            post(settings, profile, body)
        } catch (t: Throwable) {
            settings.lastSyncError = t.message ?: "Network error"
            return "Sync failed: ${settings.lastSyncError}"
        }
        if (json == null) {
            settings.lastSyncError = "Script returned a web page, not data. Check the deployment access is Anyone."
            return "Sync failed: ${settings.lastSyncError}"
        }
        if (json.optString("status") != "ok") {
            val msg = json.optString("message", json.optString("code", "unknown error"))
            settings.lastSyncError = msg
            return "Sync failed: $msg"
        }
        applySession(json, settings)
        db.markAllClean(profile, ordered)
        // The Sheet now matches the phone, so pending deletions are
        // fully applied — their tombstones can go.
        db.clearTombstones(profile)
        settings.lastSyncAt = System.currentTimeMillis()
        settings.lastSyncError = ""
        StorageSync.writeLive(context)
        notifyFinished()
        return "Pushed ${ordered.size} row(s) to the Sheet."
    }

    /** Pull and parse the remote sheet. Null = request failed (see lastSyncError). */
    private fun fetchRemote(context: Context, profile: String): List<Entry>? {
        val settings = SettingsStore(context)
        val json = try {
            post(settings, profile, JSONObject().put("action", "pull"))
        } catch (t: Throwable) {
            settings.lastSyncError = t.message ?: "Network error"
            return null
        }
        if (json == null) {
            settings.lastSyncError = "Script returned a web page, not data. Check the deployment access is Anyone."
            return null
        }
        if (json.optString("status") != "ok") {
            if (json.optString("code") == "MUST_CHANGE_KEY") {
                settings.mustChangeKey = true
            }
            settings.lastSyncError = json.optString("message", json.optString("code", "unknown error"))
            return null
        }
        applySession(json, settings)
        val rowsJson = json.optJSONArray("rows") ?: return emptyList()
        val rows: List<List<Any?>> = (0 until rowsJson.length()).map { i ->
            val rowArr = rowsJson.optJSONArray(i)
            (0..7).map { j ->
                if (rowArr == null || j >= rowArr.length() || rowArr.isNull(j)) null else rowArr.get(j)
            }
        }
        val parsed = SheetRowsParser.parse(rows, profile, System.currentTimeMillis())
        // A pull with unreadable nonblank rows is a bad read —
        // fail it whole instead of silently dropping rows and
        // letting the merge delete their local copies.
        if (parsed.skipped > 0) {
            settings.lastSyncError =
                "Sheet pull had ${parsed.skipped} unreadable row(s); nothing was changed."
            return null
        }
        return parsed.entries
    }

    /** Refresh role/sheet link/key rules from a backend session block. */
    private fun applySession(json: JSONObject, settings: SettingsStore) {
        val session = json.optJSONObject("session") ?: return
        session.optString("name").takeIf { it.isNotBlank() }?.let { settings.employeeName = it }
        session.optString("mobile").takeIf { it.isNotBlank() }?.let { settings.mobile = it }
        // Realtime reflection: backend changes (sheet relink,
        // designation, role, direct-access off) apply on the
        // next sync — never wait for a relogin.
        if (session.has("designation")) settings.designation = session.optString("designation")
        session.optString("role").takeIf { it.isNotBlank() }?.let { settings.role = it }
        if (session.has("sheetUrl")) settings.sheetUrl = session.optString("sheetUrl")
        if (session.has("mustChangeKey")) {
            settings.mustChangeKey = session.optBoolean("mustChangeKey", false)
        }
        json.optJSONObject("settings")?.let { rules ->
            if (rules.has("keyMinLength")) {
                settings.keyMinLength = rules.optInt("keyMinLength", settings.keyMinLength)
            }
        }
    }

    private fun lastError(settings: SettingsStore): String =
        "Sync failed: ${settings.lastSyncError.ifBlank { "unknown error" }}"

    /** POST {employeeId, key, ...body} and parse the JSON answer (null = not JSON). */
    private fun post(settings: SettingsStore, profile: String, body: JSONObject): JSONObject? {
        body.put("employeeId", settings.employeeId)
        body.put("key", settings.employeeKey)
        val text = postJson(settings.endpointUrl, body.toString())
        return try {
            JSONObject(text.trim())
        } catch (_: Exception) {
            null
        }
    }

    /**
     * POST JSON and return the final body, following Apps Script's
     * redirect manually (POST once, then GET the Location — never
     * resend the body; same pattern as Kharcha Book, verified live).
     */
    fun postJson(urlString: String, body: String): String {
        var current = urlString
        var method = "POST"
        var payload: String? = body
        for (hop in 0..5) {
            val conn = URL(current).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20000
            conn.readTimeout = 20000
            conn.requestMethod = method
            if (payload != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            if (code in intArrayOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrEmpty()) throw IllegalStateException("Redirect without a location")
                current = loc
                if (code == 301 || code == 302 || code == 303) {
                    method = "GET"
                    payload = null
                }
                continue
            }
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream ?: conn.inputStream
            val text = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() }
            } ?: ""
            conn.disconnect()
            return text
        }
        throw IllegalStateException("Too many redirects")
    }
}
