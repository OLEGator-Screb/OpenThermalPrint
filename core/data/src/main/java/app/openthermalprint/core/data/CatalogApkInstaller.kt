package app.openthermalprint.core.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import app.openthermalprint.core.logging.AppLog
import java.io.File

/**
 * Prepares downloaded APK plugins for Android's package installer.
 *
 * Before the installer is opened the APK must be parseable, its package name must match the
 * catalog entry, and its signing certificate SHA-256 must match the fingerprint pinned in the
 * index. The file is exposed through the app's FileProvider only for that single intent.
 */
class CatalogApkInstaller(context: Context) {

    private val appContext = context.applicationContext

    /**
     * Writes [bytes] into the app cache, verifies package name and signer certificate, and
     * returns the APK file ready for [installIntent]. Must not run on the main thread.
     */
    fun prepare(bytes: ByteArray, entry: PluginCatalogEntry): Result<File> = runCatching {
        require(entry.isApk) { "Entry is not an APK plugin" }
        require(entry.packageName.isNotBlank()) { "Catalog entry has no package name" }
        val expectedSigner = entry.signerSha256.trim().lowercase()
        require(expectedSigner.isNotEmpty()) {
            "Catalog entry has no signing certificate fingerprint"
        }

        val dir = File(appContext.cacheDir, CACHE_DIR).apply { mkdirs() }
        val file = File(dir, "${safeName(entry.id)}-${safeName(entry.version)}.apk")
        file.writeBytes(bytes)

        val info = readArchiveInfo(file)
            ?: error("Downloaded file is not a valid APK")
        check(info.packageName == entry.packageName) {
            "APK package '${info.packageName}' does not match '${entry.packageName}'"
        }
        val signers = signingCertificates(info)
            ?: error("Downloaded APK is not signed")
        check(signers.size == 1) {
            "Downloaded APK has multiple signing certificates"
        }
        val actualSigner = signerSha256(signers.single())
        check(actualSigner == expectedSigner) {
            "APK signing certificate ${actualSigner.take(16)}… does not match the catalog " +
                "fingerprint ${expectedSigner.take(16)}…"
        }
        AppLog.i(
            "Catalog",
            "APK ready to install: ${entry.packageName} v${entry.version} " +
                "signer=${actualSigner.take(16)}…",
        )
        file
    }

    /** True when the app may ask the system installer to install APKs. */
    fun canInstallPackages(): Boolean =
        appContext.packageManager.canRequestPackageInstalls()

    /** Settings screen where the user allows this app to install unknown apps. */
    fun unknownSourcesSettingsIntent(): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${appContext.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Intent that hands the verified APK to the system package installer. */
    fun installIntent(file: File): Intent {
        val uri = FileProvider.getUriForFile(
            appContext,
            appContext.packageName + PROVIDER_SUFFIX,
            file,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            clipData = ClipData.newRawUri("OpenThermalPrint plugin", uri)
        }
    }

    private fun readArchiveInfo(file: File): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        return appContext.packageManager.getPackageArchiveInfo(file.absolutePath, flags)
    }

    private fun signingCertificates(info: PackageInfo): Array<Signature>? {
        val certificates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        }
        return certificates?.takeIf { it.isNotEmpty() }
    }

    private fun signerSha256(certificate: Signature): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(certificate.toByteArray())
        return digest.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
    }

    private fun safeName(value: String): String =
        value.replace(Regex("[^A-Za-z0-9._-]"), "_").take(64).ifBlank { "entry" }

    private companion object {
        const val PROVIDER_SUFFIX = ".logprovider"
        const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        const val CACHE_DIR = "catalog_apks"
    }
}
