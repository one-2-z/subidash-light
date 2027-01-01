package com.o2z.subidash.light.service

/** Stable preference ids. Classify by the rule id, independently of the translated message. */
internal enum class AlertGroup(val title: String) {
    ENGINE("Двигатель"),
    KNOCK("Детонация"),
    TRANSMISSION("Трансмиссия"),
    POWER("Аккумулятор и генератор"),
    SENSORS("Датчики"),
    OTHER("Прочее");

    val bannerKey get() = "$name.banner"
    val soundKey get() = "$name.sound"

    companion object {
        fun of(id: String): AlertGroup = when (id) {
            "iam", "iamBelow", "iamDrop", "iamFuel", "iamRelearn", "fbkc", "fbkcPull",
            "flkc", "flkcStep", "knockCyl", "atShiftKnock" -> KNOCK
            "atfCold", "atfElevated", "atfHot", "atfLamp", "atfSensor", "atfWarm", "lockSlip",
            "lockSlipF", "gearSlip", "limp", "tyres" -> TRANSMISSION
            "altCutout", "altHigh", "altLow", "battCrank", "battLow", "battRecover", "headUnitOn" -> POWER
            "afFrozen", "afRail", "atm", "avcsIdle", "boostFloat", "camSkew", "cold", "coldBoost",
            "egt", "fanRelay", "fans", "fuelCut", "fuelDp", "fuelPulse", "heatSoak", "hot", "hotSpeed",
            "icEff", "idleHigh", "idleHunt", "idleLean", "idleLow", "idleMaf", "idleMap", "injDuty",
            "lean", "leanBoost", "mafHigh", "mapLimit", "oilPress", "oilRevs", "overboost", "resetLoop",
            "rich", "spike", "spoolLate", "springBoost", "tempPlaus", "thermostat", "trimSwing", "turbo",
            "turboOk", "underboost", "underTarget", "warm102", "wgdcMax" -> ENGINE
            else -> if (id.startsWith("sensor:")) SENSORS else OTHER
        }
    }
}

internal data class AlertDelivery(val banner: Boolean, val sound: Boolean)

internal class AlertPolicy(
    private val disabled: Set<String>,
    private val beep: Boolean,
    private val demo: Boolean,
) {
    fun soundAllowed(group: AlertGroup) = beep && !demo && group.soundKey !in disabled

    /** A critical banner stays until dismissed or replaced by another critical alert. History is independent. */
    fun delivery(
        id: String, level: Alerts.Level, current: Alerts.Level?, banner: Boolean, speak: Boolean,
    ): AlertDelivery {
        val group = AlertGroup.of(id)
        val critical = level == Alerts.Level.DANGER
        val show = banner && (critical || (current != Alerts.Level.DANGER && group.bannerKey !in disabled))
        return AlertDelivery(show, speak && level != Alerts.Level.INFO && soundAllowed(group))
    }
}
