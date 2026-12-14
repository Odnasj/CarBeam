package dev.caraalink.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.caraalink.R
import dev.caraalink.audio.AudioOutputTarget
import dev.caraalink.audio.AudioRouteSnapshot
import dev.caraalink.audio.CarAudioRouter
import dev.caraalink.cockpit.CarWeatherRepository
import dev.caraalink.cockpit.CockpitTelemetryMonitor
import dev.caraalink.cockpit.SpeedSource
import dev.caraalink.cockpit.WeatherCondition
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.diagnostics.PerfStats
import dev.caraalink.obd.ObdConnectionManager
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.CarBeamThemeTokens
import dev.caraalink.ui.theme.OutfitFontFamily
import dev.caraalink.video.CarDisplay
import dev.caraalink.video.CarMediaBridge
import dev.caraalink.video.CarMediaState
import dev.caraalink.video.WebMediaCommand
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * EV Bento telemetry card: live GPS speed, digital clock, link & FPS status,
 * and interactive Bluetooth audio route selector bar.
 */
@Composable
fun CockpitTelemetryRibbon(
    connection: ConnectionSnapshot,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = CarBeamThemeTokens.colors
    val monitor = remember(context) { CockpitTelemetryMonitor(context) }
    val telemetry by monitor.state.collectAsStateWithLifecycle()
    val obd by ObdConnectionManager.state.collectAsStateWithLifecycle()
    val audioRoute by CarAudioRouter.state.collectAsStateWithLifecycle()

    DisposableEffect(monitor) {
        CarAudioRouter.startMonitoring(context)
        monitor.start()
        onDispose { monitor.stop() }
    }

    var perfTick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000L)
            perfTick++
        }
    }
    val activeFps = remember(perfTick) {
        maxOf(PerfStats.aaFps().toInt(), PerfStats.mirrorFps().toInt())
    }

    val askLocation = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        monitor.refreshLocationTracking()
    }

    val btActive = audioRoute.activeTarget == AudioOutputTarget.BLUETOOTH_A2DP ||
        audioRoute.activeTarget == AudioOutputTarget.BLUETOOTH_BLE
    val btTint by animateColorAsState(
        targetValue = when {
            btActive -> colors.success
            audioRoute.bluetoothConnected && audioRoute.setting == AppSettings.AaAudioRoute.DEVICE_ONLY -> colors.warning
            else -> colors.accent
        },
        label = "btTint",
    )

    val trackBg = if (colors.isDark) colors.cardElevated else colors.canvas
    val speedUnit = remember(context) { AppSettings.speedUnit(context) }

    Column(
        modifier
            .fillMaxWidth()
            .bentoCard(cornerRadius = 22.dp)
            .padding(14.dp)
            .testTag("cockpit_telemetry_ribbon"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Live ECU/GPS speed tile
            val speedOk = telemetry.speedSource == SpeedSource.ECU || telemetry.hasLocationPermission
            Column(
                Modifier
                    .weight(1.1f)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(trackBg)
                    .border(
                        1.dp,
                        if (speedOk) colors.cardBorder else colors.warning.copy(alpha = 0.55f),
                        RoundedCornerShape(14.dp),
                    )
                    .clickable {
                        if (!telemetry.hasLocationPermission) {
                            askLocation.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                ),
                            )
                        } else if (!telemetry.gpsEnabled && telemetry.speedSource != SpeedSource.ECU) {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("cockpit_speed_tile"),
            ) {
                val displaySpeed = telemetry.speedKmh?.let { kmh ->
                    if (speedUnit == AppSettings.SpeedUnit.MPH) (kmh * 0.621371f).toInt() else kmh
                }
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        displaySpeed?.toString() ?: "--",
                        fontFamily = OutfitFontFamily,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (displaySpeed != null) colors.accent else colors.textPrimary,
                    )
                    Text(
                        stringResource(
                            if (speedUnit == AppSettings.SpeedUnit.MPH) R.string.cockpit_speed_unit_mph else R.string.cockpit_speed_unit,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }
                Text(
                    when {
                        telemetry.speedSource == SpeedSource.ECU -> stringResource(R.string.cockpit_source_ecu)
                        !telemetry.hasLocationPermission -> stringResource(R.string.cockpit_tap_gps)
                        !telemetry.gpsEnabled -> stringResource(R.string.cockpit_gps_off)
                        else -> stringResource(R.string.cockpit_gps_live)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        telemetry.speedSource == SpeedSource.ECU -> colors.success
                        telemetry.hasLocationPermission -> colors.textSecondary
                        else -> colors.warning
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Clock + date tile
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(trackBg)
                    .border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(
                    telemetry.clockText.ifBlank { "--:--" },
                    fontFamily = OutfitFontFamily,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                )
                Text(
                    telemetry.dateText,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Link & FPS tile
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(trackBg)
                    .border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                val linkTitle = if (connection.phase.isCarConnected()) {
                    if (connection.link == CarLink.CABLE) "USB" else "Wi-Fi"
                } else {
                    "--"
                }
                Text(
                    linkTitle,
                    fontFamily = OutfitFontFamily,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (connection.phase.isCarConnected()) colors.accent else colors.textPrimary,
                    maxLines = 1,
                )
                val linkBadge = when {
                    connection.phase.isCarConnected() && activeFps > 0 -> "${activeFps} fps"
                    connection.phase.isCarConnected() -> stringResource(R.string.state_connected)
                    else -> stringResource(R.string.telemetry_idle)
                }
                Text(
                    linkBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (connection.phase.isCarConnected()) colors.accent else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Compact live Trip Summary + optional OBD Engine badge
        val tripDistValue = if (speedUnit == AppSettings.SpeedUnit.MPH) {
            telemetry.tripDistanceKm * 0.621371
        } else {
            telemetry.tripDistanceKm
        }
        val distUnit = if (speedUnit == AppSettings.SpeedUnit.MPH) "mi" else "km"
        val distText = String.format(Locale.US, "%.1f %s", tripDistValue, distUnit)
        val durSec = telemetry.tripDurationSec
        val durText = if (durSec >= 3600L) {
            String.format(Locale.US, "%dh %02dm", durSec / 3600L, (durSec % 3600L) / 60L)
        } else {
            String.format(Locale.US, "%02d:%02d", durSec / 60L, durSec % 60L)
        }
        val avgDisplay = if (speedUnit == AppSettings.SpeedUnit.MPH) {
            (telemetry.tripAvgSpeedKmh * 0.621371f).toInt()
        } else {
            telemetry.tripAvgSpeedKmh
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(trackBg)
                .border(1.dp, colors.cardBorder, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                stringResource(R.string.cockpit_trip_label) + " · " +
                    stringResource(R.string.cockpit_trip_summary, distText, durText, avgDisplay),
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (obd.isConnected) {
                val obdMini = listOfNotNull(
                    obd.rpm?.let { "${it}rpm" },
                    obd.coolantTempC?.let { "${it}°C" },
                    obd.voltageV?.let { String.format(Locale.US, "%.1fV", it) },
                ).joinToString(" · ")
                if (obdMini.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        obdMini,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.success,
                        maxLines = 1,
                    )
                }
            }
        }

        // Interactive Bluetooth audio selector row
        BluetoothAudioRouteBar(
            audioRoute = audioRoute,
            btTint = btTint,
            onToggleRoute = {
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
            onOpenBtSettings = {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
        )
    }
}

@Composable
private fun BluetoothAudioRouteBar(
    audioRoute: AudioRouteSnapshot,
    btTint: Color,
    onToggleRoute: () -> Unit,
    onOpenBtSettings: () -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    val btActive = audioRoute.activeTarget == AudioOutputTarget.BLUETOOTH_A2DP ||
        audioRoute.activeTarget == AudioOutputTarget.BLUETOOTH_BLE
    val statusText = when {
        btActive -> stringResource(
            R.string.cockpit_audio_bt_active,
            audioRoute.bluetoothDeviceName ?: stringResource(R.string.cockpit_audio_bt_generic),
        )
        audioRoute.bluetoothConnected && audioRoute.setting == AppSettings.AaAudioRoute.DEVICE_ONLY ->
            stringResource(R.string.cockpit_audio_forced_phone)
        audioRoute.setting == AppSettings.AaAudioRoute.DEVICE_ONLY ->
            stringResource(R.string.cockpit_audio_forced_phone)
        else -> stringResource(R.string.cockpit_audio_phone_no_bt)
    }

    Row(
        Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .background(btTint.copy(alpha = if (colors.isDark) 0.14f else 0.08f))
            .border(1.dp, btTint.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .clickable(onClick = onToggleRoute)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("cockpit_audio_route_bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(btTint),
        )
        Column(Modifier.weight(1f)) {
            Text(
                statusText,
                style = MaterialTheme.typography.labelLarge,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(
                    if (audioRoute.setting == AppSettings.AaAudioRoute.DEVICE_ONLY) {
                        R.string.cockpit_audio_tap_bt
                    } else {
                        R.string.cockpit_audio_tap_phone
                    },
                ),
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        OutlinedButton(
            onClick = onOpenBtSettings,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, btTint.copy(alpha = 0.45f)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = btTint),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            modifier = Modifier
                .height(48.dp)
                .testTag("cockpit_bt_settings_button"),
        ) {
            Text(
                stringResource(R.string.cockpit_bt_button),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

/**
 * Active media / Now Playing Bento card. Controls projected car web media directly when active,
 * or dispatches standard media transport keys to the phone's active media player.
 */
@Composable
fun CockpitNowPlayingBar(
    mediaState: CarMediaState,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = CarBeamThemeTokens.colors
    var musicActive by remember { mutableStateOf(CarAudioRouter.isSystemMusicActive(context)) }
    val sessionMeta by dev.caraalink.media.CarMediaSessionStore.state.collectAsStateWithLifecycle()
    var progressTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(Unit) {
        dev.caraalink.media.CarMediaSessionStore.refreshPermission(context)
        while (true) {
            musicActive = CarAudioRouter.isSystemMusicActive(context)
            progressTick++
            delay(1_000L)
        }
    }

    val isWeb = mediaState.hasCarDisplay && mediaState.mode == CarDisplay.Mode.MEDIA_WEB
    val webHost = remember(mediaState.activeWebUrl) {
        mediaState.activeWebUrl?.let { runCatching { Uri.parse(it).host?.removePrefix("www.") }.getOrNull() }
    }
    val hasSessionTrack = !isWeb && !sessionMeta.title.isNullOrBlank()
    val playing = when {
        isWeb -> mediaState.webPlaying
        sessionMeta.isPlaying -> true
        else -> musicActive
    }
    val headline = when {
        isWeb -> mediaState.activeWebTitle ?: webHost ?: stringResource(R.string.streaming_car_active)
        hasSessionTrack -> sessionMeta.title.orEmpty()
        musicActive -> stringResource(R.string.cockpit_media_playing)
        else -> stringResource(R.string.cockpit_media_ready)
    }
    val subtitle = when {
        isWeb -> webHost ?: stringResource(R.string.streaming_web_badge)
        hasSessionTrack -> sessionMeta.artist?.takeIf { it.isNotBlank() }
            ?: sessionMeta.appName?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.cockpit_media_subtitle)
        mediaState.hasCarDisplay && mediaState.mode == CarDisplay.Mode.COCKPIT ->
            stringResource(R.string.cockpit_car_mode_active)
        mediaState.hasCarDisplay && mediaState.mode == CarDisplay.Mode.AA ->
            stringResource(R.string.home_connected_body)
        else -> stringResource(R.string.cockpit_media_subtitle)
    }
    val showProgress = !isWeb && sessionMeta.durationMs > 0L && hasSessionTrack
    val posMs = remember(sessionMeta, progressTick) { sessionMeta.currentPositionMs() }
    val progressFraction = if (showProgress) {
        (posMs.toFloat() / sessionMeta.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Column(
        modifier
            .fillMaxWidth()
            .bentoCard(cornerRadius = 22.dp)
            .padding(16.dp)
            .testTag("cockpit_now_playing_bar"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val artBitmap = if (!isWeb) sessionMeta.albumArt else null
            Box(
                Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(if (isWeb || playing) colors.accentSoft else colors.canvas)
                    .border(
                        1.dp,
                        if (isWeb || playing) colors.accent.copy(alpha = 0.35f) else colors.cardBorder,
                        RoundedCornerShape(13.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (artBitmap != null) {
                    Image(
                        bitmap = artBitmap.asImageBitmap(),
                        contentDescription = headline,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(46.dp),
                    )
                } else {
                    Icon(
                        painterResource(R.drawable.ic_music_note),
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    headline,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (showProgress) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { progressFraction },
                    color = colors.accent,
                    trackColor = colors.cardBorder,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        dev.caraalink.media.NowPlayingMetadata.formatDurationMs(posMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                    )
                    Text(
                        dev.caraalink.media.NowPlayingMetadata.formatDurationMs(sessionMeta.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                    )
                }
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TransportButton(
                iconRes = R.drawable.ic_skip_previous,
                contentDescription = stringResource(R.string.cockpit_media_prev),
                tag = "cockpit_media_prev",
                modifier = Modifier.weight(1f),
            ) {
                CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            }

            TransportButton(
                iconRes = if ((isWeb && mediaState.webPlaying) || (!isWeb && musicActive)) {
                    R.drawable.ic_pause
                } else {
                    R.drawable.ic_play_arrow
                },
                contentDescription = stringResource(R.string.cockpit_media_play_pause),
                highlighted = true,
                tag = "cockpit_media_play_pause",
                modifier = Modifier.weight(1.2f),
            ) {
                if (isWeb) {
                    CarMediaBridge.sendWebCommand(WebMediaCommand.PLAY_PAUSE)
                } else {
                    CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                }
            }

            TransportButton(
                iconRes = R.drawable.ic_skip_next,
                contentDescription = stringResource(R.string.cockpit_media_next),
                tag = "cockpit_media_next",
                modifier = Modifier.weight(1f),
            ) {
                CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_NEXT)
            }

            if (mediaState.hasCarDisplay && (!mediaState.pureAaMode || mediaState.mode != CarDisplay.Mode.AA)) {
                val showReturnAa = mediaState.mode != CarDisplay.Mode.AA || mediaState.pureAaMode
                OutlinedButton(
                    onClick = {
                        if (showReturnAa) {
                            CarMediaBridge.returnToAndroidAuto()
                        } else {
                            CarMediaBridge.openCockpit()
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = colors.accentSoft.copy(alpha = 0.55f),
                        contentColor = colors.accent,
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier
                        .weight(1.5f)
                        .height(48.dp)
                        .testTag("cockpit_car_screen_switch"),
                ) {
                    Text(
                        stringResource(
                            if (showReturnAa) R.string.streaming_return_aa else R.string.cockpit_open_on_car,
                        ),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun TransportButton(
    iconRes: Int,
    contentDescription: String,
    tag: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (highlighted) colors.accent.copy(alpha = 0.45f) else colors.cardBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (highlighted) colors.accentSoft else colors.canvas,
            contentColor = if (highlighted) colors.accent else colors.textPrimary,
        ),
        contentPadding = PaddingValues(0.dp),
        modifier = modifier
            .height(48.dp)
            .semantics { this.contentDescription = contentDescription }
            .testTag(tag),
    ) {
        Icon(
            painterResource(iconRes),
            contentDescription = contentDescription,
            tint = if (highlighted) colors.accent else colors.textPrimary,
            modifier = Modifier.size(22.dp),
        )
    }
}

/**
 * EV Bento weather card backed by [CarWeatherRepository] that adapts automatically
 * to both Phone Light and Car Display Dark themes.
 */
@Composable
fun CockpitWeatherCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = CarBeamThemeTokens.colors
    val weather by CarWeatherRepository.state.collectAsStateWithLifecycle()
    val speedUnit = remember(context) { AppSettings.speedUnit(context) }

    LaunchedEffect(context) {
        CarWeatherRepository.refreshIfNeeded(context)
    }

    val tempText = weather.formatTemperature(speedUnit)
    Row(
        modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .bentoCard(cornerRadius = 22.dp)
            .clickable { CarWeatherRepository.refreshIfNeeded(context, force = true) }
            .padding(16.dp)
            .testTag("cockpit_weather_card"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(colors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            CockpitWeatherEmblem(
                condition = weather.condition,
                modifier = Modifier.size(30.dp),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = tempText ?: "--°",
                fontFamily = OutfitFontFamily,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
            )
            Text(
                text = when {
                    weather.isLoading && tempText == null -> stringResource(R.string.cockpit_weather_loading)
                    weather.condition != null -> stringResource(weather.condition!!.labelRes)
                    else -> stringResource(R.string.cockpit_weather_unavailable)
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CockpitWeatherEmblem(
    condition: WeatherCondition?,
    modifier: Modifier = Modifier,
) {
    val colors = CarBeamThemeTokens.colors
    val cloudColor = if (colors.isDark) colors.textPrimary else colors.heroGradientMid
    val sunColor = colors.warning
    val rainColor = colors.accent
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = minOf(size.width, size.height) * 0.45f

        fun drawSun(sx: Float, sy: Float, sr: Float) {
            drawCircle(color = sunColor, radius = sr * 0.52f, center = Offset(sx, sy))
            val strokeW = maxOf(2f, sr * 0.14f)
            for (i in 0 until 8) {
                val a = Math.toRadians(i * 45.0)
                drawLine(
                    color = sunColor,
                    start = Offset(
                        sx + (kotlin.math.cos(a) * sr * 0.72f).toFloat(),
                        sy + (kotlin.math.sin(a) * sr * 0.72f).toFloat(),
                    ),
                    end = Offset(
                        sx + (kotlin.math.cos(a) * sr * 0.96f).toFloat(),
                        sy + (kotlin.math.sin(a) * sr * 0.96f).toFloat(),
                    ),
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round,
                )
            }
        }

        fun DrawScope.drawCloud(clx: Float, cly: Float, cr: Float) {
            drawCircle(color = cloudColor, radius = cr * 0.36f, center = Offset(clx - cr * 0.34f, cly + cr * 0.10f))
            drawCircle(color = cloudColor, radius = cr * 0.32f, center = Offset(clx + cr * 0.30f, cly + cr * 0.14f))
            drawCircle(color = cloudColor, radius = cr * 0.44f, center = Offset(clx - cr * 0.04f, cly - cr * 0.12f))
            drawRoundRect(
                color = cloudColor,
                topLeft = Offset(clx - cr * 0.34f, cly + cr * 0.04f),
                size = Size(cr * 0.66f, cr * 0.42f),
                cornerRadius = CornerRadius(cr * 0.15f, cr * 0.15f),
            )
        }

        when (condition ?: WeatherCondition.CLOUDY) {
            WeatherCondition.CLEAR -> drawSun(cx, cy, r * 0.68f)
            WeatherCondition.CLOUDY -> {
                drawSun(cx + r * 0.22f, cy - r * 0.20f, r * 0.42f)
                drawCloud(cx - r * 0.06f, cy + r * 0.12f, r * 0.56f)
            }
            WeatherCondition.FOG -> {
                val strokeW = maxOf(2.5f, r * 0.14f)
                listOf(-0.28f, 0f, 0.28f).forEach { dy ->
                    drawLine(
                        color = rainColor,
                        start = Offset(cx - r * 0.48f, cy + r * dy),
                        end = Offset(cx + r * 0.48f, cy + r * dy),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round,
                    )
                }
            }
            WeatherCondition.DRIZZLE, WeatherCondition.RAIN -> {
                drawCloud(cx, cy - r * 0.14f, r * 0.54f)
                val strokeW = maxOf(2f, r * 0.12f)
                listOf(-0.24f, 0f, 0.24f).forEach { dx ->
                    drawLine(
                        color = rainColor,
                        start = Offset(cx + r * dx, cy + r * 0.28f),
                        end = Offset(cx + r * (dx - 0.10f), cy + r * 0.54f),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round,
                    )
                }
            }
            WeatherCondition.SNOW -> {
                drawCloud(cx, cy - r * 0.14f, r * 0.52f)
                listOf(-0.24f, 0f, 0.24f).forEach { dx ->
                    drawCircle(
                        color = cloudColor,
                        radius = maxOf(2f, r * 0.09f),
                        center = Offset(cx + r * dx, cy + r * 0.42f),
                    )
                }
            }
            WeatherCondition.STORM -> {
                drawCloud(cx, cy - r * 0.16f, r * 0.52f)
                val bolt = Path().apply {
                    moveTo(cx + r * 0.06f, cy + r * 0.12f)
                    lineTo(cx - r * 0.16f, cy + r * 0.38f)
                    lineTo(cx + r * 0.02f, cy + r * 0.38f)
                    lineTo(cx - r * 0.10f, cy + r * 0.64f)
                    lineTo(cx + r * 0.22f, cy + r * 0.28f)
                    lineTo(cx + r * 0.04f, cy + r * 0.28f)
                    close()
                }
                drawPath(path = bolt, color = sunColor)
            }
        }
    }
}
