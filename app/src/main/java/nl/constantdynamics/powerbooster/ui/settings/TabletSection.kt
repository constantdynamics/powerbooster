package nl.constantdynamics.powerbooster.ui.settings

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.delay
import nl.constantdynamics.powerbooster.MainViewModel
import nl.constantdynamics.powerbooster.R
import nl.constantdynamics.powerbooster.data.TabletLink
import nl.constantdynamics.powerbooster.tablet.PbLan
import nl.constantdynamics.powerbooster.tablet.TabletResult
import nl.constantdynamics.powerbooster.tablet.TabletStatus
import nl.constantdynamics.powerbooster.ui.common.Card
import nl.constantdynamics.powerbooster.ui.common.hm
import nl.constantdynamics.powerbooster.ui.theme.Pb
import java.time.Instant
import java.time.ZoneId

/** Settings → Tablet (Tep): pair with a QR code, see whether Tep is reachable, unpair. */
@Composable
fun TabletSection(vm: MainViewModel, link: TabletLink?, status: TabletStatus) {
    val c = Pb.colors
    var showQr by remember { mutableStateOf(false) }
    var askUnpair by remember { mutableStateOf(false) }
    var address by remember(link?.manualAddress) { mutableStateOf(link?.manualAddress.orEmpty()) }

    // While the code is visible, look for Tep every few seconds; hide it after two minutes or once Tep answers.
    LaunchedEffect(showQr, link?.key) {
        if (!showQr || link == null) return@LaunchedEffect
        val end = System.currentTimeMillis() + 120_000
        while (System.currentTimeMillis() < end) {
            if (vm.tabletSync() == TabletResult.OK) {
                vm.say(vm.texts.s(R.string.tablet_paired_now))
                break
            }
            delay(3_000)
        }
        showQr = false
    }

    Card {
        Text(stringResource(R.string.tablet_text), style = MaterialTheme.typography.bodyMedium, color = c.ink)
        if (link == null) {
            Button(
                onClick = { vm.tabletNewLink(); showQr = true },
                colors = ButtonDefaults.buttonColors(containerColor = c.acc, contentColor = c.onAcc),
            ) { Text(stringResource(R.string.tablet_pair)) }
            return@Card
        }

        val line = when {
            // While the code is shown it looks for Tep every few seconds; one steady line instead of a flicker.
            showQr -> stringResource(R.string.tablet_waiting)
            status.busy -> stringResource(R.string.tablet_busy)
            status.result == TabletResult.UNKNOWN_ROOM -> stringResource(R.string.tablet_unknown)
            link.lastSeen == 0L -> stringResource(R.string.tablet_never)
            status.result == TabletResult.NOT_FOUND -> stringResource(R.string.tablet_not_found)
            status.result == TabletResult.FAILED -> stringResource(R.string.tablet_failed)
            else -> stringResource(R.string.tablet_paired) + " · " +
                stringResource(R.string.tablet_last_seen, hm(Instant.ofEpochMilli(link.lastSeen).atZone(ZoneId.systemDefault()).toLocalDateTime()))
        }
        Text(line, style = MaterialTheme.typography.bodyMedium, color = c.muted)

        if (showQr) {
            val qr = remember(link.key) { qrBitmap(PbLan.link(link.key), 720) }
            Box(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                // Always dark on light, also in the dark styles, so every camera can read it.
                Box(Modifier.background(Color.White, RoundedCornerShape(16.dp)).padding(12.dp)) {
                    Image(qr, stringResource(R.string.tablet_qr_cd), modifier = Modifier.size(240.dp), filterQuality = FilterQuality.None)
                }
            }
            Text(stringResource(R.string.tablet_qr_warning), style = MaterialTheme.typography.bodySmall, color = c.ink)
            Text(stringResource(R.string.tablet_qr_hides), style = MaterialTheme.typography.bodySmall, color = c.muted)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { showQr = true }) { Text(stringResource(R.string.tablet_show_qr), color = c.ink) }
                OutlinedButton(onClick = { vm.tabletSyncSoon() }, enabled = !status.busy) { Text(stringResource(R.string.tablet_sync_now), color = c.ink) }
            }
        }

        OutlinedTextField(
            value = address, onValueChange = { address = it.take(60) }, singleLine = true,
            label = { Text(stringResource(R.string.tablet_address)) },
            placeholder = { Text("192.168.1.20") },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (address.trim() != link.manualAddress.orEmpty()) {
                OutlinedButton(onClick = { vm.tabletAddress(address) }) { Text(stringResource(R.string.tablet_save_address), color = c.ink) }
            }
            TextButton(onClick = { askUnpair = true }) { Text(stringResource(R.string.tablet_unpair), color = c.muted) }
        }
    }

    if (askUnpair) AlertDialog(
        onDismissRequest = { askUnpair = false },
        title = { Text(stringResource(R.string.tablet_unpair_title)) },
        text = { Text(stringResource(R.string.tablet_unpair_text)) },
        confirmButton = { TextButton(onClick = { askUnpair = false; showQr = false; vm.tabletUnlink() }) { Text(stringResource(R.string.tablet_unpair)) } },
        dismissButton = { TextButton(onClick = { askUnpair = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun qrBitmap(text: String, size: Int): ImageBitmap {
    val m = QRCodeWriter().encode(
        text, BarcodeFormat.QR_CODE, size, size,
        mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
    )
    val px = IntArray(m.width * m.height) { i -> if (m.get(i % m.width, i / m.width)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888).asImageBitmap()
}
