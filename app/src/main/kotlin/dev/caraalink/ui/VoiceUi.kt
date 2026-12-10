package dev.caraalink.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caraalink.R
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.CarBeamThemeTokens
import dev.caraalink.ui.theme.OutfitFontFamily
import dev.caraalink.voice.CustomVoiceCommand
import dev.caraalink.voice.VoiceActionType
import dev.caraalink.voice.VoiceCommandMatcher
import dev.caraalink.voice.VoiceUiState
import java.util.UUID

@Immutable
data class VoiceUiBridge(
    val isListening: Boolean = false,
    val onTriggerVoice: () -> Unit,
    val onOpenVoiceSettings: () -> Unit,
)

val LocalVoiceUiBridge = compositionLocalOf<VoiceUiBridge?> { null }

/**
 * Floating hands-free voice command button for the primary dashboard Scaffold.
 */
@Composable
fun VoiceFab(
    isListening: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CarBeamThemeTokens.colors
    val pulseTransition = rememberInfiniteTransition(label = "voiceFabPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isListening) 1.09f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "voiceFabScale",
    )

    FloatingActionButton(
        onClick = onClick,
        shape = CircleShape,
        containerColor = if (isListening) colors.danger else colors.accent,
        contentColor = if (isListening) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
        elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp),
        modifier = modifier
            .size(56.dp)
            .scale(pulseScale)
            .testTag("voice_fab_button"),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_mic),
            contentDescription = stringResource(
                if (isListening) R.string.voice_stop_listening else R.string.voice_btn_label,
            ),
            modifier = Modifier.size(26.dp),
        )
    }
}

/**
 * Compact 48.dp header voice button placed inside [SubScreen] top bars so drivers
 * can issue hands-free commands from Multimedia, Settings, Diagnostics, and Bug Report screens.
 */
@Composable
fun VoiceHeaderButton(
    isListening: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CarBeamThemeTokens.colors
    val bg = if (isListening) colors.danger else colors.cardSurface
    val border = if (isListening) colors.danger else colors.cardBorder
    val tint = if (isListening) MaterialTheme.colorScheme.onError else colors.accent
    IconButton(
        onClick = onClick,
        modifier = modifier
            .size(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(14.dp))
            .testTag("subscreen_voice_button"),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_mic),
            contentDescription = stringResource(
                if (isListening) R.string.voice_stop_listening else R.string.voice_btn_label,
            ),
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
    }
}

/**
 * Top floating overlay showing active speech recognition state, partial transcript,
 * Bluetooth vs phone mic indicator, execution confirmation, or error details.
 */
