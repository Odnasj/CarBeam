package dev.caraalink.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.caraalink.R
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.service.UsbLinkForegroundService
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.Dash
import dev.caraalink.ui.theme.DisplayFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SERVER_POLL_MS = 2_000L

/** True while the screen is resumed: polls the head unit server every 2 s. */
@Composable
fun rememberServerRunning(): Boolean {
    var running by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                running = withContext(Dispatchers.IO) { AndroidAutoServer.isRunning() }
                delay(SERVER_POLL_MS)
            }
        }
    }
    return running
}

@Composable
private fun rememberConnection(): ConnectionSnapshot {
    var snapshot by remember { mutableStateOf(ConnectionStateHolder.snapshot) }
    DisposableEffect(Unit) {
        val main = Handler(Looper.getMainLooper())
        val listener: (ConnectionSnapshot) -> Unit = { s -> main.post { snapshot = s } }
        ConnectionStateHolder.addListener(listener)
        onDispose { ConnectionStateHolder.removeListener(listener) }
    }
    return snapshot
}

/** The wordmark on screens without the settings gear. */
@Composable
fun BrandBar(modifier: Modifier = Modifier) {
    Row(
        modifier.padding(horizontal = 24.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CarBeamLogoMark()
        Spacer(Modifier.width(12.dp))
        Column {
            Text(
                stringResource(R.string.app_name).uppercase(),
                color = Dash.Teal,
                fontFamily = DisplayFontFamily,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.6.sp,
            )
            Byline()
        }
    }
}

/** Starts the wireless search: the remembered car, or [address] when the driver picked one. */
fun startWireless(context: Context, address: String? = null, name: String? = null) {
    val intent = Intent(context, UsbLinkForegroundService::class.java).setAction(UsbLinkForegroundService.ACTION_START_WIRELESS)
    if (address != null) intent.putExtra(UsbLinkForegroundService.EXTRA_CAR_ADDRESS, address).putExtra(UsbLinkForegroundService.EXTRA_CAR_NAME, name)
    context.startForegroundService(intent)
}

private fun retryWireless(context: Context, connection: ConnectionSnapshot) {
    val car = carToRetry(connection, AppSettings.wirelessCar(context))
    startWireless(context, car?.address, car?.name)
}

private fun stopLink(context: Context) {
    context.startService(Intent(context, UsbLinkForegroundService::class.java).setAction(UsbLinkForegroundService.ACTION_STOP))
}

@Composable
fun HomeScreen(
    onOpenSettings: () -> Unit,
    onOpenNearby: () -> Unit,
    showSupportBanner: Boolean,
    onOpenSupport: () -> Unit,
    onOpenTutorial: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    onOpenBugReport: () -> Unit = {},
) {
    val context = LocalContext.current
    val serverRunning = rememberServerRunning()
    val connection = rememberConnection()
    val carConnected = connection.phase.isCarConnected()
    val state = homeState(serverRunning, carConnected, connection.wireless)
    val searchName = carToRetry(connection, AppSettings.wirelessCar(context))?.name
    val carName = connection.carName ?: searchName ?: stringResource(R.string.state_connected)
    val alert = state == HomeState.NEEDS_TAP || state == HomeState.NOT_FOUND || state == HomeState.WIFI_OFF

    val mediaState by dev.caraalink.video.CarMediaBridge.state.collectAsStateWithLifecycle()
    var dashboardConfig by remember { mutableStateOf(dev.caraalink.settings.DashboardConfig.load(context)) }
    var activeProfile by remember { mutableStateOf(AppSettings.activeCarProfile(context)) }
    var profileSummary by remember { mutableStateOf(dev.caraalink.settings.CarProfiles.currentSummary(context)) }
    var linkedCarName by remember { mutableStateOf(dev.caraalink.settings.CarProfiles.describeProfile(context, activeProfile)?.linkedCarName) }
    var profileCount by remember { mutableStateOf(dev.caraalink.settings.CarProfiles.listProfiles(context).size) }
    var imageVersion by remember { mutableStateOf(0) }
    val carVisual = remember(activeProfile, connection, imageVersion) {
        dev.caraalink.car.CarImageStore.resolve(context, activeProfile, connection)
    }
    var showProfilesSheet by remember { mutableStateOf(false) }
    var showCustomizerSheet by remember { mutableStateOf(false) }
    var showUsbSheet by remember { mutableStateOf(false) }
    var dimModeActive by rememberSaveable { mutableStateOf(false) }
    var usbPort by remember { mutableStateOf(dev.caraalink.usb.UsbAccessoryHelper.inspectPort(context)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                usbPort = dev.caraalink.usb.UsbAccessoryHelper.inspectPort(context)
                delay(2_000L)
            }
        }
    }

    val openUsbConnect: () -> Unit = {
        when (dev.caraalink.usb.UsbAccessoryHelper.connectOrRequestPermission(context)) {
            is dev.caraalink.usb.UsbConnectResult.Started -> {
                Toast.makeText(context, R.string.home_connecting_title, Toast.LENGTH_SHORT).show()
            }
            is dev.caraalink.usb.UsbConnectResult.PermissionRequested -> {
                Toast.makeText(context, R.string.usb_sheet_permission_toast, Toast.LENGTH_SHORT).show()
            }
            is dev.caraalink.usb.UsbConnectResult.NoAccessory -> {
                showUsbSheet = true
            }
        }
    }

    LaunchedEffect(carConnected) {
        if (carConnected && AppSettings.drivingDimAuto(context)) {
            dimModeActive = true
        } else if (!carConnected) {
            dimModeActive = false
        }
    }

    val updateDashboardConfig: (dev.caraalink.settings.DashboardConfig) -> Unit = { updated ->
        dashboardConfig = updated
        dev.caraalink.settings.DashboardConfig.save(context, updated)
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .dashGlow(
                    when {
                        alert -> Dash.GlowAmber
                        state == HomeState.READY -> Dash.GlowIdle
                        else -> Dash.GlowTeal
                    },
                )
                .systemBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.fillMaxSize().widthIn(max = 600.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                DashTopBar(onOpenSettings)
                HomeQuickActionsBar(
                    onCustomize = { showCustomizerSheet = true },
                    onOpenDiagnostics = onOpenDiagnostics,
                    onOpenBugReport = onOpenBugReport,
                    onOpenTutorial = onOpenTutorial,
                    onToggleDim = { dimModeActive = true },
                )
            if (showSupportBanner) SupportBanner(onOpenSupport, Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(6.dp))
                CockpitTelemetryRibbon(
                    connection = connection,
                    modifier = Modifier.padding(horizontal = 0.dp),
                )
                Spacer(Modifier.height(14.dp))
                val car = painterResource(R.drawable.ic_car)
                val warning = rememberVectorPainter(Icons.Rounded.Warning)
                val carHero: @Composable () -> Unit = {
                    CarAvatarImage(
                        visual = carVisual,
                        contentDescription = carVisual.detected.displayName ?: stringResource(carVisual.style.labelRes),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                when (state) {
                    HomeState.READY -> StatusRing(
                        RingMode.IDLE,
                        car,
                        stringResource(R.string.ring_ready),
                        heroVisual = carHero,
                        onClick = { showProfilesSheet = true },
                    )
                    HomeState.SEARCHING -> StatusRing(
                        RingMode.SPIN,
                        car,
                        stringResource(R.string.ring_searching),
                        heroVisual = carHero,
                        onClick = { showProfilesSheet = true },
                    )
                    HomeState.CONNECTING -> StatusRing(
                        RingMode.SPIN,
                        car,
                        stringResource(R.string.ring_connecting),
                        heroVisual = carHero,
                        onClick = { showProfilesSheet = true },
                    )
                    HomeState.CONNECTED -> StatusRing(
                        RingMode.FULL,
                        car,
                        stringResource(R.string.ring_connected),
                        heroVisual = carHero,
                        onClick = { showProfilesSheet = true },
                    )
                    HomeState.NEEDS_TAP -> StatusRing(RingMode.ALERT, painterResource(R.drawable.ic_touch_app), stringResource(R.string.ring_needs_tap))
                    HomeState.NOT_FOUND -> StatusRing(RingMode.ALERT, warning, stringResource(R.string.ring_not_found))
                    HomeState.WIFI_OFF -> StatusRing(RingMode.ALERT, warning, stringResource(R.string.ring_wifi_off))
                }
                Spacer(Modifier.height(18.dp))
                val title = when (state) {
                    HomeState.READY -> stringResource(R.string.home_ready_title)
                    HomeState.NEEDS_TAP -> stringResource(R.string.home_needs_tap_title)
                    HomeState.CONNECTED -> carName
                    HomeState.SEARCHING, HomeState.CONNECTING -> searchName ?: stringResource(R.string.nearby_your_car)
                    HomeState.NOT_FOUND -> if (connection.wireless == WirelessPhase.FAILED) {
                        stringResource(R.string.home_failed_title, searchName ?: "")
                    } else {
                        stringResource(R.string.home_not_found_title)
                    }
                    HomeState.WIFI_OFF -> stringResource(R.string.home_wifi_off_title)
                }
                val body = when (state) {
                    HomeState.READY -> R.string.home_ready_body
                    HomeState.NEEDS_TAP -> R.string.home_needs_tap_body
                    HomeState.CONNECTED -> R.string.home_connected_body
                    HomeState.SEARCHING -> R.string.home_searching_body
                    HomeState.CONNECTING -> R.string.home_connecting_body
                    HomeState.NOT_FOUND -> R.string.home_not_found_body
                    HomeState.WIFI_OFF -> R.string.home_wifi_off_body
                }
                Text(title, style = MaterialTheme.typography.headlineMedium, color = Dash.Text, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                Text(stringResource(body), style = MaterialTheme.typography.bodyLarge, color = Dash.Muted, textAlign = TextAlign.Center)
                val detectedLabel = carVisual.detected.displayName
                if (!detectedLabel.isNullOrBlank() || state == HomeState.READY) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (!detectedLabel.isNullOrBlank()) {
                            stringResource(R.string.car_image_detected, "$detectedLabel · ${stringResource(carVisual.style.labelRes)}")
                        } else {
                            stringResource(R.string.car_image_tap_hint)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (!detectedLabel.isNullOrBlank()) Dash.Teal else Dash.Cyan,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(Dash.Tile)
                            .border(1.dp, Dash.TileBorder, RoundedCornerShape(12.dp))
                            .clickable { showProfilesSheet = true }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("home_car_badge"),
                    )
                }
                if (state == HomeState.NEEDS_TAP) {
                    Spacer(Modifier.height(16.dp))
                    MenuHint(stringResource(R.string.menu_start_server))
                }
                if (state == HomeState.NOT_FOUND) {
                    connection.suggestion?.let { found ->
                        Spacer(Modifier.height(16.dp))
                        SuggestionTile(found.name) { startWireless(context, found.address, found.name) }
                    }
                }
                Spacer(Modifier.height(16.dp))
                CockpitNowPlayingBar(mediaState = mediaState)
                Spacer(Modifier.height(14.dp))
                for (module in dashboardConfig.visibleModules()) {
                    when (module) {
                        dev.caraalink.settings.HomeModule.PROFILES -> CarProfileModuleCard(
                            activeProfileName = activeProfile,
                            activeSummary = profileSummary,
                            linkedCarName = linkedCarName,
                            savedCount = profileCount,
                            carVisual = carVisual,
                            onOpenProfiles = { showProfilesSheet = true },
                        )
                        dev.caraalink.settings.HomeModule.STREAMING -> StreamingHubCard(
                            config = dashboardConfig,
                            onUpdateConfig = updateDashboardConfig,
                        )
                        dev.caraalink.settings.HomeModule.TELEMETRY -> TelemetryModuleCard(connection = connection)
                        dev.caraalink.settings.HomeModule.QUICK_DIAGNOSTICS -> QuickDiagnosticsModuleCard(
                            lastError = connection.lastError,
                            onOpenDiagnostics = onOpenDiagnostics,
                            onOpenBugReport = onOpenBugReport,
                        )
                        dev.caraalink.settings.HomeModule.TUTORIAL_CARD -> TutorialModuleCard(onOpenTutorial = onOpenTutorial)
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Spacer(Modifier.height(8.dp))
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Telltale(
                        painterResource(R.drawable.ic_server),
                        stringResource(R.string.tile_server),
                        if (serverRunning) Lamp.ON else Lamp.ALERT,
                        Modifier.weight(1f),
                    )
                    val cable = (carConnected && connection.link == CarLink.CABLE) || usbPort.hasAccessory
                    Telltale(
                        painterResource(if (cable) R.drawable.ic_usb else R.drawable.ic_wifi),
                        stringResource(
                            when {
                                cable -> R.string.link_cable_short
                                !carConnected -> R.string.tile_link
                                else -> R.string.link_wireless_short
                            },
                        ),
                        when {
                            carConnected -> Lamp.ON
                            usbPort.hasAccessory -> Lamp.ON
                            state == HomeState.WIFI_OFF -> Lamp.ALERT
                            else -> Lamp.OFF
                        },
                        Modifier.weight(1f),
                    )
                    Telltale(
                        painterResource(R.drawable.ic_car),
                        stringResource(R.string.tile_car),
                        if (carConnected) Lamp.ON else Lamp.OFF,
                        Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(16.dp))
                HomeActions(state, connection, usbPort.hasAccessory, onOpenNearby, openUsbConnect)
                SendLogsLink()
            }
            }
        }

        if (dimModeActive) {
            DrivingDimOverlay(
                carName = carName,
                carConnected = carConnected,
                onExit = { dimModeActive = false },
            )
        }
    }

    if (showProfilesSheet) {
        CarProfilesSheet(
            connectionSnapshot = connection,
            onDismiss = { showProfilesSheet = false },
            onProfileChanged = { newName ->
                activeProfile = newName
                profileSummary = dev.caraalink.settings.CarProfiles.currentSummary(context)
                linkedCarName = dev.caraalink.settings.CarProfiles.describeProfile(context, newName)?.linkedCarName
                profileCount = dev.caraalink.settings.CarProfiles.listProfiles(context).size
                imageVersion++
            },
        )
    }

    if (showCustomizerSheet) {
        DashboardCustomizerSheet(
            config = dashboardConfig,
            onUpdateConfig = updateDashboardConfig,
            onDismiss = { showCustomizerSheet = false },
        )
    }

    if (showUsbSheet) {
        UsbConnectSheet(
            onDismiss = { showUsbSheet = false },
            onOpenDiagnostics = onOpenDiagnostics,
        )
    }
}

@Composable
private fun DrivingDimOverlay(
    carName: String,
    carConnected: Boolean,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        val prev = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (window != null) {
            window.attributes = window.attributes.apply { screenBrightness = 0.06f }
        }
        onDispose {
            if (window != null) {
                window.attributes = window.attributes.apply { screenBrightness = prev }
            }
        }
    }
    BackHandler { onExit() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xF504060D))
            .clickable(onClick = onExit)
            .systemBarsPadding()
            .padding(32.dp)
            .testTag("driving_dim_overlay"),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                painterResource(R.drawable.ic_dim_mode),
                contentDescription = null,
                tint = Dash.Muted.copy(alpha = 0.65f),
                modifier = Modifier.size(42.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text(
                carName,
                style = MaterialTheme.typography.headlineSmall,
                color = Dash.Text.copy(alpha = 0.72f),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(if (carConnected) R.string.home_connected_body else R.string.driving_dim_standby),
                style = MaterialTheme.typography.bodyMedium,
                color = Dash.Muted.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            Text(
                stringResource(R.string.driving_dim_tap_exit),
                style = MaterialTheme.typography.labelLarge,
                color = Dash.Teal.copy(alpha = 0.85f),
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.dp, Dash.TileBorder, RoundedCornerShape(14.dp))
                    .padding(horizontal = 18.dp, vertical = 12.dp),
            )
        }
    }
}

