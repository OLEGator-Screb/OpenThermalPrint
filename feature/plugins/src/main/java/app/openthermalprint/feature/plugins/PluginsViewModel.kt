package app.openthermalprint.feature.plugins

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.openthermalprint.core.data.InkPluginRepository
import app.openthermalprint.core.data.PluginRepository
import app.openthermalprint.core.model.ApkPluginInfo
import app.openthermalprint.core.model.InkPluginPack
import app.openthermalprint.core.printing.ApkPluginHost
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PluginsUiState(
    val packs: List<InkPluginPack> = emptyList(),
    val apkPlugins: List<ApkPluginInfo> = emptyList(),
    val scanning: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class PluginsViewModel @Inject constructor(
    private val pluginRepository: PluginRepository,
    private val inkRepository: InkPluginRepository,
    private val apkHost: ApkPluginHost,
) : ViewModel() {

    val enabled: StateFlow<Set<String>> = pluginRepository.enabled
    val settings: StateFlow<Map<String, String>> = pluginRepository.settings
    val packs: StateFlow<List<InkPluginPack>> = inkRepository.packs
    val apkPlugins: StateFlow<List<ApkPluginInfo>> = apkHost.plugins

    private val _ui = MutableStateFlow(PluginsUiState())
    val ui: StateFlow<PluginsUiState> = _ui.asStateFlow()

    init {
        refreshApkPlugins()
    }

    fun setEnabled(id: String, on: Boolean) {
        pluginRepository.setEnabled(id, on)
    }

    fun setSetting(id: String, value: String) {
        pluginRepository.setSetting(id, value)
    }

    fun importInkPlugin(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { inkRepository.install(uri).getOrThrow() }
            }.onSuccess { pack ->
                setMessage("Added: ${pack.manifest.name}")
            }.onFailure { error ->
                setMessage("Import failed: ${error.message.orEmpty()}")
            }
        }
    }

    fun setInkPluginEnabled(id: String, enabled: Boolean) {
        inkRepository.setEnabled(id, enabled)
    }

    fun removeInkPlugin(id: String) {
        inkRepository.remove(id)
    }

    fun refreshApkPlugins() {
        if (_ui.value.scanning) return
        viewModelScope.launch {
            _ui.update { it.copy(scanning = true) }
            val found = runCatching { apkHost.refresh() }.getOrDefault(emptyList())
            _ui.update { it.copy(scanning = false, apkPlugins = found) }
        }
    }

    fun setApkPluginEnabled(packageName: String, enabled: Boolean) {
        apkHost.setEnabled(packageName, enabled)
    }

    fun setMessage(message: String?) {
        _ui.update { it.copy(message = message) }
    }
}
