package com.o2z.subidash.light.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.o2z.subidash.light.SubiDashApplication
import com.o2z.subidash.light.ecuflash.FirmwareRefusal
import com.o2z.subidash.light.ecuflash.SimulationLog
import com.o2z.subidash.light.ecuflash.SimVersion
import com.o2z.subidash.light.ecuflash.SimulationReceipt
import com.o2z.subidash.light.flash.FirmwareRecovery
import com.o2z.subidash.light.flash.FirmwareSimulation
import com.o2z.subidash.light.flash.SimulatedAdapter
import com.o2z.subidash.light.rom.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class FirmwarePick(val part: RomPart, val from: Int, val to: Int = from) {
    fun contains(index: Int, cols: Int): Boolean {
        if (part != RomPart.CELLS) return index in minOf(from, to)..maxOf(from, to)
        return index % cols in minOf(from % cols, to % cols)..maxOf(from % cols, to % cols) &&
            index / cols in minOf(from / cols, to / cols)..maxOf(from / cols, to / cols)
    }

    fun count(cols: Int) = if (part == RomPart.CELLS)
        (kotlin.math.abs(from % cols - to % cols) + 1) * (kotlin.math.abs(from / cols - to / cols) + 1)
        else kotlin.math.abs(from - to) + 1
}

internal enum class ReviewMode(val title: String) {
    WORKING("Оригинал ↔ рабочая копия"), VERSION("Оригинал ↔ сохранённая версия"),
    FILES("Два файла"), PREVIEW("Сводка перед сохранением")
}

internal data class FirmwareReview(
    val mode: ReviewMode, val name: String, val checksum: String?, val diff: RomComparison,
    val audit: FileAudit? = null,
)

/** The activity owns the editor and the simulation across configuration changes. */
internal class FirmwareState(application: Application, private val saved: SavedStateHandle) : AndroidViewModel(application) {
    val recovery = (application as SubiDashApplication).firmwareRecovery
    val programming = (application as SubiDashApplication).programming
    private val archive = recovery.archive
    val simulation = FirmwareSimulation(
        archive = archive,
        unit = recovery.unit,
        adapters = recovery.adapters,
        lifecycle = recovery.lifecycle,
        blockDelayMs = 90,
    )

    init {
        viewModelScope.launch(Dispatchers.IO) { simulation.restore() }
    }

    fun acknowledgeSimulation(shown: FirmwareSimulation.Failed) {
        viewModelScope.launch(Dispatchers.IO) { simulation.acknowledge(shown) }
    }

    fun checkSimulation(request: FirmwareSimulation.Ready, adapter: SimulatedAdapter) {
        viewModelScope.launch(Dispatchers.IO) {
            simulation.run(request, adapter)
            recovery.refresh()
        }
    }

    fun rehearseInterruption(shown: FirmwareRecovery.State, receipt: SimulationReceipt) {
        viewModelScope.launch(Dispatchers.IO) { recovery.rehearse(shown, receipt) }
    }

    fun reviewInterruption(shown: FirmwareRecovery.State, selected: SimulatedAdapter) {
        viewModelScope.launch(Dispatchers.IO) {
            val entry = shown.log as? SimulationLog.Entry
            if (entry?.change != null) recovery.restoreOriginal(shown, selected)
            else recovery.review(shown, selected)
        }
    }

    fun trial(shown: FirmwareRecovery.State, copy: SimulationReceipt, port: SimulatedAdapter, version: SimVersion) {
        viewModelScope.launch(Dispatchers.IO) { recovery.tryVersion(shown, copy, port, version) }
    }

    fun addSimulationCopy(receipt: SimulationReceipt, library: RomLibrary) = runAction {
        if (document != null) return@runAction
        val image = try {
            withContext(Dispatchers.IO) { archive.copyToLibrary(receipt, library) }
        } catch (_: FirmwareRefusal) {
            error = true
            message = "Не удалось проверить копию имитатора"
            return@runAction
        }
        val existing = catalog?.images?.any { it.hash == image.hash } == true
        refresh(library, image.hash)
        message = if (existing) "Открыт существующий оригинал" else "Копия добавлена в библиотеку"
    }

    var catalog by mutableStateOf<RomCatalog?>(null)
        private set
    var document by mutableStateOf<RomDocument?>(null)
        private set
    var sheet by mutableStateOf<RomSheet?>(null)
        private set
    var pick by mutableStateOf<FirmwarePick?>(null)
    var review by mutableStateOf<FirmwareReview?>(null)
    var clipboard by mutableStateOf<RomBlock?>(null)
        private set
    var changes by mutableStateOf<RomComparison?>(null)
        private set
    val dirty get() = (changes?.byteCount ?: 0) > 0
    var canUndo by mutableStateOf(false)
        private set
    var query by mutableStateOf("")
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf("")
    var error by mutableStateOf(false)
    var lost by mutableStateOf(saved.get<Boolean>("dirty") == true)
    private var copy: RomWorkingCopy? = null
    private var pendingVersion: RomVersion? = null
    var saveName by mutableStateOf<String?>(null)
        private set

    fun requestSave(preview: FirmwareReview) = runAction {
        val editor = copy ?: return@runAction
        if (preview !== review || preview.mode != ReviewMode.PREVIEW || preview.checksum == null) return@runAction
        review = null
        pendingVersion = withContext(Dispatchers.Default) {
            editor.prepareVersion(repairBadChecksum = editor.document.checksum == "BAD")
        }
        saveName = preview.name
    }

    fun pickerStarted() { saveName = null }

