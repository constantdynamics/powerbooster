package nl.constantdynamics.powerbooster.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import nl.constantdynamics.powerbooster.R
import nl.constantdynamics.powerbooster.planner.Choice
import nl.constantdynamics.powerbooster.planner.ChoiceType
import nl.constantdynamics.powerbooster.planner.DayPlan
import nl.constantdynamics.powerbooster.planner.EnergyNeed
import nl.constantdynamics.powerbooster.planner.Kind
import nl.constantdynamics.powerbooster.planner.Moment
import nl.constantdynamics.powerbooster.planner.Status
import nl.constantdynamics.powerbooster.planner.Warnings
import nl.constantdynamics.powerbooster.ui.Ph
import nl.constantdynamics.powerbooster.ui.common.KindBadge
import nl.constantdynamics.powerbooster.ui.common.Texts
import nl.constantdynamics.powerbooster.ui.common.TimeDialog
import nl.constantdynamics.powerbooster.ui.common.WarningBox
import nl.constantdynamics.powerbooster.ui.common.hm
import nl.constantdynamics.powerbooster.ui.common.kindIcon
import nl.constantdynamics.powerbooster.ui.theme.Pb
import nl.constantdynamics.powerbooster.planner.Fix
import java.time.LocalDateTime
import java.time.LocalTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Pb.colors.bg,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) { content() }
    }
}

@Composable
fun SheetOption(icon: ImageVector?, iconTint: androidx.compose.ui.graphics.Color?, title: String, sub: String?, onClick: () -> Unit) {
    val c = Pb.colors
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surf).border(1.dp, c.line, RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = iconTint ?: c.ink, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = c.ink)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = c.muted)
        }
        Icon(Ph.caretRight, null, tint = c.muted, modifier = Modifier.size(18.dp))
    }
}

/** Later: a few minutes on, another time, or not today. */
@Composable
fun LaterSheet(m: Moment, plan: DayPlan, texts: Texts, onLater: (Int) -> Unit, onTime: (LocalDateTime) -> Unit, onSkip: () -> Unit, onDismiss: () -> Unit) {
    var pick by remember { mutableStateOf(false) }
    Sheet(onDismiss) {
        Text(texts.title(m, plan), style = MaterialTheme.typography.titleLarge, color = Pb.colors.ink)
        SheetOption(Ph.clockCountdown, null, stringResource(R.string.later_15), null) { onLater(15) }
        SheetOption(Ph.clockCountdown, null, stringResource(R.string.later_30), null) { onLater(30) }
        SheetOption(Ph.clockCountdown, null, stringResource(R.string.later_60), null) { onLater(60) }
        SheetOption(Ph.clock, null, stringResource(R.string.plan_pick_time), null) { pick = true }
        SheetOption(Ph.skipForward, null, stringResource(R.string.home_not_today), null) { onSkip() }
    }
    if (pick) TimeDialog(m.time?.toLocalTime() ?: LocalTime.now(), onDismiss = { pick = false }) { t ->
        pick = false
        onTime(plan.dateTimeFor(t))
    }
}

/** When the day started: change it afterwards, or do the morning check-in again. */
@Composable
fun WakeSheet(plan: DayPlan, now: LocalDateTime, texts: Texts, onWake: (LocalTime) -> Unit, onCheckIn: () -> Unit, onDismiss: () -> Unit) {
    val c = Pb.colors
    var pick by remember { mutableStateOf(false) }
    Sheet(onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Ph.alarm, null, tint = c.acc2, modifier = Modifier.size(28.dp))
            Text(texts.s(R.string.wake_title, hm(plan.anchors.wake)), style = MaterialTheme.typography.titleLarge, color = c.ink)
        }
        Text(stringResource(R.string.wake_hint), style = MaterialTheme.typography.bodyMedium, color = c.ink)
        plan.sleepMinutes?.let { Text(texts.s(R.string.wake_sleep, texts.hoursMinutes(it)), style = MaterialTheme.typography.bodyMedium, color = c.muted) }
        Spacer(Modifier.height(4.dp))
        SheetOption(Ph.alarm, c.acc2, stringResource(R.string.wake_change), null) { pick = true }
        SheetOption(Ph.sunHorizon, null, stringResource(R.string.wake_checkin_again), stringResource(R.string.wake_checkin_again_sub), onCheckIn)
    }
    if (pick) TimeDialog(plan.anchors.wake.toLocalTime(), stringResource(R.string.wake_change), onDismiss = { pick = false }) { t ->
        pick = false
        // Waking up lies in the past: a time after now means now.
        val at = plan.date.atTime(t).let { if (it > now) now.withSecond(0).withNano(0).withMinute(now.minute / 5 * 5) else it }
        onWake(at.toLocalTime())
    }
}

