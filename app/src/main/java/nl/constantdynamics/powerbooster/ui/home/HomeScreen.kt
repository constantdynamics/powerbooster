package nl.constantdynamics.powerbooster.ui.home

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.constantdynamics.powerbooster.MainViewModel
import nl.constantdynamics.powerbooster.R
import nl.constantdynamics.powerbooster.planner.CatchUp
import nl.constantdynamics.powerbooster.planner.CatchUpOffer
import nl.constantdynamics.powerbooster.planner.CatchUpOption
import nl.constantdynamics.powerbooster.planner.Choice
import nl.constantdynamics.powerbooster.planner.DayPlan
import nl.constantdynamics.powerbooster.planner.DayType
import nl.constantdynamics.powerbooster.planner.Kind
import nl.constantdynamics.powerbooster.planner.Moment
import nl.constantdynamics.powerbooster.planner.Progress
import nl.constantdynamics.powerbooster.planner.ProposalReason
import nl.constantdynamics.powerbooster.planner.Role as MRole
import nl.constantdynamics.powerbooster.planner.Status
import nl.constantdynamics.powerbooster.planner.Unplaced
import nl.constantdynamics.powerbooster.planner.Warnings
import nl.constantdynamics.powerbooster.planner.minutesBetween
import nl.constantdynamics.powerbooster.ui.ExerciseRequest
import nl.constantdynamics.powerbooster.ui.Ph
import nl.constantdynamics.powerbooster.ui.common.Card
import nl.constantdynamics.powerbooster.ui.common.CheckButton
import nl.constantdynamics.powerbooster.ui.common.KindBadge
import nl.constantdynamics.powerbooster.ui.common.Pill
import nl.constantdynamics.powerbooster.ui.common.ProgressTile
import nl.constantdynamics.powerbooster.ui.common.SectionTitle
import nl.constantdynamics.powerbooster.ui.checkin.SleepScale
import nl.constantdynamics.powerbooster.ui.common.Texts
import nl.constantdynamics.powerbooster.ui.common.WarningBox
import nl.constantdynamics.powerbooster.ui.common.hm
import nl.constantdynamics.powerbooster.ui.common.liters
import nl.constantdynamics.powerbooster.ui.theme.Pb
import java.time.LocalDateTime

