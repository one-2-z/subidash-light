package com.o2z.subidash.light.flash

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import com.o2z.subidash.light.data.LinkState
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.appUpdateGate
import com.o2z.subidash.light.rom.*
import com.o2z.subidash.light.service.*
import com.o2z.subidash.light.ssm.EcuSnapshot
import kg.forester.sg.ecuflash.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

private const val PROGRAMMING_FAILED = "ЭБУ не завершил операцию."

/** Only approved operator prompts may cross from an exception into the UI. */
internal fun programmingFailureText(failure: Exception): String = when (failure) {
    is FlashStopped -> "Сеанс остановлен до записи. Для повтора начните заново."
    is FlashTrouble -> ProgrammingHints.forDriver(failure)
    is RomFailure -> "Не удалось открыть или сохранить BIN и XML. Проверьте библиотеку."
    is IOException -> "Обмен с ЭБУ прерван или не удалось сохранить копию."
    else -> PROGRAMMING_FAILED
}

private object ProgrammingHints {
    // The imported driver also uses plain FlashTrouble for preconditions and file checks.
    private val fixed = setOf(
        "Ответ ЭБУ отличается от идентификатора в диагностике.",
        "Выбранный BIN не соответствует подключённому ЭБУ.",
        "Журнал записи изменился.",
        "Сначала завершите восстановление ЭБУ.",
        "Не удалось подтвердить резервную копию.",
        "Файл не прошёл сравнение с исходной прошивкой. Сверьте версию, области и контрольную сумму.",
        "После пробы изменился файл или набор XML.",
        "Вернитесь в приложение и отключите демо и совместный доступ к линии.",
        "Завершите текущую операцию или восстановление.",
        "Нет данных о питании устройства.",
        "USB-адаптер занят.",
        "Другая операция уже выполняется.",
        "USB недоступен.",
        "Недостаточно места для резервной копии.",
        "Сеанс диагностики изменился.",
        "Остановите автомобиль и заглушите двигатель.",
        "Диагностика не освободила адаптер.",
        "Адаптер отключён, заменён или недоступен.",
        "Выбранный USB-адаптер не найден.",
        "Адаптер не соответствует выбранному профилю.",
        "Потерян доступ к USB-адаптеру.",
        "Не удалось открыть USB-адаптер.",
        "Версия OpenPort изменилась.",
        "контрольная сумма файла не сходится. Откройте его в редакторе и сохраните: редактор её исправит",
        "контрольную сумму этого файла приложение проверить не умеет",
        "версия прошивки в блоке не та, что в описании",
        "файл отличается от блока в первых 32 КБ: там загрузчик, его приложение не трогает",
        "в файле стёрт конец прошивки: блок её не запустит",
        "в файле отключена проверка контрольной суммы, а в блоке она включена",
        "в блоке уже точно такая прошивка, записывать нечего. Правки редактор сохраняет в новый файл, в его имени есть edit: записывайте его",
        "блок не сказал обороты: непонятно, заглушен ли двигатель",
        "в блоке осталась программа с прошлого раза. Выключите зажигание на 10 секунд, включите и начните сначала",
        "блок не ответил. Включите зажигание (двигатель не заводить) и проверьте кабель",
        "этот блок читают и пишут по CAN: нужен OpenPort 2.0",
        "по второму пути отвечает другой блок",
        "файл программы для блока повреждён: переустановите приложение",
        "нет связи с блоком",
        "сначала пробная запись этого же файла",
        "копия не совпадает с тем, что в блоке: прочитайте его ещё раз",
        "незаконченной записи нет",
        "копия прошивки повреждена",
        "файл прошивки повреждён: верните копию",
        "Копия не соответствует журналу записи.",
        "этот блок пишут по CAN: нужен OpenPort 2.0",
        "В ЭБУ запущена другая программа.",
        "это другой блок: у него другой загрузчик",
        "Изменены области вне исходного плана записи.",
        "не удалось сохранить копию прошивки: проверьте, есть ли место",
        "Журнал записи ЭБУ повреждён. Автоматический опрос приостановлен.",
        "Нельзя заменить журнал незавершённой записи.",
        "Не удалось закрыть журнал записи ЭБУ.",
        "данные доходят до блока с ошибками: проверьте кабель",
        "загрузчик блока не такой, как в файле, хотя приложение его не писало",
    )

