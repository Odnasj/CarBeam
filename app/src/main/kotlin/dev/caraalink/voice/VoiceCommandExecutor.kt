package dev.caraalink.voice

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.view.KeyEvent
import dev.caraalink.R
import dev.caraalink.aa.NightMode
import dev.caraalink.audio.AudioOutputTarget
import dev.caraalink.audio.CarAudioRouter
import dev.caraalink.cockpit.CarNavigationHelper
import dev.caraalink.cockpit.NavShortcutKind
import dev.caraalink.diagnostics.BugReportCategory
import dev.caraalink.diagnostics.BugReportDiagnosticsCollector
import dev.caraalink.diagnostics.BugReportRepository
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.service.UsbLinkForegroundService
import dev.caraalink.settings.AppSettings
import dev.caraalink.settings.CockpitAppearancePrefs
import dev.caraalink.settings.CockpitDayNightOverride
import dev.caraalink.video.CarDisplay
import dev.caraalink.video.CarMediaBridge
import dev.caraalink.video.WebMediaCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class VoiceExecutionCallbacks(
    val onOpenMultimedia: () -> Unit = {},
    val onOpenDiagnosticReport: () -> Unit = {},
    val onToggleDimScreen: () -> Unit = {},
)

data class VoiceExecutionResult(
    val actionType: VoiceActionType,
    val feedbackMessage: String,
    val succeeded: Boolean = true,
)

/**
 * Executes matched hands-free [MatchedVoiceCommand] actions across theme switching,
 * multimedia navigation, diagnostic snapshot capture, media playback, and navigation.
 */
object VoiceCommandExecutor {

    private val executorScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun resolveDarkToggleTarget(
        currentMode: AppSettings.DayNightMode,
        systemInDarkMode: Boolean,
        carNightMode: Boolean?,
    ): AppSettings.DayNightMode {
        val currentlyDark = when (currentMode) {
            AppSettings.DayNightMode.NIGHT -> true
            AppSettings.DayNightMode.DAY -> false
            AppSettings.DayNightMode.AUTO -> systemInDarkMode || (carNightMode == true)
        }
        return if (currentlyDark) AppSettings.DayNightMode.DAY else AppSettings.DayNightMode.NIGHT
    }

