package dev.caraalink.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.caraalink.R
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.ui.theme.CarBeamThemeTokens
import dev.caraalink.usb.UsbAccessoryHelper
import dev.caraalink.usb.UsbConnectResult
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsbConnectSheet(
    onDismiss: () -> Unit,
    onOpenDiagnostics: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val colors = CarBeamThemeTokens.colors
    val usbPortVersion by UsbAccessoryHelper.portChangeVersion.collectAsStateWithLifecycle()
    var portStatus by remember { mutableStateOf(UsbAccessoryHelper.inspectPort(context)) }
    var connection by remember { mutableStateOf(ConnectionStateHolder.snapshot) }
    val wasInitiallyConnected = remember {
        ConnectionStateHolder.snapshot.link == CarLink.CABLE && ConnectionStateHolder.snapshot.phase.isCarConnected()
    }

    DisposableEffect(Unit) {
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        val listener: (dev.caraalink.connection.ConnectionSnapshot) -> Unit = { snap ->
            mainHandler.post { connection = snap }
        }
        ConnectionStateHolder.addListener(listener)
        connection = ConnectionStateHolder.snapshot
        onDispose {
            ConnectionStateHolder.removeListener(listener)
            mainHandler.removeCallbacksAndMessages(null)
        }
    }

    val cableConnected = connection.link == CarLink.CABLE && connection.phase.isCarConnected()

    LaunchedEffect(cableConnected) {
        if (!wasInitiallyConnected && cableConnected) {
            onDismiss()
        }
    }

    LaunchedEffect(usbPortVersion) {
        while (true) {
            portStatus = UsbAccessoryHelper.inspectPort(context)
            delay(1_200L)
        }
    }

    val accessory = portStatus.firstAccessory
    val accent = when {
        accessory != null -> colors.success
        portStatus.isLikelyChargeOnlyOrBadCable || portStatus.usbDevicesCount > 0 || portStatus.conflictingApps.isNotEmpty() -> colors.warning
        else -> colors.accent
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.cardSurface,
        contentColor = colors.textPrimary,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .testTag("usb_connect_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(13.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_usb),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.usb_sheet_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        stringResource(R.string.usb_sheet_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(colors.canvas)
                    .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(18.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(accent),
                    )
                    Text(
                        when {
                            accessory != null -> stringResource(
                                R.string.usb_sheet_detected,
                                listOfNotNull(accessory.manufacturer, accessory.model).joinToString(" / "),
                            )
                            portStatus.isLikelyChargeOnlyOrBadCable ->
                                stringResource(R.string.usb_charge_only_title)
                            portStatus.usbDevicesCount > 0 -> stringResource(
                                R.string.usb_sheet_host_device_detected,
                                portStatus.usbDevicesCount,
                            )
                            else -> stringResource(R.string.usb_sheet_waiting)
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                }
                val cableError = if (connection.link == CarLink.CABLE && connection.phase == dev.caraalink.connection.ConnectionPhase.ERROR) {
                    connection.lastError?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
                Text(
                    when {
                        cableError != null -> cableError
                        accessory != null && portStatus.hasPermissionForFirst ->
                            stringResource(R.string.usb_sheet_ready_hint)
                        accessory != null ->
                            stringResource(R.string.usb_sheet_permission_hint)
                        portStatus.isLikelyChargeOnlyOrBadCable ->
                            stringResource(R.string.usb_charge_only_body)
                        portStatus.usbDevicesCount > 0 -> {
                            val base = stringResource(R.string.usb_sheet_host_hint)
                            portStatus.usbHostDevicesSummary?.let { "$base ($it)" } ?: base
                        }
                        else ->
                            stringResource(R.string.usb_sheet_waiting_hint)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (cableError != null) colors.warning else colors.textSecondary,
                )
                if (portStatus.usbDropCount > 0) {
                    Text(
                        stringResource(R.string.usb_drops_warning, portStatus.usbDropCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.warning,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            if (portStatus.conflictingApps.isNotEmpty()) {
                val rivalNames = portStatus.conflictingApps.joinToString(", ") { it.label }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.warningContainer.copy(alpha = 0.55f))
                        .border(1.dp, colors.warning.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        stringResource(R.string.usb_conflict_detected_title, rivalNames),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.warning,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        stringResource(R.string.usb_conflict_detected_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textPrimary,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(
                            onClick = {
                                UsbAccessoryHelper.openAppDetails(context, portStatus.conflictingApps.first().packageName)
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("usb_conflict_open_settings"),
                        ) {
                            Text(stringResource(R.string.usb_conflict_open_settings), color = colors.accent, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(colors.canvas)
                    .border(1.dp, colors.cardBorder, RoundedCornerShape(18.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    stringResource(R.string.usb_sheet_checklist_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                    fontWeight = FontWeight.Bold,
                )
                Text("1. ${stringResource(R.string.usb_sheet_tip_1)}", style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
                Text("2. ${stringResource(R.string.usb_sheet_tip_2)}", style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
                Text("3. ${stringResource(R.string.usb_sheet_tip_3)}", style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
            }

            GlowButton(
                text = stringResource(
                    if (accessory != null) R.string.usb_sheet_connect_now else R.string.usb_sheet_scan_now,
                ),
                onClick = {
                    val result = UsbAccessoryHelper.connectOrRequestPermission(context)
                    portStatus = UsbAccessoryHelper.inspectPort(context)
                    when (result) {
                        is UsbConnectResult.Started -> {
                            Toast.makeText(context, R.string.home_connecting_title, Toast.LENGTH_SHORT).show()
                            onDismiss()
                        }
                        is UsbConnectResult.PermissionRequested -> {
                            Toast.makeText(context, R.string.usb_sheet_permission_toast, Toast.LENGTH_SHORT).show()
                        }
                        is UsbConnectResult.NoAccessory -> {
                            Toast.makeText(context, R.string.usb_sheet_not_found_toast, Toast.LENGTH_SHORT).show()
                        }
                        is UsbConnectResult.Failed -> {
                            Toast.makeText(
                                context,
                                context.getString(R.string.usb_connect_failed_toast, result.reason ?: "FGS"),
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                    }
                },
                modifier = Modifier.testTag("usb_sheet_connect_btn"),
            )

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onOpenDiagnostics != null) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onOpenDiagnostics()
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier.height(48.dp).testTag("usb_sheet_diagnostics_btn"),
                    ) {
                        Icon(painterResource(R.drawable.ic_diagnostics), contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.diagnostics_title), color = colors.accent)
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.height(48.dp),
                ) {
                    Text(stringResource(R.string.action_close), color = colors.textSecondary, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
