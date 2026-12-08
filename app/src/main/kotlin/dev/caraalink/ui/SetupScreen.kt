package dev.caraalink.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.caraalink.R
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.CarBeamThemeTokens
import dev.caraalink.ui.theme.OutfitFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val SETUP_PERMISSIONS = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(Manifest.permission.BLUETOOTH_CONNECT)
    add(Manifest.permission.ACCESS_FINE_LOCATION)
    add(Manifest.permission.ACCESS_COARSE_LOCATION)
    add(Manifest.permission.RECORD_AUDIO)
}.toTypedArray()

private fun Context.granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

fun permissionsGranted(context: Context): Boolean =
    NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        (context.granted(Manifest.permission.ACCESS_COARSE_LOCATION) || context.granted(Manifest.permission.ACCESS_FINE_LOCATION)) &&
        context.granted(Manifest.permission.RECORD_AUDIO)

private fun readSetupProgress(context: Context, serverRunning: Boolean) = SetupProgress(
    permissionsGranted = permissionsGranted(context),
    devModeConfirmed = AppSettings.devModeConfirmed(context),
    serverRunning = serverRunning,
    carConnectedOnce = AppSettings.carConnectedOnce(context),
)

private fun SetupProgress.isStepComplete(step: Int): Boolean = when (step) {
    1 -> permissionsGranted
    2 -> devModeConfirmed || serverRunning
    3 -> serverRunning
    4 -> carConnectedOnce
    else -> currentStep() >= 5
}