    // Interpolated fields are limited to numbers, block ranges and ECU IDs.
    private const val BLOCK = "[0-9A-F]{6}-[0-9A-F]{6}"
    private val formatted = listOf(
        Regex("""двигатель работает \(\d+ об/мин\): заглушите его и включите только зажигание"""),
        Regex("""напряжение \d+\.\d В, а нужно хотя бы 12: зарядите аккумулятор и снимите зарядное, при записи его быть не должно"""),
        Regex("""телефон заряжен на \d+ %, а нужно хотя бы \d+: поставьте его на зарядку"""),
        Regex("""размер файла не тот: в блоке \d+ КБ, в файле \d+ КБ"""),
        Regex("""в файле пусто там, где в блоке программа \($BLOCK\)"""),
        Regex("""программа в блоке работает иначе, чем ожидалось \(\d+, \d+\)"""),
        Regex("""часть $BLOCK читается каждый раз по-разному: проверьте кабель"""),
        Regex("""после записи не сходятся части $BLOCK(?:, $BLOCK)*"""),
        Regex("""часть $BLOCK не записалась с \d+ попыток"""),
        Regex("""для блока [0-9A-F]{10} нет описания ECUFlash: приложение не знает, как с ним работать, и не трогает его"""),
        Regex("""это другой блок: начатая запись была в [0-9A-F]{10}, отвечает [0-9A-F]{10}"""),
    )

    fun forDriver(problem: FlashTrouble): String {
        // These final types build the entire prompt from constants or typed fields.
        when (problem) {
            is EcuLost, is EcuSilent, is EcuAsleep, is EcuShut, is TrialWrote, is KernelRefused ->
                return problem.message.orEmpty().ifBlank { PROGRAMMING_FAILED }
            is EcuRefused -> return "блок отказал (${problem.step.words}, код %02X)".format(problem.code)
        }
        val text = problem.message.orEmpty()
        return when {
            text.startsWith("в блоке отвечает другая программа:") -> "В ЭБУ запущена другая программа."
            text.startsWith("файл от другой версии прошивки:") -> "Выбранный BIN не соответствует подключённому ЭБУ."
            text.length <= 512 && (text in fixed || formatted.any { it.matches(text) }) -> text
            else -> PROGRAMMING_FAILED
        }
    }
}

internal sealed interface ProgrammingState {
    data object Idle : ProgrammingState
    data class Running(val phase: FlashPhase, val percent: Int, val cancellable: Boolean) : ProgrammingState
    class Confirm(val plan: FlashPlan, val diff: RomComparison, val deadline: Long) : ProgrammingState {
        val answer = CompletableDeferred<Boolean>()
    }
    class Finished(
        val text: String, val hash: String? = null, val openCopy: Boolean = false, val error: Boolean = false,
    ) : ProgrammingState
    class Recovery(val note: FlashNote, val port: ProgrammingPort, val error: String? = null) : ProgrammingState
    data object Damaged : ProgrammingState
}

/** No operation or ROM data is accepted from Android intents. Only a live request can start the worker. */
internal class ProgrammingRequest(
    val device: UsbDevice, val active: FirmwareUsb.Active? = null, val version: String = "",
    val document: RomDocument? = null, val recovery: ProgrammingState.Recovery? = null, val back: Boolean = false,
) {
    val cancelled = AtomicBoolean()
}

internal class EcuProgramming(private val app: Application, private val simulation: FirmwareRecovery) {
    private val folder = File(app.noBackupFilesDir, "ecu-physical")
    private val reset = File(folder, "ignition.pending")
    private val library = FirmwareDocuments(app).library
    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val current = MutableStateFlow<ProgrammingState>(initial())
    val state = current.asStateFlow()
    private val suspended = MutableStateFlow(current.value != ProgrammingState.Idle)
    val paused = suspended.asStateFlow()
    init { appUpdateGate.recoveryPending(suspended.value) }
    private class Ticket(val id: Long, val request: ProgrammingRequest)
    private var queued: Ticket? = null
    @Volatile private var active: ProgrammingRequest? = null

    private fun initial(error: String? = null): ProgrammingState = try {
        val note = FlashShelf(folder).note()
        when {
            note != null -> ProgrammingState.Recovery(note, ProgrammingPort.decode(note), error)
            error != null -> ProgrammingState.Finished(error, error = true)
            reset.exists() -> ProgrammingState.Finished("Сеанс ЭБУ был прерван.", error = true)
            else -> ProgrammingState.Idle
        }
    } catch (_: Exception) {
        ProgrammingState.Damaged
    }

