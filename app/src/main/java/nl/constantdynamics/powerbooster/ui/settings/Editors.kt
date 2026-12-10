package nl.constantdynamics.powerbooster.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import nl.constantdynamics.powerbooster.R
import nl.constantdynamics.powerbooster.planner.DayResolver
import nl.constantdynamics.powerbooster.planner.DayType
import nl.constantdynamics.powerbooster.planner.PerDay
import nl.constantdynamics.powerbooster.planner.Settings
import nl.constantdynamics.powerbooster.planner.Targets
import nl.constantdynamics.powerbooster.ui.Ph
import nl.constantdynamics.powerbooster.ui.common.Card
import nl.constantdynamics.powerbooster.ui.common.ChoiceChips
import nl.constantdynamics.powerbooster.ui.common.Stepper
import nl.constantdynamics.powerbooster.ui.common.Texts
import nl.constantdynamics.powerbooster.ui.common.TimeField
import nl.constantdynamics.powerbooster.ui.common.kindIcon
import nl.constantdynamics.powerbooster.ui.common.liters
import nl.constantdynamics.powerbooster.ui.theme.Pb
import nl.constantdynamics.powerbooster.planner.Kind
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** Edits for all days, or for one weekday when values differ per weekday. */
fun <T> PerDay<T>.edit(day: DayOfWeek?, v: T): PerDay<T> = if (day == null || !perWeekday) copy(all = v) else with(day, v)

/** The day's times all switch between "all days" and "per weekday" together. */
fun Settings.perWeekday(on: Boolean): Settings = copy(
    wake = wake.switchedTo(on), bed = bed.switchedTo(on), lunch = lunch.switchedTo(on), dinner = dinner.switchedTo(on),
    dinnerEnabled = dinnerEnabled.switchedTo(on), workStart = workStart.switchedTo(on), workEnd = workEnd.switchedTo(on),
    caffeineLimitHours = caffeineLimitHours.switchedTo(on), firstCoffeeDelayMin = firstCoffeeDelayMin.switchedTo(on),
)

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = Pb.colors
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Switch) { onChange(!checked) }.padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = c.ink, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null, colors = SwitchDefaults.colors(
            checkedTrackColor = c.acc, checkedThumbColor = c.onAcc, uncheckedTrackColor = c.track, uncheckedBorderColor = c.line,
        ))
    }
}

/** Wake, bed, meals and work hours; for all days or per weekday. */
@Composable
fun DayEditor(s: Settings, t: Texts, onChange: (Settings) -> Unit) {
    val c = Pb.colors
    var day by remember { mutableStateOf(DayOfWeek.MONDAY) }
    val per = s.wake.perWeekday
    val d: DayOfWeek? = if (per) day else null
    val dow = d ?: DayOfWeek.MONDAY
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ChoiceChips(listOf(false, true), per, { if (it) t.s(R.string.set_per_weekday) else t.s(R.string.set_all_days) }, { onChange(s.perWeekday(it)) })
        if (per) ChoiceChips(DayOfWeek.entries, day, { t.weekdayShort(it.value) }, { day = it }, Modifier.padding(top = 8.dp))
        val wake = s.wake.on(dow)
        val bed = s.bed.on(dow)
        val nextDay = DayResolver.bedAfter(LocalDate.of(2026, 1, 5), bed, LocalDate.of(2026, 1, 5).atTime(wake)).toLocalDate() > LocalDate.of(2026, 1, 5)
        TimeField(t.s(R.string.set_wake), wake, { onChange(s.copy(wake = s.wake.edit(d, it))) })
        TimeField(t.s(R.string.set_bed), bed, { onChange(s.copy(bed = s.bed.edit(d, it))) }, note = if (nextDay) t.s(R.string.set_bed_next_day) else null)
        TimeField(t.s(R.string.set_lunch), s.lunch.on(dow), { onChange(s.copy(lunch = s.lunch.edit(d, it))) })
        SwitchRow(t.s(R.string.set_dinner_fixed), s.dinnerEnabled.on(dow)) { onChange(s.copy(dinnerEnabled = s.dinnerEnabled.edit(d, it))) }
        if (s.dinnerEnabled.on(dow)) TimeField(t.s(R.string.set_dinner), s.dinner.on(dow), { onChange(s.copy(dinner = s.dinner.edit(d, it))) })
        else Text(t.s(R.string.set_dinner_none), style = MaterialTheme.typography.bodySmall, color = c.muted)
        TimeField(t.s(R.string.set_work_start), s.workStart.on(dow), { onChange(s.copy(workStart = s.workStart.edit(d, it))) })
        TimeField(t.s(R.string.set_work_end), s.workEnd.on(dow), { onChange(s.copy(workEnd = s.workEnd.edit(d, it))) })
    }
}

