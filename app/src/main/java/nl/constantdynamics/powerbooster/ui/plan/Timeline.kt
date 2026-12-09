package nl.constantdynamics.powerbooster.ui.plan

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import nl.constantdynamics.powerbooster.R
import nl.constantdynamics.powerbooster.planner.BusyPeriod
import nl.constantdynamics.powerbooster.planner.DayPlan
import nl.constantdynamics.powerbooster.planner.Moment
import nl.constantdynamics.powerbooster.planner.Status
import nl.constantdynamics.powerbooster.planner.Warnings
import nl.constantdynamics.powerbooster.planner.minutesBetween
import nl.constantdynamics.powerbooster.planner.roundTo
import nl.constantdynamics.powerbooster.ui.Ph
import nl.constantdynamics.powerbooster.ui.common.Texts
import nl.constantdynamics.powerbooster.ui.common.hm
import nl.constantdynamics.powerbooster.ui.common.momentIcon
import nl.constantdynamics.powerbooster.ui.theme.Pb
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

private const val DP_PER_MIN = 2.8f
private val BLOCK_H = 40.dp
private val LABEL_W = 52.dp

/**
 * The day as a vertical time axis. Hold a block and drag it: the time follows the finger in steps of 5 minutes, the
 * other blocks move along live (the planner rebalances around the dragged one), and a warning shows when the new
 * time is not ideal. Let go to keep it there. Tapping a block opens its details, which also offer picking a time
 * without dragging. Screen readers get "15 minutes earlier/later" actions.
 */
