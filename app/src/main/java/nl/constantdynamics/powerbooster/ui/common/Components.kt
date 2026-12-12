package nl.constantdynamics.powerbooster.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.constantdynamics.powerbooster.R
import nl.constantdynamics.powerbooster.planner.Fix
import nl.constantdynamics.powerbooster.planner.Kind
import nl.constantdynamics.powerbooster.planner.Moment
import nl.constantdynamics.powerbooster.planner.Role as MomentRole
import nl.constantdynamics.powerbooster.planner.Warning
import nl.constantdynamics.powerbooster.ui.Ph
import nl.constantdynamics.powerbooster.ui.theme.Pb
import java.time.LocalTime

fun kindIcon(kind: Kind): ImageVector = when (kind) {
    Kind.COFFEE -> Ph.coffee
    Kind.WATER -> Ph.drop
    Kind.TEA -> Ph.plant
    Kind.MOVEMENT -> Ph.personSimpleRun
    Kind.WALK -> Ph.personSimpleWalk
}

fun momentIcon(m: Moment): ImageVector = if (m.role == MomentRole.MICRO_STANDUP) Ph.sneakerMove else kindIcon(m.kind)

@Composable
fun KindBadge(m: Moment, size: Dp = 40.dp, onColor: Color? = null, bg: Color? = null) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size / 3)).background(bg ?: Pb.colors.surf2),
        contentAlignment = Alignment.Center,
    ) {
        Icon(momentIcon(m), null, tint = onColor ?: Pb.colors.of(m.kind), modifier = Modifier.size(size / 2))
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.titleMedium, color = Pb.colors.ink,
        modifier = modifier.padding(top = 8.dp, bottom = 4.dp).semantics { heading() },
    )
}

@Composable
fun Pill(text: String, icon: ImageVector? = null, bg: Color = Pb.colors.surf2, ink: Color = Pb.colors.ink, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(CircleShape).background(bg).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = ink, modifier = Modifier.size(16.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = ink)
    }
}

/** A round 48 dp check button. Never colour alone: an outlined circle when open, a filled check when done. */
@Composable
fun CheckButton(label: String, done: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pb.colors
    IconButton(onClick = onClick, modifier = modifier.size(48.dp).semantics { contentDescription = label }) {
        Box(
            Modifier.size(40.dp).clip(CircleShape)
                .then(if (done) Modifier.background(c.good) else Modifier.border(BorderStroke(2.dp, c.line), CircleShape)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Ph.check, null, tint = if (done) c.surf else c.muted, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun ProgressTile(kind: Kind, label: String, value: String, fraction: Float, modifier: Modifier = Modifier) {
    val c = Pb.colors
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(c.chip).border(1.dp, c.line, RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp, vertical = 10.dp)
            .clearAndSetSemantics { contentDescription = "$label: $value" },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(kindIcon(kind), null, tint = c.of(kind), modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelMedium.copy(letterSpacing = androidx.compose.ui.unit.TextUnit.Unspecified), color = c.muted,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        Text(value, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = c.ink, maxLines = 1)
        LinearProgressIndicator(
            progress = { fraction }, modifier = Modifier.fillMaxWidth().height(6.dp), color = c.of(kind),
            trackColor = c.track, strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {},
        )
    }
}

/** A warning with its compromises: the user's choice stays unless they pick one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WarningBox(w: Warning, m: Moment?, texts: Texts, onFix: (Fix) -> Unit, modifier: Modifier = Modifier, onDark: Boolean = false) {
    val c = Pb.colors
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.lateBg).border(1.dp, c.lateLine, RoundedCornerShape(16.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Ph.warningCircle, null, tint = c.warn, modifier = Modifier.size(20.dp))
            Text(texts.warning(w), style = MaterialTheme.typography.bodyMedium, color = c.ink)
        }
        if (w.fixes.isNotEmpty()) {
            Text(stringResource(R.string.fix_title), style = MaterialTheme.typography.labelMedium, color = c.muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                w.fixes.forEach { f ->
                    OutlinedButton(onClick = { onFix(f) }, border = BorderStroke(1.dp, c.lateLine)) {
                        Text(texts.fix(f, m), color = c.ink)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(initial: LocalTime, title: String = stringResource(R.string.pick_time), onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(initial.hour, initial.minute, is24Hour = true)
    val c = Pb.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            TimePicker(
                state = state,
                colors = TimePickerDefaults.colors(
                    clockDialColor = c.surf2, selectorColor = c.acc, timeSelectorSelectedContainerColor = c.acc,
                    timeSelectorSelectedContentColor = c.onAcc, timeSelectorUnselectedContainerColor = c.surf2,
                    containerColor = c.surf,
                ),
            )
        },
        confirmButton = { TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** A field that shows a time and opens the picker. A [note] goes under the label, so the time keeps its place. */
@Composable
fun TimeField(label: String, value: LocalTime, onChange: (LocalTime) -> Unit, modifier: Modifier = Modifier, note: String? = null) {
    val c = Pb.colors
    var open by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClickLabel = label) { open = true }
            .padding(vertical = 10.dp, horizontal = 4.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = c.ink)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = c.muted, modifier = Modifier.padding(top = 2.dp))
        }
        Text(
            hm(value), style = MaterialTheme.typography.titleMedium, color = c.ink,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(c.surf2).padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
    if (open) TimeDialog(value, label, onDismiss = { open = false }) { open = false; onChange(it) }
}

/** − value + with 48 dp targets. */
@Composable
fun Stepper(
    label: String, value: Int, onChange: (Int) -> Unit, range: IntRange, step: Int = 1,
    display: (Int) -> String = { it.toString() }, modifier: Modifier = Modifier, icon: ImageVector? = null, iconTint: Color? = null,
) {
    val c = Pb.colors
    Row(modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, tint = iconTint ?: c.ink, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(label, style = MaterialTheme.typography.bodyLarge, color = c.ink, modifier = Modifier.weight(1f))
        IconButton(onClick = { onChange((value - step).coerceIn(range)) }, enabled = value > range.first,
            modifier = Modifier.semantics { contentDescription = "$label minder" }) {
            Text("−", style = MaterialTheme.typography.titleLarge, color = if (value > range.first) c.ink else c.line)
        }
        Text(display(value), style = MaterialTheme.typography.titleMedium, color = c.ink,
            modifier = Modifier.widthIn(min = 56.dp).semantics { contentDescription = "$label: ${display(value)}" },
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        IconButton(onClick = { onChange((value + step).coerceIn(range)) }, enabled = value < range.last,
            modifier = Modifier.semantics { contentDescription = "$label meer" }) {
            Text("+", style = MaterialTheme.typography.titleLarge, color = if (value < range.last) c.ink else c.line)
        }
    }
}

/** A row of choices of which one is selected; selection shown by fill and a check, not by colour alone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChoiceChips(options: List<T>, selected: T?, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val c = Pb.colors
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            val on = o == selected
            Row(
                Modifier.clip(CircleShape).background(if (on) c.acc else c.surf).border(1.dp, if (on) c.acc else c.line, CircleShape)
                    .clickable(role = Role.RadioButton) { onSelect(o) }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .semantics { stateDescription = if (on) "gekozen" else "" },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (on) Icon(Ph.check, null, tint = c.onAcc, modifier = Modifier.size(16.dp))
                Text(label(o), style = MaterialTheme.typography.labelLarge, color = if (on) c.onAcc else c.ink)
            }
        }
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, bg: Color = Pb.colors.surf, content: @Composable () -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(bg).border(1.dp, Pb.colors.line, RoundedCornerShape(20.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}
