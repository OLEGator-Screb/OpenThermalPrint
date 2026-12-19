package app.openthermalprint.core.haptics

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.roundToInt

/**
 * Android implementation built on [VibrationEffect].
 *
 * - API 29+ (FULL): predefined system effects where they exist, waveform otherwise.
 * - API 26-28 or SUBTLE: amplitude/duration-scaled waveforms.
 * - OFF: does nothing. Devices without a vibrator are handled gracefully.
 */
class AndroidHaptics(context: Context) : Haptics {

    private val vibrator: Vibrator? = resolveVibrator(context.applicationContext)

    @Volatile
    override var intensity: HapticIntensity = HapticIntensity.FULL

    @SuppressLint("MissingPermission") // VIBRATE is a normal permission declared in the manifest.
    override fun perform(event: HapticEvent) {
        val v = vibrator ?: return
        val level = intensity
        if (level == HapticIntensity.OFF) return
        if (!hasVibrator(v)) return

        val pattern = patternFor(event)
        try {
            if (level == HapticIntensity.FULL &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                pattern.predefined != null
            ) {
                v.vibrate(VibrationEffect.createPredefined(pattern.predefined))
                return
            }
            val durationScale = if (level == HapticIntensity.SUBTLE) 0.65f else 1f
            val amplitudeScale = if (level == HapticIntensity.SUBTLE) 0.45f else 1f
            val timings = LongArray(pattern.timings.size) { i ->
                if (i % 2 == 0) pattern.timings[i]
                else (pattern.timings[i] * durationScale).roundToInt().coerceAtLeast(1).toLong()
            }
            val amplitudes = IntArray(pattern.amplitudes.size) { i ->
                (pattern.amplitudes[i] * amplitudeScale).roundToInt().coerceIn(0, 255)
            }
            v.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
        } catch (_: Exception) {
            // Haptics are best-effort: never crash a user action because vibration failed.
        }
    }

    private data class Pattern(
        val timings: LongArray,
        val amplitudes: IntArray,
        val predefined: Int? = null,
    )

    private fun patternFor(event: HapticEvent): Pattern = when (event) {
        HapticEvent.Tap -> Pattern(
            timings = longArrayOf(0, 8),
            amplitudes = intArrayOf(0, 60),
            predefined = VibrationEffect.EFFECT_TICK,
        )
        HapticEvent.Pick -> Pattern(
            timings = longArrayOf(0, 12),
            amplitudes = intArrayOf(0, 120),
            predefined = VibrationEffect.EFFECT_CLICK,
        )
        HapticEvent.Toggle -> Pattern(
            timings = longArrayOf(0, 14),
            amplitudes = intArrayOf(0, 140),
            predefined = VibrationEffect.EFFECT_CLICK,
        )
        HapticEvent.Confirm -> Pattern(
            timings = longArrayOf(0, 16, 40, 22),
            amplitudes = intArrayOf(0, 150, 0, 180),
            predefined = VibrationEffect.EFFECT_DOUBLE_CLICK,
        )
        HapticEvent.LongPress -> Pattern(
            timings = longArrayOf(0, 24),
            amplitudes = intArrayOf(0, 200),
            predefined = VibrationEffect.EFFECT_HEAVY_CLICK,
        )
        HapticEvent.Success -> Pattern(
            timings = longArrayOf(0, 18, 55, 28),
            amplitudes = intArrayOf(0, 160, 0, 200),
        )
        HapticEvent.Warning -> Pattern(
            timings = longArrayOf(0, 26, 70, 22),
            amplitudes = intArrayOf(0, 160, 0, 120),
        )
        HapticEvent.Error -> Pattern(
            timings = longArrayOf(0, 38, 55, 38, 55, 60),
            amplitudes = intArrayOf(0, 230, 0, 230, 0, 255),
        )
        HapticEvent.PrintDone -> Pattern(
            timings = longArrayOf(0, 18, 50, 18, 50, 40),
            amplitudes = intArrayOf(0, 170, 0, 200, 0, 230),
        )
        HapticEvent.PrintFailed -> Pattern(
            timings = longArrayOf(0, 55, 45, 55),
            amplitudes = intArrayOf(0, 220, 0, 220),
        )
    }

    private companion object {
        fun resolveVibrator(context: Context): Vibrator? = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (_: Exception) {
            null
        }

        fun hasVibrator(vibrator: Vibrator): Boolean = try {
            vibrator.hasVibrator()
        } catch (_: Exception) {
            false
        }
    }
}
