package nl.constantdynamics.powerbooster.ui.checkin

import nl.constantdynamics.powerbooster.AppClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import nl.constantdynamics.powerbooster.MainViewModel
import nl.constantdynamics.powerbooster.R
import nl.constantdynamics.powerbooster.data.Repository
import nl.constantdynamics.powerbooster.planner.DayType
import nl.constantdynamics.powerbooster.planner.Morning
import nl.constantdynamics.powerbooster.planner.Planner
import nl.constantdynamics.powerbooster.planner.SleepQuality
import nl.constantdynamics.powerbooster.ui.Ph
import nl.constantdynamics.powerbooster.ui.common.Card
import nl.constantdynamics.powerbooster.ui.common.ChoiceChips
import nl.constantdynamics.powerbooster.ui.common.TimeDialog
import nl.constantdynamics.powerbooster.ui.common.TimeField
import nl.constantdynamics.powerbooster.ui.plan.Timeline
import nl.constantdynamics.powerbooster.ui.theme.Pb
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * The full morning check-in, when asked for ("Meer invullen", or doing it again later): how did you sleep, what kind
 * of day is it, when did you get up; then the day as a timeline to arrange before starting. Nothing is stored until
 * "Start mijn dag". The everyday way is one tap on a face, in the notification or on Vandaag.
 */