@Composable
fun Timeline(
    plan: DayPlan,
    now: LocalDateTime?,
    texts: Texts,
    preview: (id: String, time: LocalDateTime) -> DayPlan,
    onMove: (id: String, time: LocalDateTime) -> Unit,
    onTap: (id: String) -> Unit,
    onBusyTap: (BusyPeriod) -> Unit,
    scroll: ScrollState,
    modifier: Modifier = Modifier,
    /** The plan as if the day had started at another time; with [onWake], the wake-up time can be dragged. */
    wakePreview: ((LocalTime) -> DayPlan)? = null,
    onWake: ((LocalTime) -> Unit)? = null,
    onWakeTap: () -> Unit = {},
) {
    val c = Pb.colors
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val start = timelineStart(plan, onWake != null)
    val end = plan.anchors.bed.plusMinutes(59).truncatedTo(ChronoUnit.HOURS)
    val totalMin = minutesBetween(start, end).toInt()
    val pxPerMin = with(density) { DP_PER_MIN.dp.toPx() }
    fun yOf(t: LocalDateTime) = (minutesBetween(start, t) * DP_PER_MIN).dp

    var dragId by remember { mutableStateOf<String?>(null) }
    var dragDy by remember { mutableFloatStateOf(0f) }
    var scrollAtStart by remember { mutableIntStateOf(0) }
    var viewport by remember { mutableIntStateOf(0) }
    var committed by remember { mutableStateOf<Pair<String, LocalDateTime>?>(null) }
    var wakeDrag by remember { mutableStateOf(false) }
    var committedWake by remember { mutableStateOf<LocalDateTime?>(null) }
    LaunchedEffect(plan) { committed = null; committedWake = null }

    /** Where the dragged wake-up time is: in steps of 5 minutes, not before the axis, not after now. */
    fun wakeTarget(): LocalDateTime {
        val minutes = ((dragDy + (scroll.value - scrollAtStart)) / pxPerMin).toLong()
        val t = plan.anchors.wake.plusMinutes(minutes).roundTo(5)
        val latest = plan.anchors.bed.minusHours(4).let { b -> now?.let { n -> minOf(b, n.withSecond(0).withNano(0).withMinute(n.minute / 5 * 5)) } ?: b }
        return maxOf(minOf(t, latest), start)
    }
    val wakeAt = if (wakeDrag) wakeTarget() else committedWake ?: plan.anchors.wake
    LaunchedEffect(wakeAt) { if (wakeDrag) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }

    fun targetFor(m: Moment): LocalDateTime {
        val minutes = ((dragDy + (scroll.value - scrollAtStart)) / pxPerMin).toLong()
        val t = m.time!!.plusMinutes(minutes).roundTo(5)
        val lo = plan.anchors.wake
        val hi = plan.anchors.bed.minusMinutes(15)
        return if (t < lo) lo else if (t > hi) hi else t
    }

    val dragged = dragId?.let { plan.moment(it) }
    val target = dragged?.let { targetFor(it) }
    var lastTarget by remember { mutableStateOf<LocalDateTime?>(null) }
    LaunchedEffect(target) {
        if (target != null && lastTarget != null && target != lastTarget) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        lastTarget = target
    }
    val shown = when {
        wakePreview != null && (wakeDrag || committedWake != null) && wakeAt != plan.anchors.wake ->
            remember(wakeAt, plan) { wakePreview(wakeAt.toLocalTime()) }
        dragged != null && target != null -> remember(dragged.id, target, plan) { preview(dragged.id, target) }
        committed != null -> remember(committed, plan) { preview(committed!!.first, committed!!.second) }
        else -> plan
    }
    val warning = if (dragged != null && target != null) remember(dragged.id, target, plan) { Warnings.preview(plan, dragged.id, target) } else null

    // Scroll along while dragging near the top or bottom edge.
    LaunchedEffect(dragId) {
        if (dragId == null) return@LaunchedEffect
        val edge = with(density) { 72.dp.toPx() }
        while (dragId != null) {
            val m = plan.moment(dragId!!) ?: break
            val top = with(density) { yOf(m.time!!).toPx() } + dragDy + (scroll.value - scrollAtStart)
            val inView = top - scroll.value
            when {
                inView < edge && scroll.value > 0 -> scroll.scrollBy(-12f)
                inView > viewport - edge && scroll.value < scroll.maxValue -> scroll.scrollBy(12f)
            }
            delay(16)
        }
    }

    val visible = shown.moments.filter { it.at != null && it.status != Status.SKIPPED && it.status != Status.MISSED }.sortedBy { it.at }
    // Lanes: a block that would overlap the one before shifts right a little, so both stay readable.
    val lanes = HashMap<String, Int>()
    run {
        val laneEnds = ArrayList<LocalDateTime>()
        for (m in visible) {
            val t = m.at!!
            val blockEnd = t.plusMinutes((BLOCK_H.value / DP_PER_MIN).toLong())
            var lane = laneEnds.indexOfFirst { it <= t }
            if (lane == -1) { laneEnds += blockEnd; lane = laneEnds.lastIndex } else laneEnds[lane] = blockEnd
            lanes[m.id] = lane.coerceAtMost(3)
        }
    }

    BoxWithConstraints(modifier.fillMaxSize().onSizeChanged { viewport = it.height }) {
        Box(Modifier.fillMaxWidth().verticalScroll(scroll)) {
            Box(Modifier.fillMaxWidth().height((totalMin * DP_PER_MIN).dp + BLOCK_H + 24.dp).padding(top = 12.dp)) {
                // Hours
                var h = start
                while (h <= end) {
                    val y = yOf(h)
                    Row(Modifier.offset(y = y - 8.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(hm(h), style = MaterialTheme.typography.labelMedium, color = c.muted, modifier = Modifier.width(LABEL_W))
                        Box(Modifier.weight(1f).height(1.dp).background(c.line))
                    }
                    h = h.plusHours(1)
                }
                // Busy periods
                shown.busy.forEach { b ->
                    val top = yOf(maxOf(b.start, start))
                    val height = (minutesBetween(maxOf(b.start, start), b.end) * DP_PER_MIN).dp
                    Box(
                        Modifier.offset(y = top).padding(start = LABEL_W, end = 4.dp).fillMaxWidth().height(height)
                            .clip(RoundedCornerShape(12.dp)).background(c.lateBg).border(1.dp, c.lateLine, RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button) { onBusyTap(b) }
                            .semantics { contentDescription = texts.s(R.string.plan_busy_a11y, hm(b.start), hm(b.end), b.label.ifBlank { texts.s(R.string.busy_default) }) }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        contentAlignment = Alignment.TopEnd,
                    ) {
                        Text("${texts.s(R.string.plan_busy)} · ${b.label}".trimEnd(' ', '·'), style = MaterialTheme.typography.labelMedium, color = c.muted)
                    }
                }
                // Now
                if (now != null && now > start && now < end) {
                    Row(Modifier.offset(y = yOf(now) - 1.dp).fillMaxWidth().zIndex(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text(texts.s(R.string.plan_now), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = c.acc, modifier = Modifier.width(LABEL_W))
                        Box(Modifier.weight(1f).height(2.dp).background(c.acc))
                    }
                }
                // The wake-up time: hold and drag to say the day started earlier or later; tap for more.
                if (onWake != null) {
                    val wy = yOf(wakeAt)
                    Box(Modifier.offset(y = wy - 1.dp).padding(start = LABEL_W).fillMaxWidth().height(2.dp).background(c.acc2).zIndex(1.5f))
                    val label = texts.s(R.string.plan_wake, hm(wakeAt))
                    Row(
                        Modifier.offset(y = wy - 36.dp).padding(start = LABEL_W).zIndex(4f)
                            .then(if (wakeDrag) Modifier.shadow(8.dp, CircleShape) else Modifier)
                            .clip(CircleShape).background(if (wakeDrag) c.surf2 else c.surf)
                            .border(if (wakeDrag) 2.dp else 1.dp, c.acc2, CircleShape)
                            .pointerInput("wake") {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        dragDy = 0f; scrollAtStart = scroll.value; wakeDrag = true
                                    },
                                    onDragEnd = {
                                        val t = wakeTarget()
                                        wakeDrag = false; dragDy = 0f
                                        if (t != plan.anchors.wake) { committedWake = t; onWake(t.toLocalTime()) }
                                    },
                                    onDragCancel = { wakeDrag = false; dragDy = 0f },
                                    onDrag = { change, amount -> change.consume(); dragDy += amount.y },
                                )
                            }
                            .clickable(role = Role.Button, onClick = onWakeTap)
                            .semantics(mergeDescendants = true) {
                                contentDescription = texts.s(R.string.plan_wake_a11y, hm(plan.anchors.wake))
                                customActions = listOf(
                                    CustomAccessibilityAction("15 minuten eerder") { onWake(plan.anchors.wake.minusMinutes(15).toLocalTime()); true },
                                    CustomAccessibilityAction("15 minuten later") {
                                        val later = plan.anchors.wake.plusMinutes(15)
                                        if (now == null || later <= now) onWake(later.toLocalTime())
                                        true
                                    },
                                )
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Ph.alarm, null, tint = c.acc2, modifier = Modifier.size(16.dp))
                        Text(label, style = MaterialTheme.typography.labelLarge, color = c.ink)
                    }
                }
                // Blocks
                visible.forEach { m ->
                    key(m.id) {
                        val isDragged = m.id == dragId
                        val baseY = yOf(m.at!!)
                        val animated by animateDpAsState(baseY, label = "y")
                        val y = if (isDragged) yOf(plan.moment(m.id)!!.time!!) + with(density) { (dragDy + (scroll.value - scrollAtStart)).toDp() } else animated
                        val lane = if (isDragged) 0 else lanes[m.id] ?: 0
                        val current by rememberUpdatedState(m)
                        val movable = m.status != Status.DONE
                        Block(
                            m = m, plan = shown, texts = texts, time = if (isDragged) target!! else m.at!!,
                            dragging = isDragged, warning = if (isDragged) warning?.let { texts.warning(it) } else null,
                            modifier = Modifier
                                .offset(y = y)
                                .padding(start = LABEL_W + (lane * 24).dp, end = 4.dp)
                                .zIndex(if (isDragged) 3f else 2f + lane * 0.01f)
                                .then(if (movable) Modifier.pointerInput(m.id) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            dragDy = 0f; scrollAtStart = scroll.value; dragId = current.id
                                        },
                                        onDragEnd = {
                                            val p = plan.moment(current.id)
                                            if (p?.time != null) {
                                                val t = targetFor(p)
                                                committed = current.id to t
                                                if (t != p.time) onMove(current.id, t)
                                            }
                                            dragId = null; dragDy = 0f
                                        },
                                        onDragCancel = { dragId = null; dragDy = 0f },
                                        onDrag = { change, amount -> change.consume(); dragDy += amount.y },
                                    )
                                } else Modifier)
                                .clickable(role = Role.Button, onClickLabel = texts.s(R.string.plan_pick_time)) { onTap(m.id) }
                                .semantics {
                                    contentDescription = texts.s(R.string.plan_block_a11y, texts.title(m, shown), hm(m.at!!))
                                    if (movable && m.time != null) customActions = listOf(
                                        CustomAccessibilityAction("15 minuten eerder") { onMove(m.id, m.time!!.minusMinutes(15)); true },
                                        CustomAccessibilityAction("15 minuten later") { onMove(m.id, m.time!!.plusMinutes(15)); true },
                                    )
                                },
                        )
                    }
                }
            }
        }
    }
}

