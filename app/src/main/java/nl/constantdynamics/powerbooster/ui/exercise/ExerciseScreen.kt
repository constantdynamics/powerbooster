package nl.constantdynamics.powerbooster.ui.exercise

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import nl.constantdynamics.powerbooster.MainViewModel
import nl.constantdynamics.powerbooster.R
import nl.constantdynamics.powerbooster.planner.Equipment
import nl.constantdynamics.powerbooster.ui.ExerciseRequest
import nl.constantdynamics.powerbooster.ui.Ph
import nl.constantdynamics.powerbooster.ui.common.Pill
import nl.constantdynamics.powerbooster.ui.theme.Pb

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExerciseScreen(vm: MainViewModel, req: ExerciseRequest, onClose: () -> Unit) {
    val today by vm.today.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val exPrefs by vm.exercisePrefs.collectAsState()
    val t = vm.texts
    val c = Pb.colors
    // The moment may get another exercise while this screen is open (swap): follow it.
    val exId = req.momentId?.takeIf { req.choice == null }?.let { today?.plan?.moment(it)?.exerciseId } ?: req.exerciseId
    val ex = vm.library[exId] ?: run { onClose(); return }

    var step by remember(ex.id) { mutableIntStateOf(0) }
    var left by remember(ex.id) { mutableIntStateOf(ex.stepSec.firstOrNull() ?: 30) }
    var running by remember(ex.id) { mutableStateOf(false) }
    var finished by remember(ex.id) { mutableStateOf(false) }
    var easier by remember(ex.id) { mutableStateOf(false) }
    val view = LocalView.current
    val context = LocalContext.current
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }

    LaunchedEffect(running, step, ex.id) {
        while (running && left > 0) {
            delay(1000)
            left -= 1
        }
        if (running && left <= 0) {
            if (step < ex.steps.lastIndex) { step += 1; left = ex.stepSec.getOrElse(step) { 30 } }
            else { running = false; finished = true }
        }
    }

    fun complete() {
        val ch = req.choice
        when {
            ch != null && req.energizer -> vm.applyEnergizer(ch)
            ch != null && req.momentId != null -> vm.choose(req.momentId, ch)
            req.momentId != null -> vm.done(req.momentId)
        }
        onClose()
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose, modifier = Modifier.semantics { contentDescription = t.s(R.string.back) }) { Icon(Ph.arrowLeft, null, tint = c.ink) }
            Spacer(Modifier.weight(1f))
            val fav = ex.id in exPrefs.favorites
            IconButton(onClick = { vm.setFavorite(ex.id, !fav) }, modifier = Modifier.semantics { contentDescription = t.s(if (fav) R.string.ex_unfavorite else R.string.ex_favorite) }) {
                Icon(Ph.star, null, tint = if (fav) c.acc2 else c.muted)
            }
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(ex.name, style = MaterialTheme.typography.headlineSmall, color = c.ink, modifier = Modifier.semantics { heading() })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(t.category(ex.category))
                Pill(t.intensity(ex.intensity))
                Pill(t.minutes(ex.durationMin), Ph.timer)
                if (ex.reps != null) Pill(t.s(if (ex.perSide) R.string.reps_per_side else R.string.reps_n, ex.reps!!))
                if (ex.officeSuitable) Pill(t.s(R.string.ex_office), Ph.briefcase)
                if (ex.equipment != Equipment.NONE) Pill(t.s(R.string.ex_needs, t.equipment(ex.equipment)))
            }
            // How it goes: a short film that loops (not for breathing and eyes, nor for the children's games).
            if (Films.has(context, ex.id)) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    ExerciseFilm(ex.id, t.s(R.string.ex_film, ex.name), Modifier.widthIn(max = 300.dp).fillMaxWidth())
                }
            }
            // Timer
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(96.dp)) {
                    val total = ex.stepSec.getOrElse(step) { 30 }.coerceAtLeast(1)
                    CircularProgressIndicator(
                        progress = { if (finished) 1f else 1f - left.toFloat() / total }, modifier = Modifier.size(96.dp),
                        color = c.move, trackColor = c.track, strokeWidth = 8.dp, strokeCap = StrokeCap.Round,
                    )
                    Text(if (finished) "✓" else "$left", style = MaterialTheme.typography.headlineMedium, color = c.ink)
                }
                Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (finished) t.s(R.string.ex_finished) else t.s(R.string.ex_step, step + 1, ex.steps.size),
                        style = MaterialTheme.typography.titleMedium, color = c.ink,
                    )
                    if (!finished) Text(t.s(R.string.ex_seconds_left, left), style = MaterialTheme.typography.bodySmall, color = c.muted)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { if (finished) { finished = false; step = 0; left = ex.stepSec.firstOrNull() ?: 30; running = true } else running = !running },
                    colors = ButtonDefaults.buttonColors(containerColor = c.acc, contentColor = c.onAcc), modifier = Modifier.height(48.dp),
                ) {
                    Icon(if (running) Ph.pause else Ph.play, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(t.s(when { running -> R.string.ex_pause; step == 0 && left == (ex.stepSec.firstOrNull() ?: 30) || finished -> R.string.btn_start_exercise; else -> R.string.ex_resume }))
                }
                OutlinedButton(onClick = { running = false; finished = false; step = 0; left = ex.stepSec.firstOrNull() ?: 30 }, modifier = Modifier.height(48.dp)) {
                    Text(t.s(R.string.ex_restart), color = c.ink)
                }
            }
            // Steps
            ex.steps.forEachIndexed { i, s ->
                val active = i == step && !finished
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (active) c.surf2 else c.surf)
                        .border(if (active) 2.dp else 1.dp, if (active) c.move else c.line, RoundedCornerShape(16.dp)).padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(28.dp).clip(CircleShape).background(if (i < step || finished) c.good else c.track), contentAlignment = Alignment.Center) {
                        if (i < step || finished) Icon(Ph.check, null, tint = c.surf, modifier = Modifier.size(16.dp))
                        else Text("${i + 1}", style = MaterialTheme.typography.labelMedium, color = c.ink)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(s, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = if (active) FontWeight.Medium else FontWeight.Normal), color = c.ink)
                        Text("${ex.stepSec.getOrElse(i) { 0 }} s", style = MaterialTheme.typography.bodySmall, color = c.muted)
                    }
                }
            }
            TextButton(onClick = { easier = !easier }) {
                Icon(Ph.flowerLotus, null, tint = c.ink, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(t.s(R.string.ex_easier), color = c.ink)
            }
            if (easier) Text(ex.easier, style = MaterialTheme.typography.bodyMedium, color = c.ink)
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.lateBg).padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Ph.info, null, tint = c.warn, modifier = Modifier.size(20.dp))
                Column {
                    Text(t.s(R.string.ex_safety), style = MaterialTheme.typography.titleSmall, color = c.ink)
                    Text(ex.safety, style = MaterialTheme.typography.bodyMedium, color = c.ink)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (req.momentId != null && req.choice == null) OutlinedButton(onClick = { running = false; vm.swapExercise(req.momentId) }) {
                    Text(t.s(R.string.ex_swap), color = c.ink)
                }
                OutlinedButton(onClick = {
                    vm.setExcluded(ex.id, true)
                    if (req.momentId != null && req.choice == null) vm.swapExercise(req.momentId) else onClose()
                }) { Text(t.s(R.string.ex_exclude), color = c.ink) }
            }
            Spacer(Modifier.height(8.dp))
        }
        Button(
            onClick = { complete() },
            modifier = Modifier.fillMaxWidth().padding(16.dp).height(56.dp),
            colors = ButtonDefaults.buttonColors(containerColor = c.acc, contentColor = c.onAcc),
        ) {
            Icon(Ph.check, null)
            Spacer(Modifier.width(8.dp))
            Text(t.s(R.string.btn_done))
        }
    }

    if (prefs?.safetySeen == false) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.safety_title)) },
            text = { Text(stringResource(R.string.safety_text)) },
            confirmButton = { TextButton(onClick = { vm.updatePrefs { it.copy(safetySeen = true) } }) { Text(stringResource(R.string.safety_ok)) } },
        )
    }
}
