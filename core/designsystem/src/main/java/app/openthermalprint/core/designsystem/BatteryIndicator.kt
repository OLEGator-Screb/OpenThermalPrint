package app.openthermalprint.core.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import app.openthermalprint.core.model.BatteryDisplay

/** Shows printer charge either as text or as a Material progress bar. */
@Composable
fun BatteryIndicator(
    percent: Int,
    display: BatteryDisplay,
    text: String,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.bodySmall,
    textColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val safe = percent.coerceIn(0, 100)
    when (display) {
        BatteryDisplay.TEXT -> Text(
            text = text,
            style = textStyle,
            color = textColor,
            modifier = modifier,
        )
        BatteryDisplay.BAR -> Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LinearProgressIndicator(
                progress = { safe / 100f },
                modifier = Modifier
                    .width(110.dp)
                    .height(7.dp),
                color = if (safe <= 20) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                },
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                strokeCap = StrokeCap.Round,
            )
            Text(
                text = "$safe%",
                style = textStyle,
                color = textColor,
            )
        }
    }
}
