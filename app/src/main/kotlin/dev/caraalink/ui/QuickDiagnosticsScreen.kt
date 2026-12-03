package dev.caraalink.ui

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.caraalink.R
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.diagnostics.ConnectionDiagnosticsActivity
import dev.caraalink.ui.theme.CarBeamThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun QuickDiagnosticsScreen(
    onBack: () -> Unit,
    onOpenBugReport: () -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val polledServerRunning = rememberServerRunning()
    var manualServerOverride by remember { mutableStateOf<Boolean?>(null) }
    val serverRunning = manualServerOverride ?: polledServerRunning

    var checkNonce by remember { mutableIntStateOf(0) }
    var snapshot by remember { mutableStateOf(ConnectionStateHolder.snapshot) }
    DisposableEffect(Unit) {
        val listener: (ConnectionSnapshot) -> Unit = { s -> snapshot = s }
        ConnectionStateHolder.addListener(listener)
        onDispose { ConnectionStateHolder.removeListener(listener) }
    }

    val askNearby = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        checkNonce++
    }
    val askBtConnect = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        checkNonce++
    }

    val permsOk = remember(checkNonce) { permissionsGranted(context) }
    val nearbyOk = remember(checkNonce) { context.checkSelfPermission(NEARBY_PERMISSION) == PackageManager.PERMISSION_GRANTED }
    val wifiOk = remember(checkNonce) { isWifiEnabled(context) }
    val btState = remember(checkNonce) { readBluetoothStatus(context) }
    val batteryOk = remember(checkNonce) { isBatteryUnrestricted(context) }
    val aaInstalled = remember(checkNonce) { isAndroidAutoInstalled(context) }
    val usbPort = remember(checkNonce) { dev.caraalink.usb.UsbAccessoryHelper.inspectPort(context) }
    var showUsbSheet by remember { mutableStateOf(false) }
    val linkActive = snapshot.phase == ConnectionPhase.STREAMING || snapshot.phase == ConnectionPhase.ATTACHED

    SubScreen(stringResource(R.string.diagnostics_title), onBack) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.diagnostics_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = {
                        checkNonce++
                        scope.launch {
                            manualServerOverride = withContext(Dispatchers.IO) { AndroidAutoServer.isRunning() }
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, colors.cardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = colors.cardSurface,
                        contentColor = colors.accent,
                    ),
                    modifier = Modifier.height(48.dp).testTag("diagnostics_recheck_button"),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.diagnostics_run), color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(14.dp))

            DiagnosticCheckCard(
                ok = permsOk,
                title = stringResource(if (permsOk) R.string.diagnostics_perm_ok else R.string.diagnostics_perm_missing),
                detail = stringResource(R.string.setup_perm_body),
                actionLabel = if (!permsOk) stringResource(R.string.diagnostics_fix_perms) else null,
                onAction = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                },
            )

            DiagnosticCheckCard(
                ok = nearbyOk,
                title = stringResource(if (nearbyOk) R.string.diagnostics_nearby_ok else R.string.diagnostics_nearby_missing),
                detail = stringResource(R.string.nearby_permission_body),
                actionLabel = if (!nearbyOk) stringResource(R.string.setup_perm_button) else null,
                onAction = { askNearby.launch(NEARBY_PERMISSION) },
            )

            DiagnosticCheckCard(
                ok = aaInstalled && serverRunning,
                title = stringResource(
                    when {
                        !aaInstalled -> R.string.diagnostics_aa_missing
                        serverRunning -> R.string.diagnostics_server_ok
                        else -> R.string.diagnostics_server_off
                    },
                ),
                detail = stringResource(R.string.setup_server_body),
                actionLabel = if (aaInstalled && !serverRunning) stringResource(R.string.diagnostics_fix_server) else null,
                onAction = { AndroidAutoServer.openSettings(context) },
            )

            DiagnosticCheckCard(
                ok = wifiOk,
                title = stringResource(if (wifiOk) R.string.diagnostics_wifi_ok else R.string.diagnostics_wifi_off),
                detail = stringResource(R.string.home_wifi_off_body),
                actionLabel = if (!wifiOk) stringResource(R.string.diagnostics_fix_wifi) else null,
                onAction = {
                    context.startActivity(Intent(Settings.Panel.ACTION_WIFI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                },
            )

            DiagnosticCheckCard(
                ok = btState.ok,
                title = stringResource(
                    when {
                        !btState.permissionGranted -> R.string.diagnostics_bt_perm_missing
                        btState.enabled -> R.string.diagnostics_bt_ok
                        else -> R.string.diagnostics_bt_off
                    },
                ),
                detail = stringResource(R.string.diagnostics_bt_detail),
                actionLabel = when {
                    !btState.permissionGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                        stringResource(R.string.setup_perm_button)
                    !btState.enabled -> stringResource(R.string.diagnostics_fix_bt)
                    else -> null
                },
                onAction = {
                    if (!btState.permissionGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        askBtConnect.launch(Manifest.permission.BLUETOOTH_CONNECT)
                    } else {
                        context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                },
            )

            DiagnosticCheckCard(
                ok = batteryOk,
                title = stringResource(if (batteryOk) R.string.diagnostics_battery_ok else R.string.diagnostics_battery_restricted),
                detail = stringResource(R.string.diagnostics_battery_detail),
                actionLabel = if (!batteryOk) stringResource(R.string.diagnostics_fix_battery) else null,
                onAction = {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }.onFailure {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                },
            )

            val linkDetail = buildString {
                append(snapshot.phase.name)
                snapshot.carName?.let { append(" · $it") }
                snapshot.accessoryModel?.let { append(" ($it)") }
                if (!linkActive && usbPort.hasAccessory) {
                    val acc = usbPort.firstAccessory
                    append(" · USB: ${acc?.manufacturer}/${acc?.model}")
                } else if (!linkActive && usbPort.usbDevicesCount > 0) {
                    append(" · USB host: ${usbPort.usbDevicesCount}")
                }
            }
            val linkTypeLabel = when (snapshot.link) {
                CarLink.CABLE -> stringResource(R.string.link_cable_short)
                CarLink.WIRELESS -> stringResource(R.string.link_wireless_short)
                CarLink.NONE -> snapshot.phase.name
            }
            DiagnosticCheckCard(
                ok = linkActive || usbPort.hasAccessory,
                title = if (linkActive) {
                    stringResource(R.string.diagnostics_usb_ok, linkTypeLabel)
                } else if (usbPort.hasAccessory) {
                    stringResource(R.string.usb_sheet_detected, listOfNotNull(usbPort.firstAccessory?.manufacturer, usbPort.firstAccessory?.model).joinToString(" / "))
                } else {
                    stringResource(R.string.diagnostics_usb_idle)
                },
                detail = linkDetail,
                actionLabel = if (!linkActive) stringResource(R.string.diagnostics_check_usb) else null,
                onAction = {
                    when (dev.caraalink.usb.UsbAccessoryHelper.connectOrRequestPermission(context)) {
                        is dev.caraalink.usb.UsbConnectResult.Started -> checkNonce++
                        is dev.caraalink.usb.UsbConnectResult.PermissionRequested -> checkNonce++
                        is dev.caraalink.usb.UsbConnectResult.NoAccessory -> showUsbSheet = true
                    }
                },
            )

            val lastError = snapshot.lastError
            DiagnosticCheckCard(
                ok = lastError.isNullOrBlank(),
                title = stringResource(R.string.diagnostics_last_error),
                detail = lastError ?: stringResource(R.string.diagnostics_none),
                actionLabel = null,
                onAction = {},
            )

            Spacer(Modifier.height(10.dp))
            GlowButton(
                text = stringResource(R.string.diagnostics_report_bug),
                onClick = onOpenBugReport,
                modifier = Modifier.testTag("diagnostics_bug_report_button"),
            )
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { context.startActivity(Intent(context, ConnectionDiagnosticsActivity::class.java)) },
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, colors.cardBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = colors.cardSurface,
                    contentColor = colors.accent,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("diagnostics_raw_button"),
            ) {
                Icon(painterResource(R.drawable.ic_diagnostics), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.diagnostics_open_raw), fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showUsbSheet) {
        UsbConnectSheet(onDismiss = {
            showUsbSheet = false
            checkNonce++
        })
    }
}

@Composable
private fun DiagnosticCheckCard(
    ok: Boolean,
    title: String,
    detail: String,
    actionLabel: String?,
    onAction: () -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    val accent = if (ok) colors.success else colors.warning
    val container = if (ok) colors.successContainer.copy(alpha = 0.75f) else colors.warningContainer.copy(alpha = 0.85f)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .bentoCard(
                cornerRadius = 20.dp,
                borderColor = if (ok) colors.cardBorder else colors.warning.copy(alpha = 0.45f),
            )
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(container),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(2.dp))
                Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
            }
        }
        if (actionLabel != null) {
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onAction) {
                    Text(actionLabel, color = colors.accent, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

private data class BluetoothDiagnosticState(
    val permissionGranted: Boolean,
    val enabled: Boolean,
) {
    val ok: Boolean get() = permissionGranted && enabled
}

private fun isWifiEnabled(context: Context): Boolean = runCatching {
    val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
    wifi?.isWifiEnabled == true
}.getOrDefault(false)

private fun isBatteryUnrestricted(context: Context): Boolean = runCatching {
    val pm = context.getSystemService(PowerManager::class.java)
    pm?.isIgnoringBatteryOptimizations(context.packageName) == true
}.getOrDefault(true)

private fun isAndroidAutoInstalled(context: Context): Boolean = runCatching {
    context.packageManager.getPackageInfo("com.google.android.projection.gearhead", 0) != null
}.getOrDefault(false)

private fun readBluetoothStatus(context: Context): BluetoothDiagnosticState {
    val permGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
    val enabled = runCatching {
        val bm = context.getSystemService(BluetoothManager::class.java)
        bm?.adapter?.isEnabled == true
    }.getOrDefault(false)
    return BluetoothDiagnosticState(permissionGranted = permGranted, enabled = enabled)
}
