package com.o2z.subidash.light

import com.o2z.subidash.light.data.CarMods
import com.o2z.subidash.light.service.Analyzer
import com.o2z.subidash.light.service.EngineGuard
import com.o2z.subidash.light.service.LogColumns
import com.o2z.subidash.light.service.MemoryRuleStore
import com.o2z.subidash.light.service.RuleInput
import com.o2z.subidash.light.service.leanBoostText
import com.o2z.subidash.light.ssm.EcuSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** «Лог для настройщика», power by airflow, the lean-on-boost text and «Доработки машины». */
class TunerAndModsTest {
    private val offered = LogColumns.all.map { it.key }

    @Test fun tunerPresetIsTheTuningSet() {
        val keys = LogColumns.tunerKeys(offered, turbo = true, automatic = false)
        val want = listOf("rpm", "speed_kmh", "coolant_c", "intake_c", "throttle_pct", "pedal_pct", "load_grev", "avcs_deg", "maf_gs",
            "inj_pw_ms", "inj_duty_pct", "af_corr_pct", "af_learn_pct", "afr", "timing_deg", "iam", "fbkc_deg", "flkc_deg",
            "target_boost_kpa", "wgdc_pct", "boost_bar")
        assertEquals(want, keys)
        // every key is a real column, in the order of the list
        assertTrue(keys.all { it in offered })
        assertEquals(offered.filter { it in keys }, keys)
    }

    @Test fun tunerPresetTakesTheGearAndLeavesTurboColumnsOnAnNa() {
        val at = LogColumns.tunerKeys(offered, turbo = true, automatic = true)
        assertTrue("afr" in at && "gear" in at)
        val na = LogColumns.tunerKeys(offered, turbo = false, automatic = false)
        assertFalse("wgdc_pct" in na || "target_boost_kpa" in na || "gear" in na)
        assertTrue("afr" in na && "boost_bar" in na)
    }

    private fun rr(id: String, addr: Int, bit: Int = -1, kind: com.o2z.subidash.light.ssm.RrParam.Kind = com.o2z.subidash.light.ssm.RrParam.Kind.EXT) =
        com.o2z.subidash.light.ssm.RrParam(id = id, kind = kind, target = 1, name = id, nameEn = id, desc = "", addr = addr, len = 1, bit = bit,
            units = "", format = "0", storage = "", expr = null, deps = emptyList(), conversions = emptyMap())

    @Test fun logExtrasAreOnlyWhatTheDriverTicked() {
        // Enderold's 572 log: the guard's IAM, the AFR target and the fan and A/C switches read for the rules came out as
        // columns he never chose, with the IAM column itself switched off
        val sw = com.o2z.subidash.light.ssm.RrParam.Kind.SWITCH
        val iam = rr("E31", 0x20000); val afrTarget = rr("E123", 0x20010); val ac = rr("S26", 0x65, 5, sw)
        val fan1 = rr("S28", 0x65, 7, sw); val fan2 = rr("S29", 0x65, 6, sw)
        val mine = rr("E32", 0x20020); val rpm = rr("P8", 0x0E, kind = com.o2z.subidash.light.ssm.RrParam.Kind.STD)
        val polled = listOf(iam, afrTarget, ac, fan1, fan2, mine, rpm)
        val roles = mapOf("iam" to "E31", "afrTarget" to "E123", "ac" to "S26", "fan1" to "S28", "fan2" to "S29")
        val internal = roles.values.toSet()
        val on = setOf("rpm", "coolant_c")
        assertEquals(listOf(mine), LogColumns.extras(polled, roles, internal, ticked = setOf("E32", "P8"), on = on))
        // ticked by the driver as well: a column as before, but not twice where a regular column already has it
        assertEquals(listOf(iam, fan1, mine), LogColumns.extras(polled, roles, internal, ticked = setOf("E31", "S28", "E32"), on = on))
        assertEquals(listOf(fan1, mine), LogColumns.extras(polled, roles, internal, ticked = setOf("E31", "S28", "E32"), on = on + "iam"))
    }

    @Test fun leanTextShowsTheTargetAndWhatToCheck() {
        val t = leanBoostText(13.3f, 11.2f)
        assertTrue(t, t.contains("13") && t.contains("ЭБУ просит 11"))
        assertTrue(t.contains("давление топлива") && t.contains("3 бар") && t.contains("ДМРВ") && t.contains("форсунки") && t.contains("лог"))
        assertFalse(leanBoostText(13.3f, null).contains("ЭБУ просит"))
        // a wrong address is no target
        assertFalse(leanBoostText(13.3f, 2f).contains("ЭБУ просит"))
    }

