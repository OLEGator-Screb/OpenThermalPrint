package app.openthermalprint.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.openthermalprint.BuildConfig
import app.openthermalprint.R
import app.openthermalprint.core.designsystem.AccentColor
import app.openthermalprint.core.designsystem.AnimationSpeed
import app.openthermalprint.core.designsystem.LocalMotion
import app.openthermalprint.core.designsystem.ThemeMode
import app.openthermalprint.core.haptics.HapticEvent
import app.openthermalprint.core.haptics.HapticIntensity
import app.openthermalprint.core.haptics.LocalHaptics
import app.openthermalprint.core.i18n.LocalStrings
import app.openthermalprint.core.i18n.resolveWith
import app.openthermalprint.core.i18n.tr
import app.openthermalprint.core.model.BatteryDisplay
import app.openthermalprint.data.UiSettings
import app.openthermalprint.feature.history.HistoryScreen
import app.openthermalprint.feature.plugins.LabelsScreen
import app.openthermalprint.feature.plugins.PluginCatalogScreen
import app.openthermalprint.feature.plugins.PluginsScreen
import app.openthermalprint.feature.print.PrintScreen
import app.openthermalprint.feature.printers.PrintersScreen
import app.openthermalprint.feature.settings.LanguagesScreen
import app.openthermalprint.feature.settings.SettingsScreen
import app.openthermalprint.navigation.HistoryRoute
import app.openthermalprint.navigation.LabelsRoute
import app.openthermalprint.navigation.LanguagesRoute
import app.openthermalprint.navigation.PluginCatalogRoute
import app.openthermalprint.navigation.PluginsRoute
import app.openthermalprint.navigation.PrintRoute
import app.openthermalprint.navigation.PrintersRoute
import app.openthermalprint.navigation.SettingsRoute
import app.openthermalprint.navigation.TopLevelDestination
import kotlinx.coroutines.launch