    fun execute(
        context: Context,
        command: MatchedVoiceCommand,
        callbacks: VoiceExecutionCallbacks,
    ): VoiceExecutionResult {
        val appCtx = context.applicationContext
        DiagnosticLogger(appCtx, "voice").log(
            "Executing voice command action=${command.actionType} target=${command.target} custom=${command.isCustom}",
        )
        return when (command.actionType) {
            VoiceActionType.TOGGLE_DARK_MODE -> {
                val systemDark = (appCtx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
                val carNight = NightMode.current(appCtx)
                val nextMode = resolveDarkToggleTarget(
                    currentMode = AppSettings.dayNightMode(appCtx),
                    systemInDarkMode = systemDark,
                    carNightMode = carNight,
                )
                applyDayNightMode(appCtx, nextMode)
                val msgRes = if (nextMode == AppSettings.DayNightMode.NIGHT) {
                    R.string.voice_fb_night
                } else {
                    R.string.voice_fb_day
                }
                VoiceExecutionResult(command.actionType, appCtx.getString(msgRes))
            }

            VoiceActionType.NIGHT_MODE -> {
                applyDayNightMode(appCtx, AppSettings.DayNightMode.NIGHT)
                VoiceExecutionResult(command.actionType, appCtx.getString(R.string.voice_fb_night))
            }

            VoiceActionType.DAY_MODE -> {
                applyDayNightMode(appCtx, AppSettings.DayNightMode.DAY)
                VoiceExecutionResult(command.actionType, appCtx.getString(R.string.voice_fb_day))
            }

            VoiceActionType.OPEN_MULTIMEDIA -> {
                callbacks.onOpenMultimedia()
                VoiceExecutionResult(command.actionType, appCtx.getString(R.string.voice_fb_open_multimedia))
            }

            VoiceActionType.TRIGGER_DIAGNOSTIC_REPORT -> {
                triggerAndSaveDiagnosticReport(appCtx, command.matchedPhrase)
                callbacks.onOpenDiagnosticReport()
                VoiceExecutionResult(command.actionType, appCtx.getString(R.string.voice_fb_diagnostic_report))
            }

            VoiceActionType.NAVIGATE_HOME -> {
                val ok = if (command.target.isNotBlank()) {
                    CarNavigationHelper.navigateToQuery(appCtx, command.target)
                } else {
                    CarNavigationHelper.navigate(appCtx, NavShortcutKind.HOME)
                }
                val msg = if (ok) {
                    appCtx.getString(R.string.voice_fb_nav_home)
                } else {
                    appCtx.getString(R.string.nav_destination_missing)
                }
                VoiceExecutionResult(command.actionType, msg, succeeded = ok)
            }

            VoiceActionType.NAVIGATE_WORK -> {
                val ok = if (command.target.isNotBlank()) {
                    CarNavigationHelper.navigateToQuery(appCtx, command.target)
                } else {
                    CarNavigationHelper.navigate(appCtx, NavShortcutKind.WORK)
                }
                val msg = if (ok) {
                    appCtx.getString(R.string.voice_fb_nav_work)
                } else {
                    appCtx.getString(R.string.nav_destination_missing)
                }
                VoiceExecutionResult(command.actionType, msg, succeeded = ok)
            }

            VoiceActionType.OPEN_ANDROID_AUTO -> {
                val switched = CarMediaBridge.returnToAndroidAuto()
                val msg = if (switched) {
                    appCtx.getString(R.string.voice_fb_open_aa)
                } else {
                    appCtx.getString(R.string.streaming_no_session)
                }
                VoiceExecutionResult(command.actionType, msg, succeeded = switched)
            }

            VoiceActionType.OPEN_COCKPIT -> {
                if (AppSettings.pureAndroidAutoMode(appCtx)) {
                    VoiceExecutionResult(
                        command.actionType,
                        appCtx.getString(R.string.voice_fb_pure_aa_locked),
                        succeeded = false,
                    )
                } else {
                    val switched = CarMediaBridge.openCockpit()
                    val msg = if (switched) {
                        appCtx.getString(R.string.voice_fb_open_cockpit)
                    } else {
                        appCtx.getString(R.string.streaming_no_session)
                    }
                    VoiceExecutionResult(command.actionType, msg, succeeded = switched)
                }
            }

            VoiceActionType.OPEN_WEB_URL -> {
                val url = CarMediaBridge.normalizeHttpsUrl(command.target)
                val openedOnCar = url != null && CarMediaBridge.openWebMedia(url)
                if (openedOnCar) {
                    VoiceExecutionResult(command.actionType, appCtx.getString(R.string.voice_fb_open_web))
                } else if (url != null) {
                    // Fallback: navigate to multimedia hub if car display isn't attached yet.
                    callbacks.onOpenMultimedia()
                    runCatching {
                        appCtx.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                    VoiceExecutionResult(command.actionType, appCtx.getString(R.string.voice_fb_open_web))
                } else {
                    VoiceExecutionResult(command.actionType, appCtx.getString(R.string.streaming_shortcut_invalid_url), succeeded = false)
                }
            }

            VoiceActionType.OPEN_APP_PACKAGE -> {
                val pkg = command.target.trim()
                val launch = if (pkg.isNotEmpty()) appCtx.packageManager.getLaunchIntentForPackage(pkg) else null
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    appCtx.startActivity(launch)
                    VoiceExecutionResult(command.actionType, appCtx.getString(R.string.voice_fb_open_app))
                } else {
                    VoiceExecutionResult(command.actionType, appCtx.getString(R.string.streaming_not_installed), succeeded = false)
                }
            }

            VoiceActionType.MEDIA_PLAY_PAUSE -> {
                val media = CarMediaBridge.state.value
                if (media.hasCarDisplay && media.mode == CarDisplay.Mode.MEDIA_WEB) {
                    CarMediaBridge.sendWebCommand(WebMediaCommand.PLAY_PAUSE)
                } else {
                    CarAudioRouter.dispatchMediaKey(appCtx, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                }
                VoiceExecutionResult(command.actionType, appCtx.getString(R.string.voice_fb_play_pause))
            }

            VoiceActionType.MEDIA_NEXT -> {
                CarAudioRouter.dispatchMediaKey(appCtx, KeyEvent.KEYCODE_MEDIA_NEXT)
                VoiceExecutionResult(command.actionType, appCtx.getString(R.string.voice_fb_next))
            }

            VoiceActionType.MEDIA_PREV -> {
                CarAudioRouter.dispatchMediaKey(appCtx, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                VoiceExecutionResult(command.actionType, appCtx.getString(R.string.voice_fb_prev))
            }

            VoiceActionType.MEDIA_MUTE -> {
                val media = CarMediaBridge.state.value
                if (media.hasCarDisplay && media.mode == CarDisplay.Mode.MEDIA_WEB) {
                    CarMediaBridge.sendWebCommand(WebMediaCommand.TOGGLE_MUTE)
                } else {
                    val am = appCtx.getSystemService(AudioManager::class.java)
                    runCatching { am?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0) }
                }
                VoiceExecutionResult(command.actionType, appCtx.getString(R.string.voice_fb_mute))
            }

            VoiceActionType.TOGGLE_AUDIO_ROUTE -> {
                val next = CarAudioRouter.toggleQuickBluetoothRoute(appCtx)
                val msg = if (next == AppSettings.AaAudioRoute.DEVICE_ONLY) {
                    appCtx.getString(R.string.voice_fb_audio_phone)
                } else {
                    appCtx.getString(R.string.voice_fb_audio_bt)
                }
                VoiceExecutionResult(command.actionType, msg)
            }

            VoiceActionType.DIM_SCREEN -> {
                callbacks.onToggleDimScreen()
                VoiceExecutionResult(command.actionType, appCtx.getString(R.string.voice_fb_dim))
            }

            VoiceActionType.DISCONNECT_CAR -> {
                UsbLinkForegroundService.stopIfRunning(appCtx)
                VoiceExecutionResult(command.actionType, appCtx.getString(R.string.voice_fb_disconnect))
            }
        }
    }

    private fun applyDayNightMode(context: Context, mode: AppSettings.DayNightMode) {
        CockpitAppearancePrefs.save(
            context,
            CockpitAppearancePrefs.load(context).copy(
                dayNightOverride = CockpitDayNightOverride.fromLegacy(mode),
            ),
        )
        CarMediaBridge.notifyDisplayPrefsChanged()
    }

    private fun triggerAndSaveDiagnosticReport(context: Context, spokenPhrase: String) {
        executorScope.launch {
            val timestamp = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            val title = context.getString(R.string.voice_diag_report_title, timestamp)
            val audio = CarAudioRouter.state.value
            val btStatus = when {
                audio.activeTarget == AudioOutputTarget.BLUETOOTH_A2DP ||
                    audio.activeTarget == AudioOutputTarget.BLUETOOTH_BLE -> "BT active (${audio.bluetoothDeviceName ?: "car"})"
                audio.bluetoothConnected -> "BT paired (${audio.bluetoothDeviceName ?: "car"})"
                else -> "Phone speaker"
            }
            val desc = context.getString(R.string.voice_diag_report_desc, spokenPhrase, btStatus)
            val logExcerpt = withContext(Dispatchers.IO) {
                BugReportDiagnosticsCollector.readLogExcerpt(context)
            }
            val repo = BugReportRepository(
                context = context,
                logger = DiagnosticLogger(context, "bug-report"),
            )
            repo.submitReport(
                category = BugReportCategory.CONNECTION,
                title = title,
                description = desc,
                deviceModel = BugReportDiagnosticsCollector.buildDeviceModel(),
                androidVersion = BugReportDiagnosticsCollector.buildAndroidVersion(),
                appVersion = BugReportDiagnosticsCollector.buildAppVersion(),
                connectionSummary = BugReportDiagnosticsCollector.buildConnectionSummary(),
                logExcerpt = logExcerpt,
            )
        }
    }
}