/** The main and secondary actions; each state offers its own next step. */
@Composable
private fun HomeActions(
    state: HomeState,
    connection: ConnectionSnapshot,
    usbHasAccessory: Boolean,
    onOpenNearby: () -> Unit,
    onOpenUsb: () -> Unit,
) {
    val context = LocalContext.current
    when (state) {
        HomeState.READY -> Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UsbActionButton(
                highlighted = usbHasAccessory,
                onClick = onOpenUsb,
                modifier = Modifier.weight(1f),
            )
            GlowButton(
                text = stringResource(R.string.home_connect_wireless_short),
                onClick = onOpenNearby,
                modifier = Modifier.weight(1f).testTag("home_connect_wireless_button"),
            )
        }
        HomeState.SEARCHING, HomeState.CONNECTING -> {
            DashLink(stringResource(R.string.home_use_another_car), onOpenNearby)
            DashLink(stringResource(R.string.home_connect_usb), onOpenUsb)
        }
        HomeState.CONNECTED -> if (connection.link == CarLink.WIRELESS || connection.link == CarLink.CABLE) {
            DashLink(stringResource(R.string.home_disconnect)) { stopLink(context) }
        }
        HomeState.NEEDS_TAP -> AmberButton(stringResource(R.string.open_aa), { AndroidAutoServer.openSettings(context) })
        HomeState.NOT_FOUND -> {
            GlowButton(stringResource(R.string.home_try_again), { retryWireless(context, connection) })
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DashLink(stringResource(R.string.home_choose_car), onOpenNearby)
                DashLink(stringResource(R.string.home_connect_usb), onOpenUsb)
            }
        }
        HomeState.WIFI_OFF -> {
            AmberButton(stringResource(R.string.home_wifi_settings), { context.startActivity(Intent(Settings.Panel.ACTION_WIFI)) })
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DashLink(stringResource(R.string.home_try_again)) { retryWireless(context, connection) }
                DashLink(stringResource(R.string.home_connect_usb), onOpenUsb)
            }
        }
    }
}

