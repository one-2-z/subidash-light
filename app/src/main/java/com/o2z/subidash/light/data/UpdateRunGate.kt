package com.o2z.subidash.light.data

/** Serializes one blocking download through cleanup and makes cancellation stop at the installer handoff. */
internal class UpdateRunGate {
    private var generation = 0L
    private var activeToken: Long? = null
    private var cancellable = false
    private var simulation: Long? = null
    private var programming: Long? = null
    private var recoveryRequired = false
    private var exiting = false

    val busy: Boolean get() = synchronized(this) { activeToken != null }
    val simulating: Boolean get() = synchronized(this) { simulation != null }
    val firmwarePending: Boolean get() = synchronized(this) {
        simulation != null || programming != null || recoveryRequired
    }

    @Synchronized fun recoveryPending(value: Boolean) { recoveryRequired = value }

    @Synchronized fun beginProgramming(): Long? {
        if (exiting || activeToken != null || simulation != null || programming != null) return null
        return (++generation).also { programming = it }
    }

    @Synchronized fun endProgramming(token: Long, pending: Boolean) {
        if (programming == token) {
            programming = null
            recoveryRequired = pending
        }
    }

    @Synchronized fun beginSimulation(): Long? {
        if (exiting || activeToken != null || firmwarePending) return null
        return (++generation).also { simulation = it }
    }

    @Synchronized fun endSimulation(token: Long) {
        if (simulation == token) simulation = null
    }

    @Synchronized fun requestExit(): Boolean {
        if (simulation != null || programming != null) return false
        exiting = true
        return true
    }

    @Synchronized fun resumed() { exiting = false }

    @Synchronized
    fun start(): Long? {
        if (activeToken != null || firmwarePending) return null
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

internal val appUpdateGate = UpdateRunGate()