@Composable
fun HomeScreen(
    vm: MainViewModel,
    onExercise: (ExerciseRequest) -> Unit,
    onCheckIn: () -> Unit,
    onSettings: () -> Unit,
) {
    val today by vm.today.collectAsState()
    val now by vm.now.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val week by vm.weekPercent.collectAsState()
    val plan = today?.plan ?: return
    val t = vm.texts
    val c = Pb.colors
    val context = LocalContext.current

    var laterFor by remember { mutableStateOf<String?>(null) }
    var optionsFor by remember { mutableStateOf<String?>(null) }
    var detailsFor by remember { mutableStateOf<String?>(null) }
    var energizer by remember { mutableStateOf(false) }
    var wakeSheet by remember { mutableStateOf(false) }

    val progress = Progress.of(plan)
    val overdue = CatchUp.overdue(plan, now)
    val open = plan.moments.filter { it.isOpen && it.time != null }.sortedBy { it.time }
    val next = open.firstOrNull { it.status == Status.PLANNED }
    val overdueShown = overdue.filter { it.id != next?.id }
    val rest = open.filter { it.id != next?.id && overdueShown.none { o -> o.id == it.id } }
    val done = plan.moments.filter { it.status == Status.DONE }.sortedByDescending { it.doneAt ?: it.time }
    val offers = remember(plan, now.minute / 5) { vm.catchUpOffers() }
    val endOfDay = next == null || now >= plan.anchors.bed.minusMinutes(60)

    fun start(m: Moment) {
        val ex = m.exerciseId
        if (m.kind == Kind.MOVEMENT && ex != null) onExercise(ExerciseRequest(ex, momentId = m.id)) else vm.done(m.id)
    }
    fun pick(m: Moment, ch: Choice) {
        optionsFor = null
        if (ch.exerciseId != null) onExercise(ExerciseRequest(ch.exerciseId!!, momentId = m.id, choice = ch)) else vm.choose(m.id, ch)
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Header(plan, progress, now, t, prefs?.updateVersion, onUpdate = {
                    prefs?.updateUrl?.let { url -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
                }, onSettings = onSettings, onWake = { wakeSheet = true })
            }
            // The morning question, right at the top: one tap starts the day, and the tap is the time you got up.
            if (!plan.checkedIn) item {
                Card(bg = c.lateBg) {
                    Text(stringResource(R.string.home_sleep_title), style = MaterialTheme.typography.titleMedium, color = c.ink,
                        modifier = Modifier.semantics { heading() })
                    SleepScale(selected = null, onPick = { vm.quickCheckIn(it) })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.home_sleep_hint), style = MaterialTheme.typography.bodySmall, color = c.muted,
                            modifier = Modifier.weight(1f))
                        TextButton(onClick = onCheckIn) { Text(stringResource(R.string.home_sleep_more), color = c.ink) }
                    }
                }
            }
            item { Tiles(plan, progress, week, t) }
            prefs?.openProposals?.firstOrNull()?.let { p ->
                item {
                    Card {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Ph.lightbulb, null, tint = c.acc2, modifier = Modifier.size(20.dp))
                            Text(stringResource(R.string.learn_title), style = MaterialTheme.typography.titleSmall, color = c.ink)
                        }
                        val day = p.weekday?.let { t.weekdayLong(it) } ?: ""
                        val res = when (p.reason) {
                            ProposalReason.OFTEN_SKIPPED -> R.string.learn_skipped
                            ProposalReason.LATER_HABIT -> R.string.learn_later
                            ProposalReason.EARLIER_HABIT -> R.string.learn_earlier
                        }
                        Text(stringResource(res, t.slot(p.kind), day, hm(p.from), hm(p.to)), style = MaterialTheme.typography.bodyMedium, color = c.ink)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { vm.answer(p, true) }, colors = ButtonDefaults.buttonColors(containerColor = c.acc, contentColor = c.onAcc)) { Text(stringResource(R.string.learn_yes)) }
                            OutlinedButton(onClick = { vm.answer(p, false) }) { Text(stringResource(R.string.learn_no), color = c.ink) }
                        }
                    }
                }
            }
            if (next != null) item {
                NextCard(next, plan, now, t,
                    onDone = { start(next) }, onCheck = { vm.done(next.id) }, onLater = { laterFor = next.id },
                    onOther = { optionsFor = next.id }, onFix = { vm.applyFix(next.id, it) })
            }
            if (overdueShown.isNotEmpty() || offers.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.home_overdue)) }
                offers.filter { it.kind == Kind.WATER }.forEach { offer ->
                    item { WaterOffer(offer, plan, t) { vm.catchUp(offer, it) } }
                }
                items(overdueShown, key = { "o-" + it.id }) { m ->
                    OverdueRow(m, plan, now, t, offers.firstOrNull { o -> o.kind != Kind.WATER && m.id in o.momentIds },
                        onDone = { vm.done(m.id) }, onCatchUp = { o, opt -> vm.catchUp(o, opt) }, onTap = { detailsFor = m.id })
                }
            }
            if (rest.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.home_rest)) }
                items(rest, key = { "r-" + it.id }) { m -> RestRow(m, plan, t, onCheck = { vm.done(m.id) }, onTap = { detailsFor = m.id }) }
            }
            // Only what is worth knowing: a coffee that no longer fits, or movement that had no room.
            val unplaced = plan.moments.filter {
                it.isOpen && it.time == null && (it.unplaced == Unplaced.AFTER_CAFFEINE_LIMIT || (it.unplaced == Unplaced.NO_ROOM && it.isActive && !it.bonus))
            }
            items(unplaced, key = { "u-" + it.id }) { m ->
                t.unplaced(m, plan)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.muted) }
            }
            if (endOfDay && progress.momentsDone > 0) item { EndOfDay(plan, progress, t) }
            if (done.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.home_completed)) }
                items(done, key = { "d-" + it.id }) { m -> DoneRow(m, plan, t, onUndo = { vm.undoDone(m.id) }, onTap = { detailsFor = m.id }) }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { energizer = true },
            containerColor = c.fab, contentColor = c.fabInk,
            icon = { Icon(Ph.lightning, null) }, text = { Text(stringResource(R.string.energizer_button)) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
        )
    }

    laterFor?.let { id -> plan.moment(id)?.let { m ->
        LaterSheet(m, plan, t, onLater = { laterFor = null; vm.later(id, it) }, onTime = { laterFor = null; vm.move(id, it) },
            onSkip = { laterFor = null; vm.skip(id) }, onDismiss = { laterFor = null })
    } }
    optionsFor?.let { id -> plan.moment(id)?.let { m ->
        val choices = remember(id, plan.revision) { vm.choices(id) }
        OptionsSheet(m, plan, t, choices, onPick = { pick(m, it) }, onDismiss = { optionsFor = null })
    } }
    detailsFor?.let { id -> plan.moment(id)?.let { m ->
        MomentSheet(m, plan, t,
            onTime = { detailsFor = null; vm.move(id, it) }, onUnpin = { detailsFor = null; vm.unpin(id) },
            onSkip = { detailsFor = null; vm.skip(id) }, onFix = { detailsFor = null; vm.applyFix(id, it) },
            onUndoDone = { detailsFor = null; vm.undoDone(id) }, onDone = { detailsFor = null; start(m) },
            onSwap = if (m.exerciseId != null) ({ detailsFor = null; vm.swapExercise(id) }) else null,
            onDismiss = { detailsFor = null }, now = now,
            onDoneAt = { detailsFor = null; vm.doneAt(id, it) }, onDoneTime = { detailsFor = null; vm.setDoneTime(id, it) })
    } }
    if (wakeSheet) WakeSheet(plan, now, t, onWake = { wakeSheet = false; vm.changeWake(it) },
        onCheckIn = { wakeSheet = false; onCheckIn() }, onDismiss = { wakeSheet = false })
    if (energizer) EnergizerSheet(t, options = { vm.energizer(it) }, onPick = { ch ->
        energizer = false
        if (ch.exerciseId != null) onExercise(ExerciseRequest(ch.exerciseId!!, choice = ch, energizer = true)) else vm.applyEnergizer(ch)
    }, onDismiss = { energizer = false })
}

