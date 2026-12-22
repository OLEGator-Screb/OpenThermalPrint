package app.openthermalprint.core.data

import android.content.Context
import app.openthermalprint.core.model.PrintJob
import app.openthermalprint.core.model.PrintJobContent
import app.openthermalprint.core.model.PrintJobStatus
import app.openthermalprint.core.model.PrinterConfig
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Persists the print queue and finished job history as a JSON list. */
class PrintJobRepository(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val serializer = ListSerializer(PrintJob.serializer())

    private val lock = Any()
    private val _jobs = MutableStateFlow(load())
    val jobs: StateFlow<List<PrintJob>> = _jobs.asStateFlow()

    fun submit(printer: PrinterConfig, content: PrintJobContent): PrintJob {
        val now = System.currentTimeMillis()
        val job = PrintJob(
            id = UUID.randomUUID().toString(),
            printer = printer,
            content = content,
            status = PrintJobStatus.QUEUED,
            createdAt = now,
            updatedAt = now,
        )
        synchronized(lock) {
            persist((listOf(job) + _jobs.value).take(MAX_JOBS))
        }
        return job
    }

    fun update(id: String, transform: (PrintJob) -> PrintJob): PrintJob? {
        synchronized(lock) {
            val current = _jobs.value
            val index = current.indexOfFirst { it.id == id }
            if (index < 0) return null
            val updated = transform(current[index]).copy(updatedAt = System.currentTimeMillis())
            val next = current.toMutableList().also { it[index] = updated }
            persist(next)
            return updated
        }
    }

    fun markRunning(id: String, status: PrintJobStatus): PrintJob? =
        update(id) {
            if (it.status == PrintJobStatus.CANCELLED) it
            else it.copy(status = status, error = null)
        }

    fun markProgress(id: String, sentBytes: Int, totalBytes: Int): PrintJob? =
        update(id) {
            if (it.status == PrintJobStatus.CANCELLED) it
            else it.copy(
                status = PrintJobStatus.SENDING,
                sentBytes = sentBytes,
                totalBytes = totalBytes,
            )
        }

    fun markDone(id: String): PrintJob? =
        update(id) {
            if (it.status == PrintJobStatus.CANCELLED) {
                it
            } else {
                it.copy(
                    status = PrintJobStatus.DONE,
                    finishedAt = System.currentTimeMillis(),
                    error = null,
                    sentBytes = if (it.totalBytes > 0) it.totalBytes else it.sentBytes,
                )
            }
        }

    fun markFailed(id: String, error: String?): PrintJob? =
        update(id) {
            if (it.status == PrintJobStatus.CANCELLED) {
                it
            } else {
                it.copy(
                    status = PrintJobStatus.FAILED,
                    finishedAt = System.currentTimeMillis(),
                    error = error,
                )
            }
        }

    fun cancel(id: String): PrintJob? = update(id) { job ->
        if (job.active) {
            job.copy(status = PrintJobStatus.CANCELLED, finishedAt = System.currentTimeMillis())
        } else {
            job
        }
    }

    /** Re-enqueues a finished/cancelled job as a new queued job. */
    fun requeue(id: String): PrintJob? {
        val source = _jobs.value.firstOrNull { it.id == id } ?: return null
        return submit(source.printer, source.content)
    }

    fun nextQueued(): PrintJob? = _jobs.value.lastOrNull { it.status == PrintJobStatus.QUEUED }

    fun hasActive(): Boolean = _jobs.value.any { it.active }

    fun clearHistory() {
        synchronized(lock) {
            persist(_jobs.value.filter { it.active })
        }
    }

    fun remove(id: String) {
        synchronized(lock) {
            persist(_jobs.value.filterNot { it.id == id && !it.active })
        }
    }

    /** Marks interrupted active jobs as failed (e.g. process died mid-print). */
    fun recoverInterrupted(message: String) {
        synchronized(lock) {
            val current = _jobs.value
            val next = current.map { job ->
                if (job.status == PrintJobStatus.RENDERING || job.status == PrintJobStatus.SENDING) {
                    job.copy(
                        status = PrintJobStatus.FAILED,
                        finishedAt = System.currentTimeMillis(),
                        updatedAt = System.currentTimeMillis(),
                        error = message,
                    )
                } else {
                    job
                }
            }
            if (next != current) persist(next)
        }
    }

    private fun persist(jobs: List<PrintJob>) {
        val raw = runCatching { json.encodeToString(serializer, jobs) }.getOrNull() ?: return
        prefs.edit().putString(KEY_JOBS, raw).apply()
        _jobs.value = jobs
    }

    private fun load(): List<PrintJob> {
        val raw = prefs.getString(KEY_JOBS, null) ?: return emptyList()
        return runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList())
    }

    private companion object {
        const val PREFS_NAME = "openthermalprint_jobs"
        const val KEY_JOBS = "jobs_json"
        const val MAX_JOBS = 100
    }
}