@Composable
fun CheckInScreen(vm: MainViewModel, onDone: () -> Unit) {
    val today by vm.today.collectAsState()
    val plan = today?.plan ?: return
    val t = vm.texts
    val c = Pb.colors
    var inputs by remember { mutableStateOf<Repository.DraftInputs?>(null) }
    LaunchedEffect(plan.date) { inputs = vm.draftInputs() }

    var step by remember { mutableStateOf(0) }
    // A check-in done again later in the day starts from the earlier answers.
    var score by remember { mutableStateOf(if (plan.checkedIn) plan.sleepScore else null) }
    // From before the 5-point scale only the quality is known; it stays until a face is picked.
    val sleep = score?.let { Morning.quality(it) } ?: if (plan.checkedIn) plan.sleep else null
    var sleepAuto by remember { mutableStateOf(false) }
    var bed by remember { mutableStateOf(plan.lastBed?.toLocalTime()) }
    var bedOpen by remember { mutableStateOf(false) }
    var type by remember { mutableStateOf(plan.dayType) }
    var otherType by remember { mutableStateOf(false) }
    val now = remember { AppClock.now() }
    var wake by remember {
        val planned = plan.anchors.wake
        // As in the notification: in the morning, now is the time you got up.
        mutableStateOf(if (!plan.checkedIn && now > planned.minusHours(3) && Morning.asking(plan, now)) Morning.wakeAt(plan, now) else planned.toLocalTime())
    }
    /** Last night's bedtime as a date and time: before the wake-up time it was after midnight, otherwise the evening before. */
    fun lastBed(b: LocalTime?, w: LocalTime): LocalDateTime? = b?.let { if (it < w) plan.date.atTime(it) else plan.date.minusDays(1).atTime(it) }
    fun sleepMinutes(b: LocalTime?, w: LocalTime): Long? =
        lastBed(b, w)?.let { nl.constantdynamics.powerbooster.planner.minutesBetween(it, plan.date.atTime(w)) }?.takeIf { it in 60..(18 * 60) }
    fun suggest(b: LocalTime?, w: LocalTime) {
        val minutes = sleepMinutes(b, w) ?: return
        if (score == null || sleepAuto) { score = Morning.scoreFromMinutes(minutes); sleepAuto = true }
    }
    val moves = remember { mutableStateListOf<Pair<String, LocalDateTime>>() }

    val inp = inputs
    if (step == 0 || inp == null) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(t.dateTitle(plan.date), style = MaterialTheme.typography.bodyMedium, color = c.muted)
            Text(stringResource(R.string.checkin_hi), style = MaterialTheme.typography.headlineSmall, color = c.ink, modifier = Modifier.semantics { heading() })
            SleepScale(score, { score = it; sleepAuto = false })
            if (sleep == SleepQuality.BAD) Card(bg = c.surf2) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Ph.sun, null, tint = c.acc2, modifier = Modifier.size(20.dp))
                    Text(stringResource(R.string.checkin_bad_night), style = MaterialTheme.typography.bodyMedium, color = c.ink)
                }
            }
            Text(
                t.s(when (plan.dayType) {
                    DayType.OFFICE -> R.string.checkin_daytype_office; DayType.HOME -> R.string.checkin_daytype_home; DayType.WEEKEND -> R.string.checkin_daytype_weekend
                    DayType.PAPA -> R.string.checkin_daytype_papa
                }),
                style = MaterialTheme.typography.titleMedium, color = c.ink,
            )
            ChoiceChips(listOf(true, false), !otherType, { if (it) t.s(R.string.yes) else t.s(R.string.checkin_daytype_other) }, {
                otherType = !it
                if (it) type = plan.dayType
            })
            if (otherType) {
                Text(stringResource(R.string.checkin_daytype_pick), style = MaterialTheme.typography.bodyMedium, color = c.muted)
                ChoiceChips(DayType.entries, type, { t.dayType(it) }, { type = it })
            }
            Text(stringResource(R.string.checkin_wake), style = MaterialTheme.typography.titleMedium, color = c.ink)
            TimeField(stringResource(R.string.set_wake), wake, { wake = it; suggest(bed, it) }, note = stringResource(R.string.checkin_wake_hint))
            // Optional: last night's bedtime gives the hours of sleep, and a first guess of how the night was.
            Text(stringResource(R.string.checkin_bed), style = MaterialTheme.typography.titleMedium, color = c.ink)
            val b = bed
            if (b == null) {
                TextButton(onClick = { bedOpen = true }) {
                    Icon(Ph.bed, null, tint = c.ink, modifier = Modifier.size(18.dp))
                    Text("  " + stringResource(R.string.checkin_bed_add), color = c.ink)
                }
            } else {
                TimeField(stringResource(R.string.checkin_bed_field), b, { bed = it; suggest(it, wake) },
                    note = sleepMinutes(b, wake)?.let { t.hoursMinutes(it) })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { vm.skipCheckIn(); onDone() }) { Text(stringResource(R.string.checkin_skip), color = c.muted) }
                Button(
                    onClick = { moves.clear(); step = 1 }, enabled = inp != null, modifier = Modifier.weight(1f).height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.acc, contentColor = c.onAcc),
                ) { Text(stringResource(R.string.next)) }
            }
        }
        if (bedOpen) TimeDialog(inp?.settings?.bed?.on(plan.date.minusDays(1).dayOfWeek) ?: LocalTime.of(23, 0), stringResource(R.string.checkin_bed),
            onDismiss = { bedOpen = false }) { picked -> bedOpen = false; bed = picked; suggest(picked, wake) }
        return
    }

    val draft = remember(type, wake, sleep, inp, plan.revision) { vm.draft(plan, type, wake, sleep, inp) }
    val arranged = remember(draft, moves.toList()) { moves.fold(draft) { p, (id, time) -> Planner.move(p, id, time, AppClock.now()) } }
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text(stringResource(R.string.checkin_plan), style = MaterialTheme.typography.headlineSmall, color = c.ink,
            modifier = Modifier.padding(top = 16.dp).semantics { heading() })
        Text(stringResource(R.string.checkin_plan_hint), style = MaterialTheme.typography.bodySmall, color = c.muted, modifier = Modifier.padding(vertical = 8.dp))
        Timeline(
            plan = arranged, now = null, texts = t,
            preview = { id, time -> Planner.move(arranged, id, time, AppClock.now()) },
            onMove = { id, time -> moves += id to time },
            onTap = { },
            onBusyTap = { },
            scroll = scroll,
            modifier = Modifier.weight(1f),
        )
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { step = 0 }) { Text(stringResource(R.string.back), color = c.ink) }
            if (moves.isNotEmpty()) TextButton(onClick = { moves.removeAt(moves.lastIndex) }) { Text(stringResource(R.string.plan_undo), color = c.ink) }
            Button(
                onClick = { vm.startDay(arranged.copy(lastBed = lastBed(bed, wake)), sleep, score); onDone() }, modifier = Modifier.weight(1f).height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = c.acc, contentColor = c.onAcc),
            ) {
                Icon(Ph.sunHorizon, null, modifier = Modifier.size(18.dp))
                Text("  " + stringResource(R.string.checkin_start))
            }
        }
    }
}

