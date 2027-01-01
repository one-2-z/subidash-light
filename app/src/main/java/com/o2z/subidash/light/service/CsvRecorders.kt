package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.LogCtl
import com.o2z.subidash.light.data.Recording
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Both writers receive exactly the same row, source values and wall-clock timestamp. */
internal class CsvFrame(
    val row: LogRow,
    val values: Map<String, Double>,
    val choice: CsvChoice,
    val layout: CsvLayout,
    val columns: List<LogColumn>,
    val elapsed: Long,
)

/** Called only by the polling loop. UI actions change control, never the open files. */
internal class CsvRecorders(
    private val control: MutableStateFlow<Recording>,
    mainName: MutableStateFlow<String?>,
    episodeName: MutableStateFlow<String?>,
    private val open: (CsvFrame, Boolean) -> CsvLogger,
    private val recordingFailed: (episode: Boolean) -> Unit,
) {
    private var vehicle: LogVehicle? = null
    private val main = Output(mainName, false)
    private val episode = Output(episodeName, true)
    private var token: Any? = null

    fun close() {
        control.value = Recording()
        vehicle = null
        token = null
        main.close()
        episode.close()
    }

    fun record(car: LogVehicle, running: Boolean, enabled: Boolean, sample: () -> CsvFrame) {
        if (vehicle != car) {
            close()
            vehicle = car
            control.value = Recording(session = Any())
        }
        control.update { it.forFrame(running, enabled) }
        val request = control.value
        if (token !== request.episode) {
            episode.close()
            token = request.episode
        }
        val mode = if (request.active(running, enabled)) request.mode else LogCtl.STOPPED
        when (mode) {
            LogCtl.STOPPED -> main.close()
            LogCtl.PAUSED -> if (!main.flush()) stopMain(request)
            LogCtl.AUTO -> Unit
        }
        if (mode != LogCtl.AUTO && token == null) return
        val frame = sample()
        if (mode == LogCtl.AUTO && !main.write(frame)) stopMain(request)
        if (token != null && !episode.write(frame)) {
            control.update { if (it.episode === token) it.copy(episode = null) else it }
            token = null
            episode.close(failed = true)
        }
    }

    private fun stopMain(request: Recording) {
        // Leave a more recent UI command, the independent episode and defog controls alone.
        control.update {
            if (it.session === request.session && it.manual == request.manual && it.mode == request.mode)
                it.stop() else it
        }
        main.close(failed = true)
    }

    private inner class Output(private val name: MutableStateFlow<String?>, private val isEpisode: Boolean) {
        private var plan = CsvPlan()
        private var logger: CsvLogger? = null

        fun write(frame: CsvFrame): Boolean = csvIo {
            val action = plan.next(frame.layout, frame.choice, frame.elapsed)
            if (action == CsvPlan.Action.OPEN) release()
            val file = logger ?: open(frame, isEpisode).also {
                logger = it
                name.value = it.file.name
            }
            file.write(frame.row, frame.values, frame.choice.off)
        }

        fun flush(): Boolean = csvIo { logger?.flush() }

        private fun release() {
            val file = logger ?: return
            try {
                file.close()
            } finally {
                logger = null
                name.value = null
            }
        }

        fun close(failed: Boolean = false) {
            // Even a failed open can have advanced the plan. Report at most once per file.
            if (logger == null && !failed) return
            val closed = csvIo { release() }
            plan = CsvPlan()
            if (failed || !closed) recordingFailed(isEpisode)
        }
    }
}
