package com.o2z.subidash.light.service

import android.content.Context
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.SsmTrace

/**
 * The exchange log as it is saved to a file: what the car and the adapter are, then the log itself, with what is
 * private (the car's and the adapter's names, the Wi-Fi address, places, track names) cut out (see [LogScrub]). The
 * VIN goes into the header: the owner tells a car by it.
 */
object LogReport {
    fun header(carTitle: String, gearbox: String, adapter: String, bus: String, found: String, msg: String, rom: String?) =
        "Машина: «$carTitle», коробка $gearbox; адаптер $adapter, шина $bus; найден: ${found.ifEmpty { "—" }}; связь: $msg; ROM ${rom ?: "—"}"

    /** The car's VIN for the end of a header: empty when the unit gave none. Its reading itself stays out of the log. */
    // shortcut: the header's VIN is scrubbed with the header, so a car or adapter name of 3+ letters that also sits inside the
    // VIN is cut out of it; append it after the scrub when that ever shows
    fun vinPart(): String = Repo.vin.value.takeIf { it.isNotBlank() }?.let { "; VIN $it" } ?: ""

    /** Values the app knows are private, to cut out of a log wherever they stand. Not the VIN and the adapter's address: the owner tells a car and a unit by them. */
    fun knownFrom(carTitle: String, carSub: String, btName: String, wifiHost: String): Set<String> =
        setOf(carTitle, carSub, btName, wifiHost.substringBefore(':')).filter { it.isNotBlank() }.toSet()

    private fun known(): Set<String> {
        val s = Repo.settings
        return knownFrom(s.carTitle, s.carSub, s.btName, s.wifiHost)
    }

    /** The text of the file. Seconds on a slow unit for a full log: not on the main thread. */
    fun text(ctx: Context): String {
        val s = Repo.settings
        val head = header(s.carTitle, s.gearbox, s.adapter, s.bus, Repo.adapterFound.value, Repo.linkMessage.value, Repo.ecuInit.value?.romId) + vinPart()
        val known = known()
        return LogScrub.scrub("${SsmTrace.sysLine(ctx)}\n$head\n\n", known) + LogScrub.scrub(SsmTrace.lines(), known)
    }
}