    @Test fun targetAfrFromEachUnit() {
        assertEquals(11.0f, EngineGuard.afrOf(11.0f, "estimated AFR")!!, 1e-4f)
        assertEquals(11.76f, EngineGuard.afrOf(0.8f, "lambda")!!, 1e-3f)
        assertEquals(11.76f, EngineGuard.afrOf(1.25f, "fuel-air equivalence ratio")!!, 1e-3f)
        assertNull(EngineGuard.afrOf(0f, "fuel-air equivalence ratio"))
        assertNull(EngineGuard.afrOf(40f, "estimated AFR"))
    }

    @Test fun leanRuleSaysWhatTheEcuAskedFor() {
        val said = ArrayList<String>()
        val a = Analyzer(MemoryRuleStore(), { id, text, _, _ -> if (id == "leanBoost") said += text })
        for (i in 0..30) {
            val e = EcuSnapshot(timeMs = 100_000L + i * 100L, rpm = 4500, speedKmh = 90, coolantC = 90, throttlePct = 100f,
                mapKpa = 200f, atmKpa = 100f, lambda = 13.3f / 14.7f, mafGs = 180f)
            a.process(RuleInput(e, turbo = true, targetAfr = 11.0f))
        }
        assertTrue(said.toString(), said.isNotEmpty() && said.first().contains("ЭБУ просит 11"))
    }

    @Test fun modsRoundTripAndWhatResetsTheBoostNorms() {
        val m = CarMods(catFront = true, downpipe = true, intake = true, tune = CarMods.Tune.STAGE1)
        assertEquals(m, CarMods.parse(m.encode()))
        assertEquals(CarMods(), CarMods.parse(""))
        assertEquals(CarMods(), CarMods.parse("tune=nonsense,unknown"))
        // the intake changes the MAF, not the boost
        assertEquals(CarMods().boostKey, CarMods(intake = true).boostKey)
        assertNotEquals(CarMods().boostKey, CarMods(tune = CarMods.Tune.STAGE1).boostKey)
        assertNotEquals(CarMods().boostKey, CarMods(bigTurbo = true).boostKey)
        assertEquals("", CarMods().tag())
        assertEquals("Stage 1 · без перед. кат. · даунпайп · впуск", m.tag())
        assertTrue(CarMods(downpipe = true).stockTuneFreeFlow)
        assertFalse(CarMods(downpipe = true, tune = CarMods.Tune.STAGE2).stockTuneFreeFlow)
    }

    @Test fun catalystCodesWithTheCatalystGone() {
        val base = "КПД катализатора ниже порога"
        assertEquals(base, CarMods().dtcHint("P0420", base))
        // a rear catalyst sits after the rear sensor: the monitor doesn't see it
        assertEquals(base, CarMods(catRear = true).dtcHint("P0420", base))
        assertTrue(CarMods(catFront = true).dtcHint("P0420", base)!!.contains("прошивка"))
        assertTrue(CarMods(catUpPipe = true).dtcHint("P2096", null)!!.contains("заднему зонду"))
        assertEquals("x", CarMods(catFront = true).dtcHint("P0171", "x"))
    }

    @Test fun modsChangeTheHintsAndForgetTheBoost() {
        val said = HashMap<String, String>()
        val store = MemoryRuleStore()
        val a = Analyzer(store, { id, text, _, _ -> said[id] = text })
        val mods = CarMods(downpipe = true)
        for (i in 0..30) {
            val e = EcuSnapshot(timeMs = 200_000L + i * 100L, rpm = 4000, speedKmh = 90, coolantC = 90, throttlePct = 100f,
                mapKpa = 230f, atmKpa = 100f, wastegatePct = 10f, lambda = 0.78f)
            a.process(RuleInput(e, turbo = true, targetBoostKpa = 90f, mods = mods))
        }
        assertTrue(said["overboost"].toString(), said["overboost"]!!.contains("WGDC"))
        store.boostBase = 95f; store.spool = "{}"
        a.forgetBoostNorms()
        a.process(RuleInput(EcuSnapshot(timeMs = 300_000L, rpm = 800, coolantC = 90), mods = mods))
        assertEquals(0f, store.boostBase, 0f)
        assertEquals("", store.spool)
    }
}
