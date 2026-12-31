package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.KLineTransport
import com.o2z.subidash.light.ssm.SsmClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** One SSM engine session. SlowPoll still chooses the logical round, including its full first read. */
internal class GentleKLinePoll(
    private val client: SsmClient,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val active: () -> Boolean = { true },
) {
    private var sent = false

    // ElmKLineTransport is not a KLineTransport subclass. Its one-address limit still applies.
    fun select(enabled: Boolean) = takeIf { enabled && !client.transport.isCan }

    fun available() = EcuLink.client === client && !client.transport.retired && !client.transport.passive && active()

    /** Never hold the FIFO lane or EcuLink.mutex during a pause. Only a complete round reaches SlowPoll.fill. */
    suspend fun read(
        addresses: IntArray,
        groups: Collection<Set<Int>> = emptyList(),
        probing: Boolean = false,
        sessionCurrent: () -> Boolean = { true },
    ): EcuCommandResult<ByteArray?> {
        // The owner can claim a hand-off only after address selection. Queued reads can run in either phase.
        fun current() = available() && sessionCurrent() && (probing || !EcuLink.diagnosticPending(client))
        val values = HashMap<Int, Byte>(addresses.size)
        for (part in requests(addresses, groups)) {
            if (!current()) return EcuCommandResult.NotSent
            if (sent) pause(KLineTransport.LONG_GAP_MS)
            val result = EcuLink.executeSsmCommandResult(EcuCommandKind.POLL, expectedClient = client) {
                if (!current()) throw CancellationException("K-Line poll interrupted before next request")
                markTransportStarted()
                client.readPollOnce(part)
            }
            if (result !is EcuCommandResult.Completed) return result
            sent = true
            if (!current()) return EcuCommandResult.NotSent
            val bytes = result.value ?: return result
            part.forEachIndexed { index, address -> values[address] = bytes[index] }
        }
        return EcuCommandResult.Completed(ByteArray(addresses.size) { values.getValue(addresses[it]) })
    }

    /** Co-locate engine pairs and overlapping formula dependencies that fit. Larger groups commit as one round. */
    private fun requests(addresses: IntArray, groups: Collection<Set<Int>>): List<IntArray> {
        val limit = minOf(SsmClient.MIN_SPLIT, client.transport.maxReadAddrs.coerceAtLeast(1))
        val units = addresses.distinct().map { mutableListOf(it) }.toMutableList()
        fun join(group: Set<Int>) {
            if (group.size < 2) return
            val matching = units.filter { unit -> unit.any { it in group } }
            if (matching.size < 2 || matching.sumOf { it.size } > limit) return
            for (other in matching.drop(1)) {
                matching.first().addAll(other)
                units.remove(other)
            }
        }
        join(setOf(EcuParams.RPM_H, EcuParams.RPM_L))
        join(setOf(EcuParams.MAF_H, EcuParams.MAF_L))
        groups.sortedBy { it.size }.forEach(::join)

        val parts = mutableListOf<IntArray>()
        val part = ArrayList<Int>(limit)
        for (unit in units) {
            if (part.size + unit.size > limit) {
                parts += part.toIntArray()
                part.clear()
            }
            part.addAll(unit)
        }
        if (part.isNotEmpty()) parts += part.toIntArray()
        return parts
    }
}
