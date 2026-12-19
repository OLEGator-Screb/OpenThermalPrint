package app.openthermalprint

import android.app.Application
import app.openthermalprint.core.data.TranslationRepository
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class OpenThermalPrintApplication : Application() {

    @Inject
    lateinit var translations: TranslationRepository

    override fun onCreate() {
        super.onCreate()
        // Bundled packs are copied once; after that they belong to the user.
        translations.installBundledPacks()
    }
}
