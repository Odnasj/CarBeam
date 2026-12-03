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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import dev.caraalink.R
import dev.caraalink.ui.theme.Dash
import dev.caraalink.usb.UsbAccessoryHelper
import dev.caraalink.usb.UsbConnectResult
import kotlinx.coroutines.delay

/**
 * Interactive USB cable connection & troubleshooting sheet.
 * Polls [UsbAccessoryHelper.inspectPort] while open so plugging the cable in
 * or unlocking the head unit immediately lights up and lets the driver connect.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsbConnectSheet(
    onDismiss: () -> Unit,
    onOpenDiagnostics: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var portStatus by remember { mutableStateOf(UsbAccessoryHelper.inspectPort(context)) }

    LaunchedEffect(Unit) {
        while (true) {
            portStatus = UsbAccessoryHelper.inspectPort(context)
            delay(1_200L)
        }
    }

    val accessory = portStatus.firstAccessory
    val accent = when {
        accessory != null -> Dash.Teal
        portStatus.usbDevicesCount > 0 -> Dash.Amber
        else -> Dash.Cyan
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Dash.TileElevated,
        contentColor = Dash.Text,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .testTag("usb_connect_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.16f))
                        .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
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
                        color = Dash.Text,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        stringResource(R.string.usb_sheet_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = Dash.Muted,
                    )
                }
            }

            // Live USB port status card
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Dash.Track)
                    .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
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
                            portStatus.usbDevicesCount > 0 -> stringResource(
                                R.string.usb_sheet_host_device_detected,
                                portStatus.usbDevicesCount,
                            )
                            else -> stringResource(R.string.usb_sheet_waiting)
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = Dash.Text,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    when {
                        accessory != null && portStatus.hasPermissionForFirst ->
                            stringResource(R.string.usb_sheet_ready_hint)
                        accessory != null ->
                            stringResource(R.string.usb_sheet_permission_hint)
                        portStatus.usbDevicesCount > 0 ->
                            stringResource(R.string.usb_sheet_host_hint)
                        else ->
                            stringResource(R.string.usb_sheet_waiting_hint)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Dash.Muted,
                )
            }

            // Step-by-step USB checklist
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Dash.Tile)
                    .border(1.dp, Dash.TileBorder, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    stringResource(R.string.usb_sheet_checklist_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = Dash.Cyan,
                    fontWeight = FontWeight.Bold,
                )
                Text("1. ${stringResource(R.string.usb_sheet_tip_1)}", style = MaterialTheme.typography.bodySmall, color = Dash.Text)
                Text("2. ${stringResource(R.string.usb_sheet_tip_2)}", style = MaterialTheme.typography.bodySmall, color = Dash.Text)
                Text("3. ${stringResource(R.string.usb_sheet_tip_3)}", style = MaterialTheme.typography.bodySmall, color = Dash.Text)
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
                        border = BorderStroke(1.dp, Dash.TileBorder),
                        modifier = Modifier.height(48.dp).testTag("usb_sheet_diagnostics_btn"),
                    ) {
                        Icon(painterResource(R.drawable.ic_diagnostics), contentDescription = null, tint = Dash.Cyan, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.diagnostics_title), color = Dash.Cyan)
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.height(48.dp),
                ) {
                    Text(stringResource(R.string.action_close), color = Dash.Muted, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
