package app.openthermalprint.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.openthermalprint.R
import app.openthermalprint.core.data.FeedbackPrompt
import app.openthermalprint.core.data.FeedbackRepository
import app.openthermalprint.core.i18n.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

@HiltViewModel
class FeedbackViewModel @Inject constructor(
    private val repository: FeedbackRepository,
) : ViewModel() {

    val prompt: StateFlow<FeedbackPrompt?> = repository.pending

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

    fun dismiss() {
        repository.dismissPrompt()
    }
}
