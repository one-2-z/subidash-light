package com.o2z.subidash.light.ssm

/**
 * Subaru G2390GE, 4AT(diag), S004503a16 §4. One confirmed reset, one guide.
 * No transport, command queue, preferences or wall clock. Only the two intentional ignition-off
 * intervals can advance without telemetry, and both need direct confirmation from the technician.
 */
internal class TcuLearning private constructor(private val engine: EcuInit, private val box: EcuInit) {
    enum class Step(val position: String? = null) {
        PREPARE, WARM, REVERSE, OFF, WAIT, RECONNECT,
        PARK("P"), BACK("R"), NEUTRAL("N"), DRIVE("D"), NEUTRAL_AGAIN("N"),
        PRESS, RELEASE, IDLE, SPORT, SPORT_END, FINAL_N, FINAL_OFF, FINAL_P, FINISHED, STOPPED
    }

    data class Frame(
        val now: Long, val line: TcuReset.Line, val ecu: EcuInit?, val live: EcuSnapshot,
        val tcu: TcuSnapshot?, val fault: Boolean = false,
    )

    data class View(
        val step: Step, val reason: String? = null, val remainingMs: Long? = null,
        val confirm: Boolean = false, val sample: Frame? = null, val showAction: Boolean = reason == null,
    )

    companion object {
        private const val AGE = 2500L
        private val engineBytes = intArrayOf(EcuParams.RPM_H, EcuParams.RPM_L, EcuParams.PEDAL)
        private const val OFF_MS = 30_000L
        private const val HOLD_MS = 3001L // more than three seconds, never exactly three

        // G2390GE, Sa06679f70 §3. Require both plate fields and explicit confirmation of the
        // market, original equipment and SPORT display. No engine ROM or guessed TCU ROM mapping.
        private val models = Regex("B([LP]5C[KL]9S|[LP]9C[KL]HL|P9C[KL]SL)")
        private val boxes = Regex("TZ1B7L[A-Z0-9]{4}")
        fun matchesPlate(model: String, transmission: String) = models.matches(model) && boxes.matches(transmission)

        // FreeSSM SSMFlagbyteDefinitions_SysDescriptions.cpp, getSysDescriptionBySysID.
        // The same suffix has different meanings at ECU and TCU. Neither identifies a model year.
        private val fourSpeed = Regex("[0-9A-F]{2}10(0[1-9]|1[0-3]|2[01345])")
        private val engines = mapOf("1001" to '9', "1002" to '9', "1009" to '5')

        private fun EcuInit.validIds() = ssmId.matches(Regex("[0-9A-F]{6}")) &&
            romId.matches(Regex("[0-9A-F]{10}")) &&
            listOf(ssmId, romId).none { id -> id.all { it == '0' } || id.all { it == 'F' } }

        private fun EcuInit.matches(other: EcuInit?) = other != null && ssmId == other.ssmId &&
            romId == other.romId && capabilities.contentEquals(other.capabilities)

        fun afterReset(
            disposition: TcuReset.ClearDisposition?, stage: TcuReset.Stage, before: EcuInit, ecu: EcuInit?,
            returned: EcuInit?, returnedEcu: EcuInit?,
        ): TcuLearning? {
            if (disposition != TcuReset.ClearDisposition.ACCEPTED || stage != TcuReset.Stage.SAME_UNIT ||
                !before.matches(returned) || before === returned || !before.validIds() || !TcuReset.supported(before) ||
                ecu == null || !ecu.validIds() || !ecu.matches(returnedEcu) || ecu.romId == before.romId ||
                !fourSpeed.matches(before.ssmId) || ecu.ssmId.takeLast(4) !in engines ||
                !ecu.supports(8, 0) || !ecu.supports(11, 2) || // RPM and accelerator pedal, not throttle
                !(before.supports(16, 6) || before.supports(17, 1)) || // ATF
                !(0..2).all { before.supports(29, it) } // RomRaider S91, S90, S89
            ) return null
            return TcuLearning(ecu.copy(capabilities = ecu.capabilities.copyOf()),
                before.copy(capabilities = before.capabilities.copyOf()))
        }
    }

    fun applicable(model: String, transmission: String): Boolean =
        matchesPlate(model, transmission) && engines[engine.ssmId.takeLast(4)] == model[2]

