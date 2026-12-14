package dev.caraalink.ui

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.abs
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
    LaunchedEffect(polledServerRunning) {
        manualServerOverride = null
    }
    val serverRunning = manualServerOverride ?: polledServerRunning

    var checkNonce by remember { mutableIntStateOf(0) }
    var snapshot by remember { mutableStateOf(ConnectionStateHolder.snapshot) }
    DisposableEffect(Unit) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val listener: (ConnectionSnapshot) -> Unit = { s -> main.post { snapshot = s } }
        ConnectionStateHolder.addListener(listener)
        onDispose {
            ConnectionStateHolder.removeListener(listener)
            main.removeCallbacksAndMessages(null)
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            checkNonce++
        }
    }

    val askNearby = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        checkNonce++
    }
    val askBtConnect = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        checkNonce++
    }
    val askRecordAudio = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            dev.caraalink.service.UsbLinkForegroundService.requestMicrophoneUpgradeIfRunning(context)
        }
        checkNonce++
    }

    val permsOk = remember(checkNonce) { permissionsGranted(context) }
    val micPermOk = remember(checkNonce) {
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
    val nearbyOk = remember(checkNonce) { context.checkSelfPermission(NEARBY_PERMISSION) == PackageManager.PERMISSION_GRANTED }
    val wifiOk = remember(checkNonce) { isWifiEnabled(context) }
    val wifiGatewayIp = remember(checkNonce) { dev.caraalink.wireless.HotspotNetworkHelper.currentWifiGatewayIp(context) }
    val hotspotActive = remember(checkNonce) { dev.caraalink.wireless.HotspotNetworkHelper.isHotspotActive(context) }
    val btState = remember(checkNonce) { readBluetoothStatus(context) }
    val keepAlive = remember(checkNonce) { dev.caraalink.diagnostics.BackgroundKeepAliveHelper.inspect(context) }
    val batteryOk = keepAlive.batteryUnrestricted
    val aaInstalled = remember(checkNonce) { isAndroidAutoInstalled(context) }
    val usbPortVersion by dev.caraalink.usb.UsbAccessoryHelper.portChangeVersion.collectAsStateWithLifecycle()
    val usbPort = remember(checkNonce, usbPortVersion) { dev.caraalink.usb.UsbAccessoryHelper.inspectPort(context) }
    val audioRoute = remember(checkNonce) {
        dev.caraalink.audio.CarAudioRouter.refresh(context)
        dev.caraalink.audio.CarAudioRouter.state.value
    }
    val aaMicStatus by dev.caraalink.aa.AaMicStatusStore.state.collectAsStateWithLifecycle()
    val obdState by dev.caraalink.obd.ObdConnectionManager.state.collectAsStateWithLifecycle()
    var micTesting by remember { mutableStateOf(false) }
    var micTestSummary by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var showUsbSheet by remember { mutableStateOf(false) }
    var showObdSheet by remember { mutableStateOf(false) }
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
                title = stringResource(
                    when {
                        wifiOk && hotspotActive -> R.string.diagnostics_wifi_hotspot_concurrent
                        wifiOk -> R.string.diagnostics_wifi_ok
                        hotspotActive -> R.string.diagnostics_wifi_hotspot
                        else -> R.string.diagnostics_wifi_off
                    },
                ),
                detail = when {
                    wifiOk && hotspotActive -> stringResource(
                        R.string.diagnostics_wifi_hotspot_concurrent_detail,
                        wifiGatewayIp ?: "—",
                    )
                    wifiOk && wifiGatewayIp != null -> "${stringResource(R.string.home_wifi_off_body)} · IP: $wifiGatewayIp"
                    !wifiOk && hotspotActive -> stringResource(R.string.hotspot_conflict_home_body)
                    else -> stringResource(R.string.home_wifi_off_body)
                },
                actionLabel = when {
                    !wifiOk && hotspotActive -> stringResource(R.string.hotspot_open_settings)
                    !wifiOk -> stringResource(R.string.diagnostics_fix_wifi)
                    else -> null
                },
                onAction = {
                    if (!wifiOk && hotspotActive) {
                        dev.caraalink.wireless.HotspotNetworkHelper.openHotspotSettings(context)
                    } else {
                        context.startActivity(Intent(Settings.Panel.ACTION_WIFI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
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

            val oemKeepAliveDetail = when (keepAlive.oem) {
                dev.caraalink.diagnostics.AggressiveOem.XIAOMI ->
                    stringResource(R.string.diagnostics_oem_xiaomi_detail, keepAlive.manufacturerLabel)
                dev.caraalink.diagnostics.AggressiveOem.HUAWEI ->
                    stringResource(R.string.diagnostics_oem_huawei_detail, keepAlive.manufacturerLabel)
                dev.caraalink.diagnostics.AggressiveOem.OPPO ->
                    stringResource(R.string.diagnostics_oem_oppo_detail, keepAlive.manufacturerLabel)
                dev.caraalink.diagnostics.AggressiveOem.VIVO ->
                    stringResource(R.string.diagnostics_oem_vivo_detail, keepAlive.manufacturerLabel)
                dev.caraalink.diagnostics.AggressiveOem.SAMSUNG,
                dev.caraalink.diagnostics.AggressiveOem.GENERIC ->
                    stringResource(R.string.diagnostics_battery_detail)
            }
            val oemNeedsAction = !batteryOk || keepAlive.hasOemAutostartActivity
            DiagnosticCheckCard(
                ok = batteryOk && keepAlive.oem == dev.caraalink.diagnostics.AggressiveOem.GENERIC,
                title = stringResource(if (batteryOk) R.string.diagnostics_battery_ok else R.string.diagnostics_battery_restricted),
                detail = oemKeepAliveDetail,
                actionLabel = when {
                    keepAlive.hasOemAutostartActivity -> stringResource(R.string.diagnostics_oem_autostart_btn, keepAlive.manufacturerLabel)
                    oemNeedsAction -> stringResource(R.string.diagnostics_fix_battery)
                    else -> null
                },
                onAction = {
                    dev.caraalink.diagnostics.BackgroundKeepAliveHelper.openOemBackgroundSettings(context)
                },
            )

            if (usbPort.conflictingApps.isNotEmpty()) {
                val rivalNames = usbPort.conflictingApps.joinToString(", ") { it.label }
                DiagnosticCheckCard(
                    ok = false,
                    title = stringResource(R.string.usb_conflict_detected_title, rivalNames),
                    detail = stringResource(R.string.usb_conflict_detected_body),
                    actionLabel = stringResource(R.string.usb_conflict_open_settings),
                    onAction = {
                        dev.caraalink.usb.UsbAccessoryHelper.openAppDetails(
                            context,
                            usbPort.conflictingApps.first().packageName,
                        )
                    },
                )
            }

            val linkDetail = buildString {
                append(snapshot.phase.name)
                snapshot.carName?.let { append(" · $it") }
                snapshot.accessoryModel?.let { append(" ($it)") }
                if (!linkActive && usbPort.hasAccessory) {
                    val acc = usbPort.firstAccessory
                    append(" · USB: ${acc?.manufacturer}/${acc?.model}")
                    if (!usbPort.hasPermissionForFirst) {
                        append(" · ")
                        append(context.getString(R.string.usb_sheet_permission_hint))
                    }
                } else if (usbPort.isLikelyChargeOnlyOrBadCable) {
                    append(" · ")
                    append(context.getString(R.string.usb_charge_only_body))
                } else if (!linkActive && usbPort.usbDevicesCount > 0) {
                    append(" · ")
                    append(context.getString(R.string.usb_sheet_host_hint))
                    usbPort.usbHostDevicesSummary?.let { append(" ($it)") }
                }
                if (usbPort.usbDropCount > 0) {
                    append(" · ")
                    append(context.getString(R.string.usb_drops_warning, usbPort.usbDropCount))
                }
            }
            val linkTypeLabel = when (snapshot.link) {
                CarLink.CABLE -> stringResource(R.string.link_cable_short)
                CarLink.WIRELESS -> stringResource(R.string.link_wireless_short)
                CarLink.NONE -> snapshot.phase.name
            }
            DiagnosticCheckCard(
                ok = linkActive && snapshot.phase != ConnectionPhase.ERROR && usbPort.usbDropCount == 0,
                title = when {
                    linkActive -> stringResource(R.string.diagnostics_usb_ok, linkTypeLabel)
                    usbPort.hasAccessory -> stringResource(R.string.usb_sheet_detected, listOfNotNull(usbPort.firstAccessory?.manufacturer, usbPort.firstAccessory?.model).joinToString(" / "))
                    usbPort.isLikelyChargeOnlyOrBadCable -> stringResource(R.string.usb_charge_only_title)
                    usbPort.usbDevicesCount > 0 -> stringResource(R.string.usb_sheet_host_device_detected, usbPort.usbDevicesCount)
                    else -> stringResource(R.string.diagnostics_usb_idle)
                },
                detail = linkDetail,
                actionLabel = if (!linkActive || snapshot.phase == ConnectionPhase.ERROR || usbPort.usbDropCount > 0) {
                    stringResource(R.string.diagnostics_check_usb)
                } else {
                    null
                },
                onAction = {
                    when (dev.caraalink.usb.UsbAccessoryHelper.connectOrRequestPermission(context)) {
                        is dev.caraalink.usb.UsbConnectResult.Started -> checkNonce++
                        is dev.caraalink.usb.UsbConnectResult.PermissionRequested -> checkNonce++
                        is dev.caraalink.usb.UsbConnectResult.NoAccessory -> showUsbSheet = true
                        is dev.caraalink.usb.UsbConnectResult.Failed -> {
                            checkNonce++
                            showUsbSheet = true
                        }
                    }
                },
            )

            val speechEngineOk = remember(checkNonce) {
                runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
            }
            val onDeviceSpeechOk = remember(checkNonce) {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
            }
            val engineLabel = when {
                speechEngineOk -> stringResource(R.string.diagnostics_mic_engine_ok)
                onDeviceSpeechOk -> stringResource(R.string.diagnostics_mic_engine_ondevice)
                else -> stringResource(R.string.diagnostics_mic_engine_missing)
            }
            val micDiagOk = micPermOk && (speechEngineOk || onDeviceSpeechOk) && (micTestSummary?.first != false)
            val micDiagDetail = when {
                !micPermOk -> stringResource(R.string.voice_permission_needed)
                micTesting -> stringResource(R.string.diagnostics_mic_testing)
                micTestSummary != null -> micTestSummary!!.second
                else -> stringResource(
                    R.string.diagnostics_mic_detail_ready,
                    engineLabel,
                    "${aaMicStatus.label} (${aaMicStatus.lastPeak})",
                )
            }
            DiagnosticCheckCard(
                ok = micDiagOk,
                title = stringResource(
                    if (micPermOk) R.string.diagnostics_mic_title else R.string.diagnostics_mic_perm_missing,
                ),
                detail = micDiagDetail,
                actionLabel = when {
                    !micPermOk -> stringResource(R.string.diagnostics_mic_grant_btn)
                    micTesting -> null
                    else -> stringResource(R.string.diagnostics_mic_test_btn)
                },
                onAction = {
                    if (!micPermOk) {
                        askRecordAudio.launch(Manifest.permission.RECORD_AUDIO)
                    } else if (!micTesting) {
                        micTesting = true
                        micTestSummary = null
                        scope.launch {
                            micTestSummary = withContext(Dispatchers.IO) { runLiveMicTest(context) }
                            micTesting = false
                            checkNonce++
                        }
                    }
                },
            )

            val steeringDetail = buildString {
                append(
                    if (audioRoute.bluetoothMicAvailable) {
                        context.getString(R.string.diagnostics_bt_mic_ready, audioRoute.bluetoothDeviceName ?: "Bluetooth")
                    } else {
                        context.getString(R.string.diagnostics_bt_mic_phone)
                    },
                )
                append(" · ")
                val keyText = audioRoute.lastSteeringKey ?: context.getString(R.string.diagnostics_steering_none)
                append(context.getString(R.string.diagnostics_steering_last, keyText))
            }
            DiagnosticCheckCard(
                ok = audioRoute.bluetoothMicAvailable || audioRoute.lastSteeringKey != null,
                title = stringResource(R.string.diagnostics_steering_title),
                detail = steeringDetail,
                actionLabel = stringResource(R.string.diagnostics_steering_test_btn),
                onAction = {
                    dev.caraalink.audio.CarAudioRouter.recordSteeringKey("TEST_PLAY_PAUSE")
                    dev.caraalink.audio.CarAudioRouter.dispatchMediaKey(
                        context,
                        android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                    )
                    checkNonce++
                },
            )

            val obdAddr = remember(checkNonce) { dev.caraalink.settings.AppSettings.obdDeviceAddress(context) }
            val obdName = remember(checkNonce) { dev.caraalink.settings.AppSettings.obdDeviceName(context) }
            val obdDetail = when {
                obdAddr == null -> stringResource(R.string.diagnostics_obd_unconfigured)
                obdState.isConnected -> stringResource(
                    R.string.obd_settings_connected_fmt,
                    obdName ?: obdAddr,
                    obdState.transportUsed.name,
                )
                else -> stringResource(
                    R.string.obd_settings_configured_fmt,
                    obdName ?: obdAddr,
                    obdState.statusMessage ?: stringResource(R.string.obd_state_disconnected),
                )
            }
            DiagnosticCheckCard(
                ok = obdAddr == null || obdState.isConnected,
                title = stringResource(R.string.diagnostics_obd_title),
                detail = obdDetail,
                actionLabel = stringResource(R.string.diagnostics_obd_configure),
                onAction = { showObdSheet = true },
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
    if (showObdSheet) {
        ObdSettingsSheet(
            onDismiss = { showObdSheet = false },
            onSaved = { checkNonce++ },
        )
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
                TextButton(
                    onClick = onAction,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("diagnostic_action_$title"),
                ) {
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

@SuppressLint("MissingPermission")
private fun runLiveMicTest(context: Context): Pair<Boolean, String> {
    val ctx = context.applicationContext
    val sampleRate = 16_000
    val chunkBytes = 640
    val minBuf = AudioRecord.getMinBufferSize(
        sampleRate,
        AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
    )
    if (minBuf <= 0) {
        return false to ctx.getString(R.string.diagnostics_mic_test_fail, "AudioRecord buffer=$minBuf")
    }

    val bufBytes = minBuf.coerceAtLeast(chunkBytes * 4)
    val btResult = dev.caraalink.audio.CarAudioRouter.activateCarBluetoothMicBlocking(ctx, timeoutMs = 800L)
    var usedBt = btResult.usedBluetoothMic
    var sourceLabel = ctx.getString(
        if (usedBt) R.string.voice_mic_car_bt else R.string.voice_mic_phone,
    )

    var rec: AudioRecord? = null
    try {
        val initial = openTestAudioRecord(sampleRate, bufBytes)
            ?: return false to ctx.getString(R.string.diagnostics_mic_test_fail, "AudioRecord init failed")
        if (usedBt && btResult.inputDevice != null) {
            initial.setPreferredDevice(btResult.inputDevice)
        } else if (!usedBt) {
            dev.caraalink.audio.CarAudioRouter.findBuiltInMicInput(ctx)?.let { initial.setPreferredDevice(it) }
        }
        initial.startRecording()
        rec = initial

        val buf = ByteArray(chunkBytes)
        var maxPeak = 0
        var btZeroChunks = 0
        val startMs = System.currentTimeMillis()
        while (System.currentTimeMillis() - startMs < 2_500L) {
            val current = rec ?: break
            val n = current.read(buf, 0, buf.size)
            if (n <= 0) continue
            var chunkPeak = 0
            for (i in 0 until n - 1 step 2) {
                val sample = abs((buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xFF))
                if (sample > chunkPeak) chunkPeak = sample
            }
            if (chunkPeak > maxPeak) maxPeak = chunkPeak
            if (usedBt) {
                if (chunkPeak == 0) btZeroChunks++ else btZeroChunks = 0
                if (btZeroChunks >= 45) {
                    runCatching { current.stop() }
                    runCatching { current.release() }
                    rec = null
                    dev.caraalink.audio.CarAudioRouter.ensureMediaRoutingReady(ctx)
                    usedBt = false
                    sourceLabel = ctx.getString(R.string.voice_mic_phone_fallback)
                    val phoneRec = openTestAudioRecord(sampleRate, bufBytes)
                        ?: return false to ctx.getString(R.string.diagnostics_mic_test_fail, "Fallback AudioRecord init failed")
                    dev.caraalink.audio.CarAudioRouter.findBuiltInMicInput(ctx)?.let { phoneRec.setPreferredDevice(it) }
                    phoneRec.startRecording()
                    rec = phoneRec
                }
            }
        }
        val levelPct = ((maxPeak / 16_000f) * 100f).toInt().coerceIn(0, 100)
        return if (maxPeak > 0) {
            true to ctx.getString(R.string.diagnostics_mic_test_ok, sourceLabel, levelPct.coerceAtLeast(1))
        } else {
            false to ctx.getString(R.string.diagnostics_mic_test_silent, sourceLabel)
        }
    } catch (t: Throwable) {
        return false to ctx.getString(R.string.diagnostics_mic_test_fail, t.message ?: t.javaClass.simpleName)
    } finally {
        runCatching { rec?.stop() }
        runCatching { rec?.release() }
        dev.caraalink.audio.CarAudioRouter.resetAfterMicCapture(ctx)
    }
}

@android.annotation.SuppressLint("MissingPermission")
private fun openTestAudioRecord(sampleRate: Int, bufferBytes: Int): AudioRecord? {
    val sources = intArrayOf(
        MediaRecorder.AudioSource.VOICE_RECOGNITION,
        MediaRecorder.AudioSource.MIC,
    )
    for (source in sources) {
        val candidate = runCatching {
            AudioRecord(
                source,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferBytes,
            )
        }.getOrNull() ?: continue
        if (candidate.state == AudioRecord.STATE_INITIALIZED) {
            return candidate
        }
        runCatching { candidate.release() }
    }
    return null
}
