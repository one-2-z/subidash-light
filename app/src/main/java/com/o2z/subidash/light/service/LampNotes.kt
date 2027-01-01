package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.EcuSnapshot
import org.json.JSONArray
import org.json.JSONObject

internal enum class LampState { ABS, DCCD, BOTH, OFF, UNKNOWN }
internal enum class LampPoll { STREAM, PLAIN, ROTATING, GENTLE }

internal data class LampNote(val time: Long, val state: LampState, val poll: LampPoll, val afterStartSec: Long?) {
    fun json() = JSONObject().put("time", time).put("lamps", state.name).put("poll", poll.name)
        .put("seconds", afterStartSec)

    companion object {
        fun read(raw: String?): List<LampNote> {
            val rows = runCatching { JSONArray(raw ?: "[]") }.getOrNull() ?: return emptyList()
            return (0 until minOf(20, rows.length())).mapNotNull { index ->
                runCatching {
                    val row = rows.getJSONObject(index)
                    LampNote(row.getLong("time"), LampState.valueOf(row.getString("lamps")),
                        LampPoll.valueOf(row.getString("poll")), row.optLong("seconds", -1L).takeIf { it >= 0 })
                }.getOrNull()
            }
        }
    }
}

/** One observer belongs to one live SSM loop. It neither reads nor changes the polling preferences. */
internal class LampSession {
    var anonymousNotes: List<LampNote> = emptyList()
    private var poll: LampPoll? = null
    private var speedAt = 0L
    private var stationaryFrom = 0L
    private var rpmAt = 0L
    private var running: Boolean? = null
    private var started: Long? = null

    @Synchronized fun observe(e: EcuSnapshot, at: Long, mode: LampPoll) {
        if (at <= 0) return
        poll = mode
        val speed = e.speedKmh
        if (speed != null && at > speedAt && e.ages?.sampled(EcuParams.SPEED) != false) {
            if (speed != 0) stationaryFrom = 0L
            else if (stationaryFrom == 0L || at - speedAt > EcuSnapshot.HOT_AGE_MS) stationaryFrom = at
            speedAt = at
        }
        val rpm = e.rpm
        if (rpm != null && at > rpmAt && e.ages?.sampled(EcuParams.RPM_H, EcuParams.RPM_L) != false) {
            if (at - rpmAt > 2500L) {
                running = null
                started = null
            }
            if (rpm <= 400) {
                running = false
                started = null
            } else {
                if (running == false) started = at
                running = true
            }
            rpmAt = at
        }
    }

    @Synchronized fun note(state: LampState, now: Long, wallMs: Long): LampNote? {
        val mode = poll ?: return null
        if (stationaryFrom == 0L || speedAt - stationaryFrom < 3000 ||
            now - speedAt !in 0L..EcuSnapshot.HOT_AGE_MS.toLong()) return null
        val start = started?.takeIf { now - rpmAt in 0L..EcuSnapshot.HOT_AGE_MS.toLong() }
        return LampNote(wallMs, state, mode, start?.let { (now - it) / 1000L })
    }
}
