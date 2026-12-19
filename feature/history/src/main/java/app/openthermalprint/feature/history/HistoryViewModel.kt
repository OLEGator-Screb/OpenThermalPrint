package app.openthermalprint.feature.history

import androidx.lifecycle.ViewModel
import app.openthermalprint.core.data.PrintJobRepository
import app.openthermalprint.core.model.PrintJob
import app.openthermalprint.core.printing.PrintDispatcher
import app.openthermalprint.core.printing.toPrintContent
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val repository: PrintJobRepository,
    private val dispatcher: PrintDispatcher,
) : ViewModel() {

    val jobs: StateFlow<List<PrintJob>> = repository.jobs

    fun cancel(id: String) {
        dispatcher.cancel(id)
    }

    fun reprint(id: String) {
        val job = repository.jobs.value.firstOrNull { it.id == id } ?: return
        dispatcher.submit(job.printer, job.content.toPrintContent())
    }

    fun remove(id: String) {
        repository.remove(id)
    }

    fun clear() {
        repository.clearHistory()
    }
}
