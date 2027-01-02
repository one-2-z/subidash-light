package com.o2z.subidash.light.service

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.IBinder
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.o2z.subidash.light.data.Failure
import com.o2z.subidash.light.data.LinkState
import com.o2z.subidash.light.data.afterLinkLoss
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.lhNow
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
import com.o2z.subidash.light.ssm.UsbStreams
import com.o2z.subidash.light.ssm.Op2KLineTransport
import com.o2z.subidash.light.ssm.Op2CanTransport
import com.o2z.subidash.light.ssm.OpenPort2
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmExchangeResult
import com.o2z.subidash.light.ssm.SsmTrace
import com.o2z.subidash.light.ssm.SsmTransport
import com.o2z.subidash.light.ssm.LearnedValues
import com.o2z.subidash.light.ssm.toHex
import com.o2z.subidash.light.ssm.EcuSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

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
    private val motionOwner = Any()
    private val serviceReady = kotlinx.coroutines.CompletableDeferred<Unit>()
    private val gps by lazy { GpsController(applicationContext) }
    private val headUnitAwakeGuard by lazy { HeadUnitAwakeGuard(this) { scope.isActive } }
    private val notificationFactory by lazy { EcuNotificationFactory(this) }
    private val usbDiscovery = UsbAdapterDiscovery()
    private val ssmAddressNegotiator by lazy {
        SsmAddressNegotiator { romId -> Repo.linkMessage.value = "Подбираю параметры ЭБУ $romId…" }
    }
    private val ssmConnectionChecks by lazy {
        SsmConnectionChecks(
            publishVin = { Repo.vin.value = it },
            onTestModeDetected = {
                Alerts.raise(
                    "testMode", "ЭБУ видит замкнутые разъёмы тест-режима (зелёные, под рулём): «чек» мигает и ЭБУ может записать " +
                        "ложные ошибки. Разъедините их, если не проводите диагностику. Тот же признак может дать кабель, " +
                        "вставленный в разъём до включения зажигания: попробуйте вынуть его и включить зажигание ещё раз",
                    Alerts.Level.WARN, 60 * 60_000L,
                )
            },
        )
    }
    private val romIamReader by lazy { RomIamReader(this) { guard.romIam = it } }
    private val passiveSsmObserver by lazy {
        PassiveSsmObserver(
            onSnapshot = { snapshot, now -> onSnapshot(snapshot, now, emptyMap()) },
            onIdle = { tracker.tick(it) },
        )
    }
    private val canSessionRunner by lazy {
        CanSessionRunner(
            serviceActive = { scope.isActive },
            demoActive = { Repo.settings.demo },
            ecuLeasePermitted = { SensorBoxLink.ecuLease?.permitted != false },
            selectCar = { carFromEcu(it) },
            clearWatches = { ecuWatch.clear(); tcuWatch.clear() },
            onSilentBus = { tracker.tick(it) },
            onSnapshot = { snap, now -> onSnapshot(snap, now) },
        )
    }
    private val multitronicsRunner by lazy {
        MultitronicsSessionRunner(
            serviceActive = { scope.isActive },
            clearWatches = { ecuWatch.clear(); tcuWatch.clear() },
            onSilentResponse = { tracker.tick(it) },
            onSnapshot = { snap, now -> onSnapshot(snap, now) },
            closeLogger = ::closeLogger,
        )
    }
    private val demoSessionRunner by lazy {
        DemoSessionRunner(
            serviceActive = { scope.isActive },
            resetGuard = { guard.reset() },
            resetKnock = { knock.reset(it, record = false) },
            processKnock = { knock.process(it, record = false) },
            addHistory = { addHistory(it) },
            processExtras = { snap, now -> extras(snap, now) },
            lockUp = { tcu, rpm, now -> tcuPoller.lockUp(tcu, rpm, now) },
            restoreRules = { RulesHost.restore(this) },
        )
    }
    private val obdSessionRunner by lazy {
        ObdSessionRunner(
            context = this,
            serviceActive = { scope.isActive },
            ecuLeasePermitted = { SensorBoxLink.ecuLease?.permitted != false },
            clearWatches = { ecuWatch.clear(); tcuWatch.clear() },
            onSilentPoll = { tracker.tick(it) },
            onSnapshot = { snap, now -> onSnapshot(snap, now) },
            obdbPoller = { vin -> obdbPoller(vin) },
            codeWatch = codeWatch,
            closeLogger = ::closeLogger,
        )
    }
    private val shutdownTicket = serviceShutdownBarrier.register()
    private val codeWatch = CodeWatch()
    private val ssmDtcStatusPoller by lazy { SsmDtcStatusPoller(this, codeWatch) }
    private val ssmPublication by lazy {
        SessionHandlePublication(
            owner = this,
            mutex = EcuLink.mutex,
            currentHandle = { EcuLink.client },
            currentOwner = { EcuLink.clientOwner },
            publishHandle = { client, owner ->
                EcuLink.client = client
                EcuLink.clientOwner = owner
            },
            retireQueued = { EcuLink.retireQueuedClearRequest(it) },
            closeHandle = { it.close() },
        )
    }
    private var pollJob: Job? = null
    private val adapterLifecycle = AdapterLifecycleGate(initiallyReleased = Repo.adapterReleased.value)
    private val knock by lazy { KnockWatch(this) }
    private val guard = EngineGuard()
    private val trackerLazy = lazy { TripTracker(this) { knock.reset(it); guard.newTrip(it) } }
    private val tracker by trackerLazy
    @Volatile private var trackerShutdown = false
    private val battery by lazy { BatteryMonitor(this) }
    private var mafDropLogged = false
    private val recorders = CsvRecorders(Repo.recording, Repo.logFile, Repo.episodeFile, ::openCsv) { episode ->
        if (episode) Toasts.show("Не удалось записать эпизод. Проверьте свободное место.")
        else Toasts.show("Не удалось записать основной лог. Проверьте свободное место и доступ к папке.")
    }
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

    private val phoneReads by lazy {
        if (com.o2z.subidash.light.isPhone(this)) {
            PhoneReadWindow(android.os.SystemClock::uptimeMillis) { SsmTrace.gap(it) }
        } else null
    }

    /** After ACC sleep: GPS again (it often stalls) and the dashboard on screen if the driver wants it. */
    private val wakeWatch by lazy {
        WakeWatch(this, onSleptWake = {
            // an adapter that wakes with the car is still booting: tries from the start, not after the last sleep's pause
            Repo.autoBtPause.reset()
            com.o2z.subidash.light.data.DeviceTier.newSession()
            // the SensorBox may have dropped off with the USB in the sleep: every device is asked again
            SensorBoxLink.wake()
            ScreenLink.usbChanged()
        }, onScreen = { on ->
            phoneReads?.screen(on, android.os.SystemClock.elapsedRealtime())
        }) {
            scope.launch(Dispatchers.Main) {
                runCatching { startGpsSafely() }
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
        scope.launch {
            try {
                ServiceRestoreAdmission.duringServiceInitialization {
                    // Do not install process-wide workers until every predecessor has completed its full shutdown.
                    // Keep this inside restore admission so a restore cannot swap files during the wait/startup.
                    serviceShutdownBarrier.awaitPredecessors(shutdownTicket)
                    initializeAfterAdmission(createdAt)
                }
                serviceReady.complete(Unit)
            } catch (failure: Throwable) {
                serviceReady.completeExceptionally(failure)
                throw failure
            }
        }
    }

    /** All service-owned workers and observers are installed under the restore admission gate. */
    private suspend fun initializeAfterAdmission(createdAt: Long) {
        scope.ensureActive()
        SsmTrace.init(this)
        AudioWatch.start(this, this)
        // the open folder for own RomRaider files, there from the first start for a file manager to find
        scope.launch { com.o2z.subidash.light.data.EcuDefs.prepareFolder(this@EcuService) }
        Alerts.init(this)
        Motion.start(applicationContext, motionOwner)
        // the feature switched in the settings: the sensor follows
        scope.launch { Repo.featureVersion.collect { Motion.start(applicationContext, motionOwner) } }
        scope.launch { linkLossWatch() }
        startGpsSafely()
        battery // restore the last battery readings for the UI right away
        guard.analyzer = RulesHost.create(this)
        guard.ctx = applicationContext
        Fyt.bind(application)
        pollJob = scope.launch { pollLoop() }
        (getSystemService(Context.USB_SERVICE) as UsbManager).let { usb ->
            RelayEngine.start(scope)
            SensorBoxLink.start(scope, usb, { SensorBoxLink.drivers(usb).let { it + usbDiscovery.unknownSerial(usb, it).filterNot(usbDiscovery::isUnitChip) } },
                { usbDiscovery.isOp2(it) || usbDiscovery.isOp13(it) || usbDiscovery.isCanable(it) }) { requestUsbPermission(usb, it) }
            InnovateLink.start(scope, this, usb)
            ScreenLink.start(scope, this, usb) { requestUsbPermission(usb, it) }
        }
        wakeWatch.start(scope)
        if (!com.o2z.subidash.light.isPhone(this)) scope.launch { headUnitAwakeGuard.run() }
        scope.launch(Dispatchers.Main) {
            while (isActive) { delay(30_000); runCatching { gps.watchdog { startGpsSafely() } } }
        }
        scope.launch {
            while (isActive) {
                Housekeeping.run(this@EcuService, Repo.logFile.value, Repo.episodeFile.value)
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
        scope.launch {
            serviceReady.await()
            when (intent?.action) {
                ACTION_RESET_TRIP -> tracker.resetTrip()
                ACTION_START_GPS -> {
                    startGpsSafely()
                }
                ACTION_RELEASE -> releaseAdapter()
                ACTION_RECONNECT -> reconnectAdapter()
                ACTION_EXIT -> {
                    val allowed = withContext(Dispatchers.Main.immediate) {
                        com.o2z.subidash.light.ui.allowAppExit(this@EcuService)
                    }
                    if (!allowed) return@launch
                    com.o2z.subidash.light.RunTrail.note("exit by the user (notification)")
                    withContext(Dispatchers.Main.immediate) { LocalMusic.stopForExit(this@EcuService) }
                    exitRequested.tryEmit(Unit)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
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
        InnovateLink.stop()
        AudioWatch.stop(this)
        // Android calls onDestroy on main. Do not checkpoint TripTracker here: its synchronized database flush can
        // wait behind an in-flight sample and stall the main thread. Once every child has stopped, shutdownTracker()
        // performs the final save on IO before the logger is closed. The callback also covers non-USB sessions.
        scope.coroutineContext[Job]?.invokeOnCompletion {
            CoroutineScope(Dispatchers.IO).launch {
                Motion.stop(motionOwner)
                shutdownTracker()
                closeLogger()
                if (activeInstance === this@EcuService) activeInstance = null
                serviceShutdownBarrier.complete(shutdownTicket)
            }
        }
        scope.cancel()
        Motion.stop(motionOwner)
        gps.stop()
        super.onDestroy()
    }

    /** Stop every IO writer and persist the last trip/bucket before a backup replaces the database. */
    private suspend fun quiesceForRestore() {
        scope.coroutineContext[Job]?.cancelAndJoin()
        Motion.stop(motionOwner)
        shutdownTracker()
    }

    @Synchronized
    private fun shutdownTracker() {
        if (trackerShutdown) return
        trackerShutdown = true
        if (trackerLazy.isInitialized()) runCatching { tracker.shutdown() }
    }

    /** Unpublish and close the session-owned client while excluding one-off UI requests. */
    private suspend fun closePublishedClient() {
        withContext(NonCancellable) {
            ssmPublication.closeOwned()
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
            val now = android.os.SystemClock.elapsedRealtime()
            if (Repo.rrValues.value.isNotEmpty()) Repo.rrAgeTick.value = now
            if (loss.due(Repo.link.value, now, Repo.linkHoldUntil.value)) {
                SsmTrace.log("link lost for ${com.o2z.subidash.light.data.LINK_LOSS_MS} ms: values cleared")
                Repo.live.value = EcuSnapshot()
                Repo.tcu.value = null
                // what the guard and the trip show of the moment, and the SSM values, go with it; totals and latches stay
                Repo.guard.value = Repo.guard.value.afterLinkLoss()
                Repo.trip.value = Repo.trip.value.afterLinkLoss()
                Repo.rrValues.value = emptyMap()
                com.o2z.subidash.light.data.RrValueAge.clear()
                Repo.rrSession.value++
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

    private suspend fun pollLoop() {
        // The adapter lease alone is insufficient: its old holder can release it before the old root scope's
        // completion callback has persisted TripTracker and closed the logger. Do not let this instance touch
        // shared trip/database state until every predecessor has completed its full shutdown.
        serviceShutdownBarrier.awaitPredecessors(shutdownTicket)
        // Cancel and join the entire polling session before transferring the adapter. This also
        // covers a sticky restart during recovery, when there may be no live diagnostic client.
        (application as com.o2z.subidash.light.SubiDashApplication).programming.paused.collectLatest { paused ->
            if (!paused) ecuAdapterSessionLease.withLease {
                try { pollLoopSession() }
                finally { phoneReads?.disconnect(android.os.SystemClock.elapsedRealtime()) }
            }
        }
    }

    /** A broken remote CAN source must cost one retry, not terminate the service's only reconnect loop. */
    private suspend fun runCanSessionSafely(label: String, block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        SsmTrace.log("$label: $failure")
        Repo.link.value = LinkState.ERROR
        Repo.linkMessage.value = Failure.link(failure, LinkMessages.LINK_ERROR)
        false
    }

    /** The lease covers every transport type and is held until the previous poll loop has completed its cleanup. */
    private suspend fun pollLoopSession() {
        val usb = getSystemService(Context.USB_SERVICE) as UsbManager
        var noCableSince = System.currentTimeMillis()
        while (kotlinx.coroutines.currentCoroutineContext().isActive && scope.isActive && !Repo.adapterReleased.value) {
            phoneReads?.disconnect(android.os.SystemClock.elapsedRealtime())
            val s = Repo.settings
            if (s.demo) { demoLoop(); continue }
            if (Repo.linkDemo.value) {
                Repo.adapterFound.value = "Демо Link: CANable не нужен"
                val completed = runCanSessionSafely("Link demo CAN") {
                    com.o2z.subidash.light.ssm.LinkDemo().use { canSession(it, 500) { Repo.linkDemo.value } }
                }
                if (!completed) delay(2000)
                continue
            }
            SsmTrace.enabled = s.traceEnabled
            SsmTrace.polling = false
            tracker.tick(System.currentTimeMillis())
            // per connection: an error before this one's ECU init is not the previous ROM's or its stream's
            activeRomId = null
            streamInitAtMs = 0L
            ecuInitAtMs = 0L
            // Until this connection answers its own init, no previous ECU or TCU ROM may be reused by UI/diagnostics.
            // Share the publication lock with DTC snapshot finalization so an old poll cannot republish stale values.
            EcuLink.mutex.withLock {
                Repo.ecuInit.value = null
                com.o2z.subidash.light.data.MixtureDisplay.identify(null, null)
                Repo.ecuInitRaw.value = null
                Repo.tcuInit.value = null
            }
            val kind = s.adapter
            when (kind) {
                "elm_bt" -> { bluetoothSession(s.btAddress, s.btName); delay(3000); continue }
                "mt_bt" -> { bluetoothSession(s.btAddress, s.btName, multitronics = true); delay(3000); continue }
                "elm_wifi" -> { wifiSession(explicit = true); delay(3000); continue }
                // a CAN adapter on Bluetooth or Wi-Fi (RealDash CAN, GVRET); on USB it is found below
                "canable" -> if (com.o2z.subidash.light.data.CanConfig.transport != "usb") {
                    runCanSessionSafely("Remote CAN") { canRemoteSession() }
                    delay(2000)
                    continue
                }
            }
            val all = usbDiscovery.findAllDrivers(usb)
            logUsbDevices(usb, all)
            // the SensorBox (an Arduino next to the cable) and devices still being asked whether they are it
            // a head unit's own serial chip is no cable at all, one whose writes kept timing out goes after the others (see UsbPick)
            usbPick.seen(all.map { it.device.deviceName }.toSet())
            val drivers = usbPick.order(SensorBoxLink.forEcu(all).filterNot(usbDiscovery::isUnitChip), { it.device.deviceName }, usbDiscovery::isUnitChip)
            pickedFrom = drivers.filter { takes(kind, it) }.associate { it.device.deviceName to usbDiscovery.isUnitChip(it) }
            val driver = pickDriver(kind, drivers)
            // a serial chip is plugged in and the loop may not have it: say why, once per change («не видит адаптер»
            // with a [serial] CH340 in the list and no session line)
            val kept = if (driver != null) "" else all.mapNotNull { d -> (if (usbDiscovery.isUnitChip(d)) "a head unit's own chip" else SensorBoxLink.whyNotForEcu(d))?.let { "%04X:%04X %s".format(d.device.vendorId, d.device.productId, it) } }.joinToString("; ")
            if (kept != lastKept) { lastKept = kept; if (kept.isNotEmpty()) SsmTrace.log("USB serial not for the ECU loop: $kept", keep = true) }
            // no CANable on USB: a SensorBox with CAN (an ESP32-S3, firmware 6+) takes its place. Its CAN is switched on by
            // hand, so it goes before a USB serial chip that would only be asked what protocol it speaks (CanLinks); a
            // protocol picked by hand keeps that chip
            val unknownChip = driver != null && !usbDiscovery.isCanable(driver) && com.o2z.subidash.light.data.CanConfig.protocol == "auto"
            if ((driver == null || unknownChip) && kind == "canable" && com.o2z.subidash.light.data.BoxCanBus.available()) {
                Repo.adapterFound.value = "SensorBox → CAN (${com.o2z.subidash.light.data.BoxCan.speedTitle(com.o2z.subidash.light.data.BoxCan.cfg.value.kbit)})"
                runCanSessionSafely("SensorBox CAN") { boxCanSession() }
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
                val sinceCable = android.os.SystemClock.elapsedRealtime() - lastHadCableMs
                Repo.linkMessage.value = LinkMessages.missingAdapter(
                    kind, otherSerial = drivers.isNotEmpty(),
                    recent = lastHadCableMs > 0L && sinceCable in 0..300_000L,
                    shared = s.lineShared,
                    candleLight = kind == "canable" && usb.deviceList.values.any {
                        com.o2z.subidash.light.ssm.Slcan.isCandleLight(it.vendorId, it.productId)
                    },
                )
                delay(2000)
                continue
            }
            noCableSince = System.currentTimeMillis()
            // next no-cable gap gets its own OTG host-mode shove: a user who cycles the ignition hourly needs it each time
            triedHostFix = false
            val access = requestUsbPermission(usb, driver.device)
            if (access != UsbAccess.GRANTED) {
                val (state, message) = LinkMessages.usbAccess(access)
                Repo.adapterFound.value = ""
                Repo.link.value = state
                Repo.linkMessage.value = message
                delay(if (access == UsbAccess.MISSING) 500 else 3000)
                continue
            }
            if (!SensorBoxLink.claimForEcu(driver)) {
                Repo.adapterFound.value = ""
                Repo.link.value = LinkState.CONNECTING
                Repo.linkMessage.value = "USB-порт пока недоступен. Дождитесь повторной попытки"
                delay(500)
                continue
            }
            Repo.link.value = LinkState.CONNECTING
            val opening = runCatching { usb.openDevice(driver.device) }
            val conn = opening.getOrNull()
            if (conn == null) {
                // Android could not provide a connection. Release the lease before waiting. Only a
                // failed serial port open is evidence for a bus reset.
                val permitted = SensorBoxLink.ecuLease?.permitted == true
                SensorBoxLink.releaseEcu()
                if (permitted) {
                    Repo.link.value = LinkState.ERROR
                    Repo.adapterFound.value = ""
                    Repo.linkMessage.value = LinkMessages.usbOpen(opening.exceptionOrNull(), serial = false).message
                    waitUsbChange(usb, driver.device.deviceName, 2000L)
                }
                continue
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
            var portOpenFailed = false
            var openStep: UsbOpenFailures.Step? = null
            try {
                port.open(conn)
                portOpen = true
                openFailures.opened()
                lastHadCableMs = android.os.SystemClock.elapsedRealtime()
                val id = "%04X:%04X".format(driver.device.vendorId, driver.device.productId)
                when {
                    usbDiscovery.isCanable(driver) -> {
                        Repo.adapterFound.value = "USB $id → CANable (slcan)"
                        canableSession(port)
                    }
                    // the CAN adapter picked by hand, on a chip that is not the CANable's: RealDash CAN, GVRET or slcan
                    kind == "canable" && !usbDiscovery.isOp2(driver) && !usbDiscovery.isOp13(driver) -> canUsbSession(port, driver, id)
                    usbDiscovery.isOp2(driver) -> {
                        Repo.adapterFound.value = "USB $id → OpenPort 2.0"
                        op2 = OpenPort2(port).also { it.open() }
                        SsmTrace.log("OpenPort firmware ${op2.firmware}")
                        session(obd = { CanObd(openOp2(op2, false), "OpenPort 2.0") }) { kline -> openOp2(op2, kline) }
                    }
                    usbDiscovery.isOp13(driver) -> {
                        Repo.adapterFound.value = "USB $id → OpenPort 1.3"
                        session(klineOnly = true, obd = { kklObd(port, openPort13 = true) }) { _ -> KklTransport(port, openPort13 = true).also { it.open() } }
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
                            Repo.adapterFound.value = ""
                            Repo.link.value = LinkState.ERROR
                            Repo.linkMessage.value = LinkMessages.ELM_PROBE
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
                val openIssue = if (portOpen) null else LinkMessages.usbOpen(e, serial = true)
                if (SensorBoxLink.ecuLease?.permitted != false) {
                    Repo.link.value = LinkState.ERROR
                    if (!portOpen) Repo.adapterFound.value = ""
                    Repo.linkMessage.value = openIssue?.message ?: Failure.link(e, LinkMessages.LINK_ERROR)
                }
                if (!portOpen) {
                    // the chip did not even open (Roman's FT232R: «Reset failed: result=-1» every pass, see
                    // [UsbOpenFailures]). Not a session's error: the write-timeout streak and the stream blame stay as
                    // they are. A device taken by the wideband under us is not counted either
                    // Contention is not a wedged chip. Do not reset a port that is in use.
                    portOpenFailed = openIssue == LinkMessages.UsbOpenIssue.PORT && SensorBoxLink.ecuLease?.permitted == true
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
                    if (writeTimeoutStreak >= WRITE_TIMEOUT_STREAK) resetUsbBeforeClose = true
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
                if (resetUsbBeforeClose && !usbDiscovery.isUnitChip(driver)) runCatching { resetUsb(conn, driver.device.vendorId == 0x0403) }
                    .onFailure { SsmTrace.log("USB reset: $it") }
                runCatching { if (op2 != null) op2.close() else port.close() }
                runCatching { conn.close() }
                // still under the ECU's lease, so no other loop opens the device meanwhile
                if (portOpenFailed && SensorBoxLink.ecuLease?.permitted == true) {
                    // The starter may have disconnected the cable while open() or close() was blocked.
                    val device = driver.device
                    val stillPresent = runCatching {
                        val current = usb.deviceList[device.deviceName]
                        current != null && current.vendorId == device.vendorId && current.productId == device.productId
                    }.getOrNull()
                    openStep = openFailures.failed(device.deviceName, android.os.SystemClock.elapsedRealtime(), stillPresent)
                    if (openStep == UsbOpenFailures.Step.BUS_RESET) {
                        runCatching { busResetFresh(usb, device) }.onFailure { SsmTrace.log("USB reset: $it") }
                    }
                }
                openDevice = null
                SensorBoxLink.releaseEcu()
                closeLogger()
            }
            val step = openStep
            if (step != null) waitUsbChange(usb, driver.device.deviceName, openFailures.pauseMs(step))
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
            Repo.linkMessage.value =
                "Не удалось открыть USB-порт. Сбрасываю порт. Если ошибка повторится, переподключите кабель"
            SsmTrace.log("USB open failures × ${openFailures.streak}: resetDevice returned ${resetDevice(c)}")
        } finally { runCatching { c.close() } }
    }

    private suspend fun waitUsbChange(usb: UsbManager, path: String, ms: Long) =
        openFailures.waitUsbChange(path, ms, devices = { runCatching { usb.deviceList.keys.toSet() }.getOrNull() })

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
     * One plain read of [read]: with [slow] (a cable of one address per request) only what that round asks, the rest
     * as it last read (see [SlowPoll]).
     */
    private suspend fun readPlain(
        client: SsmClient,
        read: IntArray,
        slow: SlowPoll?,
        stats: PollStats,
        gentle: GentleKLinePoll?,
        retryingBase: Boolean = false,
    ): EcuCommandResult<ByteArray?> {
        stats.plan(android.os.SystemClock.elapsedRealtime(), if (slow == null) PollStats.Mode.PLAIN else PollStats.Mode.ROTATING,
            read, ecuWatch.addresses)
        val ask = slow?.plan(read) ?: read
        val result = gentle?.read(ask, ecuWatch.groups) ?: EcuLink.executeSsmCommandResult(
            kind = EcuCommandKind.POLL,
            expectedClient = client,
        ) {
            markTransportStarted()
            client.read(ask)
        }
        return when (result) {
            is EcuCommandResult.Completed -> {
                val got = result.value
                if (got == null) {
                    if (!client.transport.passive) stats.miss(android.os.SystemClock.elapsedRealtime(), retryingBase)
                    // A real ECU miss invalidates the cached pieces of a SlowPoll round, as before.
                    slow?.forget()
                    result
                } else if (slow != null) {
                    EcuCommandResult.Completed(slow.fill(read, ask, got))
                } else result
            }
            EcuCommandResult.NotSent -> {
                // A rejected command or an interrupted gentle round commits neither bytes nor rotation.
                slow?.rollbackPlan()
                result
            }
            is EcuCommandResult.OutcomeUnknown -> {
                // Transport was entered, but the result missed its command deadline: do not reuse old bytes.
                slow?.forget()
                result
            }
            is EcuCommandResult.Failed -> {
                // Queue-full and other pre-marker failures must not consume a rotating SlowPoll slice either.
                slow?.rollbackPlan()
                result
            }
        }
    }

    private suspend fun stopQueuedStream(client: SsmClient): Boolean? =
        when (val result = EcuLink.executeSsmCommandResult(EcuCommandKind.STREAM_STOP, expectedClient = client) {
            markTransportStarted()
            client.stopStream()
        }) {
            is EcuCommandResult.Completed -> result.value
            EcuCommandResult.NotSent -> null
            is EcuCommandResult.OutcomeUnknown -> result.cause?.let { throw it } ?: false
            is EcuCommandResult.Failed -> throw result.cause
        }

    private suspend fun startQueuedStream(
        client: SsmClient,
        addresses: IntArray,
        sink: (ByteArray) -> Unit,
    ): EcuCommandResult<Boolean> = EcuLink.executeSsmCommandResult(EcuCommandKind.STREAM_START, expectedClient = client) {
        markTransportStarted()
        client.startStream(addresses, sink)
    }

    /** [d] is one [pickDriver] may take for [kind]. */
    private fun takes(kind: String, d: UsbSerialDriver): Boolean = when (kind) {
        "op2" -> usbDiscovery.isOp2(d) || usbDiscovery.isOp13(d)
        "canable" -> usbDiscovery.isCanable(d) || (!usbDiscovery.isOp2(d) && !usbDiscovery.isOp13(d) && CanLinks.mayProbe(d.device.deviceName))
        "auto" -> true
        else -> !usbDiscovery.isOp2(d) && !usbDiscovery.isCanable(d)
    }

    private fun pickDriver(kind: String, drivers: List<UsbSerialDriver>): UsbSerialDriver? = when (kind) {
        // "OpenPort" picked for an OpenPort 1.3: it is a K-line cable like a KKL, just use it as one
        "op2" -> drivers.firstOrNull { usbDiscovery.isOp2(it) } ?: drivers.firstOrNull { usbDiscovery.isOp13(it) }
        // the CANable by its ids, else a USB serial chip to ask what CAN protocol it speaks (see CanLinks)
        "canable" -> drivers.firstOrNull { usbDiscovery.isCanable(it) }
            ?: drivers.firstOrNull { !usbDiscovery.isOp2(it) && !usbDiscovery.isOp13(it) && CanLinks.mayProbe(it.device.deviceName) }
        "auto" -> drivers.firstOrNull { usbDiscovery.isOp2(it) } ?: drivers.firstOrNull { usbDiscovery.isOp13(it) } ?: drivers.firstOrNull { usbDiscovery.isCanable(it) } ?: drivers.firstOrNull()
        else -> drivers.firstOrNull { !usbDiscovery.isOp2(it) && !usbDiscovery.isCanable(it) }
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
        Motion.resetSession(motionOwner)
        try { demoSessionRunner.run() } finally { Motion.resetSession(motionOwner) }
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
                Repo.linkMessage.value = "Не удалось распознать Multitronics ($name). Проверьте питание и выбор адаптера"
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
        val elmFailure = Repo.linkMessage.value
        val again = btSocket(addr, label, quiet = true)
        if (again == null || !multitronicsSession(again, name)) {
            // A failed optional probe must not leave "Connecting…" in place of the original failure.
            Repo.link.value = LinkState.ERROR
            Repo.linkMessage.value = elmFailure
        }
        return true
    }

    /** A serial port profile connection to the paired device [addr]; null (with the reason on screen) if none. */
    @SuppressLint("MissingPermission")
    private suspend fun btSocket(addr: String, label: String, quiet: Boolean): android.bluetooth.BluetoothSocket? {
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
                Repo.linkMessage.value = if (bt == null) "Bluetooth недоступен. Выберите другой способ подключения"
                    else "Bluetooth выключен. Включите его в настройках Android"
            }
            return null
        }
        val name = label.ifEmpty { addr }
        if (!quiet) Repo.link.value = LinkState.CONNECTING
        Repo.linkMessage.value = "Подключение к $name…"
        SsmTrace.log("=== Bluetooth $name $addr, шина ${Repo.settings.bus}")
        val device = bt.getRemoteDevice(addr)
        runCatching { bt.cancelDiscovery() }
        return BluetoothSppConnector.connect(device).getOrElse { failure ->
            SsmTrace.log("bt connect: $failure")
            if (!quiet) {
                Repo.link.value = LinkState.NO_CABLE
                Repo.linkMessage.value = Failure.adapterMessage(failure)
                    ?: LinkMessages.bluetoothFailed(name)
            }
            null
        }
    }

    /**
     * A Multitronics trip computer (MPC-800) on Bluetooth: it reads the car itself, we ask it for what it read, about
     * five times a second. False if it did not answer as one (the socket is closed either way).
     */
    private suspend fun multitronicsSession(sock: android.bluetooth.BluetoothSocket, name: String): Boolean {
        return multitronicsRunner.run(sock, name)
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
        val wifi = AdapterWifi.find(cm, host, manual = explicit)
        if (wifi == null) {
            if (explicit) {
                Repo.link.value = LinkState.NO_CABLE
                Repo.linkMessage.value = "Не удалось выбрать Wi-Fi адаптера. Проверьте IP и оставьте подключённой одну подходящую сеть."
            }
            return false
        }
        Repo.link.value = LinkState.CONNECTING
        Repo.linkMessage.value = "Подключение к Wi-Fi адаптеру $host:$port…"
        SsmTrace.log("=== Wi-Fi $host:$port, шина ${Repo.settings.bus}")
        val sock = try {
            connectCancellable(
                create = { wifi.network.socketFactory.createSocket() },
                connect = {
                    it.connect(wifi.endpoint(port), 2000)
                    it.tcpNoDelay = true
                },
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            SsmTrace.log("wifi connect: $e")
            if (explicit) {
                Repo.link.value = LinkState.NO_CABLE
                Repo.linkMessage.value = Failure.adapterMessage(e)
                    ?: LinkMessages.wifiFailed("$host:$port")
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
                Repo.adapterFound.value = ""
                Repo.linkMessage.value = Failure.adapterMessage(e) ?: LinkMessages.ELM_PROBE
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
            Repo.linkMessage.value = Failure.link(e, LinkMessages.LINK_ERROR)
            return true
        } finally {
            closePublishedClient()
            elm.close()
            closeLogger()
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

    private enum class BusRetirementAction { NONE, RETRY_BUS, REOPEN_ADAPTER }

    private class SsmSessionCleanupState {
        val learningDetourHold = LearningDetourHold()
        var pendingLearningRecovery: Pair<EcuLink.LearningRecoveryRequest, LearnedValues.Result?>? = null
        var activeLearningRecovery: EcuLink.LearningRecoveryRequest? = null
        var armed: Boolean = false
    }

    /** Retire/select outside the large session coroutine so its suspend state machine doesn't retain a bus index. */
    private suspend fun retireSessionBus(
        currentClient: SsmClient?,
        sessionTransport: SsmSessionTransportState,
        failure: Exception? = null,
    ): BusRetirementAction = when (val retired = sessionTransport.retire(currentClient) {
        Repo.link.value = LinkState.CONNECTING
    }) {
        SsmSessionTransportState.RetireResult.NotRetired -> BusRetirementAction.NONE
        is SsmSessionTransportState.RetireResult.RetryBus -> {
            if (retired.wasKline) {
                SsmTrace.log("K-line response boundary incomplete: reopening the same bus", keep = true)
                Repo.linkMessage.value = failure?.let(Failure::adapterMessage) ?: "Ответ K-line не завершён, переподключаю линию"
            } else {
                SsmTrace.log("CAN transaction incomplete: switching to K-line", keep = true)
                Repo.linkMessage.value = failure?.let(Failure::adapterMessage) ?: "CAN-обмен не завершён, проверяю K-line"
            }
            sessionTransport.selectBus(retired.index)
            BusRetirementAction.RETRY_BUS
        }
        SsmSessionTransportState.RetireResult.ReopenAdapter -> {
            SsmTrace.log("CAN transaction incomplete: reopening adapter before another request", keep = true)
            Repo.linkMessage.value = failure?.let(Failure::adapterMessage) ?: "CAN-обмен не завершён, переподключаю адаптер"
            BusRetirementAction.REOPEN_ADAPTER
        }
    }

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
        val cleanupState = SsmSessionCleanupState()
        try {
            runSsmSessionBody(klineOnly, klineListenOnlySupported, obd, open, cleanupState)
        } finally {
            if (cleanupState.armed) finishSsmSession(cleanupState)
        }
    }

    /** Keep the large polling coroutine separate from its suspending session finalizer. */
    private suspend fun runSsmSessionBody(
        klineOnly: Boolean,
        klineListenOnlySupported: Boolean,
        obd: (() -> ObdLink?)?,
        open: (Boolean) -> SsmTransport,
        cleanupState: SsmSessionCleanupState,
    ) {
        val buses = sessionBuses(klineOnly, Repo.settings.bus, Repo.settings.lineShared, klineListenOnlySupported)
        if (buses.isEmpty()) {
            Repo.link.value = LinkState.ERROR
            Repo.linkMessage.value = "ELM327 K-line не поддерживает пассивное чтение при подключённом втором приборе. Выберите CAN или другой адаптер."
            SsmTrace.log("ELM K-line skipped: another tester owns the K-line and ELM has no listen-only mode", keep = true)
            return
        }
        val sessionTransport = SsmSessionTransportState(buses, ssmPublication)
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
        val learningDetourHold = cleanupState.learningDetourHold
        val learningKlineDetour = LearningKlineDetour(
            lineShared = { Repo.settings.lineShared },
            detachCanClient = { currentClient, request ->
                ssmPublication.detach(
                    expected = currentClient,
                    beforeDetach = { request.result.ensureActive(); true },
                ) {
                    runCatching { currentClient.close() }
                        .onFailure { SsmTrace.log("learning CAN close: $it") }
                }
            },
            onDetourStarted = {
                Repo.linkHoldUntil.value = learningDetourHold.begin(android.os.SystemClock.elapsedRealtime())
                Repo.link.value = LinkState.CONNECTING
                Repo.linkMessage.value = "CAN отказал чтение Learning (NRC 12), пробую K-line"
                SsmTrace.log("learning: explicit CAN NRC 12, opening a temporary K-line session", keep = true)
            },
            openKline = { open(true) },
            syncListenOnly = { syncListenOnly(it) },
            beforeKlineInit = { openedKline ->
                if (openedKline is com.o2z.subidash.light.ssm.KLineTransport && !openedKline.listenOnly) {
                    delay(LISTEN_FIRST_MS)
                }
            },
            initializeKline = { klineClient, request ->
                when (val queued = EcuLink.executeSsmCommandResult(
                    kind = EcuCommandKind.INITIALIZE,
                    expectedClient = klineClient,
                    allowUnpublished = true,
                ) {
                    request.result.ensureActive()
                    markTransportStarted()
                    klineClient.init()
                }) {
                    is EcuCommandResult.Completed -> queued.value
                    EcuCommandResult.NotSent -> null
                    is EcuCommandResult.OutcomeUnknown -> queued.cause?.let { throw it } ?: null
                    is EcuCommandResult.Failed -> throw queued.cause
                }
            },
            onKlineReady = {
                Repo.linkHoldUntil.value = learningDetourHold.klineReady(android.os.SystemClock.elapsedRealtime())
            },
            publishAndReadLearning = { klineClient, retryInit, request ->
                EcuLink.mutex.withLock {
                    request.result.ensureActive()
                    ssmPublication.publishLocked(klineClient)
                }
                when (val queued = EcuLink.executeSsmCommandResult(
                    kind = EcuCommandKind.LEARNING,
                    timeoutMs = 180_000L,
                    expectedClient = klineClient,
                ) {
                    request.result.ensureActive()
                    markTransportStarted()
                    LearnedValues.read(this@EcuService, klineClient, retryInit, checkCancelled = {
                        request.result.ensureActive()
                        Repo.linkHoldUntil.value = learningDetourHold.klineProgress(android.os.SystemClock.elapsedRealtime())
                    })
                }) {
                    is EcuCommandResult.Completed -> queued.value
                    EcuCommandResult.NotSent -> null
                    is EcuCommandResult.OutcomeUnknown -> queued.cause?.let { throw it } ?: null
                    is EcuCommandResult.Failed -> throw queued.cause
                }
            },
            retireTemporary = { temporaryClient, temporaryTransport ->
                if (temporaryClient != null) {
                    ssmPublication.retireTransport(temporaryClient) {
                        runCatching { temporaryClient.close() }
                            .onFailure { SsmTrace.log("learning K-line close: $it") }
                    }
                } else {
                    runCatching { temporaryTransport?.close() }
                        .onFailure { SsmTrace.log("learning K-line close: $it") }
                }
            },
            finishDetour = {
                Repo.linkHoldUntil.value = learningDetourHold.beginCanRestore(android.os.SystemClock.elapsedRealtime())
            },
        )
        /** The session owner alone may change the bus; the original CAN adapter stays physically open. */
        suspend fun retryLearningOnKline(
            currentClient: SsmClient,
            currentInit: EcuInit,
            currentTransport: SsmTransport,
            request: EcuLink.LearningRecoveryRequest,
        ): Pair<Boolean, LearnedValues.Result?> =
            learningKlineDetour.retry(currentClient, currentInit, currentTransport, request, sessionTransport)
        // demo switched on: leave the car (the demo loop takes over)
        // Keep the initial hard window through the first blocking CAN open/init; refresh only between attempts.
        var canRestoreAttempted = false
        cleanupState.armed = true
        while (scope.isActive && !Repo.settings.demo && SensorBoxLink.ecuLease?.permitted != false) {
            if (cleanupState.pendingLearningRecovery != null && learningDetourHold.requiresCanRestore && canRestoreAttempted) {
                Repo.linkHoldUntil.value = learningDetourHold.canRestoreProgress(android.os.SystemClock.elapsedRealtime())
            }
            when (retireSessionBus(EcuLink.client, sessionTransport)) {
                BusRetirementAction.NONE -> Unit
                BusRetirementAction.RETRY_BUS -> silentRounds = 0
                BusRetirementAction.REOPEN_ADAPTER -> return
            }
            val kline = sessionTransport.buses[sessionTransport.busIndex % sessionTransport.buses.size]
            if (sessionTransport.transport == null || sessionTransport.transportKline != kline) {
                sessionTransport.transport?.close()
                sessionTransport.clearTransport()
                val openedTransport = open(kline)
                sessionTransport.setTransport(openedTransport, kline)
                syncListenOnly(openedTransport)
                // a laptop or a gauge already polling: heard before our first request, not garbled by it
                if (openedTransport is com.o2z.subidash.light.ssm.KLineTransport && !openedTransport.listenOnly) delay(LISTEN_FIRST_MS)
            }
            val activeTransport = sessionTransport.transport ?: continue
            syncListenOnly(activeTransport)
            val client = SsmClient(activeTransport)
            EcuLink.mutex.withLock {
                ssmPublication.publishLocked(client)
                // This client has not identified its ECU yet. Do not pair it with the previous client's ROM metadata.
                Repo.ecuInit.value = null
                com.o2z.subidash.light.data.MixtureDisplay.identify(null, null)
                Repo.ecuInitRaw.value = null
                Repo.tcuInit.value = null
            }
            // a laptop already on the line: listen to it before we even say hello
            if (activeTransport.passive) {
                passiveSsmObserver.passiveRound(activeTransport, EcuParams.pollAddresses, emptySet())
                continue
            }
            val (initResult, answer) = try {
                EcuLink.executeSsmCommandOrThrow(EcuCommandKind.INITIALIZE, expectedClient = client) {
                    markTransportStarted()
                    val result = client.initDetailed()
                    result to client.decodeInit(result)
                } ?: continue
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                when (retireSessionBus(client, sessionTransport, e)) {
                    BusRetirementAction.NONE -> throw e
                    BusRetirementAction.RETRY_BUS -> silentRounds = 0
                    BusRetirementAction.REOPEN_ADAPTER -> return
                }
                if (cleanupState.pendingLearningRecovery != null) {
                    canRestoreAttempted = true
                    Repo.linkHoldUntil.value = learningDetourHold.canRestoreProgress(android.os.SystemClock.elapsedRealtime())
                }
                continue
            }
            if (cleanupState.pendingLearningRecovery != null) {
                // The first potentially slow CAN open/init has now returned; retries get a shorter refreshed window.
                canRestoreAttempted = true
                    Repo.linkHoldUntil.value = learningDetourHold.canRestoreProgress(android.os.SystemClock.elapsedRealtime())
            }
            if (answer == null && activeTransport.passive) continue
            // no answer to the diagnostics, but the bus talks by itself: show what it says
            if (answer == null && !kline && Repo.settings.canListen && com.o2z.subidash.light.ssm.CanBroadcast.fresh()) {
            passiveSsmObserver.canOnlyRound()
                continue
            }
            if (answer == null) {
                Repo.link.value = LinkState.NO_ECU
                Repo.linkMessage.value = LinkMessages.initFailed(initResult, client.transport.name)
                tracker.tick(System.currentTimeMillis())
                // next: other DTR/RTS levels for a cable with a chip inside, else the other bus
                val modes = activeTransport.lineModes
                val roundDone = if (modes > 1) {
                    activeTransport.setLineMode(++lineMode)
                    lineMode % modes == 0
                } else {
                    sessionTransport.advanceBus()
                    sessionTransport.busIndex % sessionTransport.buses.size == 0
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
                    Repo.linkMessage.value = "Сбрасываю K-линию и повторяю подключение…"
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
                    Repo.linkMessage.value = "Переподключаю кабель…"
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
                    ssmPublication.retireTransport(client) {
                        activeTransport.close()
                    }
                    sessionTransport.clearTransport()
                    Repo.linkMessage.value = "Пробую стандартный OBD-II…"
                    var openedObd: ObdLink? = null
                    val obdOpen = EcuLink.executeDetachedBootstrap(EcuCommandKind.INITIALIZE, timeoutMs = 60_000L) {
                        markTransportStarted()
                        runCatchingExceptCancellation { obd()?.also { openedObd = it } }
                            .onFailure { SsmTrace.log("obd: $it") }
                            .getOrNull()
                    }
                    val link = when (obdOpen) {
                        is EcuCommandResult.Completed -> obdOpen.value
                        EcuCommandResult.NotSent -> null
                        is EcuCommandResult.OutcomeUnknown -> {
                            runCatching { openedObd?.close() }
                            obdOpen.cause?.let { SsmTrace.log("obd bootstrap outcome unknown: $it") }
                            null
                        }
                        is EcuCommandResult.Failed -> {
                            SsmTrace.log("obd bootstrap failed: ${obdOpen.cause}")
                            null
                        }
                    }
                    if (link != null && obdSession(link)) silentRounds = 0
                    else if (initResult is SsmExchangeResult.AdapterRefused && initResult.busInitAfterAtbi) {
                        Repo.linkMessage.value = Failure.ELM_KLINE_BYPASS
                    }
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
            cleanupState.pendingLearningRecovery?.let { (request, recovered) ->
                val sameEcu = restoredLearningCanMatches(activeTransport.isCan, request.init, init)
                EcuLink.clearLearningRecovery(request)
                request.result.complete(recovered.takeIf { sameEcu })
                SsmTrace.log(if (sameEcu && recovered != null) "learning: original CAN session restored after K-line retry"
                    else "learning: original CAN session was not restored to the same ECU after K-line retry", keep = true)
                cleanupState.pendingLearningRecovery = null
            }
            if (init !== answer) SsmTrace.log("capability bits set by hand: ${com.o2z.subidash.light.data.EcuCaps.forced(init.romId).joinToString(" ") { "${it.first}.${it.second}" }}")
            ecuReadLimits[init.romId]?.let { client.presetReadLimit(it); SsmTrace.log("ECU: reading by ${client.ecuReadLimit}, as learnt earlier") }
            (activeTransport as? com.o2z.subidash.light.ssm.KLineTransport)?.let { kl ->
                if (init.romId in longGapRoms && !kl.longGap) { kl.longGap = true; SsmTrace.log("K-line: the long gap before each request, this ECU went mute earlier") }
            }
            val publishedInit = EcuLink.mutex.withLock {
                if (EcuLink.client !== client) false else {
                    Repo.ecuInitRaw.value = answer
                    Repo.ecuInit.value = init
                    // A transport/client replacement starts a new TCU identity too. Never reuse the prior
                    // client's TCU ROM if this session's TCU init later stays silent.
                    Repo.tcuInit.value = null
                    true
                }
            }
            if (!publishedInit) continue
            SensorBoxLink.noteEcuAnswered()
            runCatching { carFromEcu(init.romId) }
            Repo.link.value = LinkState.CONNECTED
            if (learningDetourHold.phase == LearningDetourHold.Phase.CAN_RESTORE) {
                Repo.linkHoldUntil.value = learningDetourHold.complete()
            }
            val car = com.o2z.subidash.light.ssm.EcuIds.car(this, init.romId)
            com.o2z.subidash.light.data.MixtureDisplay.identify(init.romId, car)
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
            val gentlePoll = GentleKLinePoll(client) {
                scope.isActive && !Repo.settings.demo && capsSeen == Repo.capsVersion.value &&
                    SensorBoxLink.ecuLease?.permitted != false
            }
            val gentleProbe = gentlePoll.select(Repo.settings.gentleKLine)
            val addrs = ssmAddressNegotiator.choose(client, init, gentleProbe)
            if (gentleProbe != null && !gentleProbe.available()) {
                if (EcuLink.client !== client) return
                continue
            }
            if (addrs == null) {
                Repo.link.value = LinkState.ERROR
                Repo.linkMessage.value = "ЭБУ ${init.romId} ответил, но параметры не получены. Проверьте выбор параметров"
                delay(3000)
                continue
            }
            Repo.pollAddresses.value = addrs.size
            runSuspendCatching { ssmConnectionChecks.run(client, init) }
                .onFailure { SsmTrace.log("connect checks: $it") }
            runSuspendCatching { romIamReader.read(client, init) }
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
            tcuPoller.resetForEcuSession()
            SsmTrace.polling = true
            // «fast poll» (K-line): the ECU sends the values by itself, three times as often; off for this connection
            // when it doesn't, and for this ROM when its restarts have fallen silent (see StreamRestarts) or the host
            // kernel errored out on the big stream-init TX earlier in this run (see [usbGuiltyRoms])
            // the Fast Poll switch turned on again: this run's USB blame goes too (the stream restarts' count goes in off())
            Repo.fastPollRetry.value.let { if (it != fastPollRetrySeen) { fastPollRetrySeen = it; usbGuiltyRoms.clear(); streamBlame.clear(); earlyBlame.clear() } }
            val usbGuilty = init.romId in usbGuiltyRoms
            val streamOff = streamRestarts.off(init.romId) || usbGuilty
            val requested = Repo.settings.fastPollFor(init.romId)
            val kLine = activeTransport is com.o2z.subidash.light.ssm.KLineTransport
            if (kLine && !requested && !Repo.settings.gentleKLine && FastPollPolicy.needsOptIn(init.romId)) {
                SsmTrace.log("fast poll: plain requests on ROM ${init.romId} (ABS/DCCD precaution)")
                Alerts.raise("stiFastPoll", FastPollPolicy.NOTICE, Alerts.Level.INFO, 24 * 3600_000L, speak = false)
            }
            var fast = requested && kLine && !streamOff
            if (streamOff && requested) SsmTrace.log(
                if (usbGuilty) "fast poll: off for ROM ${init.romId}, host kernel errored out on stream earlier in this run, plain requests"
                else "fast poll: off for ROM ${init.romId} this drive, its stream restarts fell silent, plain requests"
            )
            val pollStats = PollStats(SsmTrace::gap)
            val fastFrames = StreamFrames(pollStats::discard)
            val crank = CrankWindow()
            val fastPlan = FastPollPlan(addrs, streamRestarts.starts, init.romId, init.ssmId, activeTransport.name)
            var fastAddrs: IntArray = addrs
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
            var retryBus = false
            val lamps = LampSession()
            Repo.lampSession.value = lamps
            client.onDiagnosticStart = pollStats::diagnosticPause
            try { while (scope.isActive && failures < 5 && !Repo.settings.demo && capsSeen == Repo.capsVersion.value &&
                SensorBoxLink.ecuLease?.permitted != false) {
                when (retireSessionBus(client, sessionTransport)) {
                    BusRetirementAction.NONE -> Unit
                    BusRetirementAction.RETRY_BUS -> {
                        retryBus = true
                        silentRounds = 0
                        break
                    }
                    BusRetirementAction.REOPEN_ADAPTER -> return
                }
                val pendingRecovery = cleanupState.pendingLearningRecovery
                if (pendingRecovery?.first?.result?.isActive == false) {
                    val abandoned = pendingRecovery.first
                    EcuLink.clearLearningRecovery(abandoned)
                    cleanupState.pendingLearningRecovery = null
                }
                if (cleanupState.pendingLearningRecovery == null) {
                    // Claim under EcuLink.mutex: a stale local request must not clear a newer UI request.
                    val request = EcuLink.takeLearningRecovery()
                    if (request != null) {
                        /** A request this session cannot serve (another ECU, a line that is not ours): answered with nothing. */
                        suspend fun decline() {
                            cleanupState.activeLearningRecovery = request
                            request.result.complete(null)
                            cleanupState.activeLearningRecovery = null
                        }
                        when {
                            !request.result.isActive -> Unit
                            !request.init.romId.equals(init.romId, true) || !request.init.ssmId.equals(init.ssmId, true) -> decline()
                            activeTransport.passive -> decline()
                            activeTransport is com.o2z.subidash.light.ssm.KLineTransport -> {
                                cleanupState.activeLearningRecovery = request
                                val recovered = try {
                                    when (val queued = EcuLink.executeSsmCommandResult(
                                        kind = EcuCommandKind.LEARNING,
                                        timeoutMs = 180_000L,
                                        expectedClient = client,
                                    ) {
                                        request.result.ensureActive()
                                        markTransportStarted()
                                        LearnedValues.read(this@EcuService, client, init, checkCancelled = { request.result.ensureActive() })
                                    }) {
                                        is EcuCommandResult.Completed -> queued.value
                                        EcuCommandResult.NotSent -> null
                                        is EcuCommandResult.OutcomeUnknown -> queued.cause?.let { throw it } ?: null
                                        is EcuCommandResult.Failed -> throw queued.cause
                                    }
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                    if (request.result.isCancelled) null else throw e
                                } catch (e: Exception) {
                                    SsmTrace.log("learning K-line retry failed: ${e.javaClass.simpleName}")
                                    null
                                }
                                request.result.complete(recovered)
                                cleanupState.activeLearningRecovery = null
                            }
                            activeTransport.isCan -> {
                                cleanupState.activeLearningRecovery = request
                                val (detoured, recovered) = retryLearningOnKline(client, init, activeTransport, request)
                                if (detoured) {
                                    cleanupState.pendingLearningRecovery = request to recovered
                                    cleanupState.activeLearningRecovery = null
                                    learningRecoveryDone = true
                                    break
                                }
                                request.result.complete(recovered)
                                cleanupState.activeLearningRecovery = null
                            }
                            else -> decline()
                        }
                    }
                }
                // «Сбросить ошибки» on the codes screen: the stream stops, the cable does OBD-II mode 04, the session ends and
                // starts SSM afresh (the codes go, the learned values stay: only «Сброс ЭБУ» writes SSM's clear memory)
                // Do not detach SSM from a line already known to be shared with another tester.
                val clearAsk = if (activeTransport.passive) null else EcuLink.claimClearRequest(client)
                if (clearAsk != null) {
                    when (val handoff = EcuLink.executeSsmOwnerTransaction(
                        kind = EcuCommandKind.MODE04,
                        timeoutMs = 120_000L,
                        expectedClient = client,
                    ) {
                        performMode04Handoff(
                            client,
                            activeTransport,
                            clearAsk,
                            obd,
                            ensureActiveBeforeTransport = { ensureActiveBeforeTransport() },
                            markTransportStarted = { markTransportStarted() },
                        )
                    }) {
                        is EcuCommandResult.Completed -> if (handoff.value) return
                        EcuCommandResult.NotSent -> withContext(NonCancellable) {
                            EcuLink.completeClearRequest(clearAsk, com.o2z.subidash.light.ui.DtcClearOutcome.NOT_SENT)
                        }
                        is EcuCommandResult.OutcomeUnknown -> {
                            withContext(NonCancellable) {
                                if (!clearAsk.isCompleted) {
                                    EcuLink.completeClearRequest(clearAsk, com.o2z.subidash.light.ui.DtcClearOutcome.UNKNOWN)
                                }
                            }
                            return
                        }
                        is EcuCommandResult.Failed -> {
                            withContext(NonCancellable) {
                                EcuLink.completeClearRequest(clearAsk, com.o2z.subidash.light.ui.DtcClearOutcome.NOT_SENT)
                            }
                            throw handoff.cause
                        }
                    }
                }
                syncListenOnly(activeTransport)
                if (activeTransport.passive) {
                    // the other tester's request has stopped the stream already
                    if (client.streaming && stopQueuedStream(client) == null) break
                    passiveSsmObserver.passiveRound(activeTransport, addrs, skip, afSensor, init.romId)
                    continue
                }
                passiveSsmObserver.resumedFromPassive(init.romId, client.transport.name)
                if (fast && !Repo.settings.fastPollFor(init.romId)) {
                    fast = false
                    if (stopQueuedStream(client) == null) break
                }
                if (fast) {
                    // the ticked parameters ride along in the stream, but each new list is read on its own first:
                    // an address this ECU doesn't know would silence the whole stream, not just them
                    if (ecuWatch.refresh() && client.streaming && stopQueuedStream(client) == null) break
                    // Reuse ordinary transmission/diagnostic stops. On an uninterrupted stream use the
                    // existing watch retry interval. Never insert another read before the base-only attempt.
                    if (client.streaming && (!ecuWatch.answers || fastPlan.separate) && ecuWatch.addresses.isNotEmpty() &&
                        android.os.SystemClock.elapsedRealtime() - fastWatchMs > 10_000) {
                        if (stopQueuedStream(client) != true) break
                    }
                    if (!client.streaming) {
                        if (activeTransport.passive || activeTransport.retired) continue
                        if (!ecuWatch.answers || (fastPlan.separate && fastRun > 0)) {
                            ecuWatch.poll(client)
                            fastWatchMs = android.os.SystemClock.elapsedRealtime()
                            if (activeTransport.passive || activeTransport.retired) continue
                        }
                        val alreadySeparate = fastPlan.separate
                        fastAddrs = fastPlan.select(ecuWatch.addresses, ecuWatch.answers, client.transport.maxReadAddrs, ecuWatch.profile)
                        if (!alreadySeparate && fastPlan.separate) SsmTrace.log("fast poll: read full watch separately")
                        pollStats.plan(android.os.SystemClock.elapsedRealtime(), PollStats.Mode.STREAM, fastAddrs, ecuWatch.addresses)
                        val read = fastAddrs
                        fastRun = 0
                        // A failed extended start must not disable a working base stream.
                        when (val started = startQueuedStream(client, read, fastFrames.begin())) {
                            is EcuCommandResult.Completed -> if (!started.value) {
                                pollStats.refused()
                                if (activeTransport.passive || activeTransport.retired) continue
                                if (fastPlan.retryBase(fastRun, !client.streaming, activeTransport.passive, activeTransport.retired,
                                        crank.active(android.os.SystemClock.elapsedRealtime()))) {
                                    SsmTrace.log("fast poll: extended start refused, trying base only")
                                    continue
                                }
                                fast = false
                                SsmTrace.log("fast poll: stream not started, plain requests")
                                continue
                            }
                            EcuCommandResult.NotSent -> break
                            is EcuCommandResult.OutcomeUnknown -> {
                                started.cause?.let { throw it }
                                if (client.streaming) stopQueuedStream(client)
                                fast = false
                                SsmTrace.log("fast poll: stream start outcome unknown, plain requests")
                                continue
                            }
                            is EcuCommandResult.Failed -> throw started.cause
                        }
                        pollStats.streamStarted()
                        streamInitAtMs = android.os.SystemClock.elapsedRealtime()
                    }
                    val frame = fastFrames.receive {
                        client.streaming && EcuLink.client === client && !activeTransport.retired && !activeTransport.passive
                    }
                    val fastGot = android.os.SystemClock.elapsedRealtime()
                    val now = System.currentTimeMillis()
                    if (frame == null) {
                        if (EcuLink.client !== client || activeTransport.retired) break
                        // the cable was taken from us (its connection closed): nothing more will come
                        if (SensorBoxLink.ecuLease?.permitted == false) break
                        // stopped by another request in between (trouble codes, a write): start it again
                        if (!client.streaming || activeTransport.passive) {
                            streamInitAtMs = 0L
                            continue
                        }
                        val stopped = stopQueuedStream(client)
                        streamInitAtMs = 0L
                        val retry = fastPlan.retryBase(fastRun, stopped == true, activeTransport.passive, activeTransport.retired,
                            crank.active(fastGot))
                        pollStats.miss(fastGot, retryingBase = retry)
                        if (stopped == null) break
                        if (activeTransport.passive || activeTransport.retired) continue
                        if (!stopped) break
                        if (retry) {
                            SsmTrace.log("fast poll: no first extended frame, trying base only")
                            continue
                        }
                        // no answers, or one or two as to a plain request: this ECU doesn't stream. One that has streamed
                        // in this connection does: its silence now is the ECU's, not the stream's (an alps unit lost
                        // the stream for the connection this way, the ECU mute a moment)
                        val starting = fastRun == 0 && crank.consume(fastGot)
                        if (!fastPlan.confirmed && !starting) {
                            fast = false
                            SsmTrace.log("fast poll: no stream from this ECU ($fastRun answers), plain requests")
                        } else {
                            // silent right after a restart (the transmission read in between): see StreamRestarts
                            val ignored = (activeTransport as? com.o2z.subidash.light.ssm.KLineTransport)?.ignoredRequests ?: 0
                            val n = if (starting) {
                                SsmTrace.log("fast poll: silent restart during engine start")
                                0
                            } else streamRestarts.silent(init.romId, fastRun, fastPlan.confirmed, ignored)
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
                    val raw = frame.bytes
                    sampleRecvMs = fastGot
                    sampleReadMs = -1L
                    sampleQueueMs = fastGot - frame.receivedMs
                    failures = 0
                    if (++fastRun == 1) streamRestarts.streamed(init.romId)
                    streamInitAtMs = 0L
                    if (cycle == 0) {
                        SsmTrace.log("fast poll: ${fastAddrs.size} addresses")
                        logFirstRead(addrs, raw)
                    }
                    var snap = EcuParams.decode(
                        fastAddrs, raw, now, skip, avcsSide = ecuWatch.avcsSide, romId = init.romId,
                    )
                    if (!afSensor) snap = snap.copy(lambda = null)
                    fastPlan.frame(fastRun)
                    crank.observe(snap.rpm, frame.receivedMs)
                    tcuPoller.engineFrame(client, snap.rpm, frame.receivedMs)
                    lamps.observe(snap, frame.receivedMs, LampPoll.STREAM)
                    pollStats.frame(fastGot, snap)
                    ecuWatch.take(fastAddrs, raw, receivedMs = frame.receivedMs)
                    onSnapshot(snap, now, ecuWatch.consumeFrame())
                    cycle++
                    // the transmission in between; its request stops the stream, the next round starts it again. The gap
                    // counts from the end of the last one, so the stream always runs [fastTcuGapMs] in between
                    if (Repo.settings.gearbox != "mt" && now - fastTcuMs >= streamRestarts.tcuGapMs(init.romId, Repo.settings.tcuEvery)) {
                        tcuPoller.poll(client, now, pollStats)
                        fastTcuMs = System.currentTimeMillis()
                    }
                    ssmDtcStatusPoller.pollIfDue(now, client)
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
                    slowPoll.alsoEvery = ecuWatch.addressesOf(internalParams)
                    slowPoll.watch(ecuWatch.groups, ecuWatch.preferred)
                    Repo.rrRotating.value = slowPoll.rounds(read) > 1 && joinWatch
                }
                val gentle = gentlePoll.select(Repo.settings.gentleKLine)
                if (gentle != null && EcuLink.client !== client) return
                var readResult = readPlain(client, read, if (useSlowPoll) slowPoll else null, pollStats, gentle,
                    retryingBase = extra.isNotEmpty())
                var raw = when (val result = readResult) {
                    is EcuCommandResult.Completed -> result.value
                    EcuCommandResult.NotSent -> continue
                    is EcuCommandResult.OutcomeUnknown -> {
                        result.cause?.let { throw it }
                        null
                    }
                    is EcuCommandResult.Failed -> throw result.cause
                }
                if (readResult is EcuCommandResult.Completed && raw == null && extra.isNotEmpty() && !activeTransport.passive) {
                    read = addrs
                    readResult = readPlain(client, read, if (useSlowPoll) slowPoll else null, pollStats, gentle)
                    raw = when (val result = readResult) {
                        is EcuCommandResult.Completed -> result.value
                        EcuCommandResult.NotSent -> continue
                        is EcuCommandResult.OutcomeUnknown -> {
                            result.cause?.let { throw it }
                            null
                        }
                        is EcuCommandResult.Failed -> throw result.cause
                    }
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
                val freshAddresses = if (useSlowPoll) slowPoll.receivedLast else read.take(raw.size).toSet()
                val readAges = if (useSlowPoll) slowPoll.ages(read) else null
                val expectedAgeMs = if (useSlowPoll) slowPoll.expectedAgeMs(read)
                    else com.o2z.subidash.light.data.RrValueAge.DEFAULT_VALUE_OLD_MS
                var snap = EcuParams.decode(
                    read, raw, now, skip, readAges, avcsSide = ecuWatch.avcsSide, romId = init.romId,
                )
                // SSM answers any address; an A/F byte from an ECU without the wideband sensor would fake
                // "enrichment" in the fuel calculation
                if (!afSensor) snap = snap.copy(lambda = null)
                if (EcuParams.RPM_H in freshAddresses && EcuParams.RPM_L in freshAddresses) {
                    tcuPoller.engineFrame(client, snap.rpm, plainGot)
                }
                val lampMode = when {
                    gentle != null -> LampPoll.GENTLE
                    useSlowPoll && slowPoll.rounds(read) > 1 -> LampPoll.ROTATING
                    else -> LampPoll.PLAIN
                }
                lamps.observe(snap, plainGot, lampMode)
                pollStats.frame(plainGot, snap, if (useSlowPoll) slowPoll.askedLast else null)
                if (read.size > addrs.size) ecuWatch.take(read, raw, freshAddresses, expectedAgeMs)
                else ecuWatch.pollAlongside(client, read, raw, freshAddresses, expectedAgeMs, gentle)
                onSnapshot(snap, now, ecuWatch.consumeFrame())
                // a short round of a slow cable (see SlowPoll) is not a whole one: the transmission about as often as before
                val tcuEvery = Repo.settings.tcuEvery.coerceAtLeast(1) * (if (useSlowPoll) slowPoll.shortRounds(read) else 1)
                if (++cycle % tcuEvery == 0 && Repo.settings.gearbox != "mt") tcuPoller.poll(client, now, pollStats)
                ssmDtcStatusPoller.pollIfDue(now, client)
            }
                if (activeTransport.retired) pollStats.lost()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (e is java.io.IOException || activeTransport.retired) pollStats.lost()
                when (retireSessionBus(client, sessionTransport, e)) {
                    BusRetirementAction.NONE -> throw e
                    BusRetirementAction.RETRY_BUS -> {
                        retryBus = true
                        silentRounds = 0
                    }
                    BusRetirementAction.REOPEN_ADAPTER -> return
                }
            } finally {
                Repo.lampSession.compareAndSet(lamps, null)
                client.onDiagnosticStart = null
                // the ECU would go on sending to nobody; whoever comes next starts from a quiet line (a cable taken
                // from us has no line left to quiet)
                if (client.streaming && SensorBoxLink.ecuLease?.permitted != false) {
                    runCatching { withContext(NonCancellable) { stopQueuedStream(client) } }
                }
                Repo.rrRotating.value = false
                fastFrames.reset()
                pollStats.finish(android.os.SystemClock.elapsedRealtime())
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
                closeLogger()
                continue
            }
            SsmTrace.keepPollTail(12)
            SsmTrace.log("ECU silent, polling stopped")
            // the hold and the init that follows take about 3.5 s (Серёга's Legacy BP on beta11: mute every 20 s to 3 min,
            // back each time): the last values stay meanwhile instead of dashes and a gap in every graph
            if (muteHold) Repo.linkHoldUntil.value = android.os.SystemClock.elapsedRealtime() + com.o2z.subidash.light.data.LINK_RECOVERY_MS
            // On a bus retry, keep the reason and CONNECTING state published by retireSessionBus.
            if (!retryBus) {
                Repo.link.value = LinkState.NO_ECU
                Repo.linkMessage.value = LinkMessages.LOST
            }
            closeLogger()
            // mute on a live line: the K-line held low now, not after five silent cycles and a round of DTR/RTS levels
            // (a Legacy BP lost 30 s each time, answering only once the line had been low; the cable just worked, so
            // its levels are right). Still silent after it: the round below, with its own hold and the reopen
            if (muteHold) {
                muteHold = false
                Repo.linkMessage.value = "Сбрасываю K-линию и повторяю подключение…"
                val kl = activeTransport as? com.o2z.subidash.light.ssm.KLineTransport
                if (kl?.holdLineLow(2500) == true) {
                    SsmTrace.log("ECU mute while the cable echoes: K-line held low 2.5 s at once")
                    kl.heardEcho = false
                    delay(500)
                }
            }
        }
    }

    /** Keep session teardown's suspension point out of the large polling coroutine state machine. */
    private suspend fun finishSsmSession(cleanupState: SsmSessionCleanupState) {
        withContext(NonCancellable) {
            // Also covers cancellation/early returns inside the polling loop before its normal tail is reached.
            SsmTrace.polling = false
            val learningDetourHold = cleanupState.learningDetourHold
            if (learningDetourHold.phase == LearningDetourHold.Phase.KLINE ||
                learningDetourHold.phase == LearningDetourHold.Phase.CAN_RESTORE) {
                Repo.linkHoldUntil.value = learningDetourHold.fail(android.os.SystemClock.elapsedRealtime())
            }
            EcuLink.mutex.withLock {
                // Keep the handle published for the adapter owner's outer finally, which closes the SsmClient
                // and its underlying transport after the session has finished its Learning mailbox cleanup.
                ssmPublication.retireQueuedOwnedLocked()
                val queued = EcuLink.takeLearningRecoveryLocked()
                // A K-line snapshot is published only after the original session reopens and the same ECU is verified.
                completeLearningRecoveryRequests(
                    cleanupState.pendingLearningRecovery?.first,
                    cleanupState.activeLearningRecovery,
                    queued,
                )
            }
        }
    }

    /** What the ECU really sends for the values some early ECUs lack (MAF, throttle, injection), skipped or not. */
    private fun logFirstRead(addrs: IntArray, raw: ByteArray) {
        val probe = intArrayOf(EcuParams.MAF_H, EcuParams.MAF_L, EcuParams.THROTTLE, EcuParams.INJ_PW)
        SsmTrace.log("first read, raw: " + probe.joinToString(" ") { a ->
            val i = addrs.indexOf(a)
            "%02X=%s".format(a, if (i in raw.indices) "%02X".format(raw[i].toInt() and 0xFF) else "--")
        })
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

    /** Session teardown also cancels a manual hold even if no file has opened yet. */
    private fun closeLogger() {
        recorders.close()
        csvSchema.clear()
        independent = IndependentSamples()
    }

    private var independent = IndependentSamples()
    private val sensorRuleMonitor = SensorRuleMonitor()

    private fun onSnapshot(raw0: EcuSnapshot, now: Long, ssm: Map<String, Double>? = null) {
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
        com.o2z.subidash.light.data.MixtureDisplay.sourceChanged(snap.alternateAfr)
        Repo.live.value = snap
        // after the value is out: the watch takes the speed and the voltage of this very sample, not the last one
        val published = android.os.SystemClock.elapsedRealtime()
        sampleGaps.tick(published)
        if (!Repo.linkDemo.value && !Repo.demoOn.value) phoneReads?.sample(published)
        addHistory(snap)
        battery.process(snap)
        // the Link demo's made-up drive is no trip of this car (as the regular demo's isn't)
        if (!Repo.linkDemo.value) tracker.process(snap, Repo.gps.value) // first: a new trip clears the knock events
        com.o2z.subidash.light.data.Scales.process(snap)
        val frame = ssm?.let { decoded ->
            val conflicts = Repo.rrTrustConflicts.value
            val ecu = decoded.filterKeys { it !in conflicts }
            val transmission = tcuWatch.consumeFrame()
            val tcu = independent.takeTcu(Repo.tcu.value, now)
            // Start from the received bytes. Applying the cached role overrides first would lose their origin.
            val current = guard.withDirectMap(raw0.thisFrame(), ecu)
                .saneMaf(com.o2z.subidash.light.data.Scales.maf.top.value)
            val measured = FrameReadings(current, ecu, tcu,
                if (tcu == null) emptyMap() else transmission.filterKeys { it !in conflicts },
                independent.takeGps(Repo.gps.value, now))
            if (Repo.settings.canListen) independent.withBus(measured, now, published) else measured
        }
        knock.process(frame?.engine ?: snap)
        extras(snap, now, frame)
        sensorRuleMonitor.process(frame)
        recordFrame(snap, frame)
        updateNotification()
    }

    private fun recordFrame(snap: EcuSnapshot, frame: FrameReadings?) {
        if (Repo.linkDemo.value || Repo.settings.demo) {
            closeLogger()
            return
        }
        val vehicle = LogVehicle(Repo.rrSession.value, Repo.ecuInit.value?.romId, Repo.vin.value)
        recorders.record(vehicle, (snap.rpm ?: 0) > 0, Repo.settings.logEnabled) {
            csvFrame(vehicle, snap, frame)
        }
    }

    private fun openCsv(frame: CsvFrame, episode: Boolean): CsvLogger {
        val layout = frame.layout
        val vehicle = layout.vehicle
        val rom = vehicle.rom
        return CsvLogger(LogDirs.dirFor(this, rom), layout.extras, rom, vehicle.vin.ifEmpty { null },
            rom?.let { com.o2z.subidash.light.ssm.EcuIds.car(this, it) }, layout.gearbox,
            layout.sources, layout.endpoints, frame.columns, episode)
    }

    private val csvSchema = CsvSchemaCache(
        endpoints = {
            buildMap {
                ecuWatch.catalogIdentity()?.let { put("ECU", it) }
                tcuWatch.catalogIdentity()?.let { put("TCU", it) }
            }
        },
        source = { p -> if (p.target == 2) tcuWatch.provenanceFor(p) else ecuWatch.provenanceFor(p) },
    )

    private fun csvFrame(vehicle: LogVehicle, snap: EcuSnapshot, frame: FrameReadings?): CsvFrame {
        val settings = Repo.settings
        val choice = CsvChoice(settings.watchIds, settings.logOff)
        val roles = guard.roleIds()
        val schema = csvSchema.resolve(CsvSchemaCache.Key(vehicle, choice, Repo.rrPolled.value, roles,
            Repo.internalWatch.value, settings.gearbox, Repo.defsVersion.value, Repo.customVersion.value, settings.loggerProfile))
        // Only values selected for this sample may reach either file, including while an old header settles.
        val cached = if (frame == null) com.o2z.subidash.light.data.RrValueAge.fresh(Repo.rrValues.value) else null
        val conflicts = Repo.rrTrustConflicts.value
        val rrFresh = buildMap {
            for (param in schema.layout.extras) {
                if (param.id in conflicts) continue
                val values = if (param.target == 2) frame?.transmission else frame?.ecu
                (values?.get(param.id) ?: frame?.can?.get(param.id) ?: cached?.get(param.id))?.let { put(param.id, it) }
            }
        }
        val rate = Repo.trip.value.lhNow
        val row = if (frame == null) LogRow(snap, Repo.gps.value, rate, Repo.tcu.value, Repo.guard.value)
            else LogRow(frame.recorded, frame.gps, frame.fuelRate(snap, rate), frame.tcu, frame.guardValues(Repo.guard.value, roles))
        return CsvFrame(row, rrFresh, choice, schema.layout, schema.columns, android.os.SystemClock.elapsedRealtime())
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

    /** Engine guard and G-meter: everything that only reads the samples. */
    private fun extras(snap: EcuSnapshot, now: Long, frame: FrameReadings? = null) {
        runCatching { guard.process(snap, Repo.tcu.value, now, frame) }.onFailure { SsmTrace.log("guard: $it") }
        val s = Repo.settings
        if (s.feature("motion")) runCatching {
            Motion.process(snap, Repo.gps.value, now, motionOwner, elapsedMs = android.os.SystemClock.elapsedRealtime())
        }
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
                else LinkMessages.canProbeFailed("USB $id")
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
            Repo.linkMessage.value = LinkMessages.canConnecting("${target.first}:${target.second}")
            CanLinks.tcp(this, target.first, target.second)
        }
        if (link == null) {
            Repo.link.value = LinkState.NO_CABLE
            Repo.linkMessage.value = if (cfg.transport == "bt") "Не удалось подключиться к CAN-адаптеру. Проверьте питание и сопряжение Bluetooth"
                else "Не удалось подключиться к CAN-адаптеру. Проверьте сеть Wi-Fi и адрес адаптера"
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
                    else LinkMessages.canProbeFailed(link.label)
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
        try { canSessionRunner.run(bus, kbit, on) } finally { closeLogger() }
    }

    /**
     * One OBD-II mode 04 («Clear/Reset Emission-Related Diagnostic Information»): the codes and the check engine light, the
     * way any scan tool does it. The learned values (fuel trims, idle learning) stay. The adapter's [open] makes the link
     * (a K-line gets its fast or 5-baud init, which takes a few seconds), it is closed again at once.
     */
    private suspend fun obdClearOnce(
        open: (() -> ObdLink?)?,
        beforeWrite: (com.o2z.subidash.light.ssm.Obd2) -> Unit,
        ensureActiveBeforeWrite: suspend () -> Unit,
    ): com.o2z.subidash.light.ui.DtcClearOutcome {
        return ObdMode04Clearer.clear(open, beforeWrite, ensureActiveBeforeWrite = {
            try {
                ensureActiveBeforeWrite()
            } catch (cancelled: CancellationException) {
                throw ObdMode04Clearer.OwnerQueueCancellation(cancelled)
            }
        })
    }

    /** Keep the destructive OBD hand-off and its completion barrier out of the already-large polling coroutine. */
    private suspend fun performMode04Handoff(
        client: SsmClient,
        activeTransport: SsmTransport,
        request: kotlinx.coroutines.CompletableDeferred<com.o2z.subidash.light.ui.DtcClearOutcome>,
        openObd: (() -> ObdLink?)?,
        ensureActiveBeforeTransport: suspend () -> Unit,
        markTransportStarted: suspend () -> Unit,
    ): Boolean {
        var outcome = com.o2z.subidash.light.ui.DtcClearOutcome.NOT_SENT
        try {
            val finalSafetyGate = EcuLink.clearRequestBeforeWrite(request)
            if (finalSafetyGate == null) {
                SsmTrace.log("clear codes: final safety gate missing; hand-off not started", keep = true)
                return false
            }
            ObdMode04Clearer.mode04TransportBlockReason(ssmIsCan = activeTransport.isCan)?.let {
                SsmTrace.log("clear codes: safety interlock: $it", keep = true)
                return false
            }
            SsmTrace.log("clear codes (OBD-II mode 04): SSM paused")
            // Recheck while the SSM session is still published and serialized. If another tester took
            // the line after the request was queued, do not send even a stream-stop or OBD init command.
            val detached = EcuLink.mutex.withLock {
                if (!ssmPublication.ownsLocked(client) || activeTransport.passive) false else {
                    ensureActiveBeforeTransport()
                    markTransportStarted()
                    if (client.streaming) runCatchingExceptCancellation { client.stopStream() }
                    if (activeTransport.passive) false else {
                        ssmPublication.detachLocked(client, close = { activeTransport.close() })
                    }
                }
            }
            if (!detached) {
                SsmTrace.log("clear codes: hand-off cancelled; K-line became passive before detach", keep = true)
                return false
            }
            Repo.linkMessage.value = "Стираю коды ошибок (OBD-II)…"
            // EcuLink.client is intentionally unpublished during this detour. Use the captured transport and
            // check it *after* the fresh OBD speed read, at the closest possible point to the Mode 04 write.
            val finalHandoffGate = ObdMode04Clearer.finalGateWithPassiveRecheck(
                ssmIsCan = activeTransport.isCan,
                isPassive = { activeTransport.passive },
                safetyGate = finalSafetyGate,
            )
            outcome = try {
                obdClearOnce(openObd, finalHandoffGate, ensureActiveBeforeTransport)
            } catch (cancelled: CancellationException) {
                outcome = com.o2z.subidash.light.ui.DtcClearOutcome.UNKNOWN
                throw cancelled
            } catch (failure: Exception) {
                outcome = com.o2z.subidash.light.ui.DtcClearOutcome.UNKNOWN
                throw failure
            }
            return true
        } finally {
            withContext(NonCancellable) { EcuLink.completeClearRequest(request, outcome) }
        }
    }

    /** Standard OBD-II polling until the ECU goes silent. Returns false if the ECU did not answer at all. */
    private suspend fun obdSession(link: ObdLink): Boolean {
        return obdSessionRunner.run(link, this@EcuService)
    }

    /**
     * Standard OBD-II on a bare KKL cable (no ELM327), for a car that does not answer SSM: KWP2000 fast init, then the
     * 5-baud init (KWP2000 or ISO 9141-2 by the key bytes). The port goes back to the SSM transport afterwards.
     */
    private fun kklObd(port: UsbSerialPort, openPort13: Boolean = false): ObdLink? {
        Repo.linkMessage.value = "Пробую OBD-II по K-line (KWP2000, ISO 9141-2)…"
        val p = com.o2z.subidash.light.ssm.UsbKLinePort(port, openPort13)
        var link: ObdLink? = null
        try {
            p.open()
            link = com.o2z.subidash.light.ssm.KLineObd.open(p)
            return link
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            SsmTrace.log("K-line OBD: $failure")
            return null
        } finally {
            // The returned KLineObd owns the reader; every failed or cancelled open must stop it here.
            if (link == null) p.close()
        }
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
    private val ecuWatch = TelemetryWatch(
        context = this,
        dest = SsmClient.ECU,
        tcu = false,
        onAvailabilityChanged = { ecuAvail = it },
        publish = { publishWatch() },
    )
    private val tcuWatch = TelemetryWatch(
        context = this,
        dest = SsmClient.TCU,
        tcu = true,
        onAvailabilityChanged = { tcuAvail = it },
        publish = { publishWatch() },
    )
    private val tcuPoller by lazy { TcuSessionPoller(tcuWatch) }

    private fun publishWatch() {
        // the own CAN channels while an OpenPort listens to the bus: on «Датчики», cards and in the log as with a CANable
        val can = if (Repo.settings.canListen) com.o2z.subidash.light.data.CanChannels.list().map { it.toParam() } else emptyList()
        Repo.rrCatalog.value = ecuWatch.availableEntries + tcuWatch.availableEntries
        Repo.rrAvailable.value = ecuAvail + tcuAvail + can
        val polled = ecuWatch.params + tcuWatch.params + can
        Repo.rrPolled.value = polled
        csvSchema.published(polled, Repo.rrPolled.value)
        Repo.rrProvenance.value = buildMap {
            ecuWatch.params.forEach { put("ECU:${it.id}", ecuWatch.provenanceFor(it)) }
            tcuWatch.params.forEach { put("TCU:${it.id}", tcuWatch.provenanceFor(it)) }
        }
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

    private fun requestUsbPermission(usb: UsbManager, device: android.hardware.usb.UsbDevice) =
        UsbPermissions.access(this, usb, device)

    private val sampleGaps = GapLog("ecu sample", 500) { SsmTrace.gap(it) }
    // how late the values reach the screen (see AgeLog): the stream's last frame arrival, and the timings of the sample in hand
    private val sampleAge = AgeLog { SsmTrace.gap(it) }
    private var sampleRecvMs = 0L
    private var sampleQueueMs = -1L
    private var sampleReadMs = -1L
    // ---- notification ----

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "ЭБУ", NotificationManager.IMPORTANCE_LOW))
        val n = notificationFactory.create("Подключение…")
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
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return false
        val notification = notificationFactory.create("Подключение…")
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

    /** Every GPS subscription, including boot, wake and watchdog retries, passes through this gate. */
    private fun startGpsSafely() {
        val hasFineLocation = checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val promotionRequired = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val promoted = !promotionRequired || (hasFineLocation && promoteForegroundForLocation())
        if (!GpsStartGate.allowsStart(hasFineLocation, promotionRequired, promoted)) {
            Repo.gpsStatus.value = if (!hasFineLocation) {
                "нет разрешения на геолокацию: откройте приложение и разрешите"
            } else {
                "не удалось включить геолокацию в фоновом сервисе"
            }
            SsmTrace.log("gps: start skipped; fine location permission=$hasFineLocation, foreground promoted=$promoted")
            return
        }
        gps.start()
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
        else if (!t.instKnown) "Нет показаний"
        else t.instPer100?.let { com.o2z.subidash.light.data.DistanceUnits.consumptionText(it) } ?: "%.1f л/ч".format(t.instLh)
        getSystemService(NotificationManager::class.java).notify(1, notificationFactory.create(text))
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
            ctx.applicationContext.startForegroundService(intent)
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

        /**
         * One more unanswered transmission read ([misses] in a row). 1.0-beta2 added the SportShift switch byte 0x6A
         * wherever the init lists bit 7 of it: a unit that lists it but refuses a request with it timed out on every
         * turn, so two misses before any answer drop it. [TCU_MISSES_MAX]: gone quiet, as an FYT unit's TCU that never
         * answered again (a timeout every turn, a fifth of the stream lost, its last ATF and gear shown as live): its
         * values go, the init is sent again in [TCU_RETRY_MS].
         */
        internal fun tcuMiss(misses: Int, answered: Boolean, fwdInList: Boolean): TcuMiss =
            TcuSessionPoller.tcuMiss(misses, answered, fwdInList)

        const val CHANNEL = "ecu"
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
            ctx.startForegroundService(i)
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
        val action = intent.action ?: return
        if (!isSupportedBootAction(action)) return
        if (!bootWakeGate.accept(action, android.os.SystemClock.elapsedRealtime())) {
            SsmTrace.log("boot receiver: ignored duplicate external wake $action")
            return
        }
        com.o2z.subidash.light.RunTrail.note("boot receiver: $action")
        SsmTrace.log("boot receiver: $action", keep = true)
        Repo.init(context)
        val s = Repo.settings
        // after an update the service was running before: it comes back whatever the autostart says
        val updated = action == Intent.ACTION_MY_PACKAGE_REPLACED
        // Android 12+ refuses a foreground service started from the background (ACC_ON is no boot broadcast): logged, the
        // app's own start or the activity brings it up then
        if (updated || s.autostartService || s.autostartApp) {
            runCatching { EcuService.start(context) }.onFailure { SsmTrace.log("boot receiver: service start refused: $it", keep = true) }
        }
        // allowed from the background only with "display over other apps" (Android 10+)
        if (!updated) WakeWatch.openApp(context)
    }
}

/** OEM ACC/quickboot broadcasts are intentionally exported, so collapse repeated external wake requests. */
internal class BootWakeGate(private val debounceMs: Long = 60_000L) {
    private var lastExternalWakeMs = Long.MIN_VALUE

    @Synchronized
    fun accept(action: String, nowElapsedMs: Long): Boolean {
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) return true
        if (action !in EXTERNAL_WAKE_ACTIONS || debounceMs < 0L || nowElapsedMs < 0L) return false
        val last = lastExternalWakeMs
        if (last != Long.MIN_VALUE && (nowElapsedMs < last || nowElapsedMs - last < debounceMs)) return false
        lastExternalWakeMs = nowElapsedMs
        return true
    }

    private companion object {
        val EXTERNAL_WAKE_ACTIONS = setOf(
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON",
            "com.fyt.boot.ACCON",
            "com.glsx.boot.ACCON",
            "android.intent.action.ACC_ON",
        )
    }
}

private val bootWakeGate = BootWakeGate()

/** The receiver is exported for OEM ACC broadcasts; explicit invocations with unrelated actions must do nothing. */
internal fun isSupportedBootAction(action: String): Boolean = action in setOf(
    Intent.ACTION_BOOT_COMPLETED,
    Intent.ACTION_MY_PACKAGE_REPLACED,
    "android.intent.action.QUICKBOOT_POWERON",
    "com.htc.intent.action.QUICKBOOT_POWERON",
    "com.fyt.boot.ACCON",
    "com.glsx.boot.ACCON",
    "android.intent.action.ACC_ON",
)