/** A wall-clock time within this plan day; times after midnight belong to the night after it. */
fun DayPlan.dateTimeFor(t: LocalTime): LocalDateTime {
    val sameDay = date.atTime(t)
    return if (sameDay < anchors.wake.minusHours(2) && anchors.bed.toLocalDate() > date) sameDay.plusDays(1) else sameDay
}

/** "Andere optie": the planned one first, then two or so others that help what is behind today. */
@Composable
fun OptionsSheet(m: Moment, plan: DayPlan, texts: Texts, choices: List<Choice>, onPick: (Choice) -> Unit, onDismiss: () -> Unit) {
    val c = Pb.colors
    Sheet(onDismiss) {
        Text(stringResource(R.string.choices_title), style = MaterialTheme.typography.titleLarge, color = c.ink)
        Text(stringResource(R.string.choices_hint), style = MaterialTheme.typography.bodyMedium, color = c.muted)
        choices.forEach { ch ->
            val title = if (ch.type == ChoiceType.PLANNED) "${texts.choice(ch)}: ${texts.title(m, plan)}" else texts.choice(ch)
            val kind = ch.countsAs ?: m.kind
            SheetOption(choiceIcon(ch, kind), c.of(kind), title, texts.countsAs(ch)) { onPick(ch) }
        }
    }
}

fun choiceIcon(ch: Choice, kind: Kind): ImageVector = when (ch.type) {
    ChoiceType.OUTSIDE -> Ph.sun
    ChoiceType.BREATHING -> Ph.flowerLotus
    ChoiceType.EYES -> Ph.eye
    ChoiceType.STAIRS -> Ph.sneakerMove
    ChoiceType.KIDS -> Ph.baby
    ChoiceType.WATER_SHOULDERS -> Ph.drop
    else -> kindIcon(kind)
}

/** "Ik kan wel een energizer gebruiken": what kind of energy, then three quick wins of 1 to 3 minutes. */
@Composable
fun EnergizerSheet(texts: Texts, options: (EnergyNeed) -> List<Choice>, onPick: (Choice) -> Unit, onDismiss: () -> Unit) {
    val c = Pb.colors
    var need by remember { mutableStateOf<EnergyNeed?>(null) }
    Sheet(onDismiss) {
        Text(stringResource(R.string.energizer_title), style = MaterialTheme.typography.titleLarge, color = c.ink)
        val n = need
        if (n == null) {
            Text(stringResource(R.string.energizer_question), style = MaterialTheme.typography.bodyMedium, color = c.muted)
            SheetOption(Ph.brain, c.water, stringResource(R.string.need_mental), stringResource(R.string.need_mental_sub)) { need = EnergyNeed.MENTAL }
            SheetOption(Ph.heartbeat, c.move, stringResource(R.string.need_physical), stringResource(R.string.need_physical_sub)) { need = EnergyNeed.PHYSICAL }
            SheetOption(Ph.drop, c.water, stringResource(R.string.need_hydration), stringResource(R.string.need_hydration_sub)) { need = EnergyNeed.HYDRATION }
        } else {
            Text(stringResource(R.string.energizer_options), style = MaterialTheme.typography.titleSmall, color = c.ink)
            val list = remember(n) { options(n) }
            list.forEach { ch ->
                val kind = ch.countsAs ?: Kind.MOVEMENT
                val sub = listOfNotNull(if (ch.minutes > 0) texts.minutes(ch.minutes) else null, texts.countsAs(ch)).joinToString(" · ")
                SheetOption(choiceIcon(ch, kind), c.of(kind), texts.choice(ch), sub.ifBlank { null }) { onPick(ch) }
            }
            Text(stringResource(R.string.energizer_counts), style = MaterialTheme.typography.bodySmall, color = c.muted)
        }
    }
}

