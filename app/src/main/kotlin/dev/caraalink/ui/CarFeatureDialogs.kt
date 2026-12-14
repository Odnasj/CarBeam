package dev.caraalink.ui

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import dev.caraalink.R
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.CarBeamThemeTokens
import dev.caraalink.ui.theme.OutfitFontFamily
import dev.caraalink.video.CarMediaBridge
import dev.caraalink.video.WebMediaCommand
import dev.caraalink.video.WebRemoteCommand
import kotlin.math.roundToInt

@Composable
fun OverscanCalibrationDialog(
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val colors = CarBeamThemeTokens.colors
    val initial = remember { AppSettings.carOverscan(context) }
    var top by remember { mutableFloatStateOf(initial.top.toFloat()) }
    var bottom by remember { mutableFloatStateOf(initial.bottom.toFloat()) }
    var left by remember { mutableFloatStateOf(initial.left.toFloat()) }
    var right by remember { mutableFloatStateOf(initial.right.toFloat()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.cardSurface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textPrimary,
        title = { Text(stringResource(R.string.overscan_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.overscan_subtitle), style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                OverscanSlider(stringResource(R.string.overscan_top, top.roundToInt()), top) { top = it }
                OverscanSlider(stringResource(R.string.overscan_bottom, bottom.roundToInt()), bottom) { bottom = it }
                OverscanSlider(stringResource(R.string.overscan_left, left.roundToInt()), left) { left = it }
                OverscanSlider(stringResource(R.string.overscan_right, right.roundToInt()), right) { right = it }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                top = 0f; bottom = 0f; left = 0f; right = 0f
                AppSettings.setCarOverscan(context, AppSettings.OverscanInsets())
                CarMediaBridge.notifyDisplayPrefsChanged()
                onSaved()
            }) {
                Text(stringResource(R.string.overscan_reset), color = colors.warning)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                AppSettings.setCarOverscan(
                    context,
                    AppSettings.OverscanInsets(
                        top = top.roundToInt(),
                        bottom = bottom.roundToInt(),
                        left = left.roundToInt(),
                        right = right.roundToInt(),
                    ),
                )
                CarMediaBridge.notifyDisplayPrefsChanged()
                onSaved()
                onDismiss()
            }) {
                Text(stringResource(R.string.common_save), color = colors.accent, fontWeight = FontWeight.Bold)
            }
        },
    )
}

@Composable
private fun OverscanSlider(label: String, value: Float, onValueChange: (Float) -> Unit) {
    val colors = CarBeamThemeTokens.colors
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.textPrimary)
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = 0f..120f,
            colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accent),
        )
    }
}

@Composable
fun HomeWorkNavDialog(
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val colors = CarBeamThemeTokens.colors
    var home by rememberSaveable { mutableStateOf(AppSettings.homeDestination(context)) }
    var work by rememberSaveable { mutableStateOf(AppSettings.workDestination(context)) }
    var navApp by rememberSaveable { mutableStateOf(AppSettings.preferredNavApp(context)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.cardSurface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textPrimary,
        title = { Text(stringResource(R.string.nav_dialog_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = home,
                    onValueChange = { home = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.nav_home_hint)) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.cardBorder,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = work,
                    onValueChange = { work = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.nav_work_hint)) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.cardBorder,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.nav_app_label), style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        AppSettings.PreferredNavApp.SYSTEM to R.string.nav_app_system,
                        AppSettings.PreferredNavApp.MAPS to R.string.nav_app_maps,
                        AppSettings.PreferredNavApp.WAZE to R.string.nav_app_waze,
                    ).forEach { (app, res) ->
                        FilterChip(
                            selected = navApp == app,
                            onClick = { navApp = app },
                            label = { Text(stringResource(res), fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.accentSoft,
                                selectedLabelColor = colors.accent,
                            ),
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = colors.textSecondary) }
        },
        confirmButton = {
            TextButton(onClick = {
                AppSettings.setHomeDestination(context, home)
                AppSettings.setWorkDestination(context, work)
                AppSettings.setPreferredNavApp(context, navApp)
                onSaved()
                onDismiss()
            }) {
                Text(stringResource(R.string.common_save), color = colors.accent, fontWeight = FontWeight.Bold)
            }
        },
    )
}

