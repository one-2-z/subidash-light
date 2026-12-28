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

    @Test fun emergencyXIsRetainedAndDrainedBeforeNormalCommandsWhenFull() {
        val queue = BoundedSensorBoxOutbox(capacity = 3)
        assertTrue(queue.offer("A"))
        assertTrue(queue.offer("B"))
        assertTrue(queue.offer("C"))
        assertTrue(queue.offer("X"))
        assertEquals(3, queue.size)
        assertEquals("X", queue.poll())
        assertEquals("A", queue.poll())
        assertEquals("B", queue.poll())
        assertNull(queue.poll())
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
