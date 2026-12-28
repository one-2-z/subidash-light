package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmTrace
import com.o2z.subidash.light.ssm.SsmTransport
import com.o2z.subidash.light.ssm.retiredTransportRecoveryIndex
import kotlinx.coroutines.sync.withLock

/** Owns the selected bus index and active SSM transport for one session, not its polling/recovery policy. */
internal class SsmSessionTransportState(
    val buses: List<Boolean>,
    private val owner: EcuService,
) {
    var busIndex: Int = 0
        private set

    var transport: SsmTransport? = null
        private set

    var transportKline: Boolean = true
        private set

    sealed interface RetireResult {
        data object NotRetired : RetireResult
        data class RetryBus(val index: Int, val wasKline: Boolean) : RetireResult
        data object ReopenAdapter : RetireResult
    }

    fun selectBus(index: Int) {
        busIndex = index
    }

    fun advanceBus() {
        busIndex++
    }

    fun clearTransport() {
        transport = null
    }

    fun setTransport(value: SsmTransport, isKline: Boolean) {
        transport = value
        transportKline = isKline
    }

    /** Restore the original CAN/K-line selector after a temporary Learning attempt has been retired. */
    fun finishLearningDetour(temporary: SsmTransport?, originalBusIndex: Int) {
        if (transport === temporary) transport = null
        transportKline = buses.getOrNull(originalBusIndex) ?: false
        busIndex = originalBusIndex
    }

    /**
     * Retire an incomplete response boundary. Client unpublication and close happen under the shared EcuLink mutex;
     * status messages, retry selection, bus opening and listen-only delay remain in the caller.
     */
    suspend fun retire(expectedClient: SsmClient?, afterClose: () -> Unit): RetireResult {
        val current = transport ?: return RetireResult.NotRetired
        if (!current.retired) return RetireResult.NotRetired
        val wasKline = transportKline
        EcuLink.mutex.withLock {
            if (EcuLink.clientOwner === owner && EcuLink.client === expectedClient) {
                expectedClient?.let { EcuLink.retireQueuedClearRequest(it) }
                EcuLink.client = null
                EcuLink.clientOwner = null
            }
            runCatching { current.close() }
                .onFailure { SsmTrace.log("retired transport close: $it") }
        }
        transport = null
        afterClose()
        // busIndex is intentionally monotonic across silent rounds; the policy helper wraps it over available buses.
        val recoveryIndex = retiredTransportRecoveryIndex(buses, wasKline, busIndex % buses.size)
        return if (recoveryIndex != null) {
            RetireResult.RetryBus(recoveryIndex, wasKline)
        } else {
            RetireResult.ReopenAdapter
        }
    }
}
