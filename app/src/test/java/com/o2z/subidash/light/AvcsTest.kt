package com.o2z.subidash.light

import com.o2z.subidash.light.data.I18n
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.service.EngineGuard
import com.o2z.subidash.light.ssm.AvcsSide
import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.ReadAges
import com.o2z.subidash.light.ssm.RomRaider
import com.o2z.subidash.light.ssm.RomRaiderXml
import com.o2z.subidash.light.ssm.RrExpr
import com.o2z.subidash.light.ui.InfoTexts
import com.o2z.subidash.light.ui.avcsTitle
import com.o2z.subidash.light.ui.Metrics
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class AvcsTest {
    companion object {
        private val base by lazy { RomRaider.parseBase(File("src/main/assets/romraider_ssm.json").readText()) }
    }

    @Before fun install() {
        I18n.install(File("src/main/assets/i18n/en.tsv").readLines())
    }

    @After fun reset() {
        I18n.english = false
        I18n.install(emptyList())
    }

    private fun label(title: String, ru: String, en: String) {
        I18n.english = false
        assertEquals(ru, tr(title))
        I18n.english = true
        assertEquals(en, tr(title))
    }

    private fun init(rom: String, intake: Int = 0xC0) = EcuInit("A00000", rom, ByteArray(36).apply {
        this[6] = intake.toByte()
        this[35] = 0xC0.toByte()
    })

    private fun available(ecu: EcuInit) =
        RomRaider.availableBaseFrom(ecu, false, "stock", base.first, base.second, base.second.keys)

    @Test fun standardIntakeAndExhaustMatchBothLanguagesAndTheActualByteReadByTheDashboard() {
        val ecu = init("3C04784316")
        val all = available(ecu)
        val angles = listOf("P48", "P49", "P83", "P84").map { id -> all.single { it.id == id } }
        val addresses = intArrayOf(0x3C, 0x3D, 0x118, 0x119)
        val raw = byteArrayOf(63, 47, 54, 56)
        assertEquals(addresses.toList(), RomRaider.readList(angles, all).toList())
        val values = RomRaider.decode(angles, addresses, raw, all)
        assertEquals(listOf(13.0, -3.0, 4.0, 6.0), angles.map { values[it.id] })
        assertEquals(values["P48"]!!.toFloat(), EcuParams.decode(addresses, raw, 0, elapsedNow = 0).avcsDeg)
        assertNull(EcuParams.decode(intArrayOf(0x3D), byteArrayOf(47), 0, elapsedNow = 0).avcsDeg)
        label(angles[0].name, "Угол фаз впуска (AVCS) правый", "Intake VVT Advance Angle Right")
        label(angles[1].name, "Угол фаз впуска (AVCS) левый", "Intake VVT Advance Angle Left")
        label(angles[2].name, "Угол фаз выпуска (AVCS) правый", "Exhaust VVT Advance Angle Right")
        label(angles[3].name, "Угол фаз выпуска (AVCS) левый", "Exhaust VVT Advance Angle Left")
    }

    @Test fun ej20xActualAnglesFollowEachLoggerLayoutAndTargetsRemainTentative() {
        // Independent expectations from tools/romraider/community/camshafts_zombie47.json, logger_camshafts.xml v2.
        val layouts = mapOf(
            listOf("3C04784316", "3C04504316") to listOf(0xFF93C4, 0xFF93C0, 0xFF93CC, 0xFF93C8),
            listOf("5204504007", "5204584007", "5204784007") to listOf(0xFF8A6C, 0xFF8A68, 0xFF8C00, 0xFF8BFC),
            listOf("4B04505207") to listOf(0xFF88EC, 0xFF88E8, 0xFF8A80, 0xFF8A7C),
        )
        for ((roms, addresses) in layouts) for (rom in roms) {
            val rows = available(init(rom)).associateBy { it.id }
            val actual = (1..4).map { rows.getValue("Z$it") }
            assertEquals(rom, addresses, actual.map { it.addr })
            label(actual[0].name, "Впускной вал левый, реальный угол", "Camshaft In L (actual)")
            label(actual[1].name, "Впускной вал правый, реальный угол", "Camshaft In R (actual)")
            label(actual[2].name, "Выпускной вал левый, реальный угол", "Camshaft Ex L (actual)")
            label(actual[3].name, "Выпускной вал правый, реальный угол", "Camshaft Ex R (actual)")
            for (n in 5..8) {
                val target = rows.getValue("Z$n")
                assertTrue(target.name.contains('?') && target.nameEn.contains('?'))
            }
        }
    }

    @Test fun liveIntakeNeedsThisRomAndTheCorrectCapabilityEvenWhenTheByteResponds() {
        for (rom in listOf("3c04784316", "5204504007", "4B04505207")) {
            val ecu = init(rom)
            val side = RomRaider.avcsSide(ecu, available(ecu), base)
            assertEquals(AvcsSide.RIGHT, side)
            val snap = EcuParams.decode(intArrayOf(0x3C), byteArrayOf(50), 0, elapsedNow = 0, avcsSide = side)
            assertEquals(0f, snap.avcsDeg)
            label(snap.avcsTitle, "AVCS П", "AVCS R")
        }
        for (ecu in listOf(init("5204504107"), init("FFFFFFFFFF"), init("3C04784316", 0x40), init("3C04784316").copy(capabilities = byteArrayOf()))) {
            assertNull(RomRaider.avcsSide(ecu, available(ecu), base))
        }
        label(EcuSnapshot(avcsDeg = 13f).avcsTitle, "AVCS", "AVCS")
        val info = InfoTexts.byKey.getValue("home.avcs")
        assertEquals(info, InfoTexts.byKey.getValue("drive.avcs"))
        label(info.what, "Угол поворота впускного распредвала. П — правый вал, Л — левый. Если сторона не подтверждена для этого ЭБУ, буквы нет.",
            "Intake camshaft angle. R means right, L means left. The letter is omitted if the side is unconfirmed for this ECU.")
    }

    @Test fun scopedXmlCanChangeTheSideOfTheSameByteForJustOneRom() {
        // Synthetic override exercises the resolver, not evidence about a vehicle.
        val xml = """<logger><protocols><protocol id="SSM"><parameters>
            <parameter id="P48" name="Intake VVT Advance Angle Left" rom="ABC1234567" target="1" ecubyteindex="14" ecubit="7">
              <address>0x3C</address><conversions><conversion units="degrees" expr="x-50" format="0"/></conversions>
            </parameter>
        </parameters></protocol></protocols></logger>"""
        val merged = RomRaiderXml.merge(base.first, base.second, listOf("test.xml" to RomRaiderXml.parse(xml)))
        fun side(rom: String): AvcsSide? {
            val scoped = merged.scopedByRom[rom].orEmpty()
            val params = RomRaider.resolveForRom(merged.all, scoped)
            val rows = RomRaider.availableBaseFrom(init(rom), false, "stock", params, merged.byRom, base.second.keys)
            return RomRaider.avcsSide(init(rom), rows, base, scoped)
        }
        val overrideSide = side("ABC1234567")
        assertEquals(AvcsSide.LEFT, overrideSide)
        label(EcuSnapshot(avcsDeg = 5f, avcsSide = overrideSide).avcsTitle, "AVCS Л", "AVCS L")
        assertNull(side("ABC1234568"))
        assertEquals(AvcsSide.RIGHT, side("3C04784316"))
    }

    @Test fun incompatibleAmbiguousOrMissingDefinitionsDoNotGuessTheSide() {
        val ecu = init("3C04784316")
        val p = available(ecu).single { it.id == "P48" }
        for (other in listOf(p.copy(addr = 0x3D), p.copy(len = 2), p.copy(target = 2), p.copy(expr = RrExpr.parse("x")),
            p.copy(nameEn = "Intake VVT Advance Angle Right?"), p.copy(desc = RomRaider.SIBLING_NOTE))) {
            assertNull(RomRaider.avcsSide(ecu, listOf(other), base))
        }
        assertNull(RomRaider.avcsSide(ecu, listOf(p, p.copy(id = "X")), base))
        assertNull(RomRaider.avcsSide(ecu, emptyList(), base))
    }

    @Test fun absentSkippedAndExpiredSamplesLoseTheSideWithTheAngle() {
        val addr = intArrayOf(EcuParams.AVCS)
        fun sample(raw: ByteArray, skip: Set<Int> = emptySet(), age: Int = 0) =
            EcuParams.decode(addr, raw, 0, skip, ReadAges(addr, intArrayOf(age)), 0, AvcsSide.RIGHT).withoutOldValues()
        for (e in listOf(sample(byteArrayOf()), sample(byteArrayOf(55), addr.toSet()), sample(byteArrayOf(55), age = EcuSnapshot.MEDIUM_AGE_MS + 1))) {
            assertNull(e.avcsDeg)
            assertNull(e.avcsSide)
            assertEquals("AVCS", e.avcsTitle)
        }
    }

    @Test fun skewWarningUsesOnlyUnambiguousActualAnglesOfThisEngine() {
        val exact = available(init("5204504007"))
        val expected = mapOf("camInL" to "Z1", "camInR" to "Z2", "camExL" to "Z3", "camExR" to "Z4")
        assertEquals(expected, EngineGuard.actualCamRoles(exact).mapValues { it.value.id })
        assertTrue(EngineGuard.actualCamRoles(available(init("5204504107"))).isEmpty())
        val left = exact.single { it.id == "Z1" }
        assertTrue(EngineGuard.actualCamRoles(listOf(left, left)).isEmpty())
        assertTrue(EngineGuard.actualCamRoles(listOf(left.copy(nameEn = "In AVCS Target L?"))).isEmpty())
        assertTrue(EngineGuard.actualCamRoles(listOf(left, left.copy(id = "Z2"))).isEmpty())
    }

    @Test fun sameIndicatorDropsItsMarkWhenTheNextEngineHasNoConfirmedSide() {
        val before = Repo.live.value
        try {
            val indicator = Metrics.of("avcs", emptyList())!!
            Repo.live.value = EcuSnapshot(avcsDeg = 7f, avcsSide = AvcsSide.RIGHT)
            label(indicator.title, "AVCS П", "AVCS R")
            Repo.live.value = EcuSnapshot(avcsDeg = 7f)
            label(indicator.title, "AVCS", "AVCS")
            assertEquals("AVCS", indicator.short)
        } finally {
            Repo.live.value = before
        }
    }

    @Test fun borrowedCamAddressDoesNotAssertTheDonorEnginesSide() {
        val rows = available(init("5204504107")).associateBy { it.id }
        val cam = rows.getValue("Z1")
        assertTrue(cam.desc.startsWith(RomRaider.SIBLING_NOTE))
        label(Metrics.ofParam(cam).title, "Впускной вал Z1 (сторона неизвестна)", "Intake cam Z1 (side unknown)")
        label(Metrics.ofParam(rows.getValue("Z4")).title, "Выпускной вал Z4 (сторона неизвестна)", "Exhaust cam Z4 (side unknown)")
        assertEquals("Camshaft In L (actual)", cam.nameEn)
    }
}
