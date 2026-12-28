package com.o2z.subidash.light.service

import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceRestoreAdmissionTest {
    @Test fun restoreWaitsForServiceInitializationAndBlocksReplacementUntilReleased() = runBlocking {
        val initializationStarted = kotlinx.coroutines.CompletableDeferred<Unit>()
        val finishInitialization = kotlinx.coroutines.CompletableDeferred<Unit>()
        val initialization = async {
            ServiceRestoreAdmission.duringServiceInitialization {
                initializationStarted.complete(Unit)
                finishInitialization.await()
            }
        }
        initializationStarted.await()

        val restore = async { ServiceRestoreAdmission.acquireForRestore() }
        yield()
        assertFalse("restore entered while service initialization was active", restore.isCompleted)

        finishInitialization.complete(Unit)
        initialization.await()
        val lease = restore.await()
        var replacementStarted = false
        val replacement = async {
            ServiceRestoreAdmission.duringServiceInitialization {
                replacementStarted = true
            }
        }
        yield()
        assertFalse("replacement initialized during restore", replacementStarted)

        lease.close()
        replacement.await()
        assertTrue(replacementStarted)
    }

    @Test fun restoreLeaseIsIdempotent() = runBlocking {
        val lease = ServiceRestoreAdmission.acquireForRestore()
        lease.close()
        lease.close()
        ServiceRestoreAdmission.duringServiceInitialization { assertTrue(true) }
    }
}
