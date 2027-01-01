package com.o2z.subidash.light.data

/**
 * What the record button of the «Лог» screen says about this run: the file is written as the engine runs ([AUTO]),
 * held with the file left open ([PAUSED]), or closed until the driver starts again ([STOPPED]). Back to [AUTO] when
 * the engine stops, so the next drive is recorded as usual.
 */
enum class LogCtl { AUTO, PAUSED, STOPPED }

/** Session is deliberately not persisted. A button from an old screen cannot start the next connection. */
data class Recording(
    val session: Any? = null, val manual: Boolean = false, val mode: LogCtl = LogCtl.AUTO,
    val episode: Any? = null,
    val defog: Any? = null,
) {
    /** A fresh token also separates a stop/start pair between two frames. */
    fun toggleEpisode() = if (session == null) this else copy(episode = if (episode == null) Any() else null)

    fun forFrame(engine: Boolean, enabled: Boolean): Recording =
        if (!manual && (!engine || !enabled) && mode != LogCtl.AUTO) copy(mode = LogCtl.AUTO) else this

    fun active(engine: Boolean, enabled: Boolean) = session != null && (manual || (engine && enabled))
    fun start() = if (session == null) this else copy(manual = true, mode = LogCtl.AUTO)
    fun stop() = copy(manual = false, mode = LogCtl.STOPPED)
    fun pause() = copy(mode = if (mode == LogCtl.PAUSED) LogCtl.AUTO else LogCtl.PAUSED)
}
