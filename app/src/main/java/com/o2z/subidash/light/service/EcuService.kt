package com.o2z.subidash.light.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import com.hoho.android.usbserial.driver.CdcAcmSerialDriver
import com.hoho.android.usbserial.driver.FtdiSerialDriver
import com.hoho.android.usbserial.driver.ProbeTable
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.o2z.subidash.light.MainActivity
import com.o2z.subidash.light.R
import com.o2z.subidash.light.data.GpsFix
import com.o2z.subidash.light.data.LinkState
import com.o2z.subidash.light.data.afterLinkLoss
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.Elm327
import com.o2z.subidash.light.ssm.ElmCanTransport
import com.o2z.subidash.light.ssm.ElmKLineTransport
import com.o2z.subidash.light.ssm.CanObd
import com.o2z.subidash.light.ssm.ElmObd
import com.o2z.subidash.light.ssm.KklTransport
import com.o2z.subidash.light.ssm.Obd2
import com.o2z.subidash.light.ssm.ObdLink
import com.o2z.subidash.light.ssm.RomRaider
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.TelemetryCatalogEntry
import com.o2z.subidash.light.ssm.TelemetryEndpoint
import com.o2z.subidash.light.ssm.TelemetryEndpointCatalog
import org.json.JSONObject
import com.o2z.subidash.light.ssm.UsbStreams
import com.o2z.subidash.light.ssm.OpenPort13
import com.o2z.subidash.light.ssm.Op2CanTransport
import com.o2z.subidash.light.ssm.Op2KLineTransport
import com.o2z.subidash.light.ssm.OpenPort2
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmTrace
import com.o2z.subidash.light.ssm.SsmTransport
import com.o2z.subidash.light.ssm.LearnedValues
import com.o2z.subidash.light.ssm.toHex
import com.o2z.subidash.light.ssm.TcuParams
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.TcuSnapshot
import com.o2z.subidash.light.ssm.LockState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import java.io.File

/** Stock KKL chips plus the Tactrix cables: OpenPort 2.0 (CDC-ACM) and OpenPort 1.3 (FTDI), both with their own ids. */
private val adapterProber = UsbSerialProber(UsbSerialProber.getDefaultProbeTable().apply {
    OpenPort2.PIDS.forEach { addProduct(OpenPort2.VID, it, CdcAcmSerialDriver::class.java) }
    OpenPort13.PIDS.forEach { addProduct(OpenPort13.VID, it, FtdiSerialDriver::class.java) }
    // CANable / CANtact with the slcan firmware: a sports ECU's dash CAN
    addProduct(0xAD50, 0x60C4, CdcAcmSerialDriver::class.java)
    addProduct(0x16D0, 0x117E, CdcAcmSerialDriver::class.java)
})

/** Shared access to the ECU for one-off requests (DTC read/clear) between poll cycles. */
object EcuLink {
    val mutex = Mutex()
    @Volatile var client: SsmClient? = null
    /** Service instance that published [client]; an old service must never close a replacement's session. */
    @Volatile var clientOwner: EcuService? = null
    data class LearningRecoveryRequest(val init: EcuInit, val result: CompletableDeferred<LearnedValues.Result?>)
    /** One Learning retry queued for the session owner; never close or replace [client] from the UI. */
    @Volatile var learningRecovery: LearningRecoveryRequest? = null
    /** Set instead of [client] while the car is read over standard OBD-II. */
    @Volatile var obd: Obd2? = null
    /** Identity owner prevents an old service's finally block from clearing a replacement session's OBD handle. */
    @Volatile var obdOwner: EcuService? = null
    /**
     * A request for the usual scanner's «стереть коды» (OBD-II mode 04) while the car is read over SSM: the polling loop
     * takes it up between two reads, leaves SSM for a moment, asks mode 04 and goes back (see [EcuService.obdClearOnce]).
     */
    private val clearRequests = Mode04RequestSlot()
    internal suspend fun queueClearRequest(request: kotlinx.coroutines.CompletableDeferred<com.o2z.subidash.light.ui.DtcClearOutcome>): Boolean = mutex.withLock {
        val owner = client ?: return@withLock false
        clearRequests.enqueue(request, owner)
    }
    internal suspend fun claimClearRequest(expectedClient: SsmClient): kotlinx.coroutines.CompletableDeferred<com.o2z.subidash.light.ui.DtcClearOutcome>? = mutex.withLock {
        if (client !== expectedClient) return@withLock null
        clearRequests.claim(expectedClient)
    }
    internal suspend fun queueDirectObdClearRequest(request: kotlinx.coroutines.CompletableDeferred<com.o2z.subidash.light.ui.DtcClearOutcome>): Boolean = mutex.withLock {
        val owner = obd ?: return@withLock false
        clearRequests.enqueue(request, owner)
    }
    internal suspend fun claimDirectObdClearRequest(request: kotlinx.coroutines.CompletableDeferred<com.o2z.subidash.light.ui.DtcClearOutcome>): Obd2? = mutex.withLock {
        val owner = clearRequests.claim(request) ?: return@withLock null
        if (obd === owner) owner as? Obd2 else {
            clearRequests.complete(request, com.o2z.subidash.light.ui.DtcClearOutcome.NOT_SENT)
            null
        }
    }
    /** Call while holding [mutex], immediately before unpublishing a session's client/OBD handle. */
    internal suspend fun retireQueuedClearRequest(owner: Any) { clearRequests.retireQueued(owner) }
    internal fun clearRequestPhase(request: kotlinx.coroutines.CompletableDeferred<com.o2z.subidash.light.ui.DtcClearOutcome>): Mode04RequestSlot.Phase = clearRequests.phase(request)
    internal suspend fun completeClearRequest(request: kotlinx.coroutines.CompletableDeferred<com.o2z.subidash.light.ui.DtcClearOutcome>, outcome: com.o2z.subidash.light.ui.DtcClearOutcome) = clearRequests.complete(request, outcome)
    internal suspend fun abandonQueuedClearRequest(request: kotlinx.coroutines.CompletableDeferred<com.o2z.subidash.light.ui.DtcClearOutcome>): Boolean = clearRequests.abandonQueued(request)