@Composable
fun VoiceStatusOverlay(
    state: VoiceUiState,
    onStopListening: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CarBeamThemeTokens.colors
    val visible = state !is VoiceUiState.Idle

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)) + slideInVertically(initialOffsetY = { -it }),
        exit = fadeOut(tween(160)) + slideOutVertically(targetOffsetY = { -it }),
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            val accent = when (state) {
                is VoiceUiState.Listening -> colors.accent
                is VoiceUiState.Executed -> colors.success
                is VoiceUiState.Error -> colors.warning
                VoiceUiState.Idle -> colors.accent
            }
            val badgeBg = when (state) {
                is VoiceUiState.Listening -> colors.accentSoft
                is VoiceUiState.Executed -> colors.successContainer
                is VoiceUiState.Error -> colors.warningContainer
                VoiceUiState.Idle -> colors.accentSoft
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 580.dp)
                    .shadow(
                        elevation = 10.dp,
                        shape = RoundedCornerShape(20.dp),
                        ambientColor = colors.quickActionShadow,
                        spotColor = colors.quickActionShadow,
                    )
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.cardSurface)
                    .border(1.2.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
                    .clickable {
                        if (state !is VoiceUiState.Listening) onDismiss()
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("voice_status_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(badgeBg),
                    contentAlignment = Alignment.Center,
                ) {
                    when (state) {
                        is VoiceUiState.Listening, VoiceUiState.Idle -> Icon(
                            painter = painterResource(R.drawable.ic_mic),
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(20.dp),
                        )
                        is VoiceUiState.Executed -> Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(22.dp),
                        )
                        is VoiceUiState.Error -> Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                Column(Modifier.weight(1f)) {
                    when (state) {
                        is VoiceUiState.Listening -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.voice_btn_listening),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = stringResource(
                                        when {
                                            state.usingCarBtMic -> R.string.voice_mic_car_bt
                                            state.isPhoneFallback -> R.string.voice_mic_phone_fallback
                                            else -> R.string.voice_mic_phone
                                        },
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.accent,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(colors.accentSoft)
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                            Text(
                                text = state.partialTranscript.ifBlank { stringResource(R.string.voice_btn_speak_now) },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        is VoiceUiState.Executed -> {
                            Text(
                                text = state.feedbackMessage,
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "“${state.transcript}”",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        is VoiceUiState.Error -> {
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        VoiceUiState.Idle -> Unit
                    }
                }

                if (state is VoiceUiState.Listening) {
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.size(48.dp).testTag("voice_banner_settings_btn"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = stringResource(R.string.voice_dialog_title),
                            tint = colors.textSecondary,
                        )
                    }
                    IconButton(
                        onClick = onStopListening,
                        modifier = Modifier.size(48.dp).testTag("voice_banner_stop_btn"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.voice_stop_listening),
                            tint = colors.danger,
                        )
                    }
                } else {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(48.dp).testTag("voice_banner_dismiss_btn"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_cancel),
                            tint = colors.textSecondary,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Dialog for configuring Car Bluetooth Microphone preference, spoken TTS feedback,
 * viewing built-in driving voice triggers, and creating custom voice phrases.
 */
@Composable
fun VoiceSettingsDialog(
    onDismiss: () -> Unit,
    onTryVoice: () -> Unit,
) {
    val context = LocalContext.current
    val colors = CarBeamThemeTokens.colors
    var useCarBtMic by remember { mutableStateOf(AppSettings.useCarBluetoothMic(context)) }
    var ttsFeedback by remember { mutableStateOf(AppSettings.voiceFeedbackTts(context)) }
    var customCommands by remember {
        mutableStateOf(VoiceCommandMatcher.parseCustomJson(AppSettings.customVoiceCommandsJson(context)))
    }
    var phraseDraft by rememberSaveable { mutableStateOf("") }
    var targetDraft by rememberSaveable { mutableStateOf("") }
    var selectedAction by rememberSaveable { mutableStateOf(VoiceActionType.TOGGLE_DARK_MODE) }

    val selectableActions = remember {
        listOf(
            VoiceActionType.TOGGLE_DARK_MODE,
            VoiceActionType.OPEN_MULTIMEDIA,
            VoiceActionType.TRIGGER_DIAGNOSTIC_REPORT,
            VoiceActionType.NAVIGATE_HOME,
            VoiceActionType.NAVIGATE_WORK,
            VoiceActionType.OPEN_ANDROID_AUTO,
            VoiceActionType.OPEN_COCKPIT,
            VoiceActionType.OPEN_WEB_URL,
            VoiceActionType.OPEN_APP_PACKAGE,
            VoiceActionType.MEDIA_PLAY_PAUSE,
            VoiceActionType.MEDIA_NEXT,
            VoiceActionType.MEDIA_PREV,
            VoiceActionType.MEDIA_MUTE,
            VoiceActionType.TOGGLE_AUDIO_ROUTE,
            VoiceActionType.DAY_MODE,
            VoiceActionType.NIGHT_MODE,
            VoiceActionType.DIM_SCREEN,
            VoiceActionType.DISCONNECT_CAR,
        )
    }

    fun persistCustom(updated: List<CustomVoiceCommand>) {
        customCommands = updated
        AppSettings.setCustomVoiceCommandsJson(context, VoiceCommandMatcher.toJson(updated))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.cardSurface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textPrimary,
        title = {
            Column {
                Text(
                    stringResource(R.string.voice_dialog_title),
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    stringResource(R.string.voice_dialog_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
        },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable {
                            val next = !useCarBtMic
                            useCarBtMic = next
                            AppSettings.setUseCarBluetoothMic(context, next)
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            stringResource(R.string.voice_use_car_mic),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                        )
                        Text(
                            stringResource(R.string.voice_use_car_mic_desc),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                        )
                    }
                    Switch(
                        checked = useCarBtMic,
                        onCheckedChange = {
                            useCarBtMic = it
                            AppSettings.setUseCarBluetoothMic(context, it)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                            checkedTrackColor = colors.accent,
                        ),
                    )
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable {
                            val next = !ttsFeedback
                            ttsFeedback = next
                            AppSettings.setVoiceFeedbackTts(context, next)
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            stringResource(R.string.voice_tts_feedback),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                        )
                        Text(
                            stringResource(R.string.voice_tts_feedback_desc),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                        )
                    }
                    Switch(
                        checked = ttsFeedback,
                        onCheckedChange = {
                            ttsFeedback = it
                            AppSettings.setVoiceFeedbackTts(context, it)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                            checkedTrackColor = colors.accent,
                        ),
                    )
                }

                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.canvas)
                        .border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp))
                        .padding(10.dp),
                ) {
                    Text(
                        stringResource(R.string.voice_presets_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.accent,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.voice_presets_list),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }

                Text(
                    stringResource(R.string.voice_custom_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textPrimary,
                )

                if (customCommands.isEmpty()) {
                    Text(
                        stringResource(R.string.voice_custom_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (cmd in customCommands) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.canvas)
                                    .border(1.dp, colors.cardBorder, RoundedCornerShape(12.dp))
                                    .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "“${cmd.phrase}”",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.textPrimary,
                                    )
                                    Text(
                                        buildString {
                                            append(voiceActionLabel(cmd.actionType))
                                            if (cmd.target.isNotBlank()) {
                                                append(" · ")
                                                append(cmd.target)
                                            }
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.accent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(
                                    onClick = { persistCustom(customCommands.filterNot { it.id == cmd.id }) },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = stringResource(R.string.voice_custom_delete),
                                        tint = colors.textSecondary,
                                    )
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = phraseDraft,
                    onValueChange = { phraseDraft = it.take(80) },
                    singleLine = true,
                    label = { Text(stringResource(R.string.voice_custom_phrase_hint)) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.cardBorder,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("voice_custom_phrase_input"),
                )

                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (action in selectableActions) {
                        FilterChip(
                            selected = selectedAction == action,
                            onClick = { selectedAction = action },
                            label = { Text(voiceActionLabel(action), maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.accentSoft,
                                selectedLabelColor = colors.accent,
                            ),
                        )
                    }
                }

                if (selectedAction == VoiceActionType.OPEN_WEB_URL ||
                    selectedAction == VoiceActionType.OPEN_APP_PACKAGE ||
                    selectedAction == VoiceActionType.NAVIGATE_HOME ||
                    selectedAction == VoiceActionType.NAVIGATE_WORK
                ) {
                    OutlinedTextField(
                        value = targetDraft,
                        onValueChange = { targetDraft = it.take(180) },
                        singleLine = true,
                        label = { Text(stringResource(R.string.voice_custom_target_hint)) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.accent,
                            unfocusedBorderColor = colors.cardBorder,
                            focusedTextColor = colors.textPrimary,
                            unfocusedTextColor = colors.textPrimary,
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("voice_custom_target_input"),
                    )
                }

                OutlinedButton(
                    onClick = {
                        val phrase = phraseDraft.trim()
                        if (phrase.isNotEmpty()) {
                            val newCmd = CustomVoiceCommand(
                                id = UUID.randomUUID().toString(),
                                phrase = phrase,
                                actionType = selectedAction,
                                target = targetDraft.trim(),
                            )
                            persistCustom(customCommands + newCmd)
                            phraseDraft = ""
                            targetDraft = ""
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.5f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.accent),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("voice_custom_add_btn"),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.voice_custom_add), fontWeight = FontWeight.Bold)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onTryVoice()
                },
                modifier = Modifier.testTag("voice_dialog_try_btn"),
            ) {
                Text(stringResource(R.string.voice_btn_label), color = colors.accent, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close), color = colors.textSecondary)
            }
        },
    )
}

@Composable
fun voiceActionLabel(action: VoiceActionType): String = stringResource(
    when (action) {
        VoiceActionType.NAVIGATE_HOME -> R.string.voice_act_nav_home
        VoiceActionType.NAVIGATE_WORK -> R.string.voice_act_nav_work
        VoiceActionType.OPEN_ANDROID_AUTO -> R.string.voice_act_open_aa
        VoiceActionType.OPEN_COCKPIT -> R.string.voice_act_open_cockpit
        VoiceActionType.OPEN_MULTIMEDIA -> R.string.voice_act_open_multimedia
        VoiceActionType.TRIGGER_DIAGNOSTIC_REPORT -> R.string.voice_act_diagnostic_report
        VoiceActionType.OPEN_WEB_URL -> R.string.voice_act_open_web
        VoiceActionType.OPEN_APP_PACKAGE -> R.string.voice_act_open_app
        VoiceActionType.MEDIA_PLAY_PAUSE -> R.string.voice_act_play_pause
        VoiceActionType.MEDIA_NEXT -> R.string.voice_act_next
        VoiceActionType.MEDIA_PREV -> R.string.voice_act_prev
        VoiceActionType.MEDIA_MUTE -> R.string.voice_act_mute
        VoiceActionType.TOGGLE_AUDIO_ROUTE -> R.string.voice_act_toggle_audio
        VoiceActionType.TOGGLE_DARK_MODE -> R.string.voice_act_toggle_dark
        VoiceActionType.DAY_MODE -> R.string.voice_act_day
        VoiceActionType.NIGHT_MODE -> R.string.voice_act_night
        VoiceActionType.DIM_SCREEN -> R.string.voice_act_dim
        VoiceActionType.DISCONNECT_CAR -> R.string.voice_act_disconnect
    },
)
