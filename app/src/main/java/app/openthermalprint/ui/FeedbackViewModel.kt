package app.openthermalprint.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.openthermalprint.R
import app.openthermalprint.core.data.FeedbackPrompt
import app.openthermalprint.core.data.FeedbackRepository
import app.openthermalprint.core.data.PrintJobRepository
import app.openthermalprint.core.data.PrinterRepository
import app.openthermalprint.core.data.feedbackPrinterModel
import app.openthermalprint.core.i18n.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class FeedbackViewModel @Inject constructor(
    private val repository: FeedbackRepository,
    private val printers: PrinterRepository,
    private val jobs: PrintJobRepository,
) : ViewModel() {

    val prompt: StateFlow<FeedbackPrompt?> = repository.pending

    val printerModels: StateFlow<List<String>> = printers.printers
        .map { saved ->
            saved.map(::feedbackPrinterModel).filter { it.isNotBlank() }.distinct()
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = printers.printers.value
                .map(::feedbackPrinterModel)
                .filter { it.isNotBlank() }
                .distinct(),
        )

    private val _sending = MutableStateFlow(false)
    val sending: StateFlow<Boolean> = _sending.asStateFlow()

    private val _messages = Channel<UiText>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun submit(worked: Boolean) {
        if (_sending.value) return
        viewModelScope.launch {
            _sending.value = true
            val result = repository.submit(worked)
            _sending.value = false
            _messages.trySend(
                if (result.isSuccess) {
                    UiText.res(R.string.feedback_sent)
                } else {
                    UiText.res(R.string.feedback_send_failed)
                },
            )
        }
    }

    fun openManualPrompt() {
        val saved = printers.printers.value
        val savedById = saved.associateBy { it.id }
        // Prefer the printer of the most recent print, but only if that printer still exists.
        // Fall back to the newest saved printer; never use a deleted printer from history.
        val printer = jobs.jobs.value.firstNotNullOfOrNull { job -> savedById[job.printer.id] }
            ?: saved.lastOrNull()
        if (printer == null) {
            _messages.trySend(UiText.res(R.string.feedback_no_printer))
            return
        }
        repository.requestManual(printer)
    }

    fun selectModel(model: String) {
        repository.selectPromptModel(model)
    }

    fun dismiss() {
        repository.dismissPrompt()
    }
}
