package dev.caraalink.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import dev.caraalink.obd.ObdConnectionManager
import dev.caraalink.obd.ObdConnectionState
import dev.caraalink.obd.ObdDeviceCandidate
import dev.caraalink.obd.ObdTransportKind
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.CarBeamThemeTokens
import dev.caraalink.ui.theme.OutfitFontFamily
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ObdSettingsSheet(
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val colors = CarBeamThemeTokens.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val obdState by ObdConnectionManager.state.collectAsStateWithLifecycle()
    val candidates by ObdConnectionManager.scanCandidates.collectAsStateWithLifecycle()
    val isScanning by ObdConnectionManager.isScanning.collectAsStateWithLifecycle()

    var permNonce by remember { mutableIntStateOf(0) }
    var configuredAddress by remember { mutableStateOf(AppSettings.obdDeviceAddress(context)) }
    var configuredName by remember { mutableStateOf(AppSettings.obdDeviceName(context)) }
    var transportPref by remember { mutableStateOf(AppSettings.obdTransportType(context)) }
    var autoConnect by remember { mutableStateOf(AppSettings.obdAutoConnect(context)) }
    var keepMotorTab by remember { mutableStateOf(AppSettings.obdKeepMotorTabVisible(context)) }

    val hasScanPerm = remember(permNonce) { ObdConnectionManager.hasScanPermission(context) }

    val askPermissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        permNonce++
        if (ObdConnectionManager.hasScanPermission(context)) {
            ObdConnectionManager.startCandidateScan(context)
        }
    }

    LaunchedEffect(hasScanPerm) {
        if (hasScanPerm) {
            ObdConnectionManager.startCandidateScan(context)
        } else {
            ObdConnectionManager.refreshBondedCandidates(context)
        }
    }

    DisposableEffect(Unit) {
        onDispose { ObdConnectionManager.stopCandidateScan(context) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.cardSurface,
        contentColor = colors.textPrimary,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_engine_obd),
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.obd_settings_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = OutfitFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                    )
                    Text(
                        stringResource(R.string.obd_sheet_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
            }

            if (configuredAddress != null) {
                val statusLabel = when (obdState.connectionState) {
                    ObdConnectionState.CONNECTED -> stringResource(R.string.obd_state_connected)
                    ObdConnectionState.CONNECTING -> stringResource(R.string.obd_state_connecting)
                    ObdConnectionState.INITIALIZING -> stringResource(R.string.obd_state_initializing)
                    ObdConnectionState.ERROR -> stringResource(R.string.obd_state_error)
                    ObdConnectionState.DISCONNECTED -> stringResource(R.string.obd_state_disconnected)
                }
                val accent = when (obdState.connectionState) {
                    ObdConnectionState.CONNECTED -> colors.success
                    ObdConnectionState.CONNECTING, ObdConnectionState.INITIALIZING -> colors.accent
                    ObdConnectionState.ERROR -> colors.warning
                    ObdConnectionState.DISCONNECTED -> colors.textSecondary
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.canvas)
                        .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                configuredName ?: configuredAddress.orEmpty(),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary,
                            )
                            Text(
                                buildString {
                                    append(statusLabel)
                                    if (obdState.transportUsed != ObdTransportKind.NONE) {
                                        append(" · ")
                                        append(obdState.transportUsed.name)
                                    }
                                    obdState.protocolName?.let { append(" · $it") }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = accent,
                            )
                        }
                        Box(
                            Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(accent),
                        )
                    }

                    if (obdState.isConnected) {
                        val metricsSummary = listOfNotNull(
                            obdState.rpm?.let { "$it rpm" },
                            obdState.speedKmh?.let { "$it km/h" },
                            obdState.coolantTempC?.let { "$it°C" },
                            obdState.voltageV?.let { String.format(Locale.US, "%.1fV", it) },
                        ).joinToString(" · ")
                        if (metricsSummary.isNotBlank()) {
                            Text(
                                metricsSummary,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary,
                            )
                        }
                        if (obdState.dtcs.isNotEmpty() || obdState.milOn) {
                            Text(
                                obdState.dtcs.joinToString(", ") { it.code }.ifBlank {
                                    stringResource(R.string.obd_dtc_mil_active, obdState.ecuDtcCount)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.danger,
                            )
                        }
                    } else if (!obdState.statusMessage.isNullOrBlank()) {
                        Text(
                            obdState.statusMessage.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                        )
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (obdState.isConnected) {
                                    ObdConnectionManager.requestDtcScan(context)
                                } else {
                                    ObdConnectionManager.reconnectNow(context)
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.45f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Text(
                                stringResource(
                                    if (obdState.isConnected) R.string.obd_dtc_scan_btn else R.string.obd_connect_now,
                                ),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.accent,
                                maxLines = 1,
                            )
                        }
                        if (obdState.isBusyOrConnected) {
                            OutlinedButton(
                                onClick = { ObdConnectionManager.disconnect() },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, colors.cardBorder),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.weight(1f).height(48.dp),
                            ) {
                                Text(
                                    stringResource(R.string.obd_disconnect),
                                    fontSize = 12.sp,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                )
                            }
                        }
                        TextButton(
                            onClick = {
                                ObdConnectionManager.disconnect()
                                AppSettings.setObdDevice(context, null, null, AppSettings.ObdTransportType.AUTO)
                                configuredAddress = null
                                configuredName = null
                                onSaved()
                            },
                            modifier = Modifier.height(48.dp),
                        ) {
                            Text(
                                stringResource(R.string.obd_forget),
                                fontSize = 12.sp,
                                color = colors.danger,
                            )
                        }
                    }
                }
            }

            // Transport Mode Chips (Auto / Classic / BLE)
            Text(
                stringResource(R.string.obd_transport_label),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = colors.textSecondary,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    AppSettings.ObdTransportType.AUTO to R.string.obd_transport_auto,
                    AppSettings.ObdTransportType.CLASSIC to R.string.obd_transport_classic,
                    AppSettings.ObdTransportType.BLE to R.string.obd_transport_ble,
                ).forEach { (type, labelRes) ->
                    val selected = transportPref == type
                    OutlinedButton(
                        onClick = {
                            transportPref = type
                            AppSettings.setObdTransportType(context, type)
                            onSaved()
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (selected) colors.accent else colors.cardBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (selected) colors.accentSoft else colors.canvas,
                            contentColor = if (selected) colors.accent else colors.textPrimary,
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Text(
                            stringResource(labelRes),
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }

            // Auto-connect & Always-show switches
            ObdToggleRow(
                title = stringResource(R.string.obd_auto_connect_title),
                subtitle = stringResource(R.string.obd_auto_connect_desc),
                checked = autoConnect,
                onCheckedChange = {
                    autoConnect = it
                    AppSettings.setObdAutoConnect(context, it)
                    onSaved()
                },
            )
            ObdToggleRow(
                title = stringResource(R.string.obd_keep_tab_title),
                subtitle = stringResource(R.string.obd_keep_tab_desc),
                checked = keepMotorTab,
                onCheckedChange = {
                    keepMotorTab = it
                    AppSettings.setObdKeepMotorTabVisible(context, it)
                    onSaved()
                },
            )

            // Scan Section
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    stringResource(R.string.obd_candidates_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                )
                if (!hasScanPerm) {
                    Button(
                        onClick = { askPermissions.launch(ObdConnectionManager.requiredRuntimePermissions()) },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(stringResource(R.string.obd_permission_btn), fontSize = 12.sp)
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            if (isScanning) {
                                ObdConnectionManager.stopCandidateScan(context)
                            } else {
                                ObdConnectionManager.startCandidateScan(context)
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.45f)),
                        modifier = Modifier.testTag("obd_scan_button"),
                    ) {
                        if (isScanning) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = colors.accent,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            stringResource(if (isScanning) R.string.obd_scanning else R.string.obd_scan_button),
                            fontSize = 12.sp,
                            color = colors.accent,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            if (!hasScanPerm) {
                Text(
                    stringResource(R.string.obd_permission_needed),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.warning,
                )
            }

            if (candidates.isEmpty()) {
                Text(
                    stringResource(R.string.obd_no_candidates),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.canvas)
                        .padding(14.dp),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    candidates.take(12).forEach { cand ->
                        ObdCandidateRow(
                            candidate = cand,
                            selected = cand.address.equals(configuredAddress, ignoreCase = true),
                            onSelect = {
                                val resolvedTransport = if (transportPref == AppSettings.ObdTransportType.AUTO) {
                                    cand.transport
                                } else {
                                    transportPref
                                }
                                AppSettings.setObdDevice(context, cand.address, cand.name, resolvedTransport)
                                configuredAddress = cand.address
                                configuredName = cand.name
                                transportPref = resolvedTransport
                                ObdConnectionManager.connect(context, cand.address, cand.name, resolvedTransport)
                                onSaved()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ObdToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    Row(
        Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.canvas)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = colors.accent,
                uncheckedThumbColor = colors.textSecondary,
                uncheckedTrackColor = colors.cardSurface,
                uncheckedBorderColor = colors.cardBorder,
            ),
        )
    }
}

@Composable
private fun ObdCandidateRow(
    candidate: ObdDeviceCandidate,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    Row(
        Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) colors.accentSoft else colors.canvas)
            .border(
                1.dp,
                if (selected) colors.accent else colors.cardBorder,
                RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onSelect)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            painterResource(R.drawable.ic_bluetooth_obd),
            contentDescription = null,
            tint = if (selected || candidate.likelyObd) colors.accent else colors.textSecondary,
            modifier = Modifier.size(20.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                candidate.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val detail = buildString {
                append(candidate.address)
                append(" · ")
                append(
                    when (candidate.transport) {
                        AppSettings.ObdTransportType.BLE -> "BLE"
                        AppSettings.ObdTransportType.CLASSIC -> "Classic"
                        AppSettings.ObdTransportType.AUTO -> "Dual"
                    },
                )
                candidate.rssi?.let { append(" · ${it} dBm") }
            }
            Text(
                detail,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (candidate.likelyObd) {
            Text(
                stringResource(R.string.obd_badge_recommended),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = colors.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.accentSoft)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            )
        } else if (candidate.isBonded) {
            Text(
                stringResource(R.string.obd_badge_bonded),
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textSecondary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.cardSurface)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            )
        }
    }
}
