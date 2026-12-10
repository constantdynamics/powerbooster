package nl.constantdynamics.powerbooster.ui.checkin

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import nl.constantdynamics.powerbooster.R
import nl.constantdynamics.powerbooster.planner.Morning
import nl.constantdynamics.powerbooster.ui.theme.Pb

/** The faces of the sleep scale, 1 = beroerd … 5 = heerlijk; the same ones as in the morning notification. */
val SLEEP_FACES = intArrayOf(R.drawable.sleep_1, R.drawable.sleep_2, R.drawable.sleep_3, R.drawable.sleep_4, R.drawable.sleep_5)
val SLEEP_WORDS = intArrayOf(R.string.sleep_1, R.string.sleep_2, R.string.sleep_3, R.string.sleep_4, R.string.sleep_5)
private val SLEEP_CD = intArrayOf(R.string.sleep_1_cd, R.string.sleep_2_cd, R.string.sleep_3_cd, R.string.sleep_4_cd, R.string.sleep_5_cd)

/** "Hoe heb je geslapen?" as five monochrome faces with a word under each; [selected] is highlighted. */
@Composable
fun SleepScale(selected: Int?, onPick: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = Pb.colors
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Morning.SCORES.forEach { score ->
            val on = score == selected
            val cd = stringResource(SLEEP_CD[score - 1])
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                    .background(if (on) c.acc else c.surf)
                    .border(1.dp, if (on) c.acc else c.line, RoundedCornerShape(14.dp))
                    .clickable { onPick(score) }
                    .clearAndSetSemantics { contentDescription = cd; role = Role.RadioButton; this.selected = on }
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(painterResource(SLEEP_FACES[score - 1]), null, tint = if (on) c.onAcc else c.ink, modifier = Modifier.size(32.dp))
                Text(
                    stringResource(SLEEP_WORDS[score - 1]), style = MaterialTheme.typography.labelMedium,
                    color = if (on) c.onAcc else c.muted, textAlign = TextAlign.Center, maxLines = 1,
                )
            }
        }
    }
}
