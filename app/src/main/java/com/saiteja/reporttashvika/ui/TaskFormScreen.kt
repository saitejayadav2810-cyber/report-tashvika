package com.saiteja.reporttashvika.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saiteja.reporttashvika.data.Entry
import com.saiteja.reporttashvika.logic.ReportLogic
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

/** The entry kinds offered by the Add form (Sunday: edit-only). */
private enum class EntryMode { TASK, HOLIDAY, SPECIAL, SUNDAY }

/**
 * Add / edit task (guide screen 3): one input per sheet column, in
 * the guide's order, with the section-4 business rules wired into the
 * controls and re-checked at save.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskFormScreen(
    profile: String,
    existing: Entry?,
    prefillDate: LocalDate,
    onSave: (Entry) -> Unit,
    onDelete: (Entry) -> Unit,
    onClose: () -> Unit,
) {
    // All form fields are saveable (stable fix v1.0.21): rotation
    // or process recreation keeps typed edits instead of closing
    // the form and losing them. Dates save as ISO text.
    var task by rememberSaveable(existing?.id) { mutableStateOf(existing?.task ?: "") }
    var priority by rememberSaveable(existing?.id) { mutableStateOf(existing?.priority ?: Entry.PRIORITY_NORMAL) }
    var status by rememberSaveable(existing?.id) { mutableStateOf(existing?.status ?: Entry.STATUS_NOT_STARTED) }
    var percent by rememberSaveable(existing?.id) { mutableStateOf(existing?.percent ?: 0) }
    var done by rememberSaveable(existing?.id) { mutableStateOf(existing?.done ?: false) }
    fun parseDateOrNull(iso: String?): LocalDate? =
        iso?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    var startDateIso by rememberSaveable(existing?.id) {
        mutableStateOf((parseDateOrNull(existing?.startDate) ?: prefillDate).toString())
    }
    val startDate: LocalDate = parseDateOrNull(startDateIso) ?: prefillDate
    // A blank Sheet due date stays blank (stable fix): "" = none.
    var dueDateIso by rememberSaveable(existing?.id) {
        mutableStateOf(parseDateOrNull(existing?.dueDate)?.toString() ?: "")
    }
    val dueDate: LocalDate? = parseDateOrNull(dueDateIso)
    var notes by rememberSaveable(existing?.id) { mutableStateOf(existing?.notes ?: "") }
    // Entry modes (Holiday v1.0.7; Special v1.0.19): the Add form
    // can create a normal task, a holiday day-marker, or a Special
    // day-marker for a specific non-task day such as travel. Both
    // marker modes fill ONE merged row in the sheet — no task,
    // priority, status or % — with the marker text previewed below.
    // Editing an existing marker opens in its own mode, with the
    // name/note taken back out of the marker's label.
    var entryModeName by rememberSaveable(existing?.id) {
        mutableStateOf(
            when {
                existing?.isMarker == true && ReportLogic.isSundayMarker(existing.markerLabel) ->
                    EntryMode.SUNDAY.name
                existing?.isMarker == true && ReportLogic.isSpecialMarker(existing.markerLabel) ->
                    EntryMode.SPECIAL.name
                existing?.isMarker == true -> EntryMode.HOLIDAY.name
                else -> EntryMode.TASK.name
            },
        )
    }
    val entryMode = EntryMode.valueOf(entryModeName)
    var holidayName by rememberSaveable(existing?.id) {
        mutableStateOf(
            existing?.takeIf { it.isMarker }
                ?.let { ReportLogic.markerHolidayName(it.markerLabel) } ?: "",
        )
    }
    var specialNote by rememberSaveable(existing?.id) {
        mutableStateOf(
            existing?.takeIf { it.isMarker }
                ?.let { ReportLogic.markerSpecialNote(it.markerLabel) } ?: "",
        )
    }
    val isHoliday = entryMode == EntryMode.HOLIDAY
    val isSpecial = entryMode == EntryMode.SPECIAL
    val isSunday = entryMode == EntryMode.SUNDAY
    val isMarkerMode = entryMode != EntryMode.TASK
    var error by rememberSaveable { mutableStateOf("") }
    var dateTarget by rememberSaveable { mutableStateOf("") } // "" | "start" | "due"
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    // Coupling rules run ONLY inside these click handlers — never
    // during composition — and no control is ever disabled, so every
    // control keeps responding after Complete / 100% (v1.0.1 fix).
    fun formState() = ReportLogic.FormState(status, percent, done)

    fun applyForm(s: ReportLogic.FormState) {
        status = s.status
        percent = s.percent
        done = s.done
        error = ""
    }

    // System Back behaves like the back arrow: leave without saving.
    androidx.activity.compose.BackHandler { onClose() }

    // The form paints its own background (v1.0.3): without it the
    // window's light background showed through in dark mode and the
    // whole form washed out white with unreadable field text.
    Box(modifier = Modifier.fillMaxSize().background(Rb.Background)) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = Rb.Text)
            }
            Text(
                when {
                    existing?.isMarker == true && isSunday -> "Edit Sunday"
                    existing?.isMarker == true && isSpecial -> "Edit special"
                    existing?.isMarker == true -> "Edit holiday"
                    existing != null -> "Edit task"
                    isSpecial -> "Add special"
                    isHoliday -> "Add holiday"
                    else -> "Add task"
                },
                fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Rb.Text,
            )
        }
        Spacer(Modifier.height(8.dp))

        if (existing == null || existing.isMarker) {
            // Entry-type choice: a normal task, a holiday marker, or
            // a Special marker. Marker edits show only Holiday and
            // Special, so a marker can change kind without risking
            // an accidental conversion into a task.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (existing == null) {
                    FilterChip(
                        selected = entryMode == EntryMode.TASK,
                        onClick = { entryModeName = EntryMode.TASK.name; error = "" },
                        label = { Text("Task") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Rb.Primary, selectedLabelColor = Color.White,
                        ),
                    )
                }
                FilterChip(
                    selected = isHoliday,
                    onClick = { entryModeName = EntryMode.HOLIDAY.name; error = "" },
                    label = { Text("Holiday") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Rb.Primary, selectedLabelColor = Color.White,
                    ),
                )
                FilterChip(
                    selected = isSpecial,
                    onClick = { entryModeName = EntryMode.SPECIAL.name; error = "" },
                    label = { Text("Special") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Rb.Primary, selectedLabelColor = Color.White,
                    ),
                )
                // A Sunday marker keeps its own mode (stable fix):
                // it can stay a Sunday or convert to Holiday/Special.
                if (existing?.isMarker == true && ReportLogic.isSundayMarker(existing.markerLabel)) {
                    FilterChip(
                        selected = isSunday,
                        onClick = { entryModeName = EntryMode.SUNDAY.name; error = "" },
                        label = { Text("Sunday") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Rb.Primary, selectedLabelColor = Color.White,
                        ),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        if (isMarkerMode) {
            RbLabel("Date")
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = { dateTarget = "start" },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(ReportLogic.displayDate(startDate.toString()), color = Rb.Text) }
            Spacer(Modifier.height(14.dp))

            if (isSunday) {
                Text(
                    "In the sheet, a Sunday fills one merged yellow row (A to H) with this text: " +
                        ReportLogic.sundayMarkerLabel(startDate) +
                        ". No task, priority, status or % is filled for a Sunday.",
                    color = Rb.Muted, fontSize = 12.sp,
                )
            } else {
                RbLabel(if (isSpecial) "Special note" else "Holiday name")
                OutlinedTextField(
                    value = if (isSpecial) specialNote else holidayName,
                    onValueChange = {
                        if (isSpecial) specialNote = it else holidayName = it
                        error = ""
                    },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(
                            if (isSpecial) {
                                "e.g. Travel to Delhi, Training, Official visit"
                            } else {
                                "e.g. Diwali, Bakrid, Second Saturday"
                            },
                        )
                    },
                    singleLine = true,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    if (isSpecial) {
                        "In the sheet, a special day fills one merged light-orange row (A to H) with this text: " +
                            ReportLogic.specialMarkerLabel(startDate, specialNote.ifBlank { "…" }) +
                            ". No task, priority, status or % is filled for a special day."
                    } else {
                        "In the sheet, a holiday fills one merged yellow row (A to H) with this text: " +
                            ReportLogic.holidayMarkerLabel(startDate, holidayName.ifBlank { "…" }) +
                            ". No task, priority, status or % is filled for a holiday."
                    },
                    color = Rb.Muted, fontSize = 12.sp,
                )
            }
        } else {
        RbLabel("Task")
        OutlinedTextField(
            value = task,
            onValueChange = { task = it; error = "" },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            placeholder = { Text("What did you work on?") },
        )
        Spacer(Modifier.height(14.dp))

        RbLabel("Priority")
        Spacer(Modifier.height(6.dp))
        // FilterChips, same control family as % Complete below —
        // the segmented row's labels overlapped mid-animation when
        // the whole app re-themed (v1.0.3).
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (p in Entry.PRIORITIES) {
                FilterChip(
                    selected = priority == p,
                    onClick = { priority = p; error = "" },
                    label = { Text(p) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Rb.Primary, selectedLabelColor = Color.White,
                    ),
                )
            }
        }
        Spacer(Modifier.height(14.dp))

        RbLabel("Status")
        Spacer(Modifier.height(6.dp))
        var statusOpen by remember { mutableStateOf(false) }
        ExposedDropdownMenuBox(expanded = statusOpen, onExpandedChange = { statusOpen = it }) {
            OutlinedTextField(
                value = status,
                onValueChange = {},
                readOnly = true,
                modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable, true),
                trailingIcon = { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null) },
            )
            ExposedDropdownMenu(expanded = statusOpen, onDismissRequest = { statusOpen = false }) {
                for (s in Entry.STATUSES) {
                    DropdownMenuItem(
                        text = { Text(s) },
                        onClick = {
                            statusOpen = false
                            applyForm(ReportLogic.onStatusPicked(formState(), s))
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        RbLabel("% Complete")
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (p in Entry.PERCENTS) {
                FilterChip(
                    selected = percent == p,
                    onClick = { applyForm(ReportLogic.onPercentPicked(formState(), p)) },
                    label = { Text("$p%") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Rb.Primary, selectedLabelColor = Color.White,
                    ),
                )
            }
        }
        Spacer(Modifier.height(14.dp))

        Row(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                RbLabel("Start date")
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { dateTarget = "start" },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(ReportLogic.displayDate(startDate.toString()), color = Rb.Text) }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                RbLabel("Due date")
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { dateTarget = "due" },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (dueDate == null) "No due date" else ReportLogic.displayDate(dueDate.toString()),
                        color = Rb.Text,
                    )
                }
                if (dueDate != null) {
                    TextButton(onClick = { dueDateIso = ""; error = "" }) {
                        Text("Clear due date", color = Rb.Muted, fontSize = 12.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Mark as done", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Rb.Text)
                Text("Sets Status = Complete and 100%", color = Rb.Muted, fontSize = 12.sp)
            }
            Switch(
                checked = done,
                onCheckedChange = { on -> applyForm(ReportLogic.onDoneToggled(formState(), on)) },
            )
        }
        Spacer(Modifier.height(14.dp))

        RbLabel("Notes")
        OutlinedTextField(
            value = notes,
            onValueChange = { notes = it; error = "" },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
            placeholder = { Text("Details, numbers, follow-ups…") },
        )
        }

        if (error.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(error, color = Rb.Danger, fontSize = 13.sp)
        }

        Spacer(Modifier.height(20.dp))
        Button(
            onClick = {
                when {
                    isHoliday && holidayName.isBlank() ->
                        error = "Holiday name cannot be empty."
                    isSpecial && specialNote.isBlank() ->
                        error = "Special note cannot be empty."
                    isSunday && !ReportLogic.isSunday(startDate) ->
                        error = "Sunday marker date must be a Sunday."
                    isMarkerMode -> onSave(
                        Entry(
                            // Editing keeps the marker's own id and
                            // sheet row (v1.0.12); a new marker gets
                            // a fresh id.
                            id = existing?.id ?: UUID.randomUUID().toString(),
                            profile = profile,
                            rowType = Entry.TYPE_MARKER,
                            startDate = startDate.toString(),
                            markerLabel = when {
                                isSpecial -> ReportLogic.specialMarkerLabel(startDate, specialNote)
                                isSunday -> ReportLogic.sundayMarkerLabel(startDate)
                                else -> ReportLogic.holidayMarkerLabel(startDate, holidayName)
                            },
                            sheetRow = existing?.sheetRow ?: 0,
                            dirty = true,
                            updatedAt = System.currentTimeMillis(),
                        ),
                    )
                    task.isBlank() -> error = "Task cannot be empty."
                    !ReportLogic.datesValid(startDate, dueDate) ->
                        error = "Due date cannot be before the start date."
                    else -> {
                        // The form state is already consistent — the
                        // click handlers keep it so on every tap.
                        onSave(
                            Entry(
                                id = existing?.id ?: UUID.randomUUID().toString(),
                                profile = profile,
                                rowType = Entry.TYPE_TASK,
                                task = task.trim(),
                                priority = priority,
                                status = status,
                                startDate = startDate.toString(),
                                dueDate = dueDate?.toString(),
                                percent = percent,
                                done = done,
                                notes = notes.trim(),
                                sheetRow = existing?.sheetRow ?: 0,
                                dirty = true,
                                updatedAt = System.currentTimeMillis(),
                            ),
                        )
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Rb.Primary),
        ) {
            Text(
                when {
                    isSunday -> "Save Sunday"
                    isSpecial -> "Save special"
                    isHoliday -> "Save holiday"
                    else -> "Save"
                },
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        if (existing != null) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { confirmDelete = true },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Rb.Danger),
            ) {
                Text(
                    when {
                        existing.isMarker && ReportLogic.isSundayMarker(existing.markerLabel) ->
                            "Delete Sunday"
                        existing.isMarker && ReportLogic.isSpecialMarker(existing.markerLabel) ->
                            "Delete special"
                        existing.isMarker -> "Delete holiday"
                        else -> "Delete task"
                    },
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
    }

    // Delete asks first (stable fix v1.0.21): no one-tap data loss.
    if (confirmDelete && existing != null) {
        RbDialog(
            title = "Delete this entry?",
            onDismiss = { confirmDelete = false },
            confirmText = "Delete",
            onConfirm = {
                confirmDelete = false
                onDelete(existing)
            },
        ) {
            Text(
                "This entry will be removed from the app and from the Sheet on the next sync.",
                color = Rb.Muted, fontSize = 13.sp,
            )
        }
    }

    if (dateTarget.isNotEmpty()) {
        val initial = if (dateTarget == "start") startDate else (dueDate ?: startDate)
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { dateTarget = "" },
            confirmButton = {
                TextButton(onClick = {
                    val millis = pickerState.selectedDateMillis
                    if (millis != null) {
                        // Floor division keeps pre-1970 dates exact.
                        val picked = LocalDate.ofEpochDay(Math.floorDiv(millis, 86_400_000L))
                        if (dateTarget == "start") {
                            startDateIso = picked.toString()
                            if (dueDate != null && dueDate.isBefore(picked)) {
                                dueDateIso = picked.toString()
                            }
                        } else {
                            dueDateIso = picked.toString()
                        }
                        error = ""
                    }
                    dateTarget = ""
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { dateTarget = "" }) { Text("Cancel") }
            },
        ) {
            DatePicker(state = pickerState, showModeToggle = false)
        }
    }
}
