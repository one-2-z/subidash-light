package com.o2z.subidash.light.flash

/** Only one firmware flasher may own USB flash reservations at a time, even across the two UI entry points. */
internal object FlashOperationGate {
    private var generation = 0L
    private var active: Long? = null

    @Synchronized
    fun acquire(): Long? {
        if (active != null) return null
        return (++generation).also { active = it }
    }

    @Synchronized
    fun release(token: Long): Boolean {
        if (active != token) return false
        active = null
        return true
    }
}