@Composable
private fun UsbActionButton(
    highlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    val accent = if (highlighted) Dash.Teal else Dash.Cyan
    Row(
        modifier
            .height(54.dp)
            .clip(shape)
            .background(if (highlighted) Dash.GlowTeal else Dash.Tile)
            .border(1.5.dp, accent.copy(alpha = if (highlighted) 0.9f else 0.6f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp)
            .testTag("home_connect_usb_button"),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_usb),
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            stringResource(R.string.home_connect_usb),
            color = accent,
            fontFamily = DisplayFontFamily,
            fontSize = 14.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
        )
    }
}

/** Zips the logs and opens the share sheet, so a tester far away can send them over any chat app. */
@Composable
fun SendLogsLink() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Spacer(Modifier.height(4.dp))
    DashLink(stringResource(R.string.home_send_logs)) {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { DiagnosticLogger(context, "app").shareAllLogsIntent() } }
                .onSuccess { context.startActivity(Intent.createChooser(it, null)) }
                .onFailure { Toast.makeText(context, it.toString(), Toast.LENGTH_LONG).show() }
        }
    }
}

/** A device with the remembered car's name, one tap away. */
@Composable
private fun SuggestionTile(name: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Dash.Tile)
            .border(1.dp, Dash.Teal.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_car), contentDescription = null, tint = Dash.Teal)
        Spacer(Modifier.width(12.dp))
        Text(stringResource(R.string.home_found_nearby, name), color = Dash.Text, style = MaterialTheme.typography.bodyLarge)
    }
}
