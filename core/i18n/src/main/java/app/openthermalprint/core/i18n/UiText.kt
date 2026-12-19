package app.openthermalprint.core.i18n

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable

/**
 * User-facing text produced outside composition (ViewModels, repositories).
 * Resolve it in the UI with [resolve] (composable) or [resolveWith] (coroutines).
 */
data class UiText(
    @StringRes val resId: Int? = null,
    val raw: String? = null,
    val args: List<Any> = emptyList(),
) {
    companion object {
        fun res(@StringRes id: Int, vararg args: Any): UiText = UiText(resId = id, args = args.toList())

        fun raw(text: String?): UiText = UiText(raw = text)
    }
}

@Composable
@ReadOnlyComposable
fun UiText.resolve(): String {
    val id = resId ?: return raw.orEmpty()
    return tr(id, *args.toTypedArray())
}

/** Non-composable resolution for coroutine scopes such as snackbar collectors. */
fun UiText.resolveWith(resources: Resources, strings: Strings?): String {
    val id = resId ?: return raw.orEmpty()
    val list = args.toTypedArray()
    if (strings != null) return strings.get(id, *list)
    return if (list.isEmpty()) resources.getString(id) else resources.getString(id, *list)
}
