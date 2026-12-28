package com.o2z.subidash.light.service

import org.junit.Assert.assertEquals
import org.junit.Test

class BleUartCancellationTest {
    private class TrackedGatt {
        var closeCount = 0
    }

    @Test fun cancellationClosesGattAlreadyAttached() {
        val gatt = TrackedGatt()
        val owner = CancellableResource<TrackedGatt> { it.closeCount++ }

        owner.attach(gatt)
        owner.close()
        owner.close()

        assertEquals(1, gatt.closeCount)
    }

    @Test fun gattReturnedAfterCancellationIsClosedImmediately() {
        val gatt = TrackedGatt()
        val owner = CancellableResource<TrackedGatt> { it.closeCount++ }

        owner.close()
        owner.attach(gatt)

        assertEquals(1, gatt.closeCount)
    }
}
