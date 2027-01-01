package com.o2z.subidash.light.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.composables.icons.lucide.*
import androidx.compose.material3.TextButton
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.o2z.subidash.light.data.DtcCheck
import com.o2z.subidash.light.data.DtcHistory
import com.o2z.subidash.light.data.DtcKind
import com.o2z.subidash.light.data.LinkState
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.service.EcuLink
import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmTrace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit
import org.json.JSONArray

/** One SSM2 trouble code: a bit in the "current" (tmp) and "memorized" (mem) status bytes. */
data class DtcDef(val code: String, val desc: String, val tmpAddr: Int, val memAddr: Int, val bit: Int, val descRu: String = "")

data class DtcHit(val def: DtcDef, val current: Boolean, val memorized: Boolean)

/** Runs a direct Mode 04 call against one published OBD session with a bounded, monotonic budget. */
internal suspend fun directObdClearWithDeadline(
    timeoutMs: Long = 30_000L,
    mutex: kotlinx.coroutines.sync.Mutex,
    expected: com.o2z.subidash.light.ssm.Obd2,
    current: () -> com.o2z.subidash.light.ssm.Obd2?,
    beforeWrite: (com.o2z.subidash.light.ssm.Obd2) -> Unit,
    clear: (com.o2z.subidash.light.ssm.Obd2) -> Boolean?,
    onClearStarted: () -> Unit,
): DtcClearOutcome {
    require(timeoutMs > 0L)
    val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
    var clearStarted = false
    val result = withTimeoutOrNull(timeoutMs) {
        mutex.withLock {
            currentCoroutineContext().ensureActive()
            if (deadlineNanos - System.nanoTime() <= 0L) return@withLock null
            val active = current()
            if (active !== expected) return@withLock null
            try {
                beforeWrite(active)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A failed final safety read is fail-closed: do not enter the destructive request.
                return@withLock null
            }
            currentCoroutineContext().ensureActive()
            if (deadlineNanos - System.nanoTime() <= 0L) return@withLock null
            clearStarted = true
            onClearStarted()
            val accepted = clear(active)
            currentCoroutineContext().ensureActive()
            if (deadlineNanos - System.nanoTime() <= 0L) null else accepted
        }
    }
    return when {
        clearStarted && result != true -> DtcClearOutcome.UNKNOWN
        result == true -> DtcClearOutcome.ACCEPTED
        else -> DtcClearOutcome.NOT_SENT
    }
}

internal data class DtcScan(
    val hits: List<DtcHit>,
    val checks: List<DtcCheck>,
    val count: Int = hits.size,
    val partial: Boolean = false,
)

object DtcRepo {
    private val cache = HashMap<String, List<DtcDef>>()

    private fun sameInit(current: EcuInit?, expected: EcuInit): Boolean =
        current != null && current.ssmId.equals(expected.ssmId, ignoreCase = true) &&
            current.romId.equals(expected.romId, ignoreCase = true) &&
            current.capabilities.contentEquals(expected.capabilities)

    private fun activeInit(dest: Int): EcuInit? =
        if (dest == SsmClient.TCU) Repo.tcuInit.value else Repo.ecuInit.value

    /** Memory is short: the code tables go (read from the assets at the next use); the bytes held, roughly, come back. */
    fun trimCache(): Long = synchronized(cache) {
        val n = cache.values.sumOf { l -> l.sumOf { 48L + 2L * (it.code.length + it.desc.length + it.descRu.length) } }
        cache.clear(); n
    }