    fun start(port: FirmwareUsb.Active, version: String, document: RomDocument?) {
        launch(ProgrammingState.Idle, ProgrammingRequest(port.device, port, version, document))
    }

    fun copies(ecu: String?): List<FlashShelf.Copy> {
        val shelf = FlashShelf(folder)
        val ids = if (ecu != null) listOf(ecu) else folder.list().orEmpty()
            .filter { it.matches(Regex("[0-9A-F]{10}\\.json")) }.map { it.removeSuffix(".json") }
        return ids.flatMap(shelf::copies).sortedByDescending { it.at }
    }

    fun importCopy(copy: FlashShelf.Copy): RomImage {
        val shelf = FlashShelf(folder)
        if (shelf.copies(copy.ecu).none { it.sha == copy.sha }) throw IOException()
        val bytes = shelf.load(copy.sha) ?: throw IOException()
        return library.importBin("ECU-${copy.ecu}-${copy.sha.take(12)}.bin", "ecu://backup/${copy.ecu}", bytes.inputStream())
    }

    fun resume(shown: ProgrammingState.Recovery, device: UsbDevice, back: Boolean) {
        launch(shown, ProgrammingRequest(device, recovery = shown, back = back))
    }

    @Synchronized private fun launch(shown: ProgrammingState, request: ProgrammingRequest) {
        if (current.value !== shown || active != null) return
        val id = appUpdateGate.beginProgramming()
        if (id == null) {
            current.value = initial("Другая операция уже выполняется.")
            return
        }
        active = request
        queued = Ticket(id, request)
        current.value = ProgrammingState.Running(FlashPhase.CONNECT, 0, request.recovery == null)
        try {
            app.startForegroundService(Intent(app, ProgrammingService::class.java).putExtra("ticket", id))
            worker.launch {
                delay(15_000)
                refused(id)
            }
        } catch (_: Exception) {
            refused(id)
        }
    }

    @Synchronized fun refused(id: Long) {
        if (queued?.id != id) return
        queued = null
        finish(id, initial("Android не разрешил запуск службы прошивки."))
    }

    @Synchronized fun accept(id: Long, finished: () -> Unit): Boolean {
        val ticket = queued?.takeIf { it.id == id } ?: return false
        queued = null
        worker.launch {
            val result = try {
                execute(ticket.request)
            } catch (failure: Exception) {
                initial(programmingFailureText(failure))
            } catch (_: OutOfMemoryError) {
                initial("Недостаточно памяти для работы с прошивкой.")
            }
            try { finish(ticket.id, result) } finally { finished() }
        }
        return true
    }

    @Synchronized private fun finish(id: Long, result: ProgrammingState) {
        active = null
        suspended.value = reset.exists() || result is ProgrammingState.Recovery || result == ProgrammingState.Damaged
        appUpdateGate.endProgramming(id, suspended.value)
        current.value = result
    }

    /** Only a completed or refused session can be dismissed. A pending write survives process death. */
    @Synchronized fun acknowledge(shown: ProgrammingState.Finished) {
        if (current.value !== shown || active != null) return
        if (FlashShelf(folder).pending) {
            current.value = initial()
            return
        }
        if (reset.exists() && !reset.delete()) {
            current.value = ProgrammingState.Finished("Не удалось закрыть сеанс ЭБУ.", error = true)
            return
        }
        current.value = ProgrammingState.Idle
        appUpdateGate.recoveryPending(false)
        suspended.value = false
    }

    fun cancel(shown: ProgrammingState.Running) {
        if (current.value === shown && shown.cancellable) active?.cancelled?.set(true)
    }

    fun answer(shown: ProgrammingState.Confirm, yes: Boolean) {
        if (current.value === shown) shown.answer.complete(yes)
    }

    private fun visible() = WakeWatch.appOnScreen && !Repo.settings.demo && !Repo.demoOn.value &&
        !Repo.linkDemo.value && !Repo.settings.lineShared && !Repo.adapterReleased.value

    private fun requireReady(recovery: Boolean = false) {
        if (!visible()) throw FlashTrouble("Вернитесь в приложение и отключите демо и совместный доступ к линии.")
        if (simulation.state.value.let { it.busy || (!recovery && it.log.blocked) } ||
            app.packageManager.packageInstaller.mySessions.isNotEmpty())
            throw FlashTrouble("Завершите текущую операцию или восстановление.")
    }