/**
 * App shell: Scaffold + Material 3 NavigationBar + type-safe NavHost.
 * Features only receive callbacks; all cross-feature navigation lives here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpenThermalPrintRoot(
    state: UiSettings,
    languageLabel: String,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onAccentChange: (AccentColor) -> Unit,
    onAnimationSpeedChange: (AnimationSpeed) -> Unit,
    onHapticsIntensityChange: (HapticIntensity) -> Unit,
    onLanguageChange: (String) -> Unit,
    onBatteryDisplayChange: (BatteryDisplay) -> Unit,
    autoUpdateCheck: Boolean,
    onAutoUpdateCheckChange: (Boolean) -> Unit,
    feedbackPromptEnabled: Boolean,
    onFeedbackPromptChange: (Boolean) -> Unit,
    onOpenWizard: () -> Unit,
    feedbackViewModel: FeedbackViewModel = hiltViewModel(),
) {
    val navController = rememberNavController()
    val haptics = LocalHaptics.current
    val motion = LocalMotion.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val feedbackPrompt by feedbackViewModel.prompt.collectAsStateWithLifecycle()
    val feedbackSending by feedbackViewModel.sending.collectAsStateWithLifecycle()
    val feedbackModels by feedbackViewModel.printerModels.collectAsStateWithLifecycle()
    val strings = LocalStrings.current
    val resources = LocalContext.current.resources
    LaunchedEffect(feedbackViewModel) {
        feedbackViewModel.messages.collect { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message.resolveWith(resources, strings))
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val isSettings = currentDestination?.hasRoute(SettingsRoute::class) == true
    val isLanguages = currentDestination?.hasRoute(LanguagesRoute::class) == true
    val isPluginCatalog = currentDestination?.hasRoute(PluginCatalogRoute::class) == true
    val isChildScreen = isSettings || isLanguages || isPluginCatalog

    val currentTab = TopLevelDestination.entries.firstOrNull { dest ->
        currentDestination?.hierarchy?.any { it.hasRoute(dest.route::class) } == true
    }

    fun showMessage(message: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (isChildScreen) {
                TopAppBar(
                    title = {
                        Text(
                            when {
                                isLanguages -> tr(R.string.title_languages)
                                isPluginCatalog -> tr(R.string.title_plugin_catalog)
                                else -> tr(R.string.title_settings)
                            },
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                haptics.perform(HapticEvent.Pick)
                                navController.navigateUp()
                            },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = tr(R.string.cd_back),
                            )
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text(tr((currentTab ?: TopLevelDestination.PRINTERS).titleRes)) },
                    actions = {
                        IconButton(
                            onClick = {
                                haptics.perform(HapticEvent.Pick)
                                navController.navigate(SettingsRoute)
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = tr(R.string.cd_settings),
                            )
                        }
                    },
                )
            }
        },
        bottomBar = {
            if (!isChildScreen) {
                NavigationBar {
                    TopLevelDestination.entries.forEach { dest ->
                        val selected = currentDestination?.hierarchy?.any {
                            it.hasRoute(dest.route::class)
                        } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                haptics.perform(HapticEvent.Pick)
                                if (!selected) {
                                    navController.navigate(dest.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) dest.selectedIcon else dest.icon,
                                    contentDescription = null,
                                )
                            },
                            label = { Text(tr(dest.titleRes)) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = PrintersRoute,
            modifier = Modifier.padding(innerPadding),
            enterTransition = {
                slideInHorizontally(
                    animationSpec = tween(motion.duration(TRANSITION_MS)),
                    initialOffsetX = { it / 10 },
                ) + fadeIn(tween(motion.duration(TRANSITION_MS)))
            },
            exitTransition = { fadeOut(tween(motion.duration(TRANSITION_EXIT_MS))) },
            popEnterTransition = { fadeIn(tween(motion.duration(TRANSITION_EXIT_MS))) },
            popExitTransition = {
                slideOutHorizontally(
                    animationSpec = tween(motion.duration(TRANSITION_MS)),
                    targetOffsetX = { it / 10 },
                ) + fadeOut(tween(motion.duration(TRANSITION_MS)))
            },
        ) {
            composable<PrintersRoute> {
                PrintersScreen(batteryDisplay = state.batteryDisplay)
            }
            composable<PrintRoute> {
                PrintScreen(
                    batteryDisplay = state.batteryDisplay,
                    onOpenPrinters = {
                        haptics.perform(HapticEvent.Pick)
                        navController.navigate(PrintersRoute) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }
            composable<LabelsRoute> {
                LabelsScreen()
            }
            composable<PluginCatalogRoute> {
                PluginCatalogScreen()
            }
            composable<PluginsRoute> {
                PluginsScreen(
                    onOpenCatalog = {
                        haptics.perform(HapticEvent.Pick)
                        navController.navigate(PluginCatalogRoute)
                    },
                )
            }
            composable<HistoryRoute> {
                HistoryScreen()
            }
            composable<SettingsRoute> {
                SettingsScreen(
                    themeMode = state.themeMode,
                    onThemeModeChange = onThemeModeChange,
                    dynamicColor = state.dynamicColor,
                    onDynamicColorChange = onDynamicColorChange,
                    accent = state.accent,
                    onAccentChange = onAccentChange,
                    batteryDisplay = state.batteryDisplay,
                    onBatteryDisplayChange = onBatteryDisplayChange,
                    hapticsIntensity = state.hapticsIntensity,
                    onHapticsIntensityChange = onHapticsIntensityChange,
                    animationSpeed = state.animationSpeed,
                    onAnimationSpeedChange = onAnimationSpeedChange,
                    languageLabel = languageLabel,
                    onOpenLanguages = {
                        haptics.perform(HapticEvent.Pick)
                        navController.navigate(LanguagesRoute)
                    },
                    onOpenWizard = onOpenWizard,
                    appVersion = BuildConfig.VERSION_NAME,
                    autoUpdateCheck = autoUpdateCheck,
                    onAutoUpdateCheckChange = onAutoUpdateCheckChange,
                    feedbackPromptEnabled = feedbackPromptEnabled,
                    onFeedbackPromptChange = onFeedbackPromptChange,
                    onSendFeedback = {
                        haptics.perform(HapticEvent.Pick)
                        feedbackViewModel.openManualPrompt()
                    },
                )
            }
            composable<LanguagesRoute> {
                LanguagesScreen(
                    language = state.language,
                    onLanguageChange = onLanguageChange,
                )
            }
        }
        }
        AnimatedVisibility(
            visible = feedbackPrompt != null,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    bottom = if (isChildScreen) 16.dp else 88.dp,
                ),
        ) {
            feedbackPrompt?.let { prompt ->
                FeedbackPromptCard(
                    prompt = prompt,
                    printerModels = feedbackModels,
                    sending = feedbackSending,
                    onAnswer = feedbackViewModel::submit,
                    onModelChange = feedbackViewModel::selectModel,
                    onDismiss = feedbackViewModel::dismiss,
                )
            }
        }
    }
}

private const val TRANSITION_MS = 240
private const val TRANSITION_EXIT_MS = 140
