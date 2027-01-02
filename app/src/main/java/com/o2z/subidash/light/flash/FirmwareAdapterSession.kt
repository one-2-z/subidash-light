package com.o2z.subidash.light.flash

import com.o2z.subidash.light.ecuflash.FirmwareProfile
import com.o2z.subidash.light.ecuflash.FirmwareRefusal
import com.o2z.subidash.light.ecuflash.Refusal
import com.o2z.subidash.light.service.AdapterLifecycleGate
import com.o2z.subidash.light.service.AdapterSessionLease
import com.o2z.subidash.light.service.UsbAccess
import com.o2z.subidash.light.service.UsbDeviceRegistry
import com.o2z.subidash.light.service.UsbOwnership
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.concurrent.atomic.AtomicBoolean

/** Identity denotes one attachment. Reusing the same port name never restores a selection. */
internal class SimulatedAdapter(
    val name: String,
    val profile: FirmwareProfile,
    val role: String = UsbDeviceRegistry.ECU,
    val access: () -> UsbAccess = { UsbAccess.GRANTED },
) {
    val path = "sim://ecu/$name"
}

internal fun simulationPorts(profile: FirmwareProfile): FirmwareAdapterSession {
    val ports = listOf(SimulatedAdapter("SIM-A", profile), SimulatedAdapter("SIM-B", profile))
    return FirmwareAdapterSession(attached = { ports })
}

/** The simulator uses the same ownership rules as diagnostics, but never pauses the real poll loop. */
internal class FirmwareAdapterSession(
    private val attached: () -> List<SimulatedAdapter>,
    private val ownership: UsbOwnership = UsbDeviceRegistry.ownership,
    private val sessions: AdapterSessionLease = AdapterSessionLease(),
    private val lifecycle: AdapterLifecycleGate = AdapterLifecycleGate(),
    private val stopPolling: () -> Unit = {},
    private val resumePolling: () -> Unit = {},
    private val unresolved: () -> Boolean = { false },
    private val waitMs: Long = 3000,
) {
    fun choices(profile: FirmwareProfile): List<SimulatedAdapter> {
        val ports = attached()
        return ports.filter { port ->
            port.role == UsbDeviceRegistry.ECU && port.profile == profile &&
                ports.count { it.path == port.path } == 1 &&
                ownership.reservedFor(port.path) == null &&
                ownership.holder(port.path).let { it == null || it == UsbDeviceRegistry.ECU }
        }
    }

    private fun connected(selected: SimulatedAdapter) =
        attached().singleOrNull { it.path == selected.path } === selected && selected.access() == UsbAccess.GRANTED

    suspend fun <T : Any> use(
        selected: SimulatedAdapter,
        profile: FirmwareProfile,
        read: suspend (checkConnection: () -> Unit) -> T,
    ): T {
        val context = currentCoroutineContext()
        context.ensureActive()
        if (selected.profile != profile) throw FirmwareRefusal(Refusal.DIFFERENT_PROFILE)
        if (selected.role != UsbDeviceRegistry.ECU || !connected(selected)) throw FirmwareRefusal(Refusal.TRANSPORT)
        if (selected !in choices(profile)) throw FirmwareRefusal(Refusal.ADAPTER_BUSY)
        if (unresolved()) throw FirmwareRefusal(Refusal.RECOVERY)
        val token = FlashOperationGate.acquire() ?: throw FirmwareRefusal(Refusal.BUSY)
        try {
            // Signal shutdown before waiting. The old polling job needs its lease to finish closing.
            val pause = lifecycle.transition(true) {}
            val policy = pause ?: lifecycle.snapshot()
            if (!policy.released) throw FirmwareRefusal(Refusal.STALE)
            if (pause != null) stopPolling()
            var safeToResume = false
            val revoked = AtomicBoolean()
            try {
                return sessions.withLeaseOrNull(waitMs) {
                    fun checkRequest() {
                        context.ensureActive()
                        if (!lifecycle.isCurrent(policy)) throw FirmwareRefusal(Refusal.STALE)
                        if (unresolved()) throw FirmwareRefusal(Refusal.RECOVERY)
                        if (!connected(selected)) throw FirmwareRefusal(Refusal.TRANSPORT)
                    }
                    checkRequest()
                    val port = ownership.claim(selected.path, UsbDeviceRegistry.ECU_FIRMWARE)
                        ?: throw FirmwareRefusal(Refusal.ADAPTER_BUSY)
                    // The ownership lease is the simulated transport handle.
                    port.use {
                        port.interrupt = { revoked.set(true) }
                        fun checkConnection() {
                            checkRequest()
                            if (revoked.get() || !port.permitted || ownership.reservedFor(selected.path) != null)
                                throw FirmwareRefusal(Refusal.ADAPTER_BUSY)
                        }
                        checkConnection()
                        safeToResume = true
                        read(::checkConnection).also { checkConnection() }
                    }
                } ?: throw FirmwareRefusal(Refusal.ADAPTER_TIMEOUT)
            } finally {
                if (pause != null && safeToResume && !revoked.get() && !unresolved() &&
                    connected(selected) && ownership.available(selected.path, UsbDeviceRegistry.ECU)) {
                    lifecycle.runIfCurrent(pause) { lifecycle.transition(false, resumePolling) }
                }
            }
        } finally {
            FlashOperationGate.release(token)
        }
    }
}