/**
 * Unified 5-step Guided Setup + Interactive Tutorial wizard.
 * Each step pairs tutorial guidance with its live setup action and real-time verification.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SetupScreen(
    onDone: () -> Unit,
    onOpenNearby: () -> Unit,
    isReviewMode: Boolean = false,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    var progress by remember { mutableStateOf(readSetupProgress(context, serverRunning = false)) }
    var viewedStep by rememberSaveable {
        mutableIntStateOf(if (isReviewMode) 1 else progress.currentStep().coerceIn(1, 5))
    }
    var requested by rememberSaveable { mutableStateOf(false) }
    var showUsbSheet by remember { mutableStateOf(false) }

    val finishWizard = {
        AppSettings.setTutorialCompleted(context, true)
        AppSettings.setSetupComplete(context, true)
        onDone()
    }

    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val running = withContext(Dispatchers.IO) { AndroidAutoServer.isRunning() }
                val updated = readSetupProgress(context, running)
                val wasCurrentComplete = progress.isStepComplete(viewedStep)
                val isCurrentComplete = updated.isStepComplete(viewedStep)
                progress = updated

                // Auto-advance only when the step currently on screen just became complete during setup.
                if (!isReviewMode && !wasCurrentComplete && isCurrentComplete && viewedStep < 5) {
                    viewedStep = updated.currentStep().coerceIn(1, 5)
                }
                delay(2_000)
            }
        }
    }

    val askPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        requested = true
    }

    val colors = CarBeamThemeTokens.colors
    Surface(Modifier.fillMaxSize().dashGlow(), color = Color.Transparent, contentColor = colors.textPrimary) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CarBeamLogoMark(size = 34.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            stringResource(R.string.tutorial_open).uppercase(),
                            color = colors.accent,
                            fontFamily = OutfitFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.4.sp,
                        )
                    }
                    TextButton(
                        onClick = finishWizard,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("setup_skip_button"),
                    ) {
                        Text(
                            stringResource(if (isReviewMode) R.string.action_close else R.string.tutorial_skip),
                            color = colors.textSecondary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.setup_subtitle), style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)

                Spacer(Modifier.height(16.dp))
                StepPillRow(
                    currentStep = viewedStep,
                    progress = progress,
                    onSelectStep = { viewedStep = it },
                )

                Spacer(Modifier.height(16.dp))
                AnimatedContent(targetState = viewedStep, label = "guided_setup_step") { stepIndex ->
                    val complete = progress.isStepComplete(stepIndex)
                    val cardAccent = when {
                        stepIndex == 5 -> colors.accent
                        complete -> colors.success
                        else -> colors.accent
                    }
                    val shape = RoundedCornerShape(22.dp)
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .bentoCard(cornerRadius = 22.dp),
                        shape = shape,
                        colors = CardDefaults.cardColors(containerColor = colors.cardSurface),
                    ) {
                        Column(Modifier.padding(20.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier
                                            .size(46.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(cardAccent.copy(alpha = 0.12f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            painterResource(stepIconRes(stepIndex)),
                                            contentDescription = null,
                                            tint = cardAccent,
                                            modifier = Modifier.size(24.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        "$stepIndex / 5",
                                        color = cardAccent,
                                        fontFamily = OutfitFontFamily,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.2.sp,
                                    )
                                }
                                if (stepIndex <= 4) {
                                    StatusBadge(complete = complete)
                                }
                            }

                            Spacer(Modifier.height(16.dp))
                            Text(
                                stringResource(stepTitleRes(stepIndex)),
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.textPrimary,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                stringResource(stepBodyRes(stepIndex)),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textSecondary,
                            )

                            Spacer(Modifier.height(14.dp))
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.canvas)
                                    .border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp))
                                    .padding(14.dp),
                            ) {
                                Text(
                                    stringResource(R.string.setup_tutorial_tip_label).uppercase(),
                                    color = colors.accent,
                                    fontFamily = OutfitFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.2.sp,
                                )
                                Spacer(Modifier.height(6.dp))
                                when (stepIndex) {
                                    1 -> Text(stringResource(R.string.setup_step1_tip), style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
                                    2 -> Text(stringResource(R.string.setup_step2_tip), style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
                                    3 -> {
                                        Text(stringResource(R.string.setup_step3_tip), style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
                                        Spacer(Modifier.height(10.dp))
                                        MenuHint(stringResource(R.string.menu_start_server))
                                    }
                                    4 -> Text(stringResource(R.string.setup_step4_tip), style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
                                    else -> FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        FeatureTag(R.string.module_profiles, colors.accent)
                                        FeatureTag(R.string.module_streaming, colors.info)
                                        FeatureTag(R.string.diagnostics_obd_title, colors.success)
                                        FeatureTag(R.string.module_diagnostics, colors.success)
                                        FeatureTag(R.string.bug_report_title, colors.warning)
                                    }
                                }
                            }

                            Spacer(Modifier.height(16.dp))
                            when (stepIndex) {
                                1 -> GlowButton(
                                    text = stringResource(R.string.setup_perm_button),
                                    onClick = {
                                        if (requested) {
                                            context.startActivity(
                                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                            )
                                        } else {
                                            askPermissions.launch(SETUP_PERMISSIONS)
                                        }
                                    },
                                    modifier = Modifier.testTag("setup_step1_action"),
                                )
                                2 -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    GlowButton(
                                        text = stringResource(R.string.open_aa),
                                        onClick = { AndroidAutoServer.openSettings(context) },
                                        modifier = Modifier.testTag("setup_step2_open_aa"),
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            AppSettings.setDevModeConfirmed(context, true)
                                            progress = readSetupProgress(context, progress.serverRunning)
                                            viewedStep = 3
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, colors.cardBorder),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("setup_step2_confirm"),
                                    ) {
                                        Text(stringResource(R.string.setup_dev_done), color = colors.accent, fontWeight = FontWeight.Bold)
                                    }
                                }
                                3 -> GlowButton(
                                    text = stringResource(R.string.open_aa),
                                    onClick = { AndroidAutoServer.openSettings(context) },
                                    modifier = Modifier.testTag("setup_step3_open_aa"),
                                )
                                4 -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    GlowButton(
                                        text = stringResource(R.string.home_connect_wireless),
                                        onClick = onOpenNearby,
                                        modifier = Modifier.testTag("setup_step4_nearby"),
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            when (dev.caraalink.usb.UsbAccessoryHelper.connectOrRequestPermission(context)) {
                                                is dev.caraalink.usb.UsbConnectResult.Started -> finishWizard()
                                                is dev.caraalink.usb.UsbConnectResult.PermissionRequested -> Unit
                                                is dev.caraalink.usb.UsbConnectResult.NoAccessory,
                                                is dev.caraalink.usb.UsbConnectResult.Failed -> showUsbSheet = true
                                            }
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, colors.cardBorder),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("setup_step4_usb"),
                                    ) {
                                        Icon(painterResource(R.drawable.ic_usb), contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(stringResource(R.string.home_connect_usb), color = colors.accent, fontWeight = FontWeight.Bold)
                                    }
                                }
                                5 -> GlowButton(
                                    text = stringResource(R.string.setup_finish_home),
                                    onClick = finishWizard,
                                    modifier = Modifier.testTag("setup_finish_button"),
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.weight(1f, fill = true))
                Spacer(Modifier.height(18.dp))

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (viewedStep > 1) {
                        OutlinedButton(
                            onClick = { viewedStep-- },
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, colors.cardBorder),
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .testTag("setup_prev_button"),
                        ) {
                            Text(stringResource(R.string.tutorial_prev), color = colors.textPrimary, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (viewedStep < 5) {
                        GlowButton(
                            text = stringResource(R.string.tutorial_next),
                            onClick = { viewedStep++ },
                            modifier = Modifier
                                .weight(if (viewedStep > 1) 1.4f else 1f)
                                .testTag("setup_next_button"),
                        )
                    } else {
                        GlowButton(
                            text = stringResource(R.string.tutorial_finish),
                            onClick = finishWizard,
                            modifier = Modifier
                                .weight(1.4f)
                                .testTag("setup_done_button"),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { SendLogsLink() }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (showUsbSheet) {
        UsbConnectSheet(onDismiss = { showUsbSheet = false })
    }
}

@Composable
private fun StepPillRow(
    currentStep: Int,
    progress: SetupProgress,
    onSelectStep: (Int) -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (step in 1..5) {
            val active = step == currentStep
            val done = step <= 4 && progress.isStepComplete(step)
            val shape = RoundedCornerShape(14.dp)
            Box(
                Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .height(44.dp)
                    .clip(shape)
                    .background(
                        when {
                            active -> colors.accentSoft
                            done -> colors.successContainer
                            else -> colors.cardSurface
                        },
                    )
                    .border(
                        width = if (active) 1.5.dp else 1.dp,
                        color = when {
                            active -> colors.accent
                            done -> colors.success.copy(alpha = 0.55f)
                            else -> colors.cardBorder
                        },
                        shape = shape,
                    )
                    .clickable { onSelectStep(step) }
                    .testTag("setup_pill_$step"),
                contentAlignment = Alignment.Center,
            ) {
                if (done) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.success, modifier = Modifier.size(15.dp))
                        Text(step.toString(), color = colors.success, fontFamily = OutfitFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                } else {
                    Text(
                        step.toString(),
                        color = if (active) colors.accent else colors.textSecondary,
                        fontFamily = OutfitFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(complete: Boolean) {
    val colors = CarBeamThemeTokens.colors
    val color = if (complete) colors.success else colors.warning
    val container = if (complete) colors.successContainer else colors.warningContainer
    Row(
        Modifier
            .clip(CircleShape)
            .background(container)
            .border(1.dp, color.copy(alpha = 0.4f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (complete) {
            Icon(Icons.Rounded.Check, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(
            stringResource(if (complete) R.string.setup_step_done else R.string.setup_step_pending),
            color = color,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun FeatureTag(labelRes: Int, accent: Color) {
    Text(
        stringResource(labelRes),
        color = accent,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(accent.copy(alpha = 0.12f))
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

private fun stepIconRes(step: Int): Int = when (step) {
    1 -> R.drawable.ic_touch_app
    2 -> R.drawable.ic_tune
    3 -> R.drawable.ic_server
    4 -> R.drawable.ic_car
    else -> R.drawable.ic_customize
}

private fun stepTitleRes(step: Int): Int = when (step) {
    1 -> R.string.setup_perm_title
    2 -> R.string.setup_dev_title
    3 -> R.string.setup_server_title
    4 -> R.string.setup_car_title
    else -> R.string.setup_step5_title
}

private fun stepBodyRes(step: Int): Int = when (step) {
    1 -> R.string.setup_perm_body
    2 -> R.string.setup_dev_body
    3 -> R.string.setup_server_body
    4 -> R.string.setup_car_body
    else -> R.string.setup_step5_body
}
