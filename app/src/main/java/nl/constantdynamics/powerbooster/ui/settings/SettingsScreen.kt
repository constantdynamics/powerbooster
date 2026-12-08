package nl.constantdynamics.powerbooster.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.constantdynamics.powerbooster.BuildConfig
import nl.constantdynamics.powerbooster.MainViewModel
import nl.constantdynamics.powerbooster.R
import nl.constantdynamics.powerbooster.data.Mode
import nl.constantdynamics.powerbooster.data.Style
import nl.constantdynamics.powerbooster.planner.DayType
import nl.constantdynamics.powerbooster.planner.Kind
import nl.constantdynamics.powerbooster.planner.Role
import nl.constantdynamics.powerbooster.planner.Settings
import nl.constantdynamics.powerbooster.ui.Ph
import nl.constantdynamics.powerbooster.ui.common.Card
import nl.constantdynamics.powerbooster.ui.common.ChoiceChips
import nl.constantdynamics.powerbooster.ui.common.SectionTitle
import nl.constantdynamics.powerbooster.ui.common.Texts
import nl.constantdynamics.powerbooster.ui.theme.Pb
import java.time.LocalDate

/**
 * Settings work on a draft: nothing changes until Save. Leaving with unsaved changes asks first. After saving, the
 * app asks whether today's plan should follow the new settings (what is checked off stays). Colours, exercises,
 * learned shifts and backups apply at once: they are not part of the day's settings.
 */
