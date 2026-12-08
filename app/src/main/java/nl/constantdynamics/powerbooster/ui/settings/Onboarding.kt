package nl.constantdynamics.powerbooster.ui.settings

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import nl.constantdynamics.powerbooster.MainViewModel
import nl.constantdynamics.powerbooster.R
import nl.constantdynamics.powerbooster.notify.Notifier
import nl.constantdynamics.powerbooster.planner.Settings
import nl.constantdynamics.powerbooster.ui.Ph
import nl.constantdynamics.powerbooster.ui.common.Card
import nl.constantdynamics.powerbooster.ui.theme.Pb

/** First start: what the app does, then the day, the week, the targets, a few details and notifications. */
@Composable
fun Onboarding(vm: MainViewModel) {
    val saved by vm.settings.collectAsState()
    val t = vm.texts
    val c = Pb.colors
    val context = LocalContext.current
    var page by remember { mutableIntStateOf(0) }
    var draft by remember(saved == null) { mutableStateOf(saved ?: Settings()) }
    var notifyAllowed by remember { mutableStateOf(Notifier.allowed(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifyAllowed = Notifier.allowed(context) }
    val last = 5

    BackHandler(enabled = page > 0) { page-- }

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (page) {
                0 -> {
                    Box(Modifier.size(72.dp).clip(RoundedCornerShape(24.dp)).background(c.acc), contentAlignment = Alignment.Center) {
                        Icon(Ph.lightning, null, tint = c.onAcc, modifier = Modifier.size(40.dp))
                    }
                    Title(stringResource(R.string.onb_welcome_title))
                    Text(stringResource(R.string.onb_welcome_text), style = MaterialTheme.typography.bodyLarge, color = c.ink)
                    Card(bg = c.surf2) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Ph.wifiSlash, null, tint = c.ink, modifier = Modifier.size(20.dp))
                            Text(stringResource(R.string.onb_privacy), style = MaterialTheme.typography.bodyMedium, color = c.ink)
                        }
                    }
                }
                1 -> { Title(stringResource(R.string.onb_day_title)); Card { DayEditor(draft, t) { draft = it } } }
                2 -> { Title(stringResource(R.string.onb_week_title)); Card { WeekEditor(draft, t) { draft = it } } }
                3 -> {
                    Title(stringResource(R.string.onb_targets_title))
                    Text(stringResource(R.string.onb_targets_text), style = MaterialTheme.typography.bodyMedium, color = c.muted)
                    TargetsEditor(draft, t) { draft = it }
                }
                4 -> {
                    Title(stringResource(R.string.onb_more_title))
                    Card { CaffeineEditor(draft, t) { draft = it } }
                    Card { FluidEditor(draft, t) { draft = it } }
                }
                else -> {
                    Title(stringResource(R.string.onb_notify_title))
                    Text(stringResource(R.string.onb_notify_text), style = MaterialTheme.typography.bodyLarge, color = c.ink)
                    if (notifyAllowed) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Ph.checkCircle, null, tint = c.good)
                            Text(stringResource(R.string.onb_notify_allowed), color = c.ink)
                        }
                    } else Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            else context.startActivity(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName))
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = c.acc, contentColor = c.onAcc),
                    ) {
                        Icon(Ph.bell, null, modifier = Modifier.size(18.dp)); Text("  " + stringResource(R.string.onb_notify_allow))
                    }
                    Card(bg = c.surf2) {
                        val samsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
                        Text(stringResource(if (samsung) R.string.onb_battery_samsung else R.string.onb_battery_other), style = MaterialTheme.typography.bodyMedium, color = c.ink)
                        OutlinedButton(onClick = {
                            runCatching {
                                context.startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                            }
                        }) { Text(stringResource(R.string.onb_battery_open), color = c.ink) }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (page > 0) TextButton(onClick = { page-- }) { Text(stringResource(R.string.back), color = c.ink) }
            Button(
                onClick = { if (page < last) page++ else vm.finishOnboarding(draft) },
                modifier = Modifier.weight(1f).height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = c.acc, contentColor = c.onAcc),
            ) {
                Text(stringResource(when (page) { 0 -> R.string.onb_start; last -> R.string.onb_finish; else -> R.string.next }))
            }
        }
    }
}

@Composable
private fun Title(text: String) {
    Text(text, style = MaterialTheme.typography.headlineSmall, color = Pb.colors.ink, modifier = Modifier.semantics { heading() })
}
