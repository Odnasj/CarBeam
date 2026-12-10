package dev.caraalink.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caraalink.R
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.diagnostics.PerfStats
import dev.caraalink.ui.theme.CarBeamThemeTokens
import dev.caraalink.ui.theme.OutfitFontFamily
import kotlinx.coroutines.delay

/**
 * Row of 4 circular 56.dp EV quick action buttons with soft elevation shadows
 * and minimalist linear icons: Connect/Disconnect, Dim Mode, Audio Route, and Customize.
 */
@Composable
fun EvQuickActionsRow(
    connectLabel: String,
    connectActive: Boolean,
    connectIcon: Painter,
    onConnectAction: () -> Unit,
    onToggleDim: () -> Unit,
    audioActive: Boolean,
    audioIcon: Painter,
    onToggleAudio: () -> Unit,
    onCustomize: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Top,
    ) {
        CircularQuickAction(
            label = connectLabel,
            active = connectActive,
            tag = "home_quick_connect_btn",
            onClick = onConnectAction,
            modifier = Modifier.weight(1f),
        ) { tint ->
            Icon(connectIcon, contentDescription = connectLabel, tint = tint, modifier = Modifier.size(24.dp))
        }
        CircularQuickAction(
            label = stringResource(R.string.driving_dim_chip),
            active = false,
            tag = "home_dim_mode_chip",
            onClick = onToggleDim,
            modifier = Modifier.weight(1f),
        ) { tint ->
            Icon(painterResource(R.drawable.ic_dim_mode), contentDescription = stringResource(R.string.driving_dim_chip), tint = tint, modifier = Modifier.size(24.dp))
        }
        CircularQuickAction(
            label = stringResource(R.string.quick_audio),
            active = audioActive,
            tag = "home_quick_audio_btn",
            onClick = onToggleAudio,
            modifier = Modifier.weight(1f),
        ) { tint ->
            Icon(audioIcon, contentDescription = stringResource(R.string.quick_audio), tint = tint, modifier = Modifier.size(24.dp))
        }
        CircularQuickAction(
            label = stringResource(R.string.customize_screen),
            active = false,
            tag = "home_customize_chip",
            onClick = onCustomize,
            modifier = Modifier.weight(1f),
        ) { tint ->
            Icon(painterResource(R.drawable.ic_customize), contentDescription = stringResource(R.string.customize_screen), tint = tint, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun CircularQuickAction(
    label: String,
    active: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconContent: @Composable (Color) -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    val tint = if (active) colors.accent else colors.textPrimary
    val bg = if (active) colors.accentSoft else colors.quickActionSurface
    val border = if (active) colors.accent.copy(alpha = 0.4f) else colors.cardBorder

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(56.dp)
                .shadow(
                    elevation = 6.dp,
                    shape = CircleShape,
                    ambientColor = colors.quickActionShadow,
                    spotColor = colors.quickActionShadow,
                )
                .clip(CircleShape)
                .background(bg)
                .border(1.dp, border, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            iconContent(tint)
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) colors.accent else colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun CarProfileModuleCard(
    activeProfileName: String,
    activeSummary: String,
    linkedCarName: String?,
    savedCount: Int,
    onOpenProfiles: () -> Unit,
    modifier: Modifier = Modifier,
    carVisual: dev.caraalink.car.ResolvedCarVisual? = null,
    compact: Boolean = false,
) {
    val colors = CarBeamThemeTokens.colors
    if (compact) {
        Column(
            modifier
                .fillMaxWidth()
                .bentoCard(cornerRadius = 22.dp)
                .clickable(onClick = onOpenProfiles)
                .padding(16.dp)
                .testTag("module_profiles_card"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.accentSoft)
                        .border(1.dp, colors.accent.copy(alpha = 0.25f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (carVisual != null) {
                        CarAvatarImage(
                            visual = carVisual,
                            contentDescription = carVisual.detected.displayName ?: stringResource(carVisual.style.labelRes),
                            modifier = Modifier.size(42.dp),
                        )
                    } else {
                        Icon(painterResource(R.drawable.ic_car), contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
                    }
                }
                Text(
                    savedCount.toString(),
                    color = colors.accent,
                    fontFamily = OutfitFontFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .background(colors.accentSoft, RoundedCornerShape(10.dp))
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                )
            }
            Column {
                Text(stringResource(R.string.profiles_title), style = MaterialTheme.typography.titleSmall, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(
                    activeProfileName.ifBlank { stringResource(R.string.profiles_default) },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.accent,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    linkedCarName ?: activeSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        return
    }

    Row(
        modifier
            .fillMaxWidth()
            .bentoCard(cornerRadius = 22.dp)
            .clickable(onClick = onOpenProfiles)
            .padding(16.dp)
            .testTag("module_profiles_card"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(colors.accentSoft)
                .border(1.dp, colors.accent.copy(alpha = 0.25f), RoundedCornerShape(13.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (carVisual != null) {
                CarAvatarImage(
                    visual = carVisual,
                    contentDescription = carVisual.detected.displayName ?: stringResource(carVisual.style.labelRes),
                    modifier = Modifier.size(46.dp),
                )
            } else {
                Icon(painterResource(R.drawable.ic_car), contentDescription = null, tint = colors.accent, modifier = Modifier.size(21.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.profiles_title), style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
            Text(
                activeProfileName.ifBlank { stringResource(R.string.profiles_default) },
                style = MaterialTheme.typography.bodySmall,
                color = colors.accent,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                buildString {
                    append(activeSummary)
                    if (!linkedCarName.isNullOrBlank()) {
                        append(" · ")
                        append(linkedCarName)
                    }
                },
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            savedCount.toString(),
            color = colors.accent,
            fontFamily = OutfitFontFamily,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .background(colors.accentSoft, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

@Composable
fun TelemetryModuleCard(
    connection: ConnectionSnapshot,
    modifier: Modifier = Modifier,
) {
    val colors = CarBeamThemeTokens.colors
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000L)
            tick++
        }
    }
    val mirrorFps = if (tick >= 0L) PerfStats.mirrorFps().toInt() else 0
    val mirrorKbps = PerfStats.mirrorKbps().toInt()
    val aaFps = PerfStats.aaFps().toInt()
    val aaKbps = PerfStats.aaKbps().toInt()

    Column(
        modifier
            .fillMaxWidth()
            .bentoCard(cornerRadius = 22.dp)
            .padding(16.dp)
            .testTag("module_telemetry_card"),
    ) {
        Text(stringResource(R.string.telemetry_title), style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TelemetryStatTile(
                label = stringResource(R.string.telemetry_aa_stream),
                value = if (aaFps > 0) "${aaFps}fps / ${aaKbps}kbps" else stringResource(R.string.telemetry_idle),
                accent = if (aaFps > 0) colors.accent else colors.textSecondary,
                modifier = Modifier.weight(1f),
            )
            TelemetryStatTile(
                label = stringResource(R.string.telemetry_mirror_stream),
                value = if (mirrorFps > 0) "${mirrorFps}fps / ${mirrorKbps}kbps" else stringResource(R.string.telemetry_idle),
                accent = if (mirrorFps > 0) colors.success else colors.textSecondary,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TelemetryStatTile(
                label = stringResource(R.string.telemetry_bytes_rx),
                value = formatBytes(connection.bytesRead),
                accent = colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            TelemetryStatTile(
                label = stringResource(R.string.telemetry_bytes_tx),
                value = formatBytes(connection.bytesWritten),
                accent = colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            TelemetryStatTile(
                label = stringResource(R.string.telemetry_reconnects),
                value = (connection.reconnectAttempts + PerfStats.aaReconnects).toString(),
                accent = if (connection.reconnectAttempts + PerfStats.aaReconnects > 0) colors.warning else colors.textPrimary,
                modifier = Modifier.weight(0.85f),
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (colors.isDark) colors.cardElevated else colors.canvas)
                .border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag("home_aa_native_ready_badge"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_brand_aa),
                contentDescription = null,
                modifier = Modifier.size(26.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.aa_native_ready_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textPrimary,
                )
                Text(
                    text = stringResource(R.string.aa_native_ready_desc),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun TelemetryStatTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val colors = CarBeamThemeTokens.colors
    val tileBg = if (colors.isDark) colors.cardElevated else colors.canvas
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(tileBg)
            .border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Text(value, style = MaterialTheme.typography.labelLarge, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun QuickDiagnosticsModuleCard(
    lastError: String?,
    onOpenDiagnostics: () -> Unit,
    onOpenBugReport: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val colors = CarBeamThemeTokens.colors
    val hasIssue = !lastError.isNullOrBlank()
    if (compact) {
        Column(
            modifier
                .fillMaxWidth()
                .bentoCard(
                    cornerRadius = 22.dp,
                    borderColor = if (hasIssue) colors.warning.copy(alpha = 0.55f) else colors.cardBorder,
                )
                .clickable(onClick = onOpenDiagnostics)
                .padding(16.dp)
                .testTag("module_diagnostics_card"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (hasIssue) colors.warningContainer else colors.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_diagnostics),
                        contentDescription = null,
                        tint = if (hasIssue) colors.warning else colors.accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onOpenBugReport)
                        .testTag("module_diagnostics_report_btn"),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(colors.canvas)
                            .border(1.dp, colors.cardBorder, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_bug_report),
                            contentDescription = stringResource(R.string.diagnostics_report_bug),
                            tint = colors.accent,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            Column {
                Text(stringResource(R.string.diagnostics_title), style = MaterialTheme.typography.titleSmall, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(
                    lastError ?: stringResource(R.string.diagnostics_none),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hasIssue) colors.warning else colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        return
    }

    Column(
        modifier
            .fillMaxWidth()
            .bentoCard(
                cornerRadius = 22.dp,
                borderColor = if (hasIssue) colors.warning.copy(alpha = 0.55f) else colors.cardBorder,
            )
            .clickable(onClick = onOpenDiagnostics)
            .padding(16.dp)
            .testTag("module_diagnostics_card"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (hasIssue) colors.warningContainer else colors.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_diagnostics),
                    contentDescription = null,
                    tint = if (hasIssue) colors.warning else colors.accent,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.diagnostics_title), style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                Text(
                    lastError ?: stringResource(R.string.diagnostics_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hasIssue) colors.warning else colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onOpenBugReport, modifier = Modifier.testTag("module_diagnostics_report_btn")) {
                Icon(painterResource(R.drawable.ic_bug_report), contentDescription = null, tint = colors.accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.diagnostics_report_bug), color = colors.accent, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun TutorialModuleCard(
    onOpenTutorial: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CarBeamThemeTokens.colors
    Row(
        modifier
            .fillMaxWidth()
            .bentoCard(cornerRadius = 22.dp)
            .clickable(onClick = onOpenTutorial)
            .padding(16.dp)
            .testTag("module_tutorial_card"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_school), contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.tutorial_open), style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
            Text(stringResource(R.string.tutorial_card_subtitle), style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "${bytes}B"
    bytes < 1024 * 1024 -> "${bytes / 1024}KB"
    else -> String.format(java.util.Locale.US, "%.1fMB", bytes / (1024f * 1024f))
}
