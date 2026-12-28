package com.o2z.subidash.light.service

import java.io.Closeable

/** Creates and connects a resource, closing it if setup fails before ownership is returned to the caller. */
internal inline fun <T : Closeable> connectCloseable(
    create: () -> T,
    connect: (T) -> Unit,
): T {
    val resource = create()
    return try {
        connect(resource)
        resource
    } catch (failure: Throwable) {
        runCatching { resource.close() }
        throw failure
    }
}

/** Keeps ownership of an already-connected resource until its streams/adapter have been constructed successfully. */
internal inline fun <T : Closeable, R> closeOnFailure(resource: T, setup: (T) -> R): R =
    try {
        setup(resource)
    } catch (failure: Throwable) {
        runCatching { resource.close() }
        throw failure
    }
