package dev.caraalink.cockpit

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import dev.caraalink.R
import dev.caraalink.settings.AppSettings
import dev.caraalink.video.CarMediaBridge

enum class NavShortcutKind { HOME, WORK }

/**
 * Launches turn-by-turn navigation for saved Home or Work destinations using Google Maps,
 * Waze, or the device's default navigation handler, and brings Android Auto forward on the car screen.
 */
object CarNavigationHelper {

    private const val MAPS_PACKAGE = "com.google.android.apps.maps"
    private const val WAZE_PACKAGE = "com.waze"

    fun navigate(context: Context, kind: NavShortcutKind): Boolean {
        val query = when (kind) {
            NavShortcutKind.HOME -> AppSettings.homeDestination(context)
            NavShortcutKind.WORK -> AppSettings.workDestination(context)
        }
        if (query.isBlank()) {
            Toast.makeText(context, R.string.nav_destination_missing, Toast.LENGTH_SHORT).show()
            return false
        }
        return navigateToQuery(context, query)
    }

    fun navigateToQuery(context: Context, destinationQuery: String): Boolean {
        val clean = destinationQuery.trim()
        if (clean.isEmpty()) return false
        val encoded = Uri.encode(clean)
        val preferred = AppSettings.preferredNavApp(context)

        val candidates = when (preferred) {
            AppSettings.PreferredNavApp.MAPS -> listOf(
                Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$encoded")).setPackage(MAPS_PACKAGE),
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded")),
            )
            AppSettings.PreferredNavApp.WAZE -> listOf(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://waze.com/ul?q=$encoded&navigate=yes")).setPackage(WAZE_PACKAGE),
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded")),
            )
            AppSettings.PreferredNavApp.SYSTEM -> listOf(
                Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$encoded")),
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded")),
                Intent(Intent.ACTION_VIEW, Uri.parse("https://maps.google.com/?q=$encoded")),
            )
        }

        val intent = candidates
            .firstOrNull { it.resolveActivity(context.packageManager) != null }
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        val launched = runCatching { context.startActivity(intent) }.isSuccess
        if (launched) {
            CarMediaBridge.returnToAndroidAuto()
        } else {
            Toast.makeText(context, R.string.nav_launch_failed, Toast.LENGTH_SHORT).show()
        }
        return launched
    }
}
