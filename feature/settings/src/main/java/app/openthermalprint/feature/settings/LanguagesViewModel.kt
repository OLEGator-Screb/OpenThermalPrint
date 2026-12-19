package app.openthermalprint.feature.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.openthermalprint.core.data.TranslationRepository
import app.openthermalprint.core.i18n.UiText
import app.openthermalprint.core.model.TranslationInfo
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class LanguagesViewModel @Inject constructor(
    private val repository: TranslationRepository,
) : ViewModel() {

    val installed: StateFlow<List<TranslationInfo>> = repository.installed

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _messages = Channel<UiText>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun import(uri: Uri) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            val result = withContext(Dispatchers.IO) { repository.import(uri) }
            _busy.value = false
            result
                .onSuccess { info -> _messages.trySend(UiText.res(R.string.languages_imported, info.name)) }
                .onFailure { error ->
                    _messages.trySend(
                        UiText.res(R.string.languages_import_failed, error.message.orEmpty()),
                    )
                }
        }
    }

    fun export(uri: Uri) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            val result = withContext(Dispatchers.IO) { repository.exportTemplate(uri) }
            _busy.value = false
            result
                .onSuccess { _messages.trySend(UiText.res(R.string.languages_exported)) }
                .onFailure { error ->
                    _messages.trySend(
                        UiText.res(R.string.languages_export_failed, error.message.orEmpty()),
                    )
                }
        }
    }

    fun delete(info: TranslationInfo) {
        viewModelScope.launch {
            val removed = withContext(Dispatchers.IO) { repository.delete(info.id) }
            if (removed) {
                _messages.trySend(UiText.res(R.string.languages_deleted, info.name))
            }
        }
    }
}
