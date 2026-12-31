package com.o2z.subidash.light.service

import android.content.Context
import com.o2z.subidash.light.data.DtcHistory
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmTrace
import com.o2z.subidash.light.ui.DtcRepo
import kotlinx.coroutines.sync.withLock

/** Periodic, best-effort SSM reads for the engine and gearbox trouble-code indicators. */
internal class SsmDtcStatusPoller(
    private val context: Context,
    private val codeWatch: CodeWatch,
) {
    suspend fun pollIfDue(now: Long, expectedClient: SsmClient) {
        if (!codeWatch.due(now)) return
        // The definitions and both unit identities belong to one immutable session snapshot.
        val ecuInit = Repo.ecuInit.value
        val tcuInit = Repo.tcuInit.value
        val vin = Repo.vin.value
        val gearbox = Repo.settings.gearbox
        // A failed look is only a missed check-engine icon, never a reason to drop the polling.
        val ecu = runSuspendCatching {
            ecuInit?.let { DtcRepo.readCurrent(DtcRepo.defs(context, it), SsmClient.ECU, expectedClient, it) }
        }.onFailure { SsmTrace.log("codes: ECU read failed: ${it.message}") }.getOrNull()
        // The transmission only after the engine answered: two more long requests on a line that just lost one.
        val tcu = if (gearbox == "mt" || ecu == null) null
            else runSuspendCatching {
                tcuInit?.let { DtcRepo.readCurrent(DtcRepo.defs(context, it), SsmClient.TCU, expectedClient, it) }
            }.onFailure { SsmTrace.log("codes: TCU read failed: ${it.message}") }.getOrNull()

        // Never publish results from a retired transport or a changed ROM/TCU identity into a newer session.
        EcuLink.mutex.withLock {
            if (EcuLink.client !== expectedClient ||
                !sameInit(Repo.ecuInit.value, ecuInit) ||
                !sameInit(Repo.tcuInit.value, tcuInit) ||
                Repo.settings.gearbox != gearbox || Repo.vin.value != vin
            ) return

            // A stale session leaves the check due for the next live session.
            codeWatch.done(now)
            if (ecu == null && tcu == null) return
            val old = Repo.checkEngine.value
            Repo.checkEngine.value = CheckEngine(ecu?.count ?: old?.engine ?: 0,
                if (gearbox == "mt") 0 else tcu?.count ?: old?.gearbox ?: 0)
        }
        // Keep preferences and JSON work outside the transport lock. No extra requests for the history.
        runCatching {
            DtcHistory.record(context, vin, expectedClient, ecu?.checks.orEmpty() + tcu?.checks.orEmpty(), now)
        }.onFailure { SsmTrace.log("DTC history unavailable") }
    }

    private fun sameInit(current: EcuInit?, expected: EcuInit?): Boolean = when {
        current == null || expected == null -> current == null && expected == null
        else -> current.ssmId.equals(expected.ssmId, ignoreCase = true) &&
            current.romId.equals(expected.romId, ignoreCase = true) &&
            current.capabilities.contentEquals(expected.capabilities)
    }
}
