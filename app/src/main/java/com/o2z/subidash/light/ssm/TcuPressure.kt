package com.o2z.subidash.light.ssm

import android.content.Context
import com.o2z.subidash.light.ssm.TcuReset.Adjustment
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/** FreeSSM SSMFlagbyteDefinitions_en.cpp, transmission adjustments 26-1, A11020, 27-8 and 27-7.
 * The range signal is 22-1. A missing range bit cannot distinguish a parked car from missing data. */
internal object TcuPressure {
    const val TCU_AGE_MS = 2500L

    fun definitions(init: EcuInit?): List<Adjustment> {
        if (init == null || !init.ssmId.matches(Regex("[0-9A-F]{6}")) ||
            !init.romId.matches(Regex("[0-9A-F]{10}")) ||
            listOf(init.ssmId, init.romId).any { id -> id.all { it == '0' } || id.all { it == 'F' } }
        ) return emptyList()
        return TcuReset.adjustments(init).filter { it.addrLow in 0x72..0x7F && it.addrHigh == 0 }
    }

    fun value(a: Adjustment, raw: Int): String {
        val delta = raw - 100
        return when (a.addrLow) {
            0x72, 0x79 -> "$delta %"
            in 0x73..0x78, in 0x7A..0x7F -> "%.2f kgf".format(delta / 50.0)
            else -> error("Not a pressure adjustment")
        }
    }

    fun engineChannels(engine: EcuInit?, tcu: EcuInit?): Boolean =
        engine != null && tcu != null && engine.romId != tcu.romId &&
            engine.supports(8, 0) && engine.supports(9, 7)

    fun block(line: TcuReset.Line): String? = when {
        line.elm -> "Для поправок нужен KKL или OpenPort."
        else -> TcuReset.serviceBlock(line, requireClear = false)?.text
            ?: if (definitions(line.tcu).isEmpty()) "Блок не заявляет поддерживаемых поправок давления." else null
    }

    /** Pin both the session and a deep copy of the flags. Only values read at 0x18 can start an edit. */
    class Reading private constructor(
        val client: SsmClient, private val init: EcuInit, val fields: List<Adjustment>, val original: Map<Int, Int>,
    ) {
        val id = "${init.ssmId} · ${init.romId}"
        val hasParkSignal = init.supports(29, 0)
        private fun matches(other: EcuInit?) = other != null && other.ssmId == init.ssmId &&
            other.romId == init.romId && other.capabilities.contentEquals(init.capabilities)

        fun current(line: TcuReset.Line) = matches(line.tcu) && usable(client)
        fun previous(store: Archive): TcuAdjustmentSnapshot? = store.load(init)?.takeIf {
            it.matches(init) && it.addresses == fields.map { a -> a.addrLow } && valid(fields, it.values)
        }

        fun review(target: Map<Int, Int>): Edit? {
            val proposed = target.toMap()
            if (!hasParkSignal || proposed.keys != original.keys || !valid(fields, fields.map { proposed.getValue(it.addrLow) }))
                return null
            val changes = fields.filter { original[it.addrLow] != proposed[it.addrLow] }
            return if (changes.isEmpty()) null else Edit(this, changes.associateWith { proposed.getValue(it.addrLow) })
        }

        fun snapshot() = TcuAdjustmentSnapshot(init.ssmId, init.romId, System.currentTimeMillis(),
            fields.map { it.addrLow }, fields.map { original.getValue(it.addrLow) })

        fun verifyUnit() = matches(client.init(SsmClient.TCU))
        fun readValues() = readRaw(client, fields)
        fun checkStopped(): Boolean {
            // Polling is paused inside this command. Sample again, checking all three raw engine bytes,
            // including the two low RPM bits normally lost to integer conversion.
            val engine = client.read(intArrayOf(EcuParams.SPEED, EcuParams.RPM_H, EcuParams.RPM_L)) ?: return false
            if (engine.size != 3 || engine.any { it.toInt() != 0 } || !usable(client)) return false
            val manual = TcuParams.manualSwitch(init)
            val switches = if (manual) intArrayOf(TcuParams.RANGE, TcuParams.FWD) else intArrayOf(TcuParams.RANGE)
            val raw = client.read(switches, SsmClient.TCU) ?: return false
            return raw[0].toInt() and 0x3F == 1 && (!manual || raw[1].toInt() and 0x80 == 0)
        }

        companion object {
            fun read(client: SsmClient, line: TcuReset.Line): Reading? {
                val tcu = line.tcu ?: return null
                if (block(line) != null || !usable(client)) return null
                val init = tcu.copy(capabilities = tcu.capabilities.copyOf())
                val fields = definitions(init)
                val actual = client.init(SsmClient.TCU) ?: return null
                if (actual.ssmId != init.ssmId || actual.romId != init.romId ||
                    !actual.capabilities.contentEquals(init.capabilities) || !usable(client)) return null
                val raw = readRaw(client, fields) ?: return null
                if (!valid(fields, raw)) return null
                return Reading(client, init, fields, fields.map { it.addrLow }.zip(raw).toMap())
            }

            private fun valid(fields: List<Adjustment>, raw: List<Int>) =
                raw.size == fields.size && fields.indices.all { fields[it].inRange(raw[it]) }

            private fun readRaw(client: SsmClient, fields: List<Adjustment>) =
                client.read(TcuReset.addresses(fields), SsmClient.TCU)?.map { it.toInt() and 0xFF }
        }
    }

