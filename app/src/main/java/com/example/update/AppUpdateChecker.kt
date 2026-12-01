package com.example.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.example.BuildConfig
import com.example.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
    val releaseNotes: String
)

object AppUpdateChecker {
    private const val TAG = "AppUpdateChecker"
    const val DEFAULT_VERCEL_URL = "https://sk-mobile-shoppy-live.vercel.app"
    private const val VERSION_MANIFEST_PATH = "/app-version.json"
    private const val DEFAULT_APK_PATH = "/sk-mobile-release.apk"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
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
            val manifestUrl = if (staging) "https://github.com/patelw401-dot/sk-mobile-shoppy-electronics/releases/download/staging-update/app-version.json?ts=${System.currentTimeMillis()}" else "$baseUrl$VERSION_MANIFEST_PATH?ts=${System.currentTimeMillis()}"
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

                AppUpdateInfo(
                    versionCode = remoteVersionCode,
                    versionName = normalizedVersionName,
                    apkUrl = resolvedApkUrl,
                    releaseNotes = releaseNotes
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Update check skipped: ${e.message}")
            null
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