    /** Reads a big JSON the first time: off the main thread. */
    fun load(ctx: Context, asset: String): List<DtcDef> = synchronized(cache) { cache.getOrPut(asset) {
        val text = runCatching { ctx.assets.open(asset).bufferedReader().readText() }.getOrNull() ?: "[]"
        val arr = JSONArray(text)
        val out = ArrayList<DtcDef>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out += DtcDef(
                code = o.getString("code"),
                desc = o.optString("desc"),
                tmpAddr = o.getString("tmp").removePrefix("0x").toInt(16),
                memAddr = o.getString("mem").removePrefix("0x").toInt(16),
                bit = o.getInt("bit"),
                descRu = o.optString("ru").also { com.o2z.subidash.light.data.I18n.learn(it, o.optString("desc")) },
            )
        }
        out
    } }

    @Volatile private var hints: Map<String, String>? = null

    /**
     * What to check first for [code] (assets/dtc_hints.json): Subaru specifics from the service manuals, TSBs and
     * forums, otherwise plain OBD-II logic. 2-digit codes mean different things on the engine and the
     * transmission unit, so the key is the unit too: "ECU" for P-codes, "ECU2" / "TCU" for the 2-digit ones.
     */
    fun hint(ctx: Context, code: String, tcu: Boolean, twoDigit: Boolean): String? {
        val m = hints ?: synchronized(this) {
            hints ?: runCatching {
                val a = org.json.JSONObject(ctx.assets.open("dtc_hints.json").bufferedReader().readText()).getJSONArray("hints")
                (0 until a.length()).associate { i -> a.getJSONObject(i).let { "${it.getString("unit")}/${it.getString("code")}" to it.getString("ru") } }
            }.getOrDefault(emptyMap()).also { hints = it }
        }
        val unit = if (!twoDigit) "ECU" else if (tcu) "TCU" else "ECU2"
        // a removed catalyst («Доработки машины») explains its own codes
        return if (unit == "ECU") Repo.settings.carMods.dtcHint(code, m["$unit/$code"]) else m["$unit/$code"]
    }

    /** Every OBD-II-style code (engine and transmission share it); also the descriptions for plain OBD-II. */
    fun ecuDefs(ctx: Context) = load(ctx, "ssm_dtc.json")

    /**
     * The codes [init]'s unit keeps, picked like FreeSSM (SSMFlagbyteDefinitionsInterface::setupDiagnosticCodes),
     * the same way for the engine and the transmission: flag byte 37 bit 7 = Subaru 2-digit codes at 0x8E–0x97 /
     * 0xA4–0xAD; otherwise OBD-II codes, each block only when its flag bit says the unit has it. Reading a block
     * the unit does not have returns ordinary RAM: codes "in memory" with the check engine lamp off that never clear.
     */
    fun defs(ctx: Context, init: EcuInit): List<DtcDef> =
        if (init.supports(37, 7)) load(ctx, "ssm_dtc_2digit.json")
        else ecuDefs(ctx).filter { d -> obdBlockFlags(d.tmpAddr).any { (b, bit) -> init.supports(b, bit) } }

    /** Flag bits (in [EcuInit.supports] numbering) that enable the OBD-II code block holding [tmp]. */
    private fun obdBlockFlags(tmp: Int): List<Pair<Int, Int>> = when (tmp) {
        in 0x8E..0xAD -> listOf(37 to 4, 37 to 6)
        in 0xF0..0xF3 -> listOf(36 to 0)
        in 0x123..0x12A -> listOf(47 to 7)
        in 0x150..0x154 -> listOf(47 to 6)
        in 0x160..0x164 -> listOf(47 to 5)
        in 0x174..0x17A -> listOf(47 to 4)
        in 0x1C1..0x1C6, in 0x20A..0x20D -> listOf(58 to 6)
        in 0x263..0x267 -> listOf(58 to 5)
        // blocks only RomRaider lists (0x2A6–0x2A9, 0x2B6): newest CAN ECUs, assumed to come with the 0x263 block
        else -> listOf(58 to 5)
    }

    /**
     * Reads every status byte the table refers to (in chunks) and returns the set bits. A set bit no definition
     * explains is shown as "???" with its address, like FreeSSM does: better a question than a silent miss.
     */
    internal suspend fun read(
        defs: List<DtcDef>,
        dest: Int,
        expectedClient: SsmClient,
        expectedInit: EcuInit,
        currentOnly: Boolean = false,
    ): DtcScan? {
        val sessionIsCurrent = { EcuLink.client === expectedClient && sameInit(activeInit(dest), expectedInit) }
        if (defs.isEmpty()) return if (sessionIsCurrent()) DtcScan(emptyList(), emptyList()) else null
        val chunks = statusChunks(defs, currentOnly)
        val responses = EcuLink.readSsmBatch(expectedClient, chunks.map { it.toIntArray() }, dest, sessionIsCurrent) ?: return null
        return decodeSsm(defs, dest, currentOnly, responses)
    }

    private fun statusChunks(defs: List<DtcDef>, currentOnly: Boolean) =
        (defs.map { it.tmpAddr } + if (currentOnly) emptyList() else defs.map { it.memAddr }).distinct().sorted().chunked(30)

    internal fun decodeSsm(defs: List<DtcDef>, dest: Int, currentOnly: Boolean, responses: List<ByteArray>): DtcScan? {
        val chunks = statusChunks(defs, currentOnly)
        if (chunks.isEmpty() || chunks.size != responses.size) return null
        val values = HashMap<Int, Int>()
        for ((chunk, raw) in chunks.zip(responses)) {
            if (raw.size != chunk.size) return null
            chunk.forEachIndexed { i, a -> values[a] = raw[i].toInt() and 0xFF }
        }
        // 0xFF = address not implemented by this unit (returns junk), ignore it
        fun bits(a: Int) = values[a]?.takeIf { it != 0xFF } ?: 0
        val known = defs.mapNotNull { def ->
            val cur = bits(def.tmpAddr) shr def.bit and 1 == 1
            val mem = !currentOnly && bits(def.memAddr) shr def.bit and 1 == 1
            if (cur || mem) DtcHit(def, cur, mem) else null
        }
        val defined = defs.flatMap { listOf(it.tmpAddr to it.bit, it.memAddr to it.bit) }.toSet()
        val pairs = defs.map { it.tmpAddr to it.memAddr }.distinct()
        val unknown = pairs.filter { it.first != 0xA2 }.flatMap { (tmp, mem) -> // 0xA2/0xC2: bits FreeSSM ignores
            (0..7).mapNotNull { bit ->
                val cur = bits(tmp) shr bit and 1 == 1 && (tmp to bit) !in defined
                val stored = !currentOnly && bits(mem) shr bit and 1 == 1 && (mem to bit) !in defined
                if (!cur && !stored) null
                else DtcHit(DtcDef("???", "Unknown code: 0x%02X/0x%02X bit %d".format(tmp, mem, bit), tmp, mem, bit,
                    "Код без описания в таблице: 0x%02X/0x%02X, бит %d".format(tmp, mem, bit)), cur, stored)
            }
        }
        val hits = known + unknown
        val tcu = dest == SsmClient.TCU
        fun bank(memory: Boolean): DtcCheck {
            val kind = if (tcu) {
                if (memory) DtcKind.TCU_MEMORY else DtcKind.TCU_CURRENT
            } else if (memory) DtcKind.ECU_MEMORY else DtcKind.ECU_CURRENT
            fun addr(d: DtcDef) = if (memory) d.memAddr else d.tmpAddr
            fun unknownId(addr: Int, bit: Int) = "0x" + addr.toString(16).uppercase() + "." + bit
            val codes = hits.filter { if (memory) it.memorized else it.current }.mapTo(mutableSetOf()) {
                val d = it.def
                if (d.code == "???") unknownId(addr(d), d.bit) else d.code
            }
            // A missing/unsupported byte must not resolve its codes, even if the other bytes are valid.
            val checked = defs.groupBy { it.code }.filterValues { group -> group.all { values[addr(it)] != 0xff } }.keys.toMutableSet()
            for ((tmp, mem) in pairs) {
                val address = if (memory) mem else tmp
                if (tmp == 0xA2 || values[address] == 0xff) continue
                for (bit in 0..7) if ((address to bit) !in defined) checked += unknownId(address, bit)
            }
            return DtcCheck(kind, codes, checked)
        }
        val checks = if (currentOnly) listOf(bank(false)) else listOf(bank(false), bank(true))
        val count = com.o2z.subidash.light.service.currentCodes(defs.map { it.tmpAddr to it.bit }, values)
        return DtcScan(hits, checks, count, partial = values.containsValue(0xff))
    }

    @Volatile private var generic: com.o2z.subidash.light.ssm.GenericDtc? = null

    /** The standard codes' descriptions (assets/obd_dtc_ru.json), read once. */
    fun generic(ctx: Context): com.o2z.subidash.light.ssm.GenericDtc = generic ?: synchronized(this) {
        generic ?: com.o2z.subidash.light.ssm.GenericDtc(
            runCatching { ctx.assets.open("obd_dtc_ru.json").bufferedReader().use { it.readText() } }.getOrDefault("{}"),
        ).also { generic = it }
    }

    /** The make by the VIN the ECU gave (null when there is none or the tables don't know it). */
    fun make(ctx: Context): com.o2z.subidash.light.data.Brand? = Repo.vin.value?.takeIf { it.isNotEmpty() }
        ?.let { runCatching { com.o2z.subidash.light.data.Brands.get(ctx).makeFromVin(it) }.getOrNull() }

    /**
     * A description for a standard OBD-II code: Subaru's table first for a Subaru, then the standard (SAE J2012) one;
     * a make's own code (P1xxx…) says whose it is instead of a guess. Subaru's table also fills a standard code the
     * standard table lacks: the standard codes mean the same on every make.
     */
    fun obdDef(ctx: Context, code: String, make: com.o2z.subidash.light.data.Brand?): DtcDef {
        val ssm = ecuDefs(ctx).associate { it.code to (it.desc to it.descRu) }
        val subaru = make?.slug == com.o2z.subidash.light.data.Brands.SUBARU
        val t = generic(ctx).describe(code, if (subaru) ssm else null, make?.name)
        if (!t.known && !com.o2z.subidash.light.ssm.GenericDtc.isManufacturer(code)) ssm[code]?.let { (en, ru) -> return DtcDef(code, en, 0, 0, 0, ru) }
        com.o2z.subidash.light.data.I18n.learn(t.ru, t.en)
        return DtcDef(code, t.en, 0, 0, 0, t.ru)
    }

    /**
     * Standard OBD-II codes (when the car is read without SSM): stored ones count as current and memorized,
     * pending ones as current only.
     */
    internal suspend fun readObd(ctx: Context, expected: com.o2z.subidash.light.ssm.Obd2): DtcScan? {
        val (stored, pending) = withObd(expected) { it.readDtcs() } ?: return null
        val make = make(ctx)
        val hits = stored.map { DtcHit(obdDef(ctx, it, make), current = true, memorized = true) } +
            (pending.orEmpty() - stored.toSet()).map { DtcHit(obdDef(ctx, it, make), current = true, memorized = false) }
        val checks = listOfNotNull(DtcCheck(DtcKind.OBD_STORED, stored.toSet()), pending?.let { DtcCheck(DtcKind.OBD_PENDING, it.toSet()) })
        return DtcScan(hits, checks, partial = pending == null)
    }

    /** What else OBD-II tells about the codes: readiness, the freeze frame of the first stored code, the unit's ids. */
    data class ObdDiag(
        val readiness: com.o2z.subidash.light.ssm.ObdPids.Readiness?,
        val freeze: com.o2z.subidash.light.ssm.Obd2.FreezeFrame?,
        val info: com.o2z.subidash.light.ssm.Obd2.VehicleInfo?,
    )

    suspend fun readObdDiag(): ObdDiag? {
        val r = withObd { it.readiness() }
        val f = withObd { it.freezeFrame() }
        val i = withObd { it.vehicleInfo() }
        i?.let { com.o2z.subidash.light.ssm.Obd2.ecuLine(it.ecuName, it.calIds.firstOrNull()) }?.let { Repo.obdEcu.value = it }
        return if (r == null && f == null && i == null) null else ObdDiag(r, f, i)
    }

    /** Mode 06: slow on the K-line (a request per test), so only on a tap. */
    suspend fun readObdTests(): List<com.o2z.subidash.light.ssm.ObdPids.TestResult>? = withObd { it.testResults() }

    /** Standard OBD Mode 04 is also single-flight and tied to the exact published OBD session. */
    suspend fun clearObd(
        onPhase: (DtcClearRequestPhase) -> Unit = {},
        beforeWrite: (com.o2z.subidash.light.ssm.Obd2) -> Unit,
    ): DtcClearOutcome {
        val request = kotlinx.coroutines.CompletableDeferred<DtcClearOutcome>()
        if (!EcuLink.queueDirectObdClearRequest(request, beforeWrite)) {
            onPhase(DtcClearRequestPhase.UNKNOWN)
            return DtcClearOutcome.NOT_SENT
        }
        var outcome = DtcClearOutcome.NOT_SENT
        return try {
            onPhase(DtcClearRequestPhase.QUEUED)
            val expectedObd = EcuLink.claimDirectObdClearRequest(request)
            if (expectedObd == null) {
                onPhase(DtcClearRequestPhase.UNKNOWN)
                return request.await()
            }
            onPhase(DtcClearRequestPhase.EXECUTING)
            val queued = EcuLink.executeObdTransaction(
                kind = com.o2z.subidash.light.service.EcuCommandKind.MODE04,
                timeoutMs = 60_000L,
                expectedObd = expectedObd,
            ) {
                // The final safety callback performs a fresh PID read, so entering it is the first transport boundary.
                markTransportStarted()
                directObdClearWithDeadline(
                    mutex = EcuLink.mutex,
                    expected = expectedObd,
                    current = { EcuLink.obd },
                    beforeWrite = EcuLink.clearRequestBeforeWrite(request) ?: beforeWrite,
                    clear = { obd -> com.o2z.subidash.light.service.runCatchingExceptCancellation { obd.clearDtcs() }.getOrNull() },
                    onClearStarted = { outcome = DtcClearOutcome.UNKNOWN },
                )
            }
            outcome = when (queued) {
                is com.o2z.subidash.light.service.EcuCommandResult.Completed -> queued.value
                com.o2z.subidash.light.service.EcuCommandResult.NotSent -> DtcClearOutcome.NOT_SENT
                is com.o2z.subidash.light.service.EcuCommandResult.OutcomeUnknown -> DtcClearOutcome.UNKNOWN
                is com.o2z.subidash.light.service.EcuCommandResult.Failed -> throw queued.cause
            }
            onPhase(if (outcome == DtcClearOutcome.ACCEPTED) DtcClearRequestPhase.COMPLETED else DtcClearRequestPhase.UNKNOWN)
            outcome
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            onPhase(DtcClearRequestPhase.UNKNOWN)
            throw cancelled
        } finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                EcuLink.completeClearRequest(request, outcome)
                EcuLink.abandonQueuedClearRequest(request)
            }
        }
    }

    /**
     * The usual scanner's clear: OBD-II mode 04, the codes only. Over SSM the service owns the hand-off and may already
     * have started the operation when our deadline expires. In that case the result is unknown, never a refusal.
     */
    suspend fun clearCodes(
        onPhase: (DtcClearRequestPhase) -> Unit = {},
        beforeWrite: (com.o2z.subidash.light.ssm.Obd2) -> Unit,
    ): DtcClearOutcome {
        if (Repo.obdMode.value) {
            return clearObd(onPhase, beforeWrite)
        }
        val req = kotlinx.coroutines.CompletableDeferred<DtcClearOutcome>()
        if (!EcuLink.queueClearRequest(req, beforeWrite)) {
            onPhase(DtcClearRequestPhase.UNKNOWN)
            return DtcClearOutcome.NOT_SENT
        }
        var lastPhase: DtcClearRequestPhase? = null
        fun reportPhase(phase: DtcClearRequestPhase) {
            if (lastPhase != phase) {
                lastPhase = phase
                onPhase(phase)
            }
        }
        return try {
            reportPhase(DtcClearRequestPhase.QUEUED)
            val completed = kotlinx.coroutines.withTimeoutOrNull(30_000) {
                while (!req.isCompleted) {
                    reportPhase(when (EcuLink.clearRequestPhase(req)) {
                        com.o2z.subidash.light.service.Mode04RequestSlot.Phase.QUEUED -> DtcClearRequestPhase.QUEUED
                        com.o2z.subidash.light.service.Mode04RequestSlot.Phase.EXECUTING -> DtcClearRequestPhase.EXECUTING
                        com.o2z.subidash.light.service.Mode04RequestSlot.Phase.IDLE -> DtcClearRequestPhase.UNKNOWN
                    })
                    kotlinx.coroutines.delay(100)
                }
                req.await()
            }
            if (completed == null) {
                reportPhase(DtcClearRequestPhase.UNKNOWN)
                val withdrawn = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    EcuLink.abandonQueuedClearRequest(req)
                }
                if (withdrawn) DtcClearOutcome.NOT_SENT else DtcClearOutcome.UNKNOWN
            } else {
                reportPhase(if (completed == DtcClearOutcome.ACCEPTED) DtcClearRequestPhase.COMPLETED else DtcClearRequestPhase.UNKNOWN)
                completed
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            // The service may have claimed the request already. Cancellation stops waiting, not the service-owned work.
            reportPhase(DtcClearRequestPhase.UNKNOWN)
            throw cancelled
        } finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                EcuLink.abandonQueuedClearRequest(req)
            }
        }
    }

    private suspend fun <T> withObd(
        expected: com.o2z.subidash.light.ssm.Obd2? = null,
        block: (com.o2z.subidash.light.ssm.Obd2) -> T,
    ): T? {
        val obd = EcuLink.obd ?: return null
        if (expected != null && obd !== expected) return null
        return when (val result = EcuLink.executeObdCommandResult(
            kind = com.o2z.subidash.light.service.EcuCommandKind.READ,
            expectedObd = obd,
        ) {
            markTransportStarted()
            com.o2z.subidash.light.service.runCatchingExceptCancellation { block(obd) }.getOrNull()
        }) {
            is com.o2z.subidash.light.service.EcuCommandResult.Completed -> result.value
            com.o2z.subidash.light.service.EcuCommandResult.NotSent,
            is com.o2z.subidash.light.service.EcuCommandResult.OutcomeUnknown,
            is com.o2z.subidash.light.service.EcuCommandResult.Failed -> null
        }
    }

    /**
     * Only the "current" bytes of [defs], for the check-engine icon: half of what a read by hand asks. Null with no answer.
     */
    internal suspend fun readCurrent(
        defs: List<DtcDef>,
        dest: Int,
        expectedClient: SsmClient,
        expectedInit: EcuInit,
    ): DtcScan? = read(defs, dest, expectedClient, expectedInit, currentOnly = true)

    /**
     * SSM2 "clear memory" (FreeSSM's level 1): write 0x40 to 0x000060; the unit echoes the byte it took. It clears the
     * codes and the adjustments, on the engine unit its learned values too; the transmission's learned shift values go
     * only with level 2 (see TcuReset). The codes are gone only after the ignition has been off for a few seconds
     * (FreeSSM asks for the same).
     */
    suspend fun clear(dest: Int, beforeWrite: () -> Unit): DtcClearOutcome {
        val expectedClient = EcuLink.client ?: return DtcClearOutcome.NOT_SENT
        val queued = EcuLink.executeSsmCommand(
            kind = com.o2z.subidash.light.service.EcuCommandKind.WRITE,
            expectedClient = expectedClient,
        ) { client ->
            beforeWrite()
            markTransportStarted()
            dtcClearOutcome(
                client.writeDetailed(
                    com.o2z.subidash.light.ssm.TcuReset.ADDR,
                    com.o2z.subidash.light.ssm.TcuReset.CLEAR_MEMORY,
                    dest,
                ),
            )
        }
        return when (queued) {
            is com.o2z.subidash.light.service.EcuCommandResult.Completed -> queued.value
            com.o2z.subidash.light.service.EcuCommandResult.NotSent -> DtcClearOutcome.NOT_SENT
            is com.o2z.subidash.light.service.EcuCommandResult.OutcomeUnknown -> DtcClearOutcome.UNKNOWN
            is com.o2z.subidash.light.service.EcuCommandResult.Failed -> throw queued.cause
        }
    }
}

