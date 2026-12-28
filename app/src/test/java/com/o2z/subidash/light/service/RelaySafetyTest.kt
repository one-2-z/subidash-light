package com.o2z.subidash.light.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class RelaySafetyTest {
    @Test fun panicWaitsForInFlightTickBeforeQueuingEmergencyX() {
        val gate = RelayCommandGate()
        val tickEntered = CountDownLatch(1)
        val releaseTick = CountDownLatch(1)
        val panicEntered = CountDownLatch(1)
        val commands = Collections.synchronizedList(mutableListOf<String>())

        val tick = Thread {
            gate.serialized {
                tickEntered.countDown()
                check(releaseTick.await(2, TimeUnit.SECONDS))
                commands += "O 1 1"
            }
        }
        tick.start()
        assertTrue(tickEntered.await(2, TimeUnit.SECONDS))

        val panic = Thread {
            gate.serialized {
                panicEntered.countDown()
                commands += "X"
            }
        }
        panic.start()
        assertFalse("panic must wait for the in-flight tick", panicEntered.await(100, TimeUnit.MILLISECONDS))
        releaseTick.countDown()
        tick.join(2000)
        panic.join(2000)

        assertFalse(tick.isAlive)
        assertFalse(panic.isAlive)
        assertEquals(listOf("O 1 1", "X"), commands)
    }

    @Test fun testPulseIsRejectedWhileAllOffIsLatched() {
        val gate = RelayCommandGate()
        val commands = mutableListOf<String>()
        assertFalse(gate.testPulse({ true }) { commands += "P 1 1000" })
        assertTrue(gate.testPulse({ false }) { commands += "P 1 1000" })
        assertEquals(listOf("P 1 1000"), commands)
    }

    @Test fun outboxHasStrictCapacityUnderConcurrentProducers() {
        val queue = BoundedSensorBoxOutbox(capacity = 8)
        val start = CountDownLatch(1)
        val done = CountDownLatch(32)
        repeat(32) { n ->
            Thread {
                start.await()
                queue.offer("N$n")
                done.countDown()
            }.start()
        }
        start.countDown()
        assertTrue(done.await(2, TimeUnit.SECONDS))
        assertEquals(8, queue.size)
        repeat(8) { assertTrue(queue.poll()!!.startsWith("N")) }
        assertNull(queue.poll())
    }

    @Test fun emergencyXPurgesOnlyQueuedRelayActuationAndPreservesOtherFifoTraffic() {
        val queue = BoundedSensorBoxOutbox(capacity = 8)
        assertTrue(queue.offer("C 1 4 L 0 0 0 0"))
        assertTrue(queue.offer("H"))
        assertTrue(queue.offer("G 500000 0 0"))
        assertTrue(queue.offer("O 1 1"))
        assertTrue(queue.offer("P 2 1000"))
        assertTrue(queue.offer("Y L 16 2"))
        assertTrue(queue.offer("B 3 120 120"))
        assertTrue(queue.offer("W 4 200"))
        assertTrue(queue.offer("X"))
        assertEquals(5, queue.size) // four preserved lines plus the reserved emergency slot
        assertEquals("X", queue.poll())
        assertEquals("C 1 4 L 0 0 0 0", queue.poll())
        assertEquals("H", queue.poll())
        assertEquals("G 500000 0 0", queue.poll())
        assertEquals("Y L 16 2", queue.poll())
        assertNull(queue.poll())
    }

    @Test fun repeatedEmergencyXIsCoalescedAndSetupBatchAdmissionIsAtomic() {
        val queue = BoundedSensorBoxOutbox(capacity = 2)
        assertTrue(queue.offer("H"))
        assertFalse(queue.offerBatch(listOf("C 1 4 L 0 0 0 0", "C 2 4 L 0 0 0 0")))
        assertEquals("H", queue.poll())
        assertNull(queue.poll())
        assertTrue(queue.offerBatch(listOf("C 1 4 L 0 0 0 0", "H 3000")))
        assertTrue(queue.offer("X"))
        assertTrue(queue.offer("X"))
        assertEquals(3, queue.size)
        assertEquals("X", queue.poll())
        assertEquals("C 1 4 L 0 0 0 0", queue.poll())
        assertEquals("H 3000", queue.poll())
        assertNull(queue.poll())
    }

    @Test fun emergencyXIsNextAfterAtMostOneAlreadyPolledWrite() {
        val queue = BoundedSensorBoxOutbox(capacity = 4)
        assertTrue(queue.offer("O 1 1"))
        assertTrue(queue.offer("C 1 4 L 0 0 0 0"))
        assertTrue(queue.offer("O 2 1"))
        assertEquals("O 1 1", queue.poll()) // the single writer has this line in flight
        assertTrue(queue.offer("X"))
        assertEquals("X", queue.poll())
        assertEquals("C 1 4 L 0 0 0 0", queue.poll())
        assertNull(queue.poll())
    }

    @Test fun panicPurgesQueuedRelayOnAndTestPulseAndNextTickKeepsOutputsOff() {
        val gate = RelayCommandGate()
        val queue = BoundedSensorBoxOutbox(capacity = 8)
        val sent = mutableMapOf(1 to "O 1 0")
        var allOff = false

        // One regular tick may have admitted both an automatic ON and a manual test pulse.
        gate.serialized {
            assertTrue(offerIfChanged(sent, 1, "O 1 1", offer = queue::offer))
            assertTrue(gate.testPulse({ allOff }) { queue.offer("P 2 1000") })
        }

        // Panic is serialized with that tick; X removes both queued actuation commands.
        gate.serialized {
            allOff = true
            assertTrue(queue.offer("X"))
            sent.clear()
        }

        assertEquals("X", queue.poll())

        // The next regular tick observes the latch and can only enqueue OFF.
        gate.serialized {
            val command = if (allOff) "O 1 0" else "O 1 1"
            offerIfChanged(sent, 1, command, offer = queue::offer)
        }
        assertEquals("O 1 0", queue.poll())
        assertNull(queue.poll())
    }

    @Test fun rejectedRelayAndDisplayOffersDoNotAdvanceTheirCachesAndAreRetried() {
        val queue = BoundedSensorBoxOutbox(capacity = 1)
        val relayCache = mutableMapOf(1 to "O 1 0")
        val displayCache = mutableMapOf("screen:0" to "L 0 1 OLD")
        assertTrue(queue.offer("H"))
        assertFalse(offerIfChanged(relayCache, 1, "O 1 1", offer = queue::offer))
        assertFalse(offerIfChanged(displayCache, "screen:0", "L 0 1 NEW", offer = queue::offer))
        assertEquals("O 1 0", relayCache[1])
        assertEquals("L 0 1 OLD", displayCache["screen:0"])
        assertEquals("H", queue.poll())
        assertTrue(offerIfChanged(relayCache, 1, "O 1 1", offer = queue::offer))
        assertEquals("O 1 1", relayCache[1])
        assertEquals("O 1 1", queue.poll())
        assertTrue(offerIfChanged(displayCache, "screen:0", "L 0 1 NEW", offer = queue::offer))
        assertEquals("L 0 1 NEW", displayCache["screen:0"])
    }

    @Test fun firstIdentificationCleanupPreservesEmergencyXOnly() {
        val queue = BoundedSensorBoxOutbox(capacity = 4)
        queue.offer("C 1 4 L 0 0 0 0")
        queue.offer("H")
        queue.offer("X")
        queue.offer("O 1 0")
        queue.clearNormalPreservingEmergency()
        assertEquals(1, queue.size)
        assertEquals("X", queue.poll())
        assertNull(queue.poll())
    }
}
