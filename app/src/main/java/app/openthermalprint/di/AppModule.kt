package app.openthermalprint.di

import android.content.Context
import app.openthermalprint.core.data.CatalogApkInstaller
import app.openthermalprint.core.data.CatalogRepository
import app.openthermalprint.core.data.EditorInsertBridge
import app.openthermalprint.core.data.FeedbackRepository
import app.openthermalprint.core.data.FontRepository
import app.openthermalprint.core.data.OpenThermalPrintSettings
import app.openthermalprint.core.data.InkPluginRepository
import app.openthermalprint.core.data.LabelRepository
import app.openthermalprint.core.data.PluginRepository
import app.openthermalprint.core.data.PrintJobRepository
import app.openthermalprint.core.data.PrinterRepository
import app.openthermalprint.core.data.TemplateRepository
import app.openthermalprint.core.data.TranslationRepository
import app.openthermalprint.core.data.UpdateChecker
import app.openthermalprint.core.haptics.AndroidHaptics
import app.openthermalprint.core.haptics.Haptics
import app.openthermalprint.core.printing.ApkPluginHost
import app.openthermalprint.core.printing.BluetoothScanner
import app.openthermalprint.core.printing.LabelRenderer
import app.openthermalprint.core.printing.PrintDispatcher
import app.openthermalprint.core.printing.PrintEngine
import app.openthermalprint.core.printing.PrinterStatusReader
import app.openthermalprint.print.ServicePrintDispatcher
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideHaptics(@ApplicationContext context: Context): Haptics = AndroidHaptics(context)

    @Provides
    @Singleton
    fun provideSettings(@ApplicationContext context: Context): OpenThermalPrintSettings =
        OpenThermalPrintSettings(context)

    @Provides
    @Singleton
    fun provideUpdateChecker(@ApplicationContext context: Context): UpdateChecker =
        UpdateChecker(context)

    @Provides
    @Singleton
    fun provideFeedbackRepository(
        @ApplicationContext context: Context,
        settings: OpenThermalPrintSettings,
    ): FeedbackRepository = FeedbackRepository(context, settings)

    @Provides
    @Singleton
    fun providePrinterRepository(@ApplicationContext context: Context): PrinterRepository =
        PrinterRepository(context)

    @Provides
    @Singleton
    fun provideTranslationRepository(@ApplicationContext context: Context): TranslationRepository =
        TranslationRepository(context)

    @Provides
    @Singleton
    fun provideLabelRepository(@ApplicationContext context: Context): LabelRepository =
        LabelRepository(context)

    @Provides
    @Singleton
    fun provideFontRepository(@ApplicationContext context: Context): FontRepository =
        FontRepository(context)

    @Provides
    @Singleton
    fun provideTemplateRepository(
        @ApplicationContext context: Context,
        fontRepository: FontRepository,
    ): TemplateRepository = TemplateRepository(context, fontRepository)

    @Provides
    @Singleton
    fun providePluginRepository(@ApplicationContext context: Context): PluginRepository =
        PluginRepository(context)

    @Provides
    @Singleton
    fun provideInkPluginRepository(@ApplicationContext context: Context): InkPluginRepository =
        InkPluginRepository(context)

    @Provides
    @Singleton
    fun provideApkPluginHost(@ApplicationContext context: Context): ApkPluginHost =
        ApkPluginHost(context)

    @Provides
    @Singleton
    fun provideCatalogRepository(@ApplicationContext context: Context): CatalogRepository =
        CatalogRepository(context)

    @Provides
    @Singleton
    fun provideEditorInsertBridge(): EditorInsertBridge = EditorInsertBridge()

    @Provides
    @Singleton
    fun provideCatalogApkInstaller(@ApplicationContext context: Context): CatalogApkInstaller =
        CatalogApkInstaller(context)

    @Provides
    @Singleton
    fun provideBluetoothScanner(@ApplicationContext context: Context): BluetoothScanner =
        BluetoothScanner(context)

    @Provides
    @Singleton
    fun providePrinterStatusReader(@ApplicationContext context: Context): PrinterStatusReader =
        PrinterStatusReader(context)

    @Provides
    @Singleton
    fun providePrintEngine(
        @ApplicationContext context: Context,
        inkPlugins: InkPluginRepository,
        apkPlugins: ApkPluginHost,
    ): PrintEngine = PrintEngine(context, inkPlugins, apkPlugins)

    @Provides
    @Singleton
    fun provideLabelRenderer(@ApplicationContext context: Context): LabelRenderer =
        LabelRenderer(context)

    @Provides
    @Singleton
    fun providePrintJobRepository(@ApplicationContext context: Context): PrintJobRepository =
        PrintJobRepository(context)

    @Provides
    @Singleton
    fun providePrintDispatcher(impl: ServicePrintDispatcher): PrintDispatcher = impl
}
