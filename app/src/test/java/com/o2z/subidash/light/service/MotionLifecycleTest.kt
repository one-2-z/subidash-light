package com.o2z.subidash.light.service

import android.content.ContextWrapper
import android.content.SharedPreferences
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.Settings
import com.o2z.subidash.light.ssm.EcuSnapshot
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MotionLifecycleTest {
    private var savedZero: String? = null
    private val context = object : ContextWrapper(null) {
        override fun getSystemService(name: String): Any? = null
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            val prefs = SharedPreferences::class.java
            val editor = SharedPreferences.Editor::class.java
            return Proxy.newProxyInstance(prefs.classLoader, arrayOf(prefs, editor)) { proxy, method, args ->
                when (method.name) {
                    "contains" -> false
                    "getBoolean" -> true
                    "edit" -> proxy
                    "putString" -> {
                        if (args!![0] == "tiltZero") savedZero = args[1] as String
                        proxy
                    }
                    else -> args?.lastOrNull()
                }
            } as SharedPreferences
        }
    }

    // As in the audit, bypass hardware detection and restore all process-wide settings afterwards.
    private suspend fun withSettings(test: suspend () -> Unit) {
        val settings = Repo::class.java.getDeclaredField("settings").apply { isAccessible = true }
        val oldSettings = settings.get(Repo)
        val phone = Class.forName("com.o2z.subidash.light.MainActivityKt")
            .getDeclaredField("phoneKnown").apply { isAccessible = true }.get(null)
        val known = phone.javaClass.getDeclaredField("known").apply { isAccessible = true }
        val oldPhone = known.get(phone)
        val oldMotion = Repo.motion.value
        try {
            known.set(phone, false)
            settings.set(Repo, Settings(context))
            Repo.motion.value = MotionState()
            test()
        } finally {
            Repo.motion.value = oldMotion
            settings.set(Repo, oldSettings)
            known.set(phone, oldPhone)
        }
    }

    @Test fun lateSamplesAndRepeatedShutdownCannotAffectTheNextOwnerWithoutASensor() = runBlocking {
        withSettings {
            val old = Any()
            val next = Any()
            fun sample(owner: Any, i: Int) = Motion.process(EcuSnapshot(speedKmh = 36 + i), null, 100L * i, owner)
            try {
                Motion.start(context, old)
                repeat(3) { sample(old, it) }
                assertNotNull(Repo.motion.value.lonG)
                Motion.stop(old)
                val stopped = Repo.motion.value
                assertNull(stopped.lonG)
                repeat(3) { sample(old, it) }
                assertEquals(stopped, Repo.motion.value)
                Motion.start(context, next)
                sample(next, 0)
                Motion.stop(old)
                Motion.resetSession(old)
                sample(old, 10)
                sample(next, 1)
                assertNull(Repo.motion.value.lonG)
                sample(next, 2)
                assertNotNull(Repo.motion.value.lonG)
            } finally {
                Motion.stop(old)
                Motion.stop(next)
            }
        }
    }

    @Test fun calibrationSurvivesManualResetAndTheNextSample() = runBlocking {
        withSettings {
            val owner = Any()
            val tracker = Motion::class.java.getDeclaredField("tracker").apply { isAccessible = true }.get(Motion) as GravityTracker
            val zero = Motion::class.java.getDeclaredField("zero").apply { isAccessible = true }
            val acc = GravityTracker::class.java.getDeclaredField("acc").apply { isAccessible = true }
            val oldZero = zero.get(Motion)
            val oldReading = acc.get(tracker)
            val oldGravity = tracker.gravity
            try {
                Motion.start(context, owner)
                acc.set(tracker, floatArrayOf(0f, 9.81f, 0f))
                Repo.motion.value = MotionState(maxAccel = 1f)
                Motion.calibrate()
                assertEquals("0.0,9.81,0.0", savedZero)
                assertEquals(1f, Repo.motion.value.maxAccel, 0f)
                Motion.resetMax()
                Motion.process(EcuSnapshot(), null, 1000, owner)
                assertTrue(Repo.motion.value.calibrated)
                assertEquals(0f, Repo.motion.value.maxAccel, 0f)
                assertEquals(0f, Repo.motion.value.pitchDeg!!, 0f)
            } finally {
                Motion.stop(owner)
                zero.set(Motion, oldZero)
                acc.set(tracker, oldReading)
                tracker.start(oldGravity)
            }
        }
    }
}
