package app.openthermalprint.core.haptics

/**
 * Single entry point for haptic feedback.
 * Features must depend on this interface (via [LocalHaptics]), never on [android.os.Vibrator] directly.
 */
interface Haptics {
    var intensity: HapticIntensity

    fun perform(event: HapticEvent)
}

/** Safe default for previews and tests. */
object NoOpHaptics : Haptics {
    override var intensity: HapticIntensity = HapticIntensity.OFF
    override fun perform(event: HapticEvent) = Unit
}
