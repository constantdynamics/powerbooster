package nl.constantdynamics.powerbooster.widget

import nl.constantdynamics.powerbooster.AppClock
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.flow.MutableStateFlow
import nl.constantdynamics.powerbooster.MainActivity
import nl.constantdynamics.powerbooster.R
import nl.constantdynamics.powerbooster.container
import nl.constantdynamics.powerbooster.data.AppPrefs
import nl.constantdynamics.powerbooster.data.Mode
import nl.constantdynamics.powerbooster.planner.DayPlan
import nl.constantdynamics.powerbooster.planner.Kind
import nl.constantdynamics.powerbooster.planner.Moment
import nl.constantdynamics.powerbooster.planner.Planner
import nl.constantdynamics.powerbooster.planner.Progress
import nl.constantdynamics.powerbooster.planner.Role
import nl.constantdynamics.powerbooster.planner.Settings
import nl.constantdynamics.powerbooster.planner.minutesBetween
import nl.constantdynamics.powerbooster.ui.common.Texts
import nl.constantdynamics.powerbooster.ui.common.hm
import nl.constantdynamics.powerbooster.ui.common.kindDrawable
import nl.constantdynamics.powerbooster.ui.common.liters
import nl.constantdynamics.powerbooster.ui.theme.Palette
import nl.constantdynamics.powerbooster.ui.theme.Palettes
import java.time.LocalDateTime

class PowerWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PowerWidget()
}

private val KEY_ID = ActionParameters.Key<String>("id")
private val KEY_DATE = ActionParameters.Key<String>("date")

/** Check off from the home screen, without opening the app. */
class CheckAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[KEY_ID] ?: return
        val date = parameters[KEY_DATE]
        context.container.repo.update { p, now ->
            if (p.date.toString() == date && p.moment(id)?.isOpen == true) Planner.markDone(p, id, now) else p
        }
        PowerWidget.refresh(context)
    }
}

/**
 * Small: the next moment with a check button. Medium: next moment and progress. Large: progress, the next moment
 * and the rest of the day. The next moment lights up from a few minutes before until it is checked off.
 */
class PowerWidget : GlanceAppWidget() {

    companion object {
        private val SMALL = DpSize(110.dp, 110.dp)
        private val MEDIUM = DpSize(250.dp, 110.dp)
        private val LARGE = DpSize(250.dp, 260.dp)
        private val tick = MutableStateFlow(0L)

        suspend fun refresh(context: Context) {
            tick.value = System.currentTimeMillis()
            PowerWidget().updateAll(context)
        }
    }

    override val sizeMode = SizeMode.Responsive(setOf(SMALL, MEDIUM, LARGE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val c = context.container
        runCatching { c.repo.ensureToday() }
        val texts = Texts(context.resources, c.library)
        provideContent {
            val today by c.repo.today.collectAsState()
            val prefs by c.repo.prefs.collectAsState(AppPrefs())
            val settings by c.repo.settings.collectAsState(Settings())
            @Suppress("UNUSED_VARIABLE") val t by tick.collectAsState()
            val plan = today?.plan
            val colors = WidgetColors(prefs)
            Box(
                GlanceModifier.fillMaxSize().background(colors.bg).cornerRadius(24.dp).padding(12.dp)
                    .clickable(actionStartActivity<MainActivity>()),
            ) {
                if (plan == null) Text(context.getString(R.string.app_name), style = TextStyle(color = colors.ink))
                else Content(plan, texts, colors, settings.notifyLeadMin, AppClock.now())
            }
        }
    }
}

private class WidgetColors(prefs: AppPrefs) {
    private val light: Palette = Palettes.of(prefs.style, false)
    private val dark: Palette = Palettes.of(prefs.style, true)
    private val mode = prefs.mode

    fun cp(pick: (Palette) -> Color): ColorProvider = when (mode) {
        Mode.LIGHT -> ColorProvider(pick(light))
        Mode.DARK -> ColorProvider(pick(dark))
        Mode.SYSTEM -> androidx.glance.color.ColorProvider(day = pick(light), night = pick(dark))
    }

