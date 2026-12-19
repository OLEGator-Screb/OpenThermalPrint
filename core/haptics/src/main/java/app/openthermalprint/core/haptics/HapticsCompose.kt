package app.openthermalprint.core.haptics

import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed

/** Provides [Haptics] to the composable tree. Defaults to [NoOpHaptics] (previews, tests). */
val LocalHaptics = staticCompositionLocalOf<Haptics> { NoOpHaptics }

@Composable
fun HapticsProvider(haptics: Haptics, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalHaptics provides haptics, content = content)
}

/** Clickable modifier that plays [event] right before invoking [onClick]. */
fun Modifier.hapticClick(
    event: HapticEvent = HapticEvent.Pick,
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier = composed {
    val haptics = LocalHaptics.current
    clickable(enabled = enabled) {
        haptics.perform(event)
        onClick()
    }
}
