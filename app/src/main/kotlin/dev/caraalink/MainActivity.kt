package dev.caraalink

import android.Manifest
import android.content.Intent
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.caraalink.aa.AaSessionProbe
import dev.caraalink.aa.AaTlsReceiver
import dev.caraalink.aa.AaVersionProbe
import dev.caraalink.service.UsbLinkForegroundService
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.AboutScreen
import dev.caraalink.ui.AdvancedSettingsScreen
import dev.caraalink.ui.BugReportScreen
import dev.caraalink.ui.HelpScreen
import dev.caraalink.ui.HomeScreen
import dev.caraalink.ui.LanguageScreen
import dev.caraalink.ui.LocalVoiceUiBridge
import dev.caraalink.ui.MultimediaScreen
import dev.caraalink.ui.NearbyCarsScreen
import dev.caraalink.ui.QuickDiagnosticsScreen
import dev.caraalink.ui.SettingsScreen
import dev.caraalink.ui.SetupScreen
import dev.caraalink.ui.SupportDialog
import dev.caraalink.ui.TutorialScreen
import dev.caraalink.ui.VoiceSettingsDialog
import dev.caraalink.ui.VoiceStatusOverlay
import dev.caraalink.ui.VoiceUiBridge
import dev.caraalink.support.SupportAsk
import dev.caraalink.ui.isCarConnected
import dev.caraalink.ui.theme.CarBeamTheme
import dev.caraalink.ui.theme.rememberAppSurfaceMode
import dev.caraalink.ui.theme.rememberCarBeamDarkTheme
import dev.caraalink.voice.VoiceControlManager
import dev.caraalink.voice.VoiceExecutionCallbacks
import dev.caraalink.voice.VoiceSessionHost
import dev.caraalink.voice.VoiceUiState

enum class Screen { LANGUAGE, TUTORIAL, SETUP, HOME, MULTIMEDIA, SETTINGS, ADVANCED_SETTINGS, HELP, ABOUT, NEARBY, DIAGNOSTICS, BUG_REPORT }

