package com.o2z.subidash.light.ui

import com.o2z.subidash.light.data.MixtureDisplay
import com.o2z.subidash.light.data.MixtureUnit
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.TelemetrySource

internal enum class MixtureChannel(val role: String, val original: MixtureUnit) {
    FRONT("Измеренная смесь", MixtureUnit.LAMBDA),
    TARGET_LAMBDA("Целевая смесь", MixtureUnit.LAMBDA),
    TARGET_AFR("Целевая смесь", MixtureUnit.AFR);

    fun text(value: Double?, unit: MixtureUnit): String =
        value?.takeIf { it.isFinite() }?.let { unit.format.format(unit.from(it, original)) } ?: "—"
}

/** Only known rows of the bundled v370 catalogue. Never infer a channel from a translated name. */
internal fun mixtureChannel(p: RrParam, scope: SensorDefinition?, petrol: Boolean): MixtureChannel? {
    if (!petrol || p.externalSource != null || p.target != 1 || p.bit != -1) return null
    if (scope == SensorDefinition.GENERAL && p.kind == RrParam.Kind.STD && p.id == "P58" &&
        p.addr == EcuParams.AF_SENSOR && p.size == 1 && p.units.equals("lambda", true) &&
        p.expr?.isDivisionBy(128.0) == true) return MixtureChannel.FRONT
    if (scope != SensorDefinition.EXACT || p.kind != RrParam.Kind.EXT || p.addr < 0 ||
        "lambda" !in p.conversions || "estimated afr" !in p.conversions) return null
    return when (p.id) {
        "E123", "E124", "E85", "E74" -> MixtureChannel.TARGET_LAMBDA.takeIf { p.units == "lambda" }
        "E115", "E84" -> MixtureChannel.TARGET_AFR.takeIf { p.units == "estimated AFR" }
        else -> null
    }
}

internal val SensorRow.mixture get() = mixtureChannel(param, definition, MixtureDisplay.petrol)
internal val SensorRow.displayUnit get() = if (mixture != null) MixtureDisplay.selected.symbol else param.shownUnit
internal fun SensorRow.displayText(value: Double?) =
    mixture?.text(value, MixtureDisplay.selected) ?: param.shownText(value)

/** Slots saved by ID cannot distinguish two definitions with the same ID. */
internal fun cardMixture(p: RrParam): MixtureChannel? {
    if (!MixtureDisplay.petrol || p.id !in mixtureIds) return null
    val entry = Repo.rrCatalog.value.singleOrNull { it?.definition?.id == p.id } ?: return null
    if (entry.definition != p || entry.provenance.source != TelemetrySource.ROMRAIDER_V370) return null
    return mixtureChannel(p, if (p.kind == RrParam.Kind.EXT) SensorDefinition.EXACT else SensorDefinition.GENERAL, true)
}

private val mixtureIds = setOf("P58", "E123", "E124", "E85", "E74", "E115", "E84")
