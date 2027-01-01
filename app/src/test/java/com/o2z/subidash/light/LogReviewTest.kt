package com.o2z.subidash.light

import androidx.compose.ui.graphics.Color
import com.o2z.subidash.light.data.DistanceUnits
import com.o2z.subidash.light.service.LogColumns
import com.o2z.subidash.light.ui.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class LogReviewTest {
    @Test fun romRaiderScalesAndOpensTheActualChannelsWithoutRewritingTheFile() {
        val file = File.createTempFile("romraider", ".csv")
        try {
            val csv = "Time (msec),Engine Speed (rpm),Vehicle Speed (mph),Fuel Rate (l/h)," +
                "Coolant Temperature (F),Throttle Opening Angle (%),Manifold Relative Pressure (psi)," +
                "A/F Sensor #1 (lambda),Target AFR (AFR),Knocking Correction (deg)\n" +
                (0..60).joinToString("\n") { "${it * 1000},2000,60,6,194,95,10,0.9,11,-6" }
            file.writeText(csv)
            val d = readLog(file)
            val r = reviewLog(d, d.t.indices)
            assertEquals(1.609344, r.summary!!.km!!, 1e-6)
            assertEquals(0.1, r.summary!!.litres!!, 1e-7)
            val event = r.events.single()
            assertEquals(LogRule.LEAN, event.rule)
            assertEquals(13.23, event.value, 1e-5)
            assertEquals(d.series[6].key, event.keys.first())
            assertEquals(0.9f, d.series[6].v[0], 0f)
            assertTrue(CheckTopic.KNOCK in r.missing)
            assertEquals(csv, file.readText())
        } finally {
            file.delete()
        }
    }

    @Test fun jdmScanDoesNotInterpretAbsolutePressureTargetsOrVoltsAsBoostAndAfr() {
        val header = "Время (мс);Обороты (об/мин);Скорость (км/ч);Расход топлива (л/ч);Температура ОЖ (°C);" +
            "Дроссель (%);Manifold Absolute Pressure (kPa);Target Boost (bar);A/F Sensor #1 (V);Target AFR (AFR)"
        val rows = (0..60).joinToString("\n") { "${it * 1000};2000;36;3,6;90;95;180;1;14;14" }
        val d = read("$header\n$rows")
        val r = reviewLog(d, d.t.indices)
        assertEquals(10.0, r.summary!!.per100!!, 1e-5)
        assertTrue(CheckTopic.BOOST in r.missing)
        assertNull(d.mapping["boost_kpa"])
        assertNull(d.mapping["afr"])
        assertEquals(1, d.mapping.incompatible.size)
        assertTrue(r.events.isEmpty())
    }

    @Test fun duplicatesAndUndeclaredDimensionsStayVisibleButAreNeverGuessed() {
        val d = read("Time (s),Engine_Speed_(rpm),RPM,Vehicle Speed (mph),Speed (km/h),Boost,AFR (V),IAM (raw)\n" +
            "0,1200,1500,10,2,1,13,8\n1,1250,1550,12,4,1,14,8")
        val r = reviewLog(d, d.t.indices)
        assertEquals(ReviewBlock.RPM, r.block)
        assertNull(r.summary!!.km)
        assertEquals(7, d.series.size)
        assertEquals(2, d.mapping.ambiguous.size)
        assertEquals(3, d.mapping.incompatible.size)
        assertNull(d.mapping["iam"])
        assertNull(d.mapping["boost_kpa"])
    }

    @Test fun eventAndReportKeepTheExactDuplicateTimestampRow() {
        val d = read("Time,rpm,inj_duty_pct,epoch_ms\n" +
            (0..70).joinToString("\n") { i ->
                val normal = "${i * 1000},2000,40,0"
                if (i == 35) "$normal\n35000,2000,98,1" else normal
            }, first = 0)
        val rows = logWindow(d.t, 5.0, 65.0)
        val event = reviewLog(d, rows).events.single()
        assertEquals(36, event.row)
        assertEquals(listOf("inj_duty_pct", "rpm"), event.keys)
        val fraction = logPosition(d.t, event.row, 5.0, 65.0)
        assertEquals(0.5f, fraction, 0f)
        assertEquals(36, logCursor(d.t, rows, 5 + fraction * 60.0, event.row))
        assertEquals(35, logCursor(d.t, rows, 35.0, null))
        val part = d.csvWindow(rows)!!
        assertEquals(rows.count(), part.rows.size)
        assertEquals("35000,2000,98,1", part.rows[event.row - rows.first])
        assertEquals(5.0, part.start, 0.0)
        assertEquals(65.0, part.end, 0.0)
    }

    private fun drive(
        columns: String, seconds: Int = 100, preface: String = "", values: (Int) -> String,
    ): LogData = read(buildString {
        append(preface)
        appendLine("Time,rpm,$columns,epoch_ms")
        for (i in 0..seconds) appendLine("${1000 * i},2200,${values(i)},${1000 * i}")
    })

    @Test fun lowIamIsVisibleInAFlatWindowAndKeepsItsColourWhenZooming() {
        val d = drive("iam", seconds = 3) { if (it < 3) "0.5" else "1" }
        val iam = d.mapping["iam"]!!
        val scale = d.tableScale(iam)
        val low = scale.tint(0.5f, stats(iam.v, 0, 3))
        assertEquals(C.Red.copy(alpha = 0.32f), low)
        assertEquals(low, scale.tint(0.5f, stats(iam.v, 0, 4)))
        assertEquals(C.Orange.copy(alpha = 0.32f), scale.tint(0.75f, null))
        assertEquals(C.Green.copy(alpha = 0.32f), scale.tint(0.95f, null))
        assertEquals(Color.Transparent, scale.tint(12f, null))
        assertEquals(Color.Transparent, scale.tint(Float.NaN, null))
        val old = read("time,iam,t_ms\n0,0.5,0")
        assertEquals(scale, old.tableScale(old.series.single()))
    }

    @Test fun declaredIamScaleAppliesOnlyToTheTableAndNeverChangesCsvValues() {
        val d = read("Time (s),IAM [0-1],Ignition Advance Multiplier (0–16),IAM (ratio)\n0,0.5,8,0.5\n1,1,16,1")
        val (one, sixteen, ratio) = d.series
        assertEquals(LogCellScale.IAM_SIXTEEN, d.tableScale(sixteen))
        assertEquals(d.tableScale(one).tint(0.5f, null), d.tableScale(sixteen).tint(8f, null))
        assertEquals(d.tableScale(one), d.tableScale(ratio))
        assertEquals(8f, sixteen.v[0], 0f)
        assertEquals(Color.Transparent, d.tableScale(sixteen).tint(17f, null))
        assertEquals(C.Red.copy(alpha = 0.32f), d.tableScale(sixteen).tint(1f, null))
    }

    @Test fun romRaiderExtrasUseTheRecordedConversionEvenWithoutLocalDefinitions() {
        val d = drive("E1 IAM raw ecu value,E1 IAM multiplier,E111 IAM (1-byte) raw ecu value," +
            "P90 IAM multiplier,E39 Feedback Knock Correction (4-byte) degrees,P91 Fine Learning Knock Correction degrees",
            seconds = 1) { "1,1,1,1,-2,-2" }
        val scales = d.series.drop(1).map(d::tableScale)
        assertEquals(listOf(LogCellScale.IAM_SIXTEEN, LogCellScale.IAM_ONE, LogCellScale.NEUTRAL,
            LogCellScale.IAM_ONE, LogCellScale.PULL, LogCellScale.PULL), scales)
        assertNotEquals(scales[0].tint(1f, null), scales[1].tint(1f, null))
        val mixed = read("time,coolant_c,IAM [raw],FBKC (deg)\n0,90,8,-2")
        assertEquals(LogCellScale.NEUTRAL, mixed.tableScale(mixed.series[1]))
        assertEquals(LogCellScale.PULL, mixed.tableScale(mixed.series[2]))
    }

    @Test fun unknownScaleOrUnitNeverGetsTheRelativeHeatMap() {
        for (title in listOf("IAM", "iam", "IAM (raw)", "IAM (%)", "FBKC (V)", "FLKC")) {
            val d = read("time,$title\n0,0.5\n1,8")
            val s = d.series.single()
            assertEquals(title, Color.Transparent, d.tableScale(s).tint(s.v[0], stats(s.v, 0, 2)))
        }
    }

    @Test fun onlyNegativeDegreeCorrectionsUseThePullScale() {
        val d = read("Time (s),Feedback Knock Correction (deg),FLKC [°],Engine Speed (rpm)\n0,-3,-1,900\n1,0,1,1200")
        val range = floatArrayOf(-5f, 0f, 5f)
        for (s in d.series.take(2)) {
            val scale = d.tableScale(s)
            assertEquals(C.Red.copy(alpha = 0.45f), scale.tint(-3f, null))
            assertEquals(C.Orange.copy(alpha = 0.28f), scale.tint(-1f, range))
            assertEquals(Color.Transparent, scale.tint(0f, range))
            assertEquals(Color.Transparent, scale.tint(1f, range))
        }
        assertEquals(LogCellScale.RELATIVE, d.tableScale(d.series.last()))
        val native = drive("fbkc_deg,flkc_deg,knock_deg", seconds = 1) { "-3,-1,0" }
        assertTrue(native.series.drop(1).all { native.tableScale(it) == LogCellScale.PULL })
        val journal = read("time,duration_s,max_pull_deg,rpm,load_g_rev\n0,1,-3,2000,1")
        assertEquals(LogCellScale.PULL, journal.tableScale(journal.mapping["max_pull_deg"]!!))
    }

    @Test fun sustainedEventsComeFirstAndWindowDoesNotBorrowEarlierSamples() {
        val d = drive("inj_duty_pct,coolant_c,atf_c,battery_v") {
            "${if (it in 39..40) 96 else 30},${if (it == 5) 112 else 85},114,12.2"
        }
        val r = reviewLog(d, d.t.indices)
        assertNull(r.block)
        assertEquals(setOf(CheckTopic.INJECTORS, CheckTopic.ATF, CheckTopic.CHARGE),
            r.events.filter { it.sustained }.map { it.topic }.toSet())
        assertEquals(CheckTopic.HEAT, r.events.last().topic)
        assertFalse(r.events.last().sustained)
        assertTrue(CheckTopic.TRIMS in r.missing)
        assertEquals(9, (r.missing + r.events.map { it.topic } + r.clear).toSet().size)
        val cut = reviewLog(d, 40..100)
        val inj = cut.events.single { it.topic == CheckTopic.INJECTORS }
        assertFalse(inj.sustained)
        assertEquals(40, inj.row)
        assertTrue(CheckTopic.HEAT in cut.clear)
        assertTrue(CheckTopic.CHARGE in cut.missing)
        assertTrue(cut.events.all { it.row in 40..100 })
        assertEquals(ReviewBlock.SHORT, reviewLog(d, 41..100).block)
    }

    @Test fun fuelTrimNeedsActualSpeedThrottleAndWarmEngineAndComparesFlowBands() {
        val cols = "coolant_c,speed_kmh,throttle_pct,maf_gs,af_corr_pct,af_learn_pct"
        val d = drive(cols) { if (it <= 60) "85,0,4,6,10,10" else "85,40,30,30,1,1" }
        val r = reviewLog(d, d.t.indices)
        assertTrue(r.events.any { it.topic == CheckTopic.TRIMS && it.sustained })
        assertTrue(r.events.any { it.topic == CheckTopic.FLOW && it.sustained })
        for (cells in listOf("85,,4,6,10,10", "85,0,,6,10,10", "40,0,4,6,10,10", "85,0,4,6,,10")) {
            val other = drive(cols) { cells }
            assertTrue(CheckTopic.TRIMS in reviewLog(other, other.t.indices).missing)
        }
    }

    @Test fun boostAndKnockUseMeasuredChannelsAndOnlyTheRecordedGearbox() {
        val d = drive("coolant_c,throttle_pct,boost_bar,afr,fbkc_deg,flkc_deg,iam,atf_c", preface = "# Gearbox: mt\n") {
            if (it in 45..50) "85,95,0.8,13.5,-4,-3,0.7,121" else "85,95,0.8,11,0,0,1,121"
        }
        val r = reviewLog(d, d.t.indices)
        val titles = r.events.filter { it.sustained }.map { it.rule }.toSet()
        assertTrue(titles.containsAll(listOf(LogRule.LEAN, LogRule.FBKC, LogRule.FLKC, LogRule.IAM)))
        assertTrue(CheckTopic.ATF in r.missing)
        val bad = drive("coolant_c,throttle_pct,map_kpa,target_boost_kpa,afr,kca_deg") { "85,95,180,80,13.5,-5" }
        val missing = reviewLog(bad, bad.t.indices).missing
        assertTrue(CheckTopic.BOOST in missing && CheckTopic.KNOCK in missing)
    }

    @Test fun misfireCounterIsPerCylinderAndRepeatedFramesAreNotNewMisfires() {
        val d = drive("coolant_c,P69 Roughness Monitor Cylinder #3 misfire count,misfire_c1") {
            "85,${if (it < 45) 0 else if (it < 50) 1 else 2},7"
        }
        val event = reviewLog(d, d.t.indices).events.single()
        assertEquals(CheckTopic.MISFIRE, event.topic)
        assertEquals(3, event.cylinder)
        assertEquals(50, event.row)
        assertTrue(event.sustained)
    }

    @Test fun interruptionsDoNotJoinAbnormalReadingsOrInflateEligibility() {
        val d = drive("inj_duty_pct,atf_c") {
            "${if (it == 3 || it == 5) "98" else ""},${if (it == 50) "" else "112"}"
        }
        assertTrue(reviewLog(d, d.t.indices).events.none { it.sustained })
        val gaps = read("Time,rpm,inj_duty_pct,epoch_ms\n" +
            (0..65).joinToString("\n") { "${it * 6000},2200,97,1" })
        assertEquals(ReviewBlock.SHORT, reviewLog(gaps, gaps.t.indices).block)
        val hot = read("Time,rpm,inj_duty_pct,epoch_ms\n" +
            (0..65).joinToString("\n") { "${it * 1000 + if (it > 30) 60000 else 0},2200,${if (it in 30..31) 96 else 20},1" })
        assertFalse(reviewLog(hot, hot.t.indices).events.single().sustained)
    }

    @Test fun slowWarmupRequiresColdStartAndTwentyMinutesWithMeasuredSpeed() {
        val data = drive("speed_kmh,coolant_c", 1200) { "50,${if (it == 0) 25 else 52}" }
        assertEquals(LogRule.COLD, reviewLog(data, data.t.indices).events.single().rule)
        assertTrue(reviewLog(data, 1..1200).events.isEmpty())
    }

    @Test fun unmeasuredFuelIsBlankInNewLogsAndRealZeroSurvives() {
        val column = LogColumns.all.single { it.key == "fuel_lh" }
        fun cell(rate: Double?) = column.get(com.o2z.subidash.light.service.LogRow(
            com.o2z.subidash.light.ssm.EcuSnapshot(), null, rate, null, com.o2z.subidash.light.service.GuardState()))
        assertEquals("", cell(null))
        assertEquals("0.000", cell(0.0))
        assertEquals("1.234", cell(1.234))
    }

    private fun read(csv: String, first: Int? = null): LogData {
        val f = File.createTempFile("review", ".csv")
        return try {
            f.writeText(csv)
            readLog(f, reportFromRow = first)
        } finally {
            f.delete()
        }
    }

    private fun native(vararg lines: String) = read(
        LogColumns.header(listOf("rpm", "speed_kmh", "fuel_lh")) + "\n" +
            lines.joinToString("\n") { it + ",1763200000000" }
    )

    @Test fun shortLogUsesRecordedRatesAndReportsWhyChecksAreUnavailable() {
        val d = native("0,800,0,0", "1000,1200,36,3.6", "3000,1500,72,7.2")
        val review = reviewLog(d, d.t.indices)
        val s = review.summary!!
        assertEquals(3.0, s.elapsed, 0.0)
        assertEquals(3.0, s.recorded, 0.0)
        assertEquals(0.035, s.km!!, 1e-7)
        assertEquals(0.0035, s.litres!!, 1e-7)
        assertEquals(10.0, s.per100!!, 1e-6)
        assertEquals(ReviewBlock.SHORT, review.block)
    }

    @Test fun onlyOverlappingIntervalsCountForConsumption() {
        val d = native("0,800,36,", "1000,900,36,3.6", "2000,900,36,3.6",
            "3000,900,,7.2", "4000,900,72,7.2", "5000,900,72,")
        val s = reviewLog(d, d.t.indices).summary!!
        assertEquals(3.0, s.speedSeconds, 0.0)
        assertEquals(3.0, s.fuelSeconds, 0.0)
        assertEquals(1.0, s.pairedSeconds, 0.0)
        assertEquals(0.04, s.km!!, 1e-7)
        assertEquals(0.0045, s.litres!!, 1e-7)
        assertEquals(10.0, s.per100!!, 1e-6)
        assertNull(reviewLog(d, 2..5).summary!!.per100)
    }

    @Test fun reportAndSummaryShareBothEdgesAndIgnorePauses() {
        val d = read("""# ROM ID: -
            |Time,rpm,speed_kmh,fuel_lh,epoch_ms
            |0,1000,180,9,0
            |1000,1000,180,9,1
            |2000,1000,180,9,2
            |2000,1000,36,3.6,3
            |7000,1000,36,3.6,4
            |67000,1000,72,7.2,5
            |68000,1000,72,7.2,6
            |68000,1000,180,9,7
            |69000,1000,180,9,8
        """.trimMargin(), 1)
        val range = logWindow(d.t, 1.0, 67.0)
        assertEquals(1..6, range)
        assertNotNull(d.csvWindow(range))
        val s = reviewLog(d, range).summary!!
        assertEquals(66.0, s.elapsed, 0.0)
        assertEquals(6.0, s.recorded, 0.0)
        assertEquals(0.07, s.km!!, 1e-7)
        assertEquals(0.007, s.litres!!, 1e-7)
        assertEquals(ReviewBlock.EMPTY, reviewLog(d, logWindow(d.t, 10.0, 15.0)).block)
        assertNull(reviewLog(d, 3..3).summary!!.km)
    }

    @Test fun missingAndNonFiniteAreDifferentFromMeasuredZero() {
        val stopped = native("0,,0,0", "1000,,0,0")
        val r = reviewLog(stopped, stopped.t.indices)
        assertEquals(ReviewBlock.RPM, r.block)
        assertEquals(0.0, r.summary!!.km!!, 0.0)
        assertEquals(0.0, r.summary!!.litres!!, 0.0)
        assertNull(r.summary!!.per100)
        val missing = native("0,900,NaN,Infinity", "1000,900,50,5", "2000,900,-1,-1")
        val s = reviewLog(missing, missing.t.indices).summary!!
        assertNull(s.km)
        assertNull(s.litres)
        assertNull(s.per100)
        val bad = native("3000,800,0,1", "2000,900,0,1")
        assertEquals(ReviewBlock.CLOCK, reviewLog(bad, bad.t.indices).block)
        assertNull(reviewLog(bad, bad.t.indices).summary)
    }

    @Test fun legacyClockAndDistanceSettingsCannotChangeStoredKilometres() {
        val old = DistanceUnits.miles
        try {
            DistanceUnits.miles = true
            val d = read("time,rpm,speed_kmh,fuel_lh,t_ms\n123,900,36,0,1000\n123,900,36,0,2000")
            DistanceUnits.miles = false
            val s = reviewLog(d, d.t.indices).summary!!
            assertEquals(0.01, s.km!!, 1e-7)
            assertEquals(0.0, s.per100!!, 0.0)
        } finally {
            DistanceUnits.miles = old
        }
    }
}