/** Which weekday is an office day, a home-working day or a day off. */
@Composable
fun WeekEditor(s: Settings, t: Texts, onChange: (Settings) -> Unit) {
    val c = Pb.colors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        (1..7).forEach { iso ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t.weekdayShort(iso), style = MaterialTheme.typography.titleSmall, color = c.ink, modifier = Modifier.width(36.dp))
                ChoiceChips(DayType.entries, s.schedule[iso] ?: DayType.WEEKEND, { t.dayTypeShort(it) }, {
                    onChange(s.copy(schedule = s.schedule + (iso to it)))
                })
            }
        }
        Text(t.s(R.string.set_week_hint), style = MaterialTheme.typography.bodySmall, color = c.muted)
    }
}

/** Targets per day type. Every value may be 0: then nothing of it is planned. */
@Composable
fun TargetsEditor(s: Settings, t: Texts, onChange: (Settings) -> Unit) {
    val c = Pb.colors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        DayType.entries.forEach { type ->
            val tg = s.targetsFor(type)
            fun set(n: Targets) = onChange(s.copy(targets = s.targets + (type to n)))
            Card {
                Text(t.dayType(type), style = MaterialTheme.typography.titleSmall, color = c.ink)
                Stepper(t.s(R.string.target_coffee), tg.coffee, { set(tg.copy(coffee = it)) }, 0..6, icon = kindIcon(Kind.COFFEE), iconTint = c.coffee)
                Stepper(t.s(R.string.target_water), tg.waterMl, { set(tg.copy(waterMl = it)) }, 0..4000, 250,
                    display = { t.s(R.string.target_liters, liters(it)) }, icon = kindIcon(Kind.WATER), iconTint = c.water)
                Stepper(t.s(R.string.target_movement), tg.movement, { set(tg.copy(movement = it)) }, 0..6, icon = kindIcon(Kind.MOVEMENT), iconTint = c.move)
                Stepper(t.s(R.string.target_walks), tg.walks, { set(tg.copy(walks = it)) }, 0..4, icon = kindIcon(Kind.WALK), iconTint = c.walk)
                Stepper(t.s(R.string.target_tea), tg.tea, { set(tg.copy(tea = it)) }, 0..6, icon = kindIcon(Kind.TEA), iconTint = c.tea)
                // Going outside only later in the day (a papadag): walks wait until then.
                val outdoor = s.outdoorFrom[type]
                SwitchRow(t.s(R.string.set_outdoor_late), outdoor != null) { on ->
                    onChange(s.copy(outdoorFrom = if (on) s.outdoorFrom + (type to LocalTime.of(14, 0)) else s.outdoorFrom - type))
                }
                if (outdoor != null) TimeField(t.s(R.string.set_outdoor_from), outdoor, { onChange(s.copy(outdoorFrom = s.outdoorFrom + (type to it))) },
                    note = t.s(R.string.set_outdoor_hint))
            }
        }
    }
}

