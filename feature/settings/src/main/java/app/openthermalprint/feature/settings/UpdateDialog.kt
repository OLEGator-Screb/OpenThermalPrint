package app.openthermalprint.feature.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import app.openthermalprint.core.data.AvailableUpdate
import app.openthermalprint.core.i18n.tr

/** Opens https release links in the browser; ignores anything unexpected or without a handler. */
fun openReleaseUrl(context: Context, url: String) {
    if (!url.startsWith("https://")) return
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

@Composable
fun UpdateAvailableDialog(
    update: AvailableUpdate,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.settings_update_dialog_title)) },
        text = { Text(tr(R.string.settings_update_dialog_body, update.version)) },
        confirmButton = {
            TextButton(onClick = {
                openReleaseUrl(context, update.downloadUrl)
                onDismiss()
            }) {
                Text(tr(R.string.settings_update_download))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr(R.string.settings_update_later))
            }
        },
    )
}
