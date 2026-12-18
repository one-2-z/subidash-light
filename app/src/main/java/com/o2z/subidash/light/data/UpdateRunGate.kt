package com.o2z.subidash.light.data

/** Serializes one blocking download through cleanup and makes cancellation stop at the installer handoff. */
internal class UpdateRunGate {
    private var generation = 0L
    private var activeToken: Long? = null
    private var cancellable = false

    val busy: Boolean get() = synchronized(this) { activeToken != null }

    @Synchronized
    fun start(): Long? {
        if (activeToken != null) return null
        val token = ++generation
        activeToken = token
        cancellable = true
        return token
    }

    /** Atomically wins against cancel(): once handed off, a cancel can no longer interrupt installation. */
    @Synchronized
    fun beginInstall(token: Long, isActive: () -> Boolean): Boolean {
        if (activeToken != token || !cancellable || !isActive()) return false
        cancellable = false
        return true
    }

    @Synchronized
    fun cancel(token: Long, action: () -> Unit): Boolean {
        if (activeToken != token || !cancellable) return false
        cancellable = false
        action()
        return true
    }

    @Synchronized
    fun finish(token: Long): Boolean {
        if (activeToken != token) return false
        activeToken = null
        cancellable = false
        return true
    }
}
