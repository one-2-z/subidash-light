package com.o2z.subidash.light

import com.o2z.subidash.light.data.CustomParam
import com.o2z.subidash.light.data.CustomParams
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomParamsRomScopeTest {
    private fun param(id: String, romId: String? = null, role: String = "") = CustomParam(
        id = id, name = id, addr = 0xFFB040, len = 4, storage = "float", formula = "x",
        units = "", decimals = 1, role = role, romId = romId,
    )

    @Test fun legacyJsonWithoutRomIdRemainsGlobalAndRoundTripsWithoutMigration() {
        val legacy = CustomParam.fromJson(JSONObject("""{"id":"U1","name":"FLKC","addr":16756800,"len":4,"storage":"float","formula":"x","units":"","dec":1,"role":"flkc"}"""))

        assertNull(legacy.romId)
        assertFalse(legacy.toJson().has("romId"))
        assertTrue(legacy.appliesTo("52421A4007"))
        assertTrue(legacy.appliesTo("6202154007"))
    }

    @Test fun scopedDefinitionsOnlyApplyToTheirExactRomIgnoringCase() {
        val legacy = param("U1")
        val global = param("U4", "*")
        val first = param("U2", "52421A4007", "flkc")
        val second = param("U3", "6202154007", "fbkc")

        assertEquals(listOf(legacy, global, first), CustomParams.visibleFor(listOf(legacy, global, first, second), "52421a4007"))
        assertEquals(listOf(legacy, global, second), CustomParams.visibleFor(listOf(legacy, global, first, second), "6202154007"))
        assertEquals(listOf(legacy, global), CustomParams.visibleFor(listOf(legacy, global, first, second), null))
    }

    @Test fun scopedRoleOverridesDoNotCrossRomBoundaries() {
        val first = param("U1", "52421A4007", "flkc")
        val second = param("U2", "6202154007", "flkc")

        assertEquals(mapOf("flkc" to "U1"), CustomParams.rolesFor(listOf(first, second), "52421A4007"))
        assertEquals(mapOf("flkc" to "U2"), CustomParams.rolesFor(listOf(first, second), "6202154007"))
    }

    @Test fun scopedJsonRoundTripsTheNormalizedRomId() {
        val original = param("U1", "52421a4007")
        val decoded = CustomParam.fromJson(original.toJson())

        assertEquals("52421A4007", decoded.romId)
        assertTrue(decoded.appliesTo("52421A4007"))
        assertFalse(decoded.appliesTo("6202154007"))
    }

    @Test fun explicitAllRomScopeRoundTripsSeparatelyFromLegacyScope() {
        val global = param("U1", "*")
        val decoded = CustomParam.fromJson(global.toJson())

        assertEquals("*", decoded.romId)
        assertTrue(decoded.appliesTo("52421A4007"))
        assertTrue(decoded.appliesTo("6202154007"))
    }

    @Test fun changedIdsInvalidateChangedAddedAndRemovedDefinitionsOnSameRom() {
        val old = listOf(param("U1", "52421A4007"), param("U2", "52421A4007"))
        val next = listOf(param("U1", "52421A4007").copy(addr = 0xFFB044), param("U3", "52421A4007"))

        assertEquals(setOf("U1", "U2", "U3"), CustomParams.changedIds("52421A4007", old, "52421a4007", next))
    }

    @Test fun changedIdsInvalidateAllOldAndNewCustomValuesOnRomSwitch() {
        val old = listOf(param("U1", "52421A4007"), param("U2", "*"))
        val next = listOf(param("U2", "*"), param("U3", "6202154007"))

        assertEquals(setOf("U1", "U2", "U3"), CustomParams.changedIds("52421A4007", old, "6202154007", next))
    }
}