@Composable
fun DtcScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val link by Repo.link.collectAsStateWithLifecycle()
    val ecuInit by Repo.ecuInit.collectAsStateWithLifecycle()
    val tcuInit by Repo.tcuInit.collectAsStateWithLifecycle()
    val liveState by Repo.live.collectAsStateWithLifecycle()
    val tcuState by Repo.tcu.collectAsStateWithLifecycle()
    val obdMode by Repo.obdMode.collectAsStateWithLifecycle()
    val vin by Repo.vin.collectAsStateWithLifecycle()
    val demo by Repo.demoOn.collectAsStateWithLifecycle()
    var unitTcu by remember { mutableStateOf(false) }
    var history by remember(vin, link, obdMode, demo) { mutableStateOf(false) }
    var includeVinInReport by remember { mutableStateOf(false) }
    var reportStatus by remember { mutableStateOf("") }
    // another make: no Subaru transmission unit to ask, no SSM ids to show
    val other by com.o2z.subidash.light.data.CarKind.other.collectAsStateWithLifecycle()
    if ((obdMode || other) && unitTcu) unitTcu = false
    val init = if (unitTcu) tcuInit else ecuInit
    val dest = if (unitTcu) SsmClient.TCU else SsmClient.ECU
    fun tableOf() = init?.let { DtcRepo.defs(ctx, it) } ?: emptyList()
    val defs by androidx.compose.runtime.produceState(emptyList<DtcDef>(), init, unitTcu) { value = withContext(Dispatchers.IO) { tableOf() } }
    // the hints' JSON once, before a list of codes wants it line by line
    var hintsRead by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { DtcRepo.hint(ctx, "", false, false) }
        hintsRead = true
    }
    var hits by remember { mutableStateOf<List<DtcHit>?>(null) }
    var status by remember { mutableStateOf("Нажмите «Прочитать ошибки»") }
    var busy by remember { mutableStateOf(false) }
    var testsBusy by remember { mutableStateOf(false) }
    var readGeneration by remember { mutableStateOf(0) }
    var contextReady by remember { mutableStateOf(false) }
    val reset = remember { ResetDtcUseCase() }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmCodes by remember { mutableStateOf(false) }
    var confirmTcuParked by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(
        confirmClear, unitTcu, liveState.speedKmh, liveState.rpm, tcuState?.range, link,
        tcuInit?.romId, tcuInit?.ssmId,
    ) {
        if (confirmClear && unitTcu) confirmTcuParked = false
    }
    var diag by remember { mutableStateOf<DtcRepo.ObdDiag?>(null) }
    var tests by remember { mutableStateOf<List<com.o2z.subidash.light.ssm.ObdPids.TestResult>?>(null) }
    var testsStatus by remember { mutableStateOf("") }

    // A reconnect, ROM change or OBD/SSM mode switch invalidates any cached DTC/Mode 06 snapshot.
    androidx.compose.runtime.LaunchedEffect(link, ecuInit?.romId, ecuInit?.ssmId, tcuInit?.romId, tcuInit?.ssmId, obdMode, vin) {
        if (contextReady) {
            readGeneration++
            busy = false; testsBusy = false; hits = null; diag = null; tests = null; testsStatus = ""
            includeVinInReport = false; reportStatus = ""; status = "Нажмите «Прочитать ошибки»"
        }
        contextReady = true
    }

    fun readNow() {
        if (busy) return
        history = false
        val generation = ++readGeneration
        val readingUnitTcu = unitTcu
        val readingObdMode = obdMode
        val readingInit = init
        val readingDest = dest
        val readingClient = EcuLink.client
        val readingObd = EcuLink.obd
        val readingVin = vin
        reportStatus = ""
        includeVinInReport = false
        diag = null
        tests = null
        testsStatus = ""
        testsBusy = false
        hits = null
        // a sports ECU keeps its codes to its own software: say how many it reports, nothing to read here
        if (com.o2z.subidash.light.data.CanEcu.active) {
            val n = com.o2z.subidash.light.data.CanEcu.values()["${com.o2z.subidash.light.data.CanEcu.PREFIX}FAULTS"]?.toInt()
            // the code itself only when the tuner put Link's «Fault Code» into a stream and it is set up as an own value
            val code = com.o2z.subidash.light.data.CanEcu.role("fault")?.toInt()?.takeIf { it > 0 }
            hits = emptyList()
            status = when {
                code != null -> "ЭБУ Link: код ошибки $code (что он значит, смотрите в PCLink или справке Link)" + (n?.takeIf { it > 1 }?.let { ". Всего ошибок: $it" } ?: "")
                n == null -> "ЭБУ Link: число ошибок в этом потоке не передаётся, коды читаются в PCLink"
                n == 0 -> "ЭБУ Link: ошибок нет"
                else -> "ЭБУ Link: ошибок $n. Сами коды Link в поток для дашбордов не кладёт: добавьте в свой поток параметр Fault Code " +
                    "и заведите его в «Своих значениях из CAN» с ролью «Код ошибки Link», или смотрите их в PCLink"
            }
            return
        }
        busy = true; status = "Чтение…"
        scope.launch {
            try {
                // Capture the selected unit before I/O; never label a late result with a different unit's ROM.
                val readDefs = withContext(Dispatchers.IO) { readingInit?.let { DtcRepo.defs(ctx, it) } ?: emptyList() }
                val started = System.currentTimeMillis()
                val km = if (readingObdMode) readingObd?.scanOdometerKm() else null
                val scan = withContext(Dispatchers.IO) {
                    if (readingObdMode) readingObd?.let { DtcRepo.readObd(ctx, it) }
                    else if (readingInit != null) readingClient?.let { DtcRepo.read(readDefs, readingDest, it, readingInit) }
                    else null
                }
                if (generation != readGeneration) return@launch
                val session = if (readingObdMode) readingObd else readingClient
                fun current() = readingVin == Repo.vin.value && if (readingObdMode) EcuLink.obd === readingObd
                    else EcuLink.client === readingClient && (if (readingUnitTcu) Repo.tcuInit.value else Repo.ecuInit.value) === readingInit
                if (!current()) return@launch
                val r = scan?.hits
                hits = r
                if (scan != null && session != null) {
                    withContext(Dispatchers.IO) {
                        if (current()) runCatching { DtcHistory.record(ctx, readingVin, session, scan.checks, started, km) }
                            .onFailure { SsmTrace.log("DTC history unavailable") }
                    }
                    if (generation != readGeneration || !current()) return@launch
                }
                // Readiness/freeze-frame are part of the same snapshot, but a refresh invalidates this generation.
                if (readingObdMode && r != null) {
                    val d = withContext(Dispatchers.IO) { DtcRepo.readObdDiag() }
                    if (generation != readGeneration || !current()) return@launch
                    diag = d
                }
                status = when {
                    r == null -> "Не удалось прочитать (нет связи с ЭБУ)"
                    !readingObdMode && readingInit == null -> if (readingUnitTcu) "Блок АКПП не ответил" else "Нет связи с ЭБУ"
                    !readingObdMode && readDefs.isEmpty() -> "Блок не сообщает, где хранит коды ошибок"
                    scan.partial -> "Чтение неполное. Найдено: ${r.size}"
                    r.isEmpty() -> "Ошибок нет"
                    else -> "Найдено: ${r.size}"
                }
            } catch (e: CancellationException) {
                throw e // the screen was left: not a failed read
            } catch (e: Throwable) {
                if (generation == readGeneration) {
                    SsmTrace.log("DTC read failed: ${e.javaClass.simpleName}")
                    status = com.o2z.subidash.light.data.Failure.text(e, "Не удалось прочитать")
                }
            } finally {
                if (generation == readGeneration) busy = false
            }
        }
    }

    fun reportText(): String {
        val snapshot = hits.orEmpty()
        val reportVin = vin.ifBlank { diag?.info?.vin.orEmpty() }
        val hints = snapshot.associate { hit ->
            val twoDigit = !hit.def.code.startsWith("P") && !hit.def.code.startsWith("U") && !hit.def.code.startsWith("C") && !hit.def.code.startsWith("B")
            hit.def.code to if (hintsRead) DtcRepo.hint(ctx, hit.def.code, unitTcu, twoDigit) else null
        }
        return DtcReport.format(
            source = when { com.o2z.subidash.light.data.CanEcu.active -> "Link CAN"; obdMode -> "OBD-II"; else -> "SSM" },
            unit = if (unitTcu) "АКПП" else "Двигатель",
            status = status,
            hits = snapshot,
            romId = init?.romId,
            ssmId = init?.ssmId,
            vin = reportVin,
            includeVin = includeVinInReport,
            diag = diag,
            tests = tests,
            testsStatus = testsStatus,
            hints = hints,
        )
    }

    fun saveReport() {
        val report = reportText()
        scope.launch {
            reportStatus = "Сохраняю отчёт…"
            val saved = withContext(Dispatchers.IO) { SsmTrace.saveToDownloads(ctx, report, "dtc") }
            reportStatus = saved ?: "Не удалось сохранить отчёт"
        }
    }

    fun shareReport() {
        val report = reportText()
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "SubiDash Light — отчёт DTC")
            putExtra(Intent.EXTRA_TEXT, report)
        }
        runCatching {
            ctx.startActivity(Intent.createChooser(send, "Поделиться отчётом").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { reportStatus = "Не удалось открыть меню отправки отчёта" }
    }

    // the transmission's column has the adaptation reset under its codes: scrolls on a lower screen than the engine's
    ScrollWhenLow(if (unitTcu) 640.dp else 500.dp) {
    Row(Modifier.fillMaxSize()) {
        Panel(Modifier.width(if (LocalCar.current.small) 390.dp else 320.dp).fillMaxHeight()) {
            var manual by remember { mutableStateOf(false) }
            PanelTitle(Lucide.TriangleAlert, "Коды ошибок") {
                Box(
                    Modifier.clip(RoundedCornerShape(8.dp)).background(C.CardHi).clickable { manual = true }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                ) { T("Без сканера", 11.sp, C.Sub) }
            }
            if (manual) InfoTexts.byKey["dtc.manual"]?.let { InfoDialog("Коды без сканера", it) { manual = false } }
            Spacer(Modifier.height(10.dp))
            if (!obdMode && !other) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Двигатель", !unitTcu, {
                    readGeneration++; testsBusy = false; unitTcu = false; includeVinInReport = false; reportStatus = ""
                    diag = null; tests = null; testsStatus = ""; hits = null; status = "Нажмите «Прочитать ошибки»"
                }, modifier = Modifier.weight(1f), enabled = !busy)
                Chip(com.o2z.subidash.light.data.I18n.pick("АКПП", "Gearbox"), unitTcu, {
                    if (!obdMode && !busy) {
                        readGeneration++; testsBusy = false; unitTcu = true; includeVinInReport = false; reportStatus = ""
                        diag = null; tests = null; testsStatus = ""; hits = null; status = "Нажмите «Прочитать ошибки»"
                    }
                }, modifier = Modifier.weight(1f), enabled = !busy && !obdMode)
            }
            Spacer(Modifier.height(12.dp))
            T("Связь: " + if (link == LinkState.CONNECTED) "есть" else "нет", 14.sp, if (link == LinkState.CONNECTED) C.Green else C.Orange)
            if (!other || init != null) {
                T("SSM ID: ${init?.ssmId ?: "—"}", 13.sp, C.Sub)
                T("ROM ID: ${init?.romId ?: "—"}", 13.sp, C.Sub)
            }
            init?.let { i -> com.o2z.subidash.light.ssm.EcuIds.car(ctx, i.romId)?.let { T(it, 13.sp, C.Sub) } }
            if (!unitTcu && vin.isNotEmpty()) T("VIN: $vin", 13.sp, C.Sub)
            // an empty line of the same height until the tables have said
            val vinMake by androidx.compose.runtime.produceState<String?>(if (vin.isNotEmpty()) "" else null, vin) {
                value = withContext(Dispatchers.IO) { DtcRepo.make(ctx)?.name }
            }
            if (obdMode) vinMake?.let { T(if (it.isEmpty()) " " else "Марка по VIN: $it", 13.sp, C.Sub) }
            if (obdMode) T("Режим OBD-II: стандартные коды, АКПП недоступна", 13.sp, C.Sub)
            else init?.let { current -> T(
                (if (current.supports(37, 7)) "Коды Subaru (2-значные)" else "Коды OBD-II") + ", в таблице: ${defs.size}", 13.sp, C.Sub,
            ) }
            Spacer(Modifier.height(20.dp))
            ActionButton("Прочитать ошибки", !busy) { readNow() }
            Spacer(Modifier.height(10.dp))
            // a Link's codes are cleared in PCLink: the Subaru clear command means nothing to it
            // «Сбросить ошибки»: OBD-II mode 04, as any scan tool does. Not on a Subaru unit by SSM: on it mode 04 resets the learned
            // values too (the owner's 2008 Legacy: IAM 1.00 → 0.50 after it), so there «Сброс ЭБУ» is the one honest button; on the gearbox
            // tab there is no such thing
            if (!unitTcu && (obdMode || other)) {
                ActionButton("Сбросить ошибки", !busy && !com.o2z.subidash.light.data.CanEcu.active) { confirmCodes = true }
                Spacer(Modifier.height(10.dp))
            }
            // «Сброс ЭБУ»: SSM's clear memory, the codes and the learned values with them; over OBD-II there is only the first
            if (!obdMode && !other) {
                ActionButton(if (unitTcu) "Сброс блока АКПП" else "Сброс ЭБУ", !busy && !com.o2z.subidash.light.data.CanEcu.active, danger = true) {
                    confirmTcuParked = false
                    confirmClear = true
                }
            }
            Spacer(Modifier.height(16.dp))
            T(status, 14.sp)
            if (hits != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { saveReport() }, enabled = !busy && !testsBusy) { T("Сохранить отчёт", 13.sp, C.Violet) }
                    TextButton(onClick = { shareReport() }, enabled = !busy && !testsBusy) { T("Поделиться", 13.sp, C.Violet) }
                }
                val reportVin = vin.ifBlank { diag?.info?.vin.orEmpty() }
                if (reportVin.isNotBlank()) SwitchRow(
                    "Добавить VIN в отчёт",
                    "По умолчанию VIN скрыт. Отчёт использует только уже прочитанные данные.",
                    includeVinInReport,
                ) { includeVinInReport = it }
                if (reportStatus.isNotBlank()) T(reportStatus, 11.sp, C.Sub)
            }
            if (unitTcu) {
                val tcuStatus by Repo.tcuStatus.collectAsStateWithLifecycle()
                if (tcuInit == null && tcuStatus.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    T(tcuStatus, 12.sp, C.Orange)
                }
                if (tcuState?.atfLamp == true || tcuState?.diagLamp == true) {
                    Spacer(Modifier.height(8.dp))
                    T("Лампа AT OIL TEMP горит. Горит постоянно — перегрев ATF. Мигает после пуска (16 вспышек) — блок " +
                        "АКПП записал неисправность: прочитайте ошибки здесь.", 12.sp, C.Orange)
                }
                if (tcuState?.fwdFuse == true) {
                    Spacer(Modifier.height(8.dp))
                    T("В держатель FWD вставлен предохранитель: блок АКПП отключил задний мост, на приборке горит лампа FWD. " +
                        "Это режим, а не неисправность, кода ошибки в памяти не будет.", 12.sp, C.Orange)
                }
                // FreeSSM's «Clear Memory 2», kept apart from the codes' own clear above
                TcuResetSection()
            }
            Spacer(Modifier.weight(1f))
            if (unitTcu) T("Сброс ошибок АКПП стирает коды и поправки (Adjustments), адаптации переключений, как и в FreeSSM, " +
                "сбрасываются отдельно. После сброса выключите зажигание на 5–10 с.", 11.sp, C.Sub)
            else T("Сброс стирает и адаптации ЭБУ (топливные коррекции, обучение детонации и холостого хода). После сброса выключите зажигание на 5–10 с.", 11.sp, C.Sub)
        }
        Spacer(Modifier.width(12.dp))
        Panel(Modifier.weight(1f).fillMaxHeight()) {
            if (!demo && !com.o2z.subidash.light.data.CanEcu.active) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Диагностика", !history, { history = false })
                    Chip("История", history, { history = true })
                }
                Spacer(Modifier.height(10.dp))
                if (history) {
                    val session = if (obdMode) EcuLink.obd else EcuLink.client
                    // Reset loaded rows and scroll position before showing another unit's history.
                    androidx.compose.runtime.key(vin, session, unitTcu) {
                        DtcHistoryView(vin, session, unitTcu)
                    }
                    return@Panel
                }
            }
            // no codes (not read yet, or none found): a plain message in the middle instead of a table header over
            // an empty panel
            val none = hits.isNullOrEmpty()
            if (none && !obdMode) {
                DtcEmpty(read = hits != null, busy = busy, status = status, modifier = Modifier.fillMaxSize())
                return@Panel
            }
            if (!none) HeaderRow(listOf("Код", "Описание", "Текущая", "В памяти"))
            LazyColumn {
                if (none) item { DtcEmpty(read = hits != null, busy = busy, status = status, modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp)) }
                items(hits ?: emptyList()) { h ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        T(h.def.code, 15.sp, C.Orange, FontWeight.Bold, Modifier.weight(0.6f))
                        Column(Modifier.weight(2.4f)) {
                            T(h.def.descRu.ifBlank { h.def.desc }, 14.sp)
                            if (h.def.descRu.isNotBlank() && !com.o2z.subidash.light.data.I18n.english) T(h.def.desc, 11.sp, C.Sub)
                            val twoDigit = !h.def.code.startsWith("P") && !h.def.code.startsWith("U") && !h.def.code.startsWith("C") && !h.def.code.startsWith("B")
                            if (hintsRead) DtcRepo.hint(ctx, h.def.code, unitTcu, twoDigit)?.let { T("Что проверить: $it", 12.sp, C.Violet) }
                            // the transmission unit's codes are Subaru's own: no standard details for them
                            if (!unitTcu && !twoDigit) ObdexDetails(h.def.code)
                        }
                        T(if (h.current) "да" else "—", 14.sp, if (h.current) C.Red else C.Sub, modifier = Modifier.weight(0.5f))
                        T(if (h.memorized) "да" else "—", 14.sp, modifier = Modifier.weight(0.5f))
                    }
                }
                if (obdMode) {
                    diag?.let { d -> item { ObdDiagView(d) } }
                    item {
                        Spacer(Modifier.height(14.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            T("Результаты бортовых тестов (режим 06)", 15.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Chip("Прочитать", false, {
                                val generation = readGeneration
                                testsBusy = true
                                testsStatus = "Чтение…"
                                scope.launch {
                                    try {
                                        val t = withContext(Dispatchers.IO) { DtcRepo.readObdTests() }
                                        if (generation != readGeneration) return@launch
                                        tests = t
                                        testsStatus = if (t == null) "Блок не отдаёт результаты тестов" else ""
                                    } catch (e: CancellationException) {
                                        throw e // the screen was left: not a failed read
                                    } catch (e: Throwable) {
                                        if (generation == readGeneration) {
                                            SsmTrace.log("Mode 06 read failed: ${e.javaClass.simpleName}")
                                            tests = null
                                            testsStatus = "Не удалось прочитать результаты тестов"
                                        }
                                    } finally {
                                        if (generation == readGeneration) testsBusy = false
                                    }
                                }
                            }, enabled = !busy && !testsBusy)
                        }
                        if (testsStatus.isNotEmpty()) T(testsStatus, 12.sp, C.Sub)
                    }
                    items(tests ?: emptyList()) { t ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            T(t.name, 12.sp, modifier = Modifier.weight(2.2f), maxLines = 2)
                            T(t.value, 12.sp, C.Text, FontWeight.SemiBold, Modifier.weight(0.9f), maxLines = 1)
                            T("${t.min} … ${t.max}", 11.sp, C.Sub, modifier = Modifier.weight(1.3f), maxLines = 1)
                            T(when (t.pass) { true -> "норма"; false -> "не прошёл"; null -> "—" }, 12.sp,
                                if (t.pass == false) C.Red else C.Green, modifier = Modifier.weight(0.7f))
                        }
                    }
                }
            }
        }
    }
    }

    if (confirmCodes) {
        CarAlertDialog(
            onDismissRequest = { confirmCodes = false },
            title = { Text("Сбросить ошибки?") },
            text = {
                Text(
                    "Будут стёрты коды ошибок и погаснет лампа Check Engine, как в обычном диагностическом приложении. " +
                        "Адаптации ЭБУ (топливные коррекции, обучение холостого хода) останутся. " +
                        (if (obdMode) "" else "На несколько секунд приложение перейдёт на стандартный OBD-II и вернётся к SSM: значения на экране на это время замрут. ") +
                        "Перед отправкой автомобиль должен стоять."
                )
            },
            confirmButton = {
                TextButton({
                    confirmCodes = false; busy = true; status = "Стираю коды…"
                    scope.launch {
                        try {
                            val outcome = reset.resetCodesOnly { phase ->
                                val message = when (phase) {
                                    DtcClearRequestPhase.QUEUED -> "Запрос на стирание поставлен в очередь…"
                                    DtcClearRequestPhase.EXECUTING -> "Сервис выполняет стирание кодов…"
                                    DtcClearRequestPhase.COMPLETED -> "Сервис завершил попытку стирания…"
                                    DtcClearRequestPhase.UNKNOWN -> "Результат стирания неизвестен…"
                                }
                                scope.launch { status = message }
                            }
                            hits = null
                            status = when (outcome) {
                                DtcClearOutcome.ACCEPTED -> "ЭБУ ответил на команду. Коды должны быть стёрты, адаптации не тронуты. Подождите, пока вернётся связь, и нажмите «Прочитать ошибки»: " +
                                    "если неисправность осталась, код появится снова."
                                DtcClearOutcome.REJECTED -> "ЭБУ явно отклонил команду стирания. Проверьте код отказа в журнале обмена."
                                DtcClearOutcome.NOT_SENT -> "Команда стирания не отправлена: адаптер или линия отказали до передачи команды."
                                DtcClearOutcome.UNKNOWN -> "Нет подтверждения: команда могла уже выполняться или завершиться без ответа. Результат неизвестен; не повторяйте сброс сразу — дождитесь связи и сначала прочитайте ошибки."
                            }
                        } catch (blocked: DtcResetBlockedException) {
                            status = blocked.reason
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("Сбросить") }
            },
            dismissButton = { TextButton({ confirmCodes = false }) { Text("Отмена") } },
        )
    }

    if (confirmClear) {
        CarAlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(if (unitTcu) "Сбросить блок АКПП?" else "Сбросить ЭБУ?") },
            text = {
                Column {
                    Text(
                        // FreeSSM's level 1 on the transmission: codes and adjustments, the learned values stay (ClearMemoryDlg)
                        if (unitTcu) "Блок АКПП сотрёт коды ошибок и вернёт к заводским поправки (Adjustments в FreeSSM), если их меняли. " +
                            "Адаптации переключений, по FreeSSM и инструкции Subaru, стирает только «Clear Memory 2»: кнопка «Сбросить адаптации АКПП». " +
                            "Для сброса установите селектор в P и включите стояночный тормоз."
                        else "ЭБУ сотрёт коды ошибок и сбросит адаптации (топливные коррекции, обучение холостого хода). Первые километры двигатель может работать чуть иначе, пока ЭБУ заново обучится. " +
                            "Перед сбросом заглушите двигатель, оставив зажигание включённым."
                    )
                    if (unitTcu) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = confirmTcuParked, onCheckedChange = { confirmTcuParked = it })
                            Text("Подтверждаю: селектор физически установлен в P, стояночный тормоз включён")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton({
                    confirmClear = false; busy = true; status = "Сброс…"
                    scope.launch {
                        try {
                            val engine = Repo.ecuInit.value
                            val ssmEngine = !Repo.obdMode.value && dest == SsmClient.ECU
                            val ok = reset.resetEcuAndCodes(dest, physicalParkConfirmed = confirmTcuParked)
                            if (ssmEngine && ok == DtcClearOutcome.ACCEPTED && engine != null &&
                                engine === Repo.ecuInit.value && !Repo.obdMode.value) {
                                com.o2z.subidash.light.service.RulesHost.recordEngineClear(ctx, engine.romId)
                            }
                            hits = null
                            status = when (ok) {
                                DtcClearOutcome.ACCEPTED -> "Блок подтвердил сброс. Теперь выключите зажигание минимум на 5–10 секунд, включите снова, " +
                                    "дождитесь связи и прочитайте ошибки: до этого коды могут ещё показываться."
                                DtcClearOutcome.REJECTED -> "Блок явно отклонил команду сброса. Проверьте код отказа в журнале обмена."
                                DtcClearOutcome.NOT_SENT -> "Команда сброса не отправлена: адаптер или линия отказали до передачи команды."
                                DtcClearOutcome.UNKNOWN -> "Подтверждение потеряно. Блок мог выполнить сброс, но результат неизвестен. Не повторяйте команду сразу; сначала переподключитесь и проверьте ошибки."
                            }
                        } catch (blocked: DtcResetBlockedException) {
                            status = blocked.reason
                        } finally {
                            busy = false
                        }
                    }
                }, enabled = !unitTcu || confirmTcuParked) { Text("Сбросить") }
            },
            dismissButton = { TextButton({ confirmClear = false }) { Text("Отмена") } },
        )
    }
}