/** The phone app: one Compose activity; also where Android sends the car's USB attach. */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "MainActivity"
    }

    private var supportBanner by mutableStateOf(false)
    private var supportPopup by mutableStateOf(false)
    // Set where the intent arrives (onCreate/onNewIntent), read in onResume: onStart runs before onNewIntent.
    private var carLaunchPending = false
    // Avoids firing a second ACTION_START_SESSION from onStart() right after maybeAutoStartOnAttach() already started the service.
    private var skipNextAutoUsbCheck = false
    private var usbMonitorRegistered = false
    private val usbMonitorReceiver = dev.caraalink.usb.UsbAttachReceiver()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dev.caraalink.service.AppShutdownController.registerActivity(this)
        if (savedInstanceState == null) {
            dev.caraalink.usb.UsbAccessoryHelper.clearUserStopped()
            dev.caraalink.usb.UsbAccessoryHelper.resetAutoPrompt()
            UsbLinkForegroundService.clearUserStoppedWireless()
        }
        val initialDark = when (AppSettings.dayNightMode(this)) {
            AppSettings.DayNightMode.NIGHT -> true
            AppSettings.DayNightMode.DAY -> false
            AppSettings.DayNightMode.AUTO -> (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
        enableEdgeToEdge(
            androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            if (initialDark) {
                androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            } else {
                androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
            },
        )
        Log.i(TAG, "onCreate: launch intent action=${intent?.action} extras=${intent?.extras}")
        dev.caraalink.diagnostics.CrashMarker.consumeLastCrash(this)?.let { summary ->
            Toast.makeText(this, "Restarted after a crash: $summary", Toast.LENGTH_LONG).show()
        }
        dev.caraalink.update.UpdateChecker.checkIfDue(this)
        maybeAutoStartOnAttach(intent, recreated = savedInstanceState != null)
        maybeStartAaTls(intent)
        handleBtAutoOpenTarget(intent)
        carLaunchPending = launchedByCar(intent)
        val firstScreen = when {
            !AppSettings.languageSelected(this) -> Screen.LANGUAGE
            !AppSettings.setupComplete(this) -> Screen.SETUP
            else -> Screen.HOME
        }
        setContent {
            val surfaceMode = rememberAppSurfaceMode()
            val isDarkTheme = rememberCarBeamDarkTheme(surfaceMode)
            CarBeamTheme(surfaceMode = surfaceMode) {
                var screen by rememberSaveable { mutableStateOf(firstScreen) }
                androidx.compose.runtime.LaunchedEffect(screen, isDarkTheme) {
                    val statusStyle = if (isDarkTheme || screen == Screen.HOME) {
                        androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        androidx.activity.SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT,
                        )
                    }
                    val navStyle = if (isDarkTheme) {
                        androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        androidx.activity.SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT,
                        )
                    }
                    enableEdgeToEdge(statusStyle, navStyle)
                }
                var fromSettings by rememberSaveable { mutableStateOf(false) }
                var nearbyFrom by rememberSaveable { mutableStateOf(Screen.HOME) }
                var multimediaFrom by rememberSaveable { mutableStateOf(Screen.HOME) }
                var tutorialReturnTo by rememberSaveable { mutableStateOf<Screen?>(null) }
                var diagnosticsReturnTo by rememberSaveable { mutableStateOf(Screen.HOME) }
                var bugReportReturnTo by rememberSaveable { mutableStateOf(Screen.HOME) }
                var voiceDimTrigger by rememberSaveable { mutableIntStateOf(0) }
                var showVoiceSettings by rememberSaveable { mutableStateOf(false) }

                val back = {
                    screen = when (screen) {
                        Screen.NEARBY -> nearbyFrom
                        Screen.MULTIMEDIA -> multimediaFrom
                        Screen.TUTORIAL -> tutorialReturnTo ?: Screen.HOME
                        Screen.DIAGNOSTICS -> diagnosticsReturnTo
                        Screen.BUG_REPORT -> bugReportReturnTo
                        Screen.ADVANCED_SETTINGS -> Screen.SETTINGS
                        Screen.HELP, Screen.ABOUT, Screen.LANGUAGE -> if (fromSettings) Screen.SETTINGS else Screen.HOME
                        else -> Screen.HOME
                    }
                    if (screen == Screen.HOME) fromSettings = false
                }
                val openNearby = { from: Screen -> nearbyFrom = from; screen = Screen.NEARBY }
                val openMultimedia = { from: Screen ->
                    if (from != Screen.MULTIMEDIA) multimediaFrom = from
                    screen = Screen.MULTIMEDIA
                }
                val openTutorial = { from: Screen -> tutorialReturnTo = from; screen = Screen.TUTORIAL }
                val openDiagnostics = { from: Screen -> diagnosticsReturnTo = from; screen = Screen.DIAGNOSTICS }
                val openBugReport = { from: Screen ->
                    if (from != Screen.BUG_REPORT) bugReportReturnTo = from
                    screen = Screen.BUG_REPORT
                }

                val currentCallbacks by rememberUpdatedState(
                    VoiceExecutionCallbacks(
                        onOpenMultimedia = { openMultimedia(screen) },
                        onOpenDiagnosticReport = { openBugReport(screen) },
                        onToggleDimScreen = {
                            screen = Screen.HOME
                            voiceDimTrigger++
                        },
                    ),
                )
                lateinit var voiceManager: VoiceControlManager
                val audioPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    if (granted) {
                        UsbLinkForegroundService.requestMicrophoneUpgradeIfRunning(this@MainActivity)
                        voiceManager.startListening(fromCarDisplay = false)
                    } else {
                        Toast.makeText(this@MainActivity, R.string.voice_permission_needed, Toast.LENGTH_LONG).show()
                    }
                }
                voiceManager = remember {
                    VoiceSessionHost.getOrCreate(applicationContext)
                }
                DisposableEffect(voiceManager) {
                    VoiceSessionHost.attachUi(
                        owner = this@MainActivity,
                        context = applicationContext,
                        callbacksProvider = { currentCallbacks },
                        onRequestMicPermission = {
                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                    )
                    onDispose {
                        VoiceSessionHost.detachUi(this@MainActivity)
                    }
                }
                val voiceState by VoiceSessionHost.state.collectAsStateWithLifecycle()
                val triggerVoice = {
                    VoiceSessionHost.triggerWithUi(this@MainActivity)
                }

                val onboardingTutorial = screen == Screen.TUTORIAL && tutorialReturnTo == null
                val isOnboardingScreen = screen == Screen.LANGUAGE && !fromSettings ||
                    screen == Screen.SETUP ||
                    onboardingTutorial

                BackHandler(
                    enabled = screen != Screen.HOME &&
                        screen != Screen.SETUP &&
                        !onboardingTutorial &&
                        !(screen == Screen.LANGUAGE && !fromSettings),
                ) { back() }

                val bridge = if (isOnboardingScreen) {
                    null
                } else {
                    VoiceUiBridge(
                        isListening = voiceState is VoiceUiState.Listening,
                        onTriggerVoice = triggerVoice,
                        onOpenVoiceSettings = { showVoiceSettings = true },
                    )
                }

                CompositionLocalProvider(LocalVoiceUiBridge provides bridge) {
                    Box(Modifier.fillMaxSize()) {
                        Crossfade(
                            targetState = screen,
                            animationSpec = tween(durationMillis = 180),
                            label = "app_screen_crossfade",
                        ) { currentScreen ->
                            when (currentScreen) {
                                Screen.LANGUAGE -> LanguageScreen(
                                    isOnboarding = !fromSettings,
                                    onBack = if (fromSettings) back else null,
                                    onContinue = {
                                        screen = when {
                                            fromSettings -> Screen.SETTINGS
                                            AppSettings.setupComplete(this@MainActivity) -> Screen.HOME
                                            else -> Screen.SETUP
                                        }
                                        if (screen != Screen.SETTINGS) fromSettings = false
                                    },
                                )
                                Screen.TUTORIAL -> TutorialScreen(
                                    isOnboarding = tutorialReturnTo == null,
                                    onDone = {
                                        screen = tutorialReturnTo ?: Screen.HOME
                                    },
                                    onOpenNearby = { openNearby(Screen.TUTORIAL) },
                                )
                                Screen.SETUP -> SetupScreen(
                                    onDone = { screen = Screen.HOME },
                                    onOpenNearby = { openNearby(Screen.SETUP) },
                                    isReviewMode = false,
                                )
                                Screen.HOME -> HomeScreen(
                                    onOpenSettings = { screen = Screen.SETTINGS },
                                    onOpenNearby = { openNearby(Screen.HOME) },
                                    showSupportBanner = supportBanner,
                                    onOpenSupport = { supportPopup = true },
                                    onOpenTutorial = { openTutorial(Screen.HOME) },
                                    onOpenDiagnostics = { openDiagnostics(Screen.HOME) },
                                    onOpenBugReport = { openBugReport(Screen.HOME) },
                                    onVoiceClick = triggerVoice,
                                    isVoiceListening = voiceState is VoiceUiState.Listening,
                                    voiceDimTrigger = voiceDimTrigger,
                                )
                                Screen.MULTIMEDIA -> MultimediaScreen(onBack = back)
                                Screen.SETTINGS -> SettingsScreen(
                                    onBack = back,
                                    onLanguage = { fromSettings = true; screen = Screen.LANGUAGE },
                                    onHelp = { fromSettings = true; screen = Screen.HELP },
                                    onAbout = { fromSettings = true; screen = Screen.ABOUT },
                                    onSupport = { supportPopup = true },
                                    onOpenTutorial = { openTutorial(Screen.SETTINGS) },
                                    onOpenDiagnostics = { openDiagnostics(Screen.SETTINGS) },
                                    onOpenBugReport = { openBugReport(Screen.SETTINGS) },
                                    onOpenAdvanced = { screen = Screen.ADVANCED_SETTINGS },
                                )
                                Screen.ADVANCED_SETTINGS -> AdvancedSettingsScreen(onBack = back)
                                Screen.HELP -> HelpScreen(
                                    onBack = back,
                                    onRunSetup = { fromSettings = false; screen = Screen.SETUP },
                                    onOpenTutorial = { openTutorial(Screen.HELP) },
                                )
                                Screen.ABOUT -> AboutScreen(onBack = back)
                                Screen.NEARBY -> NearbyCarsScreen(onBack = back, onConnecting = { screen = Screen.HOME })
                                Screen.DIAGNOSTICS -> QuickDiagnosticsScreen(
                                    onBack = back,
                                    onOpenBugReport = { openBugReport(Screen.DIAGNOSTICS) },
                                )
                                Screen.BUG_REPORT -> BugReportScreen(onBack = back)
                            }
                        }

                        if (!isOnboardingScreen) {
                            VoiceStatusOverlay(
                                state = voiceState,
                                onStopListening = { voiceManager.cancelListening() },
                                onOpenSettings = {
                                    voiceManager.cancelListening()
                                    showVoiceSettings = true
                                },
                                onDismiss = { voiceManager.dismissBanner() },
                                modifier = Modifier.align(Alignment.TopCenter),
                            )
                        }
                    }
                }

                if (showVoiceSettings) {
                    VoiceSettingsDialog(
                        onDismiss = { showVoiceSettings = false },
                        onTryVoice = triggerVoice,
                    )
                }

                if (supportPopup) SupportDialog(
                    onDismiss = { supportPopup = false },
                    onSupported = { markSupported() },
                )
            }
        }
    }

    /**
     * Debug-build-only headless entry point for the AA TLS receiver, so it can
     * be driven over adb rather than by tapping Developer Tools:
     *
     *   adb shell am start -n com.carbeam/dev.caraalink.MainActivity --es aa_tls start \
     *       [--es aa_mode dial|listen] [--es aa_role server|client|auto] \
     *       [--ei aa_port 5277] [--es aa_host 127.0.0.1]
     *
     *   adb shell am start -n com.carbeam/dev.caraalink.MainActivity --es aa_tls stop
     *
     * Refuses to do anything outside a debuggable build, so a release APK
     * can't be poked into opening a listener from the shell.
     */
    private fun maybeStartAaTls(intent: Intent?) {
        val probe = intent?.getStringExtra("aa_probe")
        if (probe != null) {
            if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
                when (probe) {
                    "stop" -> { AaVersionProbe.active?.stop(); AaSessionProbe.active?.stop() }
                    "session" -> if (AaSessionProbe.active == null) {
                        val cfg = AaSessionProbe.Config(
                            versionMajor = intent.getIntExtra("aa_vmajor", -1).takeIf { it >= 0 },
                            versionMinor = intent.getIntExtra("aa_vminor", -1).takeIf { it >= 0 },
                        )
                        AaSessionProbe(this, cfg).start()
                    }
                    else -> if (AaVersionProbe.active == null) AaVersionProbe(this).start()
                }
            }
            return
        }

        val op = intent?.getStringExtra("aa_tls") ?: return
        val debuggable = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!debuggable) {
            Log.w(TAG, "aa_tls='$op' ignored: not a debuggable build")
            return
        }

        if (op == "stop") {
            Log.i(TAG, "aa_tls: stopping receiver")
            AaTlsReceiver.active?.stop()
            Toast.makeText(this, "AA TLS receiver stopped", Toast.LENGTH_SHORT).show()
            return
        }

        if (AaTlsReceiver.active != null) {
            Log.w(TAG, "aa_tls: receiver already running, ignoring '$op'")
            Toast.makeText(this, "AA TLS receiver already running", Toast.LENGTH_SHORT).show()
            return
        }

        val mode = when (intent.getStringExtra("aa_mode")?.lowercase()) {
            "listen" -> AaTlsReceiver.Mode.LISTEN
            else -> AaTlsReceiver.Mode.DIAL
        }
        val role = when (intent.getStringExtra("aa_role")?.lowercase()) {
            "server" -> AaTlsReceiver.TlsRole.SERVER
            "client" -> AaTlsReceiver.TlsRole.CLIENT
            else -> AaTlsReceiver.TlsRole.AUTO
        }
        val config = AaTlsReceiver.Config(
            mode = mode,
            host = intent.getStringExtra("aa_host") ?: "127.0.0.1",
            port = intent.getIntExtra("aa_port", 5277),
            tlsRole = role,
        )
        Log.i(TAG, "aa_tls: starting receiver $config")
        AaTlsReceiver(this, config).start()
        Toast.makeText(this, "AA TLS receiver: ${mode.name}/${role.name}", Toast.LENGTH_SHORT).show()
    }

    private fun maybeAutoStartOnAttach(intent: Intent?, recreated: Boolean = false) {
        if (intent?.action != UsbManager.ACTION_USB_ACCESSORY_ATTACHED) return
        val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (dev.caraalink.ui.isRepeatedAttach(recreated || fromRecents, dev.caraalink.connection.ConnectionStateHolder.snapshot)) return
        val accessory = androidx.core.content.IntentCompat.getParcelableExtra(
            intent,
            UsbManager.EXTRA_ACCESSORY,
            UsbAccessory::class.java,
        ) ?: getSystemService(UsbManager::class.java)?.accessoryList?.firstOrNull() ?: return
        if (recreated || fromRecents) {
            if (dev.caraalink.usb.UsbAccessoryHelper.isUserStoppedForAccessory(accessory)) {
                Log.i(TAG, "maybeAutoStartOnAttach: ignoring attach on recreation after explicit user stop")
                return
            }
            val usbManager = getSystemService(UsbManager::class.java)
            val stillAttached = runCatching {
                usbManager?.accessoryList?.any {
                    dev.caraalink.usb.UsbAccessoryHelper.sameAccessory(it, accessory)
                } == true
            }.getOrDefault(false)
            if (!stillAttached) {
                Log.i(TAG, "maybeAutoStartOnAttach: ignoring stale attach intent (recreated=$recreated fromRecents=$fromRecents)")
                return
            }
        }
        Log.i(TAG, "maybeAutoStartOnAttach: launched via attach intent, starting car session")
        dev.caraalink.usb.UsbAccessoryHelper.clearUserStopped()
        dev.caraalink.usb.UsbAccessoryHelper.resetAutoPrompt()
        dev.caraalink.usb.UsbAccessoryHelper.notifyPortChanged()
        if (dev.caraalink.usb.UsbAccessoryHelper.startUsbSession(this, accessory, forceRestart = false)) {
            skipNextAutoUsbCheck = true
        }
    }

    // When the app is already running, picking it in the USB chooser delivers
    // the attach intent here instead of onCreate.
    override fun onResume() {
        super.onResume()
        val justSkipped = skipNextAutoUsbCheck
        skipNextAutoUsbCheck = false
        val pendingRetry = dev.caraalink.usb.UsbAccessoryHelper.consumePendingRetryOnResume()
        val snap = dev.caraalink.connection.ConnectionStateHolder.snapshot
        if (pendingRetry || (!justSkipped && dev.caraalink.ui.shouldAutoStartUsb(snap))) {
            val started = dev.caraalink.usb.UsbAccessoryHelper.startIfPermittedAccessoryPresent(this)
            if (!started && !snap.phase.isCarConnected()) {
                val usbPort = dev.caraalink.usb.UsbAccessoryHelper.inspectPort(this)
                if (usbPort.hasAccessory && !usbPort.hasPermissionForFirst) {
                    dev.caraalink.usb.UsbAccessoryHelper.autoRequestPermissionIfNeeded(this, usbPort.firstAccessory)
                }
            }
        }
        UsbLinkForegroundService.requestMicrophoneUpgradeIfRunning(this)
        UsbLinkForegroundService.requestLocationUpgradeIfRunning(this)
        val helped = AppSettings.supportHelped(this)
        val supported = AppSettings.supported(this)
        supportBanner = helped
        val byCar = carLaunchPending
        carLaunchPending = false
        val now = System.currentTimeMillis()
        if (!byCar && SupportAsk.isDue(helped, supported, AppSettings.supportPopupShownAt(this), now)) {
            supportPopup = true
            AppSettings.setSupportPopupShownAt(this, now)
        }
    }

    override fun onStart() {
        super.onStart()
        registerUsbMonitor()
        val justHandledAttach = skipNextAutoUsbCheck
        val snap = dev.caraalink.connection.ConnectionStateHolder.snapshot
        if (justHandledAttach) return
        if (dev.caraalink.ui.shouldAutoStartUsb(snap) &&
            dev.caraalink.usb.UsbAccessoryHelper.startIfPermittedAccessoryPresent(this)
        ) {
            skipNextAutoUsbCheck = true
            return
        }
        val usbPort = dev.caraalink.usb.UsbAccessoryHelper.inspectPort(this)
        if (usbPort.hasAccessory && !dev.caraalink.usb.UsbAccessoryHelper.isUserStoppedForAccessory(usbPort.firstAccessory)) {
            // A USB accessory is plugged in (likely waiting for permission); let onResume() prompt for USB
            // instead of hijacking the connection with a wireless search.
            return
        }
        // Opening the app connects to the remembered car; the cable and a running attempt both win.
        // Without Nearby devices the scan can only fail; Home's Connect without a cable asks for it instead.
        val canScan = checkSelfPermission(dev.caraalink.ui.NEARBY_PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (canScan &&
            dev.caraalink.ui.shouldAutoConnect(
                snapshot = snap,
                hasRememberedCar = AppSettings.wirelessCar(this) != null,
                userStoppedWireless = UsbLinkForegroundService.isUserStoppedWireless(),
            )
        ) {
            dev.caraalink.ui.startWireless(this)
        }
    }

    override fun onStop() {
        if (usbMonitorRegistered) {
            usbMonitorRegistered = false
            runCatching { unregisterReceiver(usbMonitorReceiver) }
        }
        super.onStop()
    }

    private fun registerUsbMonitor() {
        if (usbMonitorRegistered) return
        val filter = android.content.IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_ACCESSORY_ATTACHED)
            addAction(UsbManager.ACTION_USB_ACCESSORY_DETACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(dev.caraalink.usb.UsbAccessoryHelper.ACTION_USB_STATE)
        }
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(
                this,
                usbMonitorReceiver,
                filter,
                androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
            )
            usbMonitorRegistered = true
        }
    }

    override fun onDestroy() {
        dev.caraalink.service.AppShutdownController.unregisterActivity(this)
        super.onDestroy()
    }

    /** The car's USB attach opens the app right as the driver sets off; no pop-up then. */
    private fun launchedByCar(intent: Intent?): Boolean =
        intent?.action == UsbManager.ACTION_USB_ACCESSORY_ATTACHED &&
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0

    private fun markSupported() {
        AppSettings.setSupported(this)
        supportPopup = false
        Toast.makeText(this, R.string.support_thanks, Toast.LENGTH_LONG).show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        Log.i(TAG, "onNewIntent: action=${intent.action}")
        carLaunchPending = launchedByCar(intent)
        maybeAutoStartOnAttach(intent)
        maybeStartAaTls(intent)
        handleBtAutoOpenTarget(intent)
    }

    private fun handleBtAutoOpenTarget(intent: Intent?) {
        val raw = intent?.getStringExtra(dev.caraalink.bluetooth.BluetoothAutoConnectReceiver.EXTRA_BT_AUTO_OPEN_TARGET)
            ?: return
        val target = runCatching { AppSettings.AutoLaunchTarget.valueOf(raw) }.getOrNull() ?: return
        if (!dev.caraalink.video.CarMediaBridge.hasActiveCarDisplay()) return
        when (target) {
            AppSettings.AutoLaunchTarget.COCKPIT -> dev.caraalink.video.CarMediaBridge.openCockpit()
            AppSettings.AutoLaunchTarget.ANDROID_AUTO -> dev.caraalink.video.CarMediaBridge.returnToAndroidAuto()
            AppSettings.AutoLaunchTarget.PHONE_STAY -> Unit
        }
    }

}
