package app.openthermalprint.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.openthermalprint.R
import app.openthermalprint.core.data.FeedbackPrompt
import app.openthermalprint.core.haptics.HapticEvent
import app.openthermalprint.core.haptics.LocalHaptics
import app.openthermalprint.core.i18n.tr

/**
 * Floating prompt shown once after the first finished print on a new printer model, or opened
 * from Settings. Tapping "Send feedback" asks whether printing worked and sends only the
 * anonymized payload after the user picks Yes or No.
 */
@Composable
fun FeedbackPromptCard(
    prompt: FeedbackPrompt,
    sending: Boolean,
    onAnswer: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHaptics.current
    var showDialog by remember { mutableStateOf(false) }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 10.dp, end = 6.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.Feedback,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr(R.string.feedback_prompt_question),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = tr(R.string.feedback_prompt_privacy),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = {
                        haptics.perform(HapticEvent.Pick)
                        onDismiss()
                    },
                    enabled = !sending,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = tr(R.string.feedback_dismiss),
                    )
                }
            }
            Button(
                onClick = {
                    haptics.perform(HapticEvent.Confirm)
                    showDialog = true
                },
                enabled = !sending,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp),
            ) {
                if (sending) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(tr(R.string.feedback_sending))
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Send,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(tr(R.string.feedback_send_button))
                }
            }
        }
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(tr(R.string.feedback_dialog_title)) },
            text = {
                Text(
                    text = tr(R.string.feedback_dialog_body, prompt.printerModel),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics.perform(HapticEvent.Pick)
                        showDialog = false
                        onAnswer(true)
                    },
                ) {
                    Text(tr(R.string.feedback_yes))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        haptics.perform(HapticEvent.Pick)
                        showDialog = false
                        onAnswer(false)
                    },
                ) {
                    Text(tr(R.string.feedback_no))
                }
            },
        )
    }
}
