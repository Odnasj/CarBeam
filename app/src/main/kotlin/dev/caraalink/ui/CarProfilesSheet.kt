package dev.caraalink.ui

import android.widget.Toast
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caraalink.R
import dev.caraalink.aa.AaReconnectBus
import dev.caraalink.settings.AppSettings
import dev.caraalink.settings.CarProfileMeta
import dev.caraalink.settings.CarProfiles
import dev.caraalink.ui.theme.CarBeamThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CarProfilesSheet(
    onDismiss: () -> Unit,
    onProfileChanged: (String) -> Unit,
    connectionSnapshot: dev.caraalink.connection.ConnectionSnapshot = dev.caraalink.connection.ConnectionStateHolder.snapshot,
) {
    val context = LocalContext.current
    val colors = CarBeamThemeTokens.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var profiles by remember { mutableStateOf(CarProfiles.listProfileMetas(context)) }
    var activeName by remember { mutableStateOf(AppSettings.activeCarProfile(context)) }
    var newName by rememberSaveable { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<String?>(null) }
    var imageVersion by remember { mutableStateOf(0) }
    val rememberedCar = remember { AppSettings.wirelessCar(context) }
    val activeVisual = remember(activeName, connectionSnapshot, imageVersion, profiles) {
        dev.caraalink.car.CarImageStore.resolve(context, activeName, connectionSnapshot, rememberedCar)
    }

    fun refresh() {
        profiles = CarProfiles.listProfileMetas(context)
        activeName = AppSettings.activeCarProfile(context)
        imageVersion++
        onProfileChanged(activeName)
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
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_car), contentDescription = null, tint = colors.accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.profiles_title), style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
            }
            Spacer(Modifier.height(14.dp))

            CarImagePickerCard(
                visual = activeVisual,
                activeProfileName = activeName,
                onImageUpdated = { refresh() },
            )
            Spacer(Modifier.height(14.dp))

            Text(
                stringResource(R.string.profiles_geely_presets_title),
                style = MaterialTheme.typography.labelLarge,
                color = colors.accent,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                stringResource(R.string.profiles_geely_presets_subtitle),
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (preset in CarProfiles.GEELY_PRESETS) {
                    val isSelected = activeName == preset.profileName
                    val chipShape = RoundedCornerShape(14.dp)
                    Column(
                        Modifier
                            .widthIn(min = 152.dp, max = 196.dp)
                            .clip(chipShape)
                            .background(if (isSelected) colors.accentSoft else colors.canvas)
                            .border(1.dp, if (isSelected) colors.accent else colors.cardBorder, chipShape)
                            .clickable {
                                val applied = CarProfiles.applyPreset(context, preset)
                                refresh()
                                AaReconnectBus.onVideoSettingsChanged?.invoke()
                                Toast
                                    .makeText(context, context.getString(R.string.profiles_applied, applied), Toast.LENGTH_SHORT)
                                    .show()
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("preset_chip_${preset.id}"),
                    ) {
                        Text(
                            preset.profileName,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isSelected) colors.accent else colors.textPrimary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            preset.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            if (profiles.isEmpty()) {
                Text(
                    stringResource(R.string.profiles_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (meta in profiles) {
                        val rowVisual = remember(meta, connectionSnapshot, imageVersion) {
                            dev.caraalink.car.CarImageStore.resolve(context, meta.name, connectionSnapshot, rememberedCar)
                        }
                        ProfileMetaRow(
                            meta = meta,
                            visual = rowVisual,
                            selected = meta.name == activeName,
                            rememberedCarName = rememberedCar?.name,
                            rememberedCarAddress = rememberedCar?.address,
                            onApply = {
                                if (CarProfiles.loadProfile(context, meta.name)) {
                                    refresh()
                                    AaReconnectBus.onVideoSettingsChanged?.invoke()
                                    Toast
                                        .makeText(context, context.getString(R.string.profiles_applied, meta.name), Toast.LENGTH_SHORT)
                                        .show()
                                    onDismiss()
                                }
                            },
                            onOverwrite = {
                                CarProfiles.saveProfile(context, meta.name)
                                refresh()
                                Toast
                                    .makeText(context, context.getString(R.string.profiles_updated, meta.name), Toast.LENGTH_SHORT)
                                    .show()
                            },
                            onRename = { renameTarget = meta.name },
                            onToggleLinkCar = {
                                if (meta.linkedCarAddress == rememberedCar?.address && rememberedCar != null) {
                                    CarProfiles.linkWirelessCar(context, meta.name, null, null)
                                } else if (rememberedCar != null) {
                                    CarProfiles.linkWirelessCar(context, meta.name, rememberedCar.address, rememberedCar.name)
                                }
                                refresh()
                            },
                            onDelete = {
                                CarProfiles.deleteProfile(context, meta.name)
                                refresh()
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Text(
                stringResource(R.string.profiles_save_current),
                style = MaterialTheme.typography.labelLarge,
                color = colors.accent,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                CarProfiles.currentSummary(context),
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                singleLine = true,
                label = { Text(stringResource(R.string.profiles_name_hint)) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.accent,
                    unfocusedBorderColor = colors.cardBorder,
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_name_input"),
            )
            Spacer(Modifier.height(12.dp))
            GlowButton(
                text = stringResource(R.string.profiles_save),
                onClick = {
                    val clean = newName.trim()
                    if (clean.isNotEmpty()) {
                        CarProfiles.saveProfile(context, clean)
                        refresh()
                        newName = ""
                        Toast
                            .makeText(context, context.getString(R.string.profiles_saved, clean), Toast.LENGTH_SHORT)
                            .show()
                    }
                },
                modifier = Modifier.testTag("profile_save_button"),
            )
        }
    }

    renameTarget?.let { target ->
        RenameProfileDialog(
            initialName = target,
            onDismiss = { renameTarget = null },
            onConfirm = { newTitle ->
                if (CarProfiles.renameProfile(context, target, newTitle)) {
                    refresh()
                }
                renameTarget = null
            },
        )
    }
}

@Composable
private fun ProfileMetaRow(
    meta: CarProfileMeta,
    visual: dev.caraalink.car.ResolvedCarVisual,
    selected: Boolean,
    rememberedCarName: String?,
    rememberedCarAddress: String?,
    onApply: () -> Unit,
    onOverwrite: () -> Unit,
    onRename: () -> Unit,
    onToggleLinkCar: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    var menuExpanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) colors.accentSoft.copy(alpha = 0.65f) else colors.canvas)
            .border(1.dp, if (selected) colors.accent else colors.cardBorder, shape)
            .clickable(onClick = onApply)
            .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)
            .testTag("profile_item_${meta.name}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.cardSurface)
                .border(1.dp, if (selected) colors.accent else colors.cardBorder, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            CarAvatarImage(
                visual = visual,
                contentDescription = meta.name,
                modifier = Modifier.size(40.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                meta.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = colors.textPrimary,
            )
            Text(
                meta.summary,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
            )
            if (!meta.linkedCarName.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    stringResource(R.string.profiles_auto_linked, meta.linkedCarName),
                    color = colors.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.profiles_actions),
                    tint = colors.textSecondary,
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                modifier = Modifier.background(colors.cardSurface),
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.profiles_update_current), color = colors.textPrimary) },
                    onClick = {
                        menuExpanded = false
                        onOverwrite()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.profiles_rename), color = colors.textPrimary) },
                    onClick = {
                        menuExpanded = false
                        onRename()
                    },
                )
                if (rememberedCarAddress != null && rememberedCarName != null) {
                    val isLinkedToThis = meta.linkedCarAddress == rememberedCarAddress
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (isLinkedToThis) {
                                    stringResource(R.string.profiles_unlink_car)
                                } else {
                                    stringResource(R.string.profiles_link_car, rememberedCarName)
                                },
                                color = colors.accent,
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onToggleLinkCar()
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.profiles_delete), color = colors.danger) },
                    onClick = {
                        menuExpanded = false
                        onDelete()
                    },
                )
            }
        }
    }
}

@Composable
private fun RenameProfileDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    var text by rememberSaveable(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.cardSurface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textPrimary,
        title = { Text(stringResource(R.string.profiles_rename), fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text(stringResource(R.string.profiles_name_hint)) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.accent,
                    unfocusedBorderColor = colors.cardBorder,
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textPrimary,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { if (text.isNotBlank()) onConfirm(text.trim()) }) {
                Text(stringResource(R.string.action_save), color = colors.accent, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel), color = colors.textSecondary)
            }
        },
    )
}
