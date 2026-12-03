package dev.caraalink.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.caraalink.R
import dev.caraalink.settings.CustomShortcut
import dev.caraalink.settings.DashboardConfig
import dev.caraalink.settings.ShortcutType
import dev.caraalink.ui.theme.Dash
import dev.caraalink.ui.theme.DisplayFontFamily
import dev.caraalink.video.CarDisplay
import dev.caraalink.video.CarMediaBridge

data class StreamingAppEntry(
    val id: String,
    val title: String,
    val packageName: String,
    val carWebUrl: String? = null,
)

private val CURATED_STREAMING_APPS = listOf(
    StreamingAppEntry("youtube", "YouTube", "com.google.android.youtube", "https://m.youtube.com"),
    StreamingAppEntry("ytmusic", "YouTube Music", "com.google.android.apps.youtube.music", "https://music.youtube.com"),
    StreamingAppEntry("spotify", "Spotify", "com.spotify.music"),
    StreamingAppEntry("twitch", "Twitch", "tv.twitch.android.app", "https://m.twitch.tv"),
    StreamingAppEntry("plex", "Plex", "com.plexapp.android", "https://app.plex.tv"),
    StreamingAppEntry("netflix", "Netflix", "com.netflix.mediaclient"),
    StreamingAppEntry("disney", "Disney+", "com.disney.disneyplus"),
    StreamingAppEntry("prime", "Prime Video", "com.amazon.avod.thirdpartyclient"),
    StreamingAppEntry("max", "Max", "com.wbd.stream"),
    StreamingAppEntry("vlc", "VLC", "org.videolan.vlc"),
)

private val PACKAGE_NAME_REGEX = Regex("^[a-zA-Z0-9_]+(\\.[a-zA-Z0-9_]+)+$")

private fun isAppInstalled(context: Context, packageName: String): Boolean =
    runCatching { context.packageManager.getLaunchIntentForPackage(packageName) != null }.getOrDefault(false)

private fun openInstalledApp(context: Context, packageName: String) {
    val intent = context.packageManager.getLaunchIntentForPackage(packageName)
    if (intent != null) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } else {
        Toast.makeText(context, R.string.streaming_not_installed, Toast.LENGTH_SHORT).show()
    }
}

private fun launchCarWeb(context: Context, url: String) {
    if (!CarMediaBridge.openWebMedia(url)) {
        Toast.makeText(context, R.string.streaming_no_session, Toast.LENGTH_LONG).show()
    }
}

/**
 * Dashboard card for launching curated streaming apps, projecting compatible HTTPS web players
 * onto the car display, and managing custom shortcuts.
 */
