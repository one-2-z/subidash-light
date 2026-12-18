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
