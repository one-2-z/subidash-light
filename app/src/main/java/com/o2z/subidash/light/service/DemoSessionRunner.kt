package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.GpsFix
import com.o2z.subidash.light.data.LinkState
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.Trip
import com.o2z.subidash.light.data.TripState
import com.o2z.subidash.light.data.instantPer100
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.TcuSnapshot
import kotlinx.coroutines.delay

/** Generates the synthetic drive view while demo mode is enabled; service-specific analysis stays behind callbacks. */
internal class DemoSessionRunner(
    private val serviceActive: () -> Boolean,
    private val resetGuard: () -> Unit,
    private val resetKnock: (Long) -> Unit,
    private val processKnock: (EcuSnapshot) -> Unit,
    private val addHistory: (EcuSnapshot) -> Unit,
    private val processExtras: (EcuSnapshot, Long) -> Unit,
    private val lockUp: (TcuSnapshot, Int?, Long) -> TcuSnapshot,
    private val restoreRules: () -> Unit,
) {
    suspend fun run() {
        // Nothing learned from the car carries into the demo, nothing from the demo into the car.
        resetGuard()
        Repo.checkEngine.value = null
        Repo.link.value = LinkState.CONNECTED
        Repo.linkMessage.value = "Демо-данные (без машины)"
        resetKnock(System.currentTimeMillis())
        val demoStart = System.currentTimeMillis()
        // An in-memory trip only (never saved), so the fuel screen has meaningful demo values.
        var demoTrip = Trip(startMs = demoStart, endMs = demoStart, distanceKm = 0.0, fuelL = 0.0)
        var lastDemo = demoStart
        try {
        while (serviceActive() && Repo.settings.demo) {
            val now = System.currentTimeMillis()
            val (generated, tcu) = Demo.ecu(now)
            val snap = generated.copy(sampleElapsedMs = android.os.SystemClock.elapsedRealtime())
            Repo.live.value = snap
            addHistory(snap)
            processKnock(snap)
            processExtras(snap, now)
            if (Repo.settings.gearbox != "mt") {
                Repo.tcu.value = lockUp(tcu, snap.rpm, now)
                Repo.tcuStatus.value = "АКПП: демо"
                Repo.tcuHistory.add(tcu)
            }
            val speed = snap.speedKmh ?: 0
            val bearing = if (speed > 3) Demo.bearing(now) else null
            val (lat, lon) = Demo.position(now, speed.toFloat(), bearing)
            Repo.gps.value = GpsFix(
                speedKmh = speed.toFloat(), altitudeM = 195.0, accuracyM = 5f, satellites = 9,
                timeMs = now, bearing = bearing, lat = lat, lon = lon,
                arrivedMs = android.os.SystemClock.elapsedRealtime(),
            )
            val litresPerHour = Demo.litersPerHour(snap)
            val tank = Repo.settings.tankL.takeIf { it > 0 } ?: 60.0
            val dtHours = (now - lastDemo) / 3_600_000.0
            lastDemo = now
            val km = speed * dtHours
            val litres = litresPerHour * dtHours
            demoTrip = demoTrip.copy(
                endMs = now,
                distanceKm = demoTrip.distanceKm + km,
                fuelL = demoTrip.fuelL + litres,
                cityKm = demoTrip.cityKm + if (speed in 3..59) km else 0.0,
                cityL = demoTrip.cityL + if (speed in 3..59) litres else 0.0,
                hwyKm = demoTrip.hwyKm + if (speed >= 60) km else 0.0,
                hwyL = demoTrip.hwyL + if (speed >= 60) litres else 0.0,
                idleS = demoTrip.idleS + if (speed < 3) dtHours * 3600 else 0.0,
                idleL = demoTrip.idleL + if (speed < 3) litres else 0.0,
                maxRpm = maxOf(demoTrip.maxRpm, snap.rpm ?: 0),
            )
            val left = tank * 0.62
            Repo.trip.value = Repo.trip.value.copy(
                trip = demoTrip,
                instLh = litresPerHour,
                instKnown = true,
                instSpeedKmh = snap.speedKmh?.toDouble(),
                instPer100 = instantPer100(litresPerHour, snap.speedKmh?.toDouble()),
                fuelLeftL = left,
                // As with the car: the trip's first minutes must not swing the range.
                rangeKm = left / FuelCalc.rangePer100(demoTrip, emptyList()) * 100,
            )
            delay(250)
        }
        } finally {
        // Demo off: none of its made-up numbers may stay on screen as if they were the car's.
        Repo.live.value = EcuSnapshot()
        Repo.tcu.value = null
        Repo.history.clear()
        Repo.tcuHistory.clear()
        Repo.gps.value = null
        Repo.trip.value = TripState(instKnown = false)
        Repo.guard.value = GuardState()
        resetGuard()
        restoreRules()
        Repo.link.value = LinkState.NO_CABLE
        }
    }
}
