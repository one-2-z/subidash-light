package com.o2z.subidash.light

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.o2z.subidash.light.data.NavMenu
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.Settings
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Settings normally asks Android about the display and telephony on first use.
internal inline fun withHeadUnitSettings(context: Context, test: (Settings) -> Unit) {
    val phone = Class.forName("com.o2z.subidash.light.MainActivityKt")
        .getDeclaredField("phoneKnown").apply { isAccessible = true }.get(null)
    val known = phone.javaClass.getDeclaredField("known").apply { isAccessible = true }
    val oldPhone = known.get(phone)
    try {
        known.set(phone, false)
        test(Settings(context))
    } finally {
        known.set(phone, oldPhone)
    }
}

class SettingsPreferencesTest {
    private val values = mutableMapOf<String, Any?>()
    private val applied = mutableListOf<Map<String, Any?>>()
    private val committed = mutableListOf<Map<String, Any?>>()

    private fun recordingEditor(): SharedPreferences.Editor {
        val pending = mutableMapOf<String, Any?>()
        val editor = SharedPreferences.Editor::class.java
        return Proxy.newProxyInstance(editor.classLoader, arrayOf(editor)) { proxy, method, args ->
            when (method.name) {
                "putString", "putBoolean", "putInt", "putLong", "putFloat" -> {
                    pending[args!![0] as String] = args[1]
                    proxy
                }
                "apply", "commit" -> {
                    values.putAll(pending)
                    val writes = if (method.name == "commit") committed else applied
                    writes.add(pending.toMap())
                }
                else -> error("Unexpected editor call: ${method.name}")
            }
        } as SharedPreferences.Editor
    }

    private val context = object : ContextWrapper(null) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            assertEquals("settings", name)
            val prefs = SharedPreferences::class.java
            return Proxy.newProxyInstance(prefs.classLoader, arrayOf(prefs)) { _, method, args ->
                when (method.name) {
                    "contains" -> values.containsKey(args!![0] as String)
                    "getFloat", "getString" -> values[args!![0] as String] ?: args[1]
                    "edit" -> recordingEditor()
                    else -> error("Unexpected preference call: ${method.name}")
                }
            } as SharedPreferences
        }
    }

    @Test fun relaySafetyLatchUsesSynchronousWrites() {
        withHeadUnitSettings(context) { settings ->
            settings.relaysAllOff = true
            settings.relaysAllOff = false
        }
        assertEquals(listOf(mapOf("relaysAllOff" to true), mapOf("relaysAllOff" to false)), committed)
        assertTrue(applied.isEmpty())
    }

    @Test fun migrationAndCalibrationRepairRunOnceAndUnchangedTurboIsNotRewritten() {
        values["price"] = 75f
        values["fuelK"] = 2f
        repeat(2) {
            withHeadUnitSettings(context) { settings ->
                assertEquals("KGS", settings.currency)
                assertEquals(1.0, settings.fuelK, 0.0)
                settings.updateOtherTurbo { it.identified("car1") }
            }
        }
        assertEquals(listOf(
            mapOf("currency" to "KGS"),
            mapOf("fuelK" to 1f),
            mapOf("otherTurbo" to "car1|UNKNOWN|UNKNOWN")
        ), applied)
        assertTrue(committed.isEmpty())
    }

    @Test fun relatedKeysAreAppliedTogetherAndSingleValuesKeepTheirTypes() {
        val oldMenu = Repo.navMenu.value
        try {
            withHeadUnitSettings(context) { settings ->
                settings.currency = "  KGS "
                settings.logEnabled = false
                settings.mapCardZoom = 25f
                settings.currentTripId = 42L
                settings.navMenu = NavMenu(listOf("Settings", "Home"), setOf("Home"))
                settings.fastPollOffRoms = mapOf("ROM" to 123L)
            }
            assertEquals(listOf(
                mapOf("currency" to "KGS"),
                mapOf("log" to false),
                mapOf("mapCardZoom" to 19f),
                mapOf("tripId" to 42L),
                mapOf("navOrder" to "Settings,Home", "navHidden" to "Home"),
                mapOf("fastPollOffRoms" to "ROM@123", "fastPollOffBuild" to BuildConfig.VERSION_CODE)
            ), applied)
        } finally {
            Repo.navMenu.value = oldMenu
        }
    }
}
