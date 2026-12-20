package app.openthermalprint.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.ui.graphics.vector.ImageVector
import app.openthermalprint.R
import kotlinx.serialization.Serializable

// Type-safe navigation routes (Navigation Compose 2.8+). Owned by :app so that
// feature modules stay independent from each other.

@Serializable
data object PrintersRoute

@Serializable
data object PrintRoute

@Serializable
data object PluginsRoute

@Serializable
data object LabelsRoute

@Serializable
data object HistoryRoute

@Serializable
data object SettingsRoute

@Serializable
data object PluginCatalogRoute

@Serializable
data object LanguagesRoute

/** Bottom navigation tabs. */
enum class TopLevelDestination(
    val route: Any,
    @StringRes val titleRes: Int,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
) {
    PRINTERS(PrintersRoute, R.string.tab_printers, Icons.Outlined.Print, Icons.Filled.Print),
    PRINT(PrintRoute, R.string.tab_print, Icons.Outlined.EditNote, Icons.Filled.EditNote),
    LABELS(LabelsRoute, R.string.tab_labels, Icons.Outlined.Storefront, Icons.Filled.Storefront),
    PLUGINS(PluginsRoute, R.string.tab_plugins, Icons.Outlined.Extension, Icons.Filled.Extension),
    HISTORY(HistoryRoute, R.string.tab_history, Icons.Outlined.History, Icons.Filled.History),
}
