package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.DtcHistory
import com.o2z.subidash.light.data.TimedRole
import com.o2z.subidash.light.ssm.EcuSnapshot
import java.security.MessageDigest
import kotlin.math.abs

data class OilComparison(val rpmFrom: Int, val bar: Float, val usual: Float?, val below: Boolean)

/** The EJ minimum already used by the independent safety warning. */
internal fun oilMinimumBar(rpm: Int) = 0.98f + (rpm - 800).coerceIn(0, 4200) / 4200f * (2.94f - 0.98f)

/** Persist only a confirmed reference, never the candidate windows or the vehicle's identifiers. */
internal class OilHistory(
    private val load: (String) -> Float?,
    private val save: (String, Float) -> Unit,
) {
    data class Profile(val vin: String, val rom: String, val engine: String, val pressure: Any, val temperature: Any) {
        fun key(): String? {
            if (rom.isBlank() || !engine.startsWith("EJ") || engine.length < 4) return null
            val car = DtcHistory.carKey(vin) ?: return null
            val description = "$car|$rom|$engine|$pressure|$temperature"
            return MessageDigest.getInstance("SHA-256").digest(description.toByteArray()).joinToString("") { "%02x".format(it) }
        }
    }

    private var profile: Profile? = null
    private var key: String? = null
    private val references = mutableMapOf<Int, Float?>()
    private val batches = mutableMapOf<Int, MutableList<Float>>()
    private var firstRpm = 0
    private var firstPressure = 0f
    private var responsive = false
    private var last = 0L
    private var engineAt = 0L
    private var start = 0L
    private var bucket = -1
    private var rpmAtStart = 0
    private var lowSince = 0L
    private val window = mutableListOf<Float>()

    fun reset() {
        firstRpm = 0
        responsive = false
        last = 0
        engineAt = 0
        batches.clear()
        breakWindow()
    }

    private fun breakWindow() {
        window.clear()
        lowSince = 0L
        bucket = -1
    }

    fun observe(
        car: Profile?, engine: EcuSnapshot, pressure: TimedRole?, temperature: TimedRole?, now: Long,
    ): OilComparison? {
        if (profile != car) {
            reset()
            references.clear()
            profile = car
            key = car?.key()
        }
        val id = key ?: return null
        val rpm = engine.rpm
        if (last > 0 && now - last > 2500 || rpm != null && rpm <= 400) reset()
        if (car == null || pressure == null || temperature == null || pressure.source != car.pressure ||
            temperature.source != car.temperature || !pressure.paired(engine.sampleElapsedMs, now) ||
            !temperature.paired(engine.sampleElapsedMs, now) || rpm == null || rpm !in 600..5499 ||
            temperature.value !in 80f..105f || pressure.value !in 0.4f..10f) {
            breakWindow()
            return null
        }
        val p = pressure.value
        val at = pressure.at
        if (last >= at || engineAt >= engine.sampleElapsedMs) return null
        if (at - last > 1000L) breakWindow()
        last = at
        engineAt = engine.sampleElapsedMs

        // Require pressure to have risen with speed (or fallen with it) on this drive.
        if (firstRpm == 0 && p >= oilMinimumBar(rpm)) {
            firstRpm = rpm
            firstPressure = p
        }
        if (firstRpm != 0 && abs(rpm - firstRpm) >= 500 && abs(p - firstPressure) >= 0.35f &&
            (rpm - firstRpm) * (p - firstPressure) > 0) responsive = true
        if (!responsive) return null

        val from = rpm / 500 * 500
        val band = from + temperature.value.toInt() / 10
        if (bucket != band || abs(rpm - rpmAtStart) > 150) {
            breakWindow()
            bucket = band
            rpmAtStart = rpm
        }
        val field = "$id.$band"
        if (!references.containsKey(band)) references[band] = load(field)?.takeIf { it in 0.98f..10f }
        val usual = references[band]
        // Subtracting the readings first rounds a 4.0 -> 3.2 bar drop below 20%.
        val low = usual != null && p <= usual - maxOf(0.4f, usual * 0.20f)
        if (!low) lowSince = 0L else if (lowSince == 0L) lowSince = at
        // Freeze the reference once established. A deteriorating pump must never lower its own baseline.
        if (usual == null) learn(field, band, rpm, p, at)
        return OilComparison(from, p, references[band], low && at - lowSince >= 5000L)
    }

    private fun learn(field: String, band: Int, rpm: Int, p: Float, at: Long) {
        if (p < oilMinimumBar(rpm) || rpm in 3300..3700 && p < 5f) {
            window.clear()
            return
        }
        val blocks = batches.getOrPut(band) { mutableListOf() }
        if (window.isNotEmpty() && abs(p - window.first()) > 0.15f) window.clear()
        if (window.isEmpty()) start = at
        window.add(p)
        if (window.size < 10 || at - start < 5000L) return
        val median = window.sorted()[window.size / 2]
        val falling = window.first() - window.last() > 0.08f
        window.clear()
        if (falling || blocks.any { median < it - 0.08f }) return
        if (blocks.any { median > it + 0.15f }) blocks.clear()
        blocks.add(median)
        if (blocks.size < 3) return
        val reference = blocks.sorted()[1]
        references[band] = reference
        save(field, reference)
        batches.remove(band)
    }
}
