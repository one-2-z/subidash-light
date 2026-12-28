package com.o2z.subidash.light.service

import java.util.ArrayDeque

/** Small synchronized FIFO with a reserved priority path for the SensorBox emergency all-off command. */
internal class BoundedSensorBoxOutbox(private val capacity: Int = 200) {
    private val lock = Any()
    private val lines = ArrayDeque<String>()

    init { require(capacity > 0) }

    /** Returns false when a normal command cannot fit. Emergency X is coalesced and always retained. */
    fun offer(line: String): Boolean = synchronized(lock) {
        if (line == "X") {
            lines.remove("X")
            if (lines.size >= capacity) lines.removeLast()
            lines.addFirst(line)
            true
        } else {
            if (lines.size >= capacity) false else {
                lines.addLast(line)
                true
            }
        }
    }

    fun poll(): String? = synchronized(lock) { lines.pollFirst() }

    /** Called when a board is first identified: discard stale setup/normal commands, but never discard X. */
    fun clearNormalPreservingEmergency() = synchronized(lock) {
        val emergencyPending = lines.contains("X")
        lines.clear()
        if (emergencyPending) lines.addFirst("X")
    }

    val size: Int get() = synchronized(lock) { lines.size }
}
