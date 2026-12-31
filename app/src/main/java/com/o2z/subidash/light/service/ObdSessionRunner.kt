package com.o2z.subidash.light.service

import android.content.Context
import com.o2z.subidash.light.data.LinkState
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.RrValueAge
import com.o2z.subidash.light.ssm.Obd2
import com.o2z.subidash.light.ssm.ObdLink
import com.o2z.subidash.light.ssm.Obdb
import com.o2z.subidash.light.ssm.SsmTrace
import com.o2z.subidash.light.ssm.EcuSnapshot
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Owns one standard OBD-II polling session and its published handle; callers own only service-specific callbacks. */
internal class ObdSessionRunner(
    private val context: Context,
    private val serviceActive: () -> Boolean,
    private val ecuLeasePermitted: () -> Boolean,
    private val clearWatches: () -> Unit,
    private val onSilentPoll: (Long) -> Unit,
    private val onSnapshot: (EcuSnapshot, Long) -> Unit,
    private val obdbPoller: (String?) -> Obdb.Poller?,
    private val codeWatch: CodeWatch,
    private val closeLogger: () -> Unit,
) {
    /** Standard OBD-II polling until the ECU goes silent. Returns false if the ECU did not answer at all. */
    suspend fun run(link: ObdLink, owner: EcuService): Boolean {
        val obd = Obd2(link)
        try {
            val initResult = EcuLink.executeObdCommandResult(
                kind = EcuCommandKind.INITIALIZE,
                expectedObd = obd,
                allowUnpublished = true,
            ) {
                markTransportStarted()
                runCatchingExceptCancellation { obd.init() }.getOrDefault(false)
            }
            val initialized = (initResult as? EcuCommandResult.Completed)?.value == true
            currentCoroutineContext().ensureActive()
            if (!initialized) return false
            EcuLink.mutex.withLock {
                EcuLink.obd?.let { EcuLink.retireQueuedClearRequest(it) }
                EcuLink.obd = obd
                EcuLink.obdOwner = owner
            }
            clearWatches()
            // A new connection takes up what the last one learned before anything watches obdMode.
            Repo.settings.updateOtherTurbo { it.connected() }
            // Mode 09 is optional. Never identify a new session or its CSV with the previous car's VIN.
            Repo.vin.value = ""
            Repo.obdEcu.value = ""
            Repo.obdMode.value = true
            Repo.ecuInit.value = null
            Repo.ecuInitRaw.value = null
            Repo.tcuStatus.value = "АКПП: недоступна в режиме OBD-II"
            Repo.link.value = LinkState.CONNECTED
            Repo.linkMessage.value = "OBD-II · ${link.name}: основные параметры"
            // The VIN once: the make for trouble codes and OBDb, the car for the header.
            val vinResult = EcuLink.executeObdCommandResult(EcuCommandKind.READ, expectedObd = obd) {
                markTransportStarted()
                runCatchingExceptCancellation { obd.vin() }.getOrNull()
            }
            val vin = (vinResult as? EcuCommandResult.Completed)?.value
            currentCoroutineContext().ensureActive()
            SsmTrace.log(if (vin != null) "VIN read ok, ${vin.length} bytes (OBD 09 02)" else "VIN read failed (OBD 09 02)")
            // A Subaru that has spoken SSM before may have answered the K-line OBD probe during key-on; return to SSM.
            if (link is com.o2z.subidash.light.ssm.KLineObd && vin != null && Repo.settings.lastRomId.isNotEmpty() &&
                runCatching { com.o2z.subidash.light.data.Brands.get(context).isSubaru(vin) }.getOrDefault(false)) {
                SsmTrace.log("K-line OBD: a Subaru that answers SSM, back to SSM")
                return true
            }
            if (vin != null) Repo.vin.value = vin
            // The unit's own name and calibration (mode 09), for Настройки → Система instead of SSM ids.
            val ecuIdResult = EcuLink.executeObdCommandResult(EcuCommandKind.READ, expectedObd = obd) {
                markTransportStarted()
                runCatchingExceptCancellation { obd.ecuIds() }.getOrNull()
            }
            val ecuIds = (ecuIdResult as? EcuCommandResult.Completed)?.value
            currentCoroutineContext().ensureActive()
            SsmTrace.log("ECU (OBD 09 0A/04): ${ecuIds ?: "—"}")
            Repo.obdEcu.value = ecuIds.orEmpty()
            var obdb = obdbPoller(vin)
            var obdbSeen = Obdb.changed.value
            Repo.pollAddresses.value = obd.polledCount
            var failures = 0
            SsmTrace.polling = true
            Repo.checkEngine.value = null
            codeWatch.newConnection(System.currentTimeMillis())
            while (serviceActive() && failures < 5 && !Repo.settings.demo && ecuLeasePermitted()) {
                currentCoroutineContext().ensureActive()
                val now = System.currentTimeMillis()
                // A set downloaded or switched on while connected.
                if (obdbSeen != Obdb.changed.value) {
                    obdbSeen = Obdb.changed.value
                    obdb = obdbPoller(vin)
                }
                val ticked = Repo.settings.watchIds
                // Also what the guard reads by itself (oil temperature PID 5C), ticked or not.
                obd.watched = ticked + Repo.internalWatch.value
                obdb?.watched = ticked + Repo.internalWatch.value
                val avail = obd.extraParams() + (obdb?.params ?: emptyList())
                if (Repo.rrAvailable.value != avail) Repo.rrAvailable.value = avail
                Repo.rrPolled.value = avail.filter { it.id in ticked }
                val pollResult = EcuLink.executeObdCommandResult(
                    kind = EcuCommandKind.POLL,
                    expectedObd = obd,
                ) {
                    markTransportStarted()
                    runCatchingExceptCancellation { obd.poll(now) }.getOrNull()
                }
                if (pollResult is EcuCommandResult.NotSent || pollResult is EcuCommandResult.Failed) {
                    if (EcuLink.obd !== obd) return true
                    continue
                }
                val snap = (pollResult as? EcuCommandResult.Completed)?.value
                currentCoroutineContext().ensureActive()
                if (snap == null) {
                    failures++
                    onSilentPoll(now)
                    continue
                }
                failures = 0
                if (obdb != null) {
                    EcuLink.executeObdCommandResult(EcuCommandKind.READ, expectedObd = obd) {
                        markTransportStarted()
                        runCatchingExceptCancellation { obdb?.poll(link, now) }
                            .onFailure { SsmTrace.log("OBDb: $it") }
                    }
                }
                currentCoroutineContext().ensureActive()
                Repo.rrValues.value = obd.extraValues() + (obdb?.values() ?: emptyMap())
                onSnapshot(snap, now)
                if (codeWatch.due(now)) {
                    // Mode 01 PID 01: one request, the lamp and the stored codes' count.
                    currentCoroutineContext().ensureActive()
                    codeWatch.done(now)
                    val readinessResult = EcuLink.executeObdCommandResult(EcuCommandKind.READ, expectedObd = obd) {
                        markTransportStarted()
                        runCatchingExceptCancellation { obd.readiness() }.getOrNull()
                    }
                    val readiness = (readinessResult as? EcuCommandResult.Completed)?.value
                    currentCoroutineContext().ensureActive()
                    readiness?.let { Repo.checkEngine.value = CheckEngine(it.dtcCount, 0, it.mil) }
                }
                // A fast CAN adapter would go round 100 times a second: 5 a second is plenty.
                delay((200 - (System.currentTimeMillis() - now)).coerceAtLeast(0))
            }
            Repo.link.value = LinkState.NO_ECU
            Repo.linkMessage.value = LinkMessages.LOST
            return true
        } finally {
            withContext(NonCancellable) {
                SsmTrace.polling = false
                EcuLink.mutex.withLock {
                    if (ownsSessionHandle(EcuLink.obd, EcuLink.obdOwner, obd, owner)) {
                        EcuLink.retireQueuedClearRequest(obd)
                        EcuLink.obd = null
                        EcuLink.obdOwner = null
                    }
                }
                Repo.obdMode.value = false
                Repo.rrAvailable.value = emptyList()
                Repo.rrPolled.value = emptyList()
                Repo.rrValues.value = emptyMap()
                RrValueAge.clear()
                Repo.rrProvenance.value = emptyMap()
                Repo.rrTrustConflicts.value = emptySet()
                closeLogger()
                runCatching { link.close() }
            }
        }
    }
}
