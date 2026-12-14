package dev.caraalink.link

import android.content.Context

import android.hardware.usb.UsbAccessory
import android.util.Log
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionStateHolder

import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.usb.UsbAccessoryConnection
import dev.caraalink.video.CarDisplay
import dev.caraalink.video.CarScreen
import dev.caraalink.video.CarVideoEncoder
import org.json.JSONObject
import java.util.ArrayDeque

/**
 * One connection to the head unit: ADB transport, PXC control, mirror
 * control/data, H.264 encoder and what's on the car screen.
 */
class CarSession(
    private val context: Context,
    private val accessory: UsbAccessory?,
    /** Wireless sessions hand the running Android Auto session to the next car link instead of closing it. */
    private val keepAndroidAuto: Boolean = false,
    /** Once a month, a fresh connection shows the support page before Android Auto. */
    private val showSupportPage: Boolean = false,
    private val onEnded: (String) -> Unit,
) : MirrorHost {

    private val logger = DiagnosticLogger(context, "car-session")
    private var transport: CarTransport? = null
    private var config: CaptureConfig? = null
    private var lastBitRate: Int = -1
    private var encoder: CarVideoEncoder? = null
    private var pxc: PxcChannel? = null
    private val features = CarFeatures(context)
    private val display = CarDisplay(
        context,
        onOpenAa = { openAndroidAuto() },
        onOpenCockpit = { openCockpit() },
        onScreenTransition = { scheduleTransitionKeyFrame() },
    )

    /** The driver left Android Auto on purpose; stay on Closed until they tap to reopen. */
    private fun closeAa() {
        cockpitAaWaiting = false
        aaWatchdog.removeCallbacksAndMessages(null)
        dev.caraalink.aa.AaSessionProbe.active?.stop()
        display.showStatus(CarScreen.CLOSED)
    }

    @Volatile private var released = false
    @Volatile private var userStopped = false
    private val starvationExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "CarSession-starvation").apply { isDaemon = true }
    }

    private val frameLock = Any()
    @Volatile private var dataStream: MirrorStream? = null
    private var codecConfig: ByteArray? = null
    private var configSent = false
    private val pullQueue = ArrayDeque<ByteArray>()
    private var framesSent = 0L
    private var framesEncoded = 0L
    private var frameRequests = 0L
    private var pendingRequests = 0
    private var waitingForKey = true
    private var lastKeyFrameRequestAt = 0L
    private val transitionRefreshRunnable = Runnable {
        if (!released) {
            encoder?.requestKeyFrame()
            display.redraw()
        }
    }

    private fun scheduleTransitionKeyFrame() {
        if (released) return
        encoder?.requestKeyFrame()
        display.redraw()
        main.removeCallbacks(transitionRefreshRunnable)
        main.postDelayed(transitionRefreshRunnable, TRANSITION_SETTLE_KEYFRAME_MS)
    }

    private fun requestKeyFrameThrottled() {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastKeyFrameRequestAt >= KEYFRAME_REQUEST_COOLDOWN_MS) {
            lastKeyFrameRequestAt = now
            encoder?.requestKeyFrame()
        }
    }

    fun start(): Boolean {
        val accessory = accessory ?: return false
        val conn = UsbAccessoryConnection.open(context, accessory) ?: run {
            logger.log("openAccessory() returned null")
            return false
        }
        logger.log("Opened accessory ${accessory.manufacturer}/${accessory.model}")
        ConnectionStateHolder.update {
            it.copy(phase = ConnectionPhase.ATTACHED, accessoryManufacturer = accessory.manufacturer,
                accessoryModel = accessory.model, lastError = null)
        }
        features.start()
        transport = if (QdTransport.matchesAccessory(accessory)) {
            QdTransport(conn, logger, this, ::onTransportClosed).also { it.start() }
        } else {
            AdbTransport(conn, logger, channels(), ::onTransportClosed).also { it.start() }
        }
        return true
    }

    /** The same channels over the car's Wi-Fi Direct TCP connections; the car shows up on its first CLIENT_INFO. */
    fun startWireless() {
        features.start()
        transport = SocketTransport(logger, channels(), ::onTransportClosed).also { it.start() }
    }

    private fun channels(): (String) -> AdbTransport.StreamHandler? {
        val pxc = PxcChannel(logger, { info -> onClientInfo(info) }, features::replyBody).also { this.pxc = it }
        val ctrl = MirrorControlChannel(logger, this, context)
        val data = MirrorDataChannel(logger, this)
        return { service ->
            when (service) {
                "tcp:10922" -> pxc
                "tcp:10921" -> ctrl
                "tcp:10920" -> data
                else -> null
            }
        }
    }

    private fun onTransportClosed(reason: String) {
        Log.i(TAG, "transport closed: $reason")
        release()
        if (userStopped || reason == REASON_USER_STOP) {
            ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.DISCONNECTED, lastError = null) }
        } else {
            ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.ERROR, lastError = reason) }
        }
        onEnded(reason)
    }

    fun stop() {
        userStopped = true
        val activeTransport = transport
        if (activeTransport != null) {
            activeTransport.stop(REASON_USER_STOP)
        } else {
            release()
            ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.DISCONNECTED, lastError = null) }
        }
    }

    private fun release() {
        released = true
        cockpitAaWaiting = false
        aaWatchdog.removeCallbacksAndMessages(null)
        watchdog.removeCallbacksAndMessages(null)
        main.removeCallbacks(transitionRefreshRunnable)
        runCatching { starvationExecutor.shutdownNow() }
        pollThread?.interrupt()
        pollThread = null
        AndroidAutoServer.cancelNeedsTap(context)
        dev.caraalink.aa.AaReconnectBus.onVideoSettingsChanged = null
        // Closing an Android Auto connection mid-handshake wedges its server ("Already connected" later).
        if (!keepAndroidAuto) dev.caraalink.aa.AaSessionProbe.active?.stop()
        aaDecoder?.stop()
        aaDecoder = null
        main.post { features.stop() }
        dev.caraalink.video.CarMediaBridge.unbind()
        encoder?.release()
        encoder = null
        display.release()
        synchronized(frameLock) { dataStream = null; pullQueue.clear() }
    }

    private fun onClientInfo(info: JSONObject) {
        val huName = info.optString("HUName").trim().ifBlank { null }
        val brand = info.optString("carBrand").trim().ifBlank { null }
        val model = info.optString("carModel").trim().ifBlank { null }
        val btName = info.optString("btName").trim().ifBlank { null }
        logger.log("Head unit: $huName brand=$brand model=$model screenType=${info.optInt("screenType")} " +
            "mirror=${info.optBoolean("supportScreenMirroring")} touch=${info.optBoolean("supportScreenTouch")}")
        onCarInfo(brand, model, huName, btName)
    }

    override fun onCarInfo(brand: String?, model: String?, headUnitName: String?, btName: String?) {
        ConnectionStateHolder.update { current ->
            val attached = if (current.phase == ConnectionPhase.DISCONNECTED || current.phase == ConnectionPhase.ERROR) ConnectionPhase.ATTACHED else current.phase
            val detected = dev.caraalink.car.CarDetector.detect(
                carBrand = brand ?: current.carName,
                carModel = model ?: current.carModel,
                headUnitName = headUnitName ?: current.headUnitName,
                btName = btName ?: current.btName,
                wirelessName = current.target?.name,
                accessoryManufacturer = current.accessoryManufacturer,
                accessoryModel = current.accessoryModel,
            )
            current.copy(
                carName = detected.displayName ?: brand ?: current.carName,
                carModel = model ?: current.carModel,
                headUnitName = headUnitName ?: current.headUnitName,
                btName = btName ?: current.btName,
                phase = attached,
                lastError = null,
            )
        }
    }

    // --- car home screen actions ---

    private var aaDecoder: dev.caraalink.aa.AaVideoDecoder? = null

    /**
     * Starts the real AA receiver (dev.caraalink.aa.AaSessionProbe -- the
     * old AaTlsReceiver above this comment used to be wired here, but it's
     * a dead end that never got past a raw TLS handshake; superseded) and
     * shows its decoded video + live touch on the car's own screen, at
     * whatever resolution Settings > Video actually negotiates. Audio plays
     * on the *phone's* speaker -- CarbitLink's own wire protocol doesn't
     * carry audio to the car at all yet (not implemented anywhere, mirroring
     * included), so that's a separate, later piece of work.
     */
    // `active` is null between an old probe stopping and the new one starting on the thread
    // below, so two calls could race through; this flag closes that gap.
    @Volatile private var openingAa = false
    @Volatile private var cockpitAaWaiting = false

    private fun openWebMedia(url: String) {
        if (released) return
        logger.log("openWebMedia: projecting $url on car display")
        cockpitAaWaiting = false
        aaWatchdog.removeCallbacks(aaWatchdogTick)
        pollThread?.interrupt()
        pollThread = null
        display.showWebMedia(
            url = url,
            onReturnAa = { returnFromWebMedia() },
            onOpenCockpit = { openCockpit() },
        )
    }

    private fun openCockpit(selectAaTab: Boolean = false) {
        if (released) return
        if (!dev.caraalink.settings.AppSettings.isCockpitLauncherAllowed(
                dev.caraalink.settings.AppSettings.pureAndroidAutoMode(context),
            )
        ) {
            logger.log("openCockpit blocked: 100% Android Auto mode active -- opening fullscreen AA")
            openAndroidAuto(preferEmbedded = false)
            return
        }
        logger.log("openCockpit: showing car cockpit presentation (selectAaTab=$selectAaTab)")
        aaWatchdog.removeCallbacks(aaWatchdogTick)
        pollThread?.interrupt()
        pollThread = null
        val activeProbe = dev.caraalink.aa.AaSessionProbe.active
        val binding = if (activeProbe != null) buildAaBinding(activeProbe) else null
        if (activeProbe != null) {
            aaWatchdog.postDelayed(aaWatchdogTick, AA_WATCHDOG_CHECK_MS)
        }
        display.showCockpit(
            onOpenAa = { openAndroidAuto(preferEmbedded = true) },
            onOpenWeb = { url -> openWebMedia(url) },
            onExpandAaFullscreen = {
                if (dev.caraalink.aa.AaSessionProbe.active != null) {
                    showAaSurface(embedded = false)
                } else {
                    openAndroidAuto(preferEmbedded = false)
                }
            },
            selectAaTab = selectAaTab,
            embeddedAa = binding,
        )
    }

    private fun returnFromWebMedia() {
        if (released) return
        logger.log("returnFromWebMedia: returning to Android Auto")
        openAndroidAuto(preferEmbedded = false)
    }

    private fun openAndroidAuto(preferEmbedded: Boolean = false, selectEmbeddedTab: Boolean = true) {
        if (released) return
        val pureAa = dev.caraalink.settings.AppSettings.pureAndroidAutoMode(context)
        val embed = !pureAa && (preferEmbedded || display.mode == CarDisplay.Mode.COCKPIT)
        val existing = dev.caraalink.aa.AaSessionProbe.active
        if (existing != null) {
            cockpitAaWaiting = false
            showAaSurface(embedded = embed, selectEmbeddedTab = selectEmbeddedTab)
            return
        }
        synchronized(this) {
            if (openingAa) {
                logger.log("openAndroidAuto: already opening -- ignoring concurrent call")
                return
            }
            openingAa = true
        }
        cockpitAaWaiting = false
        if (embed && display.mode == CarDisplay.Mode.COCKPIT) {
            display.showCockpitAaStatus(
                title = context.getString(dev.caraalink.R.string.car_starting),
                body = context.getString(dev.caraalink.R.string.cockpit_aa_standby_hint),
                buttonLabel = context.getString(dev.caraalink.R.string.cockpit_aa_retry),
                selectTab = selectEmbeddedTab,
            )
        } else {
            display.showStatus(CarScreen.STARTING)
        }
        logger.log("openAndroidAuto: checking 127.0.0.1:5277 before starting (embed=$embed)")
        Thread({
            try {
                if (!AndroidAutoServer.isRunning()) {
                    logger.log("openAndroidAuto: server not listening -- waiting for the driver to start it")
                    openingAa = false
                    main.post {
                        if (released) return@post
                        if (embed && display.mode == CarDisplay.Mode.COCKPIT) {
                            cockpitAaWaiting = true
                            display.showCockpitAaStatus(
                                title = context.getString(dev.caraalink.R.string.car_waiting_title),
                                body = context.getString(dev.caraalink.R.string.cockpit_aa_waiting_hint),
                                buttonLabel = context.getString(dev.caraalink.R.string.cockpit_aa_retry),
                                selectTab = selectEmbeddedTab,
                            )
                        } else {
                            display.showStatus(CarScreen.WAITING)
                        }
                        AndroidAutoServer.notifyNeedsTap(context)
                        startServerPoll(SERVER_POLL_MS)
                    }
                    return@Thread
                }
                // Gearhead tears down the previous session for ~2s after an exit; don't race it.
                Thread.sleep(2000)
                if (!mayAutoOpenAa(released, display.screen)) {
                    logger.log("openAndroidAuto: unplugged or closed while starting -- not opening")
                    return@Thread
                }
                logger.log("openAndroidAuto: starting AA session probe")
                val probe = dev.caraalink.aa.AaSessionProbe(context)
                probe.onEstablished = { AndroidAutoServer.cancelNeedsTap(context) }
                probe.onGaveUp = { main.post { onAaNotResponding() } }
                probe.start()
                main.post {
                    if (!released) {
                        showAaSurface(
                            embedded = embed || display.mode == CarDisplay.Mode.COCKPIT,
                            selectEmbeddedTab = selectEmbeddedTab,
                        )
                    }
                }
            } catch (_: InterruptedException) {
                logger.log("openAndroidAuto: check interrupted")
            } catch (t: Throwable) {
                logger.log("openAndroidAuto failed: ${t.javaClass.simpleName}: ${t.message}")
            } finally {
                openingAa = false
            }
        }, "AA-server-check").apply { isDaemon = true }.start()
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var pollThread: Thread? = null

    private fun onAaNotResponding() {
        if (!mayAutoOpenAa(released, display.screen)) return
        logger.log("AA handshake retries used up -- server not responding")
        if (display.mode == CarDisplay.Mode.COCKPIT) {
            cockpitAaWaiting = true
            display.showCockpitAaStatus(
                title = context.getString(dev.caraalink.R.string.car_not_responding_title),
                body = context.getString(dev.caraalink.R.string.cockpit_aa_waiting_hint),
                buttonLabel = context.getString(dev.caraalink.R.string.cockpit_aa_retry),
                selectTab = display.isCockpitAaVisible,
            )
        } else {
            display.showStatus(CarScreen.NOT_RESPONDING)
        }
        AndroidAutoServer.notifyNeedsTap(context, notResponding = true)
        startServerPoll(NOT_RESPONDING_RETRY_MS)
    }

    /** While the car waits on the server, check it off the main thread and reopen Android Auto once it's up. */
    private fun startServerPoll(intervalMs: Long) {
        if (released || pollThread?.isAlive == true) return
        pollThread = Thread({
            try {
                while (true) {
                    Thread.sleep(intervalMs)
                    val screen = display.screen
                    val statusWaiting = display.mode == CarDisplay.Mode.STATUS &&
                        (screen == CarScreen.WAITING || screen == CarScreen.NOT_RESPONDING)
                    val cockpitWaiting = display.mode == CarDisplay.Mode.COCKPIT &&
                        cockpitAaWaiting &&
                        !display.isCockpitAaBound
                    if (!statusWaiting && !cockpitWaiting) return@Thread
                    val running = AndroidAutoServer.isRunning()
                    if (statusWaiting && AndroidAutoServer.shouldAutoOpen(screen, running)) {
                        main.post {
                            if (!released && display.mode == CarDisplay.Mode.STATUS &&
                                AndroidAutoServer.shouldAutoOpen(display.screen, true)
                            ) openAndroidAuto()
                        }
                        return@Thread
                    }
                    if (cockpitWaiting && running) {
                        main.post {
                            if (!released && display.mode == CarDisplay.Mode.COCKPIT &&
                                cockpitAaWaiting &&
                                !display.isCockpitAaBound &&
                                display.isCockpitAaVisible
                            ) {
                                openAndroidAuto(preferEmbedded = true, selectEmbeddedTab = true)
                            }
                        }
                        if (display.isCockpitAaVisible) return@Thread
                    }
                }
            } catch (_: InterruptedException) {
            }
        }, "AA-server-poll").also { it.isDaemon = true; it.start() }
    }

    /**
     * Auto-recovery for a frozen (not disconnected) AA session: the TCP
     * socket can stay open with no data ever arriving again (head unit
     * reboot on the AA side, a wedged gearhead service, etc.) without
     * throwing anything AaSessionProbe's own reconnect logic would catch --
     * that logic only fires on an actual socket/TLS error. This pings a
     * session whose video went quiet and, if [aaStalled] says it's dead while
     * the car is actually showing the AA screen, tears down and restarts the
     * whole session instead of leaving a dead picture up indefinitely.
     */
    private val aaWatchdog = android.os.Handler(android.os.Looper.getMainLooper())
    // Confirmed from a real log: when gearhead's own head-unit-server is
    // wedged/recovering, a fixed 10s stall timeout fires faster than it can
    // actually come back -- every restarted probe's FIRST attempt alone (TLS
    // handshake against an unresponsive peer) was eating most of that 10s,
    // so the watchdog kept killing and replacing the probe (always logging
    // "attempt 1/8", never getting to attempt 2) every ~10-15s for 42
    // straight seconds before one attempt happened to land. That's a worse,
    // self-inflicted version of "have to restart head unit server" -- back
    // off the stall threshold on each consecutive watchdog-triggered restart
    // instead of hammering it at the same fixed interval forever.
    private var watchdogRestartStreak = 0
    private var helpedMarked = false
    private var inactiveSince = 0L
    private var statsAt = Triple(0L, 0L, 0L)

    /** One line per watchdog tick so a drive log shows the rate at every stage. */
    private fun logStats() {
        val (req, sent, enc) = statsAt
        logger.log("stats 5s: requests=${frameRequests - req} sent=${framesSent - sent} encoded=${framesEncoded - enc} " +
            "queued=${pullQueue.size} pending=$pendingRequests | ${dev.caraalink.diagnostics.PerfStats.summary()}")
        statsAt = Triple(frameRequests, framesSent, framesEncoded)
    }

    private val aaWatchdogTick = object : Runnable {
        override fun run() {
            logStats()
            val probe = dev.caraalink.aa.AaSessionProbe.active
            val aaActiveOnDisplay = display.mode == CarDisplay.Mode.AA || display.isCockpitAaBound
            if (!helpedMarked && aaActiveOnDisplay && probe?.hasReceivedVideo == true) {
                helpedMarked = true
                dev.caraalink.settings.AppSettings.setSupportHelped(context)
            }
            if (aaActiveOnDisplay) {
                if (probe == null) {
                    logger.log("AA watchdog: session ended on its own")
                    watchdogRestartStreak = 0
                    if (display.mode == CarDisplay.Mode.COCKPIT) {
                        display.clearCockpitAaStream()
                    } else {
                        display.showStatus(CarScreen.CLOSED)
                    }
                } else {
                    val staleMs = System.currentTimeMillis() - probe.lastVideoFrameAt
                    if (probe.isConnectionActive) inactiveSince = 0L
                    if (probe.hasReceivedVideo && !probe.isConnectionActive) {
                        val now = System.currentTimeMillis()
                        if (inactiveSince == 0L) inactiveSince = now
                        if (lostServer(connectionActive = false, inactiveForMs = now - inactiveSince)) {
                            logger.log("AA watchdog: no connection for ${now - inactiveSince}ms -- server lost")
                            inactiveSince = 0L
                            probe.stop()
                            if (mayAutoOpenAa(released, display.screen)) {
                                openAndroidAuto(
                                    preferEmbedded = display.mode == CarDisplay.Mode.COCKPIT,
                                    selectEmbeddedTab = display.isCockpitAaVisible,
                                )
                            }
                            return
                        }
                        aaWatchdog.postDelayed(this, AA_WATCHDOG_CHECK_MS)
                        return
                    }
                    if (!probe.hasReceivedVideo) {
                        val startupMs = staleMs
                        if (startupMs > AA_WATCHDOG_STARTUP_MS) {
                            logger.log("AA watchdog: no video after ${startupMs}ms startup grace -- not responding")
                            dev.caraalink.diagnostics.PerfStats.aaReconnects++
                            probe.stop()
                            onAaNotResponding()
                            return
                        }
                        aaWatchdog.postDelayed(this, AA_WATCHDOG_CHECK_MS)
                        return
                    }
                    val stallThreshold = (AA_WATCHDOG_STALL_MS * (1 shl watchdogRestartStreak.coerceAtMost(3)))
                        .coerceAtMost(AA_WATCHDOG_STALL_MAX_MS)
                    val silentMs = System.currentTimeMillis() - probe.lastMessageAt
                    if (staleMs >= AA_WATCHDOG_CHECK_MS) probe.ping()
                    if (aaStalled(silentMs, staleMs, stallThreshold)) {
                        logger.log("AA watchdog: no video frame in ${staleMs}ms, silent for ${silentMs}ms (threshold ${stallThreshold}ms, " +
                            "streak $watchdogRestartStreak) -- restarting session")
                        dev.caraalink.diagnostics.PerfStats.aaReconnects++
                        watchdogRestartStreak++
                        probe.stop()
                        if (mayAutoOpenAa(released, display.screen)) {
                            openAndroidAuto(
                                preferEmbedded = display.mode == CarDisplay.Mode.COCKPIT,
                                selectEmbeddedTab = display.isCockpitAaVisible,
                            )
                        }
                    } else if (staleMs < AA_WATCHDOG_CHECK_MS) {
                        watchdogRestartStreak = 0
                    }
                }
            }
            aaWatchdog.postDelayed(this, AA_WATCHDOG_CHECK_MS)
        }
    }

    private fun buildAaBinding(myProbe: dev.caraalink.aa.AaSessionProbe?): CarDisplay.AaVideoBinding {
        val config = dev.caraalink.aa.AaServiceDiscovery.configFromSettings(context)
        var attachedDecoder: dev.caraalink.aa.AaVideoDecoder? = null
        var attachedSink: ((Long, ByteArray) -> Unit)? = null
        return CarDisplay.AaVideoBinding(
            videoWidth = config.resolution.width,
            videoHeight = config.resolution.height,
            widthMargin = config.widthMargin,
            heightMargin = config.heightMargin,
            hasReceivedFrames = myProbe?.hasReceivedVideo == true,
            onSurface = { surface ->
                if (surface != null) {
                    // Always tear down any prior decoder on this binding or session before
                    // configuring a fresh MediaCodec onto the Surface so two decoders never
                    // contend for the same BufferQueue.
                    myProbe?.detachVideoSink(attachedSink)
                    attachedSink = null
                    val previousAa = aaDecoder
                    if (previousAa !== attachedDecoder) {
                        previousAa?.stop()
                    }
                    attachedDecoder?.stop()
                    attachedDecoder = null
                    aaDecoder = null

                    val dec = dev.caraalink.aa.AaVideoDecoder(config.resolution.width, config.resolution.height)
                    val started = runCatching { dec.start(surface) }
                    if (started.isFailure) {
                        logger.log("AA video decoder start failed: ${started.exceptionOrNull()}")
                        dec.stop()
                        return@AaVideoBinding
                    }
                    attachedDecoder = dec
                    aaDecoder = dec
                    val sink: (Long, ByteArray) -> Unit = { ts, nal -> dec.feed(ts, nal) }
                    attachedSink = sink
                    myProbe?.attachVideoSink(sink)
                    scheduleTransitionKeyFrame()
                } else {
                    myProbe?.detachVideoSink(attachedSink)
                    attachedSink = null
                    if (aaDecoder === attachedDecoder) {
                        aaDecoder?.stop()
                        aaDecoder = null
                    } else {
                        attachedDecoder?.stop()
                    }
                    attachedDecoder = null
                    if (display.mode != CarDisplay.Mode.AA &&
                        !display.isCockpitAaBound &&
                        dev.caraalink.aa.AaSessionProbe.active === myProbe
                    ) {
                        myProbe?.stop()
                    }
                }
            },
            onTouch = { pointers, actionIndex, action ->
                dev.caraalink.aa.AaSessionProbe.active?.sendTouch(pointers, actionIndex, action)
            },
        )
    }

    private fun showAaSurface(embedded: Boolean = false, selectEmbeddedTab: Boolean = true) {
        cockpitAaWaiting = false
        aaWatchdog.removeCallbacks(aaWatchdogTick)
        aaWatchdog.postDelayed(aaWatchdogTick, AA_WATCHDOG_CHECK_MS)
        dev.caraalink.aa.AaReconnectBus.onVideoSettingsChanged = {
            if (display.mode == CarDisplay.Mode.MEDIA_WEB || (display.mode == CarDisplay.Mode.COCKPIT && !display.isCockpitAaBound)) {
                logger.log("AA video settings changed while ${display.mode} active -- keeping current display")
            } else {
                logger.log("AA video settings changed -- reconnecting session")
                val stayEmbedded = display.mode == CarDisplay.Mode.COCKPIT
                val wasVisible = display.isCockpitAaVisible
                aaWatchdog.removeCallbacks(aaWatchdogTick)
                dev.caraalink.aa.AaSessionProbe.active?.stop()
                aaWatchdog.postDelayed({
                    if (mayAutoOpenAa(released, display.screen) &&
                        display.mode != CarDisplay.Mode.MEDIA_WEB &&
                        (display.mode == CarDisplay.Mode.AA || display.isCockpitAaBound)
                    ) {
                        openAndroidAuto(preferEmbedded = stayEmbedded, selectEmbeddedTab = wasVisible)
                    }
                }, 1500)
            }
        }
        val config = dev.caraalink.aa.AaServiceDiscovery.configFromSettings(context)
        val fillMode = dev.caraalink.settings.AppSettings.aaFillMode(context)
        logger.log(
            "AA config: resolution=${config.resolution.width}x${config.resolution.height} " +
                "fps=${config.frameRate} density=${config.density} " +
                "widthMargin=${config.widthMargin} heightMargin=${config.heightMargin} " +
                "autoCrop=${dev.caraalink.settings.AppSettings.aaAutoCrop(context)} fillMode=$fillMode " +
                "carScreen=${CarScreenInfo.width}x${CarScreenInfo.height} embedded=$embedded",
        )
        val myProbe = dev.caraalink.aa.AaSessionProbe.active
        val binding = buildAaBinding(myProbe)
        val pureAa = dev.caraalink.settings.AppSettings.pureAndroidAutoMode(context)
        if (embedded && !pureAa) {
            if (display.mode == CarDisplay.Mode.COCKPIT) {
                display.bindCockpitAaStream(binding, selectTab = selectEmbeddedTab)
            } else {
                openCockpit(selectAaTab = true)
            }
        } else {
            display.showAa(
                videoWidth = binding.videoWidth,
                videoHeight = binding.videoHeight,
                widthMargin = binding.widthMargin,
                heightMargin = binding.heightMargin,
                hasReceivedFrames = binding.hasReceivedFrames,
                onSurface = binding.onSurface,
                onTouch = binding.onTouch,
                onReturnCockpit = if (pureAa) null else { { openCockpit(selectAaTab = true) } },
            )
        }
    }

    // --- MirrorHost ---

    override fun onCaptureConfig(config: CaptureConfig) {
        if (config.encodeWidth <= 0 || config.encodeHeight <= 0) {
            logger.log("ignoring invalid capture size ${config.encodeWidth}x${config.encodeHeight}")
            return
        }
        val previous = this.config
        this.config = config
        CarScreenInfo.update(config.width, config.height)
        val fps = if (config.wantFps > 0) config.wantFps else 30
        val bitRate = normalizeMirrorBitRate(
            configBitRate = config.bitRate,
            fallbackKbps = dev.caraalink.settings.AppSettings.videoBitrateKbps(context),
        )
        // The dongle re-sends this CONFIG_CAPTURE control message on its own
        // periodically -- not just on an actual resolution/orientation change
        // -- confirmed from a real log: it showed up twice (~9s apart) during
        // a single unbroken AA session with nothing touched on either end.
        // Tearing down and reallocating the encoder/display on every one of
        // those stomped the surface AA's own video was actively streaming
        // into (BufferQueue abandoned, frames dropped), which is the visible
        // glitch/artifacting the owner reported -- and happened right before
        // that AA session died outright. Skip the rebuild when nothing the
        // encoder actually cares about changed.
        if (encoder != null && previous == config && bitRate == lastBitRate) {
            logger.log("CONFIG_CAPTURE repeated with no change -- not rebuilding encoder")
            return
        }
        lastBitRate = bitRate
        encoder?.release()
        encoder = null
        val enc = CarVideoEncoder(config.encodeWidth, config.encodeHeight, fps, bitRate, ::onEncodedFrame, logger::log)
        try {
            enc.start()
        } catch (e: Exception) {
            logger.log("encoder start failed: $e")
            runCatching { enc.release() }
            return
        }
        synchronized(frameLock) {
            codecConfig = null
            configSent = false
            pullQueue.clear()
        }
        encoder = enc
        display.attach(enc.inputSurface, config.encodeWidth, config.encodeHeight)
        dev.caraalink.video.CarMediaBridge.bind(
            onOpenWeb = { url -> openWebMedia(url) },
            onReturnAa = { returnFromWebMedia() },
            onOpenCockpit = { openCockpit() },
            onDisplayPrefsChanged = {
                val pureNow = dev.caraalink.settings.AppSettings.pureAndroidAutoMode(context)
                dev.caraalink.video.CarMediaBridge.setPureAaMode(pureNow)
                if (pureNow && (display.mode == CarDisplay.Mode.COCKPIT || display.mode == CarDisplay.Mode.MEDIA_WEB)) {
                    openAndroidAuto(preferEmbedded = false)
                } else {
                    display.refreshDisplayPrefs()
                }
            },
            mode = display.mode,
            webUrl = null,
            pureAaMode = dev.caraalink.settings.AppSettings.pureAndroidAutoMode(context),
        )
        // First point the car display exists; once per session, since every CONFIG_CAPTURE lands here.
        if (!autoLaunchedAa) {
            autoLaunchedAa = true
            // Re-checked here: wireless reaches this point seconds after the user may have tapped «دعمت قبل كده».
            if (showSupportPage && !dev.caraalink.settings.AppSettings.supported(context)) {
                logger.log("showing the monthly support page before Android Auto")
                dev.caraalink.settings.AppSettings.setSupportCarPageShownAt(context, System.currentTimeMillis())
                display.showStatus(CarScreen.SUPPORT)
            } else {
                when (dev.caraalink.settings.AppSettings.effectiveAutoLaunchTarget(context)) {
                    dev.caraalink.settings.AppSettings.AutoLaunchTarget.ANDROID_AUTO -> openAndroidAuto(preferEmbedded = false)
                    dev.caraalink.settings.AppSettings.AutoLaunchTarget.COCKPIT -> openCockpit()
                    dev.caraalink.settings.AppSettings.AutoLaunchTarget.PHONE_STAY -> {
                        logger.log("autoLaunchTarget=PHONE_STAY: leaving car display in standby")
                        display.showStatus(CarScreen.CLOSED)
                    }
                }
            }
        }
    }

    @Volatile private var autoLaunchedAa = false

    override fun onStartVideo(): Boolean {
        encoder?.requestKeyFrame()
        return encoder != null
    }

    override fun onTouch(action: Int, x: Int, y: Int) {
        val c = config ?: return
        val enc = encoder ?: return
        // Car coordinates are in its own screen size; the encoder may be a few pixels smaller.
        val fx = x * enc.width.toFloat() / c.width
        val fy = y * enc.height.toFloat() / c.height
        display.touch(action, fx, fy)
    }

    override fun onKey(key: Int) {
        logger.log("car key $key")
        when (key) {
            MirrorControlChannel.KEY_HOME -> {
                dev.caraalink.audio.CarAudioRouter.recordSteeringKey("HOME")
                closeAa()
            }
            MirrorControlChannel.KEY_BACK -> {
                dev.caraalink.audio.CarAudioRouter.recordSteeringKey("BACK")
                if (dev.caraalink.video.CarMediaBridge.state.value.mode == CarDisplay.Mode.MEDIA_WEB &&
                    dev.caraalink.video.CarMediaBridge.sendWebCommand(dev.caraalink.video.WebMediaCommand.BACK)
                ) {
                    return
                }
                closeAa()
            }
            android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            android.view.KeyEvent.KEYCODE_MEDIA_PLAY,
            android.view.KeyEvent.KEYCODE_MEDIA_PAUSE,
            android.view.KeyEvent.KEYCODE_HEADSETHOOK -> {
                dev.caraalink.audio.CarAudioRouter.recordSteeringKey("PLAY_PAUSE ($key)")
                if (!dev.caraalink.video.CarMediaBridge.sendWebCommand(dev.caraalink.video.WebMediaCommand.PLAY_PAUSE)) {
                    dev.caraalink.audio.CarAudioRouter.dispatchMediaKey(context, key)
                }
            }
            android.view.KeyEvent.KEYCODE_MEDIA_NEXT -> {
                dev.caraalink.audio.CarAudioRouter.recordSteeringKey("NEXT")
                dev.caraalink.audio.CarAudioRouter.dispatchMediaKey(context, key)
            }
            android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                dev.caraalink.audio.CarAudioRouter.recordSteeringKey("PREV")
                dev.caraalink.audio.CarAudioRouter.dispatchMediaKey(context, key)
            }
            android.view.KeyEvent.KEYCODE_VOICE_ASSIST,
            android.view.KeyEvent.KEYCODE_ASSIST,
            android.view.KeyEvent.KEYCODE_SEARCH -> {
                dev.caraalink.audio.CarAudioRouter.recordSteeringKey("VOICE ($key)")
                dev.caraalink.voice.VoiceSessionHost.toggleFromCar(context)
            }
            android.view.KeyEvent.KEYCODE_CALL,
            android.view.KeyEvent.KEYCODE_ENDCALL -> {
                dev.caraalink.audio.CarAudioRouter.recordSteeringKey("CALL ($key)")
                dev.caraalink.audio.CarAudioRouter.dispatchMediaKey(context, key)
            }
            else -> dev.caraalink.audio.CarAudioRouter.recordSteeringKey("KEY_$key")
        }
    }

    override fun onDataStreamOpen(stream: MirrorStream) {
        synchronized(frameLock) {
            dataStream = stream
            configSent = false
            waitingForKey = true
            pendingRequests = 0
            pullQueue.clear()
        }
        logger.log("data stream open; encoded so far=$framesEncoded, requesting keyframe")
        ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.STREAMING) }
        encoder?.requestKeyFrame()
        display.redraw()
    }

    override fun onDataStreamClosed(stream: MirrorStream) {
        synchronized(frameLock) { if (dataStream === stream) dataStream = null }
        logger.log("data stream closed; requests=$frameRequests sent=$framesSent encoded=$framesEncoded")
    }

    override fun onFrameRequested(stream: MirrorStream) {
        frameRequests++
        if (frameRequests <= 3 || frameRequests % 100 == 0L) logger.log("frame request #$frameRequests (queued=${pullQueue.size})")
        synchronized(frameLock) {
            // CarbitLink waits up to 200 ms for the encoder instead of answering "none",
            // so hold the request and answer when the next frame lands.
            val next = pullQueue.poll()
            if (next == null) {
                pendingRequests++
                scheduleStarvationCheck(stream)
                return
            }
            sendFrameLocked(stream, next)
        }
    }

    private val watchdog = android.os.Handler(android.os.Looper.getMainLooper())

    /** If the encoder stalls, answer with an empty frame as CarbitLink does; replaying an old one jumps the picture back. */
    private fun scheduleStarvationCheck(stream: MirrorStream) {
        val sentBefore = framesSent
        watchdog.postDelayed({
            val shouldWriteNoFrame = synchronized(frameLock) {
                // Anything sent since this request means the encoder is alive and the request will be answered.
                if (framesSent == sentBefore && pendingRequests > 0 && dataStream === stream) {
                    pendingRequests--
                    true
                } else {
                    false
                }
            }
            if (shouldWriteNoFrame) {
                runCatching {
                    starvationExecutor.execute {
                        if (!released && !stream.closed && dataStream === stream) {
                            stream.write(MirrorDataChannel.NO_FRAME)
                        }
                    }
                }
                // A still screen gives the encoder nothing, so a waiting car never got a keyframe.
                display.redraw()
            }
        }, ENCODER_STALL_MS)
    }

    /** Caller holds [frameLock]. Codec config always precedes the first frame. */
    private fun sendFrameLocked(stream: MirrorStream, frame: ByteArray) {
        val cfg = codecConfig
        if (!configSent && cfg != null) {
            stream.write(MirrorDataChannel.frame(cfg) + MirrorDataChannel.frame(frame))
            configSent = true
        } else {
            stream.write(MirrorDataChannel.frame(frame))
        }
        framesSent++
        if (framesSent <= 3 || framesSent % 300 == 0L) logger.log("frame sent #$framesSent (${frame.size} bytes)")
    }

    private fun onEncodedFrame(data: ByteArray, isConfig: Boolean, isKey: Boolean) {
        framesEncoded++
        if (!isConfig) dev.caraalink.diagnostics.PerfStats.recordMirrorFrame(data.size)
        if (framesEncoded <= 2) logger.log("encoder output #$framesEncoded config=$isConfig key=$isKey ${data.size} bytes")
        val pull = (config?.wantFps ?: 0) == 0
        synchronized(frameLock) {
            if (isConfig) {
                codecConfig = data
                configSent = false
                return
            }
            val stream = dataStream ?: return
            // The car's decoder needs to start on a keyframe, and to restart on one after a dropped frame.
            if (waitingForKey) {
                if (!isKey) {
                    dev.caraalink.diagnostics.PerfStats.mirrorFramesDropped++
                    requestKeyFrameThrottled()
                    return
                }
                waitingForKey = false
            }
            if (pull) {
                if (pendingRequests > 0) {
                    pendingRequests--
                    sendFrameLocked(stream, data)
                    return
                }
                if (pullQueue.size >= MAX_PULL_QUEUE) {
                    // Every later P-frame references this dropped one, so hold them all until a keyframe.
                    if (!isKey) {
                        waitingForKey = true
                        requestKeyFrameThrottled()
                        return
                    }
                    dev.caraalink.diagnostics.PerfStats.mirrorFramesDropped += pullQueue.size
                    pullQueue.clear()
                    // Re-attach SPS/PPS if queued frames (including initial config+frame) were flushed.
                    configSent = false
                }
                pullQueue.add(data)
                return
            }
            if (stream.backlogAgeMs() > MAX_PUSH_LAG_MS) {
                if (!isKey) {
                    waitingForKey = true
                    requestKeyFrameThrottled()
                    return
                }
                stream.clearBacklog()
                configSent = false
            }
            sendFrameLocked(stream, data)
        }
    }

    companion object {
        private const val TAG = "CarSession"
        private const val REASON_USER_STOP = "stopped by user"
        private const val APPSTATUS_BACKGROUND = 0x20030
        private const val MAX_PULL_QUEUE = 4
        private const val ENCODER_STALL_MS = 200L
        /** A frame queued longer than this means the car fell behind: skip ahead to a fresh keyframe. */
        private const val MAX_PUSH_LAG_MS = 300L
        private const val KEYFRAME_REQUEST_COOLDOWN_MS = 400L
        private const val TRANSITION_SETTLE_KEYFRAME_MS = 240L
        private const val MIN_MIRROR_BITRATE_BPS = 2_500_000
        private const val AA_WATCHDOG_CHECK_MS = 5_000L
        private const val AA_WATCHDOG_STALL_MS = 10_000L
        private const val AA_WATCHDOG_STARTUP_MS = 60_000L
        private const val AA_WATCHDOG_STALL_MAX_MS = 60_000L
        private const val AA_VIDEO_STALL_MS = 90_000L
        private const val SERVER_POLL_MS = 2_000L
        private const val NOT_RESPONDING_RETRY_MS = 5_000L

        private const val LOST_SERVER_MS = 30_000L

        internal fun normalizeMirrorBitRate(configBitRate: Int, fallbackKbps: Int): Int {
            val raw = when {
                configBitRate <= 0 -> fallbackKbps.coerceAtLeast(2_500) * 1000
                configBitRate in 1..30_000 -> configBitRate * 1000
                else -> configBitRate
            }
            return raw.coerceAtLeast(MIN_MIRROR_BITRATE_BPS)
        }

        /** Automatic reopens (restarts, retries, polls) must not undo an unplug or a deliberate exit. */
        internal fun mayAutoOpenAa(released: Boolean, screen: CarScreen): Boolean =
            !released && screen != CarScreen.CLOSED && screen != CarScreen.SUPPORT

        /** A still screen is fine while Android Auto answers pings; its clock still redraws every minute. */
        internal fun aaStalled(silentMs: Long, videoStaleMs: Long, silentLimitMs: Long): Boolean =
            silentMs > silentLimitMs || videoStaleMs > AA_VIDEO_STALL_MS

        /** Reconnect backoff that long means Android Auto's server is gone, not just restarting. */
        internal fun lostServer(connectionActive: Boolean, inactiveForMs: Long): Boolean =
            !connectionActive && inactiveForMs >= LOST_SERVER_MS

        // AA's head unit server never answers again after a connection we close, so probe by bind, not connect.
        internal fun isListening(port: Int): Boolean =
            isAddressBound(port, "127.0.0.1") ||
                isAddressBound(port, "::1") ||
                isAddressBound(port, null)

        private fun isAddressBound(port: Int, host: String?): Boolean = runCatching {
            val socket = if (host == null) {
                java.net.ServerSocket(port)
            } else {
                java.net.ServerSocket(port, 1, java.net.InetAddress.getByName(host))
            }
            socket.close()
            false
        }.getOrElse { it is java.net.BindException }
    }
}
