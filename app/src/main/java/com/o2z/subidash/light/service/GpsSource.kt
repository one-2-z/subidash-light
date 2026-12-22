package com.o2z.subidash.light.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import com.o2z.subidash.light.data.GpsFix
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.SsmTrace

/** The position for [EcuService]: GPS with the network as a stand-in, satellites, and the status text in [Repo]. */
internal class GpsSource(private val context: Context) {
    @Volatile private var lastGpsFixMs = 0L
    @Volatile private var gpsSats = 0
    @Volatile private var gpsCn0: Float? = null
    @Volatile private var gpsStartedMs = 0L
    private var gpsShownMs = 0L

    /** The fixes come here, not on the main thread: there a busy screen held them up and the other way round. */
    private var gpsThread: android.os.HandlerThread? = null
    private val gpsLooper: Looper
        @Synchronized get() = (gpsThread ?: android.os.HandlerThread("gps").also { it.start(); gpsThread = it }).looper

    // for a log sent from a car whose map goes in steps: how the receiver takes its fixes, how they get here, what it is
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
            // the time the fix was taken, not when it got here: it gets here 50–300 ms late, unevenly, and the run timer
            // counts between fixes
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
            // the screens a couple of times a second (a 10 Hz receiver would redraw them ten times a second)
            if (now - gpsShownMs >= 450) { gpsShownMs = now; Repo.gps.value = fix }
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) { gpsCheck() }
        override fun onProviderDisabled(provider: String) { gpsCheck() }
    }

    /** Position from the network while GPS has nothing (indoors, just woken up): for the map only, no speed. */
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

    /** Satellites seen, the ones in the fix and their signal (dB-Hz), from either listener below. */
    private fun onSatellites(seen: Int, used: List<Float>) {
        gpsSats = used.size
        gpsCn0 = used.sortedDescending().take(4).takeIf { it.size == 4 }?.average()?.toFloat()
        Repo.gnssSats.value = gpsSats to seen
        if (System.currentTimeMillis() - lastGpsFixMs > 5000) {
            Repo.gpsStatus.value = "ищу спутники: видно $seen, в решении $gpsSats"
        }
    }

    // GnssStatus is Android 7.0+: the field is created only there, since on Android 6 the class itself is missing
    private val gnssCallback: Any? by lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) null else object : android.location.GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: android.location.GnssStatus) {
                val n = status.satelliteCount
                onSatellites(n, (0 until n).filter { status.usedInFix(it) }.map { status.getCn0DbHz(it) })
            }
        }
    }

    /** Android 6: the old GpsStatus listener, the same numbers (SNR in place of C/N0). */
    @Suppress("DEPRECATION")
    private val gpsStatusListener = android.location.GpsStatus.Listener { event ->
        if (event != android.location.GpsStatus.GPS_EVENT_SATELLITE_STATUS) return@Listener
        @SuppressLint("MissingPermission")
        val sats = runCatching { (context.getSystemService(Context.LOCATION_SERVICE) as LocationManager).getGpsStatus(null)?.satellites?.toList() }.getOrNull() ?: return@Listener
        onSatellites(sats.size, sats.filter { it.usedInFix() }.map { it.snr })
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private fun satellitesListen(lm: LocationManager, on: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val cb = gnssCallback as android.location.GnssStatus.Callback
            if (on) runCatching { lm.registerGnssStatusCallback(cb, android.os.Handler(gpsLooper)) }
            else runCatching { lm.unregisterGnssStatusCallback(cb) }
        } else {
            if (on) runCatching { lm.addGpsStatusListener(gpsStatusListener) } else runCatching { lm.removeGpsStatusListener(gpsStatusListener) }
        }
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
            // as often as the receiver gives (most 1 Hz, some 5–10 Hz): the run timer goes by GPS from 4 Hz on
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

    /** Why there is no position, for the GPS card and the mini-map. */
    private fun gpsCheck() {
        if (System.currentTimeMillis() - lastGpsFixMs < 5000) return
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        Repo.gpsStatus.value = when {
            context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED ->
                "нет разрешения на геолокацию: откройте приложение и разрешите"
            !lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> "геолокация выключена в настройках Android"
            // keep the satellite count from GnssStatus, but never a stale "no permission" / "switched off"
            else -> Repo.gpsStatus.value.takeIf { it.startsWith("ищу") } ?: "ищу спутники…"
        }
    }

    /**
     * Called every half minute: re-subscribes when GPS has been silent for a minute (after the head unit's sleep
     * the GPS module comes back, but the old subscription often stays dead) and refreshes the status text.
     */
    fun watchdog() {
        if (Repo.settings.demo) return
        val now = System.currentTimeMillis()
        if (now - lastGpsFixMs > 60_000 && now - gpsStartedMs > 60_000) {
            SsmTrace.log("gps silent for a minute, re-subscribing")
            start()
        } else gpsCheck()
    }
}
