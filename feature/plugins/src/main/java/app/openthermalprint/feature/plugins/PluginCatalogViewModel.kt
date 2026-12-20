package app.openthermalprint.feature.plugins

import android.content.Context
import android.graphics.BitmapFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.openthermalprint.core.data.CatalogApkInstaller
import app.openthermalprint.core.data.CatalogFormat
import app.openthermalprint.core.data.CatalogRepository
import app.openthermalprint.core.data.CatalogTier
import app.openthermalprint.core.data.InkPluginRepository
import app.openthermalprint.core.data.PluginCatalogEntry
import app.openthermalprint.core.data.previewKey
import app.openthermalprint.core.i18n.UiText
import app.openthermalprint.core.logging.AppLog
import app.openthermalprint.core.printing.ApkPluginHost
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** State of one plugin catalog tier (official or community). */
data class PluginCatalogUiState(
    val items: List<PluginCatalogEntry> = emptyList(),
    val loading: Boolean = false,
    val fromCache: Boolean = false,
    val error: String? = null,
    val busyId: String? = null,
)

/**
 * Plugin catalog opened from the Plugins tab: downloads official/community indexes,
 * verifies artifacts against the index and hands APK plugins to the system installer.
 */
@HiltViewModel
class PluginCatalogViewModel @Inject constructor(
    private val catalogRepository: CatalogRepository,
    private val inkRepository: InkPluginRepository,
    private val apkHost: ApkPluginHost,
    private val installer: CatalogApkInstaller,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    val urls = catalogRepository.urls
    val packs = inkRepository.packs
    val apkPlugins = apkHost.plugins

    private val _official = MutableStateFlow(PluginCatalogUiState())
    val official: StateFlow<PluginCatalogUiState> = _official.asStateFlow()

    private val _community = MutableStateFlow(PluginCatalogUiState())
    val community: StateFlow<PluginCatalogUiState> = _community.asStateFlow()

    /** Downloaded preview images keyed by `"<tier>:<id>"`. */
    private val _previews = MutableStateFlow<Map<String, android.graphics.Bitmap>>(emptyMap())
    val previews: StateFlow<Map<String, android.graphics.Bitmap>> = _previews.asStateFlow()

    private val _message = MutableStateFlow<UiText?>(null)
    val message: StateFlow<UiText?> = _message.asStateFlow()

    private var pluginsRequested = false

    private fun state(tier: CatalogTier): MutableStateFlow<PluginCatalogUiState> =
        if (tier == CatalogTier.OFFICIAL) _official else _community

    /** Loads both plugin tiers once when the catalog is first opened. */
    fun ensurePluginsLoaded() {
        if (pluginsRequested) return
        pluginsRequested = true
        refreshPlugins(CatalogTier.OFFICIAL)
        refreshPlugins(CatalogTier.COMMUNITY)
    }

    fun refreshPlugins(tier: CatalogTier) {
        val target = state(tier)
        if (target.value.loading) return
        viewModelScope.launch {
            target.update { it.copy(loading = true, error = null) }
            catalogRepository.fetchPluginIndex(tier).fold(
                onSuccess = { load ->
                    target.update {
                        it.copy(
                            loading = false,
                            items = load.data.items,
                            fromCache = load.fromCache,
                            error = load.error,
                        )
                    }
                    loadPreviews(tier, load.data.items)
                },
                onFailure = { error ->
                    AppLog.w("Plugins", "Plugin catalog refresh failed: tier=${tier.id} ${error.message}")
                    target.update {
                        it.copy(
                            loading = false,
                            error = error.message ?: error.javaClass.simpleName,
                        )
                    }
                },
            )
        }
    }

    private fun loadPreviews(
        tier: CatalogTier,
        items: List<PluginCatalogEntry>,
    ) {
        items.filter { it.preview.isNotBlank() }.forEach { entry ->
            val baseUrl = entry.sourceBaseUrl
            if (baseUrl.isBlank()) return@forEach
            val key = entry.previewKey(tier)
            if (_previews.value.containsKey(key)) return@forEach
            viewModelScope.launch {
                catalogRepository.downloadPreview(baseUrl, entry.preview).onSuccess { bytes ->
                    val bitmap = withContext(Dispatchers.Default) {
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }
                    if (bitmap != null) _previews.update { it + (key to bitmap) }
                }
            }
        }
    }

    /**
     * Downloads a catalog entry and installs it. ZIP packs are installed directly; APK plugins
     * are verified and handed to the Android package installer (asking for permission first).
     */
    fun installPlugin(tier: CatalogTier, entry: PluginCatalogEntry) {
        val target = state(tier)
        if (target.value.busyId != null) return
        viewModelScope.launch {
            target.update { it.copy(busyId = entry.id) }
            val result = runCatching {
                if (!CatalogFormat.isAppVersionSupported(
                        catalogRepository.appVersionName(),
                        entry.minAppVersion,
                    )
                ) {
                    error("Requires app ${entry.minAppVersion}")
                }
                if (entry.isApk && !installer.canInstallPackages()) {
                    _message.value = UiText.res(R.string.plugins_catalog_apk_permission)
                    runCatching { appContext.startActivity(installer.unknownSourcesSettingsIntent()) }
                    target.update { it.copy(busyId = null) }
                    return@launch
                }
                val bytes = catalogRepository.downloadPluginEntry(entry, tier).getOrThrow()
                if (entry.isProtocolPack) {
                    val pack = withContext(Dispatchers.IO) {
                        inkRepository.installBytes(
                            bytes = bytes,
                            expectedManifestId = entry.id,
                            expectedVersion = entry.version,
                        ).getOrThrow()
                    }
                    target.update { it.copy(busyId = null) }
                    _message.value = UiText.res(R.string.plugins_catalog_installed_ok, pack.manifest.name)
                } else {
                    val file = withContext(Dispatchers.IO) {
                        installer.prepare(bytes, entry).getOrThrow()
                    }
                    runCatching { appContext.startActivity(installer.installIntent(file)) }
                        .onSuccess {
                            target.update { it.copy(busyId = null) }
                            _message.value = UiText.res(R.string.plugins_catalog_apk_ready, entry.name)
                        }
                        .onFailure { error ->
                            target.update { it.copy(busyId = null) }
                            _message.value = UiText.res(
                                R.string.plugins_catalog_apk_launch_failed,
                                error.message.orEmpty(),
                            )
                        }
                }
            }
            result.onFailure { error ->
                AppLog.e("Plugins", "Plugin install failed: ${entry.id}", error)
                target.update { it.copy(busyId = null) }
                _message.value = UiText.res(R.string.plugins_catalog_install_failed, error.message.orEmpty())
            }
        }
    }

    /** Stores the plugins repository sources and lets the screen reload both tiers. */
    fun savePluginsSources(pluginsUrls: List<String>): Boolean =
        catalogRepository.setPluginsSources(pluginsUrls).fold(
            onSuccess = {
                _previews.value = emptyMap()
                pluginsRequested = true
                true
            },
            onFailure = {
                _message.value = UiText.res(R.string.plugins_catalog_url_invalid)
                false
            },
        )

    fun appVersionName(): String = catalogRepository.appVersionName()

    /** Re-scans installed APK plugins after the installer/uninstaller dialog closes. */
    fun refreshApkPlugins() {
        viewModelScope.launch { runCatching { apkHost.refresh() } }
    }

    fun clearMessage() {
        _message.value = null
    }
}
