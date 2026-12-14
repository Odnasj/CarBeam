package dev.caraalink.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.caraalink.R
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.audio.AudioOutputTarget
import dev.caraalink.audio.CarAudioRouter
import dev.caraalink.cockpit.CockpitTelemetryMonitor
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.connection.WirelessPhase
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.diagnostics.PerfStats
import dev.caraalink.service.UsbLinkForegroundService
import dev.caraalink.settings.AppSettings
import dev.caraalink.settings.HomeModule
import dev.caraalink.ui.theme.CarBeamThemeTokens
import dev.caraalink.ui.theme.OutfitFontFamily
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

/** The wordmark on onboarding screens without a back arrow. */
@Composable
fun BrandBar(modifier: Modifier = Modifier) {
    val colors = CarBeamThemeTokens.colors
    Row(
        modifier.padding(horizontal = 24.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CarBeamLogoMark()
        Spacer(Modifier.width(12.dp))
        Column {
            Text(
                stringResource(R.string.app_name).uppercase(),
                color = colors.textPrimary,
                fontFamily = OutfitFontFamily,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.4.sp,
            )
            Byline()
        }
    }
}

/** Starts the wireless search: the remembered car, or [address] when the driver picked one. */
fun startWireless(context: Context, address: String? = null, name: String? = null) {
    UsbLinkForegroundService.clearUserStoppedWireless()
    val intent = Intent(context, UsbLinkForegroundService::class.java).setAction(UsbLinkForegroundService.ACTION_START_WIRELESS)
    if (address != null) intent.putExtra(UsbLinkForegroundService.EXTRA_CAR_ADDRESS, address).putExtra(UsbLinkForegroundService.EXTRA_CAR_NAME, name)
    context.startForegroundService(intent)
}

private fun retryWireless(context: Context, connection: ConnectionSnapshot) {
    val car = carToRetry(connection, AppSettings.wirelessCar(context))
    startWireless(context, car?.address, car?.name)
}

private fun stopLink(context: Context) {
    dev.caraalink.service.AppShutdownController.stopActiveLinks(context)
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
    onVoiceClick: () -> Unit = {},
    isVoiceListening: Boolean = false,
    voiceDimTrigger: Int = 0,
) {
    val context = LocalContext.current
    val colors = CarBeamThemeTokens.colors
    val serverRunning = rememberServerRunning()
    val connection = rememberConnection()
    val carConnected = connection.phase.isCarConnected()
    val wirelessBusy = isWirelessSearchingOrConnecting(connection)
    val linkBusy = carConnected || wirelessBusy
    val state = homeState(serverRunning, carConnected, connection.wireless)
    val searchName = carToRetry(connection, AppSettings.wirelessCar(context))?.name
    val carName = connection.carName ?: searchName ?: stringResource(R.string.state_connected)

    val mediaState by dev.caraalink.video.CarMediaBridge.state.collectAsStateWithLifecycle()
    val audioRoute by CarAudioRouter.state.collectAsStateWithLifecycle()
    val telemetryMonitor = remember(context) { CockpitTelemetryMonitor(context) }
    val telemetry by telemetryMonitor.state.collectAsStateWithLifecycle()
    var pureAaMode by remember { mutableStateOf(AppSettings.pureAndroidAutoMode(context)) }
    var dimModeActive by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(mediaState.pureAaMode) {
        pureAaMode = AppSettings.pureAndroidAutoMode(context)
    }

    DisposableEffect(telemetryMonitor) {
        CarAudioRouter.startMonitoring(context)
        onDispose { telemetryMonitor.stop() }
    }

    LaunchedEffect(telemetryMonitor, pureAaMode, carConnected) {
        if (AppSettings.shouldRunBackgroundTelemetry(pureAaMode, carConnected)) {
            telemetryMonitor.start()
        } else {
            telemetryMonitor.stop()
        }
    }

    var perfTick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(pureAaMode, carConnected, dimModeActive) {
        if (pureAaMode && carConnected && dimModeActive) return@LaunchedEffect
        val intervalMs = if (pureAaMode && carConnected) 3_000L else 1_000L
        while (true) {
            delay(intervalMs)
            perfTick++
        }
    }
    val activeFps = remember(perfTick) {
        maxOf(PerfStats.aaFps().toInt(), PerfStats.mirrorFps().toInt())
    }

    var dashboardConfig by remember { mutableStateOf(dev.caraalink.settings.DashboardConfig.load(context)) }
    var activeProfile by remember { mutableStateOf(AppSettings.activeCarProfile(context)) }
    var profileSummary by remember { mutableStateOf(dev.caraalink.settings.CarProfiles.currentSummary(context)) }
    var linkedCarName by remember { mutableStateOf(dev.caraalink.settings.CarProfiles.describeProfile(context, activeProfile)?.linkedCarName) }
    var profileCount by remember { mutableStateOf(dev.caraalink.settings.CarProfiles.listProfiles(context).size) }
    var imageVersion by remember { mutableStateOf(0) }
    var paintVersion by remember { mutableStateOf(0) }
    var showShowroomDialog by remember { mutableStateOf(false) }
    val carVisual = remember(activeProfile, connection, imageVersion) {
        dev.caraalink.car.CarImageStore.resolve(context, activeProfile, connection)
    }
    val activePaint = remember(activeProfile, mediaState.displayPrefsVersion, paintVersion) {
        dev.caraalink.ui.car3d.CarPaintColor.fromKey(AppSettings.carPaintColorKey(context))
    }
    val preferOfficial360 = remember(activeProfile, mediaState.displayPrefsVersion, imageVersion, paintVersion) {
        AppSettings.preferOfficialGeely360(context)
    }
    val geelyModelKey = remember(activeProfile, mediaState.displayPrefsVersion, imageVersion, paintVersion) {
        AppSettings.geelyModelKey(context)
    }
    val activeGeelyModel = remember(carVisual.detected, geelyModelKey) {
        dev.caraalink.car.GeelyOfficialModel.resolve(carVisual.detected, geelyModelKey)
    }
    var showProfilesSheet by remember { mutableStateOf(false) }
    var showCustomizerSheet by remember { mutableStateOf(false) }
    var showUsbSheet by remember { mutableStateOf(false) }
    var showExitAppDialog by remember { mutableStateOf(false) }
    var usbPort by remember { mutableStateOf(dev.caraalink.usb.UsbAccessoryHelper.inspectPort(context)) }
    val carPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            val hint = activeProfile.ifBlank { carVisual.detected.displayName ?: "default" }
            val savedPath = dev.caraalink.car.CarImageStore.importPhotoFromUri(context, uri, hint)
            if (savedPath != null) {
                dev.caraalink.car.CarImageStore.saveSelection(
                    context = context,
                    activeProfileName = activeProfile,
                    modeKey = dev.caraalink.car.ResolvedCarVisual.MODE_CUSTOM,
                    customImagePath = savedPath,
                )
                imageVersion++
            }
        }
    }
    val askLocationPermission = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        telemetryMonitor.refreshLocationTracking()
        UsbLinkForegroundService.requestLocationUpgradeIfRunning(context)
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val usbPortVersion by dev.caraalink.usb.UsbAccessoryHelper.portChangeVersion.collectAsStateWithLifecycle()

    LaunchedEffect(lifecycle, usbPortVersion) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val inspected = dev.caraalink.usb.UsbAccessoryHelper.inspectPort(context)
                usbPort = inspected
                val currentSnap = ConnectionStateHolder.snapshot
                val pendingRetry = dev.caraalink.usb.UsbAccessoryHelper.consumePendingRetryOnResume()
                if (inspected.hasAccessory &&
                    !dev.caraalink.usb.UsbAccessoryHelper.isUserStoppedForAccessory(inspected.firstAccessory)
                ) {
                    if (inspected.hasPermissionForFirst) {
                        if ((pendingRetry || shouldAutoStartUsb(currentSnap)) &&
                            !UsbLinkForegroundService.isUsbSessionActiveOrStarting()
                        ) {
                            dev.caraalink.usb.UsbAccessoryHelper.startUsbSession(
                                context = context,
                                accessory = inspected.firstAccessory!!,
                                forceRestart = false,
                            )
                        }
                    } else if (!currentSnap.phase.isCarConnected()) {
                        dev.caraalink.usb.UsbAccessoryHelper.autoRequestPermissionIfNeeded(
                            context = context,
                            accessory = inspected.firstAccessory,
                        )
                    }
                } else if (currentSnap.wireless == WirelessPhase.HOTSPOT_CONFLICT || currentSnap.wireless == WirelessPhase.WIFI_OFF) {
                    val wifiOn = runCatching {
                        context.getSystemService(android.net.wifi.WifiManager::class.java)?.isWifiEnabled == true
                    }.getOrDefault(false)
                    val hotspotOn = dev.caraalink.wireless.HotspotNetworkHelper.isHotspotActive(context)
                    val hotspotBlocking = !wifiOn && hotspotOn
                    val canScan = context.checkSelfPermission(NEARBY_PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    if (canScan && wifiOn && !hotspotBlocking && shouldAutoConnect(
                            snapshot = currentSnap,
                            hasRememberedCar = AppSettings.wirelessCar(context) != null,
                            userStoppedWireless = UsbLinkForegroundService.isUserStoppedWireless(),
                            hotspotBlocking = false,
                        )
                    ) {
                        retryWireless(context, currentSnap)
                    }
                }
                delay(2_000L)
            }
        }
    }

    val openUsbConnect: () -> Unit = {
        when (val result = dev.caraalink.usb.UsbAccessoryHelper.connectOrRequestPermission(context)) {
            is dev.caraalink.usb.UsbConnectResult.Started -> {
                Toast.makeText(context, R.string.home_connecting_title, Toast.LENGTH_SHORT).show()
            }
            is dev.caraalink.usb.UsbConnectResult.PermissionRequested -> {
                Toast.makeText(context, R.string.usb_sheet_permission_toast, Toast.LENGTH_SHORT).show()
            }
            is dev.caraalink.usb.UsbConnectResult.NoAccessory -> {
                showUsbSheet = true
            }
            is dev.caraalink.usb.UsbConnectResult.Failed -> {
                Toast.makeText(
                    context,
                    context.getString(R.string.usb_connect_failed_toast, result.reason ?: "FGS"),
                    Toast.LENGTH_LONG,
                ).show()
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

    LaunchedEffect(voiceDimTrigger) {
        if (voiceDimTrigger > 0) {
            dimModeActive = true
        }
    }

    val updateDashboardConfig: (dev.caraalink.settings.DashboardConfig) -> Unit = { updated ->
        dashboardConfig = updated
        dev.caraalink.settings.DashboardConfig.save(context, updated)
    }

    val btActive = audioRoute.activeTarget == AudioOutputTarget.BLUETOOTH_A2DP ||
        audioRoute.activeTarget == AudioOutputTarget.BLUETOOTH_BLE

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp
        Row(Modifier.fillMaxSize()) {
            if (useNavigationRail) {
                EvNavigationRail(
                    onOpenNearby = onOpenNearby,
                    onOpenDiagnostics = onOpenDiagnostics,
                    onOpenSettings = onOpenSettings,
                )
            }
            Scaffold(
                modifier = Modifier.weight(1f),
                containerColor = colors.canvas,
                floatingActionButton = {
                    if (!dimModeActive) {
                        VoiceFab(
                            isListening = isVoiceListening,
                            onClick = onVoiceClick,
                        )
                    }
                },
                bottomBar = {
                    if (!useNavigationRail) {
                        EvBottomNavigationBar(
                            onOpenNearby = onOpenNearby,
                            onOpenDiagnostics = onOpenDiagnostics,
                            onOpenSettings = onOpenSettings,
                        )
                    }
                },
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = innerPadding.calculateBottomPadding())
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                // 1. Hero with steel-blue gradient fading smoothly to #F4F6F9
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.heroVerticalBrush),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                            .statusBarsPadding()
                            .padding(horizontal = 20.dp)
                            .padding(top = 12.dp, bottom = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // Top bar: Car Profile selector + Connection state pill + Close App trigger
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .minimumInteractiveComponentSize()
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.16f))
                                    .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape)
                                    .clickable { showProfilesSheet = true }
                                    .padding(horizontal = 14.dp, vertical = 9.dp)
                                    .testTag("home_car_badge"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = activeProfile.ifBlank { stringResource(R.string.profiles_default) },
                                    color = colors.heroContent,
                                    fontFamily = OutfitFontFamily,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = stringResource(R.string.profiles_title),
                                    tint = colors.heroContent,
                                    modifier = Modifier.size(18.dp),
                                )
                            }

                            Spacer(Modifier.width(8.dp))

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                HeroConnectionStatusChip(
                                    state = state,
                                    carName = carName,
                                    link = connection.link,
                                )
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .clickable { showExitAppDialog = true }
                                        .testTag("home_top_exit_btn"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.16f))
                                            .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.action_exit_app_short),
                                            tint = colors.heroContent,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        // Key metrics strip in large Outfit
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(
                                        enabled = !telemetry.hasLocationPermission || !telemetry.gpsEnabled,
                                    ) {
                                        if (!telemetry.hasLocationPermission) {
                                            askLocationPermission.launch(
                                                arrayOf(
                                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                                ),
                                            )
                                        } else if (!telemetry.gpsEnabled) {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                                )
                                            }
                                        }
                                    },
                            ) {
                                val speedUnit = remember(context) { AppSettings.speedUnit(context) }
                                val displaySpeed = telemetry.speedKmh?.let { kmh ->
                                    if (speedUnit == AppSettings.SpeedUnit.MPH) kotlin.math.round(kmh * 0.621371f).toInt() else kmh
                                }
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text(
                                        text = displaySpeed?.toString() ?: "--",
                                        fontFamily = OutfitFontFamily,
                                        fontSize = 36.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.heroContent,
                                        lineHeight = 38.sp,
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = stringResource(
                                            if (speedUnit == AppSettings.SpeedUnit.MPH) R.string.cockpit_speed_unit_mph else R.string.cockpit_speed_unit,
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.heroContentMuted,
                                        modifier = Modifier.padding(bottom = 5.dp),
                                    )
                                }
                                Text(
                                    text = when {
                                        preferOfficial360 && !carVisual.hasCustomPhoto && !geelyModelKey.equals("auto", ignoreCase = true) ->
                                            activeGeelyModel.displayName
                                        !carVisual.detected.displayName.isNullOrBlank() -> carVisual.detected.displayName.orEmpty()
                                        carConnected -> carName
                                        preferOfficial360 && !carVisual.hasCustomPhoto -> activeGeelyModel.displayName
                                        carVisual.isAutoMode -> activeProfile.takeIf { it.isNotBlank() } ?: stringResource(R.string.car_image_default_label)
                                        else -> stringResource(carVisual.style.labelRes)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.heroContentMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                HeroMetricColumn(
                                    value = telemetry.clockText.ifBlank { "--:--" },
                                    label = telemetry.dateText.ifBlank { stringResource(R.string.cockpit_clock_label) },
                                    valueColor = colors.heroContent,
                                    labelColor = colors.heroContentMuted,
                                )
                                HeroMetricColumn(
                                    value = if (carConnected) {
                                        if (connection.link == CarLink.CABLE) "USB" else "Wi-Fi"
                                    } else {
                                        "--"
                                    },
                                    label = when {
                                        carConnected && activeFps > 0 -> "${activeFps} fps"
                                        carConnected -> stringResource(R.string.state_connected)
                                        else -> stringResource(R.string.tile_link)
                                    },
                                    valueColor = colors.heroContent,
                                    labelColor = colors.heroContentMuted,
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        // Central vehicle showcase: interactive 360° 3D vehicle or user's custom photo
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(188.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .then(
                                    if (carVisual.hasCustomPhoto) {
                                        Modifier.clickable {
                                            carPhotoPicker.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                            )
                                        }
                                    } else {
                                        Modifier
                                    },
                                )
                                .testTag("home_car_stage"),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (carVisual.hasCustomPhoto) {
                                CarAvatarImage(
                                    visual = carVisual,
                                    contentDescription = carVisual.detected.displayName ?: stringResource(R.string.car_image_default_label),
                                    modifier = Modifier
                                        .fillMaxWidth(0.96f)
                                        .height(176.dp)
                                        .testTag("home_car_custom_image"),
                                    featherEdges = true,
                                    showGroundShadow = true,
                                )
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(start = 4.dp, bottom = 4.dp)
                                        .minimumInteractiveComponentSize()
                                        .clip(CircleShape)
                                        .background(colors.scrimBadge.copy(alpha = 0.60f))
                                        .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape)
                                        .clickable {
                                            dev.caraalink.car.CarImageStore.saveSelection(
                                                context = context,
                                                activeProfileName = activeProfile,
                                                modeKey = dev.caraalink.car.ResolvedCarVisual.MODE_AUTO,
                                            )
                                            imageVersion++
                                            dev.caraalink.video.CarMediaBridge.notifyDisplayPrefsChanged()
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                        .testTag("home_car_reset_image_btn"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_3d_rotation),
                                        contentDescription = stringResource(R.string.car_3d_use_3d_btn),
                                        tint = colors.info,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.car_3d_use_3d_btn),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.heroContent,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(end = 4.dp, bottom = 4.dp)
                                        .minimumInteractiveComponentSize()
                                        .clip(CircleShape)
                                        .background(colors.scrimBadge)
                                        .border(1.dp, Color.White.copy(alpha = 0.26f), CircleShape)
                                        .clickable {
                                            carPhotoPicker.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                            )
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                        .testTag("home_car_change_image_btn"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = stringResource(R.string.car_image_change_btn),
                                        tint = colors.info,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.car_image_change_btn),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.heroContent,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            } else {
                                dev.caraalink.ui.car3d.GeelyOfficial360Stage(
                                    model = activeGeelyModel,
                                    paintColor = activePaint,
                                    fallbackBodyStyle = if (preferOfficial360) activeGeelyModel.preferredBodyStyle else carVisual.style,
                                    preferOfficial = preferOfficial360,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .testTag("home_car_3d_stage"),
                                    lightsOn = true,
                                    autoRotate = false,
                                    allowFreePitch = false,
                                    allowPinchZoom = false,
                                    showOrbitRing = false,
                                    show360Badge = true,
                                    onOpenShowroom = { showShowroomDialog = true },
                                )
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(start = 4.dp, bottom = 4.dp)
                                        .minimumInteractiveComponentSize()
                                        .clip(CircleShape)
                                        .background(colors.scrimBadge.copy(alpha = 0.72f))
                                        .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape)
                                        .clickable {
                                            carPhotoPicker.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                            )
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                        .testTag("home_car_upload_photo_btn"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = stringResource(R.string.car_image_upload_cta),
                                        tint = colors.heroContent,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.car_image_upload_cta),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.heroContent,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(6.dp))

                        dev.caraalink.ui.car3d.GeelyColorSelectorBar(
                            selected = activePaint,
                            labelColor = colors.heroContent,
                            ringAccentColor = colors.info,
                            onSelect = { paint ->
                                AppSettings.setCarPaintColorKey(context, paint.key)
                                if (carVisual.hasCustomPhoto) {
                                    dev.caraalink.car.CarImageStore.saveSelection(
                                        context = context,
                                        activeProfileName = activeProfile,
                                        modeKey = dev.caraalink.car.ResolvedCarVisual.MODE_AUTO,
                                    )
                                    imageVersion++
                                }
                                paintVersion++
                                dev.caraalink.video.CarMediaBridge.notifyDisplayPrefsChanged()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            tagPrefix = "home_paint",
                        )
                    }
                }

                // Main lower canvas container
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // 2. Single Floating Status Pill
                    FloatingStatusPill(
                        state = state,
                        connection = connection,
                        usbHasAccessory = usbPort.hasAccessory,
                        usbHasPermission = usbPort.hasPermissionForFirst,
                        usbIsChargeOnly = usbPort.isLikelyChargeOnlyOrBadCable,
                        usbHostDevicesCount = usbPort.usbDevicesCount,
                        usbHostSummary = usbPort.usbHostDevicesSummary,
                        showSupportBanner = showSupportBanner,
                        carName = carName,
                        searchName = searchName,
                        onOpenNearby = onOpenNearby,
                        onOpenUsb = openUsbConnect,
                        onOpenDiagnostics = onOpenDiagnostics,
                        onOpenSupport = onOpenSupport,
                        onStopSearch = { stopLink(context) },
                        onRetryHotspot = { retryWireless(context, connection) },
                    )

                    Spacer(Modifier.height(14.dp))

                    // 3. Row of 4 Circular Quick Actions (56.dp circles)
                    val connectLabel = when {
                        carConnected -> stringResource(R.string.home_disconnect)
                        wirelessBusy -> stringResource(R.string.home_stop_search)
                        usbPort.hasAccessory -> stringResource(R.string.home_connect_usb)
                        else -> stringResource(R.string.quick_connect)
                    }
                    EvQuickActionsRow(
                        connectLabel = connectLabel,
                        connectActive = linkBusy || usbPort.hasAccessory,
                        connectIcon = painterResource(
                            if (usbPort.hasAccessory || connection.link == CarLink.CABLE) R.drawable.ic_usb else R.drawable.ic_car,
                        ),
                        onConnectAction = {
                            when {
                                linkBusy -> stopLink(context)
                                usbPort.hasAccessory -> openUsbConnect()
                                else -> onOpenNearby()
                            }
                        },
                        onToggleDim = { dimModeActive = true },
                        audioActive = btActive,
                        audioIcon = painterResource(if (btActive) R.drawable.ic_headphones else R.drawable.ic_volume_up),
                        onToggleAudio = {
                            val next = CarAudioRouter.toggleQuickBluetoothRoute(context)
                            val msg = when {
                                next == AppSettings.AaAudioRoute.DEVICE_ONLY ->
                                    context.getString(R.string.cockpit_audio_switched_phone)
                                audioRoute.bluetoothConnected ->
                                    context.getString(
                                        R.string.cockpit_audio_switched_bt,
                                        audioRoute.bluetoothDeviceName ?: context.getString(R.string.cockpit_audio_bt_generic),
                                    )
                                else -> context.getString(R.string.cockpit_audio_bt_waiting)
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        },
                        onCustomize = { showCustomizerSheet = true },
                    )

                    Spacer(Modifier.height(14.dp))

                    // 4. Lower 2-Column Bento Grid: Primary Link Cards
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        BentoActionTile(
                            icon = painterResource(R.drawable.ic_usb),
                            title = stringResource(R.string.home_connect_usb),
                            subtitle = when {
                                carConnected && connection.link == CarLink.CABLE -> stringResource(R.string.state_connected)
                                usbPort.hasAccessory && usbPort.hasPermissionForFirst -> stringResource(R.string.usb_sheet_connect_now)
                                usbPort.hasAccessory -> stringResource(R.string.usb_sheet_permission_hint)
                                usbPort.isLikelyChargeOnlyOrBadCable -> stringResource(R.string.usb_charge_only_short)
                                usbPort.usbDevicesCount > 0 -> stringResource(R.string.usb_sheet_host_device_detected, usbPort.usbDevicesCount)
                                else -> stringResource(R.string.link_cable_short)
                            },
                            highlighted = (carConnected && connection.link == CarLink.CABLE) || usbPort.hasAccessory,
                            tag = "home_connect_usb_button",
                            onClick = {
                                if (carConnected && connection.link == CarLink.CABLE) {
                                    showUsbSheet = true
                                } else {
                                    openUsbConnect()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        BentoActionTile(
                            icon = painterResource(R.drawable.ic_wifi),
                            title = stringResource(R.string.home_connect_wireless_short),
                            subtitle = when {
                                carConnected && connection.link == CarLink.WIRELESS -> carName
                                !searchName.isNullOrBlank() -> searchName
                                else -> stringResource(R.string.nearby_title)
                            },
                            highlighted = carConnected && connection.link == CarLink.WIRELESS,
                            tag = "home_connect_wireless_button",
                            onClick = onOpenNearby,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }

                    if (carConnected && state == HomeState.NEEDS_TAP) {
                        Spacer(Modifier.height(12.dp))
                        MenuHint(stringResource(R.string.menu_start_server), Modifier.fillMaxWidth())
                    }

                    Spacer(Modifier.height(12.dp))
                    PureAndroidAutoModeCard(
                        enabled = pureAaMode,
                        onToggle = { next ->
                            pureAaMode = next
                            AppSettings.setPureAndroidAutoMode(context, next)
                            dev.caraalink.video.CarMediaBridge.setPureAaMode(next)
                            dev.caraalink.video.CarMediaBridge.notifyDisplayPrefsChanged()
                            if (next) {
                                dev.caraalink.obd.ObdConnectionManager.disconnect()
                            }
                        },
                    )

                    Spacer(Modifier.height(12.dp))
                    CockpitNowPlayingBar(mediaState = mediaState)

                    // Visible customizable Bento modules (pairing compact PROFILES + QUICK_DIAGNOSTICS into 2 columns)
                    val visible = dashboardConfig.visibleModules()
                    val hasProfiles = HomeModule.PROFILES in visible
                    val hasDiag = HomeModule.QUICK_DIAGNOSTICS in visible
                    var pairedShown = false

                    for (module in visible) {
                        when (module) {
                            HomeModule.PROFILES, HomeModule.QUICK_DIAGNOSTICS -> {
                                if (hasProfiles && hasDiag) {
                                    if (!pairedShown) {
                                        pairedShown = true
                                        Spacer(Modifier.height(12.dp))
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(IntrinsicSize.Max),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            CarProfileModuleCard(
                                                activeProfileName = activeProfile,
                                                activeSummary = profileSummary,
                                                linkedCarName = linkedCarName,
                                                savedCount = profileCount,
                                                carVisual = carVisual,
                                                onOpenProfiles = { showProfilesSheet = true },
                                                compact = true,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxHeight(),
                                            )
                                            QuickDiagnosticsModuleCard(
                                                lastError = connection.lastError,
                                                onOpenDiagnostics = onOpenDiagnostics,
                                                onOpenBugReport = onOpenBugReport,
                                                compact = true,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxHeight(),
                                            )
                                        }
                                    }
                                } else if (module == HomeModule.PROFILES) {
                                    Spacer(Modifier.height(12.dp))
                                    CarProfileModuleCard(
                                        activeProfileName = activeProfile,
                                        activeSummary = profileSummary,
                                        linkedCarName = linkedCarName,
                                        savedCount = profileCount,
                                        carVisual = carVisual,
                                        onOpenProfiles = { showProfilesSheet = true },
                                    )
                                } else {
                                    Spacer(Modifier.height(12.dp))
                                    QuickDiagnosticsModuleCard(
                                        lastError = connection.lastError,
                                        onOpenDiagnostics = onOpenDiagnostics,
                                        onOpenBugReport = onOpenBugReport,
                                    )
                                }
                            }
                            HomeModule.STREAMING -> {
                                Spacer(Modifier.height(12.dp))
                                StreamingHubCard(
                                    config = dashboardConfig,
                                    onUpdateConfig = updateDashboardConfig,
                                )
                            }
                            HomeModule.TELEMETRY -> {
                                Spacer(Modifier.height(12.dp))
                                TelemetryModuleCard(connection = connection)
                            }
                            HomeModule.TUTORIAL_CARD -> {
                                Spacer(Modifier.height(12.dp))
                                TutorialModuleCard(onOpenTutorial = onOpenTutorial)
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SendLogsLink()
                        Row(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.warningContainer.copy(alpha = 0.65f))
                                .border(1.dp, colors.warning.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                .clickable { showExitAppDialog = true }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .testTag("home_exit_app_btn"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = null,
                                tint = colors.warning,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.action_exit_app_short),
                                color = colors.warning,
                                fontFamily = OutfitFontFamily,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }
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
                paintVersion++
                dev.caraalink.video.CarMediaBridge.notifyDisplayPrefsChanged()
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

    if (showShowroomDialog) {
        dev.caraalink.ui.car3d.Car3DShowroomDialog(
            visual = carVisual,
            activeProfileName = activeProfile,
            initialPaint = activePaint,
            onPaintSelected = { paint ->
                AppSettings.setCarPaintColorKey(context, paint.key)
                paintVersion++
                dev.caraalink.video.CarMediaBridge.notifyDisplayPrefsChanged()
            },
            onStyleUpdated = {
                imageVersion++
                dev.caraalink.video.CarMediaBridge.notifyDisplayPrefsChanged()
            },
            onOpenProfiles = { showProfilesSheet = true },
            onDismiss = { showShowroomDialog = false },
        )
    }

    if (showExitAppDialog) {
        ExitAppConfirmDialog(
            onDismiss = { showExitAppDialog = false },
            onConfirmExit = {
                showExitAppDialog = false
                dev.caraalink.service.AppShutdownController.shutdownAllServicesAndCloseApp(
                    context = context,
                    activity = context as? android.app.Activity,
                )
            },
        )
    }
}

@Composable
private fun HeroConnectionStatusChip(
    state: HomeState,
    carName: String,
    link: CarLink,
) {
    val colors = CarBeamThemeTokens.colors
    val dotColor = when (state) {
        HomeState.CONNECTED -> colors.success
        HomeState.SEARCHING, HomeState.CONNECTING -> colors.info
        HomeState.NEEDS_TAP, HomeState.NOT_FOUND, HomeState.WIFI_OFF, HomeState.HOTSPOT_CONFLICT -> colors.warning
        HomeState.READY -> colors.heroContent.copy(alpha = 0.85f)
    }
    val label = when (state) {
        HomeState.CONNECTED -> "${stringResource(R.string.ring_connected)} · ${if (link == CarLink.CABLE) "USB" else "Wi-Fi"}"
        HomeState.SEARCHING -> stringResource(R.string.ring_searching)
        HomeState.CONNECTING -> stringResource(R.string.ring_connecting)
        HomeState.NEEDS_TAP -> stringResource(R.string.ring_needs_tap)
        HomeState.NOT_FOUND -> stringResource(R.string.ring_not_found)
        HomeState.WIFI_OFF -> stringResource(R.string.ring_wifi_off)
        HomeState.HOTSPOT_CONFLICT -> stringResource(R.string.ring_hotspot_active)
        HomeState.READY -> stringResource(R.string.ring_ready)
    }
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.16f))
            .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = if (state == HomeState.CONNECTED) "$label · $carName" else label,
            color = colors.heroContent,
            fontFamily = OutfitFontFamily,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HeroMetricColumn(
    value: String,
    label: String,
    valueColor: Color,
    labelColor: Color,
) {
    Column(horizontalAlignment = Alignment.End) {
        Text(
            text = value,
            fontFamily = OutfitFontFamily,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = valueColor,
            maxLines = 1,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FloatingStatusPill(
    state: HomeState,
    connection: ConnectionSnapshot,
    usbHasAccessory: Boolean,
    usbHasPermission: Boolean,
    usbIsChargeOnly: Boolean,
    usbHostDevicesCount: Int,
    usbHostSummary: String?,
    showSupportBanner: Boolean,
    carName: String,
    searchName: String?,
    onOpenNearby: () -> Unit,
    onOpenUsb: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenSupport: () -> Unit,
    onStopSearch: () -> Unit,
    onRetryHotspot: () -> Unit,
) {
    val context = LocalContext.current
    val colors = CarBeamThemeTokens.colors

    data class PillData(
        val title: String,
        val subtitle: String,
        val tint: Color,
        val containerTint: Color,
        val isWarning: Boolean,
        val onClick: () -> Unit,
    )

    val usbInError = connection.link == CarLink.CABLE &&
        connection.phase == dev.caraalink.connection.ConnectionPhase.ERROR
    val usbInHandshake = connection.link == CarLink.CABLE &&
        connection.phase == dev.caraalink.connection.ConnectionPhase.ATTACHED

    val pill = when {
        state != HomeState.CONNECTED && usbHasAccessory && (!usbHasPermission || usbInError || !usbInHandshake) -> PillData(
            title = if (usbInError) {
                stringResource(R.string.usb_sheet_title)
            } else {
                stringResource(R.string.usb_sheet_connect_now)
            },
            subtitle = when {
                usbInError && !connection.lastError.isNullOrBlank() -> connection.lastError
                usbHasPermission -> stringResource(R.string.usb_sheet_ready_hint)
                else -> stringResource(R.string.usb_sheet_permission_hint)
            },
            tint = if (usbInError) colors.warning else colors.success,
            containerTint = if (usbInError) colors.warningContainer else colors.successContainer,
            isWarning = usbInError,
            onClick = onOpenUsb,
        )
        state == HomeState.NEEDS_TAP -> PillData(
            title = stringResource(R.string.home_needs_tap_title),
            subtitle = stringResource(R.string.home_needs_tap_body),
            tint = colors.warning,
            containerTint = colors.warningContainer,
            isWarning = true,
            onClick = { AndroidAutoServer.openSettings(context) },
        )
        state != HomeState.CONNECTED && usbIsChargeOnly -> PillData(
            title = stringResource(R.string.usb_charge_only_title),
            subtitle = stringResource(R.string.usb_charge_only_body),
            tint = colors.warning,
            containerTint = colors.warningContainer,
            isWarning = true,
            onClick = onOpenUsb,
        )
        state != HomeState.CONNECTED && usbHostDevicesCount > 0 -> {
            val baseHint = stringResource(R.string.usb_sheet_host_hint)
            PillData(
                title = stringResource(R.string.usb_sheet_host_device_detected, usbHostDevicesCount),
                subtitle = usbHostSummary?.let { "$baseHint ($it)" } ?: baseHint,
                tint = colors.warning,
                containerTint = colors.warningContainer,
                isWarning = true,
                onClick = onOpenUsb,
            )
        }
        state == HomeState.HOTSPOT_CONFLICT -> PillData(
            title = stringResource(R.string.hotspot_conflict_title),
            subtitle = stringResource(R.string.hotspot_conflict_home_body),
            tint = colors.warning,
            containerTint = colors.warningContainer,
            isWarning = true,
            onClick = { dev.caraalink.wireless.HotspotNetworkHelper.openHotspotSettings(context) },
        )
        state == HomeState.WIFI_OFF -> PillData(
            title = stringResource(R.string.home_wifi_off_title),
            subtitle = stringResource(R.string.home_wifi_off_body),
            tint = colors.warning,
            containerTint = colors.warningContainer,
            isWarning = true,
            onClick = { context.startActivity(Intent(Settings.Panel.ACTION_WIFI)) },
        )
        state == HomeState.NOT_FOUND && connection.suggestion != null -> {
            val found = connection.suggestion
            PillData(
                title = stringResource(R.string.home_found_nearby, found.name),
                subtitle = stringResource(R.string.nearby_tap),
                tint = colors.accent,
                containerTint = colors.accentSoft,
                isWarning = false,
                onClick = { startWireless(context, found.address, found.name) },
            )
        }
        state == HomeState.NOT_FOUND -> PillData(
            title = if (connection.wireless == WirelessPhase.FAILED) {
                stringResource(R.string.home_failed_title, searchName ?: "")
            } else {
                stringResource(R.string.home_not_found_title)
            },
            subtitle = stringResource(R.string.home_try_again),
            tint = colors.warning,
            containerTint = colors.warningContainer,
            isWarning = true,
            onClick = { retryWireless(context, connection) },
        )
        state == HomeState.SEARCHING || state == HomeState.CONNECTING -> PillData(
            title = stringResource(R.string.home_connecting_title),
            subtitle = when {
                connection.hotspotBlockingWifiDirect -> stringResource(R.string.hotspot_conflict_title)
                searchName != null -> searchName
                else -> stringResource(R.string.home_searching_body)
            },
            tint = if (connection.hotspotBlockingWifiDirect) colors.warning else colors.accent,
            containerTint = if (connection.hotspotBlockingWifiDirect) colors.warningContainer else colors.accentSoft,
            isWarning = false,
            onClick = onOpenNearby,
        )
        state == HomeState.CONNECTED -> PillData(
            title = carName,
            subtitle = stringResource(R.string.home_connected_body),
            tint = colors.success,
            containerTint = colors.successContainer,
            isWarning = false,
            onClick = onOpenDiagnostics,
        )
        showSupportBanner -> PillData(
            title = stringResource(R.string.support_banner),
            subtitle = stringResource(R.string.support_if_helped),
            tint = colors.accent,
            containerTint = colors.accentSoft,
            isWarning = false,
            onClick = onOpenSupport,
        )
        else -> PillData(
            title = stringResource(R.string.home_ready_title),
            subtitle = stringResource(R.string.home_ready_body),
            tint = colors.accent,
            containerTint = colors.accentSoft,
            isWarning = false,
            onClick = onOpenNearby,
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 4.dp,
                shape = RoundedCornerShape(22.dp),
                ambientColor = colors.quickActionShadow,
                spotColor = colors.quickActionShadow,
            )
            .clip(RoundedCornerShape(22.dp))
            .background(colors.pillSurface)
            .border(1.dp, colors.pillBorder, RoundedCornerShape(22.dp))
            .clickable(onClick = pill.onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("home_status_pill"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(pill.containerTint),
            contentAlignment = Alignment.Center,
        ) {
            if (pill.isWarning) {
                Icon(
                    Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = pill.tint,
                    modifier = Modifier.size(20.dp),
                )
            } else {
                Icon(
                    painter = painterResource(
                        when {
                            usbHasAccessory && state != HomeState.CONNECTED -> R.drawable.ic_usb
                            state == HomeState.WIFI_OFF -> R.drawable.ic_wifi
                            showSupportBanner && state == HomeState.READY -> R.drawable.ic_coffee
                            else -> R.drawable.ic_car
                        },
                    ),
                    contentDescription = null,
                    tint = pill.tint,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = pill.title,
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = pill.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (state == HomeState.SEARCHING || state == HomeState.CONNECTING) {
            Row(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.warningContainer)
                    .border(1.dp, colors.warning.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                    .clickable(onClick = onStopSearch)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("home_stop_search_btn"),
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
        } else if (state == HomeState.HOTSPOT_CONFLICT) {
            Row(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.accentSoft)
                    .border(1.dp, colors.accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .clickable(onClick = onRetryHotspot)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("home_hotspot_retry_btn"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.hotspot_retry_scan),
                    color = colors.accent,
                    fontFamily = OutfitFontFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        } else {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun BentoActionTile(
    icon: Painter,
    title: String,
    subtitle: String,
    highlighted: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CarBeamThemeTokens.colors
    Column(
        modifier = modifier
            .bentoCard(
                cornerRadius = 22.dp,
                borderColor = if (highlighted) colors.accent.copy(alpha = 0.45f) else colors.cardBorder,
            )
            .clickable(onClick = onClick)
            .padding(16.dp)
            .testTag(tag),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (highlighted) colors.accent else colors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = icon,
                contentDescription = null,
                tint = if (highlighted) MaterialTheme.colorScheme.onPrimary else colors.accent,
                modifier = Modifier.size(20.dp),
            )
        }
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (highlighted) colors.accent else colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun EvBottomNavigationBar(
    onOpenNearby: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.cardSurface),
    ) {
        HorizontalDivider(thickness = 1.dp, color = colors.cardBorder)
        NavigationBar(
            containerColor = colors.cardSurface,
            tonalElevation = 0.dp,
            modifier = Modifier.navigationBarsPadding(),
        ) {
            val itemColors = NavigationBarItemDefaults.colors(
                selectedIconColor = colors.accent,
                selectedTextColor = colors.accent,
                indicatorColor = colors.accentSoft,
                unselectedIconColor = colors.textSecondary,
                unselectedTextColor = colors.textSecondary,
            )
            NavigationBarItem(
                selected = true,
                onClick = {},
                icon = { Icon(Icons.Rounded.Home, contentDescription = null) },
                label = { Text(stringResource(R.string.nav_home), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = itemColors,
                modifier = Modifier.testTag("nav_home_tab"),
            )
            NavigationBarItem(
                selected = false,
                onClick = onOpenNearby,
                icon = { Icon(painterResource(R.drawable.ic_car), contentDescription = null, modifier = Modifier.size(22.dp)) },
                label = { Text(stringResource(R.string.nav_nearby), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = itemColors,
                modifier = Modifier.testTag("nav_nearby_tab"),
            )
            NavigationBarItem(
                selected = false,
                onClick = onOpenDiagnostics,
                icon = { Icon(painterResource(R.drawable.ic_diagnostics), contentDescription = null, modifier = Modifier.size(22.dp)) },
                label = { Text(stringResource(R.string.diagnostics_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = itemColors,
                modifier = Modifier.testTag("nav_diagnostics_tab"),
            )
            NavigationBarItem(
                selected = false,
                onClick = onOpenSettings,
                icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                label = { Text(stringResource(R.string.settings), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = itemColors,
                modifier = Modifier.testTag("nav_settings_tab"),
            )
        }
    }
}

@Composable
private fun EvNavigationRail(
    onOpenNearby: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxHeight()
            .background(colors.cardSurface),
    ) {
        NavigationRail(
            containerColor = colors.cardSurface,
            modifier = Modifier
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            val itemColors = NavigationRailItemDefaults.colors(
                selectedIconColor = colors.accent,
                selectedTextColor = colors.accent,
                indicatorColor = colors.accentSoft,
                unselectedIconColor = colors.textSecondary,
                unselectedTextColor = colors.textSecondary,
            )
            Spacer(Modifier.height(8.dp))
            NavigationRailItem(
                selected = true,
                onClick = {},
                icon = { Icon(Icons.Rounded.Home, contentDescription = null) },
                label = { Text(stringResource(R.string.nav_home), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = itemColors,
                modifier = Modifier.testTag("nav_home_tab"),
            )
            NavigationRailItem(
                selected = false,
                onClick = onOpenNearby,
                icon = { Icon(painterResource(R.drawable.ic_car), contentDescription = null, modifier = Modifier.size(22.dp)) },
                label = { Text(stringResource(R.string.nav_nearby), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = itemColors,
                modifier = Modifier.testTag("nav_nearby_tab"),
            )
            NavigationRailItem(
                selected = false,
                onClick = onOpenDiagnostics,
                icon = { Icon(painterResource(R.drawable.ic_diagnostics), contentDescription = null, modifier = Modifier.size(22.dp)) },
                label = { Text(stringResource(R.string.diagnostics_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = itemColors,
                modifier = Modifier.testTag("nav_diagnostics_tab"),
            )
            NavigationRailItem(
                selected = false,
                onClick = onOpenSettings,
                icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                label = { Text(stringResource(R.string.settings), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = itemColors,
                modifier = Modifier.testTag("nav_settings_tab"),
            )
        }
        VerticalDivider(thickness = 1.dp, color = colors.cardBorder)
    }
}

@Composable
private fun PureAndroidAutoModeCard(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .bentoCard(
                cornerRadius = 22.dp,
                borderColor = if (enabled) colors.accent.copy(alpha = 0.55f) else colors.cardBorder,
            )
            .minimumInteractiveComponentSize()
            .clickable { onToggle(!enabled) }
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("home_pure_aa_card"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (enabled) colors.accent else colors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_brand_aa),
                contentDescription = null,
                tint = if (enabled) MaterialTheme.colorScheme.onPrimary else colors.accent,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.pure_aa_mode_title),
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (enabled) {
                    stringResource(R.string.pure_aa_mode_active_badge)
                } else {
                    stringResource(R.string.pure_aa_mode_desc)
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (enabled) colors.accent else colors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = enabled,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = colors.accent,
                uncheckedThumbColor = colors.textSecondary,
                uncheckedTrackColor = colors.canvas,
                uncheckedBorderColor = colors.cardBorder,
            ),
            modifier = Modifier.testTag("home_pure_aa_switch"),
        )
    }
}

/** Zips the logs and opens the share sheet, so a tester far away can send them over any chat app. */
@Composable
fun SendLogsLink() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    DashLink(stringResource(R.string.home_send_logs)) {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { DiagnosticLogger(context, "app").shareAllLogsIntent() } }
                .onSuccess { context.startActivity(Intent.createChooser(it, null)) }
                .onFailure { Toast.makeText(context, it.toString(), Toast.LENGTH_LONG).show() }
        }
    }
}