@Composable
fun SettingsScreen(vm: MainViewModel, onClose: () -> Unit) {
    val saved by vm.settings.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val exPrefs by vm.exercisePrefs.collectAsState()
    val base = saved ?: return
    val p = prefs ?: return
    val t = vm.texts
    val c = Pb.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var draft by remember(base) { mutableStateOf(base) }
    var notifyOn by remember(p.notificationsOn) { mutableStateOf(p.notificationsOn) }
    var morningOn by remember(p.morningOn) { mutableStateOf(p.morningOn) }
    val dirty = draft != base || notifyOn != p.notificationsOn || morningOn != p.morningOn
    var askDiscard by remember { mutableStateOf(false) }
    var askToday by remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<String?>(null) }

    BackHandler { if (dirty) askDiscard = true else onClose() }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                val json = vm.exportBackup()
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) } }
            }.onSuccess { vm.say(t.s(R.string.backup_exported)) }.onFailure { vm.say(t.s(R.string.backup_failed, it.message ?: "")) }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching { withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } } }
                .onSuccess { pendingImport = it }
                .onFailure { vm.say(t.s(R.string.backup_failed, it.message ?: "")) }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (dirty) askDiscard = true else onClose() }, modifier = Modifier.semantics { contentDescription = t.s(R.string.back) }) {
                Icon(Ph.arrowLeft, null, tint = c.ink)
            }
            Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.titleLarge, color = c.ink, modifier = Modifier.weight(1f).semantics { heading() })
            if (dirty) TextButton(onClick = { draft = base; notifyOn = p.notificationsOn; morningOn = p.morningOn }) { Text(stringResource(R.string.cancel), color = c.ink) }
            Button(
                onClick = { askToday = true }, enabled = dirty,
                colors = ButtonDefaults.buttonColors(containerColor = c.acc, contentColor = c.onAcc),
            ) { Text(stringResource(R.string.save)) }
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionTitle(stringResource(R.string.section_day))
            Card { DayEditor(draft, t) { draft = it } }
            SectionTitle(stringResource(R.string.section_week))
            Card { WeekEditor(draft, t) { draft = it } }
            SectionTitle(stringResource(R.string.section_targets))
            TargetsEditor(draft, t) { draft = it }
            SectionTitle(stringResource(R.string.section_caffeine))
            Card { CaffeineEditor(draft, t) { draft = it } }
            SectionTitle(stringResource(R.string.section_fluid))
            Card { FluidEditor(draft, t) { draft = it } }
            SectionTitle(stringResource(R.string.section_notify))
            Card { NotifyEditor(draft, notifyOn, morningOn, t, { draft = it }, { notifyOn = it }, { morningOn = it }) }

            SectionTitle(stringResource(R.string.section_style))
            Card {
                Text(stringResource(R.string.set_style), style = MaterialTheme.typography.bodyLarge, color = c.ink)
                ChoiceChips(Style.entries, p.style, { t.s(when (it) { Style.SUNRISE -> R.string.style_sunrise; Style.CITRUS -> R.string.style_citrus; Style.GLOW -> R.string.style_glow }) },
                    { s -> vm.updatePrefs { it.copy(style = s) } })
                Text(stringResource(R.string.set_mode), style = MaterialTheme.typography.bodyLarge, color = c.ink)
                ChoiceChips(Mode.entries, p.mode, { t.s(when (it) { Mode.SYSTEM -> R.string.mode_system; Mode.LIGHT -> R.string.mode_light; Mode.DARK -> R.string.mode_dark }) },
                    { m -> vm.updatePrefs { it.copy(mode = m) } })
            }

            SectionTitle(stringResource(R.string.section_exercises))
            Card {
                Text(stringResource(R.string.set_exercises_favorites), style = MaterialTheme.typography.titleSmall, color = c.ink)
                if (exPrefs.favorites.isEmpty()) Text(stringResource(R.string.set_exercises_none), color = c.muted, style = MaterialTheme.typography.bodySmall)
                exPrefs.favorites.mapNotNull { vm.library[it] }.sortedBy { it.name }.forEach { ex ->
                    ListRow(ex.name, stringResource(R.string.ex_unfavorite)) { vm.setFavorite(ex.id, false) }
                }
                Text(stringResource(R.string.set_exercises_excluded), style = MaterialTheme.typography.titleSmall, color = c.ink)
                if (exPrefs.excluded.isEmpty()) Text(stringResource(R.string.set_exercises_none), color = c.muted, style = MaterialTheme.typography.bodySmall)
                exPrefs.excluded.mapNotNull { vm.library[it] }.sortedBy { it.name }.forEach { ex ->
                    ListRow(ex.name, stringResource(R.string.set_exercises_restore)) { vm.setExcluded(ex.id, false) }
                }
            }

            SectionTitle(stringResource(R.string.section_learned))
            Card {
                if (p.learned.isEmpty()) Text(stringResource(R.string.learned_none), color = c.muted, style = MaterialTheme.typography.bodyMedium)
                p.learned.forEach { (key, minutes) ->
                    ListRow(learnedLabel(key, minutes, t), stringResource(R.string.learned_reset)) { vm.resetLearned(key) }
                }
            }

            SectionTitle(stringResource(R.string.section_tablet))
            val tabletStatus by vm.tabletStatus.collectAsState()
            TabletSection(vm, p.tablet, tabletStatus)

            SectionTitle(stringResource(R.string.section_backup))
            Card {
                Text(stringResource(R.string.backup_text), style = MaterialTheme.typography.bodyMedium, color = c.ink)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { exportLauncher.launch("powerbooster-${LocalDate.now()}.json") }) {
                        Icon(Ph.uploadSimple, null, tint = c.ink); Text("  " + stringResource(R.string.backup_export), color = c.ink)
                    }
                    OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) {
                        Icon(Ph.downloadSimple, null, tint = c.ink); Text("  " + stringResource(R.string.backup_import), color = c.ink)
                    }
                }
            }

            SectionTitle(stringResource(R.string.section_about))
            Card {
                Text(t.s(R.string.about_version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.titleSmall, color = c.ink)
                p.updateVersion?.let { v ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(t.s(R.string.update_available, v), color = c.ink, modifier = Modifier.weight(1f))
                        Button(onClick = { p.updateUrl?.let { u -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } } },
                            colors = ButtonDefaults.buttonColors(containerColor = c.acc, contentColor = c.onAcc)) { Text(stringResource(R.string.update_download)) }
                    }
                }
                SwitchRow(stringResource(R.string.update_check), p.updateCheck) { on ->
                    vm.updatePrefs { it.copy(updateCheck = on) }
                    if (on) vm.checkForUpdate(force = true)
                }
                Text(stringResource(R.string.about_privacy), style = MaterialTheme.typography.bodySmall, color = c.muted)
                Text(stringResource(R.string.about_evidence), style = MaterialTheme.typography.bodySmall, color = c.muted)
            }
        }
    }

    if (askDiscard) AlertDialog(
        onDismissRequest = { askDiscard = false },
        title = { Text(stringResource(R.string.discard_title)) },
        text = { Text(stringResource(R.string.discard_text)) },
        confirmButton = { TextButton(onClick = { askDiscard = false; onClose() }) { Text(stringResource(R.string.discard_yes)) } },
        dismissButton = { TextButton(onClick = { askDiscard = false }) { Text(stringResource(R.string.discard_no)) } },
    )
    if (askToday) {
        val planChanged = draft != base
        if (!planChanged) {
            LaunchedEffect(Unit) { askToday = false; vm.saveSettings(draft, notifyOn, morningOn, updateToday = false) }
        } else AlertDialog(
            onDismissRequest = { askToday = false },
            title = { Text(stringResource(R.string.update_today_title)) },
            text = { Text(stringResource(R.string.update_today_text)) },
            confirmButton = { TextButton(onClick = { askToday = false; vm.saveSettings(draft, notifyOn, morningOn, updateToday = true) }) { Text(stringResource(R.string.update_today_yes)) } },
            dismissButton = { TextButton(onClick = { askToday = false; vm.saveSettings(draft, notifyOn, morningOn, updateToday = false) }) { Text(stringResource(R.string.update_today_no)) } },
        )
    }
    pendingImport?.let { text ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text(stringResource(R.string.backup_import)) },
            text = { Text(stringResource(R.string.backup_import_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingImport = null
                    scope.launch {
                        runCatching { vm.importBackup(text) }
                            .onSuccess { vm.say(t.s(R.string.backup_imported)) }
                            .onFailure { vm.say(t.s(R.string.backup_failed, it.message ?: "")) }
                    }
                }) { Text(stringResource(R.string.backup_import)) }
            },
            dismissButton = { TextButton(onClick = { pendingImport = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun ListRow(text: String, action: String, onAction: () -> Unit) {
    val c = Pb.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.ink, modifier = Modifier.weight(1f))
        TextButton(onClick = onAction) { Text(action, color = c.acc) }
    }
}

/** "je beweging op dinsdag: 15 min later" from a stored key like "MOVE_MORNING_1@2". */
fun learnedLabel(key: String, minutes: Int, t: Texts): String {
    val (slot, scope) = key.split("@").let { it[0] to it.getOrElse(1) { "" } }
    val role = Role.entries.sortedByDescending { it.name.length }.firstOrNull { slot.startsWith(it.name) }
    val kind = when {
        role == null -> Kind.MOVEMENT
        role.name.startsWith("WATER") -> Kind.WATER
        role == Role.COFFEE -> Kind.COFFEE
        role == Role.TEA -> Kind.TEA
        role.name.startsWith("WALK") -> Kind.WALK
        else -> Kind.MOVEMENT
    }
    val day = scope.toIntOrNull()?.takeIf { it in 1..7 }?.let { t.weekdayLong(it) }
        ?: DayType.entries.firstOrNull { it.name == scope }?.let { t.dayType(it).lowercase() } ?: scope
    val shift = if (minutes >= 0) t.s(R.string.learned_shift_later, minutes) else t.s(R.string.learned_shift_earlier, -minutes)
    return t.s(R.string.learned_item, t.slot(kind), day, shift)
}

