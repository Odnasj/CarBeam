package dev.caraalink.update

import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import dev.caraalink.BuildConfig
import dev.caraalink.MainActivity
import dev.caraalink.R
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.settings.AppSettings
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks GitHub's latest tagged Release for Odnasj/CarBeam, compares semver
 * against [BuildConfig.VERSION_NAME], and opens the direct `.apk` asset or
 * release page in the system browser when a newer release exists.
 */
object UpdateChecker {

    private const val GITHUB_REPO = "Odnasj/CarBeam"
    private const val CHANNEL_ID = "app_updates"
    private const val NOTIFICATION_ID = 4

    /** [apkUrl] is null if the release has no `.apk` asset attached. */
    private data class UpdateInfo(val title: String, val htmlUrl: String, val apkUrl: String?)

    private fun logger(context: Context) = DiagnosticLogger(context, "update-checker")

    /** Called from MainActivity.onCreate() -- silent unless something newer actually exists. */
    fun checkIfDue(context: Context) {
        if (GITHUB_REPO.isBlank() || !AppSettings.updateAutoCheck(context)) return
        checkNow(context, manual = false)
    }

    /** [manual] controls whether a "you're up to date" / error Toast shows; a found update always prompts. */
    fun checkNow(context: Context, manual: Boolean) {
        if (GITHUB_REPO.isBlank()) {
            if (manual) {
                toast(context, context.getString(R.string.updates_up_to_date, BuildConfig.VERSION_NAME))
            }
            return
        }
        val appContext = context.applicationContext
        Thread({
            val result = runCatching { checkLatestRelease() }
            val outcome = result.getOrNull()
            logger(appContext).log("update check: ${result.exceptionOrNull() ?: outcome ?: "up to date"}")
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                when {
                    result.isFailure -> if (manual) {
                        val reason = result.exceptionOrNull()?.message ?: "network error"
                        toast(appContext, appContext.getString(R.string.updates_check_failed, reason))
                    }
                    outcome != null -> promptUpdate(context, outcome)
                    manual -> toast(
                        appContext,
                        appContext.getString(R.string.updates_up_to_date, BuildConfig.VERSION_NAME),
                    )
                }
            }
        }, "UpdateChecker").apply { isDaemon = true }.start()
    }

    /**
     * Returns info for a newer tagged release, else null. `/releases/latest`
     * returns HTTP 404 when the repo has no published Releases yet, which is
     * treated as up to date rather than a failure.
     */
    private fun checkLatestRelease(): UpdateInfo? {
        if (GITHUB_REPO.isBlank()) return null
        val body = get("https://api.github.com/repos/$GITHUB_REPO/releases/latest") ?: return null
        val json = JSONObject(body)
        val tag = json.getString("tag_name").removePrefix("v").trim()
        if (!isNewerVersion(tag, BuildConfig.VERSION_NAME)) return null
        return UpdateInfo("CarBeam v$tag", json.getString("html_url"), selectApkAssetUrl(json))
    }

    internal fun isNewerVersion(remoteVersion: String, currentVersion: String): Boolean {
        val remoteParts = parseVersionParts(remoteVersion)
        val currentParts = parseVersionParts(currentVersion)
        if (remoteParts.isEmpty() || currentParts.isEmpty()) {
            return remoteVersion.trim() != currentVersion.trim()
        }
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    private fun parseVersionParts(version: String): List<Int> {
        val core = version.trim().removePrefix("v").substringBefore('-')
        if (core.isBlank()) return emptyList()
        return core.split('.').mapNotNull { it.toIntOrNull() }
    }

    /** Prefers `CarBeam.apk`, falling back to the first `.apk` asset attached. */
    internal fun selectApkAssetUrl(release: JSONObject): String? {
        val assets = release.optJSONArray("assets") ?: return null
        var firstApkUrl: String? = null
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            val name = asset.optString("name")
            if (name.equals("CarBeam.apk", ignoreCase = true)) {
                return asset.getString("browser_download_url")
            }
            if (firstApkUrl == null && name.endsWith(".apk", ignoreCase = true)) {
                firstApkUrl = asset.getString("browser_download_url")
            }
        }
        return firstApkUrl
    }

    /** null on a 404 (nothing there to compare against); throws on any other non-2xx. */
    private fun get(url: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "CarBeam/${BuildConfig.VERSION_NAME}")
        }
        return try {
            when (conn.responseCode) {
                in 200..299 -> conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                404 -> null
                else -> error("HTTP ${conn.responseCode}")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun toast(context: Context, text: String) =
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    private fun findActivity(context: Context): Activity? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }

    /**
     * Shows a confirmation dialog when an Activity is active, plus a status
     * notification. Uses the system browser (`ACTION_VIEW`) to download the APK
     * or view the release page without requesting `REQUEST_INSTALL_PACKAGES`.
     */
    private fun promptUpdate(context: Context, info: UpdateInfo) {
        notify(context, info)
        val activity = findActivity(context) ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        val message = if (info.apkUrl != null) {
            activity.getString(R.string.updates_available_message, BuildConfig.VERSION_NAME)
        } else {
            activity.getString(R.string.updates_no_apk_message, BuildConfig.VERSION_NAME)
        }
        runCatching {
            AlertDialog.Builder(activity)
                .setTitle(info.title)
                .setMessage(message)
                .setPositiveButton(activity.getString(R.string.updates_download_action)) { _, _ ->
                    openPage(activity, info.apkUrl ?: info.htmlUrl)
                }
                .setNegativeButton(activity.getString(R.string.updates_later_action), null)
                .show()
        }
    }

    private fun openPage(context: Context, url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            toast(context, context.getString(R.string.updates_check_failed, it.message ?: "open URL"))
        }
    }

    private fun notify(context: Context, info: UpdateInfo) {
        val appContext = context.applicationContext
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "App updates", NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val intent = Intent(appContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pendingIntent = PendingIntent.getActivity(appContext, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bridge)
            .setContentTitle(info.title)
            .setSubText(appContext.getString(R.string.made_by))
            .setContentText(appContext.getString(R.string.updates_notif_tap))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }
}
