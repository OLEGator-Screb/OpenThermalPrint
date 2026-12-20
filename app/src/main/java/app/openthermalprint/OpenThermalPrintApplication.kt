package app.openthermalprint

import android.app.Application
import app.openthermalprint.core.logging.AppLog
import app.openthermalprint.core.logging.LogExporter
import app.openthermalprint.core.data.TranslationRepository
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class OpenThermalPrintApplication : Application() {

    @Inject
    lateinit var translations: TranslationRepository

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        AppLog.i(
            "Application",
            "Session start; " + LogExporter.appMetadata(this).replace("\n", "; "),
        )
        val previousCrashHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            AppLog.e("Crash", "Uncaught exception on thread=${thread.name}", error)
            previousCrashHandler?.uncaughtException(thread, error)
        }
        // Bundled packs are copied once; after that they belong to the user.
        translations.installBundledPacks()
        AppLog.i("Application", "Bundled translation packs checked")
    }
}
