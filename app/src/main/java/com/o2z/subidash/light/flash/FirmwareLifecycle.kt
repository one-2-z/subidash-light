package com.o2z.subidash.light.flash

import com.o2z.subidash.light.data.UpdateRunGate
import com.o2z.subidash.light.ecuflash.FirmwareRefusal
import com.o2z.subidash.light.ecuflash.Refusal
import com.o2z.subidash.light.service.ServiceRestoreAdmission
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException

/** Run on IO. The interruption marker is independent of the last verified simulator backup. */
internal class FirmwareLifecycle(
    private val directory: () -> File,
    private val updates: UpdateRunGate,
    private val foreground: () -> Boolean,
    private val demo: () -> Boolean,
    private val installing: () -> Boolean,
    private val elapsedMs: () -> Long,
) {
    private val marker get() = File(directory(), "ecu-simulation.pending")

    fun interrupted(): Boolean {
        // A replacement screen can be created while the previous owner's finally is still running.
        if (updates.simulating) throw FirmwareRefusal(Refusal.BUSY)
        return marker.exists() && !updates.simulating
    }

    private fun acquire() = updates.beginSimulation()
        ?: throw FirmwareRefusal(if (updates.simulating) Refusal.BUSY else Refusal.UPDATE)

    fun acknowledge() {
        val token = acquire()
        try {
            val file = marker
            if (file.exists() && (!file.isFile || !file.delete())) throw IOException()
        } finally {
            updates.endSimulation(token)
        }
    }

    suspend fun <T : Any> run(action: suspend (check: () -> Unit) -> T): T = admitted(true, LIMIT_MS, action)

    // Reviewing an operation has its own durable journal. Never consume or create a backup marker.
    suspend fun <T : Any> review(action: suspend (check: () -> Unit) -> T): T = admitted(false, LIMIT_MS, action)

    suspend fun <T : Any> trial(action: suspend (check: () -> Unit) -> T): T = admitted(false, 60_000, action)

    private suspend fun <T : Any> admitted(markRead: Boolean, limitMs: Long, action: suspend (check: () -> Unit) -> T): T {
        currentCoroutineContext().ensureActive()
        if (!foreground()) throw FirmwareRefusal(Refusal.BACKGROUND)
        if (demo()) throw FirmwareRefusal(Refusal.DEMO)
        val token = acquire()
        try {
            val admission = ServiceRestoreAdmission.tryForSimulation() ?: throw FirmwareRefusal(Refusal.RESTARTING)
            return admission.use {
                if (installing()) throw FirmwareRefusal(Refusal.UPDATE)
                val file = if (markRead) marker else null
                if (file != null && !file.createNewFile()) throw FirmwareRefusal(Refusal.UNFINISHED)
                try {
                    file?.outputStream()?.use { out ->
                        out.write(1)
                        out.fd.sync()
                    }
                    if (!foreground()) throw FirmwareRefusal(Refusal.BACKGROUND)
                    val start = elapsedMs()
                    withTimeoutOrNull(limitMs) {
                        // elapsedRealtime includes deep sleep, whereas a scheduled timeout can arrive late.
                        fun check() {
                            coroutineContext.ensureActive()
                            if (elapsedMs() - start !in 0L until limitMs) throw FirmwareRefusal(Refusal.DEADLINE)
                            if (!markRead && !foreground()) throw FirmwareRefusal(Refusal.BACKGROUND)
                            if (demo()) throw FirmwareRefusal(Refusal.DEMO)
                        }
                        check()
                        action(::check).also { check() }
                    } ?: throw FirmwareRefusal(Refusal.DEADLINE)
                } finally {
                    if (file != null && !file.delete()) throw IOException()
                }
            }
        } finally {
            updates.endSimulation(token)
        }
    }

    private companion object {
        const val LIMIT_MS = 10_000L
    }
}
