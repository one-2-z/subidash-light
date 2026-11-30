package com.o2z.subidash.light.service

import android.content.Context
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.SsmTrace

/**
 * The exchange log as it is saved to a file: what the car and the adapter are, then the log itself, with what is
 * private (VIN, the car's name, the Bluetooth and Wi-Fi addresses, places, track names) cut out (see [LogScrub]).
 */
object LogReport {
    fun header(carTitle: String, gearbox: String, adapter: String, bus: String, found: String, msg: String, rom: String?) =
        "Машина: «$carTitle», коробка $gearbox; адаптер $adapter, шина $bus; найден: ${found.ifEmpty { "—" }}; связь: $msg; ROM ${rom ?: "—"}"

    /** Values the app knows are private, to cut out of a log wherever they stand. */
    fun knownFrom(vin: String, carTitle: String, carSub: String, btName: String, btAddress: String, wifiHost: String): Set<String> =
        setOf(vin, carTitle, carSub, btName, btAddress, wifiHost.substringBefore(':')).filter { it.isNotBlank() }.toSet()

    private fun known(): Set<String> {
        val s = Repo.settings
        return knownFrom(Repo.vin.value, s.carTitle, s.carSub, s.btName, s.btAddress, s.wifiHost)
    }

    /** The text of the file. Seconds on a slow unit for a full log: not on the main thread. */
    fun text(ctx: Context): String {
        val s = Repo.settings
        val head = header(s.carTitle, s.gearbox, s.adapter, s.bus, Repo.adapterFound.value, Repo.linkMessage.value, Repo.ecuInit.value?.romId)
        val known = known()
        return LogScrub.scrub("${SsmTrace.sysLine(ctx)}\n$head\n\n", known) + LogScrub.scrub(SsmTrace.lines(), known)
    }
}
