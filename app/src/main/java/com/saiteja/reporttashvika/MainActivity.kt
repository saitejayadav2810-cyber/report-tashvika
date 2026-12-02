package com.saiteja.reporttashvika

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.saiteja.reporttashvika.data.Entry
import com.saiteja.reporttashvika.data.ReportDb
import com.saiteja.reporttashvika.data.SettingsStore
import com.saiteja.reporttashvika.data.StorageSync
import com.saiteja.reporttashvika.sync.SyncEngine
import com.saiteja.reporttashvika.ui.AdminScreen
import com.saiteja.reporttashvika.ui.AuthScreen
import com.saiteja.reporttashvika.ui.CalendarScreen
import com.saiteja.reporttashvika.ui.ChangeKeyScreen
import com.saiteja.reporttashvika.ui.ExportScreen
import com.saiteja.reporttashvika.ui.HomeScreen
import com.saiteja.reporttashvika.ui.Rb
import com.saiteja.reporttashvika.ui.ReportTashvikaTheme
import com.saiteja.reporttashvika.ui.SettingsScreen
import com.saiteja.reporttashvika.ui.TaskFormScreen
import java.time.LocalDate

/**
 * Single activity, four tabs: Home · Calendar · Export · Settings
 * (the Progress page was removed fully in v1.0.15, at his order).
 * The Add/Edit form is a full-screen overlay. No custom
 * Application class (minimal startup, the Kharcha Book lesson).
 * The phone database is the source of truth; sync is a background
 * convenience triggered on launch, on resume, and after every save
 * in Auto mode.
 */
class MainActivity : ComponentActivity() {

