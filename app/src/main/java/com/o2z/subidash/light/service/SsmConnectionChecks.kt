package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.Obd2
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmTrace

/** One-time metadata/diagnostic checks immediately after a successful SSM init, before normal polling begins. */
internal class SsmConnectionChecks(
    private val publishVin: (String) -> Unit,
    private val onTestModeDetected: () -> Unit,
) {
    suspend fun run(client: SsmClient, init: EcuInit) {
        var vin = ""
        publishVin(vin)
        if (init.supports(44, 0)) {
            val pointer = EcuLink.executeSsmCommandOrThrow(EcuCommandKind.READ, expectedClient = client) {
                markTransportStarted()
                client.read(intArrayOf(0xDA, 0xDB, 0xDC))
            }
            if (pointer != null && pointer.size == 3) {
                val address = ((pointer[0].toInt() and 0xFF) shl 16) or
                    ((pointer[1].toInt() and 0xFF) shl 8) or
                    (pointer[2].toInt() and 0xFF)
                val raw = EcuLink.executeSsmCommandOrThrow(EcuCommandKind.READ, expectedClient = client) {
                    markTransportStarted()
                    SsmTrace.muted { client.read(IntArray(17) { address + it }) }
                }
                val ssmVin = raw?.map { (it.toInt() and 0xFF).toChar() }?.joinToString("")?.trim()
                if (ssmVin != null && ssmVin.length == 17 && ssmVin.all { it.isLetterOrDigit() }) {
                    vin = ssmVin
                    publishVin(vin)
                }
                SsmTrace.log(if (ssmVin != null) "VIN read ok, ${ssmVin.length} bytes" else "VIN read failed")
            }
        }
        // A CAN-connected unit can also answer standard OBD-II: one mode 09 PID 02 request for a VIN SSM did not give.
        if (vin.isEmpty() && client.transport.isCan) {
            val response = EcuLink.executeSsmCommandOrThrow(EcuCommandKind.READ, expectedClient = client) {
                markTransportStarted()
                SsmTrace.muted {
                    runCatchingExceptCancellation {
                        client.transport.exchange(SsmClient.ECU, byteArrayOf(0x09, 0x02))
                    }.getOrNull()
                }
            }
            val obdVin = response?.takeIf {
                it.size > 3 && it[0] == 0x49.toByte() && it[1] == 0x02.toByte()
            }?.let { Obd2.vinOf(it.copyOfRange(3, it.size)) }
            SsmTrace.log(if (obdVin != null) "VIN read ok, ${obdVin.length} bytes (OBD 09 02)" else "VIN read failed (OBD 09 02)")
            if (obdVin != null) {
                vin = obdVin
                publishVin(vin)
            }
        }
        if (init.supports(19, 5)) {
            val testMode = EcuLink.executeSsmCommandOrThrow(EcuCommandKind.READ, expectedClient = client) {
                markTransportStarted()
                client.read(intArrayOf(0x61))
            }
            SsmTrace.log("diag: 0x61=${testMode?.firstOrNull()?.let { "%02X".format(it.toInt() and 0xFF) } ?: "—"}", keep = true)
            if (testMode != null && testMode.isNotEmpty() && (testMode[0].toInt() shr 5) and 1 == 1) {
                onTestModeDetected()
            }
        }
    }
}
