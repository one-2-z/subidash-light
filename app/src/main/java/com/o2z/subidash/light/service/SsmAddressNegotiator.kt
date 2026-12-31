package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmTrace

/** Chooses the largest stable ECU poll address set the current ROM/transport answers as a whole. */
internal class SsmAddressNegotiator(
    private val onProbing: (String) -> Unit,
) {
    suspend fun choose(client: SsmClient, init: EcuInit, gentle: GentleKLinePoll? = null): IntArray? {
        // null stops negotiation immediately. Only a request that actually missed can trigger probing.
        suspend fun probe(addresses: IntArray): Boolean? {
            if (gentle == null) {
                return EcuLink.executeSsmCommandOrThrow(EcuCommandKind.READ, expectedClient = client) {
                    markTransportStarted()
                    client.read(addresses)
                } != null
            }
            return when (val result = gentle.read(addresses, probing = true)) {
                is EcuCommandResult.Completed -> result.value != null
                EcuCommandResult.NotSent -> null
                is EcuCommandResult.OutcomeUnknown -> throw result.cause ?: java.io.IOException("ECU probe outcome unknown")
                is EcuCommandResult.Failed -> throw result.cause
            }
        }

        suspend fun works(addresses: IntArray): Boolean? {
            if (addresses.isEmpty()) return false
            if (probe(addresses) ?: return null) return true
            return probe(addresses)
        }

        val base = chooseBase(init, ::works, ::probe) ?: return null
        val extra = EcuParams.optionalSupported(init)
        if (extra.isNotEmpty() && (works(base + extra) ?: return null)) return base + extra
        return base
    }

    private suspend fun chooseBase(
        init: EcuInit,
        works: suspend (IntArray) -> Boolean?,
        probe: suspend (IntArray) -> Boolean?,
    ): IntArray? {
        val full = EcuParams.pollAddresses
        if (works(full) ?: return null) return full
        val caps = EcuParams.supported(init)
        SsmTrace.log("full list failed, capability list: ${caps.joinToString(" ") { "%02X".format(it) }}")
        if (caps.size < full.size && (works(caps) ?: return null)) return caps
        onProbing(init.romId)
        val supported = full.filter { address -> probe(intArrayOf(address)) ?: return null }.toIntArray()
        SsmTrace.log("probed: ${supported.joinToString(" ") { "%02X".format(it) }}")
        return supported.takeIf { it.isNotEmpty() && works(it) == true }
    }
}