    fun keepVersion(preview: FirmwareReview, library: RomLibrary) = runAction {
        val editor = copy ?: return@runAction
        if (preview !== review || preview.mode != ReviewMode.PREVIEW || preview.checksum == null) return@runAction
        review = null
        val (version, image) = withContext(Dispatchers.IO) {
            val candidate = editor.prepareVersion(repairBadChecksum = editor.document.checksum == "BAD")
            candidate to library.saveVersion(preview.name, candidate)
        }
        if (editor.closeAfterExport(version, ExportResult.VERIFIED)) {
            closeDocument(discard = true)
            refresh(library, image.hash, version.definitionHash)
            message = if (version.parentHash == image.hash) "Нет изменений. Оригинал сохранён."
                else "Копия проверена и открыта из библиотеки."
        }
    }

    fun finishSave(write: ((RomVersion) -> ExportResult)?) {
        val version = pendingVersion ?: return
        pendingVersion = null
        if (write == null) return
        runAction {
            val result = withContext(Dispatchers.IO) { write(version) }
            if (result == ExportResult.VERIFIED) {
                if (copy?.closeAfterExport(version, result) == true) closeDocument(discard = true)
                message = "Копия сохранена. Байты, SHA-256 и статус суммы проверены"
            } else message = "Файл записан. Провайдер не разрешил проверить копию"
        }
    }
    private val operations = Mutex()

    fun runAction(action: suspend () -> Unit) {
        viewModelScope.launch {
            operations.withLock {
                busy = true
                error = false
                message = ""
                try {
                    action()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = true
                    message = (e as? RomFailure)?.issue?.message() ?: "Не удалось прочитать или записать файл"
                } finally {
                    busy = false
                }
            }
        }
    }

    fun restore(library: RomLibrary) {
        if (catalog != null || busy) return
        runAction {
            val table = saved.get<String>("table")
            refresh(library, saved["hash"], saved["choice"])
            if (table != null && document?.tables?.any { it.name == table } == true) showTable(table)
        }
    }

    suspend fun refresh(library: RomLibrary, hash: String?, choice: String? = null) {
        if (dirty) return
        val (list, doc, editor) = withContext(Dispatchers.IO) {
            val opened = hash?.let { library.open(it, choice) }
            Triple(library.catalog(), opened, opened?.takeIf { it.readOnlyReason == null }?.workingCopy())
        }
        closeDocument()
        catalog = list
        document = doc
        copy = editor
        saved["hash"] = hash
        saved["choice"] = doc?.selected?.hash
    }

    fun closeTable() {
        sheet = null
        pick = null
        saved.remove<String>("table")
    }

    fun closeDocument(discard: Boolean = false) {
        if (copy?.close(discard) == false) return
        closeTable()
        copy = null
        pendingVersion = null
        saveName = null
        changes = null
        review = null
        clipboard = null
        canUndo = false
        document = null
        query = ""
        saved.remove<String>("hash")
        saved.remove<String>("choice")
        saved["dirty"] = false
    }

    private suspend fun showTable(name: String) {
        val doc = document ?: return
        sheet = withContext(Dispatchers.Default) { copy?.inspect(name) ?: doc.inspect(name) }
        pick = null
        saved["table"] = name
    }

    fun openTable(name: String) = runAction { showTable(name) }

    // Check only visible rows. Share the editor lock with updates, including while scrolling.
    suspend fun tableIssue(doc: RomDocument, name: String): RomIssue? = operations.withLock {
        if (doc !== document) return@withLock null
        doc.readOnlyReason ?: withContext(Dispatchers.Default) { copy?.tableIssue(name) }
    }

    fun copySelection(selection: FirmwarePick) = runAction {
        val name = sheet?.view?.info?.name ?: return@runAction
        clipboard = withContext(Dispatchers.Default) {
            copy?.select(name, selection.from, selection.to, selection.part)?.copy()
        }
        message = "Диапазон скопирован"
    }

    fun edit(selection: FirmwarePick, action: RomWorkingCopy.Selection.() -> Unit) {
        val name = sheet?.view?.info?.name ?: return
        update { select(name, selection.from, selection.to, selection.part).action() }
    }

    fun undo() = update { this.undo() }

    private fun update(action: RomWorkingCopy.() -> Unit) = runAction {
        val editor = copy ?: return@runAction
        val name = sheet?.view?.info?.name
        val comparison = withContext(Dispatchers.Default) {
            editor.action()
            editor.compare()
        }
        changes = comparison
        saved["dirty"] = dirty
        canUndo = editor.canUndo
        if (name != null) sheet = withContext(Dispatchers.Default) { editor.inspect(name) }
    }

    fun showReview(mode: ReviewMode, library: RomLibrary, other: RomImage? = null, repair: Boolean = false) = runAction {
        val doc = document ?: return@runAction
        review = withContext(Dispatchers.IO) {
            when (mode) {
                ReviewMode.WORKING -> FirmwareReview(mode, doc.image.name, null, copy!!.compare())
                ReviewMode.PREVIEW -> {
                    val preview = copy!!.preview(catalog!!.images.map { it.name }.toSet(), repair)
                    FirmwareReview(mode, preview.name, preview.checksum, preview.comparison, preview.audit)
                }
                ReviewMode.VERSION, ReviewMode.FILES -> {
                    // An ambiguous second image gets a byte-only comparison.
                    val target = library.open(other!!.hash)
                    val (diff, audit) = doc.reviewFiles(target)
                    FirmwareReview(mode, other.name + " · " + other.hash.take(12), target.checksum, diff,
                        audit.takeUnless { doc.image.simulated || target.image.simulated })
                }
            }
        }
    }
}
