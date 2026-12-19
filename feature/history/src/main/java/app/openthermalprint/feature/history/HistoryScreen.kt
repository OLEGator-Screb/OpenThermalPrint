package app.openthermalprint.feature.history

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.openthermalprint.core.designsystem.EmptyState
import app.openthermalprint.core.i18n.tr
import app.openthermalprint.core.model.PrintJob
import app.openthermalprint.core.model.PrintJobContent
import app.openthermalprint.core.model.PrintJobStatus

@Composable
fun HistoryScreen(
    modifier: Modifier = Modifier,
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val jobs by viewModel.jobs.collectAsStateWithLifecycle()

    if (jobs.isEmpty()) {
        EmptyState(
            icon = Icons.Outlined.History,
            title = tr(R.string.history_empty_title),
            body = tr(R.string.history_empty_body),
            modifier = modifier,
        )
        return
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = viewModel::clear) {
                Text(tr(R.string.history_clear))
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(jobs, key = { it.id }) { job ->
                HistoryCard(
                    job = job,
                    onCancel = { viewModel.cancel(job.id) },
                    onReprint = { viewModel.reprint(job.id) },
                    onRemove = { viewModel.remove(job.id) },
                )
            }
        }
    }
}

@Composable
private fun HistoryCard(
    job: PrintJob,
    onCancel: () -> Unit,
    onReprint: () -> Unit,
    onRemove: () -> Unit,
) {
    val statusColor = when (job.status) {
        PrintJobStatus.DONE -> MaterialTheme.colorScheme.primary
        PrintJobStatus.FAILED -> MaterialTheme.colorScheme.error
        PrintJobStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.tertiary
    }
    val title = when (val content = job.content) {
        is PrintJobContent.Text -> content.text.lineSequence().firstOrNull().orEmpty().ifBlank { tr(R.string.history_text_job) }
        is PrintJobContent.Label -> content.design.elements
            .firstOrNull { it.text.isNotBlank() }
            ?.text
            ?.lineSequence()
            ?.firstOrNull()
            .orEmpty()
            .ifBlank { tr(R.string.history_label_job) }
        is PrintJobContent.TestLabel -> tr(R.string.history_test_label)
    }
    val time = remember(job.updatedAt) {
        DateUtils.getRelativeTimeSpanString(
            job.updatedAt,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS,
        ).toString()
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.Print,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = job.printer.name + " · " + time,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                StatusActions(
                    job = job,
                    onCancel = onCancel,
                    onReprint = onReprint,
                    onRemove = onRemove,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = statusLabel(job),
                style = MaterialTheme.typography.labelMedium,
                color = statusColor,
            )
            if (job.status == PrintJobStatus.SENDING && job.totalBytes > 0) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { job.progress },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            val error = job.error
            if (!error.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun StatusActions(
    job: PrintJob,
    onCancel: () -> Unit,
    onReprint: () -> Unit,
    onRemove: () -> Unit,
) {
    if (job.active) {
        IconButton(onClick = onCancel) {
            Icon(Icons.Outlined.Cancel, contentDescription = tr(R.string.history_cancel))
        }
    } else {
        IconButton(onClick = onReprint) {
            Icon(Icons.Outlined.Refresh, contentDescription = tr(R.string.history_reprint))
        }
        IconButton(onClick = onRemove) {
            Icon(Icons.Outlined.Delete, contentDescription = tr(R.string.history_delete))
        }
    }
}

@Composable
private fun statusLabel(job: PrintJob): String = when (job.status) {
    PrintJobStatus.QUEUED -> tr(R.string.history_status_queued)
    PrintJobStatus.RENDERING -> tr(R.string.history_status_rendering)
    PrintJobStatus.SENDING -> if (job.totalBytes > 0) {
        tr(R.string.history_status_sending_progress, (job.progress * 100).toInt())
    } else {
        tr(R.string.history_status_sending)
    }
    PrintJobStatus.DONE -> tr(R.string.history_status_done)
    PrintJobStatus.FAILED -> tr(R.string.history_status_failed)
    PrintJobStatus.CANCELLED -> tr(R.string.history_status_cancelled)
}
