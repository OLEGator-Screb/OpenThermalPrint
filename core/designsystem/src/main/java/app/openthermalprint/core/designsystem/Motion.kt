package app.openthermalprint.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * In-app animation speed. [durationScale] multiplies animation durations, so smaller means
 * faster. [OFF] turns custom transitions into instant switches.
 */
enum class AnimationSpeed(val durationScale: Float) {
    OFF(0f),
    SLOW(1.4f),
    NORMAL(1f),
    FAST(0.55f),
}

/** Scales animation durations with the user's animation speed setting. */
class Motion(val speed: AnimationSpeed) {
    val enabled: Boolean get() = speed != AnimationSpeed.OFF

    fun duration(baseMs: Int): Int =
        if (speed == AnimationSpeed.OFF) 0 else (baseMs * speed.durationScale).toInt().coerceAtLeast(1)
}

val LocalMotion = staticCompositionLocalOf { Motion(AnimationSpeed.NORMAL) }

@Composable
fun ProvideMotion(speed: AnimationSpeed, content: @Composable () -> Unit) {
    val motion = remember(speed) { Motion(speed) }
    CompositionLocalProvider(LocalMotion provides motion, content = content)
}