@Composable
private fun Header(plan: DayPlan, p: Progress, now: LocalDateTime, t: Texts, update: String?, onUpdate: () -> Unit, onSettings: () -> Unit, onWake: () -> Unit) {
    val c = Pb.colors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(t.dayType(plan.dayType), when (plan.dayType) { DayType.OFFICE -> Ph.briefcase; DayType.HOME -> Ph.house; DayType.WEEKEND -> Ph.sun; DayType.PAPA -> Ph.baby })
                    // The wake-up time: tap to change it afterwards.
                    val wake = hm(plan.anchors.wake)
                    Pill(wake, Ph.alarm, modifier = Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onWake)
                        .semantics(mergeDescendants = true) { contentDescription = t.s(R.string.wake_a11y, wake) })
                }
                Text(t.dateTitle(plan.date), style = MaterialTheme.typography.headlineSmall, color = c.ink, modifier = Modifier.semantics { heading() })
                Text(t.s(R.string.home_moments_done, hm(now), p.momentsDone, p.momentsTotal), style = MaterialTheme.typography.bodyMedium, color = c.muted)
            }
            if (update != null) IconButton(onClick = onUpdate, modifier = Modifier.semantics { contentDescription = t.s(R.string.update_available, update) }) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(c.acc2), contentAlignment = Alignment.Center) {
                    Icon(Ph.downloadSimple, null, tint = c.surf)
                }
            }
            IconButton(onClick = onSettings, modifier = Modifier.semantics { contentDescription = t.s(R.string.nav_settings) }) {
                Box(Modifier.size(44.dp).clip(CircleShape).border(1.dp, c.line, CircleShape).background(c.surf), contentAlignment = Alignment.Center) {
                    Icon(Ph.gearSix, null, tint = c.ink)
                }
            }
        }
        LinearProgressIndicator(
            progress = { p.dayFraction }, modifier = Modifier.fillMaxWidth().height(10.dp), color = c.acc2, trackColor = c.track,
            strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {},
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Tiles(plan: DayPlan, p: Progress, week: Int?, t: Texts) {
    val c = Pb.colors
    val tiles = buildList {
        if (p.coffee.target > 0) add(Triple(Kind.COFFEE, t.s(R.string.progress_count, p.coffee.done, p.coffee.target), p.coffee.fraction))
        if (p.waterMl.target > 0) add(Triple(Kind.WATER, t.s(R.string.progress_water, liters(p.waterMl.done), liters(p.waterMl.target)), p.waterMl.fraction))
        if (p.movement.target > 0) add(Triple(Kind.MOVEMENT, t.s(R.string.progress_count, p.movement.done, p.movement.target), p.movement.fraction))
        if (p.walks.target > 0) add(Triple(Kind.WALK, t.s(R.string.progress_count, p.walks.done, p.walks.target), p.walks.fraction))
        if (p.tea.target > 0) add(Triple(Kind.TEA, t.s(R.string.progress_count, p.tea.done, p.tea.target), p.tea.fraction))
    }
    // null stands for the week tile.
    val cells: List<Triple<Kind, String, Float>?> = tiles + (if (week != null) listOf(null) else emptyList())
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        cells.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { cell ->
                    if (cell != null) ProgressTile(cell.first, t.category(cell.first), cell.second, cell.third, Modifier.weight(1f))
                    else Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).border(1.dp, c.line, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(t.s(R.string.home_week), style = MaterialTheme.typography.labelMedium, color = c.muted)
                        Text(t.s(R.string.home_week_value, week ?: 0), style = MaterialTheme.typography.titleSmall, color = c.ink)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private fun countdown(t: Texts, now: LocalDateTime, at: LocalDateTime): String {
    val m = minutesBetween(now, at)
    return when {
        m <= 0 -> t.s(R.string.home_now)
        m < 60 -> t.s(R.string.home_in_min, m.toInt())
        else -> t.s(R.string.home_in_hours, (m / 60).toInt(), (m % 60).toInt())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NextCard(
    m: Moment, plan: DayPlan, now: LocalDateTime, t: Texts,
    onDone: () -> Unit, onCheck: () -> Unit, onLater: () -> Unit, onOther: () -> Unit, onFix: (nl.constantdynamics.powerbooster.planner.Fix) -> Unit,
) {
    val c = Pb.colors
    var why by remember(m.id) { mutableStateOf(false) }
    val isExercise = m.kind == Kind.MOVEMENT && m.exerciseId != null
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(c.nextBg).padding(20.dp)
            .semantics(mergeDescendants = false) { contentDescription = t.s(R.string.home_next) },
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t.s(R.string.home_next).uppercase(), style = MaterialTheme.typography.labelMedium, color = c.nextMuted, modifier = Modifier.weight(1f))
            Pill(t.s(R.string.home_at, hm(m.time!!), countdown(t, now, m.time!!)), Ph.clock, bg = c.nextGhost, ink = c.nextInk)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            KindBadge(m, 56.dp, onColor = c.nextInk, bg = c.nextGhost)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(t.title(m, plan), style = MaterialTheme.typography.headlineSmall, color = c.nextInk)
                Text(t.subtitle(m), style = MaterialTheme.typography.bodyMedium, color = c.nextMuted)
            }
        }
        Row(
            Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { why = !why }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(t.s(R.string.home_why), style = MaterialTheme.typography.labelLarge, color = c.nextInk)
            Icon(if (why) Ph.caretUp else Ph.caretDown, null, tint = c.nextInk, modifier = Modifier.size(16.dp))
        }
        AnimatedVisibility(why) { Text(t.why(m, plan), style = MaterialTheme.typography.bodyMedium, color = c.nextInk) }
        Warnings.forMoment(plan, m.id)?.let { WarningBox(it, m, t, onFix) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = onDone, modifier = Modifier.weight(1f).height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = c.nextBtn, contentColor = c.nextBtnInk),
            ) {
                Icon(if (isExercise) Ph.play else Ph.check, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(t.s(if (isExercise) R.string.btn_start_exercise else R.string.btn_done))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isExercise) GhostButton(t.s(R.string.btn_done), Ph.check, onCheck)
            GhostButton(t.s(R.string.btn_later), Ph.clockCountdown, onLater)
            if (m.role != MRole.MICRO_STANDUP) GhostButton(t.s(R.string.btn_other), Ph.arrowsClockwise, onOther)
        }
    }
}

