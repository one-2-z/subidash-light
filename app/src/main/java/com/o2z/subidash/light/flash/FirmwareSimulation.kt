package com.o2z.subidash.light.flash

import com.o2z.subidash.light.ecuflash.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException

/** One synthetic read per Ready instance. UI observers cannot replay a completed request. */
internal class FirmwareSimulation(
    private val store: BackupStore = MemoryBackupStore(),
    adapters: FirmwareAdapterSession? = null,
    private val lifecycle: FirmwareLifecycle? = null,
    private val archive: SimulationArchive? = null,
    private val blockDelayMs: Long = 0,
    private val unit: SimulatedUnit = SimulatedUnit(),
) {
    val profile = unit.profile

    private val session = adapters ?: simulationPorts(profile)

    sealed interface State
    class Ready(val adapters: List<SimulatedAdapter>, val last: SimulationReceipt?) : State
    object Checking : State
    class Running(private val job: Job, val adapter: String) : State {
        private val updates = MutableStateFlow(ReadProgress(ReadStage.PREPARING, 0))
        val progress = updates.asStateFlow()

        @Synchronized fun advance(value: ReadProgress) { updates.value = value }
        @Synchronized fun cancel() {
            if (progress.value.stage == ReadStage.PREPARING || progress.value.stage == ReadStage.READING) job.cancel()
        }
    }
    class Verified(val id: BackupId, val adapter: String, val receipt: SimulationReceipt?) : State
    class Failed(val reason: Refusal) : State

    private var last: SimulationReceipt? = null
    private fun ready() = Ready(session.choices(profile), last)
    private fun loadReady(): Ready {
        last = archive?.latest()
        return ready()
    }
    private val current = MutableStateFlow<State>(if (lifecycle == null && archive == null) ready() else Checking)
    val state = current.asStateFlow()

    fun restore() {
        if (current.value !== Checking) return
        val result = try {
            if (lifecycle?.interrupted() == true) Failed(Refusal.UNFINISHED) else loadReady()
        } catch (failure: FirmwareRefusal) {
            Failed(failure.reason)
        } catch (_: Exception) {
            Failed(Refusal.STORAGE)
        }
        current.compareAndSet(Checking, result)
    }

    fun acknowledge(shown: Failed) {
        if (shown.reason != Refusal.UNFINISHED || !current.compareAndSet(shown, Checking)) return
        current.value = try {
            lifecycle?.acknowledge()
            loadReady()
        } catch (failure: FirmwareRefusal) {
            Failed(failure.reason)
        } catch (_: Exception) {
            Failed(Refusal.STORAGE)
        }
    }

    fun cancel(shown: Running) {
        if (current.value === shown) shown.cancel()
    }

    suspend fun run(request: Ready, selected: SimulatedAdapter) {
        val running = Running(currentCoroutineContext().job, selected.name)
        if (!current.compareAndSet(request, running)) return
        current.value = try {
            if (selected !in request.adapters) throw FirmwareRefusal(Refusal.TRANSPORT)
            suspend fun read(checkLife: () -> Unit): Verified {
                archive?.journal?.requireClear()
                return session.use(selected, profile) { checkPort ->
                    runInterruptible {
                        fun backup(destination: BackupStore) = FirmwareSimulator(unit, destination).backup(
                            profile,
                            progress = { update ->
                                running.advance(update)
                                // Model the virtual link on IO. Cancellation interrupts the wait immediately.
                                if (blockDelayMs > 0 && update.stage == ReadStage.READING) Thread.sleep(blockDelayMs)
                            },
                            checkConnection = { checkLife(); checkPort() },
                        )
                        if (archive == null) Verified(backup(store), selected.name, null)
                        else {
                            val receipt = archive.capture(selected.name, ::backup)
                            Verified(receipt.id, selected.name, receipt)
                        }
                    }
                }
            }
            (lifecycle?.run(::read) ?: read {}).also { last = it.receipt }
        } catch (failure: FirmwareRefusal) {
            Failed(failure.reason)
        } catch (cancelled: CancellationException) {
            current.value = Failed(Refusal.INTERRUPTED)
            throw cancelled
        } catch (_: IOException) {
            Failed(Refusal.STORAGE)
        } catch (_: SecurityException) {
            Failed(Refusal.STORAGE)
        } catch (_: Exception) {
            Failed(Refusal.INTERRUPTED)
        }
    }

    fun dismiss(shown: State) {
        if (shown is Running || shown === Checking || (shown is Failed && shown.reason == Refusal.UNFINISHED)) return
        current.compareAndSet(shown, ready())
    }
}