    private fun phone(): Pair<Int?, Boolean> {
        val b = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: throw FlashTrouble("Нет данных о питании устройства.")
        if (!b.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)) return null to false
        val scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        if (scale <= 0 || level !in 0..scale) throw FlashTrouble("Нет данных о питании устройства.")
        return level * 100 / scale to (b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0)
    }

    private suspend fun execute(request: ProgrammingRequest): ProgrammingState.Finished {
        val gate = FlashOperationGate.acquire() ?: throw FlashTrouble("USB-адаптер занят.")
        try {
            val admission = ServiceRestoreAdmission.tryForFirmware()
                ?: throw FlashTrouble("Другая операция уже выполняется.")
            return admission.use {
                requireReady(request.recovery != null)
                val power = app.getSystemService(PowerManager::class.java) ?: throw FlashTrouble("Нет данных о питании устройства.")
                val lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SubiDash:ecu")
                lock.acquire(60 * 60 * 1000L)
                try {
                    transfer(request)
                } finally {
                    if (lock.isHeld) lock.release()
                }
            }
        } finally {
            FlashOperationGate.release(gate)
        }
    }

    private suspend fun transfer(request: ProgrammingRequest): ProgrammingState.Finished {
        val usb = app.getSystemService(UsbManager::class.java) ?: throw FlashTrouble("USB недоступен.")
        val port = request.recovery?.port ?: ProgrammingPort.from(requireNotNull(request.active))
        port.requireAttached(usb, request.device)
        val shelf = FlashShelf(folder, port.encode())
        if (shelf.pending != (request.recovery != null)) throw FlashTrouble("Журнал записи изменился.")
        if (folder.usableSpace < 5L * 1024 * 1024) throw FlashTrouble("Недостаточно места для резервной копии.")
        if (request.active != null) {
            if (request.active != FirmwareUsb.current()) throw FlashTrouble("Сеанс диагностики изменился.")
            val live = Repo.live.value
            if ((live.rpm ?: 0) > 0 || (live.speedKmh ?: 0) > 0)
                throw FlashTrouble("Остановите автомобиль и заглушите двигатель.")
        }
        suspended.value = true
        return ecuAdapterSessionLease.withLeaseOrNull(12_000) {
            if (EcuLink.client != null || EcuLink.obd != null) throw FlashTrouble("USB-адаптер занят.")
            Repo.link.value = LinkState.NO_CABLE
            Repo.live.value = EcuSnapshot()
            Repo.tcu.value = null
            Repo.linkMessage.value = "Диагностика приостановлена на время работы с прошивкой."
            delay(500)
            requireReady(request.recovery != null)
            var committing = request.recovery != null
            fun stopped() = !committing && (request.cancelled.get() || !visible())
            fun markEntered() {
                if (!reset.exists()) reset.outputStream().use { out -> out.write(1); out.fd.sync() }
            }
            if (committing) markEntered()
            if (stopped()) throw FlashStopped()
            port.use(usb, request.device) { way, connected ->
                var marked = committing
                val session = CarPulseSession(library, shelf, port,
                    { family -> app.assets.open(family.asset).use { it.readBytes() } }, ::phone,
                    { phase, progress ->
                        if (phase == FlashPhase.LOAD && !marked) {
                            if (stopped()) throw FlashStopped()
                            markEntered()
                            marked = true
                        }
                        val percent = (progress * 100).toInt().coerceIn(0, 100)
                        current.value = ProgrammingState.Running(phase, percent, !committing)
                    }, ::stopped)
                session.run(request, way, connected) { plan, diff ->
                    val prompt = ProgrammingState.Confirm(plan, diff, SystemClock.elapsedRealtime() + 60_000)
                    current.value = prompt
                    while (!prompt.answer.isCompleted) {
                        if (stopped() || SystemClock.elapsedRealtime() >= prompt.deadline) throw FlashStopped()
                        connected()
                        delay(200)
                    }
                    if (!prompt.answer.await() || stopped() || SystemClock.elapsedRealtime() >= prompt.deadline)
                        throw FlashStopped()
                    requireReady()
                    connected()
                    committing = true
                    current.value = ProgrammingState.Running(FlashPhase.COMPARE, 0, false)
                    val beforeErase: () -> Unit = {
                        requireReady()
                        if (SystemClock.elapsedRealtime() >= prompt.deadline) throw FlashStopped()
                    }
                    beforeErase
                }
            }
        } ?: throw FlashTrouble("Диагностика не освободила адаптер.")
    }
}