/** Details of a moment in the plan: why, warnings with compromises, and ways to change it without dragging. */
@Composable
fun MomentSheet(
    m: Moment, plan: DayPlan, texts: Texts,
    onTime: (LocalDateTime) -> Unit, onUnpin: () -> Unit, onSkip: () -> Unit, onFix: (Fix) -> Unit,
    onUndoDone: () -> Unit, onDone: () -> Unit, onSwap: (() -> Unit)?, onDismiss: () -> Unit,
    now: LocalDateTime? = null,
    /** Ticked off afterwards with its real time; null where that does not apply (the check-in). */
    onDoneAt: ((LocalDateTime) -> Unit)? = null,
    /** The real time of something already done. */
    onDoneTime: ((LocalDateTime) -> Unit)? = null,
) {
    val c = Pb.colors
    var pick by remember { mutableStateOf(false) }
    var pickDone by remember { mutableStateOf(false) }
    Sheet(onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KindBadge(m, 44.dp)
            Column(Modifier.weight(1f)) {
                Text(texts.title(m, plan), style = MaterialTheme.typography.titleLarge, color = c.ink)
                Text(listOfNotNull(m.at?.let { hm(it) }, texts.subtitle(m).ifBlank { null }).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = c.muted)
            }
        }
        Text(texts.why(m, plan), style = MaterialTheme.typography.bodyMedium, color = c.ink)
        Warnings.forMoment(plan, m.id)?.let { w -> WarningBox(w, m, texts, onFix) }
        Spacer(Modifier.height(4.dp))
        if (m.status == Status.DONE) {
            m.doneAt?.let { Text(texts.s(R.string.done_at, hm(it)), style = MaterialTheme.typography.bodyMedium, color = c.muted) }
            if (onDoneTime != null) SheetOption(Ph.clock, null, stringResource(R.string.done_time_change), stringResource(R.string.done_time_change_sub)) { pickDone = true }
            SheetOption(Ph.arrowCounterClockwise, null, stringResource(R.string.home_undo), null, onUndoDone)
        } else {
            SheetOption(Ph.check, c.good, stringResource(R.string.btn_done), null, onDone)
            // Already done earlier, only not ticked off: with the real time.
            if (onDoneAt != null && now != null && plan.anchors.wake < now) {
                SheetOption(Ph.checkCircle, c.good, stringResource(R.string.done_at_pick), stringResource(R.string.done_at_pick_sub)) { pickDone = true }
            }
            SheetOption(Ph.clock, null, stringResource(R.string.plan_pick_time), null) { pick = true }
            if (m.pinned) SheetOption(Ph.target, null, stringResource(R.string.plan_unpin), stringResource(R.string.pinned_by_you), onUnpin)
            if (onSwap != null) SheetOption(Ph.arrowsClockwise, null, stringResource(R.string.ex_swap), null, onSwap)
            if (m.kind == Kind.COFFEE) SheetOption(Ph.plant, c.tea, stringResource(R.string.fix_decaf), null) { onFix(Fix.DecafTea) }
            SheetOption(Ph.skipForward, null, stringResource(R.string.home_not_today), null, onSkip)
        }
    }
    if (pick) TimeDialog(m.time?.toLocalTime() ?: LocalTime.now(), onDismiss = { pick = false }) { t ->
        pick = false
        onTime(plan.dateTimeFor(t))
    }
    if (pickDone) {
        val initial = (if (m.status == Status.DONE) m.doneAt else m.time?.takeIf { now == null || it <= now }) ?: now ?: m.time ?: plan.anchors.wake
        TimeDialog(initial.toLocalTime(), stringResource(if (m.status == Status.DONE) R.string.done_time_change else R.string.done_at_pick),
            onDismiss = { pickDone = false }) { t ->
            pickDone = false
            // Never in the future, never before waking up.
            val at = plan.dateTimeFor(t).let { if (now != null && it > now) now else it }.let { maxOf(it, plan.anchors.wake) }
            if (m.status == Status.DONE) onDoneTime?.invoke(at) else onDoneAt?.invoke(at)
        }
    }
}