@Composable
fun StreamingHubCard(
    config: DashboardConfig,
    onUpdateConfig: (DashboardConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val mediaState by CarMediaBridge.state.collectAsStateWithLifecycle()
    var showAddDialog by rememberSaveable { mutableStateOf(false) }

    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Dash.Tile)
            .border(1.dp, Dash.TileBorder, shape)
            .padding(16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Dash.GlowTeal),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_play_circle), contentDescription = null, tint = Dash.Teal, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        stringResource(R.string.streaming_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = Dash.Text,
                    )
                    Text(
                        stringResource(R.string.streaming_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = Dash.Muted,
                    )
                }
            }
            IconButton(
                onClick = { showAddDialog = true },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("streaming_add_shortcut_button"),
            ) {
                Icon(
                    Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.streaming_add_shortcut),
                    tint = Dash.Teal,
                )
            }
        }

        if (mediaState.hasCarDisplay && mediaState.mode == CarDisplay.Mode.MEDIA_WEB) {
            Spacer(Modifier.height(12.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Dash.GlowTeal)
                    .border(1.dp, Dash.Teal.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    stringResource(R.string.streaming_car_active),
                    color = Dash.Text,
                    style = MaterialTheme.typography.labelLarge,
                )
                OutlinedButton(
                    onClick = { CarMediaBridge.returnToAndroidAuto() },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Dash.Teal.copy(alpha = 0.65f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Dash.Teal),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("streaming_return_aa_button"),
                ) {
                    Text(
                        stringResource(R.string.streaming_return_aa),
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.streaming_parked_notice),
            style = MaterialTheme.typography.labelSmall,
            color = Dash.Amber,
        )

        Spacer(Modifier.height(12.dp))
        val installedMap = remember(context) {
            CURATED_STREAMING_APPS.associate { it.id to isAppInstalled(context, it.packageName) }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = when {
                maxWidth >= 520.dp -> 3
                maxWidth >= 260.dp -> 2
                else -> 1
            }
            val compactButtons = columns > 1
            val rows = remember(columns) { CURATED_STREAMING_APPS.chunked(columns) }
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (rowApps in rows) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (app in rowApps) {
                            val installed = installedMap[app.id] == true
                            StreamingAppPill(
                                app = app,
                                installed = installed,
                                carDisplayReady = mediaState.hasCarDisplay,
                                compactButtons = compactButtons,
                                onOpenPhone = { openInstalledApp(context, app.packageName) },
                                onPlayOnCar = { app.carWebUrl?.let { launchCarWeb(context, it) } },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                        }
                        repeat(columns - rowApps.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        if (config.customShortcuts.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Text(
                stringResource(R.string.customize_shortcuts).uppercase(),
                color = Dash.Cyan,
                fontFamily = DisplayFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.2.sp,
            )
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (shortcut in config.customShortcuts) {
                    CustomShortcutRow(
                        shortcut = shortcut,
                        onLaunch = {
                            when (shortcut.type) {
                                ShortcutType.WEB -> launchCarWeb(context, shortcut.target)
                                ShortcutType.APP -> openInstalledApp(context, shortcut.target)
                            }
                        },
                        onRemove = {
                            onUpdateConfig(config.removeShortcut(shortcut.id))
                        },
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AddCustomShortcutDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { label, type, target ->
                onUpdateConfig(config.addShortcut(label, type, target))
                showAddDialog = false
            },
        )
    }
}

@Composable
private fun StreamingAppPill(
    app: StreamingAppEntry,
    installed: Boolean,
    carDisplayReady: Boolean,
    compactButtons: Boolean,
    onOpenPhone: () -> Unit,
    onPlayOnCar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val canWeb = app.carWebUrl != null
    val cardShape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .clip(cardShape)
            .background(Dash.Track)
            .border(
                1.dp,
                if (installed || canWeb) Dash.TileBorder else Dash.TileBorder.copy(alpha = 0.45f),
                cardShape,
            )
            .padding(10.dp),
    ) {
        Text(
            app.title,
            color = Dash.Text,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                stringResource(if (canWeb) R.string.streaming_web_badge else R.string.streaming_phone_badge),
                color = if (canWeb) Dash.Cyan else Dash.Amber,
                fontSize = 9.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .background(
                        if (canWeb) Dash.GlowIdle else Dash.GlowAmber,
                        RoundedCornerShape(6.dp),
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            Text(
                stringResource(if (installed) R.string.streaming_installed else R.string.streaming_not_installed),
                color = if (installed) Dash.Teal else Dash.Muted,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (canWeb) {
                OutlinedButton(
                    onClick = onPlayOnCar,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, if (carDisplayReady) Dash.Teal else Dash.TileBorder),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = if (carDisplayReady) Dash.Teal else Dash.Cyan),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("stream_web_${app.id}"),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        stringResource(R.string.streaming_watch_in_car),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (canWeb && installed && compactButtons) {
                OutlinedButton(
                    onClick = onOpenPhone,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Dash.TileBorder),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Dash.Text),
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("stream_app_${app.id}"),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_devices),
                        contentDescription = stringResource(R.string.streaming_open_phone),
                        modifier = Modifier.size(18.dp),
                    )
                }
            } else if (installed || !canWeb) {
                OutlinedButton(
                    onClick = onOpenPhone,
                    enabled = installed,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, if (installed) Dash.TileBorder else Dash.TileBorder.copy(alpha = 0.35f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = Dash.Text,
                        disabledContentColor = Dash.Muted.copy(alpha = 0.5f),
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("stream_app_${app.id}"),
                ) {
                    Text(
                        stringResource(R.string.streaming_open_phone),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomShortcutRow(
    shortcut: CustomShortcut,
    onLaunch: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Dash.Track)
            .border(1.dp, Dash.TileBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onLaunch)
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_play_circle),
            contentDescription = null,
            tint = if (shortcut.type == ShortcutType.WEB) Dash.Cyan else Dash.Teal,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                shortcut.label,
                color = Dash.Text,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                shortcut.target,
                color = Dash.Muted,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(48.dp)) {
            Icon(
                Icons.Rounded.Delete,
                contentDescription = stringResource(R.string.streaming_shortcut_remove),
                tint = Dash.Muted,
            )
        }
    }
}

@Composable
private fun AddCustomShortcutDialog(
    onDismiss: () -> Unit,
    onAdd: (label: String, type: ShortcutType, target: String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var target by rememberSaveable { mutableStateOf("https://") }
    var type by rememberSaveable { mutableStateOf(ShortcutType.WEB) }
    var invalid by rememberSaveable { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Dash.Tile,
        titleContentColor = Dash.Text,
        textContentColor = Dash.Text,
        title = { Text(stringResource(R.string.streaming_add_shortcut), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = type == ShortcutType.WEB,
                        onClick = {
                            type = ShortcutType.WEB
                            if (!target.startsWith("https://")) target = "https://"
                            invalid = false
                        },
                        label = { Text(stringResource(R.string.streaming_shortcut_type_web)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Dash.GlowTeal,
                            selectedLabelColor = Dash.Teal,
                        ),
                    )
                    FilterChip(
                        selected = type == ShortcutType.APP,
                        onClick = {
                            type = ShortcutType.APP
                            if (target == "https://") target = ""
                            invalid = false
                        },
                        label = { Text(stringResource(R.string.streaming_shortcut_type_app)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Dash.GlowTeal,
                            selectedLabelColor = Dash.Teal,
                        ),
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; invalid = false },
                    singleLine = true,
                    label = { Text(stringResource(R.string.streaming_shortcut_name)) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Dash.Teal,
                        unfocusedBorderColor = Dash.TileBorder,
                        focusedTextColor = Dash.Text,
                        unfocusedTextColor = Dash.Text,
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("shortcut_name_input"),
                )
                OutlinedTextField(
                    value = target,
                    onValueChange = { target = it; invalid = false },
                    singleLine = true,
                    isError = invalid,
                    label = { Text(stringResource(R.string.streaming_shortcut_url)) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Dash.Teal,
                        unfocusedBorderColor = Dash.TileBorder,
                        focusedTextColor = Dash.Text,
                        unfocusedTextColor = Dash.Text,
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("shortcut_target_input"),
                )
                if (invalid) {
                    Text(stringResource(R.string.streaming_shortcut_invalid_url), color = Dash.Amber, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val cleanName = name.trim()
                    val cleanTarget = when (type) {
                        ShortcutType.WEB -> CarMediaBridge.normalizeHttpsUrl(target)
                        ShortcutType.APP -> target.trim().takeIf { PACKAGE_NAME_REGEX.matches(it) }
                    }
                    if (cleanName.isEmpty() || cleanTarget == null) {
                        invalid = true
                    } else {
                        onAdd(cleanName, type, cleanTarget)
                    }
                },
                modifier = Modifier.testTag("shortcut_confirm_button"),
            ) {
                Text(stringResource(R.string.action_add), color = Dash.Teal, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel), color = Dash.Muted)
            }
        },
    )
}
