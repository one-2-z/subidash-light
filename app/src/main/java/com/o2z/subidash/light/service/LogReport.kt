package com.o2z.subidash.light.service

import android.content.Context
import com.o2z.subidash.light.data.CanConfig
import com.o2z.subidash.light.data.DeviceId
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.SsmTrace

/**
 * The support report shared/saved by the user: app/device context, current link and poll plan, then the bounded trace.
 * VIN and the configured Bluetooth adapter MAC are included in user-requested reports; automatic uploads stay redacted.
 */
object LogReport {
    private val macAddress = Regex("(?i)^[0-9a-f]{2}(?:[:-][0-9a-f]{2}){5}$")

    fun header(carTitle: String, gearbox: String, adapter: String, bus: String, found: String, msg: String, rom: String?) =
        "Машина: «$carTitle», коробка $gearbox; адаптер $adapter, шина $bus; найден: ${found.ifEmpty { "—" }}; связь: $msg; ROM ${rom ?: "—"}"

    /** The car's VIN for a report; empty when the unit gave none. */
    fun vinPart(): String = Repo.vin.value.takeIf { it.isNotBlank() }?.let { "; VIN $it" } ?: ""

    /** Values known to this install; vehicle and configured adapter identifiers are retained in user-requested reports. */
    fun knownFrom(
        carTitle: String,
        carSub: String,
        btName: String,
        wifiHost: String,
        btAddress: String = "",
        canBtName: String = "",
        canBtAddress: String = "",
        canTcpHost: String = "",
        vin: String = "",
        includeIdentifiers: Boolean = true,
    ): Set<String> {
        val values = mutableListOf(
            carTitle, carSub, wifiHost, wifiHost.substringBefore(':'), wifiHost.substringBeforeLast(':').removeSurrounding("[", "]"),
            canTcpHost, canTcpHost.substringBefore(':'), canTcpHost.substringBeforeLast(':').removeSurrounding("[", "]"),
        )
        if (!includeIdentifiers || !macAddress.matches(btName)) values += btName
        if (!includeIdentifiers || !macAddress.matches(canBtName)) values += canBtName
        if (!includeIdentifiers) {
            values += listOf(btAddress, canBtAddress, vin)
            if (vin.isNotBlank()) values += vin.toByteArray(Charsets.US_ASCII).joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
        }
        return values.filter { it.isNotBlank() }.toSet()
    }

    fun known(includeIdentifiers: Boolean = true): Set<String> {
        val s = Repo.settings
        return knownFrom(
            carTitle = s.carTitle,
            carSub = s.carSub,
            btName = s.btName,
            wifiHost = s.wifiHost,
            btAddress = s.btAddress,
            canBtName = CanConfig.btName,
            canBtAddress = CanConfig.btAddress,
            canTcpHost = CanConfig.tcpHost,
            vin = Repo.vin.value,
            includeIdentifiers = includeIdentifiers,
        )
    }

    /** Only configured adapter MACs are retained, never arbitrary BLE sensor addresses in the trace. */
    fun allowedMacs(includeIdentifiers: Boolean = true): Set<String> = if (!includeIdentifiers) emptySet() else
        setOf(Repo.settings.btAddress, CanConfig.btAddress).filter { it.isNotBlank() }.toSet()

    private fun ids(values: Collection<String>): String {
        val sorted = values.distinct().sorted()
        val shown = sorted.take(80).joinToString(",")
        return if (sorted.size > 80) "$shown,…+${sorted.size - 80}" else shown.ifEmpty { "—" }
    }

    /** Small snapshot of the live poll configuration; no extra ECU request is made to build a report. */
    fun pollPart(): String {
        val watched = Repo.settings.watchIds
        val internal = Repo.internalWatch.value
        val rr = Repo.rrPolled.value.map { it.id }
        return "Опрос: link=${Repo.link.value}; fast=${Repo.settings.fastPollFor(Repo.ecuInit.value?.romId ?: Repo.settings.lastRomId)}; readLimit=${EcuLink.client?.ecuReadLimit ?: 0}; " +
            "addresses=${Repo.pollAddresses.value}/${EcuParams.pollAddresses.size}; watch=${ids(watched)}; " +
            "internal=${ids(internal)}; RR-polled=${ids(rr)}; RR-available=${Repo.rrAvailable.value.size}"
    }

    fun headerNow(includeIdentifiers: Boolean = true): String {
        val s = Repo.settings
        return header(s.carTitle, s.gearbox, s.adapter, s.bus, Repo.adapterFound.value, Repo.linkMessage.value, Repo.ecuInit.value?.romId) +
            "\n" + pollPart() + if (includeIdentifiers) vinPart() else ""
    }

    /** The text of the file. Seconds on a slow unit for a full log: not on the main thread. */
    fun text(ctx: Context, includeIdentifiers: Boolean = true): String {
        // The device's pairing/upload key must be scrubbed from old trace lines as well as current report fields.
        val known = known(includeIdentifiers) + DeviceId.key(ctx)
        val redactIdentifiers = !includeIdentifiers
        val macAllowlist = allowedMacs(includeIdentifiers)
        return LogScrub.scrub("${SsmTrace.sysLine(ctx)}\n${headerNow(includeIdentifiers)}\n\n", known,
            allowedMacs = macAllowlist, redactVin = redactIdentifiers) +
            LogScrub.scrub(SsmTrace.lines(), known, allowedMacs = macAllowlist, redactVin = redactIdentifiers)
    }
}