/** The code table's place while it has no codes: not read yet ([read] false), reading, or read and clean. */
@Composable
private fun DtcEmpty(read: Boolean, busy: Boolean, status: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        // green only for a unit that answered and has no codes; no link or a Link ECU says why in the line below
        val clean = read && !busy && status.endsWith("ошибок нет", ignoreCase = true)
        Icon(
            if (clean) Lucide.CircleCheck else Lucide.ScanSearch, null,
            tint = if (clean) C.Green else C.Sub, modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.height(14.dp))
        T(
            when {
                busy -> "Чтение…"
                clean -> "Ошибок нет"
                read -> "Коды не получены"
                else -> "Коды ещё не прочитаны"
            },
            20.sp, weight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        T(
            when {
                busy -> "Спрашиваем блок, это несколько секунд"
                clean -> "Блок не хранит ни одного кода ошибки"
                read || !status.startsWith("Нажмите") -> status
                else -> "Нажмите «Прочитать ошибки» слева: найденные коды появятся здесь, с описанием и подсказкой, что проверить"
            },
            15.sp, C.Sub, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.widthIn(max = 460.dp),
        )
    }
}

/** OBD-II readiness (MIL, monitors), the freeze frame of the first stored code and what the engine unit says about itself. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ObdDiagView(d: DtcRepo.ObdDiag) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        d.readiness?.let { r ->
            T("Готовность систем самодиагностики", 15.sp, weight = FontWeight.SemiBold)
            T((if (r.mil) "«Чек» горит" else "«Чек» не горит") + ", кодов в памяти: ${r.dtcCount}" +
                if (r.notReady == 0) ", все тесты пройдены" else ", не готово: ${r.notReady}", 13.sp, if (r.mil) C.Orange else C.Sub)
            if (r.notReady > 0) T("Не готово бывает после сброса ошибок или отключения аккумулятора: тесты проходят сами за несколько " +
                "поездок разного характера (холодный пуск, трасса, холостой ход). Техосмотр с неготовыми системами могут не принять", 11.sp, C.Sub)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                r.monitors.forEach { m ->
                    Box(Modifier.clip(RoundedCornerShape(6.dp)).background(C.CardHi).padding(horizontal = 8.dp, vertical = 4.dp)) {
                        T((if (m.ready) "✓ " else "… ") + m.name, 12.sp, if (m.ready) C.Green else C.Orange)
                    }
                }
            }
        }
        d.freeze?.let { f ->
            Spacer(Modifier.height(12.dp))
            T("Стоп-кадр" + (f.dtc?.let { " (код $it)" } ?: ""), 15.sp, weight = FontWeight.SemiBold)
            if (f.dtc == null) T("ЭБУ не сохранил стоп-кадр", 12.sp, C.Sub)
            else T("Что показывали датчики в момент, когда записался код", 11.sp, C.Sub)
            f.values.forEach { (n, v) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    T(n, 12.sp, C.Sub, modifier = Modifier.weight(2f), maxLines = 1)
                    T(v, 12.sp, modifier = Modifier.weight(1f), maxLines = 1)
                }
            }
        }
        d.info?.let { i ->
            if (i.calIds.isEmpty() && i.cvns.isEmpty() && i.ecuName == null) return@let
            Spacer(Modifier.height(12.dp))
            T("Блок управления двигателем", 15.sp, weight = FontWeight.SemiBold)
            i.ecuName?.let { T("Название: $it", 12.sp, C.Sub) }
            if (i.calIds.isNotEmpty()) T("Калибровка (CALID): ${i.calIds.joinToString(", ")}", 12.sp, C.Sub)
            if (i.cvns.isNotEmpty()) T("Контрольная сумма (CVN): ${i.cvns.joinToString(", ")}", 12.sp, C.Sub)
        }
    }
}

