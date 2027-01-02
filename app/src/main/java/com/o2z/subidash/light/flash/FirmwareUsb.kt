package com.o2z.subidash.light.flash

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.o2z.subidash.light.data.LinkState
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ecuflash.DiagnosticBus
import com.o2z.subidash.light.ecuflash.DiagnosticCable
import com.o2z.subidash.light.ecuflash.EngineIdentity
import com.o2z.subidash.light.ecuflash.FirmwareRefusal
import com.o2z.subidash.light.ecuflash.Refusal
import com.o2z.subidash.light.service.EcuCommandKind
import com.o2z.subidash.light.service.EcuCommandResult
import com.o2z.subidash.light.service.EcuLink
import com.o2z.subidash.light.service.SensorBoxLink
import com.o2z.subidash.light.service.UsbDeviceRegistry
import com.o2z.subidash.light.service.UsbOwnership
import com.o2z.subidash.light.ssm.CanObd
import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.KklTransport
import com.o2z.subidash.light.ssm.KLineObd
import com.o2z.subidash.light.ssm.Obd2
import com.o2z.subidash.light.ssm.Op2CanTransport
import com.o2z.subidash.light.ssm.Op2KLineTransport
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmTransport
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.Locale

internal enum class UsbProblem {
    DEMO, DISCONNECTED, PERMISSION, UNSUPPORTED, SHARED, CHANGED, BUSY, NO_REPLY, DIFFERENT_ID, BAD_ID, CATALOG,
}

internal class UsbIdentificationFailure(val problem: UsbProblem) : Exception(problem.name)

internal fun diagnosticCable(transport: SsmTransport): DiagnosticCable? = when (transport) {
    is KklTransport -> if (transport.openPort13) DiagnosticCable.OPENPORT_13 else DiagnosticCable.KKL
    is Op2KLineTransport, is Op2CanTransport -> DiagnosticCable.OPENPORT_20
    else -> null
}

/** A second read of the engine identity must agree with the one from this exact polling session. */
internal suspend fun readEngineIdentity(
    client: SsmClient, expected: EcuInit, cable: DiagnosticCable, current: () -> Boolean,
): EngineIdentity {
    if (client.transport.isCan && cable != DiagnosticCable.OPENPORT_20)
        throw UsbIdentificationFailure(UsbProblem.UNSUPPORTED)
    fun requireCurrent() {
        if (!current() || client.transport.retired) throw UsbIdentificationFailure(UsbProblem.CHANGED)
        if (client.transport.passive) throw UsbIdentificationFailure(UsbProblem.SHARED)
    }
    requireCurrent()
    val result = EcuLink.executeSsmCommand(EcuCommandKind.READ, timeoutMs = 5_000, expectedClient = client) {
        requireCurrent()
        markTransportStarted()
        it.confirmEngine()
    }
    currentCoroutineContext().ensureActive()
    requireCurrent()
    val answer = when (result) {
        is EcuCommandResult.Completed -> result.value
        EcuCommandResult.NotSent -> throw UsbIdentificationFailure(UsbProblem.CHANGED)
        is EcuCommandResult.Failed -> throw (result.cause as? UsbIdentificationFailure
            ?: UsbIdentificationFailure(UsbProblem.NO_REPLY))
        is EcuCommandResult.OutcomeUnknown -> null
    } ?: throw UsbIdentificationFailure(UsbProblem.NO_REPLY)
    if (expected.romId != answer.romId || expected.ssmId != answer.ssmId)
        throw UsbIdentificationFailure(UsbProblem.DIFFERENT_ID)
    val bus = if (client.transport.isCan) DiagnosticBus.CAN else DiagnosticBus.K_LINE
    return try {
        EngineIdentity(answer.romId, answer.ssmId, cable, bus)
    } catch (_: IllegalArgumentException) {
        throw UsbIdentificationFailure(UsbProblem.BAD_ID)
    }
}

internal sealed interface UsbReport {
    data class Engine(val identity: EngineIdentity) : UsbReport
    data class Calibration(val info: CalibrationInfo) : UsbReport
}

internal sealed interface FirmwareUsb {
    data class Unavailable(val reason: UsbProblem) : FirmwareUsb

    /** Keep this handle in the open sheet only. Do not cache the device name as a reusable selection. */
    sealed interface Session {
        val can: Boolean

        data class Ssm(val client: SsmClient, val init: EcuInit) : Session {
            override val can get() = client.transport.isCan
        }

        data class Obd(val obd: Obd2) : Session {
            override val can get() = obd.link.isCan
        }
    }

