package com.o2z.subidash.light.service

/** Serializes relay decisions with emergency actions; never used by display or CAN producers. */
internal class RelayCommandGate {
    private val lock = Any()

    fun <T> serialized(block: () -> T): T = synchronized(lock, block)

    /** The manual test pulse is subject to the same All Off latch as automatic relay decisions. */
    fun testPulse(isAllOff: () -> Boolean, send: () -> Unit): Boolean = serialized {
        if (isAllOff()) false else {
            send()
            true
        }
    }
}