    suspend fun <T> use(block: (SsmClient) -> T): T? = mutex.withLock {
        val c = client ?: return@withLock null
        try {
            block(c)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    /** Queue a K-line retry only while a CAN client is published; the session owner performs the actual bus switch. */
    suspend fun requestLearningRecovery(init: EcuInit): LearnedValues.Result? {
        val request = LearningRecoveryRequest(init, CompletableDeferred())
        val queued = mutex.withLock {
            if (client?.transport?.isCan != true || learningRecovery != null) false
            else { learningRecovery = request; true }
        }
        if (!queued) return null
        return awaitLearningRecovery(request, LEARNING_RECOVERY_TIMEOUT_MS)
    }

    /** Kept separate so the timeout/cancellation ownership can be exercised without a 30-second test. */
    internal suspend fun awaitLearningRecovery(
        request: LearningRecoveryRequest,
        timeoutMs: Long,
    ): LearnedValues.Result? {
        return try {
            withTimeoutOrNull(timeoutMs) { request.result.await() }
        } finally {
            withContext(NonCancellable) {
                if (!request.result.isCompleted) request.result.cancel()
                mutex.withLock { if (learningRecovery === request) learningRecovery = null }
            }
        }
    }
}

/** Ordered SSM buses available to a session; an ELM K-line has no passive/listen-only implementation. */
internal fun sessionBuses(klineOnly: Boolean, bus: String, lineShared: Boolean, klineListenOnlySupported: Boolean = true): List<Boolean> {
    if (klineOnly) return if (lineShared && !klineListenOnlySupported) emptyList() else listOf(true)
    return when (bus) {
        "kline" -> if (lineShared && !klineListenOnlySupported) emptyList() else listOf(true)
        "can" -> listOf(false)
        else -> if (lineShared && !klineListenOnlySupported) listOf(false) else listOf(true, false)
    }
}

class EcuService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val shutdownTicket = serviceShutdownBarrier.register()
    private val codeWatch = CodeWatch()
    private var pollJob: Job? = null
    private val adapterLifecycle = AdapterLifecycleGate(initiallyReleased = Repo.adapterReleased.value)
    private val knock by lazy { KnockWatch(this) }
    private val guard = EngineGuard()
    private val tracker by lazy { TripTracker(this) { knock.reset(it); guard.newTrip(it) } }
    @Volatile private var trackerShutdown = false
    private val battery by lazy { BatteryMonitor(this) }
    private var mafDropLogged = false
    private var tcuAddrs: IntArray? = null
    private var tcuNextTryMs = 0L
    private var tcuMisses = 0
    private var tcuAnswered = false
    private var tcuAtfOnly = false
    /** This connection's TCU let requests with 0x6A pass (see [pollTcu]): left out after a new init too. */
    private var tcuNoFwd = false
    private var logger: CsvLogger? = null
    private var triedHostFix = false
    /** elapsedRealtime of the last successful USB claim: used to hint «перевоткните кабель» after the cable was just working. */
    @Volatile private var lastHadCableMs = 0L
    /**
     * Consecutive USB write timeouts across pollLoop iterations: Evgen's Forester 2007 (9DMUWJ8K, sprd ums512,
     * beta3 log of 2026-11-16) had 476 `SerialTimeoutException: Error writing 6 bytes after 1022msec` in a row
     * after an ACC off/on, the FTDI endpoint wedged on this head unit's OTG controller. Each iteration closes
     * and reopens the port but the USB connection itself needs a reset to unstick.
     *
     * From [WRITE_TIMEOUT_STREAK] timeouts in a row the pass ends with [resetUsb], before the port is closed:
     *   1. FTDI: a soft reset by vendor control requests (purge RX, purge TX, reset SIO). The device keeps its
     *      address, so Android does not ask for the USB permission again.
     *   2. From [WRITE_TIMEOUT_HARD_RESET] on, other chips at once, or when the chip refuses the control requests:
     *      `UsbDeviceConnection.resetDevice()`, a bus reset. On some kernels the device comes back under a new
     *      address and Android asks for the permission again, so it is the last resort.
     *
     * Back to 0 when the ECU answers its init through the cable, after a non-timeout error on an open port, and after a
     * bus reset. A port that fails to open is [openFailures]' and leaves the streak as it is.
     */
    private var writeTimeoutStreak = 0
    /** The order the serial devices are tried in (see [UsbPick]), and the ones the last pick had. */
    private val usbPick = UsbPick()
    private var pickedFrom: Map<String, Boolean> = emptyMap()
    /**
     * The USB device open now and those an ECU init came through in this run, by vid:pid (a device re-enumerated after
     * ACC off/on or a bus reset gets a new path but stays the same cable): never passed over, see UsbPick.
     */
    @Volatile private var openDevice: String? = null
    private val ecuDevices = java.util.Collections.synchronizedSet(HashSet<String>())
    /** A chip that fails usb-serial's open() itself, before any session: retries, bus resets and a growing pause. */
    private val openFailures = UsbOpenFailures()
    /** Losses in the stream-start and early windows below: blamed on the ROM at the second, see [UsbBlame]. */
    private val streamBlame = UsbBlame()
    private val earlyBlame = UsbBlame()
    /**
     * ROMs whose fast-poll start lost the USB device until the service restarts (not saved: one bad moment must not
     * cost the stream for good). Alexey's Xiaomi 21081111RG on Android 14 (2026-11-17): «USB get_status request
     * failed» 1.5 s after the 110-byte A8 01 request and before any frame, the device gone, and every reconnect
     * started the stream and lost the device again. Only an error between the stream start and its first frame
     * counts (see [streamInitAtMs]); a cable pulled or a head unit asleep later is not the stream's fault.
     */
    private val usbGuiltyRoms = java.util.Collections.newSetFromMap(
        java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    )
    /** ROM of this connection's ECU, null until its init: the error handler marks this one. */
    @Volatile private var activeRomId: String? = null
    /** elapsedRealtime of the last stream start still waiting for its first frame, 0 otherwise. */
    @Volatile private var streamInitAtMs = 0L
    /** elapsedRealtime of this connection's ECU init, 0 before it: a USB loss soon after it is the long requests' (see [earlyUsbLoss]). */
    @Volatile private var ecuInitAtMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    /** After ACC sleep: GPS again (it often stalls) and the dashboard on screen if the driver wants it. */
    private val wakeWatch by lazy {
        WakeWatch(this, onSleptWake = {
            // an adapter that wakes with the car is still booting: tries from the start, not after the last sleep's pause
            Repo.autoBtPause.reset()
            com.o2z.subidash.light.data.DeviceTier.newSession()
            // the SensorBox may have dropped off with the USB in the sleep: every device is asked again
            SensorBoxLink.wake()
        }) {
            scope.launch(Dispatchers.Main) {
                runCatching { startGps() }
                // the head unit's launcher comes up on the same wake: let it settle before covering it
                delay(3000)
                WakeWatch.openApp(this@EcuService)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        val createdAt = android.os.SystemClock.uptimeMillis()
        com.o2z.subidash.light.RunTrail.note("service: create")
        Repo.init(this)
        // first: the system gives a started service a few seconds for it, and a weak unit may spend them on what follows
        startInForeground()
        SsmTrace.init(this)
        AudioWatch.start(this)
        // the open folder for own RomRaider files, there from the first start for a file manager to find
        scope.launch { com.o2z.subidash.light.data.EcuDefs.prepareFolder(this@EcuService) }
        Alerts.init(this)
        Motion.start(this)
        // the feature switched in the settings: the sensor follows
        scope.launch { Repo.featureVersion.collect { Motion.start(this@EcuService) } }
        scope.launch { linkLossWatch() }
        startGps()
        battery // restore the last battery readings for the UI right away
        guard.analyzer = RulesHost.create(this)
        guard.ctx = applicationContext
        Fyt.bind(this)
        pollJob = scope.launch { pollLoop() }
        (getSystemService(Context.USB_SERVICE) as UsbManager).let { usb ->
            RelayEngine.start(scope)
            SensorBoxLink.start(scope, usb, { SensorBoxLink.drivers(usb).let { it + unknownSerial(usb, it).filterNot(::isUnitChip) } },
                { isOp2(it) || isOp13(it) || isCanable(it) }) { requestUsbPermission(usb, it) }
            ScreenLink.start(scope, this, usb) { requestUsbPermission(usb, it) }
        }
        wakeWatch.start(scope)
        scope.launch { headUnitWatch() }
        scope.launch(Dispatchers.Main) {
            while (isActive) { delay(30_000); runCatching { gpsWatchdog() } }
        }
        scope.launch {
            while (isActive) {
                Housekeeping.run(this@EcuService, Repo.logFile.value)
                // a head unit keeps the screen alive for days: look for a new version from here too (only when it is on)
                runCatching { com.o2z.subidash.light.data.Updater.checkDaily(this@EcuService) }
                delay(3600_000)
            }
        }
        // all of this runs on the main thread, and Android gives a foreground service 20 s for it before an ANR
        val took = android.os.SystemClock.uptimeMillis() - createdAt
        if (took >= 1000) SsmTrace.log("service: onCreate took $took ms", keep = true)
    }

    private var commands = 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // the first command, and a restart by Android itself (no intent: the sticky service after its process was killed)
        if (commands++ == 0 || intent == null || flags != 0) {
            val how = if (intent == null) "restarted by Android after its process died" else intent.action ?: "plain"
            com.o2z.subidash.light.RunTrail.note("service: start, $how, flags $flags")
            SsmTrace.log("service: start, $how, flags $flags", keep = true)
        }
        when (intent?.action) {
            ACTION_RESET_TRIP -> scope.launch { tracker.resetTrip() }
            ACTION_START_GPS -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
                    !promoteForegroundForLocation()
                ) {
                    Repo.gpsStatus.value = "не удалось включить геолокацию в фоновом сервисе"
                } else startGps()
            }
            ACTION_RELEASE -> releaseAdapter()
            ACTION_RECONNECT -> reconnectAdapter()
            ACTION_EXIT -> {
                com.o2z.subidash.light.RunTrail.note("exit by the user (notification)")
                exitRequested.tryEmit(Unit)
                stopService(Intent(this, PlayerService::class.java))
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        com.o2z.subidash.light.RunTrail.note("service: task removed")
        super.onTaskRemoved(rootIntent)
    }

    private var trimLevel = 0

    /** Memory running short: the steps before Android's low-memory killer, for a death that follows them. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level != trimLevel && level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            com.o2z.subidash.light.RunTrail.note("service: memory trim level $level")
        }
        trimLevel = level
        // the caches the screens keep only to be quicker go first; the polling and its history are not touched
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            scope.launch { runCatching { com.o2z.subidash.light.ui.CacheCleaner.clearCaches("service trim level $level") } }
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        com.o2z.subidash.light.RunTrail.note("service: low memory")
        SsmTrace.log("service: low memory", keep = true)
        scope.launch { runCatching { com.o2z.subidash.light.ui.CacheCleaner.clearCaches("service low memory") } }
    }

    override fun onDestroy() {
        com.o2z.subidash.light.RunTrail.note("service: destroyed")
        SsmTrace.log("service: destroyed", keep = true)
        wakeWatch.stop()
        // Android calls onDestroy on main. Wait for every service child before closing resources they may still use,
        // then persist the final trip and close the logger on IO. The completion callback also covers non-USB sessions.
        scope.coroutineContext[Job]?.invokeOnCompletion {
            CoroutineScope(Dispatchers.IO).launch {
                shutdownTracker()
                runCatching { logger?.close() }
                logger = null
                if (activeInstance === this@EcuService) activeInstance = null
                serviceShutdownBarrier.complete(shutdownTicket)
            }
        }
        scope.cancel()
        Motion.stop()
        stopGps()
        super.onDestroy()
    }

    /** Stop every IO writer and persist the last trip/bucket before a backup replaces the database. */
    private suspend fun quiesceForRestore() {
        scope.coroutineContext[Job]?.cancelAndJoin()
        shutdownTracker()
    }

    @Synchronized
    private fun shutdownTracker() {
        if (trackerShutdown) return
        trackerShutdown = true
        runCatching { tracker.shutdown() }
    }

    /** Unpublish and close the session-owned client while excluding one-off UI requests. */
    private suspend fun closePublishedClient() {
        withContext(NonCancellable) {
            EcuLink.mutex.withLock {
                if (EcuLink.clientOwner !== this@EcuService) return@withLock
                val dying = EcuLink.client
                if (dying != null) EcuLink.retireQueuedClearRequest(dying)
                EcuLink.client = null
                EcuLink.clientOwner = null
                runCatching { dying?.close() }
            }
        }
    }

    /** Lets another app have the adapter: polling stops and the session's finally closes the cable or socket. */
    private fun releaseAdapter() {
        if (Repo.settings.demo) return
        var job: Job? = null
        val transition = adapterLifecycle.transition(toReleased = true) {
            Repo.adapterReleased.value = true
            job = pollJob
        } ?: return
        scope.launch {
            job?.cancelAndJoin()
            adapterLifecycle.runIfCurrent(transition) {
                SsmTrace.log("adapter released for another app")
                Repo.link.value = LinkState.NO_CABLE
                Repo.adapterFound.value = ""
                Repo.linkMessage.value = "Адаптер свободен для другой программы (BTSSM и т. п.). Подключиться снова: нажмите значок связи вверху"
                // the last values must not stay on the screen as if they were live
                Repo.live.value = EcuSnapshot()
                Repo.tcu.value = null
                refreshNotification()
            }
        }
    }

    /**
     * A failing poll writes no null: it counts failures and, in the end, sets NO_ECU, and the last reading stays in
     * [Repo.live]. So two seconds after the link leaves CONNECTED the values are wiped here (as releasing the adapter does),
     * and the screens, which then have nothing, show dashes and say «нет связи».
     */
    private suspend fun linkLossWatch() {
        val loss = com.o2z.subidash.light.data.LinkLoss()
        while (scope.isActive) {
            if (loss.due(Repo.link.value, android.os.SystemClock.elapsedRealtime(), Repo.linkHoldUntil.value)) {
                SsmTrace.log("link lost for ${com.o2z.subidash.light.data.LINK_LOSS_MS} ms: values cleared")
                Repo.live.value = EcuSnapshot()
                Repo.tcu.value = null
                // what the guard and the trip show of the moment, and the SSM values, go with it; totals and latches stay
                Repo.guard.value = Repo.guard.value.afterLinkLoss()
                Repo.trip.value = Repo.trip.value.afterLinkLoss()
                Repo.rrValues.value = emptyMap()
                com.o2z.subidash.light.data.RrValueAge.clear()
                Repo.rrProvenance.value = emptyMap()
                Repo.rrTrustConflicts.value = emptySet()
            }
            delay(250)
        }
    }

    private fun reconnectAdapter() {
        var old: Job? = null
        val transition = adapterLifecycle.transition(toReleased = false) {
            Repo.adapterReleased.value = false
            old = pollJob
        } ?: return
        Repo.autoBtPause.reset()
        scope.launch {
            old?.cancelAndJoin()
            adapterLifecycle.runIfCurrent(transition) {
                if (scope.isActive) {
                    pollJob = scope.launch { pollLoop() }
                    refreshNotification()
                }
            }
        }
    }

    private suspend fun pollLoop() = ecuAdapterSessionLease.withLease { pollLoopSession() }

    /** The lease covers every transport type and is held until the previous poll loop has completed its cleanup. */
    private suspend fun pollLoopSession() {
        val usb = getSystemService(Context.USB_SERVICE) as UsbManager
        var noCableSince = System.currentTimeMillis()
        while (scope.isActive && !Repo.adapterReleased.value) {
            val s = Repo.settings
            if (s.demo) { demoLoop(); continue }
            if (Repo.linkDemo.value) {
                Repo.adapterFound.value = "Демо Link: CANable не нужен"
                com.o2z.subidash.light.ssm.LinkDemo().use { canSession(it, 500) { Repo.linkDemo.value } }
                continue
            }
            SsmTrace.enabled = s.traceEnabled
            SsmTrace.polling = false
            tracker.tick(System.currentTimeMillis())
            // per connection: an error before this one's ECU init is not the previous ROM's or its stream's
            activeRomId = null
            streamInitAtMs = 0L
            ecuInitAtMs = 0L
            // Until this connection answers its own init, no previous ROM's capability dialog or UI may remain active.
            Repo.ecuInit.value = null
            Repo.ecuInitRaw.value = null
            val kind = s.adapter
            when (kind) {
                "elm_bt" -> { bluetoothSession(s.btAddress, s.btName); delay(3000); continue }
                "mt_bt" -> { bluetoothSession(s.btAddress, s.btName, multitronics = true); delay(3000); continue }
                "elm_wifi" -> { wifiSession(explicit = true); delay(3000); continue }
                // a CAN adapter on Bluetooth or Wi-Fi (RealDash CAN, GVRET); on USB it is found below
                "canable" -> if (com.o2z.subidash.light.data.CanConfig.transport != "usb") { canRemoteSession(); delay(2000); continue }
            }
            val all = adapterProber.findAllDrivers(usb) + unknownSerial(usb, adapterProber.findAllDrivers(usb))
            logUsbDevices(usb, all)
            // the SensorBox (an Arduino next to the cable) and devices still being asked whether they are it
            // a head unit's own serial chip is no cable at all, one whose writes kept timing out goes after the others (see UsbPick)
            usbPick.seen(all.map { it.device.deviceName }.toSet())
            val drivers = usbPick.order(SensorBoxLink.forEcu(all).filterNot(::isUnitChip), { it.device.deviceName }, ::isUnitChip)
            pickedFrom = drivers.filter { takes(kind, it) }.associate { it.device.deviceName to isUnitChip(it) }
            val driver = pickDriver(kind, drivers)
            // a serial chip is plugged in and the loop may not have it: say why, once per change («не видит адаптер»
            // with a [serial] CH340 in the list and no session line)
            val kept = if (driver != null) "" else all.mapNotNull { d -> (if (isUnitChip(d)) "a head unit's own chip" else SensorBoxLink.whyNotForEcu(d))?.let { "%04X:%04X %s".format(d.device.vendorId, d.device.productId, it) } }.joinToString("; ")
            if (kept != lastKept) { lastKept = kept; if (kept.isNotEmpty()) SsmTrace.log("USB serial not for the ECU loop: $kept", keep = true) }
            // no CANable on USB: a SensorBox with CAN (an ESP32-S3, firmware 6+) takes its place. Its CAN is switched on by
            // hand, so it goes before a USB serial chip that would only be asked what protocol it speaks (CanLinks); a
            // protocol picked by hand keeps that chip
            val unknownChip = driver != null && !isCanable(driver) && com.o2z.subidash.light.data.CanConfig.protocol == "auto"
            if ((driver == null || unknownChip) && kind == "canable" && com.o2z.subidash.light.data.BoxCanBus.available()) {
                Repo.adapterFound.value = "SensorBox → CAN (${com.o2z.subidash.light.data.BoxCan.speedTitle(com.o2z.subidash.light.data.BoxCan.cfg.value.kbit)})"
                boxCanSession()
                delay(500)
                continue
            }
            if (driver == null) {
                openFailures.gone()
                if (!triedHostFix && System.currentTimeMillis() - noCableSince > 8000) {
                    triedHostFix = true
                    forceUsbHostMode()
                }
                // nothing on USB: a Wi-Fi ELM327 we are connected to, then a paired Bluetooth one. Not on a line that is
                // another device's: an ELM's init goes out on the K-line, it cannot only listen
                if (kind == "auto" && !s.lineShared) {
                    if (wifiSession(explicit = false) || autoBluetooth()) { delay(1000); continue }
                }
                Repo.link.value = LinkState.NO_CABLE
                Repo.adapterFound.value = ""
                val other = drivers.firstOrNull()
                val base = when {
                    kind == "auto" -> "Адаптер не найден: подключите USB-кабель или Wi-Fi/Bluetooth-адаптер " +
                        "(Bluetooth сначала сопрягите в настройках Android)"
                    other != null && kind == "op2" -> "Найден KKL-кабель, а в настройках выбран OpenPort 2.0"
                    other != null -> "Найден OpenPort 2.0: выберите его в Настройках → Адаптер (или «Авто»)"
                    kind == "op2" -> "OpenPort 2.0 не найден"
                    kind == "canable" && usb.deviceList.values.any { com.o2z.subidash.light.ssm.Slcan.isCandleLight(it.vendorId, it.productId) } ->
                        "CANable с прошивкой candleLight: приложение работает с прошивкой slcan (как RealDash). Перепрошейте адаптер на slcan"
                    kind == "canable" -> "CAN-адаптер не найден: подключите его к USB магнитолы (CANable, RealDash CAN, GVRET; " +
                        "не ответивший ни по одному протоколу спрошу снова через 20 с, или выберите протокол вручную)"
                    kind == "elm_usb" -> "USB-адаптер ELM327 не найден"
                    else -> "Кабель KKL не найден (если он подключён — сохраните журнал в Загрузки: в нём коды всех USB-устройств)"
                }
                // the cable worked a moment ago and now the system doesn't see it: it is often the head unit's OTG that
                // stayed in device mode after the ignition cycle (Evgen, Ego 2026-11-17 in TG). The pollLoop keeps looking
                // every 2 s on its own; the hint is for the person at the screen
                val sinceCable = android.os.SystemClock.elapsedRealtime() - lastHadCableMs
                val recent = lastHadCableMs > 0L && sinceCable in 0..300_000L
                Repo.linkMessage.value = if (recent)
                    "$base. Был подключён и пропал: магнитола могла перезагрузиться с зажиганием. Перевоткните кабель или попробуйте другой USB-порт"
                else base
                delay(2000)
                continue
            }
            noCableSince = System.currentTimeMillis()
            // next no-cable gap gets its own OTG host-mode shove: a user who cycles the ignition hourly needs it each time
            triedHostFix = false
            if (!usb.hasPermission(driver.device)) {
                Repo.link.value = LinkState.NO_PERMISSION
                Repo.linkMessage.value = "Нет разрешения на USB: нажмите «OK» в окне Android (лучше с галочкой «по умолчанию»). " +
                    "Окна нет — отключите и снова подключите кабель"
                requestUsbPermission(usb, driver.device)
                delay(3000)
                continue
            }
            if (!SensorBoxLink.claimForEcu(driver)) { delay(500); continue }
            Repo.link.value = LinkState.CONNECTING
            val conn = runCatching { usb.openDevice(driver.device) }.getOrNull()
            if (conn == null) {
                SensorBoxLink.releaseEcu()
                delay(2000); continue
            }
            val port = driver.ports[0]
            SensorBoxLink.ecuLease?.interrupt = { runCatching { conn.close() }; Unit }
            if (SensorBoxLink.ecuLease?.permitted != true) {
                conn.close(); SensorBoxLink.releaseEcu(); continue
            }
            // the device path too: a new one after a hub event tells a re-enumerated device from a stale one
            openDevice = "%04X:%04X".format(driver.device.vendorId, driver.device.productId)
            SsmTrace.log("=== ${driver.javaClass.simpleName} %04X:%04X ${driver.device.deviceName}, адаптер $kind, шина ${s.bus}"
                .format(driver.device.vendorId, driver.device.productId))
            var op2: OpenPort2? = null
            var streams: UsbStreams? = null
            var resetUsbBeforeClose = false
            var portOpen = false
            var openStep: UsbOpenFailures.Step? = null
            try {
                port.open(conn)
                portOpen = true
                openFailures.opened()
                lastHadCableMs = android.os.SystemClock.elapsedRealtime()
                val id = "%04X:%04X".format(driver.device.vendorId, driver.device.productId)
                when {
                    isCanable(driver) -> {
                        Repo.adapterFound.value = "USB $id → CANable (slcan)"
                        canableSession(port)
                    }
                    // the CAN adapter picked by hand, on a chip that is not the CANable's: RealDash CAN, GVRET or slcan
                    kind == "canable" && !isOp2(driver) && !isOp13(driver) -> canUsbSession(port, driver, id)
                    isOp2(driver) -> {
                        Repo.adapterFound.value = "USB $id → OpenPort 2.0"
                        op2 = OpenPort2(port).also { it.open() }
                        SsmTrace.log("OpenPort firmware ${op2.firmware}")
                        session(obd = { CanObd(openOp2(op2, false), "OpenPort 2.0") }) { kline -> openOp2(op2, kline) }
                    }
                    isOp13(driver) -> {
                        Repo.adapterFound.value = "USB $id → OpenPort 1.3"
                        session(klineOnly = true, obd = { kklObd(port) }) { _ -> KklTransport(port, openPort13 = true).also { it.open() } }
                    }
                    else -> {
                        // a bare KKL cable or an ELM327 behind the same USB chip: ask, and remember the answer
                        val baud = when (kind) {
                            "kkl" -> 0
                            "elm_usb" -> UsbStreams.probeElm(port) ?: 0
                            // another device on the K-line: no AT probe at 38400 (its bytes go out on the line), a KKL
                            // cable that only listens
                            else -> if (s.lineShared) 0 else when (val known = s.usbKind(id)) {
                                null -> (UsbStreams.probeElm(port) ?: 0).also { s.setUsbKind(id, it) }
                                0 -> UsbStreams.probeElm(port, quick = true)?.also { s.setUsbKind(id, it) } ?: 0
                                else -> known
                            }
                        }
                        if (baud > 0) {
                            Repo.adapterFound.value = "USB $id → ELM327 ($baud бод)"
                            port.setParameters(baud, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
                            streams = UsbStreams(port)
                            // remembered as an ELM but silent now: another cable on the same chip, ask again next time
                            if (!elmSession(Elm327(streams.input, streams.output, streams), "USB") && kind == "auto") s.setUsbKind(id, 0)
                        } else if (kind == "elm_usb") {
                            Repo.link.value = LinkState.ERROR
                            Repo.linkMessage.value = "На USB не ELM327 (не отвечает на AT-команды). Это KKL-кабель? Выберите «Авто» или «KKL»"
                            delay(3000)
                        } else {
                            Repo.adapterFound.value = "USB $id → KKL"
                            session(klineOnly = true, obd = { kklObd(port) }) { _ -> KklTransport(port).also { it.open() } }
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // the polling stopped on purpose (exit, the adapter released, settings changed): no error
                SsmTrace.log("polling stopped")
                throw e
            } catch (e: Exception) {
                SsmTrace.log("error: $e")
                // the wideband took this device (its connection was closed under us): not a cable fault
                if (SensorBoxLink.ecuLease?.permitted != false) {
                    Repo.link.value = LinkState.ERROR
                    Repo.linkMessage.value = com.o2z.subidash.light.data.Failure.link(e, "Ошибка связи")
                }
                if (!portOpen) {
                    // the chip did not even open (Roman's FT232R: «Reset failed: result=-1» every pass, see
                    // [UsbOpenFailures]). Not a session's error: the write-timeout streak and the stream blame stay as
                    // they are. A device taken by the wideband under us is not counted either
                    if (SensorBoxLink.ecuLease?.permitted != false) {
                        openStep = openFailures.failed(driver.device.deviceName, android.os.SystemClock.elapsedRealtime())
                        if (openFailures.streak >= UsbOpenFailures.BUS_RESET_FROM) Repo.linkMessage.value =
                            "Кабель не отвечает по USB. Сбрасываю USB-порт; не поможет — перевоткните кабель или попробуйте другой порт USB"
                    }
                } else if (e is com.hoho.android.usbserial.driver.SerialTimeoutException) {
                    // Some head units' OTG controller wedges after ACC off/on: writeRaw times out on the same port
                    // for minutes (see [writeTimeoutStreak]). Count only the hoho usb-serial SerialTimeoutException,
                    // not Bluetooth/Wi-Fi socket drops.
                    writeTimeoutStreak++
                    val devName = driver.device.deviceName
                    // a device that has never got an ECU init through it in this run, with another one plugged in that
                    // this adapter setting would take: that one goes first next time (see UsbPick). A cable that has
                    // worked (after ACC off/on) keeps its turn; the resets below go on either way
                    if (writeTimeoutStreak >= WRITE_TIMEOUT_STREAK &&
                        "%04X:%04X".format(driver.device.vendorId, driver.device.productId) !in ecuDevices && usbPick.wedge(devName, pickedFrom))
                        SsmTrace.log("USB write timeouts × $writeTimeoutStreak on %04X:%04X $devName: the other serial device first"
                            .format(driver.device.vendorId, driver.device.productId), keep = true)
                    if (writeTimeoutStreak >= WRITE_TIMEOUT_STREAK) {
                        resetUsbBeforeClose = true
                        Repo.linkMessage.value = "Магнитола не отправляет запросы в кабель. Возможно, магнитола " +
                            "перезагрузилась с зажиганием. Попробуйте другой порт USB или перевоткните кабель"
                    }
                } else {
                    writeTimeoutStreak = 0
                    // The USB device went away right after our stream start, before its first frame (Alexey's Xiaomi:
                    // «USB get_status request failed» 1.5 s after the 110-byte A8 01 request, then the device gone).
                    // Only that window counts: a cable pulled or a head unit asleep later in the run is not the stream's.
                    val nowMs = android.os.SystemClock.elapsedRealtime()
                    val sinceStream = nowMs - streamInitAtMs
                    if (e is java.io.IOException && streamInitAtMs > 0L && sinceStream < STREAM_INIT_BLAME_MS) {
                        activeRomId?.let { rom ->
                            if (!streamBlame.strike(rom, nowMs)) SsmTrace.log("USB lost $sinceStream ms after the stream start, once for ROM $rom: not blamed yet (cranking does this)")
                            else if (usbGuiltyRoms.add(rom)) SsmTrace.log("USB lost $sinceStream ms after the stream start, fast poll off for ROM $rom in this run")
                        }
                    } else if (e is java.io.IOException && earlyUsbLoss(ecuInitAtMs, nowMs)) {
                        // Alexey's FT232RL cable on beta11 (2026-11-18): ECU init and VIN fine, then the device gone from
                        // USB 2-3 s later on an ordinary 122-byte read, every reconnect; his CH340 cable on the same phone
                        // and OTG reads the same ECU fine. Long frames are what the cable fails on: short requests and no
                        // stream for this ROM in this run.
                        activeRomId?.let { rom ->
                            // one loss is what the starter does a few seconds after the ECU init (see [UsbBlame])
                            if (!earlyBlame.strike(rom, nowMs)) {
                                SsmTrace.log("USB lost ${nowMs - ecuInitAtMs} ms after the ECU init, once for ROM $rom: not blamed yet (cranking does this)")
                                return@let
                            }
                            usbGuiltyRoms.add(rom)
                            if (ecuReadLimits[rom] != com.o2z.subidash.light.ssm.SsmClient.MIN_SPLIT) {
                                ecuReadLimits[rom] = com.o2z.subidash.light.ssm.SsmClient.MIN_SPLIT
                                SsmTrace.log("USB lost ${nowMs - ecuInitAtMs} ms after the ECU init: short requests " +
                                    "(${com.o2z.subidash.light.ssm.SsmClient.MIN_SPLIT} addresses) and no fast poll for ROM $rom in this run")
                            }
                        }
                    }
                }
            } finally {
                // 0.61: unpublish first, then close: the learning tab must not pick up a client that is being closed
                closePublishedClient()
                runCatching { streams?.close() }
                // before the port is closed: usb-serial's close() closes the connection as well, and on a closed one the
                // reset quietly does nothing (controlTransfer gives -1, resetDevice false)
                if (resetUsbBeforeClose && !isUnitChip(driver)) runCatching { resetUsb(conn, driver.device.vendorId == 0x0403) }
                    .onFailure { SsmTrace.log("USB reset: $it") }
                runCatching { if (op2 != null) op2.close() else port.close() }
                runCatching { conn.close() }
                // still under the ECU's lease, so no other loop opens the device meanwhile
                if (openStep == UsbOpenFailures.Step.BUS_RESET) runCatching { busResetFresh(usb, driver.device) }
                    .onFailure { SsmTrace.log("USB reset: $it") }
                openDevice = null
                SensorBoxLink.releaseEcu()
                logger?.close(); logger = null
            }
            val step = openStep
            if (step != null) waitUsbChange(usb, openFailures.pauseMs(step))
            else delay(if (resetUsbBeforeClose) 2500 else 1000)
        }
    }

    /**
     * After a failed open (see [UsbOpenFailures]): usb-serial's open() has closed the connection it was given, and a reset
     * on a closed one does nothing (see [resetUsb]), so the bus reset goes through a connection of its own.
     */
    private fun busResetFresh(usb: UsbManager, device: android.hardware.usb.UsbDevice) {
        val c = usb.openDevice(device)
        if (c == null) { SsmTrace.log("USB open failures × ${openFailures.streak}: no connection for the reset"); return }
        try {
            SsmTrace.log("USB open failures × ${openFailures.streak}: resetDevice returned ${resetDevice(c)}")
        } finally { runCatching { c.close() } }
    }

    /**
     * The pause after a failed open, cut short when the USB device list changes: a re-plugged cable or one back from the
     * bus reset is tried at once rather than at the end of a long back-off.
     */
    private suspend fun waitUsbChange(usb: UsbManager, ms: Long) {
        val before = runCatching { usb.deviceList.keys.toSet() }.getOrNull()
        val until = android.os.SystemClock.elapsedRealtime() + ms
        while (android.os.SystemClock.elapsedRealtime() < until) {
            delay(500)
            if (before != null && runCatching { usb.deviceList.keys.toSet() }.getOrNull().let { it != null && it != before }) return
        }
    }

    /** `UsbDeviceConnection.resetDevice()`, a bus reset: in AOSP but @UnsupportedAppUsage, not in the SDK, so by reflection. */
    private fun resetDevice(conn: android.hardware.usb.UsbDeviceConnection): Boolean? =
        runCatching { conn.javaClass.getMethod("resetDevice").invoke(conn) as? Boolean }
            .onFailure { SsmTrace.log("USB resetDevice: $it") }.getOrNull()

    /**
     * See [writeTimeoutStreak]. Runs on the still open [conn]. The soft FTDI reset leaves the streak as it is, so a chip
     * that keeps timing out after it still reaches the hard reset; the hard reset clears it.
     */
    private fun resetUsb(conn: android.hardware.usb.UsbDeviceConnection, ftdi: Boolean) {
        val streak = writeTimeoutStreak
        if (ftdi && streak < WRITE_TIMEOUT_HARD_RESET) {
            val rc = intArrayOf(FTDI_RESET_PURGE_RX, FTDI_RESET_PURGE_TX, FTDI_RESET_SIO)
                .map { conn.controlTransfer(FTDI_VENDOR_OUT, FTDI_SIO_RESET, it, 0, null, 0, 1000) }
            SsmTrace.log("USB write timeouts × $streak: FTDI soft reset, rc ${rc.joinToString(" ")}")
            // a chip that refuses even control requests is stuck harder: straight to the bus reset
            if (rc.all { it >= 0 }) return
        }
        // a bus reset: some kernels give the device a new address, and Android asks for the permission again
        val ok = resetDevice(conn)
        SsmTrace.log("USB write timeouts × $streak: resetDevice returned $ok")
        if (ok == true) writeTimeoutStreak = 0
    }

    /**
     * USB devices the driver table does not list but whose chip vendor we know (FTDI, WCH CH340, Prolific,
     * Silicon Labs): KKL clones and rebadged cables (e.g. an OpenPort 1.3 with its own product id) come with ids
     * nobody listed.
     */
    private fun unknownSerial(usb: UsbManager, known: List<UsbSerialDriver>): List<UsbSerialDriver> {
        val names = known.map { it.device.deviceName }.toSet()
        return usb.deviceList.values.filter { it.deviceName !in names }.mapNotNull { d ->
            runCatching<UsbSerialDriver?> {
                when (d.vendorId) {
                    0x0403 -> FtdiSerialDriver(d)
                    0x1A86 -> com.hoho.android.usbserial.driver.Ch34xSerialDriver(d)
                    0x067B -> com.hoho.android.usbserial.driver.ProlificSerialDriver(d)
                    0x10C4 -> com.hoho.android.usbserial.driver.Cp21xxSerialDriver(d)
                    // not a generic CDC-ACM fallback: a head unit's internal 4G modem looks like one; a CANable by its name only
                    else -> if (com.o2z.subidash.light.ssm.Slcan.matches(d.vendorId, d.productId, runCatching { d.productName }.getOrNull())) CdcAcmSerialDriver(d) else null
                }
            }.getOrNull()?.takeIf { it.ports.isNotEmpty() }
        }
    }

    private fun isOp2(d: UsbSerialDriver) = OpenPort2.matches(d.device.vendorId, d.device.productId)
    /**
     * By its ids, or by its name: an FTDI chip whose product id got wiped to 0000 (seen on an OpenPort 1.3,
     * typical of the FTDI driver "bricking" clone chips) still says "Tactrix OpenPort 1.3" and wants its RTS cleared.
     */
    private fun isOp13(d: UsbSerialDriver) = OpenPort13.matches(d.device.vendorId, d.device.productId) ||
        (d.device.vendorId == OpenPort13.VID && runCatching { d.device.productName }.getOrNull()?.contains("OpenPort 1.3", true) == true)

    /**
     * One plain read of [read]: with [slow] (a cable of one address per request) only what that round asks, the rest
     * as it last read (see [SlowPoll]).
     */
    private suspend fun readPlain(client: SsmClient, read: IntArray, slow: SlowPoll?): ByteArray? {
        if (slow == null) return EcuLink.mutex.withLock { client.read(read) }
        val ask = slow.plan(read)
        // a round lost (the ECU mute, Bluetooth dropped a moment): the next one reads everything, nothing from before it stays
        val got = EcuLink.mutex.withLock { client.read(ask) } ?: return null.also { slow.forget() }
        return slow.fill(read, ask, got)
    }

    /** A head unit's own serial chip (see [UsbPick.isUnitChip]): never taken for a cable, never reset. */
    private fun isUnitChip(d: UsbSerialDriver) = SensorBoxLink.isUnitChip(d)

    /** A USB-CAN stick speaking slcan (CANable): the dash CAN of a sports ECU, not a diagnostic cable. */
    private fun isCanable(d: UsbSerialDriver) = com.o2z.subidash.light.ssm.Slcan.matches(
        d.device.vendorId, d.device.productId, runCatching { d.device.productName }.getOrNull())

    /** [d] is one [pickDriver] may take for [kind]. */
    private fun takes(kind: String, d: UsbSerialDriver): Boolean = when (kind) {
        "op2" -> isOp2(d) || isOp13(d)
        "canable" -> isCanable(d) || (!isOp2(d) && !isOp13(d) && CanLinks.mayProbe(d.device.deviceName))
        "auto" -> true
        else -> !isOp2(d) && !isCanable(d)
    }

    private fun pickDriver(kind: String, drivers: List<UsbSerialDriver>): UsbSerialDriver? = when (kind) {
        // "OpenPort" picked for an OpenPort 1.3: it is a K-line cable like a KKL, just use it as one
        "op2" -> drivers.firstOrNull { isOp2(it) } ?: drivers.firstOrNull { isOp13(it) }
        // the CANable by its ids, else a USB serial chip to ask what CAN protocol it speaks (see CanLinks)
        "canable" -> drivers.firstOrNull { isCanable(it) }
            ?: drivers.firstOrNull { !isOp2(it) && !isOp13(it) && CanLinks.mayProbe(it.device.deviceName) }
        "auto" -> drivers.firstOrNull { isOp2(it) } ?: drivers.firstOrNull { isOp13(it) } ?: drivers.firstOrNull { isCanable(it) } ?: drivers.firstOrNull()
        else -> drivers.firstOrNull { !isOp2(it) && !isCanable(it) }
    }

    private var lastUsbList = ""
    private var lastKept = ""

    /** Every USB device, recognised or not, once per change: shows in a sent log which cable someone has. */
    private fun logUsbDevices(usb: UsbManager, drivers: List<UsbSerialDriver>) {
        val known = drivers.map { it.device.deviceName }.toSet()
        val list = usb.deviceList.values.joinToString("; ") { d ->
            "%04X:%04X %s %s%s".format(
                d.vendorId, d.productId, d.manufacturerName ?: "", d.productName ?: "",
                if (d.deviceName in known) " [serial]" else "",
            ).trim()
        }
        if (list != lastUsbList) {
            lastUsbList = list
            SsmTrace.log("USB: ${list.ifEmpty { "нет устройств" }}")
        }
    }

    /** Demo data instead of a cable; trips, fuel and logs are left alone. */
    private suspend fun demoLoop() {
        // nothing learned from the car carries into the demo, nothing from the demo into the car (see the end)
        guard.reset()
        Repo.checkEngine.value = null // the demo has no codes
        Repo.link.value = LinkState.CONNECTED
        Repo.linkMessage.value = "Демо-данные (без машины)"
        knock.reset(System.currentTimeMillis(), record = false)
        // a trip counted in memory only (never saved), so the fuel screen shows something in the demo
        val demoStart = System.currentTimeMillis()
        var demoTrip = com.o2z.subidash.light.data.Trip(startMs = demoStart, endMs = demoStart, distanceKm = 0.0, fuelL = 0.0)
        var lastDemo = demoStart
        while (scope.isActive && Repo.settings.demo) {
            val now = System.currentTimeMillis()
            val (snap, tcu) = Demo.ecu(now)
            Repo.live.value = snap
            addHistory(snap)
            knock.process(snap, record = false)
            extras(snap, now)
            if (Repo.settings.gearbox != "mt") {
                Repo.tcu.value = lockUp(tcu, snap.rpm, now)
                Repo.tcuStatus.value = "АКПП: демо"
                Repo.tcuHistory.add(tcu)
            }
            val bearing = if ((snap.speedKmh ?: 0) > 3) Demo.bearing(now) else null
            val (lat, lon) = Demo.position(now, (snap.speedKmh ?: 0).toFloat(), bearing)
            Repo.gps.value = GpsFix(
                speedKmh = (snap.speedKmh ?: 0).toFloat(), altitudeM = 195.0, accuracyM = 5f, satellites = 9,
                timeMs = now, bearing = bearing, lat = lat, lon = lon,
                arrivedMs = android.os.SystemClock.elapsedRealtime(),
            )
            val lh = Demo.litersPerHour(snap)
            val v = snap.speedKmh ?: 0
            val tank = Repo.settings.tankL.takeIf { it > 0 } ?: 60.0
            val dtH = (now - lastDemo) / 3_600_000.0
            lastDemo = now
            val km = v * dtH; val l = lh * dtH
            demoTrip = demoTrip.copy(
                endMs = now, distanceKm = demoTrip.distanceKm + km, fuelL = demoTrip.fuelL + l,
                cityKm = demoTrip.cityKm + if (v in 3..59) km else 0.0, cityL = demoTrip.cityL + if (v in 3..59) l else 0.0,
                hwyKm = demoTrip.hwyKm + if (v >= 60) km else 0.0, hwyL = demoTrip.hwyL + if (v >= 60) l else 0.0,
                idleS = demoTrip.idleS + if (v < 3) dtH * 3600 else 0.0, idleL = demoTrip.idleL + if (v < 3) l else 0.0,
                maxRpm = maxOf(demoTrip.maxRpm, snap.rpm ?: 0),
            )
            val left = tank * 0.62
            Repo.trip.value = Repo.trip.value.copy(
                trip = demoTrip, instLh = lh, instKnown = true, instPer100 = if (v >= 5) lh / v * 100 else null, fuelLeftL = left,
                // as with the car: the trip's first minutes (a jam, a hard pull) must not swing the range
                rangeKm = left / FuelCalc.rangePer100(demoTrip, emptyList()) * 100,
            )
            delay(250)
        }
        // demo off: none of its made-up numbers may stay on the screen as if they were the car's
        Repo.live.value = EcuSnapshot()
        Repo.tcu.value = null
        Repo.history.clear()
        Repo.tcuHistory.clear()
        Repo.gps.value = null
        Repo.trip.value = com.o2z.subidash.light.data.TripState()
        Repo.guard.value = GuardState()
        guard.reset()
        RulesHost.restore(this) // this car's own idle samples, not the demo's
        Repo.link.value = LinkState.NO_CABLE
    }

    /**
     * A Bluetooth adapter over the serial port profile: an ELM327 (and clones), or a Multitronics trip computer
     * ([multitronics], or tried when the device does not answer as an ELM327). Returns false if it did not connect.
     */
    @SuppressLint("MissingPermission")
    private suspend fun bluetoothSession(addr: String, label: String, quiet: Boolean = false, multitronics: Boolean = false): Boolean {
        val name = label.ifEmpty { addr }
        if (multitronics) {
            val sock = btSocket(addr, label, quiet) ?: return false
            if (!multitronicsSession(sock, name)) {
                Repo.link.value = LinkState.ERROR
                Repo.linkMessage.value = "$name не отвечает как Multitronics"
            }
            return true
        }
        val sock = btSocket(addr, label, quiet) ?: return false
        Repo.adapterFound.value = "Bluetooth $name → ELM327"
        val elm = closeOnFailure(sock) { connected ->
            Elm327(connected.inputStream, connected.outputStream, connected)
        }
        if (elmSession(elm, "Bluetooth")) return true
        // not an ELM327: perhaps a Multitronics box (on a new connection: the ELM's reset went to it as noise)
        SsmTrace.log("$name: not an ELM327, trying Multitronics")
        val again = btSocket(addr, label, quiet = true) ?: return true
        multitronicsSession(again, name)
        return true
    }

    /** A serial port profile connection to the paired device [addr]; null (with the reason on screen) if none. */
    @SuppressLint("MissingPermission")
    private fun btSocket(addr: String, label: String, quiet: Boolean): android.bluetooth.BluetoothSocket? {
        if (addr.isEmpty()) {
            Repo.link.value = LinkState.NO_CABLE
            Repo.linkMessage.value = "Выберите Bluetooth-адаптер: Настройки → «Машина и адаптер»"
            return null
        }
        if (!btAllowed()) {
            Repo.link.value = LinkState.NO_PERMISSION
            Repo.linkMessage.value = "Нет разрешения на Bluetooth (Настройки → «Машина и адаптер»)"
            return null
        }
        val bt = (getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager).adapter
        if (bt == null || !bt.isEnabled) {
            if (!quiet) {
                Repo.link.value = LinkState.NO_CABLE
                Repo.linkMessage.value = "Bluetooth выключен"
            }
            return null
        }
        val name = label.ifEmpty { addr }
        if (!quiet) Repo.link.value = LinkState.CONNECTING
        Repo.linkMessage.value = "Подключение к $name…"
        SsmTrace.log("=== Bluetooth $name $addr, шина ${Repo.settings.bus}")
        val spp = java.util.UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        val dev = bt.getRemoteDevice(addr)
        runCatching { bt.cancelDiscovery() }
        val sock = runCatching {
            connectCloseable(
                create = { dev.createRfcommSocketToServiceRecord(spp) },
                connect = { it.connect() },
            )
        }.recoverCatching {
            connectCloseable(
                create = { dev.createInsecureRfcommSocketToServiceRecord(spp) },
                connect = { it.connect() },
            )
        }
            .getOrElse { e ->
                SsmTrace.log("bt connect: $e")
                if (!quiet) {
                    Repo.link.value = LinkState.NO_CABLE
                    Repo.linkMessage.value = "Адаптер $name не отвечает (включено зажигание?)"
                }
                return null
            }
        return sock
    }

    /**
     * A Multitronics trip computer (MPC-800) on Bluetooth: it reads the car itself, we ask it for what it read, about
     * five times a second. False if it did not answer as one (the socket is closed either way).
     */
    private suspend fun multitronicsSession(sock: android.bluetooth.BluetoothSocket, name: String): Boolean {
        val box = closeOnFailure(sock) { connected ->
            com.o2z.subidash.light.ssm.MultitronicsBox(connected.inputStream, connected.outputStream)
        }
        val mt = com.o2z.subidash.light.ssm.Multitronics
        try {
            Repo.link.value = LinkState.CONNECTING
            Repo.linkMessage.value = "Подключение к $name (Multitronics)…"
            // its app asks once a second; a box still busy with the noise of an ELM's reset gets a few tries
            val info = (0 until 4).firstNotNullOfOrNull { runCatching { box.request(mt.IDENTIFY, 1200) }.getOrNull()?.let { mt.info(it) } }
                ?: return false
            SsmTrace.log("Multitronics: ${info.model}, «${info.version}», build ${info.build}")
            // the build its app 02.10.2026 is made for: another may lay the values out otherwise
            if (info.build != 83) SsmTrace.log("Multitronics: build ${info.build}, the values are read as for 83")
            runCatching { box.request(mt.clock(), 600) }
            Repo.adapterFound.value = "Bluetooth $name → Multitronics ${info.model}"
            ecuWatch.clear(); tcuWatch.clear()
            Repo.obdMode.value = false
            Repo.ecuInit.value = null; Repo.ecuInitRaw.value = null
            Repo.tcuStatus.value = "АКПП: нет (данные Multitronics)"
            mt.active = true
            val seen = HashSet<String>()
            var failures = 0
            while (scope.isActive && failures < 5 && !Repo.settings.demo && Repo.settings.adapter.let { it == "mt_bt" || it == "auto" || it == "elm_bt" }) {
                val now = System.currentTimeMillis()
                val f = box.request(mt.STATUS, 1000)?.takeIf { mt.isStatus(it) }
                if (f == null) { failures++; tracker.tick(now); continue }
                failures = 0
                val v = mt.values(f, seen)
                mt.publish(v)
                Repo.link.value = LinkState.CONNECTED
                Repo.linkMessage.value = "Multitronics ${info.model} · ${info.version}" + mt.protocol(f).takeIf { it > 0 }?.let { " · протокол $it" }.orEmpty()
                val params = mt.params(v)
                if (Repo.rrAvailable.value != params) Repo.rrAvailable.value = params
                Repo.rrPolled.value = params
                Repo.rrValues.value = mt.extras(v)
                Repo.pollAddresses.value = v.size
                onSnapshot(mt.snapshot(v, now, Repo.settings.tankL), now)
                delay((200 - (System.currentTimeMillis() - now)).coerceAtLeast(0))
            }
            Repo.link.value = LinkState.NO_ECU
            Repo.linkMessage.value = "Multitronics не отвечает"
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SsmTrace.log("Multitronics: $e")
            Repo.link.value = LinkState.ERROR
            Repo.linkMessage.value = "Связь с Multitronics потеряна"
            return true
        } finally {
            mt.reset()
            Repo.rrAvailable.value = emptyList(); Repo.rrPolled.value = emptyList(); Repo.rrValues.value = emptyMap()
            com.o2z.subidash.light.data.RrValueAge.clear(); Repo.rrProvenance.value = emptyMap(); Repo.rrTrustConflicts.value = emptySet()
            logger?.close(); logger = null
            runCatching { sock.close() }
        }
    }

    private fun btAllowed() = Build.VERSION.SDK_INT < 31 ||
        checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /**
     * "Auto" without anything on USB: the chosen Bluetooth adapter, or else any paired device named like an
     * OBD adapter (the one that answers is remembered).
     */
    @SuppressLint("MissingPermission")
    private suspend fun autoBluetooth(): Boolean {
        if (!btAllowed()) return false
        val bt = (getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager).adapter
        if (bt == null || !bt.isEnabled) return false
        // each try pages the adapter, and the radio is shared with what plays music or runs wireless CarPlay
        val now = android.os.SystemClock.elapsedRealtime()
        val pause = Repo.autoBtPause
        if (!pause.due(now)) return false
        val s = Repo.settings
        val connected = if (s.btAddress.isNotEmpty()) bluetoothSession(s.btAddress, s.btName, quiet = true) else {
            val candidates = runCatching { bt.bondedDevices.toList() }.getOrDefault(emptyList())
                .filter { d -> OBD_NAMES.any { (d.name ?: "").uppercase().contains(it) } }
            candidates.any { d ->
                bluetoothSession(d.address, d.name ?: "", quiet = true).also { ok ->
                    if (ok) { s.btAddress = d.address; s.btName = d.name ?: d.address }
                }
            }
        }
        if (connected) pause.reset() else pause.failed(android.os.SystemClock.elapsedRealtime())
        return connected
    }

    /**
     * Wi-Fi ELM327: the head unit joins the adapter's own network, the adapter listens on TCP (192.168.0.10:35000
     * on nearly all of them). The socket is bound to that Wi-Fi, which has no internet and is otherwise skipped
     * by Android. With [explicit] false ("Auto") it is only tried when we are on the adapter's subnet.
     */
    private suspend fun wifiSession(explicit: Boolean): Boolean {
        val (host, port) = Repo.settings.wifiHost.split(':').let { it[0].trim() to (it.getOrNull(1)?.trim()?.toIntOrNull() ?: 35000) }
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        @Suppress("DEPRECATION")
        val wifi = cm.allNetworks.firstOrNull {
            cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true
        }
        if (wifi == null) {
            if (explicit) {
                Repo.link.value = LinkState.NO_CABLE
                Repo.linkMessage.value = "Нет Wi-Fi: подключитесь к сети адаптера (обычно WiFi_OBDII, V-LINK…)"
            }
            return false
        }
        if (!explicit) {
            val prefix = host.substringBeforeLast('.') + "."
            val sameNet = cm.getLinkProperties(wifi)?.linkAddresses?.any { it.address.hostAddress?.startsWith(prefix) == true } == true
            if (!sameNet) return false
        }
        Repo.link.value = LinkState.CONNECTING
        Repo.linkMessage.value = "Подключение к Wi-Fi адаптеру $host:$port…"
        SsmTrace.log("=== Wi-Fi $host:$port, шина ${Repo.settings.bus}")
        val sock = runCatching {
            connectCloseable(
                create = { wifi.socketFactory.createSocket() },
                connect = {
                    it.connect(java.net.InetSocketAddress(host, port), 2000)
                    it.tcpNoDelay = true
                },
            )
        }.getOrElse { e ->
            SsmTrace.log("wifi connect: $e")
            if (explicit) {
                Repo.link.value = LinkState.NO_CABLE
                Repo.linkMessage.value = "Wi-Fi адаптер $host:$port не отвечает"
            }
            return false
        }
        Repo.adapterFound.value = "Wi-Fi $host:$port → ELM327"
        val elm = closeOnFailure(sock) { connected ->
            Elm327(connected.getInputStream(), connected.getOutputStream(), connected)
        }
        elmSession(elm, "Wi-Fi")
        return true
    }

    /**
     * An ELM327 on any link: SSM on the K-line or CAN first, standard OBD-II when the car does not answer SSM.
     * Returns false if the adapter did not answer as an ELM327 at all.
     */
    private suspend fun elmSession(elm: Elm327, via: String): Boolean {
        try {
            try {
                elm.open()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SsmTrace.log("ELM ($via) does not answer: $e")
                Repo.link.value = LinkState.ERROR
                Repo.linkMessage.value = "Адаптер не отвечает как ELM327"
                return false
            }
            SsmTrace.log("ELM ($via): ${elm.version}")
            session(klineListenOnlySupported = false, obd = { ElmObd(elm).takeIf { it.open() } }) { kline ->
                if (kline) ElmKLineTransport(elm).also { it.open() } else ElmCanTransport(elm).also { it.open() }
            }
            return true
        } catch (e: kotlinx.coroutines.CancellationException) {
            SsmTrace.log("polling stopped")
            throw e
        } catch (e: Exception) {
            SsmTrace.log("error: $e")
            Repo.link.value = LinkState.ERROR
            Repo.linkMessage.value = com.o2z.subidash.light.data.Failure.link(e, "Ошибка связи")
            return true
        } finally {
            closePublishedClient()
            elm.close()
            logger?.close(); logger = null
        }
    }

    private fun openOp2(op2: OpenPort2, kline: Boolean): SsmTransport =
        if (kline) Op2KLineTransport(op2).also { it.open() } else Op2CanTransport(op2).also { it.open(Repo.settings.canListen) }

    /** Addresses per request each ECU (by ROM) took this run of the service: kept over reconnects (see SsmClient.presetReadLimit). */
    private val ecuReadLimits = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /**
     * Stream restarts each ECU let pass in silence (see the fast poll in [session]). The ROMs whose stream fell silent
     * twice in a drive are kept in [Settings.fastPollOffRoms] so an app restart inside that drive doesn't try them
     * again; the next drive does.
     */
    private val streamRestarts = StreamRestarts(
        load = { Repo.settings.fastPollOffRoms },
        save = { Repo.settings.fastPollOffRoms = it },
        retries = { Repo.fastPollRetry.value },
    )
    private var fastPollRetrySeen = 0

    /** ECUs (by ROM) that went mute on a plain cable this run of the service: the long gap from the next connection's start (KLineTransport.longGap). */
    private val longGapRoms = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>()) // newKeySet needs API 24

    /** The K-line is another device's (Настройки, «На линии другой прибор»): the transport only listens. */
    private fun syncListenOnly(t: SsmTransport?) {
        val kl = t as? com.o2z.subidash.light.ssm.KLineTransport ?: return
        val shared = Repo.settings.lineShared
        if (kl.listenOnly != shared) { kl.listenOnly = shared; SsmTrace.log("K-line: ${if (shared) "listening only, another device on it" else "ours again"}") }
    }

    /** A plain KKL cable, the engine unit mute on it although the line is live: hold the line low at once. */
    private fun ecuMuteOnLine(t: SsmTransport?) = t is com.o2z.subidash.light.ssm.KklTransport && t.ecuMute()

    /**
     * One adapter session: find the bus the ECU answers on, init it, then poll until the cable or ECU goes away.
     * [open] makes a transport for the K-line (true) or CAN (false). [obd], when the adapter can do it, makes a
     * standard OBD-II link that is tried after a full round of silence on SSM.
     */
    private suspend fun session(
        klineOnly: Boolean = false,
        klineListenOnlySupported: Boolean = true,
        obd: (() -> ObdLink?)? = null,
        open: (Boolean) -> SsmTransport,
    ) {
        val buses = sessionBuses(klineOnly, Repo.settings.bus, Repo.settings.lineShared, klineListenOnlySupported)
        if (buses.isEmpty()) {
            Repo.link.value = LinkState.ERROR
            Repo.linkMessage.value = "ELM327 K-line не поддерживает пассивное чтение при подключённом втором приборе. Выберите CAN или другой адаптер."
            SsmTrace.log("ELM K-line skipped: another tester owns the K-line and ELM has no listen-only mode", keep = true)
            return
        }
        var busIdx = 0
        var lineMode = 0
        var silentRounds = 0
        // the K-line OBD try (its init pulses the line with breaks): when it last ran, and whether this round heard an echo
        var obdTriedMs = 0L
        var echo = false
        // the ECU answered in this session, and the current silent round heard our echo: see the reopen below
        var ecuSpoke = false
        var roundEcho = false
        // silent rounds in a row without our echo: maybe no cable at all but the SensorBox (a Nano's CH340), see below
        var noEchoRounds = 0
        // the K-line already held low once for that silent ECU: the next silent round reopens the cable
        var lineHeldLow = false
        // the polling stopped because the ECU went mute on a live line (KLineTransport.ecuMute): hold it low at once
        var muteHold = false
        var transport: SsmTransport? = null
        var transportKline = true
        val learningDetourHold = LearningDetourHold()
        /**
         * A retired exchange poisons its response stream. Unpublish before close; reopen K-line on the same bus,
         * while retired CAN may fall back to K-line or reopen the adapter in explicit CAN mode.
         */
        suspend fun retireBus(currentClient: SsmClient?): Int? {
            val current = transport ?: return null
            if (!current.retired) return null
            EcuLink.mutex.withLock {
                if (EcuLink.clientOwner === this@EcuService && EcuLink.client === currentClient) {
                    currentClient?.let { EcuLink.retireQueuedClearRequest(it) }
                    EcuLink.client = null
                    EcuLink.clientOwner = null
                }
                runCatching { current.close() }.onFailure { SsmTrace.log("retired transport close: $it") }
            }
            transport = null
            // the index only grows with every silent round (see below): the bus it names is the one it wraps to
            val recoveryIndex = com.o2z.subidash.light.ssm.retiredTransportRecoveryIndex(buses, transportKline, busIdx % buses.size)
            Repo.link.value = LinkState.CONNECTING
            return if (recoveryIndex != null) {
                if (transportKline) {
                    SsmTrace.log("K-line response boundary incomplete: reopening the same bus", keep = true)
                    Repo.linkMessage.value = "Ответ K-line не завершён, переподключаю линию"
                } else {
                    SsmTrace.log("CAN transaction incomplete: switching to K-line", keep = true)
                    Repo.linkMessage.value = "CAN-обмен не завершён, проверяю K-line"
                }
                recoveryIndex
            } else {
                SsmTrace.log("CAN transaction incomplete: reopening adapter before another request", keep = true)
                Repo.linkMessage.value = "CAN-обмен не завершён, переподключаю адаптер"
                -1
            }
        }
        var pendingLearningRecovery: Pair<EcuLink.LearningRecoveryRequest, LearnedValues.Result?>? = null
        /** The session owner alone may change the bus; the original CAN adapter stays physically open. */
        suspend fun retryLearningOnKline(
            currentClient: SsmClient,
            currentInit: EcuInit,
            currentTransport: SsmTransport,
            request: EcuLink.LearningRecoveryRequest,
        ): Pair<Boolean, LearnedValues.Result?> {
            if (!currentTransport.isCan || (currentTransport !is Op2CanTransport && currentTransport !is ElmCanTransport) ||
                currentTransport.retired || buses.none { it } || Repo.settings.lineShared ||
                !sameLearningEcu(request.init, currentInit)) {
                return false to null
            }
            val originalBusIdx = busIdx
            var detourStarted = false
            var temporaryTransport: SsmTransport? = null
            var temporaryClient: SsmClient? = null
            try {
                request.result.ensureActive()
                val ownsClient = EcuLink.mutex.withLock {
                    request.result.ensureActive()
                    if (EcuLink.client !== currentClient) false
                    else {
                        if (EcuLink.clientOwner === this@EcuService && EcuLink.client === currentClient) {
                            EcuLink.retireQueuedClearRequest(currentClient)
                            EcuLink.client = null // a CAN transport has no stream to stop first
                            EcuLink.clientOwner = null
                        }
                        runCatching { currentClient.close() }
                            .onFailure { SsmTrace.log("learning CAN close: $it") }
                        true
                    }
                }
                if (!ownsClient) return false to null
                transport = null
                detourStarted = true
                // The detour holds the adapter for seconds, and CAN is opened anew after it: the last values stay on
                // the dash meanwhile, as with a mute ECU brought back. Said «connecting» without that, two seconds
                // cleared them as a lost link and, with the engine running, could queue an «ECU silent» log upload.
                Repo.linkHoldUntil.value = learningDetourHold.begin(android.os.SystemClock.elapsedRealtime())
                Repo.link.value = LinkState.CONNECTING
                Repo.linkMessage.value = "CAN отказал чтение Learning (NRC 12), пробую K-line"
                SsmTrace.log("learning: explicit CAN NRC 12, opening a temporary K-line session", keep = true)

                request.result.ensureActive()
                if (Repo.settings.lineShared) return true to null
                val openedKline = openLearningRecoveryResource(request.result, { open(true) }) { it.close() }
                temporaryTransport = openedKline
                transport = openedKline
                transportKline = true
                syncListenOnly(openedKline)
                if (openedKline.isCan || openedKline.passive ||
                    (openedKline !is com.o2z.subidash.light.ssm.KLineTransport && Repo.settings.lineShared)) return true to null
                if (openedKline is com.o2z.subidash.light.ssm.KLineTransport && !openedKline.listenOnly) {
                    delay(LISTEN_FIRST_MS)
                }
                val klineClient = SsmClient(openedKline)
                temporaryClient = klineClient
                request.result.ensureActive()
                val rawInit = EcuLink.mutex.withLock {
                    request.result.ensureActive()
                    klineClient.init()
                }
                request.result.ensureActive()
                Repo.linkHoldUntil.value = learningDetourHold.klineReady(android.os.SystemClock.elapsedRealtime())
                val retryInit = rawInit?.let { com.o2z.subidash.light.data.EcuCaps.apply(it) } ?: return true to null
                if (!sameLearningEcu(currentInit, retryInit)) {
                    SsmTrace.log("learning: K-line retry saw a different ECU identity; keeping the CAN snapshot", keep = true)
                    return true to null
                }
                val recovered = EcuLink.mutex.withLock {
                    request.result.ensureActive()
                    EcuLink.client?.takeIf { it !== klineClient }?.let { EcuLink.retireQueuedClearRequest(it) }
                    EcuLink.client = klineClient
                    EcuLink.clientOwner = this@EcuService
                    LearnedValues.read(this@EcuService, klineClient, retryInit, checkCancelled = {
                        request.result.ensureActive()
                        Repo.linkHoldUntil.value = learningDetourHold.klineProgress(android.os.SystemClock.elapsedRealtime())
                    })
                }
                SsmTrace.log("learning: K-line retry finished", keep = true)
                return true to recovered
            } catch (e: kotlinx.coroutines.CancellationException) {
                if (request.result.isCancelled) return detourStarted to null
                throw e
            } catch (e: Exception) {
                SsmTrace.log("learning K-line retry failed: ${e.javaClass.simpleName}")
                return detourStarted to null
            } finally {
                withContext(NonCancellable) {
                    EcuLink.mutex.withLock {
                        if (EcuLink.clientOwner === this@EcuService && EcuLink.client === temporaryClient) {
                            temporaryClient?.let { EcuLink.retireQueuedClearRequest(it) }
                            EcuLink.client = null
                            EcuLink.clientOwner = null
                        }
                        runCatching { temporaryClient?.close() ?: temporaryTransport?.close() }
                            .onFailure { SsmTrace.log("learning K-line close: $it") }
                    }
                }
                if (detourStarted) {
                    if (transport === temporaryTransport) transport = null
                    transportKline = buses.getOrNull(originalBusIdx) ?: false
                    busIdx = originalBusIdx
                    Repo.linkHoldUntil.value = learningDetourHold.beginCanRestore(android.os.SystemClock.elapsedRealtime())
                }
            }
        }
        // demo switched on: leave the car (the demo loop takes over)
        var activeLearningRecovery: EcuLink.LearningRecoveryRequest? = null
        // Keep the initial hard window through the first blocking CAN open/init; refresh only between attempts.
        var canRestoreAttempted = false
        try {
        while (scope.isActive && !Repo.settings.demo && SensorBoxLink.ecuLease?.permitted != false) {
            if (pendingLearningRecovery != null && learningDetourHold.requiresCanRestore && canRestoreAttempted) {
                Repo.linkHoldUntil.value = learningDetourHold.canRestoreProgress(android.os.SystemClock.elapsedRealtime())
            }
            retireBus(EcuLink.client)?.let { nextBus ->
                if (nextBus < 0) return
                busIdx = nextBus
                silentRounds = 0
            }
            val kline = buses[busIdx % buses.size]
            if (transport == null || transportKline != kline) {
                transport?.close()
                transport = null
                val openedTransport = open(kline)
                transport = openedTransport
                transportKline = kline
                syncListenOnly(openedTransport)
                // a laptop or a gauge already polling: heard before our first request, not garbled by it
                if (openedTransport is com.o2z.subidash.light.ssm.KLineTransport && !openedTransport.listenOnly) delay(LISTEN_FIRST_MS)
            }
            val activeTransport = transport ?: continue
            syncListenOnly(activeTransport)
            val client = SsmClient(activeTransport)
            EcuLink.mutex.withLock {
                EcuLink.client?.let { EcuLink.retireQueuedClearRequest(it) }
                EcuLink.client = client
                EcuLink.clientOwner = this@EcuService
            }
            // a laptop already on the line: listen to it before we even say hello
            if (activeTransport.passive) { passiveRound(activeTransport, EcuParams.pollAddresses, emptySet()); continue }
            val answer = try {
                EcuLink.mutex.withLock { client.init() }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val nextBus = retireBus(client) ?: throw e
                if (nextBus < 0) return
                busIdx = nextBus
                silentRounds = 0
                if (pendingLearningRecovery != null) {
                    canRestoreAttempted = true
                    Repo.linkHoldUntil.value = learningDetourHold.canRestoreProgress(android.os.SystemClock.elapsedRealtime())
                }
                continue
            }
            if (pendingLearningRecovery != null) {
                // The first potentially slow CAN open/init has now returned; retries get a shorter refreshed window.
                canRestoreAttempted = true
                    Repo.linkHoldUntil.value = learningDetourHold.canRestoreProgress(android.os.SystemClock.elapsedRealtime())
            }
            if (answer == null && activeTransport.passive) continue
            // no answer to the diagnostics, but the bus talks by itself: show what it says
            if (answer == null && !kline && Repo.settings.canListen && com.o2z.subidash.light.ssm.CanBroadcast.fresh()) {
                canOnlyRound()
                continue
            }
            if (answer == null) {
                Repo.link.value = LinkState.NO_ECU
                // other makes (Nissan Consult, Toyota…) never answer SSM: say so instead of letting them wait
                Repo.linkMessage.value = "ЭБУ не отвечает (${client.transport.name}). Зажигание включено? " +
                    "Приложение работает только с Subaru (протокол SSM)"
                tracker.tick(System.currentTimeMillis())
                // next: other DTR/RTS levels for a cable with a chip inside, else the other bus
                val modes = activeTransport.lineModes
                val roundDone = if (modes > 1) {
                    activeTransport.setLineMode(++lineMode)
                    lineMode % modes == 0
                } else {
                    busIdx++
                    busIdx % buses.size == 0
                }
                if (roundDone) silentRounds++
                val kl = activeTransport as? com.o2z.subidash.light.ssm.KLineTransport
                if (kl?.heardEcho == true) { echo = true; roundEcho = true }
                // no echo round after round: the box loop asks the device whether it is the SensorBox (once per wake)
                if (roundDone && klineOnly) noEchoRounds = if (roundEcho) 0 else noEchoRounds + 1
                if (roundDone && klineOnly && SensorBoxLink.ecuNoEcho(noEchoRounds)) return
                // a KKL cable echoing on a live line, the ECU that spoke a minute ago silent to every request: on a
                // Legacy BP with an FTDI cable it stayed so for minutes and answered at once after the cable was
                // plugged in again. Reopening the USB device alone did not wake it (beta24 logs): the re-plug also leaves the
                // K-line low for seconds (TxD of an unpowered chip at 0), which seems to be what resets the ECU's serial
                // port. So hold the line low the same way first, then, if it is still silent, reopen the cable.
                if (roundDone && klineOnly && ecuSpoke && roundEcho && !lineHeldLow) {
                    lineHeldLow = true
                    Repo.linkMessage.value = "ЭБУ молчит, сбрасываю K-линию…"
                    if (kl?.holdLineLow(2500) == true) {
                        SsmTrace.log("ECU silent while the cable echoes: K-line held low 2.5 s")
                        roundEcho = false
                        kl.heardEcho = false
                        delay(500)
                        continue
                    }
                }
                if (roundDone && klineOnly && ecuSpoke && roundEcho) {
                    SsmTrace.log("ECU silent while the cable echoes: reopening the cable")
                    Repo.linkMessage.value = "ЭБУ молчит, переподключаю кабель…"
                    return
                }
                if (roundDone) roundEcho = false
                // the K-line OBD init (fast and 5-baud, the line pulsed with breaks) only on a live K-line: the cable heard its
                // own SSM requests back (no echo: the ignition off, or not a K-line at all but a head unit's own USB-serial
                // chip, which pulses hung the USB of some units), never for a Subaru that has spoken SSM through this app
                // (its silence is the ignition off), and at most every two minutes
                val obdOk = kl == null || (echo && Repo.settings.lastRomId.isEmpty() && System.currentTimeMillis() - obdTriedMs > 120_000)
                if (roundDone) { kl?.heardEcho = false; if (kl != null && !obdOk) SsmTrace.log("K-line OBD try skipped: echo $echo, SSM car ${Repo.settings.lastRomId.isNotEmpty()}") }
                if (roundDone && obd != null && obdOk && (silentRounds == 1 || silentRounds % 3 == 0)) {
                    if (kl != null) obdTriedMs = System.currentTimeMillis()
                    echo = false
                    // the OBD link sets the adapter up its own way; SSM starts afresh after it
                    EcuLink.mutex.withLock {
                        if (EcuLink.clientOwner === this@EcuService && EcuLink.client === client) {
                            EcuLink.retireQueuedClearRequest(client)
                            EcuLink.client = null
                            EcuLink.clientOwner = null
                        }
                        activeTransport.close()
                    }
                    transport = null
                    Repo.linkMessage.value = "SSM молчит, пробую стандартный OBD-II…"
                    val link = runCatchingExceptCancellation { obd() }.onFailure { SsmTrace.log("obd: $it") }.getOrNull()
                    if (link != null && obdSession(link)) silentRounds = 0
                    continue
                }
                delay(if (roundDone) 3000 else 300)
                continue
            }
            silentRounds = 0
            ecuSpoke = true
            lineHeldLow = false
            Repo.obdMode.value = false
            // with the sensors the driver says this ECU has although its list leaves them out (old JECS)
            val capsSeen = Repo.capsVersion.value
            val init = com.o2z.subidash.light.data.EcuCaps.apply(answer)
            pendingLearningRecovery?.let { (request, recovered) ->
                val sameEcu = restoredLearningCanMatches(activeTransport.isCan, request.init, init)
                if (EcuLink.learningRecovery === request) EcuLink.learningRecovery = null
                request.result.complete(recovered.takeIf { sameEcu })
                SsmTrace.log(if (sameEcu && recovered != null) "learning: original CAN session restored after K-line retry"
                    else "learning: original CAN session was not restored to the same ECU after K-line retry", keep = true)
                pendingLearningRecovery = null
            }
            if (init !== answer) SsmTrace.log("capability bits set by hand: ${com.o2z.subidash.light.data.EcuCaps.forced(init.romId).joinToString(" ") { "${it.first}.${it.second}" }}")
            ecuReadLimits[init.romId]?.let { client.presetReadLimit(it); SsmTrace.log("ECU: reading by ${client.ecuReadLimit}, as learnt earlier") }
            (activeTransport as? com.o2z.subidash.light.ssm.KLineTransport)?.let { kl ->
                if (init.romId in longGapRoms && !kl.longGap) { kl.longGap = true; SsmTrace.log("K-line: the long gap before each request, this ECU went mute earlier") }
            }
            Repo.ecuInitRaw.value = answer
            Repo.ecuInit.value = init
            runCatching { carFromEcu(init.romId) }
            Repo.link.value = LinkState.CONNECTED
            if (learningDetourHold.phase == LearningDetourHold.Phase.CAN_RESTORE) {
                Repo.linkHoldUntil.value = learningDetourHold.complete()
            }
            val car = com.o2z.subidash.light.ssm.EcuIds.car(this, init.romId)
            Repo.linkMessage.value = "ROM ${init.romId}" + (car?.let { " ($it)" } ?: "") + " · ${client.transport.name}"
            RomRaider.load(this)
            RomRaider.siblingOf(init.romId)?.let { SsmTrace.log("no extended parameters for ROM ${init.romId}, using sibling $it") }
            Repo.checkEngine.value = null
            codeWatch.newConnection(System.currentTimeMillis())
            SsmTrace.log("ECU init: SSM ${init.ssmId} ROM ${init.romId} caps ${init.capabilities.toHex(" ")}")
            activeRomId = init.romId
            ecuInitAtMs = android.os.SystemClock.elapsedRealtime()
            // the ECU answered through this cable: whatever timed out before is over
            writeTimeoutStreak = 0
            openDevice?.let { ecuDevices += it }
            guard.romIam = EngineGuard.RomIam()
            val addrs = choosePollAddresses(client, init)
            if (addrs == null) {
                Repo.link.value = LinkState.ERROR
                Repo.linkMessage.value = "ЭБУ ${init.romId} ответил на init, но не отдаёт параметры"
                delay(3000)
                continue
            }
            Repo.pollAddresses.value = addrs.size
            runSuspendCatching { connectChecks(client, init) }
                .onFailure { SsmTrace.log("connect checks: $it") }
            runSuspendCatching { readRomIam(client, init) }
                .onFailure { SsmTrace.log("rom iam: $it") }
            ecuWatch.setup(init)
            tcuWatch.clear()
            // boost once seen on this ROM counts from the start: the boost cards must not leave at every connection
            val ecuSaysTurbo = com.o2z.subidash.light.ssm.EngineId.turbo(this, init, com.o2z.subidash.light.ssm.EngineId.rememberedBoost(this, init))
            Repo.settings.carTurbo = com.o2z.subidash.light.data.HomeLayout.carHasTurbo(true, ecuSaysTurbo, false, false)
            // an engine without a turbo on the untouched factory screen: no empty boost cards
            if (Repo.settings.homeTiles.isEmpty() && !ecuSaysTurbo) {
                Repo.settings.homeTiles = com.o2z.subidash.light.data.HomeLayout.atmoDefault()
            }
            val afSensor = EcuParams.reported(init, EcuParams.AF_SENSOR)
            val skip = EcuParams.unsupported(init, addrs)
            if (skip.isNotEmpty()) SsmTrace.log("not supported by this ECU, ignored: ${skip.joinToString(" ") { "%02X".format(it) }}")
            var failures = 0
            var cycle = 0
            tcuAddrs = null; tcuMisses = 0; tcuAnswered = false; tcuNoFwd = false
            tcuNextTryMs = 0
            SsmTrace.polling = true
            // «fast poll» (K-line): the ECU sends the values by itself, three times as often; off for this connection
            // when it doesn't, and for this ROM when its restarts have fallen silent (see StreamRestarts) or the host
            // kernel errored out on the big stream-init TX earlier in this run (see [usbGuiltyRoms])
            // the Fast Poll switch turned on again: this run's USB blame goes too (the stream restarts' count goes in off())
            Repo.fastPollRetry.value.let { if (it != fastPollRetrySeen) { fastPollRetrySeen = it; usbGuiltyRoms.clear(); streamBlame.clear(); earlyBlame.clear() } }
            val usbGuilty = init.romId in usbGuiltyRoms
            val streamOff = streamRestarts.off(init.romId) || usbGuilty
            var fast = Repo.settings.fastPoll && activeTransport is com.o2z.subidash.light.ssm.KLineTransport && !streamOff
            if (streamOff && Repo.settings.fastPoll) SsmTrace.log(
                if (usbGuilty) "fast poll: off for ROM ${init.romId}, host kernel errored out on stream earlier in this run, plain requests"
                else "fast poll: off for ROM ${init.romId} this drive, its stream restarts fell silent, plain requests"
            )
            val fastFrames = Channel<ByteArray>(Channel.CONFLATED)
            var fastAddrs: IntArray = addrs
            var fastFrameSeen = false
            var fastRun = 0
            var fastTcuMs = 0L
            var fastWatchMs = 0L
            /** Plain requests: the ticked parameters go in the regular read until that is refused (see joinRefused). */
            var joinWatch = true
            var joinRefused = 0
            /** ELM fits one address per request; K-Line uses a hot set plus a bounded rotating slice when Fast Poll is off. */
            val singleAddress = client.transport.maxReadAddrs == 1
            val useSlowPoll = singleAddress || activeTransport is com.o2z.subidash.light.ssm.KLineTransport
            val slowPoll = SlowPoll(slice = if (singleAddress) SlowPoll.SLICE else SlowPoll.KLINE_SLICE)
            var slowTold = false
            var learningRecoveryDone = false
            try { while (scope.isActive && failures < 5 && !Repo.settings.demo && capsSeen == Repo.capsVersion.value &&
                SensorBoxLink.ecuLease?.permitted != false) {
                Repo.rrAgeTick.value = android.os.SystemClock.elapsedRealtime()
                val retiredBus = retireBus(client)
                if (retiredBus != null) {
                    if (retiredBus < 0) return
                    busIdx = retiredBus
                    silentRounds = 0
                    break
                }
                if (pendingLearningRecovery?.first?.result?.isActive == false) {
                    val abandoned = pendingLearningRecovery!!.first
                    if (EcuLink.learningRecovery === abandoned) EcuLink.learningRecovery = null
                    pendingLearningRecovery = null
                }
                if (pendingLearningRecovery == null) {
                    val request = EcuLink.learningRecovery
                    if (request != null) {
                        /** A request this session cannot serve (another ECU, a line that is not ours): answered with nothing. */
                        fun decline() {
                            activeLearningRecovery = request
                            EcuLink.learningRecovery = null
                            request.result.complete(null)
                            activeLearningRecovery = null
                        }
                        when {
                            !request.result.isActive -> EcuLink.learningRecovery = null
                            !request.init.romId.equals(init.romId, true) || !request.init.ssmId.equals(init.ssmId, true) -> decline()
                            activeTransport.passive -> decline()
                            activeTransport is com.o2z.subidash.light.ssm.KLineTransport -> {
                                activeLearningRecovery = request
                                EcuLink.learningRecovery = null
                                val recovered = try {
                                    EcuLink.mutex.withLock {
                                        if (EcuLink.client !== client) null
                                        else LearnedValues.read(this@EcuService, client, init, checkCancelled = { request.result.ensureActive() })
                                    }
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    if (request.result.isCancelled) null else throw e
                                } catch (e: Exception) {
                                    SsmTrace.log("learning K-line retry failed: ${e.javaClass.simpleName}")
                                    null
                                }
                                request.result.complete(recovered)
                                activeLearningRecovery = null
                            }
                            activeTransport.isCan -> {
                                activeLearningRecovery = request
                                val (detoured, recovered) = retryLearningOnKline(client, init, activeTransport, request)
                                if (detoured) {
                                    pendingLearningRecovery = request to recovered
                                    activeLearningRecovery = null
                                    learningRecoveryDone = true
                                    break
                                }
                                EcuLink.learningRecovery = null
                                request.result.complete(recovered)
                                activeLearningRecovery = null
                            }
                            else -> decline()
                        }
                    }
                }
                // «Сбросить ошибки» on the codes screen: the stream stops, the cable does OBD-II mode 04, the session ends and
                // starts SSM afresh (the codes go, the learned values stay: only «Сброс ЭБУ» writes SSM's clear memory)
                val clearAsk = EcuLink.claimClearRequest(client)
                if (clearAsk != null) {
                    var outcome = com.o2z.subidash.light.ui.DtcClearOutcome.NOT_SENT
                    try {
                        SsmTrace.log("clear codes (OBD-II mode 04): SSM paused")
                        Repo.linkMessage.value = "Стираю коды ошибок (OBD-II)…"
                        if (client.streaming) EcuLink.mutex.withLock { runCatchingExceptCancellation { client.stopStream() } }
                        EcuLink.mutex.withLock {
                            if (EcuLink.clientOwner === this@EcuService && EcuLink.client === client) {
                                EcuLink.retireQueuedClearRequest(client)
                                EcuLink.client = null
                                EcuLink.clientOwner = null
                            }
                            activeTransport.close()
                        }
                        outcome = try {
                            obdClearOnce(obd)
                        } catch (cancelled: CancellationException) {
                            outcome = com.o2z.subidash.light.ui.DtcClearOutcome.UNKNOWN
                            throw cancelled
                        }
                    } finally {
                        withContext(NonCancellable) { EcuLink.completeClearRequest(clearAsk, outcome) }
                    }
                    return
                }
                syncListenOnly(activeTransport)
                if (activeTransport.passive) {
                    // the other tester's request has stopped the stream already
                    if (client.streaming) client.stopStream()
                    passiveRound(activeTransport, addrs, skip, afSensor)
                    continue
                }
                if (wasPassive) {
                    wasPassive = false
                    SsmTrace.log("the other tester went quiet: polling again")
                    Repo.linkMessage.value = "ROM ${init.romId} · ${client.transport.name}"
                }
                if (fast && !Repo.settings.fastPoll) { fast = false; EcuLink.mutex.withLock { client.stopStream() } }
                if (fast) {
                    // the ticked parameters ride along in the stream, but each new list is read on its own first:
                    // an address this ECU doesn't know would silence the whole stream, not just them
                    if (ecuWatch.refresh() && client.streaming) EcuLink.mutex.withLock { client.stopStream() }
                    // ticked ones that didn't answer get another try now and then (a manual gearbox never stops the stream)
                    if (client.streaming && !ecuWatch.answers && ecuWatch.addresses.isNotEmpty() &&
                        System.currentTimeMillis() - fastWatchMs > 10_000) EcuLink.mutex.withLock { client.stopStream() }
                    if (!client.streaming) {
                        fastWatchMs = System.currentTimeMillis()
                        // a list already read on its own needs no second read after each transmission request: that
                        // would leave the stream silent for one more request every N × 250 ms
                        if (!ecuWatch.answers) ecuWatch.poll(client)
                        val extra = if (ecuWatch.answers) ecuWatch.addresses.filter { it !in addrs } else emptyList()
                        val room = client.transport.maxReadAddrs - addrs.size
                        if (extra.size > room) SsmTrace.log("fast poll: ${extra.size - room} watched addresses left out")
                        fastAddrs = addrs + extra.take(room.coerceAtLeast(0))
                        while (fastFrames.tryReceive().isSuccess) Unit
                        val read = fastAddrs
                        fastRun = 0
                        // refused (another tester took the line, a list too long): plain requests for this connection,
                        // or the wait below would go round forever with nothing coming
                        if (!EcuLink.mutex.withLock { client.startStream(read) { streamArrivalMs = android.os.SystemClock.elapsedRealtime(); fastFrames.trySend(it) } }) {
                            fast = false
                            SsmTrace.log("fast poll: stream not started, plain requests")
                            continue
                        }
                        streamInitAtMs = android.os.SystemClock.elapsedRealtime()
                    }
                    val raw = withTimeoutOrNull(1500) { fastFrames.receive() }
                    val fastGot = android.os.SystemClock.elapsedRealtime()
                    if (raw != null) { sampleRecvMs = fastGot; sampleReadMs = -1L; sampleQueueMs = if (streamArrivalMs != 0L) fastGot - streamArrivalMs else -1L }
                    val now = System.currentTimeMillis()
                    if (raw == null) {
                        // the cable was taken from us (its connection closed): nothing more will come
                        if (SensorBoxLink.ecuLease?.permitted == false) break
                        // stopped by another request in between (trouble codes, a write): start it again
                        if (!client.streaming) continue
                        EcuLink.mutex.withLock { client.stopStream() }
                        streamInitAtMs = 0L
                        // no answers, or one or two as to a plain request: this ECU doesn't stream. One that has streamed
                        // in this connection does: its silence now is the ECU's, not the stream's (an alps unit lost
                        // the stream for the connection this way, the ECU mute a moment)
                        if (fastRun < 3 && !fastFrameSeen) {
                            fast = false
                            SsmTrace.log("fast poll: no stream from this ECU ($fastRun answers), plain requests")
                        } else {
                            // silent right after a restart (the transmission read in between): see StreamRestarts
                            val ignored = (activeTransport as? com.o2z.subidash.light.ssm.KLineTransport)?.ignoredRequests ?: 0
                            val n = streamRestarts.silent(init.romId, fastRun, fastFrameSeen, ignored)
                            if (n >= StreamRestarts.MAX) {
                                fast = false
                                SsmTrace.log("fast poll: the ECU fell silent on a stream restart again, plain requests for ROM ${init.romId} this drive")
                            } else if (n > 0) SsmTrace.log("fast poll: the ECU fell silent on a stream restart, transmission every " +
                                "${streamRestarts.tcuGapMs(init.romId, Repo.settings.tcuEvery) / 1000} s")
                            failures++
                            tracker.tick(now)
                            if (ecuMuteOnLine(activeTransport)) { muteHold = true; break }
                        }
                        continue
                    }
                    failures = 0
                    if (++fastRun == 1) streamRestarts.streamed(init.romId)
                    streamInitAtMs = 0L
                    if (!fastFrameSeen) { fastFrameSeen = true; SsmTrace.log("fast poll: ${fastAddrs.size} addresses") }
                    if (cycle == 0) logFirstRead(addrs, raw)
                    var snap = EcuParams.decode(fastAddrs, raw, now, skip)
                    if (!afSensor) snap = snap.copy(lambda = null)
                    ecuWatch.take(fastAddrs, raw)
                    onSnapshot(snap, now)
                    cycle++
                    // the transmission in between; its request stops the stream, the next round starts it again. The gap
                    // counts from the end of the last one, so the stream always runs [fastTcuGapMs] in between
                    if (Repo.settings.gearbox != "mt" && now - fastTcuMs >= streamRestarts.tcuGapMs(init.romId, Repo.settings.tcuEvery)) {
                        pollTcu(client, now)
                        fastTcuMs = System.currentTimeMillis()
                    }
                    checkCodes(now)
                    continue
                }
                // the ticked parameters that answered on their own ride in the same request, as in the stream: read
                // apart, they were a request later than the regular values (load_grev and P200 differed in the log)
                ecuWatch.refresh()
                val extra = if (joinWatch && ecuWatch.answers) ecuWatch.addresses.filter { it !in addrs }.toIntArray() else IntArray(0)
                var read = addrs + extra
                val readStart = android.os.SystemClock.elapsedRealtime()
                if (useSlowPoll) {
                    val internalParams = if (singleAddress) guard.pedalRoles() else ecuWatch.params.filter { it.id in Repo.internalWatch.value }
                    slowPoll.alsoEvery = ecuWatch.addressesOf(internalParams).toSet()
                }
                var raw = readPlain(client, read, if (useSlowPoll) slowPoll else null)
                if (raw == null && extra.isNotEmpty() && !activeTransport.passive) {
                    read = addrs
                    raw = readPlain(client, read, if (useSlowPoll) slowPoll else null)
                    // refused together only when the regular ones then answer on their own, twice running: one lost
                    // answer, or the ECU going mute, read the ticked ones apart for good on a Legacy BP and an alps unit
                    if (raw != null && ++joinRefused >= 2) {
                        joinWatch = false
                        SsmTrace.log("watched addresses refused together with the regular ones: read apart")
                    }
                } else if (raw != null && extra.isNotEmpty()) joinRefused = 0
                val plainGot = android.os.SystemClock.elapsedRealtime()
                if (raw != null) { sampleRecvMs = plainGot; sampleQueueMs = -1L; sampleReadMs = plainGot - readStart }
                val now = System.currentTimeMillis()
                if (raw == null && activeTransport.passive) continue
                if (raw == null) {
                    failures++
                    tracker.tick(now)
                    if (ecuMuteOnLine(activeTransport)) { muteHold = true; break }
                    continue
                }
                failures = 0
                if (cycle == 0) logFirstRead(addrs, raw)
                if (useSlowPoll && !slowTold && slowPoll.rounds(read) > 1) {
                    slowTold = true
                    val every = read.distinct().count { slowPoll.everyRound(it) }
                    SsmTrace.log("plain poll: $every priority/internal addresses every round, the other ${read.distinct().size - every} " +
                        "in a rotating slice (all of them every ${slowPoll.rounds(read)} rounds)")
                }
                val freshAddresses = if (useSlowPoll) slowPoll.askedLast.toSet() else read.toSet()
                val readAges = if (useSlowPoll) slowPoll.ages(read) else null
                val expectedAgeMs = if (useSlowPoll) slowPoll.expectedAgeMs(read)
                    else com.o2z.subidash.light.data.RrValueAge.DEFAULT_VALUE_OLD_MS
                var snap = EcuParams.decode(read, raw, now, skip, readAges)
                // SSM answers any address; an A/F byte from an ECU without the wideband sensor would fake
                // "enrichment" in the fuel calculation
                if (!afSensor) snap = snap.copy(lambda = null)
                if (read.size > addrs.size) ecuWatch.take(read, raw, freshAddresses, expectedAgeMs)
                else ecuWatch.pollAlongside(client, read, raw, freshAddresses, expectedAgeMs)
                onSnapshot(snap, now)
                // a short round of a slow cable (see SlowPoll) is not a whole one: the transmission about as often as before
                val tcuEvery = Repo.settings.tcuEvery.coerceAtLeast(1) * (if (useSlowPoll) slowPoll.shortRounds(read) else 1)
                if (++cycle % tcuEvery == 0 && Repo.settings.gearbox != "mt") pollTcu(client, now)
                checkCodes(now)
            } } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val nextBus = retireBus(client) ?: throw e
                if (nextBus < 0) return
                busIdx = nextBus
                silentRounds = 0
            } finally {
                // the ECU would go on sending to nobody; whoever comes next starts from a quiet line (a cable taken
                // from us has no line left to quiet)
                if (client.streaming && SensorBoxLink.ecuLease?.permitted != false) runCatchingExceptCancellation { client.stopStream() }
                // 0: never learnt, or proven wrong by a longer answer (SsmClient.proven)
                if (client.ecuReadLimit > 0) ecuReadLimits[init.romId] = client.ecuReadLimit else ecuReadLimits.remove(init.romId)
                if ((activeTransport as? com.o2z.subidash.light.ssm.KLineTransport)?.longGap == true) longGapRoms += init.romId
            }
            SsmTrace.polling = false
            if (learningRecoveryDone) continue
            if (capsSeen != Repo.capsVersion.value) {
                SsmTrace.log("capability bits changed: connecting again")
                continue
            }
            if (SensorBoxLink.ecuLease?.permitted == false) {
                SsmTrace.log("the USB device went to the wideband: polling stopped")
                logger?.close(); logger = null
                continue
            }
            SsmTrace.keepPollTail(12)
            SsmTrace.log("ECU silent, polling stopped")
            // the hold and the init that follows take about 3.5 s (Серёга's Legacy BP on beta11: mute every 20 s to 3 min,
            // back each time): the last values stay meanwhile instead of dashes and a gap in every graph
            if (muteHold) Repo.linkHoldUntil.value = android.os.SystemClock.elapsedRealtime() + com.o2z.subidash.light.data.LINK_RECOVERY_MS
            Repo.link.value = LinkState.NO_ECU
            Repo.linkMessage.value = "Связь с ЭБУ потеряна"
            logger?.close(); logger = null
            // mute on a live line: the K-line held low now, not after five silent cycles and a round of DTR/RTS levels
            // (a Legacy BP lost 30 s each time, answering only once the line had been low; the cable just worked, so
            // its levels are right). Still silent after it: the round below, with its own hold and the reopen
            if (muteHold) {
                muteHold = false
                Repo.linkMessage.value = "ЭБУ молчит, сбрасываю K-линию…"
                val kl = activeTransport as? com.o2z.subidash.light.ssm.KLineTransport
                if (kl?.holdLineLow(2500) == true) {
                    SsmTrace.log("ECU mute while the cable echoes: K-line held low 2.5 s at once")
                    kl.heardEcho = false
                    delay(500)
                }
            }
        }
        } finally {
            withContext(NonCancellable) {
                if (learningDetourHold.phase == LearningDetourHold.Phase.KLINE ||
                    learningDetourHold.phase == LearningDetourHold.Phase.CAN_RESTORE) {
                    Repo.linkHoldUntil.value = learningDetourHold.fail(android.os.SystemClock.elapsedRealtime())
                }
                EcuLink.mutex.withLock {
                    EcuLink.client?.takeIf { EcuLink.clientOwner === this@EcuService }
                        ?.let { EcuLink.retireQueuedClearRequest(it) }
                    val pending = pendingLearningRecovery
                    val active = activeLearningRecovery
                    val queued = EcuLink.learningRecovery
                    EcuLink.learningRecovery = null
                    // A K-line snapshot is published only after the original session reopens and the same ECU is verified.
                    completeLearningRecoveryRequests(pending?.first, active, queued)
                }
            }
        }
    }

    private var wasPassive = false
    private var wasShared = false

    /** What the ECU really sends for the values some early ECUs lack (MAF, throttle, injection), skipped or not. */
    private fun logFirstRead(addrs: IntArray, raw: ByteArray) {
        val probe = intArrayOf(EcuParams.MAF_H, EcuParams.MAF_L, EcuParams.THROTTLE, EcuParams.INJ_PW)
        SsmTrace.log("first read, raw: " + probe.joinToString(" ") { a ->
            val i = addrs.indexOf(a)
            "%02X=%s".format(a, if (i in raw.indices) "%02X".format(raw[i].toInt() and 0xFF) else "--")
        })
    }

    /** Only listening to CAN: no unit answers the diagnostics, the values come from what is broadcast. */
    private suspend fun canOnlyRound() {
        Repo.link.value = LinkState.CONNECTED
        Repo.linkMessage.value = "Слушаю CAN без диагностики: видно кадров ${com.o2z.subidash.light.ssm.CanBroadcast.idsSeen}"
        val now = System.currentTimeMillis()
        onSnapshot(com.o2z.subidash.light.ssm.CanBroadcast.snapshot(now), now)
        delay(250)
    }

    /**
     * «Тихий режим»: another tester (a laptop on a second cable) polls the ECU, so we keep quiet and take the values
     * it gets. Only what it asks for comes through; the rest stays empty until the line is ours again.
     */
    private suspend fun passiveRound(transport: com.o2z.subidash.light.ssm.SsmTransport, addrs: IntArray, skip: Set<Int>, afSensor: Boolean = true) {
        // by the setting: the other device (a Blitz and the like) is always there, asking or not
        val shared = (transport as? com.o2z.subidash.light.ssm.KLineTransport)?.listenOnly == true
        if (!wasPassive || shared != wasShared) {
            wasPassive = true
            wasShared = shared
            Repo.link.value = LinkState.CONNECTED
            Repo.linkMessage.value = if (shared) "K-линия занята другим прибором: только слушаю, показываю то, что спрашивает он"
                else "Тихий режим: на K-линии второй диагност (ноутбук). Не мешаю ему, читаю то, что он спрашивает"
            SsmTrace.log(if (shared) "passive: listening only (another device on the line, by the setting)" else "passive: another tester polls the ECU")
        }
        val got = transport.sniffed(addrs, 1500)
        val now = System.currentTimeMillis()
        if (got != null) {
            var snap = EcuParams.decode(got.first, got.second, now, skip)
            if (!afSensor) snap = snap.copy(lambda = null)
            onSnapshot(snap, now)
        } else tracker.tick(now)
        delay(250)
    }

    /** Everything a fresh sample feeds: live values, charts, battery, trip and fuel, knock, CSV log. */
    private var historyMs = 0L

    /**
     * The charts' last minute: a point per ~250 ms, as the plain polling gives, kept by time. The fast poll's 12
     * samples a second would triple what every chart draws on each new sample.
     */
    private fun addHistory(snap: EcuSnapshot) {
        val t = snap.timeMs
        if (historyMs != 0L && t - historyMs in 0 until HISTORY_STEP_MS) return
        historyMs = t
        Repo.history.add(snap)
    }

    private fun onSnapshot(raw0: EcuSnapshot, now: Long) {
        // what the CAN bus broadcasts fills what the diagnostics did not give
        val raw = if (Repo.settings.canListen) com.o2z.subidash.light.ssm.CanBroadcast.fill(raw0, now) else raw0
        // the own CAN channels heard on the same bus: read like the ticked parameters (a CANable session has them already)
        if (Repo.settings.canListen && !com.o2z.subidash.light.data.CanEcu.active) Repo.rrValues.value = com.o2z.subidash.light.data.CanChannels.withValues(Repo.rrValues.value, now)
        // K-Line SlowPoll keeps the last bytes for its rotating set; discard them once their own read age expires.
        val standard = raw.withoutOldValues()
        guard.observeRomTrust(standard, android.os.SystemClock.elapsedRealtime())
        val read = guard.withDirectMap(standard)
        val snap = read.saneMaf(com.o2z.subidash.light.data.Scales.maf.top.value)
        if (snap !== read && !mafDropLogged) {
            mafDropLogged = true
            SsmTrace.log("MAF %.2f g/s at %s rpm is impossible, ignored".format(read.mafGs, read.rpm))
        }
        // the age of this sample: from its reading (or the stream frame's taking) to the value going out
        if (sampleRecvMs != 0L) {
            val pub = android.os.SystemClock.elapsedRealtime()
            sampleAge.add(pub, pub - sampleRecvMs, sampleQueueMs, sampleReadMs)
            sampleRecvMs = 0L
        }
        Repo.live.value = snap
        // after the value is out: the watch takes the speed and the voltage of this very sample, not the last one
        sampleGaps.tick(android.os.SystemClock.elapsedRealtime())
        addHistory(snap)
        battery.process(snap)
        // the Link demo's made-up drive is no trip of this car (as the regular demo's isn't)
        if (!Repo.linkDemo.value) tracker.process(snap, Repo.gps.value) // first: a new trip clears the knock events
        com.o2z.subidash.light.data.Scales.process(snap)
        knock.process(snap)
        extras(snap, now)
        val engineRuns = (snap.rpm ?: 0) > 0
        // the record button's hold goes with the engine: the next drive is recorded as usual
        if (!engineRuns && Repo.logCtl.value != com.o2z.subidash.light.data.LogCtl.AUTO) Repo.logCtl.value = com.o2z.subidash.light.data.LogCtl.AUTO
        if (Repo.settings.logEnabled && engineRuns && !Repo.linkDemo.value) {
            when (Repo.logCtl.value) {
                // stopped by the driver: the file is closed and stays so until «Начать запись» or the next drive
                com.o2z.subidash.light.data.LogCtl.STOPPED -> if (logger != null) { logger?.close(); logger = null; Repo.logFile.value = null }
                // held: nothing is written, the file stays open and what is in it is on the disk
                com.o2z.subidash.light.data.LogCtl.PAUSED -> logger?.flush()
                com.o2z.subidash.light.data.LogCtl.AUTO -> {
                    // the ticked parameters are extra columns: a new file when the choice changes
                    val extras = LogColumns.extras(Repo.rrPolled.value, guard.roleIds(), Repo.internalWatch.value, Repo.settings.watchIds)
                    val extraProvenance = extras.map { p ->
                        if (p.target == 2) tcuWatch.provenanceFor(p) else ecuWatch.provenanceFor(p)
                    }
                    val endpointIdentities = buildMap {
                        ecuWatch.catalogIdentity()?.let { put("ECU", it) }
                        tcuWatch.catalogIdentity()?.let { put("TCU", it) }
                    }
                    if (logger != null && (logger?.extras != extras || logger?.provenance != extraProvenance || logger?.endpointIdentities != endpointIdentities ||
                            logger?.columns?.map { it.key } != LogColumns.enabled().map { it.key })) {
                        logger?.close(); logger = null
                    }
                    val l = logger ?: run {
                        // the car's own folder: its ECU's ROM ID goes to the first line of the file, with the VIN when there is one
                        val rom = Repo.ecuInit.value?.romId
                        CsvLogger(this, extras, rom, Repo.vin.value.ifEmpty { null },
                            rom?.let { com.o2z.subidash.light.ssm.EcuIds.car(this, it) }, Repo.settings.gearbox, extraProvenance, endpointIdentities)
                    }.also { logger = it; Repo.logFile.value = it.file.name }
                    val rrFresh = com.o2z.subidash.light.data.RrValueAge.fresh(Repo.rrValues.value)
                        .filterKeys { it !in Repo.rrTrustConflicts.value }
                    l.write(snap, Repo.gps.value, Repo.trip.value.instLh, Repo.tcu.value, rrFresh)
                }
            }
        } else if (logger != null && !engineRuns) {
            logger?.close(); logger = null; Repo.logFile.value = null
        }
        updateNotification()
    }

    /**
     * The car is what its ECU says, nothing to set by hand: another ROM than last time is another car (fresh
     * boost, MAF and load scales), and the 3D car on the home screen follows it unless the driver chose one.
     */
    private fun carFromEcu(romId: String) {
        val s = Repo.settings
        if (s.lastRomId.isNotEmpty() && s.lastRomId != romId) {
            // another car: its own scales, IAM, usual boost and idle history
            com.o2z.subidash.light.data.Scales.reset()
            RulesHost.forgetCar(this)
            guard.reset()
        }
        s.lastRomId = romId
        val known = com.o2z.subidash.light.ssm.EcuIds.car(this, romId)
        // the gear guess picks its gearbox table by the car, the fuel count without a MAF its cylinders by the engine
        Gears.car = known
        FuelCalc.cylinders = (known?.let { com.o2z.subidash.light.ssm.EngineId.fromCar(it) } ?: com.o2z.subidash.light.ssm.EngineId.fromRomId(romId))?.cylinders ?: 4
        if (known == null) return
        Repo.carVersion.value++
    }

    /**
     * The head unit still on long after the ignition went off (the ECU silent after a drive, the screen awake):
     * an ACC wire on constant 12 V or a unit that never sleeps empties the battery overnight. Said at 10 and 60 min.
     */
    private suspend fun headUnitWatch() {
        var ranMs = 0L
        var silentSince = 0L
        var said = 0
        val pm = getSystemService(android.os.PowerManager::class.java)
        var lastTick = android.os.SystemClock.elapsedRealtime()
        while (scope.isActive) {
            delay(30_000)
            // awake time only: a unit that went to sleep after the drive did right, and the hours it slept are no
            // «on without the ECU» (1.0-beta4 said «842 min» on waking up from a night's sleep)
            val now = android.os.SystemClock.uptimeMillis()
            val tick = android.os.SystemClock.elapsedRealtime()
            val slept = tick - lastTick > 5 * 60_000L
            lastTick = tick
            if (slept) { ranMs = 0L; silentSince = 0L; said = 0; continue }
            if (Repo.settings.demo) { ranMs = 0L; silentSince = 0L; said = 0; continue } // the demo's engine is no drive
            if (Repo.link.value == LinkState.CONNECTED) {
                if ((Repo.live.value.rpm ?: 0) > 400) ranMs = now
                silentSince = 0L; said = 0
                continue
            }
            if (ranMs == 0L || Repo.settings.demo || !Repo.settings.feature("battAlert")) continue
            if (silentSince == 0L) silentSince = now
            val off = (now - silentSince) / 60_000L
            if (pm?.isInteractive != true) continue
            if ((said == 0 && off >= 10) || (said == 1 && off >= 60)) {
                said++
                Alerts.raise("headUnitOn", "Связи с ЭБУ нет уже $off мин, а магнитола работает. Если зажигание выключено, она разряжает аккумулятор: " +
                    "за ночь он может сесть так, что машина не заведётся. Проверьте, что провод ACC отключается вместе с ключом", Alerts.Level.WARN, 30 * 60_000L)
            }
        }
    }

    /** Engine guard and G-meter: everything that only reads the samples. */
    private fun extras(snap: EcuSnapshot, now: Long) {
        runCatching { guard.process(snap, Repo.tcu.value, now) }.onFailure { SsmTrace.log("guard: $it") }
        val s = Repo.settings
        if (s.feature("motion")) runCatching { Motion.process(snap, Repo.gps.value, now) }
    }

    /**
     * A CANable on the dash CAN of a sports ECU (Link G4X…): nothing is asked, the ECU streams by itself. The Link's
     * Dash2Pro or Generic Dash is found on its own; anything else is read with the driver's own CAN channels.
     */
    private suspend fun canableSession(port: UsbSerialPort) {
        // «Подобрать скорость» (the CAN wizard): listen-only at each speed before the session opens the bus
        if (com.o2z.subidash.light.ssm.CanBaudProbe.requested) {
            Repo.link.value = LinkState.CONNECTING
            Repo.linkMessage.value = "CANable: подбираю скорость шины (только приём)"
            com.o2z.subidash.light.ssm.CanBaudProbe.runOn(port) { Repo.settings.canKbit = it }
        }
        val kbit = Repo.settings.canKbit
        // normal mode on a sports ECU's dash CAN (it may be the only node to ACK the stream), listen-only on the car's bus
        val listenOnly = com.o2z.subidash.light.data.CanConfig.slcanListenOnly()
        val bus = com.o2z.subidash.light.ssm.SlcanPort(port)
        if (!bus.open(kbit, listenOnly)) {
            Repo.link.value = LinkState.NO_ECU
            Repo.linkMessage.value = "CANable не включил режим «только приём»: шина машины не открыта. Обновите прошивку slcan или выключите этот режим в мастере CAN"
            SsmTrace.log("CANable: listen-only refused")
            delay(5000)
            return
        }
        SsmTrace.log("CANable: bus open at $kbit kbit/s" + if (listenOnly) ", listen-only" else "")
        canSession(bus, kbit) {
            Repo.settings.canKbit == kbit && com.o2z.subidash.light.data.CanConfig.slcanListenOnly() == listenOnly && !com.o2z.subidash.light.ssm.CanBaudProbe.requested
        }
    }

    /**
     * The CAN adapter on a USB serial chip (an Arduino or ESP32 with RealDash CAN, an ESP32RET, an slcan clone): its
     * protocol picked, remembered or asked for, then the same session as the CANable's.
     */
    private suspend fun canUsbSession(port: UsbSerialPort, driver: UsbSerialDriver, id: String) {
        val sig = com.o2z.subidash.light.data.CanConfig.signature()
        Repo.link.value = LinkState.CONNECTING
        Repo.linkMessage.value = "USB $id: узнаю протокол CAN-адаптера…"
        val serial = UsbDeviceRegistry.serial(driver.device)?.takeIf { it.isNotBlank() }?.let { "/$it" }.orEmpty()
        // an slcan adapter may find the speed first (the CAN wizard's probe): the one it opened at is in the settings then
        val bus = CanLinks.openUsb(port, driver.device.deviceName, id + serial, Repo.settings.canKbit)
        val kbit = Repo.settings.canKbit
        if (bus == null) {
            Repo.link.value = LinkState.ERROR
            Repo.linkMessage.value = if (CanLinks.lastNote.isNotEmpty()) "USB $id → ${CanLinks.lastNote}"
                else "USB $id не ответил как CAN-адаптер (RealDash CAN, GVRET, slcan). RealDash-адаптер молчит, " +
                    "пока на шине нет кадров: включите зажигание или выберите протокол вручную"
            delay(2000)
            return
        }
        Repo.adapterFound.value = "USB $id → ${CanLinks.lastNote}"
        SsmTrace.log("CAN ${bus.title} on USB $id at $kbit kbit/s")
        canSession(bus, kbit) {
            Repo.settings.canKbit == kbit && com.o2z.subidash.light.data.CanConfig.signature() == sig && !com.o2z.subidash.light.ssm.CanBaudProbe.requested
        }
    }

    /** The CAN adapter on Bluetooth (SPP or BLE UART) or Wi-Fi (TCP, GVRET's port 23 by default, found by mDNS). */
    private suspend fun canRemoteSession() {
        val cfg = com.o2z.subidash.light.data.CanConfig
        val sig = cfg.signature()
        Repo.link.value = LinkState.CONNECTING
        val link = if (cfg.transport == "bt") {
            if (cfg.btAddress.isEmpty()) {
                Repo.link.value = LinkState.NO_CABLE
                Repo.linkMessage.value = "Выберите Bluetooth CAN-адаптер: Настройки → «Машина и адаптер»"
                return
            }
            if (!btAllowed()) {
                Repo.link.value = LinkState.NO_PERMISSION
                Repo.linkMessage.value = "Нет разрешения на Bluetooth (Настройки → «Машина и адаптер»)"
                return
            }
            Repo.linkMessage.value = "Подключение к ${cfg.btName.ifEmpty { cfg.btAddress }}…"
            CanLinks.bluetooth(this, cfg.btAddress) { btSocket(cfg.btAddress, cfg.btName, quiet = true) }
        } else {
            val target = CanLinks.hostPort(cfg.tcpHost)
                ?: CanLinks.discover(this, 3000).firstOrNull()?.let { CanLinks.hostPort(it.second) }
                ?: CanLinks.hostPort(CanLinks.DEFAULT_TCP)!!
            Repo.linkMessage.value = "Подключение к CAN-адаптеру ${target.first}:${target.second}…"
            CanLinks.tcp(this, target.first, target.second)
        }
        if (link == null) {
            Repo.link.value = LinkState.NO_CABLE
            Repo.linkMessage.value = if (cfg.transport == "bt") "Bluetooth CAN-адаптер не отвечает (включено питание? не занят другим приложением?)"
                else "Wi-Fi CAN-адаптер не отвечает: магнитола в его сети? Адрес в настройках верный?"
            return
        }
        try {
            val order = if (cfg.transport == "tcp") listOf("gvret", "realdash", "slcan") else listOf("realdash", "gvret", "slcan")
            val bus = CanLinks.openRemote(link, Repo.settings.canKbit, order)
            // the speed the adapter was opened at (an slcan one may have found it by the wizard's probe)
            val kbit = Repo.settings.canKbit
            if (bus == null) {
                Repo.link.value = LinkState.ERROR
                Repo.linkMessage.value = if (CanLinks.lastNote.startsWith("slcan:")) "${link.label} → ${CanLinks.lastNote}"
                    else "${link.label}: не похоже на CAN-адаптер (RealDash CAN, GVRET, slcan). " +
                        "RealDash-адаптер молчит, пока на шине нет кадров: включите зажигание или выберите протокол вручную"
                return
            }
            Repo.adapterFound.value = "${link.label} → ${bus.title} (${CanLinks.lastNote})"
            SsmTrace.log("CAN ${bus.title} on ${link.label} at $kbit kbit/s")
            canSession(bus, kbit) {
                Repo.settings.adapter == "canable" && Repo.settings.canKbit == kbit && cfg.signature() == sig && !com.o2z.subidash.light.ssm.CanBaudProbe.requested
            }
        } finally {
            runCatching { link.close() }
        }
    }

    /**
     * The SensorBox's own CAN (an ESP32-S3 with a transceiver) in place of a CANable: the same session, the frames
     * come through [SensorBoxLink]'s connection to the box. Its speed and mode are the box's settings («Датчики и экраны», CAN-шина).
     */
    private suspend fun boxCanSession() {
        val kbit = com.o2z.subidash.light.data.BoxCan.cfg.value.kbit
        SsmTrace.log("SensorBox CAN: session at $kbit kbit/s")
        // the box takes the speed it is set to: the wizard's speed probe is for slcan adapters
        com.o2z.subidash.light.ssm.CanBaudProbe.unsupported("SensorBox")
        com.o2z.subidash.light.data.BoxCanBus.Source().use { bus ->
            canSession(bus, kbit) {
                Repo.settings.adapter == "canable" && com.o2z.subidash.light.data.BoxCanBus.available() && com.o2z.subidash.light.data.BoxCan.cfg.value.kbit == kbit &&
                    !com.o2z.subidash.light.ssm.CanBaudProbe.requested
            }
        }
    }

    /**
     * The frames of [bus] (a CANable, a RealDash CAN or GVRET device, the SensorBox or the Link demo) through the Link's
     * decoding, while [on]. The status line names the adapter by its [com.o2z.subidash.light.ssm.CanSource.title].
     */
    private suspend fun canSession(bus: com.o2z.subidash.light.ssm.CanSource, kbit: Int, on: () -> Boolean) {
        val link = com.o2z.subidash.light.ssm.LinkDash
        link.reset()
        com.o2z.subidash.light.ssm.CanMonitor.clear()
        com.o2z.subidash.light.data.CanChannels.clearValues()
        com.o2z.subidash.light.data.CanEcu.reset()
        com.o2z.subidash.light.data.CanEcu.active = true
        // the Link car is a car of its own: switching to it (or back to the stock ECU) starts its scales, usual boost
        // and idle history afresh, as another ROM does
        runCatching { carFromEcu("LINK") }
        Repo.settings.carTurbo = com.o2z.subidash.light.data.HomeLayout.carHasTurbo(false, false, true, Repo.settings.linkTurbo)
        // the untouched factory screen: the cards a Link fills, not the stock ECU's it leaves empty
        if (Repo.settings.homeTiles.isEmpty()) Repo.settings.homeTiles = com.o2z.subidash.light.data.HomeLayout.linkDefault()
        ecuWatch.clear(); tcuWatch.clear()
        Repo.obdMode.value = false
        Repo.ecuInit.value = null; Repo.ecuInitRaw.value = null
        Repo.tcuStatus.value = "АКПП: нет (спортивный ЭБУ по CAN)"
        Repo.link.value = LinkState.CONNECTING
        val name = bus.title
        Repo.linkMessage.value = "$name: шина $kbit кбит открыта, жду кадры"
        // the one adapter the transmit gate may write to while this session runs
        com.o2z.subidash.light.ssm.CanTx.attach(bus)
        var lastFrame = System.currentTimeMillis()
        var lastSample = 0L
        var linkLogged = false
        var limitsLogged = emptyList<String>()
        try {
            while (scope.isActive && !Repo.settings.demo && on() && SensorBoxLink.ecuLease?.permitted != false) {
                val frames = bus.read(100)
                val now = System.currentTimeMillis()
                for (f in frames) com.o2z.subidash.light.ssm.CanBus.dispatch(f, now, link = true)
                if (frames.isNotEmpty()) lastFrame = now
                if (now - lastSample < 200) continue
                lastSample = now
                // a sports ECU says how many by itself, in its stream: no request
                com.o2z.subidash.light.data.CanEcu.values()["${com.o2z.subidash.light.data.CanEcu.PREFIX}FAULTS"]?.toInt()?.let { n ->
                    if (Repo.checkEngine.value?.engine != n) Repo.checkEngine.value = CheckEngine(engine = n)
                }
                if (now - lastFrame > 3000) {
                    Repo.link.value = LinkState.NO_ECU
                    Repo.linkMessage.value = "$name на связи, но шина молчит. Зажигание включено? Скорость $kbit кбит та же, что в настройках CAN у ЭБУ?" +
                        if (bus.errors > 0) " Адаптер отвечает ошибкой (${bus.errors})" else ""
                    tracker.tick(now)
                    continue
                }
                val id = link.id
                if (id != null && !linkLogged) { linkLogged = true; SsmTrace.log("Link ${link.format?.title} on CAN id %03X (%d)".format(id, id)) }
                link.limits(now).takeIf { it != limitsLogged }?.let { limitsLogged = it; if (it.isNotEmpty()) SsmTrace.log("Link limits: ${it.joinToString()}") }
                Repo.link.value = LinkState.CONNECTED
                Repo.linkMessage.value = if (id != null) "Link (${link.format?.title}, ID %d) · %s %d кбит".format(id, name, kbit)
                    else "$name: на шине ${com.o2z.subidash.light.ssm.CanMonitor.idsSeen(now)} ID, поток Link (Dash2Pro или Generic Dash) не найден. Что идёт по CAN: Настройки, Машина и адаптер"
                Repo.rrAvailable.value = com.o2z.subidash.light.data.CanEcu.params()
                Repo.rrPolled.value = Repo.rrAvailable.value
                Repo.rrValues.value = com.o2z.subidash.light.data.CanEcu.values(now)
                Repo.pollAddresses.value = Repo.rrAvailable.value.size
                val snap = if (link.fresh(now)) link.snapshot(now) else EcuSnapshot(timeMs = now)
                onSnapshot(snap, now)
            }
        } finally {
            com.o2z.subidash.light.ssm.CanTx.detach(bus)
            com.o2z.subidash.light.data.CanEcu.active = false
            bus.close()
            Repo.rrAvailable.value = emptyList(); Repo.rrPolled.value = emptyList(); Repo.rrValues.value = emptyMap()
            com.o2z.subidash.light.data.RrValueAge.clear(); Repo.rrProvenance.value = emptyMap(); Repo.rrTrustConflicts.value = emptySet()
            Repo.link.value = LinkState.NO_CABLE
        }
    }

    /**
     * One OBD-II mode 04 («Clear/Reset Emission-Related Diagnostic Information»): the codes and the check engine light, the
     * way any scan tool does it. The learned values (fuel trims, idle learning) stay. The adapter's [open] makes the link
     * (a K-line gets its fast or 5-baud init, which takes a few seconds), it is closed again at once.
     */
    private suspend fun obdClearOnce(open: (() -> ObdLink?)?): com.o2z.subidash.light.ui.DtcClearOutcome {
        // the USB adapter may need a moment after SSM let go of it: try to open the OBD-II link up to three times,
        // and log each failure with its reason (before, one silent try and no reason was written)
        var found: ObdLink? = null
        for (attempt in 1..3) {
            found = if (open != null) runCatchingExceptCancellation { open() }.onFailure { SsmTrace.log("clear codes: open try $attempt: $it") }.getOrNull() else null
            if (found != null) break
            SsmTrace.log("clear codes: no OBD-II link (try $attempt of 3)")
            if (attempt < 3) kotlinx.coroutines.delay(700)
        }
        val link = found ?: run {
            SsmTrace.log("clear codes: giving up, no OBD-II link after 3 tries")
            return com.o2z.subidash.light.ui.DtcClearOutcome.NOT_SENT
        }
        return try {
            val o = Obd2(link)
            EcuLink.mutex.withLock {
                if (!runCatchingExceptCancellation { o.init() }.getOrDefault(false)) {
                    SsmTrace.log("clear codes: OBD-II init failed")
                    com.o2z.subidash.light.ui.DtcClearOutcome.NOT_SENT
                }
                else {
                    val ok = runCatchingExceptCancellation { o.clearDtcs() }.getOrDefault(false)
                    SsmTrace.log("clear codes: mode 04 ${if (ok) "accepted" else "refused"}")
                    if (ok) com.o2z.subidash.light.ui.DtcClearOutcome.ACCEPTED
                    else com.o2z.subidash.light.ui.DtcClearOutcome.UNKNOWN
                }
            }
        } finally {
            runCatching { link.close() }
        }
    }

    /** Standard OBD-II polling until the ECU goes silent. Returns false if the ECU did not answer at all. */
    private suspend fun obdSession(link: ObdLink): Boolean {
        val obd = Obd2(link)
        try {
            if (EcuLink.mutex.withLock { runCatchingExceptCancellation { obd.init() }.getOrDefault(false) } != true) return false
            EcuLink.mutex.withLock {
                EcuLink.obd?.let { EcuLink.retireQueuedClearRequest(it) }
                EcuLink.obd = obd
                EcuLink.obdOwner = this@EcuService
            }
            ecuWatch.clear(); tcuWatch.clear()
            // a new connection takes up what the last one learned, before anything watches obdMode (CarKind writes it once it
            // knows the car is another make)
            Repo.settings.updateOtherTurbo { it.connected() }
            Repo.obdMode.value = true
            Repo.ecuInit.value = null; Repo.ecuInitRaw.value = null
            Repo.tcuStatus.value = "АКПП: недоступна в режиме OBD-II"
            Repo.link.value = LinkState.CONNECTED
            Repo.linkMessage.value = "OBD-II · ${link.name}: основные параметры (SSM не ответил)"
            // the VIN once: the make for the trouble codes and OBDb, the car for the header
            val vin = EcuLink.mutex.withLock { runCatchingExceptCancellation { obd.vin() }.getOrNull() }
            SsmTrace.log(if (vin != null) "VIN read ok, ${vin.length} bytes (OBD 09 02)" else "VIN read failed (OBD 09 02)")
            // a Subaru that has spoken SSM on this app before, caught by the K-line OBD try just as the ignition came on:
            // SSM gives it all, so back to it (one older than SSM2 has never answered it and stays here)
            if (link is com.o2z.subidash.light.ssm.KLineObd && vin != null && Repo.settings.lastRomId.isNotEmpty() &&
                runCatching { com.o2z.subidash.light.data.Brands.get(this).isSubaru(vin) }.getOrDefault(false)) {
                SsmTrace.log("K-line OBD: a Subaru that answers SSM, back to SSM")
                return true
            }
            if (vin != null) Repo.vin.value = vin
            // the unit's own name and calibration (mode 09), for Настройки → Система instead of the SSM ids
            val ecuIds = EcuLink.mutex.withLock { runCatchingExceptCancellation { obd.ecuIds() }.getOrNull() }
            SsmTrace.log("ECU (OBD 09 0A/04): ${ecuIds ?: "—"}")
            Repo.obdEcu.value = ecuIds.orEmpty()
            var obdb = obdbPoller(vin)
            var obdbSeen = com.o2z.subidash.light.ssm.Obdb.changed.value
            Repo.pollAddresses.value = obd.polledCount
            var failures = 0
            SsmTrace.polling = true
            Repo.checkEngine.value = null
            codeWatch.newConnection(System.currentTimeMillis())
            while (scope.isActive && failures < 5 && !Repo.settings.demo && SensorBoxLink.ecuLease?.permitted != false) {
                val now = System.currentTimeMillis()
                // a set downloaded or switched on while connected
                if (obdbSeen != com.o2z.subidash.light.ssm.Obdb.changed.value) {
                    obdbSeen = com.o2z.subidash.light.ssm.Obdb.changed.value
                    obdb = obdbPoller(vin ?: Repo.vin.value)
                }
                val ticked = Repo.settings.watchIds
                // and what the guard reads by itself (the oil's PID 5C), ticked or not
                obd.watched = ticked + Repo.internalWatch.value
                obdb?.watched = ticked + Repo.internalWatch.value
                val avail = obd.extraParams() + (obdb?.params ?: emptyList())
                if (Repo.rrAvailable.value != avail) Repo.rrAvailable.value = avail
                Repo.rrPolled.value = avail.filter { it.id in ticked }
                val snap = EcuLink.mutex.withLock { runCatchingExceptCancellation { obd.poll(now) }.getOrNull() }
                if (snap == null) {
                    failures++
                    tracker.tick(now)
                    continue
                }
                failures = 0
                if (obdb != null) EcuLink.mutex.withLock { runCatchingExceptCancellation { obdb?.poll(link, now) }.onFailure { SsmTrace.log("OBDb: $it") } }
                Repo.rrValues.value = obd.extraValues() + (obdb?.values() ?: emptyMap())
                onSnapshot(snap, now)
                if (codeWatch.due(now)) {
                    // mode 01 PID 01: one request, the lamp and the stored codes' count
                    codeWatch.done(now)
                    EcuLink.mutex.withLock { runCatchingExceptCancellation { obd.readiness() }.getOrNull() }?.let { Repo.checkEngine.value = CheckEngine(it.dtcCount, 0, it.mil) }
                }
                // a fast CAN adapter would go round 100 times a second: 5 a second is plenty
                delay((200 - (System.currentTimeMillis() - now)).coerceAtLeast(0))
            }
            Repo.link.value = LinkState.NO_ECU
            Repo.linkMessage.value = "Связь с ЭБУ потеряна"
            return true
        } finally {
            SsmTrace.polling = false
            EcuLink.mutex.withLock {
                if (ownsSessionHandle(EcuLink.obd, EcuLink.obdOwner, obd, this@EcuService)) {
                    EcuLink.retireQueuedClearRequest(obd)
                    EcuLink.obd = null
                    EcuLink.obdOwner = null
                }
            }
            Repo.obdMode.value = false
            Repo.rrAvailable.value = emptyList(); Repo.rrPolled.value = emptyList(); Repo.rrValues.value = emptyMap()
            com.o2z.subidash.light.data.RrValueAge.clear(); Repo.rrProvenance.value = emptyMap(); Repo.rrTrustConflicts.value = emptySet()
            logger?.close(); logger = null
            runCatching { link.close() }
        }
    }

    /**
     * Standard OBD-II on a bare KKL cable (no ELM327), for a car that does not answer SSM: KWP2000 fast init, then the
     * 5-baud init (KWP2000 or ISO 9141-2 by the key bytes). The port goes back to the SSM transport afterwards.
     */
    private fun kklObd(port: UsbSerialPort): ObdLink? {
        Repo.linkMessage.value = "SSM молчит, пробую OBD-II по K-line (KWP2000, ISO 9141-2)…"
        val p = com.o2z.subidash.light.ssm.UsbKLinePort(port)
        return runCatching { p.open(); com.o2z.subidash.light.ssm.KLineObd.open(p) }.onFailure { SsmTrace.log("K-line OBD: $it") }.getOrNull()
            ?: run { p.close(); null }
    }

    /**
     * The OBDb set downloaded for this car (Настройки на «Датчиках»), when switched on: the model the driver picked,
     * else the only set of the VIN's make there is. CAN only (see [com.o2z.subidash.light.ssm.Obdb]).
     */
    private fun obdbPoller(vin: String?): com.o2z.subidash.light.ssm.Obdb.Poller? {
        val s = Repo.settings
        if (!s.obdbOn) return null
        val repo = s.obdbRepo.ifEmpty {
            val make = vin?.let { runCatching { com.o2z.subidash.light.data.Brands.get(this).makeFromVin(it) }.getOrNull() } ?: return null
            val prefixes = com.o2z.subidash.light.ssm.Obdb.makePrefixes(make.slug).map { it.lowercase() + "-" }
            com.o2z.subidash.light.ssm.Obdb.dir(filesDir).listFiles()?.map { it.name.removeSuffix(".json") }
                ?.filter { n -> prefixes.any { n.lowercase().startsWith(it) } }?.singleOrNull() ?: return null
        }
        val f = com.o2z.subidash.light.ssm.Obdb.file(filesDir, repo) ?: return null
        val year = vin?.let { com.o2z.subidash.light.ssm.Obdb.modelYear(it) }
        val cmds = runCatching { com.o2z.subidash.light.ssm.Obdb.parse(f.readText(), year) }.onFailure { SsmTrace.log("OBDb $repo: $it") }.getOrNull() ?: return null
        SsmTrace.log("OBDb $repo (${year ?: "год ?"}): ${cmds.size} requests, ${cmds.sumOf { it.signals.size }} signals")
        return com.o2z.subidash.light.ssm.Obdb.Poller(cmds).takeIf { cmds.isNotEmpty() }
    }

    private var ecuAvail: List<RrParam> = emptyList()
    private var tcuAvail: List<RrParam> = emptyList()
    private val ecuWatch = Watch(SsmClient.ECU, tcu = false)
    private val tcuWatch = Watch(SsmClient.TCU, tcu = true)

    private fun publishWatch() {
        // the own CAN channels while an OpenPort listens to the bus: on «Датчики», cards and in the log as with a CANable
        val can = if (Repo.settings.canListen) com.o2z.subidash.light.data.CanChannels.list().map { it.toParam() } else emptyList()
        Repo.rrAvailable.value = ecuAvail + tcuAvail + can
        Repo.rrPolled.value = ecuWatch.params + tcuWatch.params + can
        Repo.rrProvenance.value = buildMap {
            ecuWatch.params.forEach { put("ECU:${it.id}", ecuWatch.provenanceFor(it)) }
            tcuWatch.params.forEach { put("TCU:${it.id}", tcuWatch.provenanceFor(it)) }
        }
    }

    /**
     * The parameters ticked on the «Датчики» screen that one unit has, read in a request of their own after the
     * regular one: an address this ECU does not know can then only cost these, not the gauges.
     */
    private inner class Watch(private val dest: Int, private val tcu: Boolean) {
        var params: List<RrParam> = emptyList()
            private set
        private var avail: List<RrParam> = emptyList()
        /** Definitions available for this live ROM only; formula dependencies must not resolve against another ROM. */
        private var all: List<RrParam> = emptyList()
        /** Endpoint-local catalog over the exact resolver output; UNKNOWN provenance is safer than guessed origins. */
        private var catalog: TelemetryEndpointCatalog? = null
        private var addrs = IntArray(0)
        private var version = -1
        private var fails = 0
        private var customRomId: String? = null
        private var customDefinitions: Map<String, com.o2z.subidash.light.data.CustomParam> = emptyMap()
        private var activeRomId: String? = null

        /** Drop values when a custom address/formula/role changes or when the engine ROM changes. */
        private fun invalidateChangedCustomValues(romId: String?, definitions: List<com.o2z.subidash.light.data.CustomParam>) {
            if (tcu) return
            val normalizedRom = romId?.uppercase()
            val next = definitions.associateBy { it.id }
            val changed = com.o2z.subidash.light.data.CustomParams.changedIds(
                customRomId, customDefinitions.values.toList(), normalizedRom, definitions,
            )
            if (changed.isNotEmpty()) {
                Repo.rrValues.value = Repo.rrValues.value - changed
                com.o2z.subidash.light.data.RrValueAge.clear(changed)
            }
            customRomId = normalizedRom
            customDefinitions = next
        }

        /** The CarBerry's own VE ticked once by itself, at a connection or at the profile's choice; if unticked, it stays so. */
        private fun tickVe() {
            val s = Repo.settings
            if (!tcu && !s.carberryVeTicked && avail.any { it.id == RomRaider.CARBERRY_VE }) {
                s.carberryVeTicked = true
                s.watchIds = s.watchIds + RomRaider.CARBERRY_VE
            }
        }

        fun setup(init: EcuInit) {
            val nextRomId = init.romId.uppercase()
            val oldIds = avail.map { it.id }.toSet()
            this.init = init
            profile = Repo.settings.loggerProfile
            val nextAvail = RomRaider.available(this@EcuService, init, tcu, profile)
            if (!tcu && activeRomId != null && !activeRomId.equals(nextRomId, ignoreCase = true)) {
                val invalid = oldIds + nextAvail.map { it.id }
                Repo.rrValues.value = Repo.rrValues.value - invalid
                com.o2z.subidash.light.data.RrValueAge.clear(invalid)
            }
            if (!tcu) invalidateChangedCustomValues(init.romId, com.o2z.subidash.light.data.CustomParams.listForRom(init.romId))
            avail = nextAvail
            all = avail
            catalog = endpointCatalog(init, avail)
            if (!tcu) activeRomId = nextRomId
            custom = Repo.customVersion.value
            defsSeen = Repo.defsVersion.value
            if (tcu) tcuAvail = avail else ecuAvail = avail
            tickVe()
            SsmTrace.log("RomRaider: ${avail.size} parameters for ${if (tcu) "TCU" else "ECU"} ROM ${init.romId}")
            version = -1
            params = emptyList()
            publishWatch()
        }

        fun clear() {
            // A new transport/unit must not display the previous unit's cached SSM values.
            Repo.rrValues.value = RomRaider.evictWatchValues(Repo.rrValues.value, avail)
            com.o2z.subidash.light.data.RrValueAge.clear(avail.map { it.id })
            avail = emptyList(); params = emptyList(); addrs = IntArray(0)
            all = emptyList(); catalog = null; init = null; internal = emptySet(); answers = false; fails = 0; version = -1
            activeRomId = null
            if (tcu) tcuAvail = emptyList() else ecuAvail = emptyList()
            publishWatch()
        }

        private var internal: Set<String> = emptySet()
        private var init: EcuInit? = null
        private var custom = 0
        /** [Repo.defsVersion] the list was made with: the driver's own RomRaider files and their roles. */
        private var defsSeen = 0
        /** The SSM logger profile the list was made with (CarBerry 4.2 adds its channels for one ROM). */
        private var profile = "stock"

        /** What to read for the ticked parameters. */
        val addresses: IntArray get() = addrs
        /** The last read of [addresses] on their own was answered: they can join the engine unit's stream. */
        var answers = false
            private set

        /** Brings the list up to date with the ticks and the own addresses; true when it changed. */
        fun refresh(): Boolean {
            // own addresses or definition files added or edited while connected, or another logger profile: the list of what this unit has changes
            // (a file put into the open folder is noticed here, every few seconds)
            com.o2z.subidash.light.data.EcuDefs.stamp(this@EcuService)
            val newProfile = !tcu && profile != Repo.settings.loggerProfile
            val defsChanged = defsSeen != Repo.defsVersion.value
            if (custom != Repo.customVersion.value || defsChanged || newProfile) {
                if (newProfile) {
                    profile = Repo.settings.loggerProfile
                }
                val oldIds = avail.map { it.id }.toSet()
                val nextAvail = init?.let { RomRaider.available(this@EcuService, it, tcu, profile) }.orEmpty()
                if (newProfile || defsChanged) {
                    // A definition edit/removal or profile change invalidates both old and newly resolved values.
                    val invalid = oldIds + nextAvail.map { it.id }
                    Repo.rrValues.value = Repo.rrValues.value - invalid
                    com.o2z.subidash.light.data.RrValueAge.clear(invalid)
                }
                if (!tcu) invalidateChangedCustomValues(
                    init?.romId,
                    init?.let { com.o2z.subidash.light.data.CustomParams.listForRom(it.romId) }.orEmpty(),
                )
                custom = Repo.customVersion.value
                defsSeen = Repo.defsVersion.value
                avail = nextAvail
                all = avail
                catalog = init?.let { endpointCatalog(it, avail) }
                if (tcu) tcuAvail = avail else ecuAvail = avail
                tickVe()
                version = -1
            }
            if (version == Repo.watchVersion.value && internal == Repo.internalWatch.value) return false
            version = Repo.watchVersion.value
            internal = Repo.internalWatch.value
            val ids = Repo.settings.watchIds + internal
            val selection = catalog?.watchSelection(ids) ?: RomRaider.watchSelection(avail, ids)
            params = selection.first
            addrs = selection.second
            fails = 0
            answers = false
            publishWatch()
            return true
        }

        private fun endpointCatalog(init: EcuInit, definitions: List<RrParam>): TelemetryEndpointCatalog? {
            val endpoint = if (tcu) TelemetryEndpoint.TCU else TelemetryEndpoint.ECU
            return runCatching {
                val provenance = RomRaider.provenanceFor(this@EcuService, init, tcu, profile, definitions)
                TelemetryEndpointCatalog(
                    endpoint = endpoint,
                    romId = init.romId.uppercase(),
                    ssmId = init.ssmId,
                    entries = definitions.mapIndexed { index, definition ->
                        TelemetryCatalogEntry(endpoint, definition, provenance.getOrElse(index) { com.o2z.subidash.light.ssm.TelemetryProvenance() })
                    },
                )
            }.onFailure { SsmTrace.log("telemetry catalog: ${if (tcu) "TCU" else "ECU"} snapshot unavailable: ${it.message}") }
                .getOrNull()
        }

        /** Provenance lookup is by the exact resolved row instance, never by its possibly duplicated ID. */
        fun provenanceFor(definition: RrParam): com.o2z.subidash.light.ssm.TelemetryProvenance =
            catalog?.entries?.firstOrNull { it.definition === definition }?.provenance
                ?: com.o2z.subidash.light.ssm.TelemetryProvenance()

        fun catalogIdentity(): Pair<String, String>? = init?.let { it.romId to it.ssmId }

        /**
         * [poll] after a read of [have] ([haveRaw] in its order): only the addresses that read lacks are asked for. A
         * Legacy BP read 0x09 0x0A 0x0E 0x0F 0x1C 0x3A 0x3C twice a cycle, in the regular list and again here.
         */
        suspend fun pollAlongside(
            client: SsmClient,
            have: IntArray,
            haveRaw: ByteArray,
            freshAddresses: Set<Int> = have.toSet(),
            expectedAgeMs: Long = com.o2z.subidash.light.data.RrValueAge.DEFAULT_VALUE_OLD_MS,
        ) {
            refresh()
            if (addrs.isEmpty()) return
            val missing = addrs.filter { it !in have }.toIntArray()
            if (missing.size == addrs.size) return poll(client, expectedAgeMs)
            val raw = if (missing.isEmpty()) ByteArray(0) else EcuLink.mutex.withLock { client.read(missing, dest) }
            if (raw == null) {
                answers = false
                if (++fails >= 3) prune(client)
                return
            }
            fails = 0
            answers = true
            take(have + missing, haveRaw + raw, freshAddresses + missing.toSet(), expectedAgeMs)
        }

        suspend fun poll(
            client: SsmClient,
            expectedAgeMs: Long = com.o2z.subidash.light.data.RrValueAge.DEFAULT_VALUE_OLD_MS,
        ) {
            refresh()
            if (addrs.isEmpty()) return
            val raw = EcuLink.mutex.withLock { client.read(addrs, dest) }
            if (raw == null) {
                answers = false
                if (++fails >= 3) prune(client)
                return
            }
            fails = 0
            answers = true
            take(addrs, raw, addrs.toSet(), expectedAgeMs)
        }

        /** The ticked parameters' values out of a read of [read] ([raw] in its order) that has their addresses. */
        /** The addresses of those of [list] that are watched. */
        fun addressesOf(list: List<RrParam>): IntArray = RomRaider.readList(list.filter { it in params }, all)

        fun take(
            read: IntArray,
            raw: ByteArray,
            freshAddresses: Set<Int> = read.toSet(),
            expectedAgeMs: Long = com.o2z.subidash.light.data.RrValueAge.DEFAULT_VALUE_OLD_MS,
        ) {
            if (params.isEmpty()) return
            val freshParams = params.filter { p ->
                val dependencies = RomRaider.readList(listOf(p), all)
                dependencies.isNotEmpty() && dependencies.all { it in freshAddresses }
            }
            if (freshParams.isEmpty()) return
            val decoded = RomRaider.decode(freshParams, read, raw, all)
            Repo.rrValues.value = Repo.rrValues.value + decoded
            com.o2z.subidash.light.data.RrValueAge.note(freshParams.filter { it.id in decoded.keys }, expectedAgeMs = expectedAgeMs)
        }

        /** The unit keeps refusing the request: keep only the parameters that answer on their own. */
        private suspend fun prune(client: SsmClient) {
            val ok = params.filter { p ->
                val a = RomRaider.readList(listOf(p), all)
                a.isNotEmpty() && EcuLink.mutex.withLock { client.read(a, dest) } != null
            }
            SsmTrace.log("RomRaider: dropped ${(params - ok.toSet()).joinToString(" ") { it.id }}")
            com.o2z.subidash.light.data.RrValueAge.clear((params - ok.toSet()).map { it.id })
            params = ok
            addrs = RomRaider.readList(params, all)
            fails = 0
            publishWatch()
        }
    }

    /**
     * The SG answers the whole list at once. Other ECUs stay silent when one address in the request is
     * unknown to them, so fall back to the addresses the init marks as supported, then probe one by one.
     */
    private suspend fun choosePollAddresses(client: SsmClient, init: EcuInit): IntArray? {
        suspend fun works(a: IntArray) = a.isNotEmpty() &&
            (1..2).any { EcuLink.mutex.withLock { client.read(a) } != null }

        val base = chooseBaseAddresses(client, init, ::works) ?: return null
        val extra = EcuParams.optionalSupported(init)
        if (extra.isNotEmpty() && works(base + extra)) return base + extra
        return base
    }

    private suspend fun chooseBaseAddresses(
        client: SsmClient, init: EcuInit, works: suspend (IntArray) -> Boolean,
    ): IntArray? {
        val full = EcuParams.pollAddresses
        if (works(full)) return full
        val caps = EcuParams.supported(init)
        SsmTrace.log("full list failed, capability list: ${caps.joinToString(" ") { "%02X".format(it) }}")
        if (caps.size < full.size && works(caps)) return caps
        Repo.linkMessage.value = "Подбираю параметры ЭБУ ${init.romId}…"
        val ok = full.filter { a -> EcuLink.mutex.withLock { client.read(intArrayOf(a)) } != null }.toIntArray()
        SsmTrace.log("probed: ${ok.joinToString(" ") { "%02X".format(it) }}")
        return ok.takeIf { it.isNotEmpty() && works(it) }
    }

    /**
     * Once per connection, only where the init says the ECU has it (FreeSSM's flag bytes, + 8 in our numbering):
     * the VIN (byte 36 bit 0: a 3-byte pointer at 0xDA, 17 ASCII bytes there) and the test mode connectors
     * (byte 11 bit 5: 0x61 bit 5). Joined green connectors make the check engine lamp blink and store false codes.
     */
    private suspend fun connectChecks(client: SsmClient, init: EcuInit) {
        Repo.vin.value = ""
        if (init.supports(44, 0)) {
            val p = EcuLink.mutex.withLock { client.read(intArrayOf(0xDA, 0xDB, 0xDC)) }
            if (p != null && p.size == 3) {
                val at = ((p[0].toInt() and 0xFF) shl 16) or ((p[1].toInt() and 0xFF) shl 8) or (p[2].toInt() and 0xFF)
                val raw = EcuLink.mutex.withLock { SsmTrace.muted { client.read(IntArray(17) { at + it }) } }
                val vin = raw?.map { (it.toInt() and 0xFF).toChar() }?.joinToString("")?.trim()
                if (vin != null && vin.length == 17 && vin.all { it.isLetterOrDigit() }) Repo.vin.value = vin
                SsmTrace.log(if (vin != null) "VIN read ok, ${vin.length} bytes" else "VIN read failed")
            }
        }
        // on CAN the same unit also answers standard OBD-II: one request (mode 09 PID 02) for a VIN SSM did not give
        if (Repo.vin.value.isNullOrEmpty() && client.transport.isCan) {
            val r = EcuLink.mutex.withLock { SsmTrace.muted { runCatchingExceptCancellation { client.transport.exchange(SsmClient.ECU, byteArrayOf(0x09, 0x02)) }.getOrNull() } }
            val vin = r?.takeIf { it.size > 3 && it[0] == 0x49.toByte() && it[1] == 0x02.toByte() }?.let { Obd2.vinOf(it.copyOfRange(3, it.size)) }
            SsmTrace.log(if (vin != null) "VIN read ok, ${vin.length} bytes (OBD 09 02)" else "VIN read failed (OBD 09 02)")
            if (vin != null) Repo.vin.value = vin
        }
        if (init.supports(19, 5)) {
            val t = EcuLink.mutex.withLock { client.read(intArrayOf(0x61)) }
            SsmTrace.log("diag: 0x61=${t?.firstOrNull()?.let { "%02X".format(it.toInt() and 0xFF) } ?: "—"}", keep = true)
            if (t != null && t.isNotEmpty() && (t[0].toInt() shr 5) and 1 == 1) {
                Alerts.raise(
                    "testMode", "ЭБУ видит замкнутые разъёмы тест-режима (зелёные, под рулём): «чек» мигает и ЭБУ может записать " +
                        "ложные ошибки. Разъедините их, если не проводите диагностику. Тот же признак может дать кабель, " +
                        "вставленный в разъём до включения зажигания: попробуйте вынуть его и включить зажигание ещё раз", Alerts.Level.WARN, 60 * 60_000L,
                )
            }
        }
    }

    /**
     * Once per ROM id (kept in the settings, so a reconnect costs nothing): the ROM's own IAM constants for the guard
     * and, where the ROM has both P90 and E31, the two compared in the trace to see which is right. Nothing of this is
     * polled. The constants are read one by one and the first refusal stops it and counts a failed connection; after 3
     * of them the ROM is left alone for 30 days ([EngineGuard.shouldReadRomIam]), a success clears the count.
     */
    private suspend fun readRomIam(client: SsmClient, init: EcuInit) {
        val rom = init.romId.uppercase()
        val s = Repo.settings
        val cache = runCatching { JSONObject(s.romIamCache) }.getOrDefault(JSONObject())
        val e = cache.optJSONObject(rom) ?: JSONObject().also { cache.put(rom, it) }
        val all = RomRaider.available(this, init, false)
        suspend fun value(p: RrParam): Double? {
            val raw = EcuLink.mutex.withLock { runCatchingExceptCancellation { client.read(p.addresses) }.getOrNull() } ?: return null
            return RomRaider.decode(listOf(p), p.addresses, raw, all)[p.id]
        }
        fun f(k: String) = if (e.has(k)) e.getDouble(k).toFloat() else null
        val consts = RomRaider.romConstants(rom)
        val now = System.currentTimeMillis()
        if (consts.isNotEmpty() && (e.has("IAM_INIT") || EngineGuard.shouldReadRomIam(e.optInt("failures"), e.optLong("lastTry"), now))) {
            if (!e.has("IAM_INIT")) {
                val got = LinkedHashMap<String, Float>()
                for (p in consts) { got[p.id] = value(p)?.toFloat() ?: break }
                val ok = got.size == consts.size
                if (ok) { got.forEach { (k, v) -> e.put(k, v.toDouble()) }; e.remove("failures") }
                else { e.put("failures", e.optInt("failures") + 1); e.put("lastTry", now) }
                SsmTrace.log("rom iam $rom: $got" + if (ok) "" else " refused (${e.optInt("failures")})", keep = true)
                s.romIamCache = cache.toString()
            }
            if (e.has("IAM_INIT")) guard.romIam = EngineGuard.RomIam(f("IAM_INIT"), f("IAM_CUT"), f("IAM_RESTORE"), f("IAM_STEP")).checked()
        }
        val both = listOf("P90", "E31").mapNotNull { id -> all.firstOrNull { it.id == id } }
        if (both.size == 2 && !e.optBoolean("compared")) {
            val v = both.map { p -> value(p)?.toFloat()?.let { EngineGuard.iamOf(it, p.units) } }
            SsmTrace.log("iam $rom: P90 ${v[0]}, E31 ${v[1]}" + if (v[0] != null && v[1] != null && kotlin.math.abs(v[0]!! - v[1]!!) >= 0.02f) " DIFFER" else "", keep = true)
            e.put("compared", true)
            s.romIamCache = cache.toString()
        }
    }

    /**
     * The rare look at the trouble codes behind the check-engine icon (see [CodeWatch]), between two regular reads. A unit
     * that gives no answer keeps its last count: one lost request must not put the icon out.
     */
    private suspend fun checkCodes(now: Long) {
        if (!codeWatch.due(now)) return
        // a failed look is only a missed check-engine icon, never a reason to drop the polling
        val ecu = runSuspendCatching {
            Repo.ecuInit.value?.let { com.o2z.subidash.light.ui.DtcRepo.readCurrent(com.o2z.subidash.light.ui.DtcRepo.defs(this, it), SsmClient.ECU) }
        }.onFailure { SsmTrace.log("codes: ECU read failed: ${it.message}") }.getOrNull()
        // the transmission only after the engine answered: two more long requests on a line that just lost one
        val tcu = if (Repo.settings.gearbox == "mt") 0 else if (ecu == null) null
            else runSuspendCatching { Repo.tcuInit.value?.let { com.o2z.subidash.light.ui.DtcRepo.readCurrent(com.o2z.subidash.light.ui.DtcRepo.defs(this, it), SsmClient.TCU) } }
                .onFailure { SsmTrace.log("codes: TCU read failed: ${it.message}") }.getOrNull()
        // Cancellation during either suspend read must leave the check due for the next live session.
        codeWatch.done(now)
        if (ecu == null && tcu == null) return
        val old = Repo.checkEngine.value
        Repo.checkEngine.value = CheckEngine(ecu ?: old?.engine ?: 0, tcu ?: old?.gearbox ?: 0)
    }

    /** The transmission unit answers at 0x18 on the same K-line; poll it every few ECU cycles. */
    private suspend fun pollTcu(client: SsmClient, now: Long) {
        var addrs = tcuAddrs
        if (addrs == null) {
            if (now < tcuNextTryMs) return
            val init = EcuLink.mutex.withLock { client.init(SsmClient.TCU) }
            if (init == null) {
                // MY1999–2000 (Impreza GC/GF, Forester SF, Legacy BE/BH early): the engine already speaks SSM2 on the
                // K-line, the TCU still the old SSM1 on its own line; FreeSSM can't read those either. One that has
                // answered in this connection has only gone quiet
                Repo.tcuStatus.value = if (tcuAnswered) TCU_QUIET else "Блок АКПП не отвечает по SSM. На Subaru 1999–2000 годов (Impreza GC/GF, Forester SF, " +
                    "ранние Legacy BE/BH) он работает по старому протоколу SSM1 на другой линии, через K-line его не прочитать " +
                    "(FreeSSM тоже не видит). У механики блока нет, а через часть Bluetooth-адаптеров он недоступен (надёжнее KKL-кабель)"
                tcuNextTryMs = now + 60_000
                return
            }
            Repo.tcuInit.value = init
            tcuWatch.setup(init)
            tcuAtfOnly = Repo.settings.tcuAtfOnly
            addrs = tcuList(init)
            tcuAddrs = addrs
            Repo.tcuStatus.value = "АКПП: ROM ${init.romId}"
        }
        if (addrs.isEmpty()) return
        if (Repo.settings.tcuAtfOnly != tcuAtfOnly) {
            tcuAtfOnly = Repo.settings.tcuAtfOnly
            addrs = tcuList(Repo.tcuInit.value ?: return)
            tcuAddrs = addrs
        }
        val raw = EcuLink.mutex.withLock { client.read(addrs, SsmClient.TCU) }
        if (raw == null) {
            tcuMisses++
            // 1.0-beta2 added the SportShift switch byte 0x6A wherever the init lists bit 7 of it: a unit that lists
            // it but refuses a request with it timed out on every turn. Two misses before any answer: drop it
            when (tcuMiss(tcuMisses, tcuAnswered, TcuParams.FWD in addrs)) {
                TcuMiss.DROP_FWD -> {
                    tcuNoFwd = true
                    tcuMisses = 0
                    tcuAddrs = addrs.filter { it != TcuParams.FWD }.toIntArray()
                    SsmTrace.log("TCU: no answer with 0x6A, reading without it")
                }
                TcuMiss.BACK_OFF -> {
                    tcuMisses = 0
                    tcuAddrs = null
                    tcuNextTryMs = now + TCU_RETRY_MS
                    Repo.tcu.value = null
                    Repo.tcuStatus.value = TCU_QUIET
                    SsmTrace.log("TCU: $TCU_MISSES_MAX requests unanswered, values cleared, init again in ${TCU_RETRY_MS / 1000} s")
                }
                TcuMiss.NONE -> Unit
            }
            return
        }
        tcuMisses = 0
        tcuAnswered = true
        // the ticked ones this read lacks only: 0x51 and 0x6D were read twice a turn
        tcuWatch.pollAlongside(client, addrs, raw)
        val t = lockUp(TcuParams.decode(addrs, raw, now, Repo.tcuInit.value), Repo.live.value.rpm, now)
        Repo.tcu.value = t
        Repo.tcuHistory.add(t)
    }

    /** What to read from the transmission: all it has, or with "only ATF" the temperature and the selector, a much shorter request. */
    private fun tcuList(init: EcuInit): IntArray {
        val all = TcuParams.supported(init).filter { !tcuNoFwd || it != TcuParams.FWD }.toIntArray()
        if (!tcuAtfOnly) return all
        // the selector keeps its switch byte: the SportShift manual gate is bit 7 of it
        return all.filter { it == TcuParams.ATF_OLD || it == TcuParams.ATF_NEW || it == TcuParams.RANGE || it == TcuParams.GEAR ||
            (it == TcuParams.FWD && TcuParams.manualSwitch(init)) }.toIntArray()
    }

    private var lockSlipSinceMs = 0L

    /**
     * Converter slip from the engine and turbine speeds, and the lock-up state checked against it: a TCU that
     * keeps commanding lock-up while the clutch still slips for seconds gets a warning (worn clutch, tired ATF).
     */
    private fun lockUp(t: TcuSnapshot, rpm: Int?, now: Long): TcuSnapshot {
        val slip = t.turbineRpm?.let { tr -> if (rpm != null && rpm > 800) (rpm - tr) * 100f / rpm else null }
        val slipping = (t.lockUpPct ?: 0f) > 60f && (slip ?: 0f) > 10f && (rpm ?: 0) > 1200
        if (!slipping) lockSlipSinceMs = 0L else if (lockSlipSinceMs == 0L) lockSlipSinceMs = now
        val lock = LockState.of(t.lockUpPct, slip, if (lockSlipSinceMs == 0L) 0L else now - lockSlipSinceMs)
        if (lock == LockState.SLIPPING && Repo.settings.feature("atf")) {
            Alerts.raise(
                "lockSlip", "Блокировка гидротрансформатора сильно буксует: проскальзывание %.0f %% при команде %.0f %%. Коробка греется и изнашивается, не нагружайте машину и проверьте ATF и ошибки АКПП"
                    .format(slip, t.lockUpPct), Alerts.Level.DANGER, 30 * 60_000L,
            )
        }
        return t.copy(slipPct = slip, lock = lock)
    }

    private fun forceUsbHostMode() {
        // This head unit's OTG controller can get stuck in device mode (seen after toggling USB debugging).
        val f = "/sys/devices/platform/soc/soc:aon/5fff0000.usb/mode_switch"
        // readable and not stuck in device mode (or another unit, where reading it fails the same as su would): no su
        val mode = runCatching { File(f).readText().trim() }.getOrNull()
        if (mode != null && mode != "device") return
        runCatching {
            val p = Runtime.getRuntime().exec(arrayOf("su", "-c", "[ \"\$(cat $f)\" = device ] && echo host > $f"))
            // an su that asks or hangs must not hold the pollLoop (the cable would never be picked up again)
            val end = android.os.SystemClock.elapsedRealtime() + 3000
            while (true) {
                try { p.exitValue(); break } catch (_: IllegalThreadStateException) {
                    if (android.os.SystemClock.elapsedRealtime() > end) {
                        p.destroy(); SsmTrace.log("usb host mode: su gave no answer in 3 s"); break
                    }
                    Thread.sleep(100)
                }
            }
        }
    }

    private fun requestUsbPermission(usb: UsbManager, device: android.hardware.usb.UsbDevice) {
        val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val pi = PendingIntent.getBroadcast(this, 0, Intent(ACTION_USB_PERMISSION).setPackage(packageName), flags)
        usb.requestPermission(device, pi)
    }

    // ---- GPS ----

    @Volatile private var lastGpsFixMs = 0L
    @Volatile private var gpsSats = 0
    @Volatile private var gpsCn0: Float? = null
    @Volatile private var gpsStartedMs = 0L
    private var gpsShownMs = 0L

    /** The fixes come here, not on the main thread: there a busy screen held them up and the other way round. */
    private var gpsThread: android.os.HandlerThread? = null
    private val gpsLooper: Looper
        @Synchronized get() = (gpsThread ?: android.os.HandlerThread("gps").also { it.start(); gpsThread = it }).looper

    // for a log sent from a car whose map goes in steps: how the receiver takes its fixes, how they get here, what it is
    private val gpsTaken = GapLog("gps taken", 1500) { SsmTrace.gap(it) }
    private val gpsArrived = GapLog("gps arrived", 1500) { SsmTrace.gap(it) }
    private val sampleGaps = GapLog("ecu sample", 500) { SsmTrace.gap(it) }
    // how late the values reach the screen (see AgeLog): the stream's last frame arrival, and the timings of the sample in hand
    private val sampleAge = AgeLog { SsmTrace.gap(it) }
    @Volatile private var streamArrivalMs = 0L
    private var sampleRecvMs = 0L
    private var sampleQueueMs = -1L
    private var sampleReadMs = -1L
    private var gpsSourceLogged = ""

    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            val now = System.currentTimeMillis()
            lastGpsFixMs = now
            Repo.gpsStatus.value = ""
            gpsTaken.tick(l.elapsedRealtimeNanos / 1_000_000)
            gpsArrived.tick(android.os.SystemClock.elapsedRealtime())
            // the time the fix was taken, not when it got here: it gets here 50–300 ms late, unevenly, and the run timer
            // counts between fixes
            val age = (android.os.SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000
            val source = "${l.provider}, speed ${l.hasSpeed()}, bearing ${l.hasBearing()}, late ${age > 1000}"
            if (source != gpsSourceLogged) {
                gpsSourceLogged = source
                SsmTrace.gap("gps fix from $source" + if (age > 1000) ", age ${age.coerceIn(0L, 3000L)} ms" else "")
            }
            val fix = GpsFix(
                speedKmh = if (l.hasSpeed()) l.speed * 3.6f else 0f,
                altitudeM = l.altitude,
                accuracyM = if (l.hasAccuracy()) l.accuracy else 99f,
                satellites = (l.extras?.getInt("satellites") ?: 0).takeIf { it > 0 } ?: gpsSats,
                timeMs = now - age.coerceIn(0L, 3000L),
                bearing = if (l.hasBearing()) l.bearing else null,
                lat = l.latitude, lon = l.longitude, cn0 = gpsCn0, speedKnown = l.hasSpeed(),
                arrivedMs = android.os.SystemClock.elapsedRealtime(),
            )
            // the screens a couple of times a second (a 10 Hz receiver would redraw them ten times a second)
            if (now - gpsShownMs >= 450) { gpsShownMs = now; Repo.gps.value = fix }
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) { gpsCheck() }
        override fun onProviderDisabled(provider: String) { gpsCheck() }
    }

    /** Position from the network while GPS has nothing (indoors, just woken up): for the map only, no speed. */
    private val netListener = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            if (System.currentTimeMillis() - lastGpsFixMs < 30_000) return
            Repo.gps.value = GpsFix.fromNetwork(
                l.latitude, l.longitude, l.altitude, l.accuracy, l.hasAccuracy(), gpsSats,
                System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime(),
            )
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    /** Satellites seen, the ones in the fix and their signal (dB-Hz), from either listener below. */
    private fun onSatellites(seen: Int, used: List<Float>) {
        gpsSats = used.size
        gpsCn0 = used.sortedDescending().take(4).takeIf { it.size == 4 }?.average()?.toFloat()
        Repo.gnssSats.value = gpsSats to seen
        if (System.currentTimeMillis() - lastGpsFixMs > 5000) {
            Repo.gpsStatus.value = "ищу спутники: видно $seen, в решении $gpsSats"
        }
    }

    // GnssStatus is Android 7.0+: the field is created only there, since on Android 6 the class itself is missing
    private val gnssCallback: Any? by lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) null else object : android.location.GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: android.location.GnssStatus) {
                val n = status.satelliteCount
                onSatellites(n, (0 until n).filter { status.usedInFix(it) }.map { status.getCn0DbHz(it) })
            }
        }
    }

    /** Android 6: the old GpsStatus listener, the same numbers (SNR in place of C/N0). */
    @Suppress("DEPRECATION")
    private val gpsStatusListener = android.location.GpsStatus.Listener { event ->
        if (event != android.location.GpsStatus.GPS_EVENT_SATELLITE_STATUS) return@Listener
        @SuppressLint("MissingPermission")
        val sats = runCatching { (getSystemService(Context.LOCATION_SERVICE) as LocationManager).getGpsStatus(null)?.satellites?.toList() }.getOrNull() ?: return@Listener
        onSatellites(sats.size, sats.filter { it.usedInFix() }.map { it.snr })
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private fun satellitesListen(lm: LocationManager, on: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val cb = gnssCallback as android.location.GnssStatus.Callback
            if (on) runCatching { lm.registerGnssStatusCallback(cb, android.os.Handler(gpsLooper)) }
            else runCatching { lm.unregisterGnssStatusCallback(cb) }
        } else {
            if (on) runCatching { lm.addGpsStatusListener(gpsStatusListener) } else runCatching { lm.removeGpsStatusListener(gpsStatusListener) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startGps() {
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Repo.gpsStatus.value = "нет разрешения на геолокацию: откройте приложение и разрешите"
            return
        }
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        runCatching { lm.removeUpdates(gpsListener) }
        runCatching { lm.removeUpdates(netListener) }
        satellitesListen(lm, false)
        runCatching {
            // as often as the receiver gives (most 1 Hz, some 5–10 Hz): the run timer goes by GPS from 4 Hz on
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 100L, 0f, gpsListener, gpsLooper)
        }.onFailure { SsmTrace.log("gps: $it") }
        satellitesListen(lm, true)
        if (lm.allProviders.contains(LocationManager.NETWORK_PROVIDER)) runCatching {
            lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 10_000L, 0f, netListener, gpsLooper)
        }
        gpsStartedMs = System.currentTimeMillis()
        gpsCheck()
        SsmTrace.log("gps started, providers ${lm.allProviders}, enabled ${lm.getProviders(true)}")
    }

    @Synchronized
    private fun stopGps() {
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        runCatching { lm.removeUpdates(gpsListener) }
        runCatching { lm.removeUpdates(netListener) }
        satellitesListen(lm, false)
        gpsThread?.quitSafely()
        gpsThread = null
    }

    /** Why there is no position, for the GPS card and the mini-map. */
    private fun gpsCheck() {
        if (System.currentTimeMillis() - lastGpsFixMs < 5000) return
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        Repo.gpsStatus.value = when {
            checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED ->
                "нет разрешения на геолокацию: откройте приложение и разрешите"
            !lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> "геолокация выключена в настройках Android"
            // keep the satellite count from GnssStatus, but never a stale "no permission" / "switched off"
            else -> Repo.gpsStatus.value.takeIf { it.startsWith("ищу") } ?: "ищу спутники…"
        }
    }

    /**
     * Called every half minute: re-subscribes when GPS has been silent for a minute (after the head unit's sleep
     * the GPS module comes back, but the old subscription often stays dead) and refreshes the status text.
     */
    private fun gpsWatchdog() {
        if (Repo.settings.demo) return
        val now = System.currentTimeMillis()
        if (now - lastGpsFixMs > 60_000 && now - gpsStartedMs > 60_000) {
            SsmTrace.log("gps silent for a minute, re-subscribing")
            startGps()
        } else gpsCheck()
    }

    // ---- notification ----

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        // Android 7.1 (some head units claim 13 and run 7.1 underneath) has no channels
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "ЭБУ", NotificationManager.IMPORTANCE_LOW))
        val n = buildNotification("Подключение…")
        if (Build.VERSION.SDK_INT >= 29) {
            var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            }
            // Android 14+ refuses some types (e.g. microphone when started at boot): keep the USB part at least.
            try {
                startForeground(1, n, type)
            } catch (e: Exception) {
                runCatching { startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) }
            }
        } else {
            startForeground(1, n)
        }
    }

    /** Add the location type to the already-running service after the user grants location permission. */
    private fun promoteForegroundForLocation(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) return true
        val notification = buildNotification("Подключение…")
        return try {
            startForeground(
                1,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
            true
        } catch (e: Exception) {
            SsmTrace.log("service: location foreground promotion failed: $e")
            runCatching {
                startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            }
            false
        }
    }

    private var lastNotifMs = 0L
    private fun refreshNotification() {
        lastNotifMs = 0L
        updateNotification()
    }

    private fun updateNotification() {
        val now = System.currentTimeMillis()
        if (now - lastNotifMs < 5000) return
        lastNotifMs = now
        val t = Repo.trip.value
        val text = if (Repo.adapterReleased.value) "Адаптер отпущен для другой программы"
        else t.instPer100?.let { com.o2z.subidash.light.data.DistanceUnits.consumptionText(it) } ?: "%.1f л/ч".format(t.instLh)
        getSystemService(NotificationManager::class.java).notify(1, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        @Suppress("DEPRECATION")
        return (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this))
            .setContentTitle(getString(R.string.app_name))
            .setContentText(com.o2z.subidash.light.data.tr(text))
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(pi)
            .setOngoing(true)
            .apply {
                // another diagnostic app (BTSSM…) wants the same adapter: let it go from here, and take it back
                if (!Repo.settings.demo) {
                    val (label, action) = if (Repo.adapterReleased.value) "Подключиться" to ACTION_RECONNECT else "Отпустить адаптер" to ACTION_RELEASE
                    addAction(Notification.Action.Builder(null, com.o2z.subidash.light.data.tr(label), PendingIntent.getService(
                        this@EcuService, 2, Intent(this@EcuService, EcuService::class.java).setAction(action),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )).build())
                }
            }
            .addAction(Notification.Action.Builder(null, com.o2z.subidash.light.data.I18n.pick("Выход", "Exit"), PendingIntent.getService(
                this, 1, Intent(this, EcuService::class.java).setAction(ACTION_EXIT), PendingIntent.FLAG_IMMUTABLE
            )).build())
            .build()
    }

    companion object {
        @Volatile private var activeInstance: EcuService? = null

        /** A stopService() call alone is not a barrier: the service's IO coroutines must finish before the DB is swapped. */
        internal suspend fun stopForRestore(ctx: Context): Boolean {
            val service = activeInstance
            service?.quiesceForRestore()
            ctx.applicationContext.stopService(Intent(ctx, EcuService::class.java))
            val serviceWasRunning = service != null || serviceShutdownBarrier.hasPending()
            // stopService is asynchronous; wait for every instance, not only the latest activeInstance.
            // A replacement may already have overwritten activeInstance while its predecessor is still shutting down.
            serviceShutdownBarrier.awaitAll()
            return serviceWasRunning
        }

        private val serviceShutdownBarrier = ServiceShutdownBarrier()

        internal fun restartAfterRestoreFailure(ctx: Context) {
            val intent = Intent(ctx.applicationContext, EcuService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.applicationContext.startForegroundService(intent)
            else ctx.applicationContext.startService(intent)
        }

        /** The charts' step (see addHistory): every sample of the plain polling, every third of the fast poll. */
        private const val HISTORY_STEP_MS = 200L

        /**
         * The stream's run between two transmission reads: N × 250 ms as with plain requests, but at least 3 s. Each
         * read stops the stream, and starting it again takes its whole request on the line (44 addresses, ~0.3 s at
         * 4800 baud): every 1.1 s that left a 0.7 s hole in the engine values each second on an FYT unit. An ECU that has
         * fallen silent on a restart ([restartFails], see [StreamRestarts]): every 20 s, the gearbox values a little older
         * rather than the engine's gone for 6 s.
         */
        internal fun fastTcuGapMs(tcuEvery: Int, restartFails: Int = 0): Long =
            maxOf(tcuEvery.coerceAtLeast(1) * 250L, if (restartFails > 0) 20_000L else 3000L)

        /** A freshly opened K-line only listens this long: another tester or gauge polling is heard before our init. */
        private const val LISTEN_FIRST_MS = 1000L

        /**
         * Consecutive USB write-timeouts the pollLoop puts up with before it resets the USB device on the next pass.
         * Three timeouts at ~1 s each is about 12 s of silence on the screen, which is enough to tell a wedged
         * FTDI from an ignition flicker.
         */
        private const val WRITE_TIMEOUT_STREAK = 3
        /** Write timeouts in a row after which the soft FTDI reset has clearly not helped: the bus reset. */
        private const val WRITE_TIMEOUT_HARD_RESET = 10
        /** A USB error this soon after a stream start, before its first frame, is put down to the stream. */
        private const val STREAM_INIT_BLAME_MS = 5000L
        /** A USB loss this soon after the ECU init is put down to the long requests of the first polls. */
        const val EARLY_USB_LOSS_MS = 15_000L

        /** Whether a USB loss at [nowMs] came within [EARLY_USB_LOSS_MS] of this connection's ECU init at [initAtMs] (0: none yet). */
        fun earlyUsbLoss(initAtMs: Long, nowMs: Long): Boolean = initAtMs > 0L && nowMs - initAtMs in 0..EARLY_USB_LOSS_MS
        /** FTDI vendor request, host-to-device, device recipient: `0x40` per USB spec, used for every FTDI control command. */
        private const val FTDI_VENDOR_OUT = 0x40
        /** `SIO_RESET_REQUEST`: subcommand goes in wValue. */
        private const val FTDI_SIO_RESET = 0x00
        /** Reset SIO state machine (data flow, flow control, line parameters) without a USB bus reset. */
        private const val FTDI_RESET_SIO = 0
        /** Purge the on-chip RX FIFO. */
        private const val FTDI_RESET_PURGE_RX = 1
        /** Purge the on-chip TX FIFO. */
        private const val FTDI_RESET_PURGE_TX = 2
        /** Transmission requests unanswered in a row: its values go, it is asked again later (see [tcuMiss]). */
        internal const val TCU_MISSES_MAX = 3
        internal const val TCU_RETRY_MS = 30_000L
        private const val TCU_QUIET = "Блок АКПП перестал отвечать, пробую снова"

        /**
         * One more unanswered transmission read ([misses] in a row). 1.0-beta2 added the SportShift switch byte 0x6A
         * wherever the init lists bit 7 of it: a unit that lists it but refuses a request with it timed out on every
         * turn, so two misses before any answer drop it. [TCU_MISSES_MAX]: gone quiet, as an FYT unit's TCU that never
         * answered again (a timeout every turn, a fifth of the stream lost, its last ATF and gear shown as live): its
         * values go, the init is sent again in [TCU_RETRY_MS].
         */
        internal fun tcuMiss(misses: Int, answered: Boolean, fwdInList: Boolean): TcuMiss = when {
            !answered && misses >= 2 && fwdInList -> TcuMiss.DROP_FWD
            misses >= TCU_MISSES_MAX -> TcuMiss.BACK_OFF
            else -> TcuMiss.NONE
        }

        const val CHANNEL = "ecu"
        const val ACTION_USB_PERMISSION = "com.o2z.subidash.light.USB_PERMISSION"
        const val ACTION_RESET_TRIP = "com.o2z.subidash.light.RESET_TRIP"
        const val ACTION_START_GPS = "com.o2z.subidash.light.START_GPS"
        /** From the notification: stop everything and close the app. */
        const val ACTION_EXIT = "com.o2z.subidash.light.EXIT"
        /** Let the adapter go for another app, and take it back (notification, the link icon in the header). */
        const val ACTION_RELEASE = "com.o2z.subidash.light.RELEASE_ADAPTER"
        const val ACTION_RECONNECT = "com.o2z.subidash.light.RECONNECT_ADAPTER"
        val exitRequested = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        /** Paired Bluetooth devices worth trying in "Auto". */
        private val OBD_NAMES = listOf("OBD", "ELM", "V-LINK", "VLINK", "KONNWEI", "VGATE", "ICAR", "OBDLINK", "CARISTA", "VEEPEAK",
            "MPC", "MULTITRONICS")

        fun start(ctx: Context, action: String? = null) {
            val i = Intent(ctx, EcuService::class.java).setAction(action)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }
    }
}

/** See [EcuService.tcuMiss]. */
internal enum class TcuMiss { NONE, DROP_FWD, BACK_OFF }

/**
 * Autostart: a real boot, a "quick boot", or ACC on after the FYT/Teyes head unit slept (those units mostly
 * sleep instead of shutting down, so BOOT_COMPLETED alone is not enough). Which ACC broadcast a given firmware
 * sends varies, so several known ones are listed in the manifest.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        com.o2z.subidash.light.RunTrail.note("boot receiver: ${intent.action}")
        SsmTrace.log("boot receiver: ${intent.action}", keep = true)
        Repo.init(context)
        val s = Repo.settings
        // after an update the service was running before: it comes back whatever the autostart says
        val updated = intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        // Android 12+ refuses a foreground service started from the background (ACC_ON is no boot broadcast): logged, the
        // app's own start or the activity brings it up then
        if (updated || s.autostartService || s.autostartApp) {
            runCatching { EcuService.start(context) }.onFailure { SsmTrace.log("boot receiver: service start refused: $it", keep = true) }
        }
        // allowed from the background only with "display over other apps" (Android 10+)
        if (!updated) WakeWatch.openApp(context)
    }
}
