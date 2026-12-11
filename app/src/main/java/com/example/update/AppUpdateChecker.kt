package com.example.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.os.Build
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest
import android.provider.Settings
import com.example.BuildConfig
import com.example.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import android.os.SystemClock
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val releaseNotes: String,
    val sha256: String = ""
)

data class UpdateDownloadProgress(val downloadedBytes: Long, val totalBytes: Long?, val verifying: Boolean = false) {
    val fraction: Float? get() = totalBytes?.takeIf { it > 0 }?.let { (downloadedBytes.toDouble() / it).coerceIn(0.0, 1.0).toFloat() }
}

object AppUpdateChecker {
    private const val TAG = "AppUpdateChecker"
    const val DEFAULT_VERCEL_URL = "https://sk-mobile-shoppy-live.vercel.app"
    private const val VERSION_MANIFEST_PATH = "/app-version.json"
    private const val DEFAULT_APK_PATH = "/sk-mobile-release.apk"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followSslRedirects(false)
            .build()
    }

    fun getConfiguredBaseUrl(context: Context): String {
        val raw = try {
            context.getString(R.string.app_update_base_url)
        } catch (_: Exception) {
            DEFAULT_VERCEL_URL
        }.trim().trimEnd('/')

        return if (raw == DEFAULT_VERCEL_URL) {
            raw
        } else {
            DEFAULT_VERCEL_URL
        }
    }

    internal fun trustedApkUrl(staging: Boolean, versionCode: Int, url: String): Boolean {
        if (versionCode <= 0) return false
        val root = "https://github.com/patelw401-dot/sk-mobile-shoppy-electronics/releases/download/"
        return url == if (staging) "${root}staging-$versionCode/staging.apk" else "${root}v1.0.$versionCode/sk-mobile-release.apk"
    }

    suspend fun checkForUpdate(context: Context): AppUpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val baseUrl = getConfiguredBaseUrl(context)
            val staging = BuildConfig.STAGING_ORDER_API.isNotBlank()
            val manifestUrl = if (staging) "https://github.com/patelw401-dot/sk-mobile-shoppy-electronics/releases/download/staging-update/app-version.json?ts=${System.currentTimeMillis()}" else "https://github.com/patelw401-dot/sk-mobile-shoppy-electronics/releases/download/production-update/app-version.json?ts=${System.currentTimeMillis()}"
            val request = Request.Builder()
                .url(manifestUrl)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("Accept", "application/json")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.d(TAG, "Update check returned HTTP ${response.code}")
                    return@withContext null
                }

                val body = response.body?.string()?.trim()
                if (body.isNullOrBlank()) return@withContext null

                val json = JSONObject(body)
                val remoteVersionCode = json.optInt("versionCode", 0)
                val rawVersionName = json.optString("versionName", "").trim()
                val rawApkPath = json.optString("apkPath", DEFAULT_APK_PATH).trim().ifBlank { DEFAULT_APK_PATH }
                val releaseNotes = json.optString(
                    "releaseNotes",
                    "New features and improvements are available."
                ).trim().ifBlank { "New features and improvements are available." }

                if (remoteVersionCode <= BuildConfig.VERSION_CODE || rawVersionName.isBlank()) {
                    return@withContext null
                }

                val normalizedVersionName = rawVersionName.removePrefix("v").removePrefix("V")
                val resolvedApkUrl = when {
                    rawApkPath.startsWith("https://", ignoreCase = true) -> rawApkPath
                    rawApkPath.startsWith("/") -> "$baseUrl$rawApkPath"
                    else -> "$baseUrl/$rawApkPath"
                }

                if (!trustedApkUrl(staging, remoteVersionCode, resolvedApkUrl)) return@withContext null

                val sha256 = json.optString("sha256", "").lowercase()
                if (!validChecksum(sha256)) return@withContext null
                AppUpdateInfo(
                    versionCode = remoteVersionCode,
                    versionName = normalizedVersionName,
                    apkUrl = resolvedApkUrl,
                    releaseNotes = releaseNotes,
                    sha256 = sha256
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Update check skipped: ${e.message}")
            null
        }
    }

    internal fun validChecksum(value: String): Boolean = value.matches(Regex("[0-9a-f]{64}"))

    internal fun checksumMatches(expected: String, actual: ByteArray): Boolean =
        validChecksum(expected) && expected == actual.joinToString("") { "%02x".format(it.toInt() and 255) }

    @Suppress("DEPRECATION")
    suspend fun downloadVerifiedUpdate(
        context: Context,
        info: AppUpdateInfo,
        onProgress: (UpdateDownloadProgress) -> Unit = {}
    ): String {
        val staging = BuildConfig.STAGING_ORDER_API.isNotBlank()
        if (!trustedApkUrl(staging, info.versionCode, info.apkUrl) ||
            info.versionCode <= BuildConfig.VERSION_CODE || !validChecksum(info.sha256)) return "Invalid update"
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            return try {
                context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "Allow installation for this app, then tap Update Now again."
            } catch (_: Exception) {
                "Installation permission is unavailable. Check Android settings and retry."
            }
        }
        val dir = File(context.cacheDir, "verified-updates")
        var file: File? = null
        try {
            val verified = withContext(Dispatchers.IO) {
                dir.mkdirs()
                val apk = File.createTempFile("update-", ".apk", dir)
                file = apk
                val digest = MessageDigest.getInstance("SHA-256")
                httpClient.newCall(Request.Builder().url(info.apkUrl).build()).execute().use { response ->
                    check(response.isSuccessful)
                    val body = response.body ?: error("Empty APK")
                    val contentLength = body.contentLength().takeIf { it > 0L }
                    check(contentLength == null || contentLength <= 150L * 1024 * 1024)
                    var total = 0L
                    var lastProgressAt = 0L
                    withContext(Dispatchers.Main) { onProgress(UpdateDownloadProgress(0L, contentLength)) }
                    body.byteStream().use { input ->
                        apk.outputStream().use { output ->
                            val buffer = ByteArray(65536)
                            while (true) {
                                ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                total += n
                                check(total <= 150L * 1024 * 1024)
                                digest.update(buffer, 0, n)
                                output.write(buffer, 0, n)
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastProgressAt >= 200L) {
                                    lastProgressAt = now
                                    withContext(Dispatchers.Main) { onProgress(UpdateDownloadProgress(total, contentLength)) }
                                }
                            }
                        }
                    }
                    check(contentLength == null || total == contentLength)
                    withContext(Dispatchers.Main) { onProgress(UpdateDownloadProgress(total, contentLength, verifying = true)) }
                }
                ensureActive()
                check(checksumMatches(info.sha256, digest.digest()))
                val pm = context.packageManager
                val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
                val archive = pm.getPackageArchiveInfo(apk.absolutePath, flags) ?: error("Invalid APK")
                val installed = pm.getPackageInfo(context.packageName, flags)
                check(archive.packageName == context.packageName)
                val version = if (Build.VERSION.SDK_INT >= 28) archive.longVersionCode else archive.versionCode.toLong()
                check(version == info.versionCode.toLong())
                val incoming = if (Build.VERSION.SDK_INT >= 28) archive.signingInfo?.apkContentsSigners else archive.signatures
                val current = if (Build.VERSION.SDK_INT >= 28) installed.signingInfo?.apkContentsSigners else installed.signatures
                check(!incoming.isNullOrEmpty() && !current.isNullOrEmpty() &&
                    incoming.map { it.toCharsString() }.toSet() == current.map { it.toCharsString() }.toSet())
                apk
            }
            val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", verified)
            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
            return "Verified update ready to install"
        } catch (e: CancellationException) {
            file?.delete()
            throw e
        } catch (e: Exception) {
            file?.delete()
            return "Update verification or download failed. Installation blocked."
        }
    }

    fun openApkDownload(context: Context, apkUrl: String): Boolean {
        val staging = BuildConfig.STAGING_ORDER_API.isNotBlank()
        val pattern = if (staging) Regex("staging-([0-9]+)/staging\\.apk$") else Regex("v1\\.0\\.([0-9]+)/sk-mobile-release\\.apk$")
        val version = pattern.find(apkUrl)?.groupValues?.get(1)?.toIntOrNull() ?: return false
        if (version <= BuildConfig.VERSION_CODE || !trustedApkUrl(staging, version, apkUrl)) return false
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not launch APK download URL: ${e.message}")
            false
        }
    }
}