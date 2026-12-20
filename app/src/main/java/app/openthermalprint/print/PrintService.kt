package app.openthermalprint.print

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import app.openthermalprint.MainActivity
import app.openthermalprint.R
import app.openthermalprint.core.data.PrintJobRepository
import app.openthermalprint.core.logging.AppLog
import app.openthermalprint.core.model.PrintJob
import app.openthermalprint.core.model.PrintJobStatus
import app.openthermalprint.core.printing.PrintEngine
import app.openthermalprint.core.printing.PrintProgress
import app.openthermalprint.core.printing.toPrintContent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@AndroidEntryPoint
class PrintService : Service() {

    @Inject lateinit var jobs: PrintJobRepository
    @Inject lateinit var engine: PrintEngine

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutex = Mutex()
    private var worker: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                val id = intent.getStringExtra(EXTRA_JOB_ID)
                if (id != null) jobs.cancel(id)
            }
            else -> ensureRunning()
        }
        return START_NOT_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        jobs.recoverInterrupted(getString(R.string.print_queue_interrupted))
    }

    private fun ensureRunning() {
        if (worker?.isActive == true) return
        if (!jobs.hasActive() && jobs.nextQueued() == null) {
            // Satisfy startForegroundService contract, then exit.
            startForegroundCompatPlaceholder()
            stopForegroundCompat()
            stopSelf()
            return
        }
        startForegroundCompatPlaceholder()
        worker = scope.launch { drain() }
    }

    private suspend fun drain() {
        mutex.withLock {
            while (true) {
                val job = jobs.nextQueued() ?: break
                runJob(job)
            }
            stopForegroundCompat()
            stopSelf()
        }
    }

    private fun startForegroundCompatPlaceholder() {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_print)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.print_queue_preparing))
            .setContentIntent(contentIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private suspend fun runJob(job: PrintJob) {
        val content = job.content.toPrintContent()
        AppLog.i(
            "PrintService",
            "job start id=${job.id} printer=\"${job.printer.name}\" driver=${job.printer.driverId} " +
                "transport=${job.printer.transport} address=${job.printer.address} " +
                "content=${content::class.simpleName}",
        )
        startForegroundCompat(job, 0, 0)
        try {
            jobs.markRunning(job.id, PrintJobStatus.RENDERING)
            engine.print(
                printer = job.printer,
                content = content,
                onProgress = { progress ->
                    when (progress) {
                        PrintProgress.Preparing,
                        PrintProgress.Connecting -> {
                            jobs.markRunning(job.id, PrintJobStatus.RENDERING)
                            notify(job, 0, 0)
                        }
                        is PrintProgress.Sending -> {
                            jobs.markProgress(job.id, progress.sentBytes, progress.totalBytes)
                            notify(job, progress.sentBytes, progress.totalBytes)
                        }
                        PrintProgress.Done -> Unit
                    }
                },
            )
            // If it was cancelled while sending, respect that.
            val current = jobs.jobs.value.firstOrNull { it.id == job.id }
            if (current?.status == PrintJobStatus.CANCELLED) {
                AppLog.w("PrintService", "job cancelled id=${job.id} after sending")
                notifyResult(job, done = false, cancelled = true)
            } else {
                jobs.markDone(job.id)
                AppLog.i("PrintService", "job done id=${job.id} printer=\"${job.printer.name}\"")
                notifyResult(job, done = true)
            }
        } catch (e: Exception) {
            val current = jobs.jobs.value.firstOrNull { it.id == job.id }
            if (current?.status == PrintJobStatus.CANCELLED) {
                AppLog.w("PrintService", "job cancelled id=${job.id}", e)
                notifyResult(job, done = false, cancelled = true)
            } else {
                AppLog.e("PrintService", "job failed id=${job.id} printer=\"${job.printer.name}\"", e)
                jobs.markFailed(job.id, e.message ?: e::class.simpleName.orEmpty())
                notifyResult(job, done = false)
            }
        }
    }

    private fun startForegroundCompat(job: PrintJob, sent: Int, total: Int) {
        val notification = buildNotification(job, sent, total)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun notify(job: PrintJob, sent: Int, total: Int) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(job, sent, total))
    }

    private fun notifyResult(job: PrintJob, done: Boolean, cancelled: Boolean = false) {
        val manager = getSystemService(NotificationManager::class.java)
        val textRes = when {
            cancelled -> R.string.print_queue_cancelled
            done -> R.string.print_queue_done
            else -> R.string.print_queue_failed
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_print)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(textRes, job.printer.name))
            .setContentIntent(contentIntent())
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        manager.notify(RESULT_NOTIFICATION_ID + (job.id.hashCode() and 0xFFFF), notification)
    }

    private fun buildNotification(job: PrintJob, sent: Int, total: Int): Notification {
        val hasProgress = total > 0
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_print)
            .setContentTitle(getString(R.string.print_queue_printing, job.printer.name))
            .setContentText(
                if (hasProgress) {
                    getString(R.string.print_queue_progress, sent / 1024, (total / 1024).coerceAtLeast(1))
                } else {
                    getString(R.string.print_queue_preparing)
                },
            )
            .setContentIntent(contentIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(if (hasProgress) total else 0, if (hasProgress) sent else 0, !hasProgress)

        val cancelIntent = PendingIntent.getService(
            this,
            job.id.hashCode(),
            Intent(this, PrintService::class.java).apply {
                action = ACTION_CANCEL
                putExtra(EXTRA_JOB_ID, job.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or pendingImmutable(),
        )
        builder.addAction(0, getString(R.string.print_queue_action_cancel), cancelIntent)
        return builder.build()
    }

    private fun contentIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or pendingImmutable(),
    )

    private fun pendingImmutable(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.print_queue_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.print_queue_channel_desc)
        }
        manager.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_PROCESS = "app.openthermalprint.action.PRINT_PROCESS"
        const val ACTION_CANCEL = "app.openthermalprint.action.PRINT_CANCEL"
        const val EXTRA_JOB_ID = "job_id"
        private const val CHANNEL_ID = "print_queue"
        private const val NOTIFICATION_ID = 41
        private const val RESULT_NOTIFICATION_ID = 4100

        fun process(context: Context) {
            val intent = Intent(context, PrintService::class.java).apply { action = ACTION_PROCESS }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
