package dev.caraalink.service

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.caraalink.aa.AaSessionProbe
import dev.caraalink.aa.AaTlsReceiver
import dev.caraalink.aa.AaVersionProbe
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.audio.CarAudioRouter
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.obd.ObdConnectionManager
import dev.caraalink.usb.UsbAccessoryHelper
import dev.caraalink.video.CarMediaBridge
import dev.caraalink.voice.VoiceSessionHost
import java.lang.ref.WeakReference

/**
 * Central lifecycle & teardown controller so the user can cleanly cancel active USB/wireless
 * searches or kill every background service, socket, probe, scan, notification, and UI task
 * without leaving any lingering loop consuming battery or memory.
 */
object AppShutdownController {

    private const val TAG = "AppShutdownController"
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var activeActivityRef: WeakReference<Activity>? = null

    fun registerActivity(activity: Activity) {
        activeActivityRef = WeakReference(activity)
    }

    fun unregisterActivity(activity: Activity) {
        if (activeActivityRef?.get() === activity) {
            activeActivityRef = null
        }
    }

    /** Stops the active USB or Wi-Fi Direct search/link without closing the phone UI. */
    fun stopActiveLinks(context: Context) {
        val appCtx = context.applicationContext
        Log.i(TAG, "stopActiveLinks requested")
        UsbLinkForegroundService.stopIfRunning(appCtx)
        ObdConnectionManager.stopCandidateScan(appCtx)
    }

    /**
     * Kills every active service, connection, scan, AA probe, voice session, audio monitor,
     * and notification, then removes the task cleanly from Recents.
     */
    fun shutdownAllServicesAndCloseApp(context: Context, activity: Activity? = null) {
        val appCtx = context.applicationContext
        Log.i(TAG, "shutdownAllServicesAndCloseApp requested")

        val usbManager = appCtx.getSystemService(UsbManager::class.java)
        val firstAcc = runCatching { usbManager?.accessoryList?.firstOrNull() }.getOrNull()
        UsbAccessoryHelper.markUserStopped(firstAcc)
        UsbLinkForegroundService.markUserStoppedWireless()

        runCatching { UsbLinkForegroundService.forceStopNotificationsAndService(appCtx) }
        runCatching { AaSessionProbe.active?.stop() }
        runCatching { AaVersionProbe.active?.stop() }
        runCatching { AaTlsReceiver.active?.stop() }
        runCatching { AndroidAutoServer.cancelNeedsTap(appCtx) }
        runCatching { ObdConnectionManager.disconnect() }
        runCatching { ObdConnectionManager.stopCandidateScan(appCtx) }
        runCatching { VoiceSessionHost.shutdown() }
        runCatching { CarAudioRouter.shutdown(appCtx) }
        runCatching { CarMediaBridge.unbind() }

        ConnectionStateHolder.update { ConnectionSnapshot() }

        runCatching {
            appCtx.getSystemService(NotificationManager::class.java)?.cancelAll()
        }

        // Delayed second sweep catches any race from a just-stopping background thread before task exits.
        mainHandler.postDelayed({
            runCatching {
                appCtx.stopService(Intent(appCtx, UsbLinkForegroundService::class.java))
                appCtx.getSystemService(NotificationManager::class.java)?.cancelAll()
            }
        }, 250L)

        val targetActivity = activity ?: activeActivityRef?.get()
        if (targetActivity != null) {
            mainHandler.post {
                runCatching { targetActivity.finishAndRemoveTask() }
                    .onFailure { runCatching { targetActivity.finish() } }
            }
        }
    }
}
