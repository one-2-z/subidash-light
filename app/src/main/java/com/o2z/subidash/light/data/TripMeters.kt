package com.o2z.subidash.light.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow

internal data class TripMeter(val km: Double = 0.0, val litres: Double = 0.0, val seconds: Double = 0.0) {
    val per100 get() = if (km > 0.5) litres * 100 / km else null
    operator fun plus(d: TripMeter) = TripMeter(km + d.km, litres + d.litres, seconds + d.seconds)
    fun encode() = "$km,$litres,$seconds"

    companion object {
        fun decode(data: String?): TripMeter {
            val v = data?.split(',')?.map { it.toDoubleOrNull()?.takeIf { d -> d.isFinite() && d >= 0 } ?: return TripMeter() }
            return if (v?.size == 3) TripMeter(v[0], v[1], v[2]) else TripMeter()
        }
    }
}

internal data class MeterPair(val owner: String, val a: TripMeter = TripMeter(), val b: TripMeter = TripMeter()) {
    fun add(delta: TripMeter) = copy(a = a + delta, b = b + delta)
    val persistent get() = owner.isNotBlank() && !owner.startsWith("session/")
    fun reset(first: Boolean) = if (first) copy(a = TripMeter()) else copy(b = TripMeter())
}

/** Only integrate new TripTracker intervals. A saved trip, including the last open row, is never replayed. */
internal object TripMeters {
    val current = MutableStateFlow(MeterPair(""))
    private lateinit var prefs: SharedPreferences

    @Synchronized fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("trip_meters", Context.MODE_PRIVATE)
        load(prefs.getString("last", null).orEmpty())
    }

    private fun load(owner: String) {
        current.value = MeterPair(owner, TripMeter.decode(prefs.getString("A/$owner", null)),
            TripMeter.decode(prefs.getString("B/$owner", null)))
    }

    @Synchronized fun select(owner: String) {
        if (owner == current.value.owner) return
        save()
        load(owner)
        // Without a VIN or a ROM there is no safe way to identify this car after disconnect.
        prefs.edit { putString("last", owner.takeIf { current.value.persistent }) }
    }

    @Synchronized fun add(delta: TripMeter) {
        current.value = current.value.add(delta)
    }

    @Synchronized fun reset(owner: String, first: Boolean) {
        if (owner != current.value.owner) return
        current.value = current.value.reset(first)
        save()
    }

    @Synchronized fun save() {
        val pair = current.value
        if (!pair.persistent) return
        prefs.edit {
            putString("A/${pair.owner}", pair.a.encode())
            putString("B/${pair.owner}", pair.b.encode())
        }
    }
}
