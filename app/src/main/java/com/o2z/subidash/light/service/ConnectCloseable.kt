package com.o2z.subidash.light.service

import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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

/** Connects a blocking resource on IO and closes it from the cancellation handler to unblock an in-flight connect. */
internal suspend fun <T : Closeable> connectCancellable(create: () -> T, connect: (T) -> Unit): T =
    suspendCancellableCoroutine { continuation ->
        val resource = try {
            create()
        } catch (failure: Throwable) {
            continuation.resumeWithException(failure)
            return@suspendCancellableCoroutine
        }
        val closed = AtomicBoolean(false)
        fun closeResource() {
            if (closed.compareAndSet(false, true)) runCatching { resource.close() }
        }
        continuation.invokeOnCancellation { closeResource() }
        CoroutineScope(continuation.context).launch(Dispatchers.IO) {
            try {
                connect(resource)
                continuation.resume(resource) { _, _, _ -> closeResource() }
            } catch (failure: Throwable) {
                closeResource()
                continuation.resumeWithException(failure)
            }
        }
    }