    private val versionFlow = kotlinx.coroutines.flow.MutableStateFlow(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = SettingsStore(this)
        val db = ReportDb.get(this)

        setContent {
            val versionState by versionFlow.collectAsState()
            // Theme mode as Compose state (v1.0.5): reading the
            // SharedPreferences value during composition did not
            // reliably recompose the tree, so the theme only changed
            // after a restart. Settings writes the preference, then
            // its onChanged callback refreshes this state.
            var themeMode by remember { mutableStateOf(settings.themeMode) }
            val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
            val darkTheme = when (themeMode) {
                SettingsStore.THEME_DARK -> true
                SettingsStore.THEME_LIGHT -> false
                else -> systemDark
            }
            ReportTashvikaTheme(darkTheme = darkTheme) {
                var tab by rememberSaveable { mutableIntStateOf(0) }
                val version by versionFlow.collectAsState()
                val bump = remember { { versionFlow.value = versionFlow.value + 1 } }
                // Realtime (v1.0.8): when ANY sync finishes — even
                // the silent background one — every screen reloads
                // from the database at once; the same reload runs
                // when the app returns to the foreground. Before
                // this, a background sync changed the database while
                // the screens kept showing the old copy.
                androidx.compose.runtime.DisposableEffect(Unit) {
                    SyncEngine.onSyncFinished = { bump() }
                    val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                        if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                            bump()
                            SyncEngine.trigger(this@MainActivity)
                        }
                    }
                    lifecycle.addObserver(observer)
                    onDispose {
                        SyncEngine.onSyncFinished = null
                        lifecycle.removeObserver(observer)
                    }
                }
                // Two-way freshness (v1.0.9): while the app is open,
                // re-sync every 45 seconds, so a day added or edited
                // directly in the Sheet appears in the app on its
                // own. SyncEngine.trigger honours the Auto/Manual
                // setting and no-ops while a sync is running.
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    while (true) {
                        kotlinx.coroutines.delay(15_000)
                        // Storage live file: import outside edits
                        // first, then let sync push them to the Sheet.
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            StorageSync.importIfChanged(this@MainActivity)
                        }
                        SyncEngine.trigger(this@MainActivity)
                    }
                }
                // v1.0.1: single profile — Employee only.
                val profile = Entry.PROFILE_EMPLOYEE
                // Form state survives rotation / process recreation
                // (stable fix v1.0.21): only the entry ID, open flag
                // and prefill date are saved; the entry itself
                // reloads from the database.
                var formEntryId by rememberSaveable { mutableStateOf("") }
                var formOpen by rememberSaveable { mutableStateOf(false) }
                var formDateIso by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
                val formDate = runCatching { LocalDate.parse(formDateIso) }
                    .getOrDefault(LocalDate.now())
                val formEntry = remember(formEntryId, version) {
                    if (formEntryId.isEmpty()) null else db.get(formEntryId)
                }

                val onEditTask: (Entry) -> Unit = { e ->
                    formEntryId = e.id
                    formOpen = true
                }

                var authVersion by remember { mutableIntStateOf(0) }
                val loggedIn = remember(authVersion, version) { settings.isLoggedIn }
                val mustChangeKey = remember(authVersion, version) { settings.mustChangeKey }
                val onAuthenticated: () -> Unit = {
                    // A different employee on this phone starts
                    // clean: local rows never cross accounts.
                    if (settings.lastEmployeeId.isNotEmpty() &&
                        settings.lastEmployeeId != settings.employeeId
                    ) {
                        db.clearAll()
                    }
                    settings.lastEmployeeId = settings.employeeId
                    authVersion++
                    bump()
                    SyncEngine.trigger(this@MainActivity)
                }
                val onLogout: () -> Unit = {
                    db.clearAll()
                    settings.clearSession()
                    tab = 0
                    authVersion++
                    bump()
                }

                // Storage permission on app open (v1.0.1): a
                // logged-in employee without a storage folder is
                // asked once per app open to pick/create the
                // Report Tashvika folder. Cancelling leaves the
                // Home banner for later; the next open asks again.
                var storagePrompted by rememberSaveable { mutableStateOf(false) }
                val storagePicker = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree(),
                ) { uri ->
                    if (uri != null) {
                        try {
                            contentResolver.takePersistableUriPermission(
                                uri,
                                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                    android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                            )
                        } catch (_: Exception) {
                        }
                        settings.storageTreeUri = uri.toString()
                        StorageSync.writeLiveAsync(this@MainActivity)
                        bump()
                    }
                }
                androidx.compose.runtime.LaunchedEffect(loggedIn, mustChangeKey) {
                    if (loggedIn && !mustChangeKey && !settings.storageEnabled && !storagePrompted) {
                        storagePrompted = true
                        storagePicker.launch(null)
                    }
                }

                CompositionLocalProvider(
                    LocalContentColor provides MaterialTheme.colorScheme.onBackground,
                ) {
                    if (!loggedIn) {
                        AuthScreen(settings = settings, onAuthenticated = onAuthenticated)
                    } else if (mustChangeKey) {
                        ChangeKeyScreen(
                            settings = settings,
                            onLogout = onLogout,
                            onDone = {
                                authVersion++
                                bump()
                                SyncEngine.trigger(this@MainActivity)
                            },
                        )
                    } else if (formOpen) {
                        TaskFormScreen(
                            profile = profile,
                            existing = formEntry,
                            prefillDate = formDate,
                            onSave = { entry ->
                                // A day marker replaces any marker
                                // already on that date (no duplicates).
                                val markerDate = if (entry.isMarker) {
                                    LocalDate.parse(entry.startDate)
                                } else {
                                    null
                                }
                                val sameDayMarkers = markerDate?.let {
                                    db.markersFor(profile, it)
                                } ?: emptyList()
                                val toSave = if (entry.isMarker) {
                                    sameDayMarkers.firstOrNull()?.let { old ->
                                        entry.copy(id = old.id, sheetRow = old.sheetRow)
                                    } ?: entry
                                } else {
                                    entry
                                }
                                // Editing a marker and moving it to a
                                // date that already has one (v1.0.12):
                                // the save lands on that marker's id,
                                // so remove the original row — the
                                // marker moves, it does not copy.
                                val editing = formEntry
                                if (entry.isMarker && editing != null && editing.isMarker &&
                                    editing.id != toSave.id
                                ) {
                                    db.delete(editing.id)
                                }
                                db.save(toSave)
                                // One marker per date: if a Sheet pull
                                // ever left duplicate markers on this
                                // date, keep the saved one and remove
                                // the rest (tombstones clean the Sheet).
                                sameDayMarkers
                                    .filter { it.id != toSave.id }
                                    .forEach { db.delete(it.id) }
                                formOpen = false
                                formEntryId = ""
                                bump()
                                StorageSync.writeLiveAsync(this@MainActivity)
                                SyncEngine.trigger(this@MainActivity)
                            },
                            onDelete = { entry ->
                                db.delete(entry.id)
                                formOpen = false
                                formEntryId = ""
                                bump()
                                StorageSync.writeLiveAsync(this@MainActivity)
                                SyncEngine.trigger(this@MainActivity)
                            },
                            onClose = { formOpen = false; formEntryId = "" },
                        )
                    } else {
                        // Back from any other tab returns to Home first;
                        // Back on Home exits the app (normal). While the
                        // form is open it isn't composed — the form's own
                        // BackHandler runs instead, and once a task is
                        // saved this handler can't reopen the form.
                        androidx.activity.compose.BackHandler(enabled = tab != 0) { tab = 0 }
                        Scaffold(
                            containerColor = Rb.Background,
                            bottomBar = {
                                NavigationBar(containerColor = Rb.Surface, tonalElevation = 6.dp) {
                                    NavigationBarItem(
                                        selected = tab == 0,
                                        onClick = { tab = 0; bump() },
                                        icon = { Icon(Icons.Filled.Home, contentDescription = "Home") },
                                        label = { Text("Home") },
                                    )
                                    NavigationBarItem(
                                        selected = tab == 1,
                                        onClick = { tab = 1; bump() },
                                        icon = { Icon(Icons.Filled.DateRange, contentDescription = "Calendar") },
                                        label = { Text("Calendar") },
                                    )
                                    NavigationBarItem(
                                        selected = tab == 2,
                                        onClick = { tab = 2; bump() },
                                        icon = { Icon(Icons.Filled.Share, contentDescription = "Export") },
                                        label = { Text("Export") },
                                    )
                                    if (settings.isAdmin) {
                                        NavigationBarItem(
                                            selected = tab == 3,
                                            onClick = { tab = 3; bump() },
                                            icon = { Icon(Icons.Filled.Person, contentDescription = "Admin") },
                                            label = { Text("Admin") },
                                        )
                                    }
                                    NavigationBarItem(
                                        selected = tab == if (settings.isAdmin) 4 else 3,
                                        onClick = { tab = if (settings.isAdmin) 4 else 3; bump() },
                                        icon = { Icon(Icons.Filled.Settings, contentDescription = "Settings") },
                                        label = { Text("Settings") },
                                    )
                                }
                            },
                            floatingActionButton = {
                                if (tab == 0) {
                                    FloatingActionButton(
                                        onClick = {
                                            formEntryId = ""
                                            formDateIso = LocalDate.now().toString()
                                            formOpen = true
                                        },
                                        containerColor = Rb.Primary,
                                        contentColor = Color.White,
                                        shape = RoundedCornerShape(18.dp),
                                    ) {
                                        Icon(Icons.Filled.Add, contentDescription = "Add task")
                                    }
                                }
                            },
                        ) { padding ->
                            Box(modifier = Modifier.padding(padding)) {
                                // Tab transitions (v1.0.6, retuned
                                // v1.0.11): fade + a short horizontal
                                // slide in the direction of travel,
                                // on a smooth decelerating curve, so
                                // switching tabs glides instead of
                                // snapping.
                                AnimatedContent(
                                    targetState = tab,
                                    transitionSpec = {
                                        (fadeIn(tween(280, easing = androidx.compose.animation.core.FastOutSlowInEasing)) +
                                            slideInHorizontally(tween(280, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { w ->
                                                if (targetState > initialState) w / 8 else -w / 8
                                            }).togetherWith(
                                            fadeOut(tween(200)) + slideOutHorizontally(tween(200)) { w ->
                                                if (targetState > initialState) -w / 8 else w / 8
                                            },
                                        )
                                    },
                                    label = "tabTransition",
                                ) { currentTab ->
                                when (currentTab) {
                                    0 -> HomeScreen(
                                        context = this@MainActivity,
                                        db = db,
                                        settings = settings,
                                        profile = profile,
                                        version = version,
                                        onEditTask = onEditTask,
                                        onChanged = bump,
                                    )
                                    1 -> CalendarScreen(
                                        db, profile, version, onEditTask,
                                        onAddTask = { date ->
                                            formEntryId = ""
                                            formDateIso = date.toString()
                                            formOpen = true
                                        },
                                        onChanged = bump,
                                    )
                                    2 -> ExportScreen(db, settings, profile, version, bump)
                                    3 -> if (settings.isAdmin) {
                                        AdminScreen(settings = settings, onChanged = bump)
                                    } else {
                                        SettingsScreen(
                                            db, settings, profile, version,
                                            onChanged = {
                                                themeMode = settings.themeMode
                                                bump()
                                            },
                                            onLogout = onLogout,
                                        )
                                    }
                                    else -> SettingsScreen(
                                        db, settings, profile, version,
                                        onChanged = {
                                            themeMode = settings.themeMode
                                            bump()
                                        },
                                        onLogout = onLogout,
                                    )
                                }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Auto-sync on launch (no-op unless configured + Auto mode).
        window.decorView.post {
            SyncEngine.trigger(this)
        }
    }

    override fun onResume() {
        super.onResume()
        versionFlow.value = versionFlow.value + 1
        SyncEngine.trigger(this)
    }
}
