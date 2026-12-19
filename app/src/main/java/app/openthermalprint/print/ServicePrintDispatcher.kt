package app.openthermalprint.print

import android.content.Context
import app.openthermalprint.core.data.PrintJobRepository
import app.openthermalprint.core.printing.PrintContent
import app.openthermalprint.core.printing.PrintDispatcher
import app.openthermalprint.core.printing.toJobContent
import app.openthermalprint.core.model.PrinterConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ServicePrintDispatcher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val jobs: PrintJobRepository,
) : PrintDispatcher {

    override fun submit(printer: PrinterConfig, content: PrintContent): String {
        val job = jobs.submit(printer, content.toJobContent())
        PrintService.process(context)
        return job.id
    }

    override fun cancel(jobId: String) {
        jobs.cancel(jobId)
        // Service observes queue state on next loop; for active job we mark cancelled.
    }

    override fun resume() {
        if (jobs.hasActive() || jobs.nextQueued() != null) {
            PrintService.process(context)
        }
    }
}
