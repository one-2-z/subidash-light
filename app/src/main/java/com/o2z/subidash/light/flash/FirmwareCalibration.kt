package com.o2z.subidash.light.flash

import com.o2z.subidash.light.service.EcuCommandKind
import com.o2z.subidash.light.service.EcuCommandResult
import com.o2z.subidash.light.service.EcuLink
import com.o2z.subidash.light.ssm.Obd2
import com.o2z.subidash.light.ssm.toHex

/** Mode 09 is separate from Subaru SSM. CALID and CVN are reported independently, never as a ROM hash. */
internal data class CalibrationInfo(val ids: List<String>, val cvns: List<String>)

private fun records(pid: Int, can: Boolean, frames: List<ByteArray>?): List<ByteArray> {
    if (frames.isNullOrEmpty()) return emptyList()
    fun malformed(): Nothing = throw UsbIdentificationFailure(UsbProblem.BAD_ID)
    val width = if (pid == 4) 16 else 4
    if (frames.size > 64 || frames.any { it.size < 3 || it[0] != 0x49.toByte() || it[1] != pid.toByte() })
        malformed()
    val bytes = if (can) {
        val frame = frames.singleOrNull() ?: malformed()
        val count = frame[2].toInt() and 255
        if (count !in 1..16 || frame.size != 3 + width * count) malformed()
        frame.copyOfRange(3, frame.size)
    } else {
        // A missing or duplicate fragment must not silently become another calibration.
        val ordered = frames.sortedBy { it[2].toInt() and 255 }
        if (ordered.size * 4 % width != 0 ||
            ordered.withIndex().any { (i, frame) -> frame.size != 7 || frame[2].toInt() != i + 1 }) malformed()
        ByteArray(ordered.size * 4) { i -> ordered[i / 4][3 + i % 4] }
    }
    return List(bytes.size / width) { i -> bytes.copyOfRange(i * width, (i + 1) * width) }
}

internal suspend fun readCalibrations(obd: Obd2, current: () -> Boolean): CalibrationInfo {
    fun requireCurrent() {
        if (!current()) throw UsbIdentificationFailure(UsbProblem.CHANGED)
    }
    suspend fun read(pid: Int): List<ByteArray> {
        requireCurrent()
        val result = EcuLink.executeObdCommandResult(EcuCommandKind.READ, timeoutMs = 4_000, expectedObd = obd) {
            requireCurrent()
            markTransportStarted()
            it.link.request(byteArrayOf(0x09, pid.toByte()))
        }
        requireCurrent()
        return when (result) {
            is EcuCommandResult.Completed -> records(pid, obd.link.isCan, result.value)
            EcuCommandResult.NotSent -> throw UsbIdentificationFailure(UsbProblem.CHANGED)
            is EcuCommandResult.Failed -> throw (result.cause as? UsbIdentificationFailure
                ?: UsbIdentificationFailure(UsbProblem.NO_REPLY))
            is EcuCommandResult.OutcomeUnknown -> throw UsbIdentificationFailure(UsbProblem.NO_REPLY)
        }
    }
    val ids = read(4).map { raw ->
        val id = raw.toString(Charsets.US_ASCII).trim { it == ' ' || it == '\u0000' }
        if (id.isEmpty() || id.any { it !in ' '..'~' }) throw UsbIdentificationFailure(UsbProblem.BAD_ID)
        id
    }
    val cvns = read(6).map { it.toHex() }
    if (ids.isEmpty() && cvns.isEmpty()) throw UsbIdentificationFailure(UsbProblem.NO_REPLY)
    return CalibrationInfo(ids, cvns)
}
