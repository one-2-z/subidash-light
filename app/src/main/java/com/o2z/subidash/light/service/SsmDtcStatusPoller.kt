package com.o2z.subidash.light.service

import android.content.Context
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmTrace
import com.o2z.subidash.light.ui.DtcRepo

/** Periodic, best-effort SSM reads for the engine and gearbox trouble-code indicators. */
internal class SsmDtcStatusPoller(
    private val context: Context,
    private val codeWatch: CodeWatch,
) {
    suspend fun pollIfDue(now: Long) {
        if (!codeWatch.due(now)) return
        // A failed look is only a missed check-engine icon, never a reason to drop the polling.
        val ecu = runSuspendCatching {
            Repo.ecuInit.value?.let { DtcRepo.readCurrent(DtcRepo.defs(context, it), SsmClient.ECU) }
        }.onFailure { SsmTrace.log("codes: ECU read failed: ${it.message}") }.getOrNull()
        // The transmission only after the engine answered: two more long requests on a line that just lost one.
        val tcu = if (Repo.settings.gearbox == "mt") 0 else if (ecu == null) null
            else runSuspendCatching {
                Repo.tcuInit.value?.let { DtcRepo.readCurrent(DtcRepo.defs(context, it), SsmClient.TCU) }
            }.onFailure { SsmTrace.log("codes: TCU read failed: ${it.message}") }.getOrNull()
        // Cancellation during either suspend read must leave the check due for the next live session.
        codeWatch.done(now)
        if (ecu == null && tcu == null) return
        val old = Repo.checkEngine.value
        Repo.checkEngine.value = CheckEngine(ecu ?: old?.engine ?: 0, tcu ?: old?.gearbox ?: 0)
    }
}
