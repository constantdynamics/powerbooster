package nl.constantdynamics.powerbooster.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import nl.constantdynamics.powerbooster.MainViewModel
import nl.constantdynamics.powerbooster.R
import nl.constantdynamics.powerbooster.planner.BusyPeriod
import nl.constantdynamics.powerbooster.planner.DayPlan
import nl.constantdynamics.powerbooster.planner.Planner
import nl.constantdynamics.powerbooster.planner.minutesBetween
import nl.constantdynamics.powerbooster.ui.ExerciseRequest
import nl.constantdynamics.powerbooster.ui.Ph
import nl.constantdynamics.powerbooster.ui.common.TimeField
import nl.constantdynamics.powerbooster.ui.common.hm
import nl.constantdynamics.powerbooster.ui.home.MomentSheet
import nl.constantdynamics.powerbooster.ui.home.WakeSheet
import nl.constantdynamics.powerbooster.ui.home.dateTimeFor
import nl.constantdynamics.powerbooster.ui.theme.Pb
import java.time.LocalTime
import java.time.temporal.ChronoUnit

@Composable
fun PlanScreen(vm: MainViewModel, onExercise: (ExerciseRequest) -> Unit, onCheckIn: () -> Unit = {}) {
    val today by vm.today.collectAsState()
    val now by vm.now.collectAsState()
    val state = today ?: return
    val plan = state.plan
    val t = vm.texts
    val c = Pb.colors
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    var detailsFor by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<BusyPeriod?>(null) }
    var addBusy by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var wakeSheet by remember { mutableStateOf(false) }

    LaunchedEffect(plan.date) {
        val start = timelineStart(plan, wakeDraggable = true)
        val minutes = minutesBetween(start, now).coerceAtLeast(0)
        // Early in the day the wake-up marker stays in view; later on, now does.
        val wake = minutesBetween(start, plan.anchors.wake)
        val top = if (minutes - wake < 150) (wake * 2.8f).dp - 60.dp else (minutes * 2.8f).dp - 120.dp
        scroll.scrollTo(with(density) { top.toPx() }.toInt().coerceAtLeast(0))
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.plan_title), style = MaterialTheme.typography.headlineSmall, color = c.ink, modifier = Modifier.semantics { heading() })
                Text("${t.dateTitle(plan.date)} · ${t.dayType(plan.dayType)}", style = MaterialTheme.typography.bodyMedium, color = c.muted)
            }
            IconButton(onClick = { vm.undo() }, enabled = state.canUndo, modifier = Modifier.semantics { contentDescription = t.s(R.string.plan_undo) }) {
                Icon(Ph.arrowCounterClockwise, null, tint = if (state.canUndo) c.ink else c.line)
            }
            IconButton(onClick = { vm.redo() }, enabled = state.canRedo, modifier = Modifier.semantics { contentDescription = t.s(R.string.plan_redo) }) {
                Icon(Ph.arrowsClockwise, null, tint = if (state.canRedo) c.ink else c.line)
            }
            IconButton(onClick = { addBusy = true }, modifier = Modifier.semantics { contentDescription = t.s(R.string.busy_title) }) {
                Icon(Ph.calendarDots, null, tint = c.ink)
            }
            IconButton(onClick = { confirmReset = true }, modifier = Modifier.semantics { contentDescription = t.s(R.string.plan_reset) }) {
                Icon(Ph.repeat, null, tint = c.ink)
            }
        }
        Text(stringResource(R.string.plan_hint), style = MaterialTheme.typography.bodySmall, color = c.muted, modifier = Modifier.padding(vertical = 8.dp))
        Timeline(
            plan = plan, now = now, texts = t,
            preview = { id, time -> Planner.move(plan, id, time, now) },
            onMove = { id, time -> vm.move(id, time) },
            onTap = { detailsFor = it },
            onBusyTap = { busy = it },
            scroll = scroll,
            modifier = Modifier.weight(1f),
            wakePreview = { vm.wakePreview(plan, it) },
            onWake = { vm.changeWake(it) },
            onWakeTap = { wakeSheet = true },
        )
    }

    detailsFor?.let { id -> plan.moment(id)?.let { m ->
        MomentSheet(m, plan, t,
            onTime = { detailsFor = null; vm.move(id, it) }, onUnpin = { detailsFor = null; vm.unpin(id) },
            onSkip = { detailsFor = null; vm.skip(id) }, onFix = { detailsFor = null; vm.applyFix(id, it) },
            onUndoDone = { detailsFor = null; vm.undoDone(id) },
            onDone = {
                detailsFor = null
                val ex = m.exerciseId
                if (ex != null) onExercise(ExerciseRequest(ex, momentId = id)) else vm.done(id)
            },
            onSwap = if (m.exerciseId != null) ({ detailsFor = null; vm.swapExercise(id) }) else null,
            onDismiss = { detailsFor = null }, now = now,
            onDoneAt = { detailsFor = null; vm.doneAt(id, it) }, onDoneTime = { detailsFor = null; vm.setDoneTime(id, it) })
    } }
    if (wakeSheet) WakeSheet(plan, now, t, onWake = { wakeSheet = false; vm.changeWake(it) },
        onCheckIn = { wakeSheet = false; onCheckIn() }, onDismiss = { wakeSheet = false })
    busy?.let { b ->
        AlertDialog(
            onDismissRequest = { busy = null },
            title = { Text(stringResource(R.string.busy_title)) },
            text = { Text(t.s(R.string.plan_busy_a11y, hm(b.start), hm(b.end), b.label.ifBlank { t.s(R.string.busy_default) })) },
            confirmButton = { TextButton(onClick = { vm.removeBusy(b.id); busy = null }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { busy = null }) { Text(stringResource(R.string.close)) } },
        )
    }
    if (addBusy) BusyDialog(plan, now.toLocalTime(), onDismiss = { addBusy = false }) { from, to, label ->
        addBusy = false
        vm.addBusy(plan.dateTimeFor(from), plan.dateTimeFor(to), label)
    }
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text(stringResource(R.string.plan_reset)) },
        text = { Text(stringResource(R.string.update_today_text)) },
        confirmButton = { TextButton(onClick = { confirmReset = false; vm.reset() }) { Text(stringResource(R.string.plan_reset)) } },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun BusyDialog(plan: DayPlan, now: LocalTime, onDismiss: () -> Unit, onAdd: (LocalTime, LocalTime, String) -> Unit) {
    val startDefault = now.plusMinutes(30).truncatedTo(ChronoUnit.HOURS).let { if (it < now) it.plusHours(1) else it }
    var from by remember { mutableStateOf(startDefault) }
    var to by remember { mutableStateOf(startDefault.plusHours(1)) }
    var label by remember { mutableStateOf("") }
    val valid = plan.dateTimeFor(to) > plan.dateTimeFor(from)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.busy_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TimeField(stringResource(R.string.busy_from), from, { from = it; if (!(plan.dateTimeFor(to) > plan.dateTimeFor(it))) to = it.plusHours(1) })
                TimeField(stringResource(R.string.busy_to), to, { to = it })
                OutlinedTextField(label, { label = it.take(40) }, label = { Text(stringResource(R.string.busy_label)) }, singleLine = true)
                Text(stringResource(R.string.busy_hint), style = MaterialTheme.typography.bodySmall, color = Pb.colors.muted)
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(from, to, label.trim()) }, enabled = valid) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