@Composable
fun CaffeineEditor(s: Settings, t: Texts, onChange: (Settings) -> Unit) {
    val c = Pb.colors
    var day by remember { mutableStateOf(DayOfWeek.MONDAY) }
    val per = s.caffeineLimitHours.perWeekday
    val d: DayOfWeek? = if (per) day else null
    val dow = d ?: DayOfWeek.MONDAY
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (per) ChoiceChips(DayOfWeek.entries, day, { t.weekdayShort(it.value) }, { day = it })
        Stepper(t.s(R.string.set_limit), s.caffeineLimitHours.on(dow), { onChange(s.copy(caffeineLimitHours = s.caffeineLimitHours.edit(d, it))) }, 6..10,
            display = { t.s(R.string.set_limit_value, it) }, icon = Ph.moon)
        Text(t.s(R.string.set_limit_hint), style = MaterialTheme.typography.bodySmall, color = c.muted)
        Stepper(t.s(R.string.set_first_coffee), s.firstCoffeeDelayMin.on(dow), { onChange(s.copy(firstCoffeeDelayMin = s.firstCoffeeDelayMin.edit(d, it))) }, 30..150, 15,
            display = { t.s(R.string.set_first_coffee_value, it) }, icon = Ph.coffee)
    }
}

@Composable
fun FluidEditor(s: Settings, t: Texts, onChange: (Settings) -> Unit) {
    val c = Pb.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(t.s(R.string.set_glass), style = MaterialTheme.typography.bodyLarge, color = c.ink)
        ChoiceChips(listOf(150, 200, 250, 300, 350, 400), s.glassMl, { t.s(R.string.amount_ml, it) }, { onChange(s.copy(glassMl = it)) })
        SwitchRow(t.s(R.string.set_tea_counts), s.teaCountsAsFluid) { onChange(s.copy(teaCountsAsFluid = it)) }
    }
}

@Composable
fun NotifyEditor(s: Settings, notificationsOn: Boolean, morningOn: Boolean, t: Texts, onChange: (Settings) -> Unit, onNotify: (Boolean) -> Unit, onMorning: (Boolean) -> Unit) {
    val c = Pb.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SwitchRow(t.s(R.string.set_notifications), notificationsOn, onNotify)
        SwitchRow(t.s(R.string.set_morning), morningOn, onMorning)
        if (morningOn) Text(t.s(R.string.set_morning_hint), style = MaterialTheme.typography.bodySmall, color = c.muted)
        Text(t.s(R.string.set_lead), style = MaterialTheme.typography.bodyLarge, color = c.ink)
        ChoiceChips(listOf(0, 2, 5, 10, 15), s.notifyLeadMin, { t.s(R.string.set_lead_value, it) }, { onChange(s.copy(notifyLeadMin = it)) })
        PopupHint(t)
    }
}

/** How to get the buttons right in the pop-up; Samsung phones need the detailed pop-up style for that. */
@Composable
fun PopupHint(t: Texts) {
    val c = Pb.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    val samsung = android.os.Build.MANUFACTURER.equals("samsung", ignoreCase = true)
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(t.s(R.string.set_popup_title), style = MaterialTheme.typography.titleSmall, color = c.ink)
        Text(t.s(R.string.set_popup_hint), style = MaterialTheme.typography.bodySmall, color = c.muted)
        Text(t.s(if (samsung) R.string.set_popup_samsung else R.string.set_popup_other), style = MaterialTheme.typography.bodySmall, color = c.ink)
        androidx.compose.material3.OutlinedButton(onClick = {
            // Samsung keeps the pop-up style on the general notifications page; elsewhere the app's own page is what matters.
            val general = android.content.Intent("android.settings.NOTIFICATION_SETTINGS").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            val app = nl.constantdynamics.powerbooster.notify.Notifier.settingsIntent(context)
            runCatching { context.startActivity(if (samsung) general else app) }.onFailure { runCatching { context.startActivity(app) } }
        }) { Text(t.s(R.string.set_popup_open), color = c.ink) }
    }
}

@Composable
fun stringOf(id: Int) = stringResource(id)
