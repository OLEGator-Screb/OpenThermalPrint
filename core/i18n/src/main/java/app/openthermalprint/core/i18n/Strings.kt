package app.openthermalprint.core.i18n

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

/**
 * Resolves Android string resources while letting the user override individual keys with an
 * installed translation pack.
 *
 * Overrides are keyed by the resource *name* (for example `printers_add`), which makes packs
 * independent of numeric resource ids and stable across builds. Missing keys always fall back
 * to the compiled English resources.
 */
class Strings(
    private val resources: Resources,
    private val overrides: Map<String, String> = emptyMap(),
) {

    private val names = java.util.concurrent.ConcurrentHashMap<Int, String>()

    fun get(@StringRes id: Int, vararg args: Any): String {
        val key = resourceName(id)
        val value = if (key != null) overrides[key] else null
        if (value != null) {
            if (args.isEmpty()) return value
            val locale = resources.configuration.locales.get(0)
            return runCatching { String.format(locale, value, *args) }.getOrDefault(value)
        }
        return if (args.isEmpty()) resources.getString(id) else resources.getString(id, *args)
    }

    fun hasOverride(@StringRes id: Int): Boolean {
        val key = resourceName(id) ?: return false
        return overrides.containsKey(key)
    }

    private fun resourceName(id: Int): String? {
        names[id]?.let { return it }
        val name = runCatching { resources.getResourceEntryName(id) }.getOrNull() ?: return null
        names[id] = name
        return name
    }
}

/**
 * Current translation layer. `null` means "not provided"; [tr] then reads plain resources,
 * so previews and isolated screens keep working.
 */
val LocalStrings = staticCompositionLocalOf<Strings?> { null }

@Composable
fun ProvideStrings(
    resources: Resources,
    overrides: Map<String, String>,
    content: @Composable () -> Unit,
) {
    val strings = remember(resources, overrides) { Strings(resources, overrides) }
    CompositionLocalProvider(LocalStrings provides strings, content = content)
}

/** Localized string lookup that respects custom translation packs. Prefer this over `stringResource`. */
@Composable
@ReadOnlyComposable
fun tr(@StringRes id: Int, vararg args: Any): String {
    val strings = LocalStrings.current ?: return fallbackString(id, args)
    return strings.get(id, *args)
}

@Composable
@ReadOnlyComposable
private fun fallbackString(@StringRes id: Int, args: Array<out Any>): String {
    val resources = LocalContext.current.resources
    return if (args.isEmpty()) resources.getString(id) else resources.getString(id, *args)
}
