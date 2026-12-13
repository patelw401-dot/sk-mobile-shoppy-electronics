package com.example.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class UpdateTransferState(val versionCode: Int? = null, val running: Boolean = false)

internal fun showUpdatePrompt(versionCode: Int, dismissed: Boolean, state: UpdateTransferState): Boolean =
    !dismissed && !state.running && state.versionCode != versionCode

class UpdateDownloadService : Service() {
    companion object {
        private const val CHANNEL = "app_update_downloads"
        private const val NOTIFICATION_ID = 7301
        private val mutableState = MutableStateFlow(UpdateTransferState())
        internal val state = mutableState.asStateFlow()

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= 26) {
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(
                    NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }

        fun notificationsAvailable(context: Context): Boolean {
            ensureChannel(context)
            return NotificationManagerCompat.from(context).areNotificationsEnabled() &&
                (Build.VERSION.SDK_INT < 26 ||
                    (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE)
        }

        // Called only by the foreground activity after the user taps Update Now.
        fun begin(context: Context, info: AppUpdateInfo): Boolean {
            if (mutableState.value.running) return false
            if (!notificationsAvailable(context)) return false
            if (!AppUpdateChecker.trustedApkUrl(BuildConfig.STAGING_ORDER_API.isNotBlank(), info.versionCode, info.apkUrl) ||
                info.versionCode <= BuildConfig.VERSION_CODE || !AppUpdateChecker.validChecksum(info.sha256)) return false
            val intent = Intent(context, UpdateDownloadService::class.java)
                .putExtra("versionCode", info.versionCode)
                .putExtra("versionName", info.versionName)
                .putExtra("apkUrl", info.apkUrl)
                .putExtra("sha256", info.sha256)
            mutableState.value = UpdateTransferState(info.versionCode, true)
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (_: Exception) {
                mutableState.value = UpdateTransferState()
                false
            }
        }

        // An explicit check in the menu permits a retry of a completed/failed download.
        internal fun allowManualRetry() {
            if (!mutableState.value.running) mutableState.value = UpdateTransferState()
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var versionCode: Int? = null
    private var completed = false

    override fun onBind(intent: Intent?): IBinder? = null

    private fun appIntent(): PendingIntent = PendingIntent.getActivity(
        this, 7302, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun notification(title: String, message: String, progress: UpdateDownloadProgress? = null,
        ongoing: Boolean = false, install: PendingIntent? = null): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(if (install != null) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(message)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .setContentIntent(install ?: appIntent())
        if (ongoing) {
            val percent = progress?.fraction?.let { (it * 100).toInt() }
            builder.setProgress(100, percent ?: 0, percent == null || progress?.verifying == true)
        }
        if (install != null) builder.addAction(android.R.drawable.stat_sys_download_done, "Install update", install)
        return builder.build()
    }

    private fun post(notification: Notification) {
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, notification)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (job?.isActive == true) return START_NOT_STICKY
        ensureChannel(this)
        val code = intent?.getIntExtra("versionCode", 0) ?: 0
        versionCode = code
        val info = AppUpdateInfo(code, intent?.getStringExtra("versionName").orEmpty(),
            intent?.getStringExtra("apkUrl").orEmpty(), "", intent?.getStringExtra("sha256").orEmpty())
        val initial = notification("Downloading app update", "Preparing download…", ongoing = true)
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION_ID, initial, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(NOTIFICATION_ID, initial)
        } catch (_: Exception) {
            mutableState.value = UpdateTransferState()
            stopSelf(startId)
            return START_NOT_STICKY
        }
        mutableState.value = UpdateTransferState(code, true)
        job = scope.launch {
            try {
                var installer: Intent? = null
                val result = AppUpdateChecker.downloadVerifiedUpdate(applicationContext, info,
                    onProgress = { p ->
                        val text = if (p.verifying) "Verifying update security…" else {
                            val downloaded = String.format(java.util.Locale.US, "%.1f MB", p.downloadedBytes / 1048576.0)
                            val percent = p.fraction?.let { (it * 100).toInt() }
                            if (percent == null) downloaded else "$percent% • $downloaded"
                        }
                        post(notification("Downloading app update", text, p, ongoing = true))
                    },
                    onVerified = { installer = it })
                val ready = installer
                if (ready != null && result == "Verified update ready to install") {
                    // Android package installer opens only after the customer taps this notification.
                    val install = PendingIntent.getActivity(this@UpdateDownloadService, code, ready,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    finishTransfer(notification("Update ready to install", "Tap to install version " + info.versionName, install = install))
                } else {
                    finishTransfer(notification("App update failed", result + " Retry from app menu."))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                finishTransfer(notification("App update failed", "Open the app and retry from the menu."))
            }
        }
        return START_NOT_STICKY
    }

    private fun finishTransfer(finalNotification: Notification) {
        completed = true
        stopForeground(STOP_FOREGROUND_REMOVE)
        runCatching { post(finalNotification) }
        mutableState.value = UpdateTransferState(versionCode, false)
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        job?.cancel()
        finishTransfer(notification("App update interrupted", "Open the app and retry from the menu."))
    }

    override fun onDestroy() {
        scope.cancel()
        if (!completed && mutableState.value.versionCode == versionCode) {
            mutableState.value = UpdateTransferState()
        }
        super.onDestroy()
    }
}