    val bg = cp { it.bg }
    val surf = cp { it.surf }
    val ink = cp { it.ink }
    val muted = cp { it.muted }
    val line = cp { it.line }
    val track = cp { it.track }
    val acc = cp { it.acc }
    val nextBg = cp { it.nextBg }
    val nextInk = cp { it.nextInk }
    val nextMuted = cp { it.nextMuted }
    val nextBtn = cp { it.nextBtn }
    val nextBtnInk = cp { it.nextBtnInk }
    fun kind(k: Kind) = cp { it.of(k) }
}

@Composable
private fun Content(plan: DayPlan, t: Texts, c: WidgetColors, lead: Int, now: LocalDateTime) {
    val size = LocalSize.current
    val open = plan.moments.filter { it.isOpen && it.time != null }.sortedBy { it.time }
    val next = open.firstOrNull()
    val hot = next != null && minutesBetween(now, next.time!!) <= lead
    val progress = Progress.of(plan)
    val wide = size.width >= 240.dp
    val tall = size.height >= 240.dp

    Column(GlanceModifier.fillMaxSize()) {
        if (tall) {
            Text(t.dateTitle(plan.date), style = TextStyle(color = c.ink, fontSize = 15.sp, fontWeight = FontWeight.Medium))
            Text(t.s(R.string.home_moments_done, hm(now), progress.momentsDone, progress.momentsTotal), style = TextStyle(color = c.muted, fontSize = 12.sp))
            Spacer(GlanceModifier.height(8.dp))
            Bars(progress, t, c)
            Spacer(GlanceModifier.height(8.dp))
        }
        if (next == null) {
            Text(t.s(R.string.notif_all_done), style = TextStyle(color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium))
            return@Column
        }
        if (wide && !tall) {
            Row(GlanceModifier.fillMaxWidth()) {
                Box(GlanceModifier.defaultWeight()) { NextCard(next, plan, t, c, hot, now) }
                Spacer(GlanceModifier.width(10.dp))
                Column(GlanceModifier.width(96.dp)) { Bars(progress, t, c, compact = true) }
            }
        } else {
            NextCard(next, plan, t, c, hot, now)
        }
        if (tall) {
            Spacer(GlanceModifier.height(8.dp))
            open.drop(1).take(((size.height.value - 250) / 44).toInt().coerceIn(2, 8)).forEach { m -> RestRow(m, plan, t, c) }
        }
    }
}

@Composable
private fun NextCard(m: Moment, plan: DayPlan, t: Texts, c: WidgetColors, hot: Boolean, now: LocalDateTime) {
    val bg = if (hot) c.nextBg else c.surf
    val ink = if (hot) c.nextInk else c.ink
    val muted = if (hot) c.nextMuted else c.muted
    val mins = minutesBetween(now, m.time!!)
    val whenText = when {
        mins <= 0 -> t.s(R.string.home_now)
        mins < 60 -> t.s(R.string.home_in_min, mins.toInt())
        else -> hm(m.time!!)
    }
    Column(GlanceModifier.fillMaxWidth().background(bg).cornerRadius(18.dp).padding(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(ImageProvider(kindDrawable(m.kind)), t.category(m.kind), GlanceModifier.size(20.dp),
                colorFilter = ColorFilter.tint(if (hot) c.nextInk else c.kind(m.kind)))
            Spacer(GlanceModifier.width(6.dp))
            Text("${hm(m.time!!)} · $whenText", style = TextStyle(color = muted, fontSize = 12.sp, fontWeight = FontWeight.Medium))
        }
        Spacer(GlanceModifier.height(4.dp))
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(t.title(m, plan), maxLines = 2, modifier = GlanceModifier.defaultWeight(),
                style = TextStyle(color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold))
            CheckButton(m, plan, t, if (hot) c.nextBtn else c.acc, if (hot) c.nextBtnInk else c.surf)
        }
    }
}

@Composable
private fun CheckButton(m: Moment, plan: DayPlan, t: Texts, bg: ColorProvider, ink: ColorProvider) {
    Box(
        GlanceModifier.size(40.dp).background(bg).cornerRadius(20.dp)
            .clickable(actionRunCallback<CheckAction>(actionParametersOf(KEY_ID to m.id, KEY_DATE to plan.date.toString()))),
        contentAlignment = Alignment.Center,
    ) {
        Image(ImageProvider(R.drawable.ph_check), t.s(R.string.mark_done_a11y, t.title(m, plan)), GlanceModifier.size(20.dp),
            colorFilter = ColorFilter.tint(ink))
    }
}

@Composable
private fun RestRow(m: Moment, plan: DayPlan, t: Texts, c: WidgetColors) {
    Row(GlanceModifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(hm(m.time!!), style = TextStyle(color = c.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium), modifier = GlanceModifier.width(44.dp))
        Image(ImageProvider(kindDrawable(m.kind)), t.category(m.kind), GlanceModifier.size(18.dp), colorFilter = ColorFilter.tint(c.kind(m.kind)))
        Spacer(GlanceModifier.width(8.dp))
        Text(t.title(m, plan), maxLines = 1, modifier = GlanceModifier.defaultWeight(), style = TextStyle(color = c.ink, fontSize = 13.sp))
        if (m.role != Role.MICRO_STANDUP) CheckButton(m, plan, t, c.track, c.ink)
    }
}

@Composable
private fun Bars(p: Progress, t: Texts, c: WidgetColors, compact: Boolean = false) {
    val rows = listOf(
        Kind.WATER to "${liters(p.waterMl.done)}/${liters(p.waterMl.target)} l" to p.waterMl.fraction,
        Kind.MOVEMENT to "${p.movement.done}/${p.movement.target}" to p.movement.fraction,
        Kind.WALK to "${p.walks.done}/${p.walks.target}" to p.walks.fraction,
        Kind.COFFEE to "${p.coffee.done}/${p.coffee.target}" to p.coffee.fraction,
        Kind.TEA to "${p.tea.done}/${p.tea.target}" to p.tea.fraction,
    ).filter { (kv, _) -> kv.first != Kind.TEA || !compact }
    rows.forEach { (kv, fraction) ->
        val (kind, value) = kv
        Row(GlanceModifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(ImageProvider(kindDrawable(kind)), t.category(kind), GlanceModifier.size(14.dp), colorFilter = ColorFilter.tint(c.kind(kind)))
            Spacer(GlanceModifier.width(4.dp))
            if (!compact) Text(value, style = TextStyle(color = c.muted, fontSize = 11.sp), modifier = GlanceModifier.width(64.dp))
            LinearProgressIndicator(fraction, GlanceModifier.defaultWeight().height(6.dp), color = c.kind(kind), backgroundColor = c.track)
        }
    }
}
