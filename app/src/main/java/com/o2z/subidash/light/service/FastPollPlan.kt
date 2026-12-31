package com.o2z.subidash.light.service

/** Only confirmed starts survive a reconnect within this service. Keep exact, ordered lists. */
internal class FastPollStarts {
    data class Profile(
        val rom: String, val ssm: String, val adapter: String, val logger: String,
        val base: List<Int>, val watch: List<Int>, val limit: Int,
    )
    enum class Mode { COMBINED, BASE }

    // The watch can be edited arbitrarily often. Bound the number of retained snapshots.
    private val confirmed = object : LinkedHashMap<Profile, Mode>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Profile, Mode>) = size > 32
    }

    fun preferred(profile: Profile): Mode? = confirmed[profile]
    fun remember(profile: Profile, mode: Mode) { confirmed[profile] = mode }
    fun clear() = confirmed.clear()
}

/**
 * Owned by one ECU session. A successful ordinary read is required before adding the
 * watch to a stream, but does not prove that this ECU accepts the longer continuous read.
 * Keep the entire watch together: its last bytes may belong to a multi-byte formula.
 */
internal class FastPollPlan(
    private val base: IntArray,
    private val starts: FastPollStarts = FastPollStarts(),
    private val rom: String = "",
    private val ssm: String = "",
    private val adapter: String = "",
) {
    private var selection: FastPollStarts.Profile? = null
    private var candidate: FastPollStarts.Mode? = null
    private var transientFallback = false
    /** Connection-wide evidence for the restart policy, never inherited from a previous session. */
    var confirmed = false
        private set
    var separate = false
        private set

    fun select(watched: IntArray, answered: Boolean, limit: Int, logger: String = "stock"): IntArray {
        val profile = FastPollStarts.Profile(rom, ssm, adapter, logger, base.toList(), watched.toList(), limit)
        if (profile != selection) {
            selection = profile
            separate = false
            transientFallback = false
        }
        candidate = null
        if (!answered) return base
        val extra = watched.filterNot { it in base }.distinct()
        if (extra.isEmpty()) return base
        if (base.size + extra.size > limit) {
            separate = true
            return base
        }
        // A remembered choice never substitutes for an independent watch read in this session.
        if (starts.preferred(profile) == FastPollStarts.Mode.BASE) separate = true
        if (separate) {
            if (!transientFallback) candidate = FastPollStarts.Mode.BASE
            return base
        }
        candidate = FastPollStarts.Mode.COMBINED
        return base + extra
    }

    /** One or two answers may be single replies. Only count validated frames from this start. */
    fun frame(run: Int) {
        if (run != CONFIRM_FRAMES) return
        confirmed = true
        val profile = selection ?: return
        val mode = candidate ?: return
        if (rom.isNotBlank() && ssm.isNotBlank() && adapter.isNotBlank()) starts.remember(profile, mode)
    }

    /** Only a definite refusal or silence before the first frame may take this path.
     * The caller returns to the session loop to recheck ownership before starting the base.
     */
    fun retryBase(frames: Int, stopped: Boolean, passive: Boolean, retired: Boolean, cranking: Boolean = false): Boolean {
        if (candidate != FastPollStarts.Mode.COMBINED || frames != 0 || !stopped || passive || retired) return false
        candidate = null
        separate = true
        // A starter dip says nothing about the extended list. Keep this fallback local.
        transientFallback = cranking
        return true
    }

    companion object {
        const val CONFIRM_FRAMES = 3
    }
}