@Composable
private fun GhostButton(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    val c = Pb.colors
    TextButton(
        onClick = onClick, modifier = Modifier.height(48.dp).clip(CircleShape).background(c.nextGhost),
        colors = ButtonDefaults.textButtonColors(contentColor = c.nextInk),
    ) {
        Icon(icon, null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text)
    }
}

@Composable
private fun RestRow(m: Moment, plan: DayPlan, t: Texts, onCheck: () -> Unit, onTap: () -> Unit) {
    val c = Pb.colors
    val warn = Warnings.forMoment(plan, m.id)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onTap).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(hm(m.time!!), style = MaterialTheme.typography.labelLarge, color = c.ink, modifier = Modifier.width(48.dp))
        KindBadge(m, 36.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(t.title(m, plan), style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = c.ink)
            Text(t.subtitle(m), style = MaterialTheme.typography.bodySmall, color = c.muted)
            if (warn != null) Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ph.warningCircle, null, tint = c.warn, modifier = Modifier.size(14.dp))
                Text(t.warning(warn), style = MaterialTheme.typography.bodySmall, color = c.warn, maxLines = 2)
            }
        }
        if (m.role != MRole.MICRO_STANDUP) CheckButton(t.s(R.string.mark_done_a11y, t.title(m, plan)), false, onCheck)
    }
}

