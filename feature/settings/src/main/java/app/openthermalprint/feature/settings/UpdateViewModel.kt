package app.openthermalprint.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.openthermalprint.core.data.AvailableUpdate
import app.openthermalprint.core.data.UpdateCheckResult
import app.openthermalprint.core.data.UpdateChecker
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class Available(val update: AvailableUpdate) : UpdateUiState
    data object UpToDate : UpdateUiState
    data object Failed : UpdateUiState
}

@HiltViewModel
class UpdateViewModel @Inject constructor(
    private val updateChecker: UpdateChecker,
) : ViewModel() {

    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    fun checkNow() {
        if (_state.value is UpdateUiState.Checking) return
        viewModelScope.launch {
            _state.value = UpdateUiState.Checking
            _state.value = when (val result = updateChecker.check(force = true)) {
                is UpdateCheckResult.Available -> UpdateUiState.Available(result.update)
                UpdateCheckResult.UpToDate -> UpdateUiState.UpToDate
                is UpdateCheckResult.Failed -> UpdateUiState.Failed
            }
        }
    }
}
