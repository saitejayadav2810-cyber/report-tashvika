package com.saiteja.reporttashvika.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saiteja.reporttashvika.data.Entry
import com.saiteja.reporttashvika.data.ReportDb
import com.saiteja.reporttashvika.logic.ReportLogic
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Calendar (guide screen 4): Mon-first month grid, dots under days
 * with tasks (blue) and markers (orange), Sundays tinted, the
 * selected day's entries below. The Day marker and Carry forward
 * buttons were removed in v1.0.11 on the user's order.
 */
@Composable
fun CalendarScreen(
    db: ReportDb,
    profile: String,
    version: Int,
    onEditTask: (Entry) -> Unit,
    onAddTask: (LocalDate) -> Unit,
    onChanged: () -> Unit,
) {
    var month by remember { mutableStateOf(YearMonth.now()) }
    /** +1 / -1: which way the month grid slides on a month change. */
    var monthDir by remember { mutableStateOf(1) }
    var selected by remember { mutableStateOf(LocalDate.now()) }
    // Task-details popup (v1.0.17): single tap on a day-detail task
    // row opens the read-only popup; editing goes through its
    // "Edit task" button. Markers keep tap-to-edit.
    var detailsEntry by remember { mutableStateOf<Entry?>(null) }

    val monthStart = month.atDay(1)
    val monthEnd = month.plusMonths(1).atDay(1)
    // Tasks AND markers for the grid (v1.0.11 fix): this used to
    // load tasks only, so a Sunday/holiday marker was invisible in
    // the month view — the day looked exactly like any other day,
    // which the user reported as "22nd Sunday not detected".
    val monthEntries = remember(version, month, profile) {
        db.entriesBetween(profile, monthStart, monthEnd)
    }
    val daysWithTasks = remember(monthEntries) {
        monthEntries.filter { it.isTask }
            .mapNotNull { runCatching { LocalDate.parse(it.startDate) }.getOrNull() }.toSet()
    }
    val daysWithMarkers = remember(monthEntries) {
        monthEntries.filter { it.isMarker }
            .mapNotNull { runCatching { LocalDate.parse(it.startDate) }.getOrNull() }.toSet()
    }
    val daysWithSpecialMarkers = remember(monthEntries) {
        monthEntries.filter { ReportLogic.isSpecialMarker(it) }
            .mapNotNull { runCatching { LocalDate.parse(it.startDate) }.getOrNull() }.toSet()
    }
    val dayEntries = remember(version, selected, profile) { db.day(profile, selected) }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Calendar", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Rb.Text)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { monthDir = -1; month = month.minusMonths(1) }) {
                Icon(Icons.Filled.KeyboardArrowLeft, contentDescription = "Previous month", tint = Rb.Muted)
            }
            Text(
                month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)),
                fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Rb.Text,
            )
            IconButton(onClick = { monthDir = 1; month = month.plusMonths(1) }) {
                Icon(Icons.Filled.KeyboardArrowRight, contentDescription = "Next month", tint = Rb.Muted)
            }
        }

        // Weekday header, Monday first.
        Row(modifier = Modifier.fillMaxWidth()) {
            for (d in listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")) {
                Text(
                    d, modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
                    color = if (d == "Sun") Rb.PriorityHigh else Rb.Muted,
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
        Spacer(Modifier.height(4.dp))

        // Month grid — slides sideways on a month change (v1.0.11
        // animation pass), in the direction of travel.
        AnimatedContent(
            targetState = month,
            transitionSpec = {
                (fadeIn(tween(240)) + slideInHorizontally(tween(240)) { w -> monthDir * w / 4 })
                    .togetherWith(fadeOut(tween(160)) + slideOutHorizontally(tween(160)) { w -> -monthDir * w / 4 })
            },
            label = "monthGrid",
        ) { shownMonth ->
            val shownStart = shownMonth.atDay(1)
            val firstOffset = shownStart.dayOfWeek.value - 1 // Monday = 0
            val cells: List<LocalDate?> = (0 until firstOffset).map { null } +
                (1..shownMonth.lengthOfMonth()).map { shownMonth.atDay(it) }
            val rows = cells.chunked(7)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                for (weekRow in rows) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        for (cell in weekRow) {
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                if (cell != null) {
                                    DayCell(
                                        date = cell,
                                        isSelected = cell == selected,
                                        isToday = cell == LocalDate.now(),
                                        hasTasks = cell in daysWithTasks,
                                        hasMarker = cell in daysWithMarkers,
                                        hasSpecialMarker = cell in daysWithSpecialMarkers,
                                        onClick = { selected = cell },
                                    )
                                } else {
                                    Spacer(Modifier.size(42.dp))
                                }
                            }
                        }
                        // Pad a short final row so weights stay even.
                        repeat(7 - weekRow.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            ReportLogic.displayDate(selected.toString()),
            fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Rb.Text,
        )
        Spacer(Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // The day's marker comes FIRST (v1.0.11): it used to sit
            // below the "No tasks on this day" block, so a marked
            // Sunday read as an empty, undetected day.
            items(dayEntries.filter { it.isMarker }, key = { it.id }) { entry ->
                Box(modifier = Modifier.animateItem()) { MarkerRow(entry) { onEditTask(entry) } }
            }
            items(dayEntries.filter { it.isTask }, key = { it.id }) { entry ->
                Box(modifier = Modifier.animateItem()) {
                    TaskCard(entry) { detailsEntry = entry }
                }
            }
            if (dayEntries.none { it.isTask }) {
                // Empty day (v1.0.4, on the user's instruction): one
                // clear option to fill an entry for this exact date.
                item {
                    Column {
                        Text(
                            if (dayEntries.isEmpty()) "Nothing on this day." else "No tasks on this day.",
                            color = Rb.Muted, fontSize = 14.sp,
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = { onAddTask(selected) },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Rb.Primary),
                        ) { Text("+ Add task for this day") }
                    }
                }
            } else {
                item {
                    OutlinedButton(
                        onClick = { onAddTask(selected) },
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                    ) { Text("+ Add another task", color = Rb.PrimaryText) }
                }
            }
        }

        // The Day marker and Carry forward buttons that used to
        // sit here were removed in v1.0.11 on the user's order
        // ("delete day marker and carry forward options at bottom,
        // as they are of no use"). Carry forward had also copied
        // an unrelated unfinished task onto the next day, which
        // read as a bug. Markers now come only from the sheet or
        // the Add form's Holiday/Special options.
        Spacer(Modifier.height(12.dp))
    }

    detailsEntry?.let { entry ->
        TaskDetailsDialog(
            entry = entry,
            onEdit = { detailsEntry = null; onEditTask(entry) },
            onDismiss = { detailsEntry = null },
        )
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    isSelected: Boolean,
    isToday: Boolean,
    hasTasks: Boolean,
    hasMarker: Boolean,
    hasSpecialMarker: Boolean,
    onClick: () -> Unit,
) {
    val sunday = date.dayOfWeek == java.time.DayOfWeek.SUNDAY
    val bg = when {
        isSelected -> Rb.Primary
        sunday -> Rb.Marker.copy(alpha = 0.45f)
        else -> Color.Transparent
    }
    val fg = when {
        isSelected -> Color.White
        sunday -> Rb.PriorityHigh
        else -> Rb.Text
    }
    Column(
        modifier = Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(bg)
            .then(if (isToday && !isSelected) Modifier.border(1.dp, Rb.Primary, CircleShape) else Modifier)
            .clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(date.dayOfMonth.toString(), color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        // Dots: blue = tasks on the day, orange = a Sunday/holiday
        // marker, light orange = a Special marker (v1.0.11 —
        // markers were not shown in the grid at all before, so a
        // marked day looked unmarked).
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            if (hasTasks) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) Color.White else Rb.Primary),
                )
            }
            if (hasMarker) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                isSelected -> Color.White
                                hasSpecialMarker -> Rb.SpecialMarkerDot
                                else -> Rb.Marker
                            },
                        ),
                )
            }
            if (!hasTasks && !hasMarker) {
                Spacer(Modifier.size(5.dp))
            }
        }
    }
}
