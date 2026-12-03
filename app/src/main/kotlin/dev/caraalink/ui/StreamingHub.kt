package dev.caraalink.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import dev.caraalink.ui.theme.CarBeamThemeTokens
import dev.caraalink.ui.theme.OutfitFontFamily
import dev.caraalink.video.CarDisplay
import dev.caraalink.video.CarMediaBridge

enum class StreamingCategory {
    ALL,
    CAR_WEB,
    PHONE_APPS,
    SHORTCUTS,
}

enum class StreamingEmblem {
    YOUTUBE,
    YT_MUSIC,
    SPOTIFY,
    TWITCH,
    PLEX,
    NETFLIX,
    DISNEY,
    PRIME,
    MAX,
    VLC,
}

data class StreamingAppEntry(
    val id: String,
    val title: String,
    val packageName: String,
    val carWebUrl: String? = null,
    val emblem: StreamingEmblem = StreamingEmblem.VLC,
    val accentColor: Color = Color(0xFF2563EB),
    val subtitleKey: String = "",
)

val CURATED_STREAMING_APPS = listOf(
    StreamingAppEntry("youtube", "YouTube", "com.google.android.youtube", "https://m.youtube.com", StreamingEmblem.YOUTUBE, Color(0xFFEF4444)),
    StreamingAppEntry("ytmusic", "YouTube Music", "com.google.android.apps.youtube.music", "https://music.youtube.com", StreamingEmblem.YT_MUSIC, Color(0xFFF97316)),
    StreamingAppEntry("spotify", "Spotify", "com.spotify.music", null, StreamingEmblem.SPOTIFY, Color(0xFF10B981)),
    StreamingAppEntry("twitch", "Twitch", "tv.twitch.android.app", "https://m.twitch.tv", StreamingEmblem.TWITCH, Color(0xFF8B5CF6)),
    StreamingAppEntry("plex", "Plex", "com.plexapp.android", "https://app.plex.tv", StreamingEmblem.PLEX, Color(0xFFD97706)),
    StreamingAppEntry("netflix", "Netflix", "com.netflix.mediaclient", null, StreamingEmblem.NETFLIX, Color(0xFFDC2626)),
    StreamingAppEntry("disney", "Disney+", "com.disney.disneyplus", null, StreamingEmblem.DISNEY, Color(0xFF2563EB)),
    StreamingAppEntry("prime", "Prime Video", "com.amazon.avod.thirdpartyclient", null, StreamingEmblem.PRIME, Color(0xFF0284C7)),
    StreamingAppEntry("max", "Max", "com.wbd.stream", null, StreamingEmblem.MAX, Color(0xFF4F46E5)),
    StreamingAppEntry("vlc", "VLC", "org.videolan.vlc", null, StreamingEmblem.VLC, Color(0xFFEA580C)),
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
 * EV Bento Streaming & Mirror Hub card with branded service badges,
 * category filter tabs, car-display mode switching, and custom shortcuts.
 */
@Composable
fun StreamingHubCard(
    config: DashboardConfig,
    onUpdateConfig: (DashboardConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = CarBeamThemeTokens.colors
    val mediaState by CarMediaBridge.state.collectAsStateWithLifecycle()
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var showRemoteDialog by rememberSaveable { mutableStateOf(false) }
    var selectedCategory by rememberSaveable { mutableStateOf(StreamingCategory.ALL) }

    val installedMap = remember(context) {
        CURATED_STREAMING_APPS.associate { it.id to isAppInstalled(context, it.packageName) }
    }

    val filteredApps = remember(selectedCategory, installedMap) {
        when (selectedCategory) {
            StreamingCategory.ALL -> CURATED_STREAMING_APPS
            StreamingCategory.CAR_WEB -> CURATED_STREAMING_APPS.filter { it.carWebUrl != null }
            StreamingCategory.PHONE_APPS -> CURATED_STREAMING_APPS.filter { installedMap[it.id] == true || it.carWebUrl == null }
            StreamingCategory.SHORTCUTS -> emptyList()
        }
    }

    Column(
        modifier
            .fillMaxWidth()
            .bentoCard(cornerRadius = 22.dp)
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
                        .size(42.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(colors.accentSoft)
                        .border(1.dp, colors.accent.copy(alpha = 0.3f), RoundedCornerShape(13.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_play_circle),
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        stringResource(R.string.streaming_title),
                        fontFamily = OutfitFontFamily,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                    )
                    Text(
                        stringResource(R.string.streaming_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
            }
            IconButton(
                onClick = { showAddDialog = true },
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.canvas)
                    .border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp))
                    .testTag("streaming_add_shortcut_button"),
            ) {
                Icon(
                    Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.streaming_add_shortcut),
                    tint = colors.accent,
                )
            }
        }

        // Car display live control bar when connected
        if (mediaState.hasCarDisplay) {
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.accentSoft.copy(alpha = 0.55f))
                    .border(1.dp, colors.accent.copy(alpha = 0.3f), RoundedCornerShape(16.dp))
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = { CarMediaBridge.openCockpit() },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (mediaState.mode == CarDisplay.Mode.COCKPIT) colors.accent else colors.cardBorder,
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (mediaState.mode == CarDisplay.Mode.COCKPIT) colors.accent else colors.cardSurface,
                        contentColor = if (mediaState.mode == CarDisplay.Mode.COCKPIT) Color.White else colors.textPrimary,
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("streaming_open_cockpit_button"),
                ) {
                    Text(
                        stringResource(R.string.cockpit_open_on_car),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                OutlinedButton(
                    onClick = { CarMediaBridge.returnToAndroidAuto() },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (mediaState.mode == CarDisplay.Mode.AA) colors.accent else colors.cardBorder,
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (mediaState.mode == CarDisplay.Mode.AA) colors.accent else colors.cardSurface,
                        contentColor = if (mediaState.mode == CarDisplay.Mode.AA) Color.White else colors.textPrimary,
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("streaming_return_aa_button"),
                ) {
                    Text(
                        stringResource(R.string.streaming_return_aa),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (mediaState.mode == CarDisplay.Mode.MEDIA_WEB) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { showRemoteDialog = true },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.55f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = colors.accentSoft.copy(alpha = 0.35f),
                        contentColor = colors.accent,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("streaming_web_remote_button"),
                ) {
                    Text(
                        stringResource(R.string.web_remote_open),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CategoryPill(
                label = stringResource(R.string.streaming_cat_all),
                selected = selectedCategory == StreamingCategory.ALL,
                onClick = { selectedCategory = StreamingCategory.ALL },
            )
            CategoryPill(
                label = stringResource(R.string.streaming_cat_car),
                selected = selectedCategory == StreamingCategory.CAR_WEB,
                onClick = { selectedCategory = StreamingCategory.CAR_WEB },
            )
            CategoryPill(
                label = stringResource(R.string.streaming_cat_phone),
                selected = selectedCategory == StreamingCategory.PHONE_APPS,
                onClick = { selectedCategory = StreamingCategory.PHONE_APPS },
            )
            if (config.customShortcuts.isNotEmpty()) {
                CategoryPill(
                    label = stringResource(R.string.customize_shortcuts),
                    selected = selectedCategory == StreamingCategory.SHORTCUTS,
                    onClick = { selectedCategory = StreamingCategory.SHORTCUTS },
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.streaming_parked_notice),
            style = MaterialTheme.typography.labelSmall,
            color = colors.warning,
        )

        if (filteredApps.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = when {
                    maxWidth >= 520.dp -> 3
                    maxWidth >= 260.dp -> 2
                    else -> 1
                }
                val compactButtons = columns > 1
                val rows = remember(filteredApps, columns) { filteredApps.chunked(columns) }
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    for (rowApps in rows) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            for (app in rowApps) {
                                val installed = installedMap[app.id] == true
                                StreamingAppCard(
                                    app = app,
                                    installed = installed,
                                    carDisplayReady = mediaState.hasCarDisplay,
                                    isActiveOnCar = mediaState.mode == CarDisplay.Mode.MEDIA_WEB &&
                                        mediaState.activeWebUrl == app.carWebUrl,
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
        }

        if (config.customShortcuts.isNotEmpty() &&
            (selectedCategory == StreamingCategory.ALL || selectedCategory == StreamingCategory.SHORTCUTS)
        ) {
            Spacer(Modifier.height(14.dp))
            Text(
                stringResource(R.string.customize_shortcuts).uppercase(),
                color = colors.accent,
                fontFamily = OutfitFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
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
    if (showRemoteDialog) {
        val label = mediaState.activeWebTitle ?: mediaState.activeWebUrl ?: stringResource(R.string.streaming_web_badge)
        WebRemoteDialog(
            pageLabel = label,
            onDismiss = { showRemoteDialog = false },
        )
    }
}

@Composable
private fun CategoryPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .background(if (selected) colors.accentSoft else colors.canvas)
            .border(1.dp, if (selected) colors.accent.copy(alpha = 0.6f) else colors.cardBorder, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) colors.accent else colors.textSecondary,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun StreamingAppCard(
    app: StreamingAppEntry,
    installed: Boolean,
    carDisplayReady: Boolean,
    isActiveOnCar: Boolean,
    compactButtons: Boolean,
    onOpenPhone: () -> Unit,
    onPlayOnCar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CarBeamThemeTokens.colors
    val canWeb = app.carWebUrl != null
    val cardShape = RoundedCornerShape(18.dp)
    val cardBg = if (colors.isDark) colors.cardElevated else colors.canvas
    val borderColor = when {
        isActiveOnCar -> app.accentColor
        installed || canWeb -> app.accentColor.copy(alpha = 0.35f)
        else -> colors.cardBorder
    }
    Column(
        modifier
            .clip(cardShape)
            .background(if (isActiveOnCar) app.accentColor.copy(alpha = 0.08f) else cardBg)
            .border(1.dp, borderColor, cardShape)
            .padding(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StreamingAppEmblem(
                emblem = app.emblem,
                accent = app.accentColor,
                modifier = Modifier.size(38.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    app.title,
                    fontFamily = OutfitFontFamily,
                    fontSize = 14.sp,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (installed) colors.success else colors.textSecondary.copy(alpha = 0.45f)),
                    )
                    Text(
                        stringResource(
                            when {
                                isActiveOnCar -> R.string.cockpit_live_badge
                                installed -> R.string.streaming_installed
                                else -> R.string.streaming_not_installed
                            },
                        ),
                        color = when {
                            isActiveOnCar -> app.accentColor
                            installed -> colors.success
                            else -> colors.textSecondary
                        },
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(if (canWeb) R.string.streaming_web_badge else R.string.streaming_phone_badge),
            color = if (canWeb) app.accentColor else colors.warning,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .background(
                    (if (canWeb) app.accentColor else colors.warning).copy(alpha = 0.12f),
                    RoundedCornerShape(8.dp),
                )
                .padding(horizontal = 8.dp, vertical = 3.dp),
        )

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
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (carDisplayReady || isActiveOnCar) app.accentColor else colors.cardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (isActiveOnCar) app.accentColor.copy(alpha = 0.16f) else colors.cardSurface,
                        contentColor = if (carDisplayReady || isActiveOnCar) colors.textPrimary else app.accentColor,
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("stream_web_${app.id}"),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp), tint = app.accentColor)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        stringResource(R.string.streaming_watch_in_car),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (canWeb && installed && compactButtons) {
                OutlinedButton(
                    onClick = onOpenPhone,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, colors.cardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = colors.cardSurface,
                        contentColor = colors.textPrimary,
                    ),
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
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (installed) app.accentColor.copy(alpha = 0.45f) else colors.cardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = colors.cardSurface,
                        contentColor = colors.textPrimary,
                        disabledContentColor = colors.textSecondary.copy(alpha = 0.5f),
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
fun StreamingAppEmblem(
    emblem: StreamingEmblem,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize().padding(8.dp)) {
            val w = size.width
            val h = size.height
            when (emblem) {
                StreamingEmblem.YOUTUBE -> {
                    val path = Path().apply {
                        moveTo(w * 0.28f, h * 0.18f)
                        lineTo(w * 0.85f, h * 0.5f)
                        lineTo(w * 0.28f, h * 0.82f)
                        close()
                    }
                    drawPath(path, accent)
                }
                StreamingEmblem.YT_MUSIC -> {
                    drawCircle(accent, radius = w * 0.44f, style = Stroke(width = w * 0.12f))
                    val path = Path().apply {
                        moveTo(w * 0.40f, h * 0.30f)
                        lineTo(w * 0.72f, h * 0.50f)
                        lineTo(w * 0.40f, h * 0.70f)
                        close()
                    }
                    drawPath(path, accent)
                }
                StreamingEmblem.SPOTIFY -> {
                    for ((idx, y) in listOf(0.32f, 0.52f, 0.72f).withIndex()) {
                        val inset = idx * 0.09f
                        drawLine(
                            color = accent,
                            start = Offset(w * (0.14f + inset), h * y),
                            end = Offset(w * (0.86f - inset), h * (y - 0.04f)),
                            strokeWidth = h * 0.12f,
                            cap = StrokeCap.Round,
                        )
                    }
                }
                StreamingEmblem.TWITCH -> {
                    drawRect(
                        color = accent,
                        topLeft = Offset(w * 0.16f, h * 0.16f),
                        size = androidx.compose.ui.geometry.Size(w * 0.68f, h * 0.64f),
                        style = Stroke(width = w * 0.12f),
                    )
                    drawLine(accent, Offset(w * 0.42f, h * 0.34f), Offset(w * 0.42f, h * 0.56f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
                    drawLine(accent, Offset(w * 0.62f, h * 0.34f), Offset(w * 0.62f, h * 0.56f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
                }
                StreamingEmblem.PLEX -> {
                    val path = Path().apply {
                        moveTo(w * 0.24f, h * 0.16f)
                        lineTo(w * 0.52f, h * 0.16f)
                        lineTo(w * 0.80f, h * 0.50f)
                        lineTo(w * 0.52f, h * 0.84f)
                        lineTo(w * 0.24f, h * 0.84f)
                        lineTo(w * 0.50f, h * 0.50f)
                        close()
                    }
                    drawPath(path, accent)
                }
                StreamingEmblem.NETFLIX -> {
                    drawLine(accent, Offset(w * 0.24f, h * 0.85f), Offset(w * 0.24f, h * 0.15f), strokeWidth = w * 0.14f, cap = StrokeCap.Round)
                    drawLine(accent, Offset(w * 0.24f, h * 0.15f), Offset(w * 0.76f, h * 0.85f), strokeWidth = w * 0.14f, cap = StrokeCap.Round)
                    drawLine(accent, Offset(w * 0.76f, h * 0.85f), Offset(w * 0.76f, h * 0.15f), strokeWidth = w * 0.14f, cap = StrokeCap.Round)
                }
                StreamingEmblem.DISNEY -> {
                    drawArc(
                        color = accent,
                        startAngle = 195f,
                        sweepAngle = 150f,
                        useCenter = false,
                        style = Stroke(width = w * 0.12f, cap = StrokeCap.Round),
                    )
                    drawCircle(accent, radius = w * 0.14f, center = Offset(w * 0.5f, h * 0.64f))
                }
                StreamingEmblem.PRIME -> {
                    drawArc(
                        color = accent,
                        startAngle = 20f,
                        sweepAngle = 140f,
                        useCenter = false,
                        style = Stroke(width = w * 0.13f, cap = StrokeCap.Round),
                    )
                    drawCircle(accent, radius = w * 0.12f, center = Offset(w * 0.5f, h * 0.34f))
                }
                StreamingEmblem.MAX -> {
                    drawCircle(accent, radius = w * 0.38f, style = Stroke(width = w * 0.13f))
                    drawCircle(accent, radius = w * 0.14f)
                }
                StreamingEmblem.VLC -> {
                    val path = Path().apply {
                        moveTo(w * 0.50f, h * 0.12f)
                        lineTo(w * 0.84f, h * 0.84f)
                        lineTo(w * 0.16f, h * 0.84f)
                        close()
                    }
                    drawPath(path, accent)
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
    val colors = CarBeamThemeTokens.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.canvas)
            .border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp))
            .clickable(onClick = onLaunch)
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_play_circle),
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                shortcut.label,
                color = colors.textPrimary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                shortcut.target,
                color = colors.textSecondary,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(48.dp)) {
            Icon(
                Icons.Rounded.Delete,
                contentDescription = stringResource(R.string.streaming_shortcut_remove),
                tint = colors.textSecondary,
            )
        }
    }
}

@Composable
private fun AddCustomShortcutDialog(
    onDismiss: () -> Unit,
    onAdd: (label: String, type: ShortcutType, target: String) -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    var name by rememberSaveable { mutableStateOf("") }
    var target by rememberSaveable { mutableStateOf("https://") }
    var type by rememberSaveable { mutableStateOf(ShortcutType.WEB) }
    var invalid by rememberSaveable { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.cardSurface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textPrimary,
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
                            selectedContainerColor = colors.accentSoft,
                            selectedLabelColor = colors.accent,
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
                            selectedContainerColor = colors.accentSoft,
                            selectedLabelColor = colors.accent,
                        ),
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; invalid = false },
                    singleLine = true,
                    label = { Text(stringResource(R.string.streaming_shortcut_name)) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.cardBorder,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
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
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.cardBorder,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("shortcut_target_input"),
                )
                if (invalid) {
                    Text(stringResource(R.string.streaming_shortcut_invalid_url), color = colors.warning, style = MaterialTheme.typography.bodySmall)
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
                Text(stringResource(R.string.action_add), color = colors.accent, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel), color = colors.textSecondary)
            }
        },
    )
}
