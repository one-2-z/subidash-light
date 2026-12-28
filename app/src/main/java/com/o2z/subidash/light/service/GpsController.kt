package com.o2z.subidash.light.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import com.o2z.subidash.light.data.GpsFix
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.SsmTrace

/** Owns location subscriptions and GPS-derived state for the foreground ECU service. */
internal class GpsController(private val context: Context) {
    @Volatile private var lastGpsFixMs = 0L
    @Volatile private var gpsSats = 0
    @Volatile private var gpsCn0: Float? = null
    @Volatile private var gpsStartedMs = 0L
    private var gpsShownMs = 0L

    /** Fix callbacks stay off the main thread: a busy screen must not hold them up. */
    private var gpsThread: HandlerThread? = null
    private val gpsLooper: Looper
        @Synchronized get() = (gpsThread ?: HandlerThread("gps").also { it.start(); gpsThread = it }).looper

    // Keep the two timing traces: they distinguish receiver cadence from callback delivery latency.
    private val gpsTaken = GapLog("gps taken", 1500) { SsmTrace.gap(it) }
    private val gpsArrived = GapLog("gps arrived", 1500) { SsmTrace.gap(it) }
    private var gpsSourceLogged = ""

    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            val now = System.currentTimeMillis()
            lastGpsFixMs = now
            Repo.gpsStatus.value = ""
            gpsTaken.tick(l.elapsedRealtimeNanos / 1_000_000)
            gpsArrived.tick(android.os.SystemClock.elapsedRealtime())
            // Use the time the fix was taken, not when it arrived: callbacks are delayed and uneven.
            val age = (android.os.SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000
            val source = "${l.provider}, speed ${l.hasSpeed()}, bearing ${l.hasBearing()}, late ${age > 1000}"
            if (source != gpsSourceLogged) {
                gpsSourceLogged = source
                SsmTrace.gap("gps fix from $source" + if (age > 1000) ", age ${age.coerceIn(0L, 3000L)} ms" else "")
            }
            val fix = GpsFix(
                speedKmh = if (l.hasSpeed()) l.speed * 3.6f else 0f,
                altitudeM = l.altitude,
                accuracyM = if (l.hasAccuracy()) l.accuracy else 99f,
                satellites = (l.extras?.getInt("satellites") ?: 0).takeIf { it > 0 } ?: gpsSats,
                timeMs = now - age.coerceIn(0L, 3000L),
                bearing = if (l.hasBearing()) l.bearing else null,
                lat = l.latitude, lon = l.longitude, cn0 = gpsCn0, speedKnown = l.hasSpeed(),
                arrivedMs = android.os.SystemClock.elapsedRealtime(),
            )
            // Limit screen updates to a little over twice a second, even with a 10 Hz receiver.
            if (now - gpsShownMs >= 450) { gpsShownMs = now; Repo.gps.value = fix }
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) { gpsCheck() }
        override fun onProviderDisabled(provider: String) { gpsCheck() }
    }

    /** Network location is a map fallback only; it must never invent speed. */
    private val netListener = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            if (System.currentTimeMillis() - lastGpsFixMs < 30_000) return
            Repo.gps.value = GpsFix.fromNetwork(
                l.latitude, l.longitude, l.altitude, l.accuracy, l.hasAccuracy(), gpsSats,
                System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime(),
            )
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    private fun onSatellites(seen: Int, used: List<Float>) {
        gpsSats = used.size
        gpsCn0 = used.sortedDescending().take(4).takeIf { it.size == 4 }?.average()?.toFloat()
        Repo.gnssSats.value = gpsSats to seen
        if (System.currentTimeMillis() - lastGpsFixMs > 5000) {
            Repo.gpsStatus.value = "ищу спутники: видно $seen, в решении $gpsSats"
        }
    }

    private val gnssCallback by lazy {
        object : android.location.GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: android.location.GnssStatus) {
                val n = status.satelliteCount
                onSatellites(n, (0 until n).filter { status.usedInFix(it) }.map { status.getCn0DbHz(it) })
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun satellitesListen(lm: LocationManager, on: Boolean) {
        if (on) runCatching { lm.registerGnssStatusCallback(gnssCallback, Handler(gpsLooper)) }
        else runCatching { lm.unregisterGnssStatusCallback(gnssCallback) }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Repo.gpsStatus.value = "нет разрешения на геолокацию: откройте приложение и разрешите"
            return
        }
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        runCatching { lm.removeUpdates(gpsListener) }
        runCatching { lm.removeUpdates(netListener) }
        satellitesListen(lm, false)
        runCatching {
            // As often as the receiver gives (most 1 Hz, some 5–10 Hz): the run timer uses GPS from 4 Hz on.
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 100L, 0f, gpsListener, gpsLooper)
        }.onFailure { SsmTrace.log("gps: $it") }
        satellitesListen(lm, true)
        if (lm.allProviders.contains(LocationManager.NETWORK_PROVIDER)) runCatching {
            lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 10_000L, 0f, netListener, gpsLooper)
        }
        gpsStartedMs = System.currentTimeMillis()
        gpsCheck()
        SsmTrace.log("gps started, providers ${lm.allProviders}, enabled ${lm.getProviders(true)}")
    }

    @Synchronized
    fun stop() {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        runCatching { lm.removeUpdates(gpsListener) }
        runCatching { lm.removeUpdates(netListener) }
        satellitesListen(lm, false)
        gpsThread?.quitSafely()
        gpsThread = null
    }

    private fun gpsCheck() {
        if (System.currentTimeMillis() - lastGpsFixMs < 5000) return
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        Repo.gpsStatus.value = when {
            context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED ->
                "нет разрешения на геолокацию: откройте приложение и разрешите"
            !lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> "геолокация выключена в настройках Android"
            else -> Repo.gpsStatus.value.takeIf { it.startsWith("ищу") } ?: "ищу спутники…"
        }
    }

    /** Re-subscribe after a silent GPS module returns from head-unit sleep. */
    fun watchdog(restart: () -> Unit) {
        if (Repo.settings.demo) return
        val now = System.currentTimeMillis()
        if (now - lastGpsFixMs > 60_000 && now - gpsStartedMs > 60_000) {
            SsmTrace.log("gps silent for a minute, re-subscribing")
            restart()
        } else gpsCheck()
    }
}

/** A location subscription is allowed only with permission and, on Android 10+, a promoted location FGS. */
internal object GpsStartGate {
    fun allowsStart(hasFineLocation: Boolean, locationPromotionRequired: Boolean, promotionSucceeded: Boolean): Boolean =
        hasFineLocation && (!locationPromotionRequired || promotionSucceeded)
}
