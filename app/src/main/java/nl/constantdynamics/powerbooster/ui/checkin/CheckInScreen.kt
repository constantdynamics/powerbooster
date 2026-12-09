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
import nl.constantdynamics.powerbooster.planner.Planner
import nl.constantdynamics.powerbooster.planner.SleepQuality
import nl.constantdynamics.powerbooster.planner.roundTo
import nl.constantdynamics.powerbooster.ui.Ph
import nl.constantdynamics.powerbooster.ui.common.Card
import nl.constantdynamics.powerbooster.ui.common.ChoiceChips
import nl.constantdynamics.powerbooster.ui.common.TimeField
import nl.constantdynamics.powerbooster.ui.plan.Timeline
import nl.constantdynamics.powerbooster.ui.theme.Pb
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * The morning check-in: how did you sleep, what kind of day is it, when did you get up; then the day as a timeline
 * to arrange before starting. Nothing is stored until "Start mijn dag".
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
    var sleep by remember { mutableStateOf<SleepQuality?>(null) }
    var type by remember { mutableStateOf(plan.dayType) }
    var otherType by remember { mutableStateOf(false) }
    val now = remember { AppClock.now() }
    var wake by remember {
        val planned = plan.anchors.wake
        mutableStateOf(if (now < planned && now > planned.minusHours(3)) now.roundTo(5).toLocalTime() else planned.toLocalTime())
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
            ChoiceChips(SleepQuality.entries, sleep, { t.s(when (it) {
                SleepQuality.GOOD -> R.string.sleep_good; SleepQuality.OKAY -> R.string.sleep_okay; SleepQuality.BAD -> R.string.sleep_bad
            }) }, { sleep = it })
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
            TimeField(stringResource(R.string.set_wake), wake, { wake = it }, note = stringResource(R.string.checkin_wake_hint))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { vm.skipCheckIn(); onDone() }) { Text(stringResource(R.string.checkin_skip), color = c.muted) }
                Button(
                    onClick = { moves.clear(); step = 1 }, enabled = inp != null, modifier = Modifier.weight(1f).height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.acc, contentColor = c.onAcc),
                ) { Text(stringResource(R.string.next)) }
            }
        }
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
                onClick = { vm.startDay(arranged, sleep); onDone() }, modifier = Modifier.weight(1f).height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = c.acc, contentColor = c.onAcc),
            ) {
                Icon(Ph.sunHorizon, null, modifier = Modifier.size(18.dp))
                Text("  " + stringResource(R.string.checkin_start))
            }
        }
    }
}

