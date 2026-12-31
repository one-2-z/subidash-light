package com.o2z.subidash.light.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.o2z.subidash.light.ssm.EngineId

/** UI units only. A setting is not evidence of the sensor's calibration. */
internal enum class MixtureUnit(val symbol: String, val format: String) {
    AFR("AFR", "%.1f"), LAMBDA("λ", "%.2f");

    fun from(value: Double, source: MixtureUnit): Double = when {
        this == source -> value
        this == AFR -> value * 14.7
        else -> value / 14.7
    }

    private fun scale(afr: Float) = if (this == AFR) afr else afr / 14.7f
    val min get() = scale(10f)
    val max get() = scale(20f)
    fun range(afr: Pair<Float, Float>) = scale(afr.first) to scale(afr.second)
}

internal object MixtureDisplay {
    var preferLambda by mutableStateOf(false)
    private var petrolRom by mutableStateOf<String?>(null)
    private var alternate by mutableStateOf(false)

    fun identify(rom: String?, car: String?) {
        petrolRom = rom?.takeIf {
            val bytes = EngineId.fromRomId(it)
            val engine = car?.let { name -> EngineId.fromBase(name, it) } ?: bytes
            bytes?.diesel != true && engine != null && !engine.diesel &&
                engine.family in setOf("EJ20", "EJ22", "EJ25", "EZ30", "EZ36", "FA20", "FB")
        }
        alternate = false
    }

    fun sourceChanged(isAlternate: Boolean) {
        if (alternate != isAlternate) alternate = isAlternate
    }

    val selected get() = if (preferLambda) MixtureUnit.LAMBDA else MixtureUnit.AFR
    val petrol get() = petrolRom != null && petrolRom == Repo.ecuInit.value?.romId
    val front get() = if (petrol && !alternate) selected else MixtureUnit.AFR
}
