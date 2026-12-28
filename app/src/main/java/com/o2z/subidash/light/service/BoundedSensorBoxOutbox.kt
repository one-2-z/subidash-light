package com.o2z.subidash.light.service

import java.util.ArrayDeque

/** Small synchronized FIFO with a reserved priority path for the SensorBox emergency all-off command. */
internal class BoundedSensorBoxOutbox(private val capacity: Int = 200) {
    private val lock = Any()
    private val lines = ArrayDeque<String>()
    /** Reserved out-of-band slot: X never has to evict setup, heartbeat, CAN or display traffic. */
    private var emergencyPending = false

    init { require(capacity > 0) }

    /** Returns false when a normal command cannot fit. X atomically removes stale relay actuation and is coalesced. */
    fun offer(line: String): Boolean = synchronized(lock) {
        if (line == "X") {
            val keep = lines.filterNot(::isRelayActuation)
            lines.clear()
            keep.forEach(lines::addLast)
            emergencyPending = true
            true
        } else {
            if (lines.size >= capacity) false else {
                lines.addLast(line)
                true
            }
        }
    }

    /** Admit a related setup sequence as one transaction; no prefix is queued on rejection. */
    fun offerBatch(batch: List<String>): Boolean = synchronized(lock) {
        if (batch.size > capacity - lines.size) false else {
            batch.forEach(lines::addLast)
            true
        }
    }

    fun poll(): String? = synchronized(lock) {
        if (emergencyPending) { emergencyPending = false; "X" } else lines.pollFirst()
    }

    /** Called when a board is first identified: discard stale setup/normal commands, but never discard X. */
    fun clearNormalPreservingEmergency() = synchronized(lock) {
        lines.clear()
    }

    val size: Int get() = synchronized(lock) { lines.size + if (emergencyPending) 1 else 0 }

    private fun isRelayActuation(line: String): Boolean =
        line.trimStart().takeWhile { !it.isWhitespace() }.let { it == "O" || it == "P" || it == "B" || it == "W" }
}
