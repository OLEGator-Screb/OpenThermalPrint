package app.openthermalprint.core.printing

import app.openthermalprint.core.model.PrintJobContent
import app.openthermalprint.core.model.PrinterConfig

/** Converts the in-memory content to the persisted job representation. */
fun PrintContent.toJobContent(): PrintJobContent = when (this) {
    is PrintContent.Text -> PrintJobContent.Text(text)
    is PrintContent.Label -> PrintJobContent.Label(design)
    is PrintContent.TestLabel -> PrintJobContent.TestLabel(printerName)
}

fun PrintJobContent.toPrintContent(): PrintContent = when (this) {
    is PrintJobContent.Text -> PrintContent.Text(text)
    is PrintJobContent.Label -> PrintContent.Label(design)
    is PrintJobContent.TestLabel -> PrintContent.TestLabel(printerName)
}

/**
 * Hands jobs to the persistent print queue. Implemented in `:app` on top of the foreground
 * service, so feature modules never touch the service directly.
 */
interface PrintDispatcher {
    /** Queues a job and starts processing. Returns the job id. */
    fun submit(printer: PrinterConfig, content: PrintContent): String

    fun cancel(jobId: String)

    /** Starts the queue again if jobs were left pending after a process restart. */
    fun resume()
}