@Composable
fun BtAutoConnectDialog(
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val colors = CarBeamThemeTokens.colors
    var hasPerm by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val askPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPerm = granted
    }
    var selectedAddress by remember { mutableStateOf(AppSettings.autoConnectBtAddress(context)) }
    var selectedName by remember { mutableStateOf(AppSettings.autoConnectBtName(context)) }
    var launchTarget by remember { mutableStateOf(AppSettings.autoLaunchTarget(context)) }

    val pairedDevices = remember(hasPerm) {
        if (!hasPerm) emptyList()
        else runCatching {
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            adapter?.bondedDevices?.map { (it.name?.ifBlank { it.address } ?: it.address) to it.address }
                ?.sortedBy { it.first }
                .orEmpty()
        }.getOrDefault(emptyList())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.cardSurface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textPrimary,
        title = { Text(stringResource(R.string.bt_picker_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.bt_picker_subtitle), style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                if (!hasPerm) {
                    OutlinedButton(onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            askPerm.launch(Manifest.permission.BLUETOOTH_CONNECT)
                        }
                    }) {
                        Text(stringResource(R.string.bt_picker_permission_btn), color = colors.accent)
                    }
                } else {
                    BtOptionRow(
                        label = stringResource(R.string.bt_picker_none),
                        selected = selectedAddress == null,
                        onClick = { selectedAddress = null; selectedName = null },
                    )
                    if (pairedDevices.isEmpty()) {
                        Text(stringResource(R.string.bt_picker_no_devices), style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                    } else {
                        for ((name, addr) in pairedDevices) {
                            BtOptionRow(
                                label = "$name ($addr)",
                                selected = selectedAddress.equals(addr, ignoreCase = true),
                                onClick = { selectedAddress = addr; selectedName = name },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.bt_launch_target_title), style = MaterialTheme.typography.labelMedium, color = colors.accent)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        AppSettings.AutoLaunchTarget.ANDROID_AUTO to R.string.bt_launch_aa,
                        AppSettings.AutoLaunchTarget.COCKPIT to R.string.bt_launch_cockpit,
                        AppSettings.AutoLaunchTarget.PHONE_STAY to R.string.bt_launch_phone,
                    ).forEach { (target, res) ->
                        FilterChip(
                            selected = launchTarget == target,
                            onClick = { launchTarget = target },
                            label = { Text(stringResource(res), fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.accentSoft,
                                selectedLabelColor = colors.accent,
                            ),
                        )
                    }
                }
                if (AppSettings.pureAndroidAutoMode(context)) {
                    Text(
                        text = stringResource(R.string.pure_aa_bt_override_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.accent,
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = colors.textSecondary) }
        },
        confirmButton = {
            TextButton(onClick = {
                AppSettings.setAutoConnectBt(context, selectedAddress, selectedName)
                AppSettings.setAutoLaunchTarget(context, launchTarget)
                onSaved()
                onDismiss()
            }) {
                Text(stringResource(R.string.common_save), color = colors.accent, fontWeight = FontWeight.Bold)
            }
        },
    )
}

@Composable
private fun BtOptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = CarBeamThemeTokens.colors
    Row(
        Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
            colors = RadioButtonDefaults.colors(selectedColor = colors.accent, unselectedColor = colors.textSecondary),
        )
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
    }
}

@Composable
fun WebRemoteDialog(
    pageLabel: String,
    onDismiss: () -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    var inputText by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.cardSurface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textPrimary,
        title = {
            Column {
                Text(stringResource(R.string.web_remote_title), fontFamily = OutfitFontFamily, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.web_remote_subtitle, pageLabel), style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(124.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.canvas)
                        .border(1.dp, colors.accent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                CarMediaBridge.sendWebRemote(
                                    WebRemoteCommand.Tap(
                                        xNorm = offset.x / size.width.coerceAtLeast(1),
                                        yNorm = offset.y / size.height.coerceAtLeast(1),
                                    ),
                                )
                            }
                        }
                        .pointerInput(Unit) {
                            detectDragGestures { _, dragAmount ->
                                CarMediaBridge.sendWebRemote(
                                    WebRemoteCommand.Scroll(
                                        dxNorm = -dragAmount.x / size.width.coerceAtLeast(1),
                                        dyNorm = -dragAmount.y / size.height.coerceAtLeast(1),
                                    ),
                                )
                            }
                        }
                        .testTag("web_remote_touchpad"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(R.string.web_remote_touchpad_hint),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(16.dp),
                    )
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.web_remote_input_hint)) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.accent,
                            unfocusedBorderColor = colors.cardBorder,
                            focusedTextColor = colors.textPrimary,
                            unfocusedTextColor = colors.textPrimary,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = {
                            if (inputText.isNotBlank()) {
                                CarMediaBridge.sendWebRemote(WebRemoteCommand.TypeText(inputText.trim(), submit = true))
                                inputText = ""
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.height(52.dp),
                    ) {
                        Text(stringResource(R.string.web_remote_send), fontWeight = FontWeight.Bold)
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RemoteActionBtn(stringResource(R.string.web_remote_seek_back), Modifier.weight(1f)) {
                        CarMediaBridge.sendWebRemote(WebRemoteCommand.SeekSeconds(-10))
                    }
                    RemoteActionBtn("⏯", Modifier.weight(1f)) {
                        CarMediaBridge.sendWebCommand(WebMediaCommand.PLAY_PAUSE)
                    }
                    RemoteActionBtn(stringResource(R.string.web_remote_seek_fwd), Modifier.weight(1f)) {
                        CarMediaBridge.sendWebRemote(WebRemoteCommand.SeekSeconds(10))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RemoteActionBtn(stringResource(R.string.web_remote_back), Modifier.weight(1f)) {
                        CarMediaBridge.sendWebCommand(WebMediaCommand.BACK)
                    }
                    RemoteActionBtn(stringResource(R.string.web_remote_reload), Modifier.weight(1f)) {
                        CarMediaBridge.sendWebCommand(WebMediaCommand.RELOAD)
                    }
                    RemoteActionBtn(stringResource(R.string.web_remote_mute), Modifier.weight(1f)) {
                        CarMediaBridge.sendWebCommand(WebMediaCommand.TOGGLE_MUTE)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_close), color = colors.accent, fontWeight = FontWeight.Bold)
            }
        },
    )
}

@Composable
private fun RemoteActionBtn(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = CarBeamThemeTokens.colors
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = colors.canvas, contentColor = colors.textPrimary),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
        modifier = modifier.height(48.dp),
    ) {
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
