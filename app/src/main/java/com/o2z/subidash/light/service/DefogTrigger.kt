package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.TelemetrySource

/** Only the stock SSM S20 switch. Other protocols reuse the ID with a different address and bit. */
internal class DefogTrigger {
    companion object {
        const val ADDRESS = 0x64

        fun supported(p: RrParam?, init: EcuInit?, source: TelemetrySource?): Boolean =
            p != null && p.id == "S20" && p.kind == RrParam.Kind.SWITCH && p.target == 1 &&
                p.addr == ADDRESS && p.len == 1 && p.bit == 5 && p.more.isEmpty() &&
                p.capByte == 22 && p.capBit == 5 && init?.supports(22, 5) == true &&
                p.externalSource == null && source == TelemetrySource.ROMRAIDER_V370
    }

    private var token: Any? = null
    private var last = 0L
    private var candidate: Boolean? = null
    private var since = 0L
    private var armed = false

    fun reset() {
        last = 0L
        candidate = null
        armed = false
    }

    /** Each stable state needs two fresh readings at least 150 ms apart. Require OFF after any loss. */
    fun observe(request: Any, raw: Int?, at: Long, now: Long): Boolean {
        if (token !== request) {
            reset()
            token = request
        }
        if (at <= 0 || now - at !in 0L..2500L || raw == null || raw !in 0..254) {
            reset()
            return false
        }
        if (at <= last) return false
        if (at - last > 2500) reset()
        last = at
        val on = raw and 0x20 != 0
        if (candidate != on) {
            candidate = on
            since = at
            return false
        }
        if (at - since < 150) return false
        val edge = on && armed
        armed = !on
        return edge
    }
}
