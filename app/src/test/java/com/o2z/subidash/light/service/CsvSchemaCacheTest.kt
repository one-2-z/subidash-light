package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.IdSetPreference
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.TelemetryProvenance
import org.junit.Assert.*
import org.junit.Test

class CsvSchemaCacheTest {
    private val p = RrParam("TEST", RrParam.Kind.EXT, 1, "", "", "", 1, 1, -1, "", "0", "",
        null, emptyList(), emptyMap())
    private val key = CsvSchemaCache.Key(LogVehicle(1, "ROM", ""), CsvChoice(setOf(p.id), emptySet()),
        listOf(p), emptyMap(), setOf(p.id), "mt", 1, 1, "stock")

    @Test fun stableSchemaReusesColumnsAndRechecksProvenanceOnPublishOrRowReplacement() {
        var rom = "ROM"
        var lookups = 0
        val cache = CsvSchemaCache({ mapOf("ECU" to (rom to "SSM")) }) { row ->
            lookups++
            TelemetryProvenance(sourceVersion = if (row === p) rom else "replacement")
        }
        val first = cache.resolve(key)
        repeat(100) { assertSame(first, cache.resolve(key.copy())) }
        assertEquals(1, lookups)
        val replacement = cache.resolve(key.copy(polled = listOf(p.copy())))
        assertEquals("replacement", replacement.layout.sources.single().sourceVersion)
        assertEquals("ROM", cache.resolve(key).layout.sources.single().sourceVersion)
        rom = "NEW"
        cache.clear()
        val updated = cache.resolve(key)
        assertEquals("NEW" to "SSM", updated.layout.endpoints["ECU"])
        assertEquals("NEW", updated.layout.sources.single().sourceVersion)
        assertEquals("ROM", first.layout.sources.single().sourceVersion)
    }

    @Test fun conflatedWatchUsesExactCurrentRowsForDuplicatesAndBothControllers() {
        val first = p.copy()
        val duplicate = p.copy()
        val transmission = p.copy(id = "TCU", target = 2)
        val current = listOf(first, duplicate, transmission)
        val retained = current.map { it.copy() }
        val cache = CsvSchemaCache({ emptyMap() }) { row ->
            TelemetryProvenance(sourceVersion = when {
                row === first -> "first"
                row === duplicate -> "duplicate"
                row === transmission -> "transmission"
                else -> "other"
            })
        }
        val input = key.copy(polled = retained)
        cache.published(current, retained)
        val schema = cache.resolve(input)
        assertSame(first, schema.layout.extras[0])
        assertSame(transmission, schema.layout.extras[1])
        assertEquals(listOf("first", "transmission"), schema.layout.sources.map { it.sourceVersion })
        cache.published(listOf(duplicate, first, transmission), retained)
        assertEquals("duplicate", cache.resolve(input).layout.sources.first().sourceVersion)
        val unrelated = input.copy(polled = retained.map { it.copy() })
        assertEquals("other", cache.resolve(unrelated).layout.sources.first().sourceVersion)
    }

    @Test fun changesToChoicesRolesAndMetadataReachTheRecorderImmediately() {
        val cache = CsvSchemaCache({ emptyMap() }) { TelemetryProvenance() }
        val base = cache.resolve(key)
        val unticked = key.copy(choice = CsvChoice(emptySet(), emptySet()))
        assertEquals(listOf(p), base.layout.extras)
        assertTrue(cache.resolve(unticked).layout.extras.isEmpty())
        assertEquals(listOf(p), cache.resolve(unticked.copy(internal = emptySet())).layout.extras)
        val iam = key.copy(roles = mapOf("iam" to p.id))
        assertTrue(cache.resolve(iam).layout.extras.isEmpty())
        val disabled = cache.resolve(iam.copy(choice = key.choice.copy(off = setOf("iam"))))
        assertFalse("iam" in disabled.layout.standard)
        assertEquals(disabled.layout.standard, disabled.columns.map { it.key })
        assertEquals(listOf(p), disabled.layout.extras)
        for (change in listOf(key.copy(vehicle = key.vehicle.copy(session = 2)), key.copy(gearbox = "at"),
            key.copy(custom = 2), key.copy(definitions = 2), key.copy(profile = "carberry42"))) {
            val plan = CsvPlan()
            plan.next(cache.resolve(key).layout, key.choice, 0)
            assertEquals(CsvPlan.Action.OPEN, plan.next(cache.resolve(change).layout, key.choice, 1))
        }
    }

    @Test fun storedSelectionsPreserveOrderAndAnEditDoesNotChangePreviousChoices() {
        val preference = IdSetPreference()
        val original = preference.parse("B,,A, ,B")
        assertEquals(listOf("B", "A"), original.toList())
        assertSame(original, preference.parse("B,,A, ,B"))
        assertTrue(preference.parse("").isEmpty())
        assertEquals(setOf("C"), preference.parse("C"))
        assertEquals(listOf("B", "A"), original.toList())
        assertEquals(original, preference.parse("B,,A, ,B"))
    }
}
