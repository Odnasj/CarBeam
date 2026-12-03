package dev.caraalink.diagnostics

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

enum class AggressiveOem {
    XIAOMI,
    HUAWEI,
    OPPO,
    VIVO,
    SAMSUNG,
    GENERIC,
}

data class KeepAliveStatus(
    val oem: AggressiveOem,
    val manufacturerLabel: String,
    val batteryUnrestricted: Boolean,
    val hasOemAutostartActivity: Boolean,
)

/**
 * Helps drivers on aggressive Chinese Android skins (Xiaomi HyperOS/MIUI, Huawei/Honor,
 * OPPO/Realme/OnePlus, Vivo/iQOO) prevent the OS from killing USB/Wi-Fi foreground links.
 */
object BackgroundKeepAliveHelper {

    fun detectOem(
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        brand: String = Build.BRAND.orEmpty(),
    ): AggressiveOem {
        val raw = "$manufacturer $brand".lowercase()
        return when {
            "xiaomi" in raw || "redmi" in raw || "poco" in raw -> AggressiveOem.XIAOMI
            "huawei" in raw || "honor" in raw -> AggressiveOem.HUAWEI
            "oppo" in raw || "realme" in raw || "oneplus" in raw -> AggressiveOem.OPPO
            "vivo" in raw || "iqoo" in raw -> AggressiveOem.VIVO
            "samsung" in raw -> AggressiveOem.SAMSUNG
            else -> AggressiveOem.GENERIC
        }
    }

    fun isBatteryUnrestricted(context: Context): Boolean = runCatching {
        val pm = context.getSystemService(PowerManager::class.java)
        pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    }.getOrDefault(true)

    fun inspect(context: Context): KeepAliveStatus {
        val oem = detectOem()
        val label = Build.MANUFACTURER.orEmpty().trim().replaceFirstChar { it.uppercase() }
            .ifBlank { Build.BRAND.orEmpty().trim() }
            .ifBlank { "Android" }
        return KeepAliveStatus(
            oem = oem,
            manufacturerLabel = label,
            batteryUnrestricted = isBatteryUnrestricted(context),
            hasOemAutostartActivity = resolveOemIntent(context, oem) != null,
        )
    }

    fun openBatteryOptimizationSettings(context: Context) {
        val launched = runCatching {
            context.startActivity(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.isSuccess
        if (!launched) {
            openAppDetails(context)
        }
    }

    fun openOemBackgroundSettings(context: Context) {
        val oem = detectOem()
        val oemIntent = resolveOemIntent(context, oem)
        if (oemIntent != null && runCatching { context.startActivity(oemIntent) }.isSuccess) {
            return
        }
        openBatteryOptimizationSettings(context)
    }

    fun openAppDetails(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    private fun resolveOemIntent(context: Context, oem: AggressiveOem): Intent? {
        val candidates = when (oem) {
            AggressiveOem.XIAOMI -> listOf(
                ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
                ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsContainerManagementActivity"),
            )
            AggressiveOem.HUAWEI -> listOf(
                ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
            )
            AggressiveOem.OPPO -> listOf(
                ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
                ComponentName("com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity"),
                ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
            )
            AggressiveOem.VIVO -> listOf(
                ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
                ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
            )
            AggressiveOem.SAMSUNG, AggressiveOem.GENERIC -> emptyList()
        }
        val pm = context.packageManager
        for (cn in candidates) {
            val intent = Intent().setComponent(cn).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.resolveActivity(intent, 0)
            }
            if (resolved != null) return intent
        }
        return null
    }
}
