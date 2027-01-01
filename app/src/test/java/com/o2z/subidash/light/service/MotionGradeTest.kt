package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.GpsFix
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.EcuSnapshot
import org.junit.Assert.*
import org.junit.Test

class MotionGradeTest {
    @Test fun speedSlopeUsesElapsedTimeAndExpiresEvenWithoutAnotherSpeed() {
        val oldState = Repo.motion.value
        try {
            Motion.resetSession()
            fun sample(kmh: Int?, elapsed: Long, wall: Long) =
                Motion.process(EcuSnapshot(speedKmh = kmh), null, wall, elapsedMs = elapsed)
            sample(36, 0, 3_600_000)
            sample(37, 100, 3_600_100)
            sample(38, 200, 200)
            assertEquals(1f / 3.6f / 0.1f / 9.81f, Repo.motion.value.lonG!!, 0.0001f)
            sample(null, 1001, 1001)
            assertNull(Repo.motion.value.lonG)
            repeat(5000) { sample(36, 1100, 1100) }
            sample(37, 1200, 1200)
            assertNull(Repo.motion.value.lonG)
            sample(38, 1300, 1300)
            assertNotNull(Repo.motion.value.lonG)
            sample(39, 0, 1400)
            assertNull(Repo.motion.value.lonG)
        } finally {
            Motion.resetSession()
            Repo.motion.value = oldState
        }
    }

    @Test fun twelveHoursParkedThenAnUphillDrive() {
        val grade = GpsGrade()
        repeat(86_400) { grade.add(0.0, 200.0 + it % 5) }
        assertEquals(1, grade.size)
        assertNull(grade.percent)
        for (i in 1..30) {
            grade.add(10.0, 200.0 + 0.5 * i)
            if (i <= 6) assertNull(grade.percent) else assertEquals(5f, grade.percent!!, 0.001f)
        }
        repeat(86_400) { grade.add(0.0, 215.0 + it % 5) }
        assertEquals(16, grade.size)
        assertEquals(5f, grade.percent!!, 0.001f)
    }

    @Test fun tinyStepsStillAccumulateAndUseTheCurrentHeight() {
        val grade = GpsGrade()
        grade.add(0.0, 100.0)
        for (i in 1..100_000) {
            grade.add(0.01, 100.0 - i * 0.0003)
            assertTrue(grade.size <= 301)
            if (i > 6000) assertEquals(-3f, grade.percent!!, 0.001f)
        }
    }

    @Test fun includesExactly150MetresThenDropsTheOldestSample() {
        val grade = GpsGrade()
        grade.add(0.0, 0.0)
        repeat(300) { grade.add(0.5, 15.0) }
        assertEquals(301, grade.size)
        assertEquals(10f, grade.percent!!, 0f)
        grade.add(0.5, 15.0)
        assertEquals(301, grade.size)
        assertEquals(0f, grade.percent!!, 0f)
        grade.clear()
        assertEquals(0, grade.size)
        assertNull(grade.percent)
    }

    @Test fun rejectsSteepGradesAndRecoversFromInvalidFixes() {
        val grade = GpsGrade()
        grade.add(0.0, 100.0)
        grade.add(100.0, 140.0)
        assertNull(grade.percent)
        grade.add(1.0, Double.NaN)
        grade.add(Double.NaN, 110.0)
        grade.add(25.0, 95.0)
        assertEquals(-4f, grade.percent!!, 0f)
    }

    @Test fun reconnectDoesNotJoinTwoDrivesOrClearPeaks() {
        val oldSession = Repo.rrSession.value
        val oldState = Repo.motion.value
        val e = EcuSnapshot()
        var time = 0L
        fun fix(m: Double, h: Double) {
            time += 500L
            Motion.process(e, GpsFix(0f, h, 1f, 8, time, lat = m / 111320.0, lon = 0.0), time)
        }
        try {
            Motion.resetSession()
            Repo.motion.value = MotionState(maxAccel = 0.5f)
            repeat(86_400) { fix(0.0, 200.0) }
            for (i in 1..30) fix(i * 10.0, 200.0 + i * 0.5)
            assertEquals(5f, Repo.motion.value.gradePct!!, 0.001f)
            Repo.rrSession.value++
            fix(320.0, 215.0)
            assertNull(Repo.motion.value.gradePct)
            fix(420.0, 200.0)
            assertNull(Repo.motion.value.gradePct)
            fix(520.0, 198.0)
            assertEquals(-2f, Repo.motion.value.gradePct!!, 0.001f)
            Motion.resetSession()
            assertNull(Repo.motion.value.gradePct)
            assertEquals(0.5f, Repo.motion.value.maxAccel, 0f)
        } finally {
            Repo.rrSession.value = oldSession
            Motion.resetSession()
            Repo.motion.value = oldState
        }
    }
}