    private var step = Step.PREPARE
    private var since: Long? = null
    private var previous: Frame? = null
    private var beforeOff: EcuInit? = null
    private var resumedAt = 0L
    private var stopped: String? = null

    private fun EcuSnapshot.readAt(address: Int): Long {
        val tracked = ages ?: return sampleElapsedMs // All bytes in a single read.
        val age = tracked.trackedAge(address)?.takeIf { it >= 0 } ?: return 0L
        return sampleElapsedMs - age
    }

    private fun go(next: Step): View {
        step = next
        since = null
        return View(step)
    }

    private fun stop(reason: String): View {
        stopped = reason
        go(Step.STOPPED)
        return View(step, reason)
    }

    private fun pause(reason: String, f: Frame? = null, showAction: Boolean = false): View {
        since = null
        return View(step, reason, sample = f, showAction = showAction)
    }

    /** One call on each observation and again on every tap. A stale tap cannot accept a later step. */
    fun update(f: Frame, confirmed: Step? = null): View {
        val last = previous
        previous = f
        val now = f.now
        val tap = confirmed == step
        if (step == Step.FINISHED || step == Step.STOPPED) return View(step, stopped)
        if (last != null && now < last.now) return stop("Отсчёт прерван. Проверьте часы устройства.")
        if ((f.line.tcu != null && !box.matches(f.line.tcu)) || (f.ecu != null && !engine.matches(f.ecu)))
            return stop("Сменился блок или набор каналов. Мастер остановлен.")
        if (f.line.demo || f.line.obd || f.line.elm || f.line.shared || f.line.otherTester)
            return stop("Режим связи изменился. Мастер остановлен.")
        if (f.fault) return stop("Обнаружены ошибки АКПП. Прекратите процедуру и выполните диагностику.")

        // Loss of communication alone never starts the 30-second timer or completes the guide.
        if (step == Step.OFF || step == Step.FINAL_OFF || step == Step.FINAL_P) {
            if (f.line.connected) {
                if (step == Step.FINAL_P) return stop("Зажигание снова включено. Проверьте положение селектора.")
                val expected = if (step == Step.OFF) "R" else "P/N"
                if (f.tcu?.serviceRange != null && f.tcu.serviceRange != expected)
                    return stop("Селектор перемещён до выключения зажигания. Мастер остановлен.")
                return View(step)
            }
            if (!tap) return View(step, confirm = true)
            if (step == Step.FINAL_OFF) return go(Step.FINAL_P)
            if (step == Step.FINAL_P) return go(Step.FINISHED)
            go(Step.WAIT)
            since = now
            return View(step, remainingMs = OFF_MS)
        }
        if (step == Step.WAIT) {
            val remaining = (OFF_MS - (now - checkNotNull(since))).coerceAtLeast(0L)
            if (f.line.connected) return stop("Связь вернулась до подтверждения выдержки с выключенным зажиганием.")
            if (remaining == 0L && tap) {
                resumedAt = now
                return go(Step.RECONNECT)
            }
            return View(step, remainingMs = remaining, confirm = remaining == 0L)
        }

        if (TcuReset.linkBlock(f.line) != null || f.ecu == null)
            return pause("Жду связи с исходными блоками.", showAction = step == Step.RECONNECT)
        if (step == Step.RECONNECT && f.line.tcu === beforeOff)
            return pause("Жду повторного ответа блока АКПП.")
        val t = f.tcu
        val e = f.live
        if (t == null || t.atfC == null || t.serviceRange == null)
            return pause("Нет данных ATF или однозначного сигнала селектора.")
        if (e.rpm == null || e.pedalPct == null || e.pedalPct !in 0f..100f)
            return pause("Нет данных об оборотах или положении педали газа.")
        // The oldest sample bounds progress, but can mask a gap in another channel.
        var oldest = t.sampleElapsedMs
        for (address in engineBytes) {
            val at = e.readAt(address)
            oldest = minOf(oldest, at)
            if (last != null && at - last.live.readAt(address) !in 0L..AGE) since = null
        }
        if (oldest <= resumedAt || maxOf(t.sampleElapsedMs, e.sampleElapsedMs) > now || now - oldest > AGE)
            return pause("Показания устарели. Жду свежих данных АКПП и двигателя.")
        if (last != null && (now - last.now > AGE || last.line.tcu !== f.line.tcu ||
                t.sampleElapsedMs - (last.tcu?.sampleElapsedMs ?: 0) !in 0..AGE ||
                e.sampleElapsedMs - last.live.sampleElapsedMs !in 0..AGE)) since = null

        val range = t.serviceRange
        val released = e.pedalPct == 0f
        val idle = e.rpm in 500..1200 // Additional guard only. The operator must verify actual idle.
        if (step in Step.PRESS..Step.IDLE && range != "P/N")
            return stop("Потеряно положение N. Не нажимайте газ и не запускайте двигатель.")
        if (step != Step.PRESS && step != Step.RELEASE && !released)
            return pause("Полностью отпустите педаль газа.", f)
        if ((step == Step.PREPARE || step in Step.RECONNECT..Step.RELEASE) && e.rpm != 0)
            return pause("Двигатель должен быть заглушен. Не нажимайте газ.", f)

        if (step == Step.WARM && range != "P/N") return pause("Проверьте положение P.", f)
        if (step != Step.PREPARE && t.atfC !in 60..90)
            return pause("Жду ATF в пределах 60–90 °C.", f, showAction = step == Step.WARM && t.atfC < 60)
        if ((step == Step.REVERSE || step == Step.WARM || step in Step.IDLE..Step.FINAL_N) && !idle)
            return pause("Жду холостого хода. Проверьте обороты двигателя.", f,
                showAction = e.rpm == 0 && (step == Step.IDLE || step == Step.WARM))

        fun accept(next: Step) = if (tap) go(next) else View(step, confirm = true, sample = f)
        return when (step) {
            Step.PREPARE -> if (range != "P/N") pause("Проверьте положение P.", f)
                else View(step, confirm = true, sample = f)
            Step.WARM -> accept(Step.REVERSE)
            Step.REVERSE -> if (range != "R") pause("Жду сигнала R.", f, showAction = range == "P/N") else {
                beforeOff = f.line.tcu
                accept(Step.OFF)
            }
            Step.RECONNECT -> if (range == "R") accept(Step.PARK) else pause("Жду сигнала R.", f)
            Step.PARK, Step.BACK, Step.NEUTRAL, Step.DRIVE, Step.NEUTRAL_AGAIN -> {
                val pn = step.position == "P" || step.position == "N"
                if (range != (if (pn) "P/N" else step.position))
                    return pause("Положение не совпадает. Отсчёт сброшен.", f, showAction = true)
                if (since == null) {
                    if (pn && !tap) return View(step, confirm = true, sample = f)
                    since = now
                }
                // A UI tick over cached values cannot finish a hold.
                val elapsed = (oldest - checkNotNull(since)).coerceAtLeast(0L)
                if (elapsed >= HOLD_MS) go(Step.entries[step.ordinal + 1])
                else View(step, remainingMs = HOLD_MS - elapsed, sample = f)
            }
            Step.PRESS -> if (e.pedalPct == 100f) go(Step.RELEASE) else View(step, sample = f)
            Step.RELEASE -> if (released) go(Step.IDLE) else View(step, sample = f)
            Step.IDLE -> accept(Step.SPORT)
            Step.SPORT -> if (range == "D") accept(Step.SPORT_END)
                else pause("Жду сигнала D.", f, showAction = range == "P/N")
            Step.SPORT_END -> if (range == "D") accept(Step.FINAL_N)
                else stop("Селектор вышел из D до окончания индикации SPORT.")
            Step.FINAL_N -> if (range == "P/N") accept(Step.FINAL_OFF)
                else pause("Жду сигнала P/N.", f, showAction = range == "D")
            else -> error("Unexpected step $step")
        }
    }

    /** Called with a new frame after the read-only DTC check, never with pre-read telemetry. */
    fun begin(f: Frame, model: String, transmission: String, verified: Boolean, codesClear: Boolean): View {
        val state = update(f)
        if (step != Step.PREPARE || !state.confirm || !verified || !applicable(model, transmission)) return state
        if (!codesClear) return pause("Не подтверждено отсутствие кодов АКПП.", f)
        return go(Step.WARM)
    }
}