    private fun usable(c: SsmClient) = !c.transport.retired && !c.transport.passive &&
        !TcuReset.viaElm(c.transport) && (c.transport as? KLineTransport)?.listenOnly != true

    enum class Status { NOT_SENT, UNKNOWN, REFUSED, MISMATCH, VERIFIED }

    /** Single-use immutable proposal. Keep per-address progress even if the command queue times out. */
    class Edit internal constructor(private val reading: Reading, proposed: Map<Adjustment, Int>) {
        val changes = java.util.Collections.unmodifiableMap(LinkedHashMap(proposed))
        private val consumed = AtomicBoolean()
        @Volatile var results = changes.mapValues { Status.NOT_SENT }
            private set
        @Volatile var reason: String? = null
            private set

        private fun stop(message: String) { reason = message }

        /** Called only inside one pinned EcuLink WRITE reservation. No rollback or automatic resubmission. */
        suspend fun apply(
            confirmed: Boolean, parked: Boolean, line: () -> TcuReset.Line,
            persist: (TcuAdjustmentSnapshot) -> Boolean, active: suspend () -> Unit,
            now: () -> Long = { android.os.SystemClock.elapsedRealtime() },
        ) {
            if (!consumed.compareAndSet(false, true) || !confirmed || !parked) return
            val before = reading.snapshot()
            val expected = before.values.toMutableList()
            val client = reading.client
            if (!before.valid() || !reading.hasParkSignal || changes.isEmpty() ||
                changes.any { (a, v) -> a !in reading.fields || !a.inRange(v) || reading.original[a.addrLow] == v }
            ) return stop("Некорректные поправки.")
            val initial = line()
            if (!reading.current(initial) || block(initial) != null || initial.rpm != 0 || initial.speedKmh != 0)
                return stop("Условия записи изменились.")
            // The queue holds the polling mutex. Direct samples replace the paused poll after admission.
            fun safe(): Boolean {
                val state = line()
                return reading.current(state) && TcuReset.linkBlock(state) == null &&
                    state.speedKmh == 0 && state.rpm == 0 && (state.range == null || state.range in setOf("P/N", "P"))
            }
            try {
                for ((a, v) in changes) {
                    active()
                    if (!safe() || !reading.verifyUnit() || reading.readValues() != expected)
                        return stop("Блок, связь, условия или исходные значения изменились.")
                    if (expected == before.values && !persist(before))
                        return stop("Не удалось сохранить исходный снимок.")
                    active()
                    val sampledAt = now()
                    if (!safe() || !reading.checkStopped())
                        return stop("Не подтверждены остановка, нулевые обороты или сигнал P/N.")
                    active()
                    if (!safe() || now() - sampledAt !in 0L..EcuSnapshot.HOT_AGE_MS.toLong())
                        return stop("Условия записи изменились.")
                    results = results + (a to Status.UNKNOWN)
                    val reply = client.writeDetailed(a.addrLow, v, SsmClient.TCU)
                    when (reply) {
                        is SsmExchangeResult.EcuRefused -> results = results + (a to Status.REFUSED)
                        is SsmExchangeResult.Reply -> if (reply.bytes.singleOrNull()?.toInt() == v) {
                            active()
                            val after = reading.readValues() ?: return
                            expected[reading.fields.indexOf(a)] = v
                            if (after != expected) {
                                results = results + (a to Status.MISMATCH)
                                return
                            }
                            results = results + (a to Status.VERIFIED)
                            continue
                        }
                        else -> Unit
                    }
                    return
                }
            } catch (_: IOException) {
                stop("Связь с блоком прервалась.")
            }
        }
    }

    /** Independent history, including factory-only baselines. Never offer these as pending reset recovery. */
    class Archive(context: Context) {
        private val prefs = context.applicationContext.getSharedPreferences("tcu_pressure", Context.MODE_PRIVATE)
        fun load(init: EcuInit) = TcuAdjustmentSnapshot.decode(prefs.getString("${init.ssmId}.${init.romId}", null))
        fun save(snapshot: TcuAdjustmentSnapshot): Boolean = try {
            val prefix = "${snapshot.ssmId}.${snapshot.romId}"
            val encoded = snapshot.encode()
            prefs.edit().putString("$prefix.${snapshot.savedAtMs}", encoded).putString(prefix, encoded).commit()
        } catch (_: Exception) {
            false
        }
    }
}
