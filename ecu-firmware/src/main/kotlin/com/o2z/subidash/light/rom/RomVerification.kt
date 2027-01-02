package com.o2z.subidash.light.rom

import kg.forester.sg.rom.RomChecksum
import kg.forester.sg.rom.RomSession
import java.nio.ByteBuffer
import java.util.BitSet

/** Check all offsets independently of the bounded comparison sheet. */
internal fun RomSession.verifyChanges(built: ByteArray, touched: BitSet) {
    val sums = BitSet()
    for (record in RomChecksum.records(original)) sums.set(record.at + 8, record.at + 12)
    val reserved = RomChecksum.span(original.size)
    val id = def.internalIdAt!!.let { it until it + def.internalId.length }
    val fixed = BitSet()
    for (i in original.indices) {
        if (original[i] != bytes[i]) ensureRom(touched[i] && i !in reserved && i !in id, RomIssue.OVERLAP)
        if (built[i] != bytes[i]) {
            ensureRom(sums[i] && i !in id, RomIssue.OVERLAP)
            fixed.set(i)
        }
    }
    if (!fixed.isEmpty) for (table in tables) {
        for (field in listOfNotNull(table, axis(table, true), axis(table, false))) {
            ensureRom(fixed.nextSetBit(field.addr) !in field.span, RomIssue.OVERLAP)
        }
    }
    verifyRomSum(built, if (checksum == RomChecksum.State.OFF) "OFF" else "OK")
}

/** Sum the stored records independently of the upstream repair function. */
internal fun verifyRomSum(data: ByteArray, expected: String) {
    val records = RomChecksum.records(data)
    val buffer = ByteBuffer.wrap(data)
    ensureRom(records.isNotEmpty() && expected in setOf("OK", "OFF") &&
        records.all { it.off } == (expected == "OFF"), RomIssue.CHECKSUM)
    for (record in records) {
        var sum = record.diff
        for (at in record.start until record.end step 4) {
            ensureRom(at <= data.size - 4, RomIssue.CHECKSUM)
            sum += buffer.getInt(at)
        }
        ensureRom(sum == RomChecksum.TOTAL, RomIssue.CHECKSUM)
    }
}
