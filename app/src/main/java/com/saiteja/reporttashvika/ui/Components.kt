package com.saiteja.reporttashvika.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saiteja.reporttashvika.data.Entry
import com.saiteja.reporttashvika.logic.ReportLogic
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Small tinted chip with coloured text (guide: never colour alone). */
@Composable
fun RbChip(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(tint(color))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Section label: 12sp, upper-case, muted (guide typography). */
@Composable
fun RbLabel(text: String) {
    Text(
        text.uppercase(Locale.ENGLISH),
        color = Rb.Muted,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

/** Circular progress ring with a centred % label. */
@Composable
fun ProgressRing(percent: Int, sizeDp: Int = 72, strokeDp: Float = 8f, labelColor: Color = Color.White) {
    Box(modifier = Modifier.size(sizeDp.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(sizeDp.dp)) {
            val stroke = strokeDp * density
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = Color.White.copy(alpha = 0.30f),
                startAngle = -90f, sweepAngle = 360f, useCenter = false,
                topLeft = Offset(inset, inset), size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            if (percent > 0) {
                drawArc(
                    color = Color.White,
                    startAngle = -90f, sweepAngle = 360f * percent / 100f, useCenter = false,
                    topLeft = Offset(inset, inset), size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        Text("$percent%", color = labelColor, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

/**
 * Task card (guide section 6): 5dp priority bar on the left, day +
 * date column, 1-line bold title, status + priority chips, a green ✓
 * circle when complete, otherwise the % text.
 */
@Composable
fun TaskCard(entry: Entry, onClick: () -> Unit) {
    val date = try {
        LocalDate.parse(entry.startDate)
    } catch (_: Exception) {
        LocalDate.now()
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Rb.Surface)
            .border(1.dp, Rb.Border, RoundedCornerShape(12.dp))
            .clickable { onClick() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(5.dp)
                .height(64.dp)
                .background(priorityColor(entry.priority)),
        )
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(38.dp)) {
            Text(
                date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).uppercase(Locale.ENGLISH),
                color = Rb.Muted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
            )
            Text(date.dayOfMonth.toString(), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Rb.Text)
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f).padding(vertical = 10.dp)) {
            Text(
                entry.task,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = Rb.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(5.dp))
            Row {
                RbChip(entry.status, statusColor(entry.status))
                Spacer(Modifier.width(6.dp))
                RbChip(entry.priority, priorityColor(entry.priority))
            }
        }
        Spacer(Modifier.width(8.dp))
        if (entry.status == Entry.STATUS_COMPLETE) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Rb.StatusComplete),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Check, contentDescription = "Complete", tint = Color.White, modifier = Modifier.size(18.dp))
            }
        } else {
            Text(
                "${entry.percent}%",
                color = Rb.StatusInProgress,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.width(12.dp))
    }
}

/** Standard content card: surface fill, hairline border, 12dp radius. */
@Composable
fun RbCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(3.dp, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .background(Rb.Surface)
            .border(1.dp, Rb.Border, RoundedCornerShape(16.dp))
            .padding(16.dp),
    ) { content() }
}

/**
 * Settings row that opens a popup choice: label on the left, the
 * current value and a chevron on the right. Used instead of
 * segmented controls (v1.0.3, on the user's instruction — popups in
 * Settings, per the UI).
 */
@Composable
fun RbSettingRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 15.sp, color = Rb.Text, modifier = Modifier.weight(1f))
        Text(value, fontSize = 14.sp, color = Rb.PrimaryText, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(4.dp))
        Icon(
            Icons.Filled.KeyboardArrowRight,
            contentDescription = "Change $label",
            tint = Rb.Muted,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * App-styled dialog shell (v1.0.11, on the user's instruction —
 * the stock Material popups looked "very normal" next to the
 * app's UI): surface card with a 20dp radius, hairline border, a
 * navy accent bar beside the title, and a filled primary confirm
 * button. Every popup in the app goes through this shell.
 */
@Composable
fun RbDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmText: String? = null,
    onConfirm: (() -> Unit)? = null,
    dismissText: String? = "Cancel",
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(8.dp, RoundedCornerShape(20.dp))
                .clip(RoundedCornerShape(20.dp))
                .background(Rb.Surface)
                .border(1.dp, Rb.Border, RoundedCornerShape(20.dp))
                .padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .height(22.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Rb.Primary),
                )
                Spacer(Modifier.width(10.dp))
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Rb.Text)
            }
            Spacer(Modifier.height(14.dp))
            content()
            if (confirmText != null || dismissText != null) {
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (dismissText != null) {
                        TextButton(onClick = onDismiss) { Text(dismissText, color = Rb.Muted) }
                        Spacer(Modifier.width(8.dp))
                    }
                    if (confirmText != null && onConfirm != null) {
                        Button(
                            onClick = onConfirm,
                            colors = ButtonDefaults.buttonColors(containerColor = Rb.Primary),
                            shape = RoundedCornerShape(10.dp),
                        ) { Text(confirmText, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
        }
    }
}

/** One option in a [RbChoiceDialog]: the value plus a plain-language line. */
data class RbChoice(val value: String, val label: String, val description: String)

/** Popup single-choice picker: selectable cards, the picked one tinted with a check badge. */
@Composable
fun RbChoiceDialog(
    title: String,
    choices: List<RbChoice>,
    selected: String,
    onPick: (RbChoice) -> Unit,
    onDismiss: () -> Unit,
) {
    RbDialog(title = title, onDismiss = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (choice in choices) {
                val isSelected = choice.value == selected
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isSelected) tint(Rb.Primary) else Color.Transparent)
                        .border(
                            1.dp,
                            if (isSelected) Rb.Primary else Rb.Border,
                            RoundedCornerShape(12.dp),
                        )
                        .clickable { onPick(choice) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(choice.label, fontSize = 15.sp, color = Rb.Text, fontWeight = FontWeight.SemiBold)
                        Text(
                            choice.description, fontSize = 12.sp, color = Rb.Muted,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (isSelected) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(Rb.Primary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.Check, contentDescription = "Selected",
                                tint = Color.White, modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Popup that reports the result of an action (success or failure). */
@Composable
fun RbResultDialog(title: String, message: String, onDismiss: () -> Unit) {
    RbDialog(
        title = title,
        onDismiss = onDismiss,
        confirmText = "OK",
        onConfirm = onDismiss,
        dismissText = null,
    ) {
        Text(message, color = Rb.Text, fontSize = 14.sp)
    }
}

/**
 * Export action row: tinted icon badge, title, one-line subtitle,
 * and a spinner in place of the chevron while this action runs.
 */
@Composable
fun RbActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(tint(Rb.Primary)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = Rb.PrimaryText, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Rb.Text)
            Text(subtitle, fontSize = 12.sp, color = Rb.Muted)
        }
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = Rb.Primary,
                strokeWidth = 2.dp,
            )
        } else {
            Icon(
                Icons.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = Rb.Muted,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * Task-details popup (v1.0.17, the user's "Variation 3 — Date hero"
 * pick, with his two corrections: Start and Due sit SIDE BY SIDE in
 * equal boxes, and the priority chip shows the value only — never
 * the word "priority" after it). Opens on a SINGLE tap of a task
 * row; the edit form is reached only through this popup's
 * "Edit task" button. View-only otherwise: no delete button, no
 * Done toggle. Long titles/notes scroll inside the card; the card
 * height is capped so it can never overflow the screen.
 */
@Composable
fun TaskDetailsDialog(
    entry: Entry,
    onEdit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val date = try {
        LocalDate.parse(entry.startDate)
    } catch (_: Exception) {
        LocalDate.now()
    }
    // v1.0.18 (user's phone feedback on v1.0.17): the platform
    // default dialog width made the card look narrow and tall.
    // This dialog opts out of the platform width and takes 94% of
    // the screen, with tighter vertical spacing and smaller date
    // values in the Start | Due boxes. Other dialogs keep the
    // default width — the change is local to this call site.
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 600.dp)
                .shadow(8.dp, RoundedCornerShape(20.dp))
                .clip(RoundedCornerShape(20.dp))
                .background(Rb.Surface)
                .border(1.dp, Rb.Border, RoundedCornerShape(20.dp)),
        ) {
            // --- blue hero header: white date badge, full title,
            // full date line ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Rb.headerBrush())
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(CircleShape)
                        .background(Color.White),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        date.dayOfMonth.toString(),
                        color = Color(0xFF16324F),
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        ReportLogic.dateBadgeSub(entry.startDate),
                        color = Color(0xFF16324F),
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        entry.task,
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        ReportLogic.fullDisplayDate(entry.startDate),
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 13.sp,
                    )
                }
            }

            // --- scrollable body ---
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                // Chips: status (check + text) and priority (value only).
                Row {
                    RbChip(
                        if (entry.status == Entry.STATUS_COMPLETE) "✓ ${entry.status}" else entry.status,
                        statusColor(entry.status),
                    )
                    Spacer(Modifier.width(6.dp))
                    RbChip(entry.priority, priorityColor(entry.priority))
                }
                Spacer(Modifier.height(10.dp))

                // % complete: big value + progress bar in one tinted box.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Rb.Background)
                        .border(1.dp, Rb.Border, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        RbLabel("% Complete")
                        Text(
                            "${entry.percent}%",
                            color = statusColor(entry.status),
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(Modifier.width(16.dp))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(10.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Rb.Border),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(entry.percent.coerceIn(0, 100) / 100f)
                                .height(10.dp)
                                .clip(RoundedCornerShape(50))
                                .background(statusColor(entry.status)),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))

                // Start | Due — side by side, equal boxes (his correction).
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for ((label, iso) in listOf(
                        "Start date" to entry.startDate,
                        "Due date" to (entry.dueDate ?: ""),
                    )) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Rb.Background)
                                .border(1.dp, Rb.Border, RoundedCornerShape(12.dp))
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                        ) {
                            RbLabel(label)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                if (iso.isBlank()) "—" else ReportLogic.displayDate(iso),
                                color = Rb.Text,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

                if (entry.notes.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    RbLabel("Notes")
                    Spacer(Modifier.height(4.dp))
                    Text(entry.notes, color = Rb.Text, fontSize = 14.sp)
                }
            }

            // --- actions: Edit (filled) + Close (outlined), equal width ---
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onEdit,
                    modifier = Modifier.weight(1f).height(48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Rb.Primary),
                    shape = RoundedCornerShape(12.dp),
                ) { Text("Edit task", fontWeight = FontWeight.SemiBold) }
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                ) { Text("Close", color = Rb.PrimaryText, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

/**
 * Full-width Sunday / holiday / Special separator row. Special
 * days use the lighter orange fill requested in v1.0.19; other
 * markers keep the established marker orange. When [onClick] is
 * given the row is tappable and opens the marker in the edit form
 * (v1.0.12 — before this, markers could be created but never
 * edited: the row had no click handler at all); a small pencil at
 * the right edge signals it can be tapped.
 */
@Composable
fun MarkerRow(entry: Entry, onClick: (() -> Unit)? = null) {
    val special = ReportLogic.isSpecialMarker(entry)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (special) Rb.SpecialMarker else Rb.Marker)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            entry.markerLabel,
            color = Rb.MarkerText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 18.dp),
        )
        if (onClick != null) {
            Icon(
                Icons.Filled.Edit,
                contentDescription = "Edit marker",
                tint = Rb.MarkerText.copy(alpha = 0.75f),
                modifier = Modifier.align(Alignment.CenterEnd).size(15.dp),
            )
        }
    }
}
