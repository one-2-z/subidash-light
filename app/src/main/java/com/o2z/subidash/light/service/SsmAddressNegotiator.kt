package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmTrace

/** Chooses the largest stable ECU poll address set the current ROM/transport answers as a whole. */
internal class SsmAddressNegotiator(
    private val onProbing: (String) -> Unit,
) {
    suspend fun choose(client: SsmClient, init: EcuInit): IntArray? {
        suspend fun works(addresses: IntArray) = addresses.isNotEmpty() &&
            (1..2).any {
                EcuLink.executeSsmCommandOrThrow(EcuCommandKind.READ, expectedClient = client) {
                    markTransportStarted()
                    client.read(addresses)
                } != null
            }

        val base = chooseBase(client, init, ::works) ?: return null
        val extra = EcuParams.optionalSupported(init)
        if (extra.isNotEmpty() && works(base + extra)) return base + extra
        return base
    }

    private suspend fun chooseBase(
        client: SsmClient,
        init: EcuInit,
        works: suspend (IntArray) -> Boolean,
    ): IntArray? {
        val full = EcuParams.pollAddresses
        if (works(full)) return full
        val caps = EcuParams.supported(init)
        SsmTrace.log("full list failed, capability list: ${caps.joinToString(" ") { "%02X".format(it) }}")
        if (caps.size < full.size && works(caps)) return caps
        onProbing(init.romId)
        val supported = full.filter { address ->
            EcuLink.executeSsmCommandOrThrow(EcuCommandKind.READ, expectedClient = client) {
                markTransportStarted()
                client.read(intArrayOf(address))
            } != null
        }.toIntArray()
        SsmTrace.log("probed: ${supported.joinToString(" ") { "%02X".format(it) }}")
        return supported.takeIf { it.isNotEmpty() && works(it) }
    }
}