    data class Active(
        private val session: Session,
        private val lease: UsbOwnership.Lease,
        val device: UsbDevice,
        val cable: DiagnosticCable,
        val firmware: String,
    ) : FirmwareUsb {
        val bus = if (session.can) DiagnosticBus.CAN else DiagnosticBus.K_LINE
        val isObd = session is Session.Obd
        val engineId get() = (session as? Session.Ssm)?.init?.romId
        val serialLines get() = ((session as? Session.Ssm)?.client?.transport as? KklTransport)?.activeLines
            ?: (true to (cable != DiagnosticCable.OPENPORT_13))
        val usbId = "%04X:%04X".format(Locale.ROOT, device.vendorId, device.productId)

        private fun permitted(manager: UsbManager) = try {
            val attached = manager.deviceList[device.deviceName]
            attached != null && attached.deviceId == device.deviceId && attached.vendorId == device.vendorId &&
                attached.productId == device.productId && manager.hasPermission(attached)
        } catch (_: SecurityException) {
            false
        }

        suspend fun identify(manager: UsbManager, recovery: FirmwareRecovery): UsbReport {
            if (recovery.state.value.let { it.busy || it.log.blocked }) throw UsbIdentificationFailure(UsbProblem.BUSY)
            val token = FlashOperationGate.acquire() ?: throw UsbIdentificationFailure(UsbProblem.BUSY)
            try {
                return recovery.lifecycle.review { check ->
                    fun stillConnected(): Boolean {
                        check()
                        if (!permitted(manager)) throw UsbIdentificationFailure(UsbProblem.PERMISSION)
                        return SensorBoxLink.ecuLease === lease && current() == this
                    }
                    when (session) {
                        is Session.Ssm -> UsbReport.Engine(readEngineIdentity(session.client, session.init, cable) {
                            EcuLink.client === session.client && Repo.ecuInitRaw.value === session.init && stillConnected()
                        })
                        is Session.Obd -> UsbReport.Calibration(readCalibrations(session.obd) {
                            EcuLink.obd === session.obd && stillConnected()
                        })
                    }
                }
            } catch (failure: FirmwareRefusal) {
                throw UsbIdentificationFailure(when (failure.reason) {
                    Refusal.DEMO -> UsbProblem.DEMO
                    Refusal.BACKGROUND -> UsbProblem.CHANGED
                    Refusal.DEADLINE -> UsbProblem.NO_REPLY
                    else -> UsbProblem.BUSY
                })
            } finally {
                FlashOperationGate.release(token)
            }
        }
    }

    companion object {
        /** Pure snapshot of the service's chosen adapter. No probing, opening ports or eliciting USB permissions. */
        fun current(): FirmwareUsb {
            if (Repo.demoOn.value || Repo.linkDemo.value || Repo.settings.demo) return Unavailable(UsbProblem.DEMO)
            if (Repo.link.value == LinkState.NO_PERMISSION) return Unavailable(UsbProblem.PERMISSION)
            val offline = Unavailable(UsbProblem.DISCONNECTED)
            if (Repo.adapterReleased.value || Repo.link.value != LinkState.CONNECTED) return offline
            if (Repo.settings.lineShared) return Unavailable(UsbProblem.SHARED)
            val lease = SensorBoxLink.ecuLease ?: return if (EcuLink.obd != null || EcuLink.client != null)
                Unavailable(UsbProblem.UNSUPPORTED) else offline
            fun active(session: Session, device: UsbDevice, cable: DiagnosticCable, firmware: String): FirmwareUsb {
                if (!lease.permitted || lease.owner != UsbDeviceRegistry.ECU || lease.device != device.deviceName ||
                    lease.device != SensorBoxLink.ecuDevice || lease !== SensorBoxLink.ecuLease) return offline
                return Active(session, lease, device, cable, firmware.take(64).filter { it in ' '..'~' })
            }
            if (Repo.obdMode.value) {
                val obd = EcuLink.obd ?: return offline
                if (EcuLink.client != null) return offline
                val session = Session.Obd(obd)
                val unsupported = Unavailable(UsbProblem.UNSUPPORTED)
                return when (val link = obd.link) {
                    is CanObd -> {
                        val op2 = link.openPort ?: return unsupported
                        if (op2.retired) return offline
                        active(session, op2.usbDevice, DiagnosticCable.OPENPORT_20, op2.adapterFirmware)
                    }
                    is KLineObd -> {
                        val port = link.usbPort ?: return unsupported
                        val cable = if (port.openPort13) DiagnosticCable.OPENPORT_13 else DiagnosticCable.KKL
                        active(session, port.usbDevice, cable, "")
                    }
                    else -> unsupported
                }
            }
            if (EcuLink.obd != null) return offline
            val client = EcuLink.client ?: return offline
            val init = Repo.ecuInitRaw.value ?: return offline
            val transport = client.transport
            if (transport.retired) return offline
            if (transport.passive) return Unavailable(UsbProblem.SHARED)
            val cable = diagnosticCable(transport) ?: return Unavailable(UsbProblem.UNSUPPORTED)
            val (device, firmware) = when (transport) {
                is KklTransport -> transport.port.driver.device to ""
                is Op2KLineTransport -> transport.usbDevice to transport.adapterFirmware
                is Op2CanTransport -> transport.usbDevice to transport.adapterFirmware
                else -> return Unavailable(UsbProblem.UNSUPPORTED)
            }
            if (client.onDiagnosticStart == null || EcuLink.client !== client || Repo.ecuInitRaw.value !== init) return offline
            return active(Session.Ssm(client, init), device, cable, firmware)
        }
    }
}
