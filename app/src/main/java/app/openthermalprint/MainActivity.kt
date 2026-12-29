package app.openthermalprint

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.openthermalprint.core.data.AvailableUpdate
import app.openthermalprint.core.data.FeedbackRepository
import app.openthermalprint.core.data.OpenThermalPrintSettings
import app.openthermalprint.core.data.PrinterRepository
import app.openthermalprint.core.data.LANGUAGE_CUSTOM_PREFIX
import app.openthermalprint.core.data.LANGUAGE_ENGLISH
import app.openthermalprint.core.data.LANGUAGE_SYSTEM
import app.openthermalprint.core.data.TranslationRepository
import app.openthermalprint.core.data.UpdateCheckResult
import app.openthermalprint.core.data.UpdateChecker
import app.openthermalprint.core.model.ElementKind
import app.openthermalprint.core.model.LabelDesign
import app.openthermalprint.core.model.PrinterConfig
import app.openthermalprint.core.model.TextElement
import app.openthermalprint.core.printing.PrintContent
import app.openthermalprint.core.printing.PrintDispatcher
import app.openthermalprint.core.designsystem.OpenThermalPrintTheme
import app.openthermalprint.core.designsystem.ProvideMotion
import app.openthermalprint.core.designsystem.ThemeMode
import app.openthermalprint.core.designsystem.isDark
import app.openthermalprint.core.haptics.HapticEvent
import app.openthermalprint.core.haptics.HapticIntensity
import app.openthermalprint.core.haptics.Haptics
import app.openthermalprint.core.haptics.HapticsProvider
import app.openthermalprint.core.i18n.ProvideStrings
import app.openthermalprint.core.i18n.tr
import app.openthermalprint.data.toUiSettings
import app.openthermalprint.feature.settings.OnboardingScreen
import app.openthermalprint.feature.settings.UpdateAvailableDialog
import app.openthermalprint.ui.OpenThermalPrintRoot
import dagger.hilt.android.AndroidEntryPoint
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var haptics: Haptics

    @Inject
    lateinit var settings: OpenThermalPrintSettings

    @Inject
    lateinit var translations: TranslationRepository

    @Inject
    lateinit var printDispatcher: PrintDispatcher

    @Inject
    lateinit var printerRepository: PrinterRepository

    @Inject
    lateinit var updateChecker: UpdateChecker

    @Inject
    lateinit var feedbackRepository: FeedbackRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        printDispatcher.resume()
        handleShare(intent)
        haptics.intensity = settings.state.value.toUiSettings().hapticsIntensity

        setContent {
            val raw by settings.state.collectAsStateWithLifecycle()
            val state = raw.toUiSettings()
            val dark = state.themeMode.isDark()

            // Keep system bar icons readable when the in-app theme differs from the system one.
            LaunchedEffect(dark) {
                val transparent = Color.TRANSPARENT
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(transparent, transparent) { dark },
                    navigationBarStyle = SystemBarStyle.auto(transparent, transparent) { dark },
                )
            }

            LaunchedEffect(state.hapticsIntensity) {
                haptics.intensity = state.hapticsIntensity
            }

            val resources = LocalContext.current.resources
            val installed by translations.installed.collectAsStateWithLifecycle()
            val systemLocale = LocalConfiguration.current.locales.get(0)
            val systemLanguageName = systemLocale.getDisplayName(systemLocale)

            // "System default" follows the device language and uses a bundled pack when one exists.
            val systemPack = installed.firstOrNull {
                it.languageTag.equals(systemLocale.language, ignoreCase = true)
            }
            val effectiveLanguage = remember(state.language, systemPack) {
                if (state.language == LANGUAGE_SYSTEM && systemPack != null) {
                    LANGUAGE_CUSTOM_PREFIX + systemPack.id
                } else {
                    state.language
                }
            }
            val overrides = remember(effectiveLanguage) {
                translations.loadOverrides(effectiveLanguage)
            }

            OpenThermalPrintTheme(
                themeMode = state.themeMode,
                dynamicColor = state.dynamicColor,
                accent = state.accent,
            ) {
                ProvideMotion(state.animationSpeed) {
                    ProvideStrings(resources = resources, overrides = overrides) {
                        val languageLabel = when {
                            state.language == LANGUAGE_SYSTEM ->
                                tr(R.string.language_system_label, systemPack?.name ?: systemLanguageName)
                            state.language == LANGUAGE_ENGLISH -> tr(R.string.language_english_label)
                            else -> installed
                                .firstOrNull { LANGUAGE_CUSTOM_PREFIX + it.id == state.language }
                                ?.name
                                ?: tr(R.string.language_english_label)
                        }

                        HapticsProvider(haptics) {
                            var wizardOverride by rememberSaveable { mutableStateOf(false) }
                            var launchUpdate by remember { mutableStateOf<AvailableUpdate?>(null) }

                            LaunchedEffect(state.wizardCompleted, state.autoUpdateCheck) {
                                if (state.wizardCompleted && state.autoUpdateCheck) {
                                    val result = updateChecker.check()
                                    if (result is UpdateCheckResult.Available &&
                                        !updateChecker.isDismissed(result.update.version)
                                    ) {
                                        launchUpdate = result.update
                                    }
                                }
                            }

                            if (wizardOverride || !state.wizardCompleted) {
                                OnboardingScreen(
                                    themeMode = state.themeMode,
                                    onThemeModeChange = { settings.setTheme(it.name) },
                                    dynamicColor = state.dynamicColor,
                                    onDynamicColorChange = settings::setDynamicColor,
                                    accent = state.accent,
                                    onAccentChange = { accent ->
                                        settings.setAccent(accent.name)
                                        if (state.dynamicColor) settings.setDynamicColor(false)
                                    },
                                    animationSpeed = state.animationSpeed,
                                    onAnimationSpeedChange = { settings.setAnimation(it.name) },
                                    hapticIntensity = state.hapticsIntensity,
                                    onHapticIntensityChange = { intensity ->
                                        settings.setHaptics(intensity.name)
                                        haptics.intensity = intensity
                                    },
                                    autoUpdateCheck = state.autoUpdateCheck,
                                    onAutoUpdateCheckChange = settings::setAutoUpdateCheck,
                                    onFinished = { wizardOverride = false },
                                )
                            } else {
                                OpenThermalPrintRoot(
                                    state = state,
                                    languageLabel = languageLabel,
                                    onThemeModeChange = { settings.setTheme(it.name) },
                                    onDynamicColorChange = settings::setDynamicColor,
                                    onAccentChange = { accent ->
                                        settings.setAccent(accent.name)
                                        // An explicit accent only has an effect without wallpaper colors.
                                        if (state.dynamicColor) settings.setDynamicColor(false)
                                    },
                                    onAnimationSpeedChange = { settings.setAnimation(it.name) },
                                    onHapticsIntensityChange = { intensity ->
                                        settings.setHaptics(intensity.name)
                                        haptics.intensity = intensity
                                        if (intensity != HapticIntensity.OFF) {
                                            // Let the user feel the chosen strength right away.
                                            haptics.perform(HapticEvent.Success)
                                        }
                                    },
                                    onLanguageChange = settings::setLanguage,
                                    onBatteryDisplayChange = { settings.setBatteryDisplay(it.name) },
                                    autoUpdateCheck = state.autoUpdateCheck,
                                    onAutoUpdateCheckChange = settings::setAutoUpdateCheck,
                                    feedbackPromptEnabled = state.feedbackPrompt,
                                    onFeedbackPromptChange = { enabled ->
                                        settings.setFeedbackPrompt(enabled)
                                        if (!enabled) feedbackRepository.dismissPrompt()
                                    },
                                    onOpenWizard = { wizardOverride = true },
                                )
                            }

                            launchUpdate?.let { update ->
                                UpdateAvailableDialog(
                                    update = update,
                                    onDismiss = {
                                        updateChecker.dismiss(update.version)
                                        launchUpdate = null
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    /** Share-target: print shared text or an image on the first saved printer. */
    private fun handleShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val printer = printerRepository.printers.value.firstOrNull()
        val type = intent.type.orEmpty()
        if (printer == null) {
            Toast.makeText(this, getString(R.string.share_no_printer), Toast.LENGTH_LONG).show()
            return
        }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim()
        val stream = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        if (type.startsWith("image/") && stream != null) {
            lifecycleScope.launch {
                val path = withContext(Dispatchers.IO) { copySharedImage(stream) }
                if (path != null) {
                    val design = LabelDesign(
                        elements = listOf(
                            TextElement(
                                id = "shared-image",
                                kind = ElementKind.IMAGE,
                                imagePath = path,
                                widthDots = printer.labelWidthDots,
                            ),
                        ),
                    )
                    printDispatcher.submit(printer, PrintContent.Label(design))
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.share_queued, printer.name),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        } else if (!text.isNullOrBlank()) {
            printDispatcher.submit(printer, PrintContent.Text(text))
            Toast.makeText(
                this,
                getString(R.string.share_queued, printer.name),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    private fun copySharedImage(uri: Uri): String? = runCatching {
        val dir = File(filesDir, "shared_images").apply { mkdirs() }
        val file = File(dir, "shared-${System.currentTimeMillis()}.img")
        contentResolver.openInputStream(uri)?.use { input ->
            file.outputStream().use { output -> input.copyTo(output) }
        } ?: return null
        file.absolutePath
    }.getOrNull()
}
