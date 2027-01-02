package com.o2z.subidash.light.flash

import com.o2z.subidash.light.ecuflash.DiagnosticBus
import com.o2z.subidash.light.rom.*
import kg.forester.sg.ecuflash.*

/** Maps the ECU's own answer to the Light catalogue. No guessed families or fallback chip sizes. */
internal class CarPulseSession(
    private val library: RomLibrary,
    private val shelf: FlashShelf,
    private val port: ProgrammingPort,
    private val loadAsset: (EcuFamily) -> ByteArray,
    private val battery: () -> Pair<Int?, Boolean>,
    private val progress: (FlashPhase, Float) -> Unit,
    private val stopped: () -> Boolean,
) {
    private fun known(id: String, request: ProgrammingRequest): EcuKnown? {
        val active = request.active ?: return null
        if (active.engineId != null && active.engineId != id)
            throw FlashTrouble("Ответ ЭБУ отличается от идентификатора в диагностике.")
        val definition = library.engineDefinition(id, request.version) ?: return null
        val model = definition.model
        if (!model.accepts(port.cable, if (port.can) DiagnosticBus.CAN else DiagnosticBus.K_LINE)) return null
        val family = EcuFamily.of(model.method, model.chip) ?: return null
        if (family.romSize != model.size || family.can != port.can) return null
        request.document?.let { doc ->
            val choice = doc.selected
            if (choice == null || choice.ecuId != id || doc.hardware?.model != model ||
                (choice.internalId to choice.offset) !in definition.versions)
                throw FlashTrouble("Выбранный BIN не соответствует подключённому ЭБУ.")
            return EcuKnown(family, listOf(choice.internalId to choice.offset))
        }
        return EcuKnown(family, definition.versions)
    }

    suspend fun run(
        request: ProgrammingRequest, way: FlashWay, connected: () -> Unit,
        approve: suspend (FlashPlan, RomComparison) -> () -> Unit,
    ): ProgrammingState.Finished {
        val session = FlashSession(listOf(way), shelf, { known(it, request) }, loadAsset, battery, progress, stopped)
        try {
            connected()
            val restore = request.recovery
            if (restore != null) {
                val note = shelf.note()
                if (note == null || note.json() != restore.note.json() ||
                    ProgrammingPort.decode(note) != port) throw FlashTrouble("Журнал записи изменился.")
                session.resume(request.back)
                return ProgrammingState.Finished(
                    if (request.back) "Исходная копия восстановлена. Суммы блоков совпали."
                    else "Запись завершена. Суммы блоков совпали.",
                    hash = if (request.back) note.copy else note.rom,
                )
            }
            if (shelf.pending) throw FlashTrouble("Сначала завершите восстановление ЭБУ.")
            val doc = request.document
            val candidate = doc?.let(library::programmingImage)
            connected()
            session.connect(candidate)
            if (doc == null || candidate == null) {
                val bytes = session.copy()
                val id = session.says!!.id
                val image = library.importBin("ECU-$id-${EcuFamily.sha(bytes).take(12)}.bin",
                    "ecu://backup/$id", bytes.inputStream())
                return ProgrammingState.Finished("Копия ЭБУ сохранена в библиотеке.", hash = image.hash, openCopy = true)
            }
            val plan = session.plan(doc.image.name, candidate)
            if (plan.romSha != doc.image.hash || shelf.load(plan.copySha)?.contentEquals(plan.copy) != true)
                throw FlashTrouble("Не удалось подтвердить резервную копию.")
            val (difference, audit) = library.reviewDeviceCopy(doc, plan.copy)
            // A file can match the ECU ID but change the boot area, checksum coverage or identity.
            if (audit.warnings.any { it != FileWarning.OUTSIDE_TABLES })
                throw FlashTrouble("Файл не прошёл сравнение с исходной прошивкой. Сверьте версию, области и контрольную сумму.")
            connected()
            if (stopped()) throw FlashStopped()
            session.tryOut(plan)
            val stillApproved = approve(plan, difference)
            // The same port and FlashSession remain held while the driver reviews the plan.
            connected()
            if (!library.programmingImage(doc).contentEquals(plan.rom))
                throw FlashTrouble("После пробы изменился файл или набор XML.")
            session.write(plan) {
                connected()
                stillApproved()
            }
            return ProgrammingState.Finished("Запись завершена. Суммы блоков совпали.", hash = plan.romSha)
        } finally {
            session.close()
        }
    }
}