@Composable
private fun DoneRow(m: Moment, plan: DayPlan, t: Texts, onUndo: () -> Unit, onTap: () -> Unit) {
    val c = Pb.colors
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onTap).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(hm(m.doneAt ?: m.time!!), style = MaterialTheme.typography.bodySmall, color = c.muted, modifier = Modifier.width(48.dp))
        Icon(Ph.checkCircle, null, tint = c.good, modifier = Modifier.size(20.dp))
        Text(t.title(m, plan), style = MaterialTheme.typography.bodyMedium, color = c.muted, modifier = Modifier.weight(1f))
        TextButton(onClick = onUndo, modifier = Modifier.semantics { contentDescription = t.s(R.string.undo_done_a11y, t.title(m, plan)) }) {
            Text(t.s(R.string.home_undo), color = c.ink)
        }
    }
}

@Composable
private fun OverdueRow(
    m: Moment, plan: DayPlan, now: LocalDateTime, t: Texts, offer: CatchUpOffer?,
    onDone: () -> Unit, onCatchUp: (CatchUpOffer, CatchUpOption) -> Unit, onTap: () -> Unit,
) {
    val c = Pb.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.lateBg).border(1.dp, c.lateLine, RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClick = onTap).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KindBadge(m, 36.dp)
            Column(Modifier.weight(1f)) {
                Text(t.title(m, plan), style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = c.ink)
                val was = m.originalTime ?: m.time
                val line = when {
                    m.status == Status.MISSED -> was?.let { t.s(R.string.planned_was, hm(it)) }
                    m.time != null -> t.s(R.string.home_overdue_suggest, hm(m.time!!))
                    else -> null
                }
                line?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.muted) }
            }
            CheckButton(t.s(R.string.mark_done_a11y, t.title(m, plan)), false, onDone)
        }
        if (m.status == Status.MISSED) {
            if (offer != null && offer.options.isNotEmpty()) {
                offer.options.forEach { opt ->
                    val label = when (opt) {
                        is CatchUpOption.Smaller -> t.s(R.string.catchup_smaller,
                            if (m.kind == Kind.WALK) t.s(R.string.title_walk_short).lowercase() else (t.title(m.copy(exerciseId = opt.exerciseId, smaller = true), plan)).lowercase())
                        is CatchUpOption.Later -> t.s(R.string.catchup_later, hm(opt.time))
                        else -> null
                    }
                    if (label != null) OutlinedButton(onClick = { onCatchUp(offer, opt) }) { Text(label, color = c.ink) }
                }
            } else if (m.kind != Kind.WATER) {
                Text(t.s(R.string.home_overdue_none), style = MaterialTheme.typography.bodySmall, color = c.muted)
            }
        }
    }
}

