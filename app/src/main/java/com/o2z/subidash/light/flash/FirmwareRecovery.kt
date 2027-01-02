package com.o2z.subidash.light.flash

import com.o2z.subidash.light.ecuflash.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One process owner. Reading the journal at startup never opens a port or replays a command. */
internal class FirmwareRecovery(
    val archive: SimulationArchive,
    val lifecycle: FirmwareLifecycle,
    val unit: SimulatedUnit = SimulatedUnit(),
    val adapters: FirmwareAdapterSession = simulationPorts(unit.profile),
) {
    enum class Step { IDLE, STARTING, READING, SAVING, TRIAL, CONFIRM, WRITING, RESTORING }
    enum class Decision { CANCEL, APPLY, INTERRUPT }

    // Keep a live observation distinct from the last durable record, including on storage failure.
    class State(
        val log: SimulationLog,
        val step: Step = Step.IDLE,
        val failure: Refusal? = null,
        val matched: Boolean = false,
        val plan: SimPlan? = null,
    ) {
        val busy get() = step != Step.IDLE
        internal val choice = if (step == Step.CONFIRM) CompletableDeferred<Decision>() else null
    }

    private val journal = archive.journal
    private val changes = SimulationChanges(archive, unit)
    private val current = MutableStateFlow(State(journal.status()))
    val state = current.asStateFlow()

    fun refresh() {
        val shown = current.value
        if (shown.busy) return
        val log = journal.status()
        if (log != shown.log || !log.blocked && shown.failure != null) current.compareAndSet(shown, State(log))
    }

    fun attachment(entry: SimulationLog.Entry) = attachment(entry.receipt)
    fun attachment(receipt: SimulationReceipt) = adapters.choices(receipt.id.profile)
        .singleOrNull { it.name == receipt.adapter }

    fun decide(shown: State, decision: Decision) {
        if (shown === current.value) shown.choice?.complete(decision)
    }

    suspend fun tryVersion(shown: State, receipt: SimulationReceipt, selected: SimulatedAdapter, version: SimVersion) {
        if (shown.log.blocked) return
        execute(shown, Step.TRIAL) { check ->
            if (selected !== attachment(receipt)) throw FirmwareRefusal(Refusal.TRANSPORT)
            val result = adapters.use(selected, receipt.id.profile) { port ->
                fun active() { check(); port() }
                val plan = changes.trial(shown.log, receipt, selected.name, version, ::active)
                try {
                    val prompt = State(shown.log, Step.CONFIRM, plan = plan)
                    current.value = prompt
                    val response = prompt.choice!!
                    // Keep one lease from the probe through confirmation. Losing it invalidates the probe.
                    while (!response.isCompleted) {
                        withTimeoutOrNull(250L) { response.await() }
                        active()
                    }
                    val decision = response.await()
                    if (decision == Decision.CANCEL) return@use OptionalResult(null)
                    current.value = State(shown.log, Step.WRITING, plan = plan)
                    OptionalResult(changes.apply(plan, selected.name, true, decision == Decision.INTERRUPT, ::active))
                } finally {
                    changes.discard(plan)
                }
            }
            result.evidence?.let { evidence ->
                check()
                changes.close(evidence)
            }
        }
    }

    private class OptionalResult(val evidence: VerifiedChange?)

    suspend fun restoreOriginal(shown: State, selected: SimulatedAdapter) {
        val entry = shown.log as? SimulationLog.Entry ?: return
        val change = entry.change ?: return
        if (change.stage == ChangeStage.RESTORED) return
        execute(shown, Step.RESTORING) { check ->
            if (archive.latest() != entry.receipt) throw FirmwareRefusal(Refusal.BACKUP)
            if (selected !== attachment(entry)) throw FirmwareRefusal(Refusal.TRANSPORT)
            val evidence = adapters.use(selected, entry.receipt.id.profile) { port ->
                changes.restore(entry, selected.name, true) { check(); port() }
            }
            check()
            changes.close(evidence)
        }
    }

    suspend fun rehearse(shown: State, receipt: SimulationReceipt) {
        if (shown.log.blocked) return
        execute(shown, Step.STARTING) { check ->
            check()
            journal.interruptExercise(shown.log, receipt)
        }
    }

    suspend fun review(shown: State, selected: SimulatedAdapter) {
        val entry = shown.log as? SimulationLog.Entry ?: return
        if (!entry.blocked || entry.change != null) return
        execute(shown, Step.READING) { check ->
            // Reject an obsolete dialog or missing backup before touching the adapter.
            if (journal.status() != entry) throw FirmwareRefusal(Refusal.STALE)
            if (archive.latest() != entry.receipt) throw FirmwareRefusal(Refusal.BACKUP)
            check()
            if (selected !== attachment(entry)) throw FirmwareRefusal(Refusal.TRANSPORT)
            val evidence = adapters.use(selected, entry.receipt.id.profile) { checkPort ->
                val reader = FirmwareSimulator(unit, MemoryBackupStore())
                journal.compare(entry, selected.name, reader) { check(); checkPort() }
            }
            current.value = State(entry, Step.SAVING, matched = true)
            check()
            journal.finish(evidence)
        }
    }

    private suspend fun execute(shown: State, step: Step, action: suspend (() -> Unit) -> Unit) {
        if (shown.busy || !current.compareAndSet(shown, State(shown.log, step))) return
        var failure: Refusal? = null
        try {
            if (step == Step.TRIAL) lifecycle.trial(action) else lifecycle.review(action)
        } catch (cancelled: CancellationException) {
            failure = Refusal.INTERRUPTED
            throw cancelled
        } catch (error: FirmwareRefusal) {
            failure = error.reason
        } catch (_: Exception) {
            failure = Refusal.STORAGE
        } finally {
            val log = journal.status()
            val matched = current.value.matched &&
                (log as? SimulationLog.Entry)?.operation == (shown.log as? SimulationLog.Entry)?.operation
            current.value = State(log, failure = failure, matched = matched)
        }
    }
}
