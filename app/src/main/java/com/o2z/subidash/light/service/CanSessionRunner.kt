package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.CanChannels
import com.o2z.subidash.light.data.CanEcu
import com.o2z.subidash.light.data.HomeLayout
import com.o2z.subidash.light.data.RrValueAge
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.LinkState
import com.o2z.subidash.light.ssm.CanBus
import com.o2z.subidash.light.ssm.CanMonitor
import com.o2z.subidash.light.ssm.CanSource
import com.o2z.subidash.light.ssm.CanTx
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.LinkDash
import com.o2z.subidash.light.ssm.SsmTrace

/** Runs an already-open CAN source through Link decoding. The caller owns the source's parent connection. */
internal class CanSessionRunner(
    private val serviceActive: () -> Boolean,
    private val demoActive: () -> Boolean,
    private val ecuLeasePermitted: () -> Boolean,
    private val selectCar: (String) -> Unit,
    private val clearWatches: () -> Unit,
    private val onSilentBus: (Long) -> Unit,
    private val onSnapshot: (EcuSnapshot, Long) -> Unit,
) {
    suspend fun run(bus: CanSource, kbit: Int, on: () -> Boolean) {
        val link = LinkDash
        link.reset()
        CanMonitor.clear()
        CanChannels.clearValues()
        CanEcu.reset()
        Repo.vin.value = ""
        CanEcu.active = true
        // Switching to the Link car (or back to the stock ECU) starts its scales and history afresh, as another ROM does.
        runCatching { selectCar("LINK") }
        Repo.settings.carTurbo = HomeLayout.carHasTurbo(false, false, true, Repo.settings.linkTurbo)
        // The untouched factory screen: the cards a Link fills, not the stock ECU's it leaves empty.
        if (Repo.settings.homeTiles.isEmpty()) Repo.settings.homeTiles = HomeLayout.linkDefault()
        clearWatches()
        Repo.obdMode.value = false
        Repo.ecuInit.value = null
        Repo.ecuInitRaw.value = null
        Repo.tcuStatus.value = "АКПП: нет (спортивный ЭБУ по CAN)"
        Repo.link.value = LinkState.CONNECTING
        val name = bus.title
        Repo.linkMessage.value = "$name: шина $kbit кбит открыта, жду кадры"
        // The one adapter the transmit gate may write to while this session runs.
        CanTx.attach(bus)
        var lastFrame = System.currentTimeMillis()
        var lastSample = 0L
        var linkLogged = false
        var limitsLogged = emptyList<String>()
        try {
            while (serviceActive() && !demoActive() && on() && ecuLeasePermitted()) {
                val frames = bus.read(100)
                val now = System.currentTimeMillis()
                for (frame in frames) CanBus.dispatch(frame, now, link = true)
                if (frames.isNotEmpty()) lastFrame = now
                if (now - lastSample < 200) continue
                lastSample = now
                // A sports ECU says how many by itself, in its stream: no request.
                CanEcu.values()["${CanEcu.PREFIX}FAULTS"]?.toInt()?.let { n ->
                    if (Repo.checkEngine.value?.engine != n) Repo.checkEngine.value = CheckEngine(engine = n)
                }
                if (now - lastFrame > 3000) {
                    Repo.link.value = LinkState.NO_ECU
                    Repo.linkMessage.value = "$name на связи, но шина молчит. Зажигание включено? Скорость $kbit кбит та же, что в настройках CAN у ЭБУ?" +
                        if (bus.errors > 0) " Адаптер отвечает ошибкой (${bus.errors})" else ""
                    onSilentBus(now)
                    continue
                }
                val id = link.id
                if (id != null && !linkLogged) {
                    linkLogged = true
                    SsmTrace.log("Link ${link.format?.title} on CAN id %03X (%d)".format(id, id))
                }
                link.limits(now).takeIf { it != limitsLogged }?.let { limitsLogged = it; if (it.isNotEmpty()) SsmTrace.log("Link limits: ${it.joinToString()}") }
                Repo.link.value = LinkState.CONNECTED
                Repo.linkMessage.value = if (id != null) "Link (${link.format?.title}, ID %d) · %s %d кбит".format(id, name, kbit)
                    else "$name: на шине ${CanMonitor.idsSeen(now)} ID, поток Link (Dash2Pro или Generic Dash) не найден. Что идёт по CAN: Настройки, Машина и адаптер"
                Repo.rrAvailable.value = CanEcu.params()
                Repo.rrPolled.value = Repo.rrAvailable.value
                Repo.rrValues.value = CanEcu.values(now)
                Repo.pollAddresses.value = Repo.rrAvailable.value.size
                val snap = if (link.fresh(now)) link.snapshot(now) else EcuSnapshot(timeMs = now)
                onSnapshot(snap, now)
            }
        } finally {
            CanTx.detach(bus)
            CanEcu.active = false
            bus.close()
            Repo.rrAvailable.value = emptyList()
            Repo.rrPolled.value = emptyList()
            Repo.rrValues.value = emptyMap()
            RrValueAge.clear()
            Repo.rrProvenance.value = emptyMap()
            Repo.rrTrustConflicts.value = emptySet()
            Repo.link.value = LinkState.NO_CABLE
        }
    }
}