@Composable
private fun WaterOffer(offer: CatchUpOffer, plan: DayPlan, t: Texts, onPick: (CatchUpOption) -> Unit) {
    val c = Pb.colors
    val glasses = (offer.behind + plan.rules.glassMl / 2) / plan.rules.glassMl
    Card(bg = c.lateBg) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Ph.drop, null, tint = c.water, modifier = Modifier.size(20.dp))
            Text(if (glasses <= 1) t.s(R.string.catchup_water_one) else t.s(R.string.catchup_water, glasses), style = MaterialTheme.typography.bodyMedium, color = c.ink)
        }
        offer.options.forEach { opt ->
            val label = when (opt) {
                is CatchUpOption.DrinkNow -> t.s(R.string.catchup_drink_now, opt.ml)
                CatchUpOption.Spread -> t.s(R.string.catchup_spread)
                is CatchUpOption.Stack -> plan.moment(opt.momentId)?.let { t.s(R.string.catchup_stack, t.title(it, plan).lowercase(), hm(opt.time)) }
                else -> null
            }
            if (label != null) OutlinedButton(onClick = { onPick(opt) }, modifier = Modifier.fillMaxWidth()) { Text(label, color = c.ink) }
        }
    }
}

@Composable
private fun EndOfDay(plan: DayPlan, p: Progress, t: Texts) {
    val c = Pb.colors
    Card(bg = c.surf2) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ph.confetti, null, tint = c.acc2)
            Text(t.s(R.string.eod_title), style = MaterialTheme.typography.titleMedium, color = c.ink)
        }
        Text(t.s(R.string.eod_done, p.momentsDone, p.momentsTotal), color = c.ink, style = MaterialTheme.typography.bodyMedium)
        if (p.waterMl.done > 0) Text(t.s(R.string.eod_water, liters(p.waterMl.done)), color = c.ink, style = MaterialTheme.typography.bodyMedium)
        if (p.movement.done > 0) Text(t.s(R.string.eod_move, p.movement.done), color = c.ink, style = MaterialTheme.typography.bodyMedium)
        if (p.walks.done > 0) Text(t.s(R.string.eod_walk, p.walks.done), color = c.ink, style = MaterialTheme.typography.bodyMedium)
        Text(t.eodClose(plan.date.dayOfYear), color = c.muted, style = MaterialTheme.typography.bodyMedium)
    }
}
