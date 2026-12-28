package com.o2z.subidash.light.service

import kotlinx.coroutines.CancellationException

/** Capture an optional failure without ever converting coroutine cancellation into an ordinary failed Result. */
internal inline fun <T> runCatchingExceptCancellation(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Throwable) {
    Result.failure(failure)
}

/** Suspend counterpart for best-effort diagnostics whose cancellation must stop the owning session. */
internal suspend fun <T> runSuspendCatching(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Throwable) {
    Result.failure(failure)
}
