package dev.caraalink.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.sp
import dev.caraalink.ui.theme.CarBeamThemeTokens
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.caraalink.R
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.service.AppShutdownController
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.OutfitFontFamily
import dev.caraalink.wireless.HotspotNetworkHelper
import dev.caraalink.wireless.NearbyDevice
import dev.caraalink.wireless.WirelessLink
import dev.caraalink.wireless.listOrder
import kotlinx.coroutines.delay
import java.net.InetAddress

internal val NEARBY_PERMISSION =
    if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION

/** Pick the car once: a live Wi-Fi Direct scan, remembered car first. */
@Composable
fun NearbyCarsScreen(onBack: () -> Unit, onConnecting: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? android.app.Activity
    val remembered = remember { AppSettings.wirelessCar(context) }
    var granted by remember { mutableStateOf(context.checkSelfPermission(NEARBY_PERMISSION) == PackageManager.PERMISSION_GRANTED) }
    var asks by remember { mutableStateOf(0) }
    var wifiOn by remember { mutableStateOf(context.getSystemService(WifiManager::class.java)?.isWifiEnabled != false) }
    var hotspotOn by remember { mutableStateOf(dev.caraalink.wireless.HotspotNetworkHelper.isHotspotActive(context)) }
    var hotspotBlocking by remember { mutableStateOf(!wifiOn && hotspotOn) }
    var discoveredPeers by remember { mutableStateOf(emptyList<NearbyDevice>()) }
    var connecting by remember { mutableStateOf<String?>(null) }
    var showIpDialog by remember { mutableStateOf(false) }
    var connection by remember { mutableStateOf(ConnectionStateHolder.snapshot) }
    DisposableEffect(Unit) {
        val main = Handler(Looper.getMainLooper())
        val listener: (dev.caraalink.connection.ConnectionSnapshot) -> Unit = { s ->
            main.post { connection = s }
        }
        ConnectionStateHolder.addListener(listener)
        onDispose { ConnectionStateHolder.removeListener(listener) }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        asks++
    }

    // Settings and the Wi-Fi/Hotspot panel can change while this screen is away, so re-read them on resume.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                granted = context.checkSelfPermission(NEARBY_PERMISSION) == PackageManager.PERMISSION_GRANTED
                wifiOn = context.getSystemService(WifiManager::class.java)?.isWifiEnabled != false
                hotspotOn = dev.caraalink.wireless.HotspotNetworkHelper.isHotspotActive(context)
                if (!hotspotOn) hotspotBlocking = false
                delay(2_000)
            }
        }
    }
    LaunchedEffect(Unit) { if (!granted) ask.launch(NEARBY_PERMISSION) }

    val canScanWireless = granted && (wifiOn || hotspotOn)
    if (canScanWireless) {
        DisposableEffect(canScanWireless) {
            val link = WirelessLink(context, DiagnosticLogger(context, "wireless"), object : WirelessLink.Listener {
                override fun onPeers(peers: List<NearbyDevice>) {
                    if (connecting == null) discoveredPeers = listOrder(peers, remembered)
                }
                override fun onCarReachable(host: String, local: InetAddress?) {}
                override fun onGroupLost() {}
                override fun onWifiOff() {
                    if (!dev.caraalink.wireless.HotspotNetworkHelper.isHotspotActive(context)) {
                        wifiOn = false
                    } else {
                        hotspotOn = true
                        hotspotBlocking = true
                    }
                }
                override fun onHotspotBlockingWifiDirect() {
                    hotspotOn = true
                    hotspotBlocking = true
                }
                override fun onWifiDirectRestored() {
                    hotspotBlocking = false
                    wifiOn = context.getSystemService(WifiManager::class.java)?.isWifiEnabled != false
                }
            })
            link.scan(AppSettings.lastHotspotCarIp(context))
            onDispose { link.close() }
        }
    }

    SubScreen(stringResource(R.string.nearby_title), onBack) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            when {
                !granted -> NoticeCard(
                    title = stringResource(R.string.nearby_permission_title),
                    body = stringResource(R.string.nearby_permission_body),
                    button = stringResource(R.string.setup_perm_button),
                ) {
                    // After "Don't allow" with no rationale left, Android shows no dialog; only app settings can grant it.
                    if (asks > 0 && activity?.shouldShowRequestPermissionRationale(NEARBY_PERMISSION) == false) {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    } else {
                        ask.launch(NEARBY_PERMISSION)
                    }
                }
                !wifiOn && !hotspotOn -> NoticeCard(
                    title = stringResource(R.string.home_wifi_off_title),
                    body = stringResource(R.string.home_wifi_off_body),
                    button = stringResource(R.string.home_wifi_settings),
                    amber = true,
                ) { context.startActivity(Intent(Settings.Panel.ACTION_WIFI)) }
                else -> {
                    val colors = CarBeamThemeTokens.colors
                    if (hotspotOn && (!wifiOn || hotspotBlocking)) {
                        NoticeCard(
                            title = stringResource(R.string.hotspot_conflict_title),
                            body = stringResource(R.string.hotspot_conflict_nearby_body),
                            button = stringResource(R.string.hotspot_open_settings),
                            amber = true,
                        ) { dev.caraalink.wireless.HotspotNetworkHelper.openHotspotSettings(context) }
                    }
                    if (isWirelessSearchingOrConnecting(connection)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp)
                                .bentoCard(
                                    cornerRadius = 18.dp,
                                    borderColor = colors.warning.copy(alpha = 0.4f),
                                )
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.accent)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.home_connecting_title),
                                    color = colors.textPrimary,
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = connection.target?.name ?: stringResource(R.string.home_searching_body),
                                    color = colors.textSecondary,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.warningContainer)
                                    .border(1.dp, colors.warning.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                                    .clickable {
                                        connecting = null
                                        AppShutdownController.stopActiveLinks(context)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .testTag("nearby_stop_search_btn"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.home_stop_search),
                                    tint = colors.warning,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = stringResource(R.string.home_stop_search),
                                    color = colors.warning,
                                    fontFamily = OutfitFontFamily,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                    Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.nearby_looking), style = MaterialTheme.typography.bodyLarge)
                    }
                    discoveredPeers.forEach { device ->
                        val isRemembered = remembered?.address.equals(device.address, ignoreCase = true)
                        val note = when {
                            connecting == device.address -> R.string.home_connecting_title
                            isRemembered -> R.string.nearby_your_car
                            device.viaHotspot -> R.string.nearby_hotspot_car
                            device.viaWifiLan -> R.string.nearby_wifi_lan_car
                            else -> R.string.nearby_tap
                        }
                        NearbyRow(device, stringResource(note), glow = isRemembered, enabled = connecting == null) {
                            connecting = device.address
                            startWireless(context, device.address, device.name)
                            onConnecting()
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    OutlinedButton(
                        onClick = { showIpDialog = true },
                        enabled = connecting == null,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, colors.cardBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = colors.cardSurface,
                            contentColor = colors.accent,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .height(48.dp)
                            .testTag("nearby_manual_ip_btn"),
                    ) {
                        Text(
                            text = stringResource(R.string.nearby_connect_ip_btn),
                            fontFamily = OutfitFontFamily,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        stringResource(R.string.nearby_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                    )
                }
            }
        }
    }

    if (showIpDialog) {
        val colors = CarBeamThemeTokens.colors
        val suggestedIp = remember(showIpDialog) {
            HotspotNetworkHelper.currentWifiGatewayIp(context)
                ?: AppSettings.lastHotspotCarIp(context)
                ?: ""
        }
        var ipInput by remember(showIpDialog) { mutableStateOf(suggestedIp) }
        var ipError by remember(showIpDialog) { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showIpDialog = false },
            containerColor = colors.cardSurface,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = {
                Text(
                    text = stringResource(R.string.nearby_connect_ip_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.nearby_connect_ip_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                    )
                    OutlinedTextField(
                        value = ipInput,
                        onValueChange = {
                            ipInput = it
                            if (ipError) ipError = false
                        },
                        singleLine = true,
                        isError = ipError,
                        placeholder = { Text(stringResource(R.string.nearby_connect_ip_hint)) },
                        supportingText = if (ipError) {
                            { Text(stringResource(R.string.nearby_connect_ip_error)) }
                        } else {
                            null
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("nearby_ip_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = ipInput.trim()
                        if (!HotspotNetworkHelper.isIpAddress(trimmed)) {
                            ipError = true
                        } else {
                            showIpDialog = false
                            connecting = trimmed
                            startWireless(context, trimmed, "Wi-Fi ($trimmed)")
                            onConnecting()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("nearby_ip_connect_btn"),
                ) {
                    Text(stringResource(R.string.nearby_connect_ip_action))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showIpDialog = false },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("nearby_ip_cancel_btn"),
                ) {
                    Text(stringResource(R.string.action_cancel), color = colors.textSecondary)
                }
            },
        )
    }
}

/** One nearby device as an EV Bento tile; the remembered car is highlighted. */
@Composable
private fun NearbyRow(device: NearbyDevice, note: String, glow: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = CarBeamThemeTokens.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .bentoCard(
                cornerRadius = 20.dp,
                borderColor = if (glow) colors.accent else colors.cardBorder,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(14.dp)
            .testTag("nearby_device_${device.address}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .background(
                    if (device.isCar) colors.accentSoft else colors.canvas,
                    RoundedCornerShape(12.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(if (device.isCar) R.drawable.ic_car else R.drawable.ic_devices),
                contentDescription = null,
                tint = if (device.isCar) colors.accent else colors.textSecondary,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(device.name, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(note, color = if (glow) colors.accent else colors.textSecondary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun NoticeCard(title: String, body: String, button: String, amber: Boolean = false, onClick: () -> Unit) {
    val colors = CarBeamThemeTokens.colors
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .bentoCard(cornerRadius = 22.dp)
            .padding(20.dp),
    ) {
        Text(title, color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(body, color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(16.dp))
        if (amber) AmberButton(button, onClick) else GlowButton(button, onClick)
    }
}
