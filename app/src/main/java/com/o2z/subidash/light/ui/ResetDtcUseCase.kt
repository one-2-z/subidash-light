package com.o2z.subidash.light.ui

import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.SsmClient
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The codes screen's two resets, in one place. Thin: it only picks the existing [DtcRepo] call and tells the code watch to
 * look again; the USB and SSM/OBD-II work stays in [DtcRepo] and the polling service.
 *
 * - [resetCodesOnly]: what any scan tool's «clear codes» does (OBD-II mode 04): the codes and the check engine light, the
 *   adjustments stay. Button «Сбросить ошибки».
 * - [resetEcuAndCodes]: SSM's clear memory: the codes and the adjustments with them (on the engine unit its learned
 *   values too); over OBD-II, where there is no SSM, it is the same mode 04. Button «Сброс ЭБУ» (on the gearbox tab
 *   «Сброс блока АКПП», [dest] = [SsmClient.TCU]).
 */
class ResetDtcUseCase(private val dispatcher: CoroutineDispatcher = Dispatchers.IO) {
    /** True: the unit took it. False: it refused. Null: nobody answered (no link, the demo, or 30 s passed). */
    suspend fun resetCodesOnly(): Boolean? = withContext(dispatcher) {
        DtcRepo.clearCodes().also { com.o2z.subidash.light.service.CodeWatch.ask() }
    }

    /** True: the unit confirmed the byte it was sent (over OBD-II: answered). */
    suspend fun resetEcuAndCodes(dest: Int = SsmClient.ECU): Boolean = withContext(dispatcher) {
        (if (Repo.obdMode.value) DtcRepo.clearObd() else DtcRepo.clear(dest)).also { com.o2z.subidash.light.service.CodeWatch.ask() }
    }
}
