package app.openthermalprint.feature.plugins

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.openthermalprint.core.data.InkPluginRepository
import app.openthermalprint.core.model.ApkPluginInfo
import app.openthermalprint.core.model.InkPluginPack
import app.openthermalprint.core.printing.ApkPluginHost
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PluginsUiState(
    val scanning: Boolean = false,
    val message: String? = null,
)

/** Manages already installed plugins: ZIP protocol packs and APK plugins. */
@HiltViewModel
class PluginsViewModel @Inject constructor(
    private val inkRepository: InkPluginRepository,
    private val apkHost: ApkPluginHost,
) : ViewModel() {

    val packs: StateFlow<List<InkPluginPack>> = inkRepository.packs
    val apkPlugins: StateFlow<List<ApkPluginInfo>> = apkHost.plugins

    private val _ui = MutableStateFlow(PluginsUiState())
    val ui: StateFlow<PluginsUiState> = _ui.asStateFlow()

    private var refreshJob: Job? = null

    init {
        refreshApkPlugins()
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
        // Always run the newest request: a package-removed broadcast or the uninstaller
        // result may arrive while an earlier scan is still binding plugin services.
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _ui.update { it.copy(scanning = true) }
            runCatching { apkHost.refresh() }
            _ui.update { it.copy(scanning = false) }
        }
    }

    fun setApkPluginEnabled(packageName: String, enabled: Boolean) {
        apkHost.setEnabled(packageName, enabled)
    }

    /**
     * Opens Android's system uninstaller for the plugin APK. The system confirmation dialog
     * handles the deletion; the package-removed broadcast refreshes the list afterwards.
     */
    @Suppress("DEPRECATION")
    fun uninstallApkIntent(packageName: String): Intent =
        Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.parse("package:$packageName"))
            .putExtra(Intent.EXTRA_RETURN_RESULT, true)

    fun setMessage(message: String?) {
        _ui.update { it.copy(message = message) }
    }

}
