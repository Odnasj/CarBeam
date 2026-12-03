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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import dev.caraalink.cockpit.CockpitTelemetryMonitor
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.diagnostics.PerfStats
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.Dash
import dev.caraalink.ui.theme.DisplayFontFamily
import dev.caraalink.video.CarDisplay
import dev.caraalink.video.CarMediaBridge
import dev.caraalink.video.CarMediaState
import dev.caraalink.video.WebMediaCommand
import kotlinx.coroutines.delay

/**
 * Top automotive telemetry ribbon: live GPS speed, digital clock, phone battery,
 * and an interactive Bluetooth audio route selector pill.
 */
@Composable
fun CockpitTelemetryRibbon(
    connection: ConnectionSnapshot,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val monitor = remember(context) { CockpitTelemetryMonitor(context) }
    val telemetry by monitor.state.collectAsStateWithLifecycle()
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
            btActive -> Dash.Blue
            audioRoute.bluetoothConnected && audioRoute.setting == AppSettings.AaAudioRoute.DEVICE_ONLY -> Dash.Amber
            else -> Dash.Cyan
        },
        label = "btTint",
    )

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.linearGradient(
                    listOf(Dash.TileElevated, Dash.Tile),
                ),
            )
            .border(1.dp, Dash.TileBorder, RoundedCornerShape(18.dp))
            .padding(12.dp)
            .testTag("cockpit_telemetry_ribbon"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Live GPS speed tile
            Column(
                Modifier
                    .weight(1.1f)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Dash.Track)
                    .border(
                        1.dp,
                        if (telemetry.hasLocationPermission) Dash.TileBorder else Dash.Amber.copy(alpha = 0.5f),
                        RoundedCornerShape(12.dp),
                    )
                    .clickable {
                        if (!telemetry.hasLocationPermission) {
                            askLocation.launch(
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
                    }
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("cockpit_speed_tile"),
            ) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        telemetry.speedKmh?.toString() ?: "--",
                        fontFamily = DisplayFontFamily,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (telemetry.speedKmh != null) Dash.Teal else Dash.Text,
                    )
                    Text(
                        stringResource(R.string.cockpit_speed_unit),
                        style = MaterialTheme.typography.labelSmall,
                        color = Dash.Muted,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }
                Text(
                    when {
                        !telemetry.hasLocationPermission -> stringResource(R.string.cockpit_tap_gps)
                        !telemetry.gpsEnabled -> stringResource(R.string.cockpit_gps_off)
                        else -> stringResource(R.string.cockpit_gps_live)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (telemetry.hasLocationPermission) Dash.Muted else Dash.Amber,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Clock + date tile
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Dash.Track)
                    .border(1.dp, Dash.TileBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(
                    telemetry.clockText.ifBlank { "--:--" },
                    fontFamily = DisplayFontFamily,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Dash.Text,
                )
                Text(
                    telemetry.dateText,
                    style = MaterialTheme.typography.labelSmall,
                    color = Dash.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Battery & FPS link tile
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Dash.Track)
                    .border(1.dp, Dash.TileBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(
                    buildString {
                        append("${telemetry.batteryPercent}%")
                        if (telemetry.isCharging) append(" ⚡")
                    },
                    fontFamily = DisplayFontFamily,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = when {
                        telemetry.isCharging -> Dash.Blue
                        telemetry.batteryPercent <= 20 -> Dash.Amber
                        else -> Dash.Text
                    },
                )
                val linkBadge = when {
                    connection.phase.isCarConnected() && activeFps > 0 ->
                        "${if (connection.link == CarLink.CABLE) "USB" else "Wi-Fi"} · ${activeFps}fps"
                    connection.phase.isCarConnected() ->
                        if (connection.link == CarLink.CABLE) "USB" else "Wi-Fi"
                    else -> stringResource(R.string.telemetry_idle)
                }
                Text(
                    linkBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (connection.phase.isCarConnected()) Dash.Teal else Dash.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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
            .clip(RoundedCornerShape(12.dp))
            .background(btTint.copy(alpha = 0.12f))
            .border(1.dp, btTint.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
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
                color = Dash.Text,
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
                color = Dash.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        OutlinedButton(
            onClick = onOpenBtSettings,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, btTint.copy(alpha = 0.45f)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = btTint),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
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
 * Active media / Now Playing control bar. Controls projected car web media directly when active,
 * or dispatches standard media transport keys to the phone's active media player.
 */
@Composable
fun CockpitNowPlayingBar(
    mediaState: CarMediaState,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var musicActive by remember { androidx.compose.runtime.mutableStateOf(CarAudioRouter.isSystemMusicActive(context)) }

    LaunchedEffect(Unit) {
        while (true) {
            musicActive = CarAudioRouter.isSystemMusicActive(context)
            delay(1_500L)
        }
    }

    val isWeb = mediaState.hasCarDisplay && mediaState.mode == CarDisplay.Mode.MEDIA_WEB
    val webHost = remember(mediaState.activeWebUrl) {
        mediaState.activeWebUrl?.let { runCatching { Uri.parse(it).host?.removePrefix("www.") }.getOrNull() }
    }
    val headline = when {
        isWeb -> mediaState.activeWebTitle ?: webHost ?: stringResource(R.string.streaming_car_active)
        musicActive -> stringResource(R.string.cockpit_media_playing)
        else -> stringResource(R.string.cockpit_media_ready)
    }
    val subtitle = when {
        isWeb -> webHost ?: stringResource(R.string.streaming_web_badge)
        mediaState.hasCarDisplay && mediaState.mode == CarDisplay.Mode.COCKPIT ->
            stringResource(R.string.cockpit_car_mode_active)
        mediaState.hasCarDisplay && mediaState.mode == CarDisplay.Mode.AA ->
            stringResource(R.string.home_connected_body)
        else -> stringResource(R.string.cockpit_media_subtitle)
    }

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Dash.Tile)
            .border(1.dp, Dash.TileBorder, RoundedCornerShape(18.dp))
            .padding(14.dp)
            .testTag("cockpit_now_playing_bar"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isWeb || musicActive) Dash.GlowTeal else Dash.Track)
                    .border(
                        1.dp,
                        if (isWeb || musicActive) Dash.Teal.copy(alpha = 0.5f) else Dash.TileBorder,
                        RoundedCornerShape(12.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_play_circle),
                    contentDescription = null,
                    tint = if (isWeb || musicActive) Dash.Teal else Dash.Cyan,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    headline,
                    style = MaterialTheme.typography.titleSmall,
                    color = Dash.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Dash.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TransportButton(
                label = "⏮",
                contentDescription = stringResource(R.string.cockpit_media_prev),
                tag = "cockpit_media_prev",
                modifier = Modifier.weight(1f),
            ) {
                CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            }

            TransportButton(
                label = if ((isWeb && mediaState.webPlaying) || (!isWeb && musicActive)) "⏸" else "▶",
                contentDescription = stringResource(R.string.cockpit_media_play_pause),
                accent = Dash.Teal,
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
                label = "⏭",
                contentDescription = stringResource(R.string.cockpit_media_next),
                tag = "cockpit_media_next",
                modifier = Modifier.weight(1f),
            ) {
                CarAudioRouter.dispatchMediaKey(context, KeyEvent.KEYCODE_MEDIA_NEXT)
            }

            if (mediaState.hasCarDisplay) {
                val showReturnAa = mediaState.mode != CarDisplay.Mode.AA
                OutlinedButton(
                    onClick = {
                        if (showReturnAa) {
                            CarMediaBridge.returnToAndroidAuto()
                        } else {
                            CarMediaBridge.openCockpit()
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Dash.Cyan.copy(alpha = 0.55f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Dash.Cyan),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier
                        .weight(1.6f)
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
    label: String,
    contentDescription: String,
    tag: String,
    modifier: Modifier = Modifier,
    accent: Color = Dash.Text,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (accent == Dash.Teal) Dash.Teal.copy(alpha = 0.6f) else Dash.TileBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (accent == Dash.Teal) Dash.GlowTeal else Dash.Track,
            contentColor = accent,
        ),
        contentPadding = PaddingValues(0.dp),
        modifier = modifier
            .height(48.dp)
            .semantics { this.contentDescription = contentDescription }
            .testTag(tag),
    ) {
        Text(
            label,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}
