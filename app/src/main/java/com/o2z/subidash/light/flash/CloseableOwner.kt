package com.o2z.subidash.light.flash

import java.io.Closeable

/** Holds one USB resource until it is explicitly transferred to its caller. */
internal class CloseableOwner<T : Closeable>(resource: T) : Closeable {
    private var owned: T? = resource

    fun replace(resource: T) {
        val previous = owned
        owned = resource
        previous?.close()
    }

    fun transfer(): T = (owned ?: error("Resource ownership was already transferred or closed")).also { owned = null }

    override fun close() {
        val resource = owned
        owned = null
        resource?.close()
    }
}

/** Closes a resource if its setup block fails; a successful return transfers ownership to the caller. */
internal inline fun <T : Closeable, R> closeOnFailure(resource: T, block: () -> R): R = try {
    block()
} catch (t: Throwable) {
    runCatching { resource.close() }
    throw t
}

/**
 * A UsbDeviceConnection is owned by the port only after open() accepts it. CommonUsbSerialPort closes it when its
 * openInt fails; an already-open port rejects the new connection before adoption, so that raw connection is ours.
 */
internal inline fun <C : Closeable, P : Closeable, R> openPortWithOwnership(
    connection: C,
    port: P,
    isOpen: () -> Boolean,
    open: () -> Unit,
    setup: () -> R,
): R {
    return synchronized(port) {
        try {
            if (isOpen()) throw IllegalStateException("USB port is already open")
            open()
        } catch (t: Throwable) {
            if (isOpen()) runCatching { connection.close() }
            throw t
        }
        closeOnFailure(port, setup)
    }
}