/** The top of the time axis: the hour of waking up, one hour earlier when the wake-up time can be dragged. */
fun timelineStart(plan: DayPlan, wakeDraggable: Boolean): LocalDateTime =
    plan.anchors.wake.minusHours(if (wakeDraggable) 1 else 0).truncatedTo(ChronoUnit.HOURS)

@Composable
private fun Block(
    m: Moment, plan: DayPlan, texts: Texts, time: LocalDateTime, dragging: Boolean, warning: String?, modifier: Modifier,
) {
    val c = Pb.colors
    val done = m.status == Status.DONE
    val shape = RoundedCornerShape(12.dp)
    Box(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(BLOCK_H)
                .then(if (dragging) Modifier.shadow(10.dp, shape) else Modifier)
                .clip(shape).background(if (dragging) c.surf2 else c.surf)
                .border(if (dragging) 2.dp else 1.dp, if (dragging) c.acc else c.line, shape)
                .alpha(if (done) 0.6f else 1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(5.dp).fillMaxHeight().background(c.of(m.kind)))
            Spacer(Modifier.width(8.dp))
            Text(hm(time), style = MaterialTheme.typography.labelLarge, color = c.ink, modifier = Modifier.width(46.dp))
            Icon(momentIcon(m), null, tint = c.of(m.kind), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                texts.title(m, plan), style = MaterialTheme.typography.bodyMedium, color = c.ink, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            if (m.pinned && !done) Icon(Ph.target, texts.s(R.string.plan_pinned), tint = c.muted, modifier = Modifier.padding(horizontal = 4.dp).size(16.dp))
            if (done) Icon(Ph.checkCircle, null, tint = c.good, modifier = Modifier.padding(horizontal = 6.dp).size(18.dp))
            Spacer(Modifier.width(4.dp))
        }
        if (warning != null) {
            Row(
                Modifier.offset(y = BLOCK_H + 4.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.lateBg)
                    .border(1.dp, c.lateLine, RoundedCornerShape(10.dp)).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Ph.warningCircle, null, tint = c.warn, modifier = Modifier.size(16.dp))
                Text(warning, style = MaterialTheme.typography.bodySmall, color = c.ink)
            }
        }
    }
}
