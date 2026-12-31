package com.o2z.subidash.light.ssm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * What the ECU has learned, as RomRaider's «Learning Table Values» shows it: IAM, the stored A/F trims by airflow
 * range and the whole fine learning knock correction (FLKC) table by RPM and load.
 *
 * The values sit in RAM at the addresses the RomRaider logger knows for the ROM (IAM, A/F Learning #1/#2 A–D).
 * The FLKC table starts at E173 where the ROM lists it, else it follows IAM: 0x14 bytes on in a 32-bit ECU (floats, every second one), 2 bytes on in a 16-bit
 * one (a byte per cell); RomRaider finds it the same way. The axes (airflow limits, RPM rows, load columns) are
 * in the ROM, at the addresses of assets/learning_axes.json (from SubaruDefs, see tools/romraider/build_learning.py),
 * or of the driver's own ECUFlash definition for the ROM ([EcuFlashDefs], first: a custom ROM may have them moved).
 */
object LearnedValues {
    data class Result(
        val romId: String,
        val cal: String?,
        val timeMs: Long,
        /** IAM as a multiplier, 1.0 = full advance. */
        val iam: Double?,
        /** Lower airflow limit of the ranges A, B, C, D (g/s), or null when the ROM's axes are unknown. */
        val afStarts: List<Double>?,
        /** Stored trims A–D (%), one list per bank. */
        val afBanks: List<List<Double?>>,
        /** Lower RPM limit of each FLKC row and lower load limit (g/rev) of each column. */
        val rpmStarts: List<Double>?,
        val loadStarts: List<Double>?,
        /** FLKC degrees, rows × columns; null when the table can't be placed. */
        val flkc: List<List<Double>>?,
        /** Why [flkc] is missing when the table could be placed but not read, for the driver. */
        val flkcError: String? = null,
        /** How many of IAM and the A/F trims didn't answer: they stay empty, for the driver to know why. */
        val missed: Int = 0,
        /** Why there is no grid when the definitions have the axes but the ECU gave nothing usable, for the driver. */
        val axesError: String? = null,
        /** An explicit CAN NRC 0x12 was observed; the session owner may offer a serialized K-line retry. Not persisted. */
        val canRefused: Boolean = false,
        /** The adapter link failed during this read; values already received remain available. */
        val transportError: String? = null,
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("rom", romId); put("cal", cal ?: ""); put("t", timeMs)
            iam?.takeIf { it.isFinite() }?.let { put("iam", it) }
            afStarts?.takeIf { values -> values.all { it.isFinite() } }?.let { put("afStarts", JSONArray(it)) }
            put("af", JSONArray(afBanks.map { b -> JSONArray(b.map { v -> v?.takeIf { it.isFinite() } ?: JSONObject.NULL }) }))
            rpmStarts?.takeIf { values -> values.all { it.isFinite() } }?.let { put("rpm", JSONArray(it)) }
            loadStarts?.takeIf { values -> values.all { it.isFinite() } }?.let { put("load", JSONArray(it)) }
            flkc?.takeIf { table -> table.all { row -> row.all { it.isFinite() } } }
                ?.let { put("flkc", JSONArray(it.map { r -> JSONArray(r) })) }
            // Preserve partial-read explanations across process restarts; older snapshots simply default to no warnings.
            put("flkcError", flkcError ?: JSONObject.NULL)
            put("missed", missed)
            put("axesError", axesError ?: JSONObject.NULL)
            put("transportError", transportError ?: JSONObject.NULL)
        }

        companion object {
            fun fromJson(o: JSONObject): Result {
                fun nums(a: JSONArray?): List<Double>? = a?.let { array ->
                    List(array.length()) { i -> array.optDouble(i, Double.NaN) }.takeIf { values -> values.all { it.isFinite() } }
                }
                fun optionalText(key: String) = o.optString(key).takeIf { it.isNotBlank() && it != "null" }
                val af = o.optJSONArray("af")
                val afBanks = if (af == null) emptyList() else List(af.length()) { i ->
                    val row = af.optJSONArray(i) ?: JSONArray()
                    List(row.length()) { j -> row.optDouble(j, Double.NaN).takeIf { it.isFinite() } }
                }
                val flkc = o.optJSONArray("flkc")?.let { table ->
                    runCatching { List(table.length()) { i -> nums(table.optJSONArray(i)) ?: error("invalid FLKC row") } }.getOrNull()
                }
                return Result(
                    romId = o.getString("rom"), cal = o.optString("cal").ifEmpty { null }, timeMs = o.getLong("t"),
                    iam = o.optDouble("iam", Double.NaN).takeIf { it.isFinite() },
                    afStarts = nums(o.optJSONArray("afStarts")),
                    afBanks = afBanks,
                    rpmStarts = nums(o.optJSONArray("rpm")), loadStarts = nums(o.optJSONArray("load")),
                    flkc = flkc,
                    flkcError = optionalText("flkcError"), missed = o.optInt("missed", 0), axesError = optionalText("axesError"),
                    transportError = optionalText("transportError"),
                )
            }
        }
    }

    /** A persisted reading is displayable only for the ECU ROM currently connected (or last known). */
    internal fun onlyForRom(result: Result?, romId: String?): Result? =
        result?.takeIf { romId.isNullOrBlank() || it.romId.equals(romId, ignoreCase = true) }

    /** [auto]: the count is not known, [count] values are read and the rising ones at the start kept. */
    internal data class Axis(val addr: Int, val count: Int, val storage: String, val mul: Double, val auto: Boolean = false) {
        val size get() = when (storage) { "float" -> 4; "uint16" -> 2; else -> 1 }
        val addresses get() = IntArray(count * size) { addr + it }
        fun values(b: ByteArray): List<Double> = List(count) { i ->
            var u = 0L
            for (k in 0 until size) u = (u shl 8) or (b[i * size + k].toLong() and 0xFF)
            (if (storage == "float") java.lang.Float.intBitsToFloat(u.toInt()).toDouble() else u.toDouble()) * mul
        }
    }

    internal data class Axes(val cal: String, val bits: Int, val af: Axis?, val rpm: Axis?, val load: Axis?)

    /** The axes of a ROM as its stock image has them (g/s, rpm, g/rev): for a unit that gives no calibration at all. */
    private data class FixedAxes(val cal: String, val af: List<Double>, val rpm: List<Double>, val load: List<Double>)

    /**
     * ROMs whose axes can't be read from the unit over CAN. A 2007 Legacy (52421A4007, E2TB102L) over CAN answers 7F A8 12 to each axis
     * address in about 25 ms and nothing to a block (A0: NO DATA), while by K-line it gives them; so over CAN its axes are taken from the
     * stock ROM image: 4.5/10/22/60 g/s, 1300…4400 rpm, 0.68…1.9 g/rev, 8 × 8 cells (what the car itself gave by K-line on 2026-12-12).
     * Another car (a tuned ROM 6202154007, E2SB001K) answers the same way to the learning RAM; its axes are what its car gave by K-line on
     * 2026-12-13 (its image has them there too): the same, only rpm to 6400. Its table is still asked for in the RAM at IAM + 0x14.
     * A custom ROM with its axes moved would be shown with these over CAN.
     */
    private val FIXED: Map<String, FixedAxes> = mapOf(
        "52421A4007" to FixedAxes(
            "E2TB102L", listOf(4.5, 10.0, 22.0, 60.0),
            listOf(1300.0, 1800.0, 2400.0, 2800.0, 3200.0, 3600.0, 4400.0),
            listOf(0.68, 0.85, 1.0, 1.2, 1.5, 1.7, 1.9),
        ),
        "6202154007" to FixedAxes(
            "E2SB001K", listOf(4.5, 10.0, 22.0),
            listOf(1300.0, 1800.0, 2400.0, 2800.0, 3200.0, 3600.0, 6400.0),
            listOf(0.68, 0.85, 1.0, 1.2, 1.5, 1.7, 1.9),
        ),
    )

    @Volatile private var axes: Map<String, Axes>? = null

    private fun axesFor(ctx: Context, romId: String): Axes? {
        val all = axes ?: synchronized(this) {
            axes ?: runCatching {
                val roms = JSONObject(ctx.assets.open("learning_axes.json").bufferedReader().readText()).getJSONObject("roms")
                roms.keys().asSequence().associateWith { id ->
                    val e = roms.getJSONObject(id)
                    fun axis(k: String) = e.optJSONArray(k)?.let { Axis(it.getInt(0), it.getInt(1), it.getString(2), it.getDouble(3)) }
                    Axes(e.getString("cal"), e.getInt("bits"), axis("af"), axis("rpm"), axis("load"))
                }
            }.getOrDefault(emptyMap()).also { axes = it }
        }
        return all[romId.uppercase()]
    }

    /** Made-up but typical values for the demo mode: a healthy engine with a little knock learned under load. */
    fun demo(): Result = Result(
        romId = "DEMO", cal = "демо", timeMs = System.currentTimeMillis(), iam = 1.0,
        afStarts = listOf(0.0, 5.6, 9.0, 40.0), afBanks = listOf(listOf(-1.95, -0.49, 0.98, 1.46)),
        rpmStarts = listOf(0.0, 2000.0, 2800.0, 3600.0, 4400.0, 5200.0, 6000.0),
        loadStarts = listOf(0.0, 1.15, 1.5, 1.9, 4.0),
        flkc = List(7) { r -> List(5) { c -> if (r == 3 && c == 3) -1.05 else if ((r == 3 || r == 4) && c >= 2) -0.35 else 0.0 } },
    )

    /** Merge a K-line retry into the original CAN snapshot without mixing incompatible A/F or FLKC axes. */
    internal fun mergeRecovery(primary: Result, recovered: Result): Result {
        if (!primary.romId.equals(recovered.romId, ignoreCase = true)) return primary
        val sameAfShape = primary.afBanks.isEmpty() || recovered.afBanks.isEmpty() ||
            (primary.afStarts != null && primary.afStarts == recovered.afStarts &&
                primary.afBanks.size == recovered.afBanks.size && primary.afBanks.indices.all { i ->
                primary.afBanks[i].size == recovered.afBanks[i].size
            })
        val banks = when {
            primary.afBanks.isEmpty() -> recovered.afBanks
            recovered.afBanks.isEmpty() -> primary.afBanks
            sameAfShape -> primary.afBanks.mapIndexed { i, row ->
                row.mapIndexed { j, value -> value ?: recovered.afBanks[i][j] }
            }
            else -> primary.afBanks
        }
        val iam = primary.iam ?: recovered.iam
        val useRecoveredGrid = primary.flkc == null && recovered.flkc != null
        val rpm = if (useRecoveredGrid) recovered.rpmStarts else primary.rpmStarts ?: recovered.rpmStarts
        val load = if (useRecoveredGrid) recovered.loadStarts else primary.loadStarts ?: recovered.loadStarts
        val flkc = primary.flkc ?: recovered.flkc
        val primaryBankMisses = primary.afBanks.sumOf { row -> row.count { it == null } }
        val recoveredBankMisses = recovered.afBanks.sumOf { row -> row.count { it == null } }
        val iamWasAsked = primary.iam != null || recovered.iam != null ||
            primary.missed > primaryBankMisses || recovered.missed > recoveredBankMisses
        val missed = banks.sumOf { row -> row.count { it == null } } + if (iamWasAsked && iam == null) 1 else 0
        return primary.copy(
            cal = primary.cal ?: recovered.cal,
            iam = iam,
            afStarts = if (primary.afBanks.isEmpty()) recovered.afStarts else primary.afStarts,
            afBanks = banks,
            rpmStarts = rpm,
            loadStarts = load,
            flkc = flkc,
            flkcError = if (flkc != null) null else primary.flkcError ?: recovered.flkcError,
            missed = missed,
            axesError = if (rpm != null && load != null) null else primary.axesError ?: recovered.axesError,
            canRefused = false,
            transportError = primary.transportError ?: recovered.transportError,
        )
    }

    /** True when RomRaider knows where this ROM keeps IAM, so there is something to read. */
    fun supported(ctx: Context, init: EcuInit): Boolean =
        RomRaider.available(ctx, init, false).any { it.id == "E31" || it.id == "E1" }

    /** Reads everything over [client] (blocking, a few seconds over an ELM327); throws with a message for the driver. */
    @JvmOverloads
    fun read(ctx: Context, client: SsmClient, init: EcuInit, checkCancelled: () -> Unit = {}): Result {
        checkCancelled()
        val avail = RomRaider.available(ctx, init, false)
        val params = avail.filter { it.kind == RrParam.Kind.EXT }.associateBy { it.id }.toMutableMap()
        // 0.61: the same IAM source as the gauge: the standard P90 (x/16, one byte) first, E31/E1 as the fallback and for the table
        avail.firstOrNull { it.id == "P90" && it.addr >= 0 && it.expr != null }?.let { params["P90"] = it }
        val own = com.o2z.subidash.light.data.EcuDefs.romAxes(ctx)[init.romId.uppercase()]
        return read(
            client, init, learningAt(init.romId, params),
            own?.let { ownAxes(it, if ("E31" in params) 32 else 16) } ?: axesFor(ctx, init.romId),
            checkCancelled = checkCancelled,
        )
    }

    /**
     * ROMs whose learning addresses in the definitions point at other memory, and where their firmware really keeps the values. The
     * stock image's code refers to these RAM addresses (written 0xFFFFxxxx: the IAM 8–9 times, the FLKC table 3, the trims 2), the
     * addresses the definitions give not once. Read this way, the images of the two cars whose addresses were proven by K-line give
     * exactly those (E2TB102L: 0xFF2BFC / 0xFF2B64; E2SB001K: 0xFF2518 / 0xFF2498). 5242164007 (E2TB101L, a 2008 Legacy 2.5i AT)
     * has E2TB102L's code at the same places and refers to the same addresses.
     */
    internal val IAM_AT = mapOf("5242164007" to 0xFF2BFC)
    internal val TRIMS_AT = mapOf("5242164007" to 0xFF2B64)

    /** [params] with IAM (E31) and the trims (E44–E47) of such a ROM at [IAM_AT] and [TRIMS_AT]; other ROMs as they are. */
    internal fun learningAt(romId: String, params: Map<String, RrParam>): Map<String, RrParam> {
        val rom = romId.uppercase()
        fun moved(id: String, a: Int): RrParam? = params[id]?.takeIf { it.more.isEmpty() }?.copy(addr = a)
        val iam = IAM_AT[rom]?.let { moved("E31", it) }
        val trims = TRIMS_AT[rom]?.let { base -> listOf("E44", "E45", "E46", "E47").mapNotNull { id -> moved(id, base + 8 * (id.last() - '4')) } }.orEmpty()
        if (iam == null && trims.isEmpty()) return params
        val out = params.toMutableMap()
        iam?.let { out["E31"] = it }
        trims.forEach { out[it.id] = it }
        return out
    }

    /**
     * The axes of the driver's own ECUFlash file, what it leaves to its base filled in as the bases have it: floats on a
     * 32-bit ECU, on a 16-bit one 16-bit numbers with SubaruDefs' multipliers; without a count, read up to 8.
     */
    internal fun ownAxes(r: EcuFlashDefs.Rom, ecuBits: Int): Axes {
        val bits = if (r.bits != 0) r.bits else ecuBits
        fun axis(a: EcuFlashDefs.Axis?, mul16: Double): Axis? = a?.let {
            val storage = it.storage ?: if (bits == 32) "float" else "uint16"
            val mul = it.mul ?: if (storage == "float") 1.0 else mul16
            Axis(it.addr, it.count ?: 8, storage, mul, auto = it.count == null)
        }
        return Axes(r.cal, bits, axis(r.af, 0.004577637), axis(r.rpm, 0.1953125), axis(r.load, 6.103515625e-05))
    }

    /** Frame sizes to fall back to: the whole list in one request, then 16 addresses, then 4. */
    private val STEPS = intArrayOf(16, 4)

    /** Blocks of the last resort (see [readAsBlocks]): 33 bytes over CAN are six frames, few next to the init answer's hundred. */
    private const val BLOCK = 32

    /** The whole Learning read holds the link's lock: past this the rest is reported as not read, so live gauges don't stall. */
    private const val BUDGET_MS = 8_000L
    private const val TIMEOUT_MSG = "Таблицу FLKC прочитать не удалось: чтение заняло слишком много времени, остальное не прочитано"
    private const val AXES_REFUSED_MSG = "Таблица FLKC не прочитана: сетка (обороты и нагрузка) для этой прошивки есть в определениях, но ЭБУ её не отдал. IAM и коррекции A/F показаны"
    private const val NOT_AN_AXIS_MSG = "Таблица FLKC не прочитана: обороты и нагрузка прочитаны, но не похожи на оси таблицы"
    private const val NOT_A_TABLE_MSG = "Таблица FLKC не показана: по адресу таблицы для этой прошивки лежит не таблица коррекций (адрес не подтверждён)"
    private const val TRANSPORT_ERROR_MSG = "Связь с адаптером прервалась во время чтения; показаны уже полученные значения"

    /** A cell the ECU could have learned: nothing, or a correction of a few degrees. Anything else (a denormal, a huge number, not a
     *  number) is other memory where the table was guessed to lie, as it is for most ROMs (0x14 after IAM). */
    private fun aCell(v: Double) = v == 0.0 || (v.isFinite() && kotlin.math.abs(v) in 0.01..10.0)

    /**
     * [a] over [c] in one request (what the transport takes at most), else in pieces of each of [steps] in turn, at last
     * as blocks ([readAsBlocks]); null when none of them is answered or [expired]. A step that is not smaller than the
     * last attempt's frame would send the same request again and is skipped. Some 16-bit units answer short requests only.
     */
    private fun readAll(
        c: SsmClient, a: IntArray, steps: IntArray, expired: () -> Boolean = { false }, checkCancelled: () -> Unit = {},
        onResult: (SsmExchangeResult) -> Unit = {},
    ): ByteArray? {
        checkCancelled()
        if (expired()) return null
        val wholeResult = c.readDetailed(a, checkCancelled = checkCancelled)
        onResult(wholeResult)
        if (wholeResult is SsmExchangeResult.TransportFailure) return null
        wholeResult.bytesOrThrow()?.let { checkCancelled(); return it }
        checkCancelled()
        if (!wholeResult.allowsReadRepeat(kline = !c.transport.isCan)) return null
        var last = minOf(a.size, c.transport.maxReadAddrs.coerceAtLeast(1))
        steps@ for (step in steps) {
            if (step >= last) continue
            last = step
            val out = java.io.ByteArrayOutputStream(a.size)
            for (i in a.indices step step) {
                checkCancelled()
                if (expired()) return null
                val partResult = c.readDetailed(a.copyOfRange(i, minOf(i + step, a.size)), checkCancelled = checkCancelled)
                onResult(partResult)
                checkCancelled()
                if (partResult is SsmExchangeResult.TransportFailure) return null
                val part = partResult.bytesOrThrow()
                if (part == null) {
                    if (!partResult.allowsReadRepeat(kline = !c.transport.isCan)) return null
                    continue@steps
                }
                out.write(part)
            }
            return out.toByteArray()
        }
        return readAsBlocks(c, a, expired, checkCancelled, onResult)
    }

    /**
     * The same bytes as blocks of [BLOCK] from the first address on (A0): a unit may let an area through whole and
     * refuse it address by address (a 2007 Legacy, ROM 52421A4007: 7F A8 12 to each address of the axes in its
     * calibration; whether it answers A0 there is not known yet). Only a list that lies together, twice its length at
     * most (the FLKC table takes 4 of every 8 bytes). A block not coming ends it.
     */
    private fun readAsBlocks(
        c: SsmClient, a: IntArray, expired: () -> Boolean, checkCancelled: () -> Unit, onResult: (SsmExchangeResult) -> Unit,
    ): ByteArray? {
        checkCancelled()
        val lo = a.firstOrNull() ?: return null
        val hi = a.lastOrNull() ?: return null
        if (hi - lo >= a.size * 2) return null
        val out = java.io.ByteArrayOutputStream(a.size)
        var at = lo
        var blocks = 0
        while (at <= hi) {
            checkCancelled()
            if (expired()) return null
            val n = minOf(BLOCK, hi - at + 1)
            val result = c.readBlockDetailed(at, n, checkCancelled = checkCancelled)
            onResult(result)
            checkCancelled()
            if (result is SsmExchangeResult.TransportFailure) return null
            val b = result.bytesOrThrow()
            if (b == null) break
            blocks++
            for (x in a) if (x >= at && x < at + n) out.write(b[x - at].toInt())
            at += n
        }
        val whole = blocks > 0 && at > hi
        val what = if (whole) "read in $blocks block(s)" else "$blocks block(s) came, no more"
        SsmTrace.log("learning: A8 gave nothing for ${"%06X".format(lo)}, A0: $what", keep = true)
        // what the adapter said to the last tries, kept: a report keeps only seconds of polling, and the refusal is the point
        if (!whole) SsmTrace.log("learning: last frames: ${SsmTrace.tail().joinToString(" | ")}", keep = true)
        return if (whole) out.toByteArray() else null
    }

    /** [params]: the ROM's extended parameters by id; [ax]: its axes, null when unknown. */
    internal fun read(
        client: SsmClient, init: EcuInit, params: Map<String, RrParam>, ax: Axes?,
        checkCancelled: () -> Unit = {}, clock: () -> Long = System::currentTimeMillis,
    ): Result {
        checkCancelled()
        val started = clock()
        val end = started + BUDGET_MS
        val expired = { clock() > end }
        var missed = 0
        var asked = 0
        var scalarAnswered = 0
        var canRefused = false
        /** The request going out is for what the reading does without: its refusal is no reason for the K-line detour. */
        var spareAsk = false
        var transportFailure: java.io.IOException? = null
        fun noteResult(result: SsmExchangeResult) {
            if (client.transport.isCan && !spareAsk && result is SsmExchangeResult.EcuRefused && result.nrc == 0x12) canRefused = true
            if (result is SsmExchangeResult.TransportFailure) transportFailure = result.error
        }
        // Over CAN the detour to the K-line (LearningTab) is worth while only for what the reading needs: a refusal of
        // the second A/F bank alone, or of the table guessed 0x14 after IAM (no E173 in the definitions), is left be
        val bankLists = listOf(listOf("E44", "E45", "E46", "E47"), listOf("E13", "E14", "E15", "E16"), listOf("E62", "E63", "E64", "E65"))
            .filter { ids -> ids.all { it in params } }
        val spareBank = bankLists.firstOrNull { it[0] == "E62" }?.takeIf { bankLists.size > 1 }?.toSet().orEmpty()

        fun value(id: String): Double? {
            checkCancelled()
            // Once the adapter reports a real I/O failure, don't send more requests over the suspect link.
            if (transportFailure != null) return null
            val p = params[id] ?: return null
            if (expired()) return null
            asked++
            // one more try: a single missed answer (an ELM327 under load) is not a dead ECU
            // and one address that never answers (a second bank's, one taken from a neighbouring ROM) costs that value only
            val addrs = p.addresses
            spareAsk = id in spareBank
            val t0 = clock()
            var how = "group"
            var result = client.readDetailed(addrs, checkCancelled = checkCancelled)
            noteResult(result)
            var raw = if (result is SsmExchangeResult.TransportFailure) null else result.bytesOrThrow()
            checkCancelled()
            if (raw == null && result.allowsReadRepeat(kline = !client.transport.isCan)) {
                result = client.readDetailed(addrs, checkCancelled = checkCancelled)
                noteResult(result)
                raw = if (result is SsmExchangeResult.TransportFailure) null else result.bytesOrThrow()
                checkCancelled()
            }
            // 0.61: over CAN a group of 4 extended addresses can fail while single ones answer: ask one by one, in order
            if (raw == null && result.allowsReadRetry() && addrs.size > 1 && client.transport.maxReadAddrs > 1 && client.transport !is KLineTransport) {
                how = "single"
                val out = java.io.ByteArrayOutputStream(addrs.size)
                var ok = true
                for (a in addrs) {
                    checkCancelled()
                    if (expired()) { ok = false; break }
                    var singleResult = client.readDetailed(intArrayOf(a), checkCancelled = checkCancelled)
                    noteResult(singleResult)
                    var b = if (singleResult is SsmExchangeResult.TransportFailure) null else singleResult.bytesOrThrow()
                    checkCancelled()
                    if (b == null && singleResult.allowsReadRetry()) {
                        singleResult = client.readDetailed(intArrayOf(a), checkCancelled = checkCancelled)
                        noteResult(singleResult)
                        b = if (singleResult is SsmExchangeResult.TransportFailure) null else singleResult.bytesOrThrow()
                        checkCancelled()
                    }
                    if (b == null || b.isEmpty()) { ok = false; break }
                    out.write(b, 0, 1)
                }
                if (ok && out.size() == addrs.size) raw = out.toByteArray()
            }
            val at = if (addrs.size <= 4) addrs.joinToString(" ") { "%06X".format(it) } else "%06X+%d".format(addrs.firstOrNull() ?: 0, addrs.size)
            SsmTrace.log("learning: $id [$at] ${addrs.size} addr, $how, ${clock() - t0} ms, ${if (raw != null) "answered" else "no answer"}")
            if (raw == null) { missed++; return null }
            scalarAnswered++
            return p.expr?.eval(p.raw(raw)) { _, _ -> null }
        }
        val iam32 = params["E31"]
        val iam16 = params["E1"]
        if (iam32 == null && iam16 == null) throw IllegalStateException(
            "Для прошивки ${init.romId} в базе RomRaider нет адресов обучения, прочитать таблицу не получится")
        SsmTrace.log("learning: start ROM ${init.romId}, ${client.transport.name}, P90 ${if ("P90" in params) "yes" else "no"}, E31 ${if (iam32 != null) "yes" else "no"}")
        // the gauge's source first (P90), then the table's own (E31, or the 16-bit E1: 16 = full advance)
        fun readIam(id: String): Double? {
            val p = params[id] ?: return null
            val units = p.units.ifBlank { if (id == "E1") "raw ecu value" else "multiplier" }
            return value(id)?.let { Iam.multiplier(it, units) }
        }
        val iamRead = readIam("P90") ?: readIam(if (iam32 != null) "E31" else "E1")
        val invalidIam = iamRead != null && iamRead !in 0.0..1.0
        val banksRead = bankLists
            // a 32-bit ROM may list the 16-bit ones too: keep the first bank #1 found and bank #2
            .let { found -> listOfNotNull(found.firstOrNull { it[0] != "E62" }, found.firstOrNull { it[0] == "E62" }) }
            .map { ids -> ids.map { value(it) } }

        // not one answer: the ECU isn't talking, there is no point in waiting through a table
        // A clean CAN NRC 0x12 is evidence for an owner-mediated K-line retry, not ECU silence.
        transportFailure?.takeIf { scalarAnswered == 0 }?.let { throw it }
        if (asked > 0 && missed == asked && !canRefused) {
            throw transportFailure ?: IllegalStateException("ЭБУ не ответил")
        }

        // the axes' limits, and whether their bytes came at all: when they did but don't rise like an axis, the definition's length is a guess
        // an axis without its count: the rising run at its start, within what such an axis can be
        fun readAxis(a: Axis?, hi: Double): Pair<List<Double>?, Boolean> {
            if (a == null || transportFailure != null) return null to false
            // Axis reads are required for this reading. A preceding optional E62–E65 refusal
            // must not mask an NRC 0x12 here, otherwise the session owner skips K-line recovery.
            spareAsk = false
            val raw = readAll(client, a.addresses, STEPS, expired, checkCancelled, ::noteResult) ?: return null to false
            val v = a.values(raw)
            return (if (!a.auto) v else EcuFlashDefs.risingRun(v, 0.0, hi)?.let { v.take(it) }) to true
        }
        // a unit that gives no calibration over CAN (see [FIXED]): the axes as its stock ROM has them, not asked for
        val fixed = FIXED[init.romId.uppercase()]?.takeIf { client.transport.isCan }
        var afLimits: List<Double>? = null
        var rpmLimits: List<Double>? = null
        var loadLimits: List<Double>? = null
        var rpmAnswered = false
        var loadAnswered = false
        if (fixed != null) {
            afLimits = fixed.af; rpmLimits = fixed.rpm; loadLimits = fixed.load
            SsmTrace.log("learning: axes of ${init.romId} are its stock ROM's, the unit gives no calibration over CAN", keep = true)
        } else {
            val (af) = readAxis(ax?.af, 1000.0)
            val (rpm, rpmOk) = readAxis(ax?.rpm, 12000.0)
            val (load, loadOk) = readAxis(ax?.load, 10.0)
            afLimits = af; rpmLimits = rpm; loadLimits = load; rpmAnswered = rpmOk; loadAnswered = loadOk
        }
        // what came is no learned value (a NaN or infinity, a number no ECU learns: other memory at a definition's address): no value
        // and no axis. Shown as it came it killed the app on saving the reading: the unit's JSON gives nothing for it (0.62–0.64)
        fun aValue(x: Double?) = x == null || (x.isFinite() && kotlin.math.abs(x) <= 100.0)
        fun axisOk(l: List<Double>?) = l?.all { it.isFinite() } ?: true
        val badAxes = listOf("af" to afLimits, "rpm" to rpmLimits, "load" to loadLimits).filter { !axisOk(it.second) }.map { it.first }
        val badBanks = banksRead.count { b -> b.any { !aValue(it) } }
        if (invalidIam || badBanks > 0 || badAxes.isNotEmpty()) {
            SsmTrace.log("learning: what came is no learned value (NaN, infinity, out of range), not shown: IAM $invalidIam, " +
                "A/F $badBanks bank(s), axes ${badAxes.joinToString(", ").ifEmpty { "none" }}", keep = true)
            // the bytes around IAM and the trims: a report then shows where they really lie (ROM 5242164007: its addresses give other memory)
            val words = listOf("E31", "E1", "E44", "E45", "E46", "E47", "E13", "E14", "E15", "E16").mapNotNull { params[it]?.addresses?.firstOrNull() }
            val lo = words.minOrNull(); val hi = words.maxOrNull()
            spareAsk = false
            if (transportFailure == null && lo != null && hi != null && hi - lo <= 0x100) readAll(client, IntArray(hi - lo + 1) { lo + it }, STEPS, expired, checkCancelled, ::noteResult)?.let {
                SsmTrace.log("learning: raw %06X…%06X: ${it.joinToString(" ") { byte -> "%02X".format(byte.toInt() and 0xFF) }}", keep = true)
            }
        }
        val iam = iamRead.takeUnless { invalidIam }
        val banks = banksRead.map { b -> b.map { it?.takeIf { aValue(it) } } }
        // said to the driver as «the unit gave no value» (missed), though it answered: what it gave was other memory
        missed += (if (invalidIam) 1 else 0) + banksRead.sumOf { b -> b.count { !aValue(it) } }
        afLimits = afLimits?.takeIf { axisOk(it) }; rpmLimits = rpmLimits?.takeIf { axisOk(it) }; loadLimits = loadLimits?.takeIf { axisOk(it) }
        fun num(x: Double?) = x?.let { String.format(java.util.Locale.US, "%.2f", it) } ?: "none"
        fun span(l: List<Double>?) = l?.let { "${num(it.first())}-${num(it.last())} (${it.size})" } ?: "none"

        // why the table is missing, short for the log
        var why = "no grid in the definitions"
        // the definitions have an axis but the unit gave nothing usable: said so, not left as «no grid in the definitions»
        var axesError: String? = null
        fun noAxis(answered: Boolean) {
            axesError = if (transportFailure != null) TRANSPORT_ERROR_MSG else if (answered) NOT_AN_AXIS_MSG else AXES_REFUSED_MSG
            why = if (transportFailure != null) "transport failed" else if (answered) "axes don't rise" else "axes not given"
        }
        if (rpmLimits == null && ax?.rpm != null && !expired()) noAxis(rpmAnswered)
        else if (loadLimits == null && ax?.load != null && !expired()) noAxis(loadAnswered)

        var flkc: List<List<Double>>? = null
        var flkcError: String? = null
        if (rpmLimits != null && loadLimits != null && transportFailure == null) {
            val rows = rpmLimits.size + 1
            val cols = loadLimits.size + 1
            val n = rows * cols
            // the table's own address when the ROM lists it (E173): the offset from IAM differs between ROMs
            val base = if (iam32 != null) params["E173"]?.addr ?: (iam32.addr + 0x14) else
                (iam16?.addr ?: throw IllegalStateException("Для прошивки ${init.romId} в базе RomRaider нет адресов обучения, прочитать таблицу не получится")) + 2
            // unreadable (in one frame, in 16 addresses, in 4): the IAM and the A/F trims stay, the driver is told which part failed
            // the table has an address of its own in the definitions, or the 16-bit one does; else its address is a guess
            spareAsk = iam32 != null && params["E173"] == null
            val cells = try {
                if (iam32 != null) {
                    // floats, each followed by its check copy: every 8 bytes
                    val addrs = IntArray(n * 4) { base + (it / 4) * 8 + it % 4 }
                    val raw = readAll(client, addrs, STEPS, expired, checkCancelled, ::noteResult) ?: throw IllegalStateException("нет ответа")
                    List(n) { i ->
                        var u = 0
                        for (k in 0 until 4) u = (u shl 8) or (raw[i * 4 + k].toInt() and 0xFF)
                        java.lang.Float.intBitsToFloat(u).toDouble()
                    }
                } else {
                    val raw = readAll(client, IntArray(n) { base + it }, STEPS, expired, checkCancelled, ::noteResult) ?: throw IllegalStateException("нет ответа")
                    val conv = params["E12"]?.expr
                    List(n) { i ->
                        val x = (raw[i].toInt() and 0xFF).toDouble()
                        conv?.eval(x) { _, _ -> null } ?: (x * 0.3515625 - 45)
                    }
                }
            } catch (e: java.util.concurrent.CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                flkcError = when {
                    transportFailure != null -> TRANSPORT_ERROR_MSG
                    expired() -> TIMEOUT_MSG
                    else -> "Таблицу FLKC прочитать не удалось: ЭБУ не ответил на чтение таблицы, IAM и коррекции A/F показаны"
                }
                why = when {
                    transportFailure != null -> "transport failed"
                    expired() -> "out of time"
                    else -> "not answered"
                }
                null
            }
            // what came and is no correction is other memory: not shown as what the ECU learned
            if (cells != null && cells.any { !aCell(it) }) {
                SsmTrace.log("learning: FLKC at ${"%06X".format(base)} is not a table (min ${num(cells.minOrNull())}, max ${num(cells.maxOrNull())}), not shown", keep = true)
                flkcError = NOT_A_TABLE_MSG
                why = "not a table"
            } else flkc = cells?.chunked(cols)
        }
            spareAsk = false
        if (transportFailure != null) {
            if (rpmLimits == null || loadLimits == null) {
                if (ax?.rpm != null || ax?.load != null) axesError = axesError ?: TRANSPORT_ERROR_MSG
                else flkcError = flkcError ?: TRANSPORT_ERROR_MSG
            } else if (flkc == null) flkcError = flkcError ?: TRANSPORT_ERROR_MSG
        }
        if (flkc == null && flkcError == null && expired()) { flkcError = TIMEOUT_MSG; why = "out of time" }
        // kept out of the polling: what came and what didn't, for the developer's report
        SsmTrace.log(
            "learning: done ${init.romId} in ${clock() - started} ms: IAM ${num(iam)}, A/F ${banks.size} bank(s), af ${span(afLimits)}, " +
                "rpm ${span(rpmLimits)}, load ${span(loadLimits)}, " +
                (if (flkc != null) "FLKC ${flkc[0].size} wide, ${flkc.size} rows, min ${num(flkc.flatten().minOrNull())}" else "FLKC none: $why"),
            keep = true)
        val starts = { l: List<Double>? -> l?.let { listOf(0.0) + it } }
        return Result(
            romId = init.romId, cal = ax?.cal ?: fixed?.cal, timeMs = System.currentTimeMillis(), iam = iam,
            afStarts = starts(afLimits), afBanks = banks,
            rpmStarts = starts(rpmLimits), loadStarts = starts(loadLimits), flkc = flkc, flkcError = flkcError, missed = missed,
            axesError = axesError, canRefused = canRefused,
            transportError = TRANSPORT_ERROR_MSG.takeIf { transportFailure != null },
        )
    }
}
