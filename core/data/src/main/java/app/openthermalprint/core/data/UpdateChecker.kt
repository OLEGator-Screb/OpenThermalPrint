package app.openthermalprint.core.data

import android.content.Context
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** A GitHub release that is newer than the installed app. */
@Serializable
data class AvailableUpdate(
    val version: String,
    val name: String,
    val releaseUrl: String,
    val downloadUrl: String,
)

sealed interface UpdateCheckResult {
    data class Available(val update: AvailableUpdate) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data class Failed(val reason: String? = null) : UpdateCheckResult
}

/**
 * Checks the public GitHub Releases feed for a newer OpenThermalPrint build.
 *
 * Automatic checks are throttled to one request per day. The latest result is cached so the
 * UI can keep showing an available update while the app is offline. The check is completely
 * optional and only talks to `api.github.com`; no account or token is used.
 */
class UpdateChecker(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun check(force: Boolean = false): UpdateCheckResult {
        val now = System.currentTimeMillis()
        val lastCheck = prefs.getLong(KEY_LAST_CHECK, 0L)
        if (!force && now - lastCheck in 0 until CHECK_INTERVAL_MS) {
            return cachedUpdate()?.let(UpdateCheckResult::Available) ?: UpdateCheckResult.UpToDate
        }

        return withContext(Dispatchers.IO) {
            try {
                val release = fetchLatestRelease()
                prefs.edit().putLong(KEY_LAST_CHECK, now).apply()
                val update = release.toAvailableUpdate()
                if (update != null && isNewerVersion(update.version, currentVersionName())) {
                    prefs.edit()
                        .putString(KEY_CACHED_UPDATE, json.encodeToString(update))
                        .apply()
                    UpdateCheckResult.Available(update)
                } else {
                    prefs.edit().remove(KEY_CACHED_UPDATE).apply()
                    UpdateCheckResult.UpToDate
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Do not retry on every launch while the network is down.
                prefs.edit().putLong(KEY_LAST_CHECK, now).apply()
                cachedUpdate()?.let(UpdateCheckResult::Available)
                    ?: UpdateCheckResult.Failed(e.message)
            }
        }
    }

    fun cachedUpdate(): AvailableUpdate? =
        prefs.getString(KEY_CACHED_UPDATE, null)?.let { raw ->
            runCatching { json.decodeFromString<AvailableUpdate>(raw) }.getOrNull()
        }

    /** Remembers that the user chose "Later" for this version so the launch dialog stays quiet. */
    fun dismiss(version: String) {
        prefs.edit().putString(KEY_DISMISSED_VERSION, version).apply()
    }

    fun isDismissed(version: String): Boolean =
        prefs.getString(KEY_DISMISSED_VERSION, null) == version

    private fun fetchLatestRelease(): ReleaseDto {
        val connection = (URL(RELEASE_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "OpenThermalPrint/${currentVersionName()}")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                throw IOException("GitHub returned HTTP $code")
            }
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return json.decodeFromString<ReleaseDto>(body)
        } finally {
            connection.disconnect()
        }
    }

    private fun currentVersionName(): String = runCatching {
        appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName
    }.getOrNull().orEmpty().ifBlank { "0" }

    private fun ReleaseDto.toAvailableUpdate(): AvailableUpdate? {
        val version = tag_name.trim().removePrefix("v").removePrefix("V")
        if (version.isBlank()) return null
        val apk = assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
        val fallbackUrl = html_url.ifBlank { RELEASES_PAGE }
        return AvailableUpdate(
            version = version,
            name = name?.takeIf { it.isNotBlank() } ?: "OpenThermalPrint $version",
            releaseUrl = fallbackUrl,
            downloadUrl = apk?.browser_download_url?.takeIf { it.isNotBlank() } ?: fallbackUrl,
        )
    }

    @Serializable
    private data class ReleaseDto(
        val tag_name: String = "",
        val name: String? = null,
        val html_url: String = "",
        val assets: List<AssetDto> = emptyList(),
    )

    @Serializable
    private data class AssetDto(
        val name: String = "",
        val browser_download_url: String = "",
    )

    companion object {
        private const val RELEASE_API =
            "https://api.github.com/repos/OLEGator-Screb/OpenThermalPrint/releases/latest"
        private const val RELEASES_PAGE =
            "https://github.com/OLEGator-Screb/OpenThermalPrint/releases/latest"
        private const val CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000
        private const val TIMEOUT_MS = 10_000
        private const val PREFS_NAME = "openthermalprint_updates"
        private const val KEY_LAST_CHECK = "last_check_ms"
        private const val KEY_CACHED_UPDATE = "cached_update"
        private const val KEY_DISMISSED_VERSION = "dismissed_version"
    }
}

/** Numeric, segment-by-segment version comparison. Pre-release suffixes are ignored. */
internal fun isNewerVersion(candidate: String, current: String): Boolean {
    val candidateParts = versionParts(candidate)
    val currentParts = versionParts(current)
    val size = maxOf(candidateParts.size, currentParts.size)
    for (index in 0 until size) {
        val left = candidateParts.getOrElse(index) { 0 }
        val right = currentParts.getOrElse(index) { 0 }
        if (left != right) return left > right
    }
    return false
}

private fun versionParts(value: String): List<Int> =
    value.trim()
        .removePrefix("v")
        .removePrefix("V")
        .substringBefore('-')
        .substringBefore('+')
        .split('.')
        .map { part -> part.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
