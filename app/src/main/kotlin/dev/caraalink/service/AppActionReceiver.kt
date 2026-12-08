package dev.caraalink.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Handles notification action buttons via broadcasts so Stop and Close App always fire even when
 * the app is backgrounded or after a service transition where startService() would be restricted.
 */
class AppActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_NOTIFICATION_STOP -> {
                Log.i(TAG, "Notification action: STOP")
                AppShutdownController.stopActiveLinks(context)
            }
            ACTION_NOTIFICATION_EXIT -> {
                Log.i(TAG, "Notification action: EXIT_APP")
                AppShutdownController.shutdownAllServicesAndCloseApp(context)
            }
        }
    }

    companion object {
        private const val TAG = "AppActionReceiver"
        const val ACTION_NOTIFICATION_STOP = "dev.caraalink.action.NOTIFICATION_STOP"
        const val ACTION_NOTIFICATION_EXIT = "dev.caraalink.action.NOTIFICATION_EXIT"
    }
}
