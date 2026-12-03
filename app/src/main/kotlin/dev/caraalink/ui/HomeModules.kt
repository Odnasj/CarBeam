package dev.caraalink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caraalink.R
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.diagnostics.PerfStats
import dev.caraalink.ui.theme.Dash
import dev.caraalink.ui.theme.DisplayFontFamily
import kotlinx.coroutines.delay

@Composable
fun HomeQuickActionsBar(
    onCustomize: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenBugReport: () -> Unit,
    onOpenTutorial: () -> Unit,
    onToggleDim: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QuickBarChip(
            iconRes = R.drawable.ic_customize,
            label = stringResource(R.string.customize_screen),
            accent = Dash.Teal,
            tag = "home_customize_chip",
            onClick = onCustomize,
        )
        QuickBarChip(
            iconRes = R.drawable.ic_dim_mode,
            label = stringResource(R.string.driving_dim_chip),
            accent = Dash.Cyan,
            tag = "home_dim_mode_chip",
            onClick = onToggleDim,
        )
        QuickBarChip(
            iconRes = R.drawable.ic_diagnostics,
            label = stringResource(R.string.diagnostics_title),
            accent = Dash.Cyan,
            tag = "home_diagnostics_chip",
            onClick = onOpenDiagnostics,
        )
        QuickBarChip(
            iconRes = R.drawable.ic_bug_report,
            label = stringResource(R.string.bug_report_title),
            accent = Dash.Amber,
            tag = "home_bug_report_chip",
            onClick = onOpenBugReport,
        )
        QuickBarChip(
            iconRes = R.drawable.ic_school,
            label = stringResource(R.string.tutorial_open),
            accent = Dash.Blue,
            tag = "home_tutorial_chip",
            onClick = onOpenTutorial,
        )
    }
}

@Composable
private fun QuickBarChip(
    iconRes: Int,
    label: String,
    accent: Color,
    tag: String,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .background(Dash.Tile)
            .border(1.dp, accent.copy(alpha = 0.4f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(iconRes), contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(7.dp))
        Text(
            label,
            color = Dash.Text,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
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
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Dash.Tile)
            .border(1.dp, Dash.TileBorder, shape)
            .clickable(onClick = onOpenProfiles)
            .padding(16.dp)
            .testTag("module_profiles_card"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Dash.GlowTeal)
                .border(1.dp, Dash.Teal.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (carVisual != null) {
                CarAvatarImage(
                    visual = carVisual,
                    contentDescription = carVisual.detected.displayName ?: stringResource(carVisual.style.labelRes),
                    modifier = Modifier.size(46.dp),
                )
            } else {
                Icon(painterResource(R.drawable.ic_car), contentDescription = null, tint = Dash.Teal, modifier = Modifier.size(21.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.profiles_title), style = MaterialTheme.typography.titleMedium, color = Dash.Text)
            Text(
                activeProfileName.ifBlank { stringResource(R.string.profiles_default) },
                style = MaterialTheme.typography.bodySmall,
                color = Dash.Teal,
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
                color = Dash.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            savedCount.toString(),
            color = Dash.Cyan,
            fontFamily = DisplayFontFamily,
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier
                .background(Dash.Track, RoundedCornerShape(8.dp))
                .border(1.dp, Dash.TileBorder, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

@Composable
fun TelemetryModuleCard(
    connection: ConnectionSnapshot,
    modifier: Modifier = Modifier,
) {
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000L)
            tick++
        }
    }
    // Reading tick forces periodic refresh of volatile PerfStats counters while visible.
    val mirrorFps = if (tick >= 0L) PerfStats.mirrorFps().toInt() else 0
    val mirrorKbps = PerfStats.mirrorKbps().toInt()
    val aaFps = PerfStats.aaFps().toInt()
    val aaKbps = PerfStats.aaKbps().toInt()

    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Dash.Tile)
            .border(1.dp, Dash.TileBorder, shape)
            .padding(16.dp)
            .testTag("module_telemetry_card"),
    ) {
        Text(stringResource(R.string.telemetry_title), style = MaterialTheme.typography.titleMedium, color = Dash.Text)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TelemetryStatTile(
                label = stringResource(R.string.telemetry_aa_stream),
                value = if (aaFps > 0) "${aaFps}fps / ${aaKbps}kbps" else stringResource(R.string.telemetry_idle),
                accent = if (aaFps > 0) Dash.Teal else Dash.Muted,
                modifier = Modifier.weight(1f),
            )
            TelemetryStatTile(
                label = stringResource(R.string.telemetry_mirror_stream),
                value = if (mirrorFps > 0) "${mirrorFps}fps / ${mirrorKbps}kbps" else stringResource(R.string.telemetry_idle),
                accent = if (mirrorFps > 0) Dash.Cyan else Dash.Muted,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TelemetryStatTile(
                label = stringResource(R.string.telemetry_bytes_rx),
                value = formatBytes(connection.bytesRead),
                accent = Dash.Text,
                modifier = Modifier.weight(1f),
            )
            TelemetryStatTile(
                label = stringResource(R.string.telemetry_bytes_tx),
                value = formatBytes(connection.bytesWritten),
                accent = Dash.Text,
                modifier = Modifier.weight(1f),
            )
            TelemetryStatTile(
                label = stringResource(R.string.telemetry_reconnects),
                value = (connection.reconnectAttempts + PerfStats.aaReconnects).toString(),
                accent = if (connection.reconnectAttempts + PerfStats.aaReconnects > 0) Dash.Amber else Dash.Text,
                modifier = Modifier.weight(0.85f),
            )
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
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Dash.Track)
            .border(1.dp, Dash.TileBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Dash.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
) {
    val shape = RoundedCornerShape(18.dp)
    val hasIssue = !lastError.isNullOrBlank()
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Dash.Tile)
            .border(1.dp, if (hasIssue) Dash.Amber.copy(alpha = 0.6f) else Dash.TileBorder, shape)
            .clickable(onClick = onOpenDiagnostics)
            .padding(16.dp)
            .testTag("module_diagnostics_card"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (hasIssue) Dash.GlowAmber else Dash.GlowTeal),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_diagnostics),
                    contentDescription = null,
                    tint = if (hasIssue) Dash.Amber else Dash.Teal,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.diagnostics_title), style = MaterialTheme.typography.titleMedium, color = Dash.Text)
                Text(
                    lastError ?: stringResource(R.string.diagnostics_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hasIssue) Dash.Amber else Dash.Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onOpenBugReport, modifier = Modifier.testTag("module_diagnostics_report_btn")) {
                Icon(painterResource(R.drawable.ic_bug_report), contentDescription = null, tint = Dash.Cyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.diagnostics_report_bug), color = Dash.Cyan, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun TutorialModuleCard(
    onOpenTutorial: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Dash.Tile)
            .border(1.dp, Dash.TileBorder, shape)
            .clickable(onClick = onOpenTutorial)
            .padding(16.dp)
            .testTag("module_tutorial_card"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Dash.Track),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_school), contentDescription = null, tint = Dash.Blue, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.tutorial_open), style = MaterialTheme.typography.titleMedium, color = Dash.Text)
            Text(stringResource(R.string.tutorial_card_subtitle), style = MaterialTheme.typography.bodySmall, color = Dash.Muted)
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "${bytes}B"
    bytes < 1024 * 1024 -> "${bytes / 1024}KB"
    else -> String.format("%.1fMB", bytes / (1024f * 1024f))
}
