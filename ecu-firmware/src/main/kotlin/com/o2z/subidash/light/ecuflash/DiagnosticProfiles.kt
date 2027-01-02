package com.o2z.subidash.light.ecuflash

/** Diagnostic evidence only. Never convert a partial match into a [FirmwareProfile] or a flash permit. */
enum class DiagnosticCable(val label: String) {
    KKL("KKL"), OPENPORT_13("OpenPort 1.3"), OPENPORT_20("OpenPort 2.0")
}

enum class DiagnosticBus(val label: String) { K_LINE("K-Line"), CAN("CAN") }

/** Profiles described by CarPulse beta53. A transport can identify an ECU it cannot program. */
enum class DensoModel(val method: String, val chip: String, val size: Int, val bus: DiagnosticBus) {
    STI04("sti04", "SH7055", 512 * 1024, DiagnosticBus.K_LINE),
    STI05("sti05", "SH7058", 1024 * 1024, DiagnosticBus.K_LINE),
    CAN("subarucan", "SH7058", 1024 * 1024, DiagnosticBus.CAN);

    fun accepts(cable: DiagnosticCable, activeBus: DiagnosticBus) =
        bus == activeBus && (bus == DiagnosticBus.K_LINE || cable == DiagnosticCable.OPENPORT_20)

    companion object {
        fun from(method: String, chip: String): DensoModel? = entries.singleOrNull {
            it.method.equals(method, true) && it.chip.equals(chip, true)
        }
    }
}

data class EngineIdentity(
    val ecuId: String,
    val ssmId: String,
    val cable: DiagnosticCable,
    val bus: DiagnosticBus,
) {
    init {
        require(validEcuId(ecuId) && ssmId.matches(Regex("[0-9A-F]{6}")))
        require(bus == DiagnosticBus.K_LINE || cable == DiagnosticCable.OPENPORT_20)
    }
}

internal fun validEcuId(value: String) = value.matches(Regex("[0-9A-F]{10}")) &&
    value != "0000000000" && value != "FFFFFFFFFF"
