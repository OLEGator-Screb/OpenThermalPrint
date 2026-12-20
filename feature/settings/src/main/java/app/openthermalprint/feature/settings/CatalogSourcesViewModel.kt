package app.openthermalprint.feature.settings

import androidx.lifecycle.ViewModel
import app.openthermalprint.core.data.CatalogRepository
import app.openthermalprint.core.data.CatalogUrls
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/** Edits the plugin and label catalog repository source lists. */
@HiltViewModel
class CatalogSourcesViewModel @Inject constructor(
    private val catalogRepository: CatalogRepository,
) : ViewModel() {

    val urls: StateFlow<CatalogUrls> = catalogRepository.urls

    fun save(pluginsUrls: List<String>, labelsUrls: List<String>): Boolean =
        catalogRepository.setSources(pluginsUrls, labelsUrls).isSuccess
}
