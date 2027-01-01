package com.o2z.subidash.light.service

import android.content.Context
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.RrValueAge
import com.o2z.subidash.light.ssm.AvcsSide
import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.RomRaider
import com.o2z.subidash.light.ssm.RrDefinitions
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmTrace
import com.o2z.subidash.light.ssm.TelemetryCatalogEntry
import com.o2z.subidash.light.ssm.TelemetryEndpoint
import com.o2z.subidash.light.ssm.TelemetryEndpointCatalog
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.withLock

/** Untimed values are valid for other sources. Evict ours before removing their timestamps. */
internal fun evictTelemetryValues(removed: List<RrParam>) {
    if (removed.isEmpty()) return
    Repo.rrValues.update { RomRaider.evictWatchValues(it, removed) }
    RrValueAge.clear(removed.map { it.id })
}

/** A selection keeps the ordered byte groups for this endpoint until the watch or definitions change. */
internal class TelemetrySelection(val definitions: RrDefinitions, val params: List<RrParam>) {
    private val dependencies = params.associateWith { definitions.readList(listOf(it)).toSet() }
    val groups: Collection<Set<Int>> = dependencies.values
    val addresses: IntArray = groups.flatMapTo(linkedSetOf()) { it }.toIntArray()

    fun addressesOf(list: List<RrParam>): Set<Int> = list.flatMapTo(linkedSetOf()) { dependencies[it].orEmpty() }
    fun preferred(ids: Set<String>): Set<Int> = dependencies.filterKeys { it.id in ids }.values.flatten().toSet()
    fun addressesFor(parameter: RrParam): IntArray = dependencies.getValue(parameter).toIntArray()

    /** A rotating read can include old bytes. Only complete, successful readings refresh their own clocks. */
    fun decodeFresh(
        read: IntArray, raw: ByteArray, freshAddresses: Set<Int>, receivedMs: Long, expectedAgeMs: Long,
    ): Map<String, Double> {
        val fresh = params.filter { parameter ->
            val required = dependencies.getValue(parameter)
            required.isNotEmpty() && freshAddresses.containsAll(required)
        }
        if (fresh.isEmpty()) return emptyMap()
        val decoded = definitions.decode(fresh, read, raw).filterValues { it.isFinite() }
        if (decoded.isNotEmpty()) RrValueAge.note(fresh.filter { it.id in decoded }, receivedMs, expectedAgeMs)
        return decoded
    }
}

/** Owns one ROM-specific ECU or TCU watch: definitions, selected addresses, provenance and decode state. */
internal class TelemetryWatch(
    private val context: Context,
    private val dest: Int,
    private val tcu: Boolean,
    private val onAvailabilityChanged: (List<RrParam>) -> Unit,
    private val publish: () -> Unit,
) {
    private var definitions = RrDefinitions.from(emptyList())
    private var selection = TelemetrySelection(definitions, emptyList())
    val params: List<RrParam> get() = selection.params
    var avcsSide: AvcsSide? = null
        private set
    private var avail: List<RrParam> = emptyList()
        set(value) {
            field = value
            avcsSide = if (tcu || value.isEmpty()) null else init?.let { RomRaider.avcsSide(it, value) }
        }
    /** Resolve only against this endpoint, even if building the provenance snapshot failed. */
    private var catalog: TelemetryEndpointCatalog? = null
        set(value) {
            field = value
            definitions = value?.definitions ?: RrDefinitions.from(avail)
        }
    // Preserve the other unit's row offsets even if the catalog for this unit failed to load.
    val availableEntries: List<TelemetryCatalogEntry?> get() = catalog?.entries ?: List(avail.size) { null }
    private val addrs get() = selection.addresses
    private var version = -1
    private var fails = 0
    private var customRomId: String? = null
    private var customDefinitions: Map<String, com.o2z.subidash.light.data.CustomParam> = emptyMap()
    private var priorityVersion = -1
    private var priorityIds: Set<String> = emptySet()
    val groups: Collection<Set<Int>> get() = selection.groups
    var preferred: Set<Int> = emptySet()
        private set

    private fun updatePreferred() {
        preferred = selection.preferred(priorityIds)
    }

    // A separate watch read can seed the display cache but is not part of the next stream frame.
    private var decodedFrame: Map<String, Double> = emptyMap()
    private val defog = DefogTrigger()

    private fun observeDefog(read: IntArray, raw: ByteArray, fresh: Set<Int>, at: Long) {
        val before = Repo.recording.value
        val request = before.defog ?: return
        val p = params.singleOrNull { it.id == "S20" }
        if (p == null || !DefogTrigger.supported(p, init, provenanceFor(p).source) ||
            "S20" in Repo.rrTrustConflicts.value || Repo.rrPolled.value.singleOrNull { it.id == "S20" } != p) {
            defog.reset()
            return
        }
        if (DefogTrigger.ADDRESS !in fresh) return // skipped by a rotating poll
        val value = raw.getOrNull(read.indexOf(DefogTrigger.ADDRESS))?.toInt()?.and(255)
        if (defog.observe(request, value, at, android.os.SystemClock.elapsedRealtime()))
            Repo.recording.compareAndSet(before, before.toggleEpisode())
    }

    fun consumeFrame(): Map<String, Double> = decodedFrame.also { decodedFrame = emptyMap() }

    private fun select(watched: List<RrParam>) {
        decodedFrame = emptyMap()
        defog.reset()
        selection = TelemetrySelection(definitions, watched)
        updatePreferred()
    }

    private fun sessionCurrent(client: SsmClient): Boolean {
        val expected = init ?: return false
        val current = if (tcu) Repo.tcuInit.value else Repo.ecuInit.value
        return EcuLink.client === client && current != null &&
            current.ssmId.equals(expected.ssmId, ignoreCase = true) &&
            current.romId.equals(expected.romId, ignoreCase = true) &&
            current.capabilities.contentEquals(expected.capabilities)
    }

    /** Drop values when a custom address/formula/role changes or when the engine ROM changes. */
    private fun invalidateChangedCustomValues(romId: String?, definitions: List<com.o2z.subidash.light.data.CustomParam>) {
        if (tcu) return
        val normalizedRom = romId?.uppercase()
        val next = definitions.associateBy { it.id }
        val changed = com.o2z.subidash.light.data.CustomParams.changedIds(
            customRomId, customDefinitions.values.toList(), normalizedRom, definitions,
        )
        if (changed.isNotEmpty()) {
            Repo.rrValues.value = Repo.rrValues.value - changed
            RrValueAge.clear(changed)
        }
        customRomId = normalizedRom
        customDefinitions = next
    }

    /** The CarBerry's own VE ticked once by itself, at a connection or at the profile's choice; if unticked, it stays so. */
    private fun tickVe() {
        val settings = Repo.settings
        if (!tcu && !settings.carberryVeTicked && avail.any { it.id == RomRaider.CARBERRY_VE }) {
            settings.carberryVeTicked = true
            settings.watchIds = settings.watchIds + RomRaider.CARBERRY_VE
        }
    }

    fun setup(init: EcuInit) {
        // Reconnecting to the same ROM is still a new sample history, even without a VIN.
        evictTelemetryValues(avail)
        if (!tcu) Repo.rrSession.value++
        this.init = init
        profile = Repo.settings.loggerProfile
        val nextAvail = RomRaider.available(context, init, tcu, profile)
        if (!tcu) invalidateChangedCustomValues(init.romId, com.o2z.subidash.light.data.CustomParams.listForRom(init.romId))
        avail = nextAvail
        catalog = endpointCatalog(init, avail)
        custom = Repo.customVersion.value
        defsSeen = Repo.defsVersion.value
        onAvailabilityChanged(avail)
        tickVe()
        SsmTrace.log("RomRaider: ${avail.size} parameters for ${if (tcu) "TCU" else "ECU"} ROM ${init.romId}")
        version = -1
        select(emptyList())
        answers = false
        publish()
    }

    fun clear() {
        // A new transport/unit must not display the previous unit's cached SSM values.
        evictTelemetryValues(avail)
        avail = emptyList()
        catalog = null
        select(emptyList())
        init = null
        internal = emptySet()
        answers = false
        fails = 0
        version = -1
        priorityVersion = -1
        priorityIds = emptySet()
        if (!tcu) Repo.rrSession.value++
        onAvailabilityChanged(emptyList())
        publish()
    }

    private var internal: Set<String> = emptySet()
    private var init: EcuInit? = null
    private var custom = 0
    /** [Repo.defsVersion] the list was made with: the driver's own RomRaider files and their roles. */
    private var defsSeen = 0
    /** The SSM logger profile the list was made with (CarBerry 4.2 adds its channels for one ROM). */
    var profile = "stock"
        private set

    /** What to read for the ticked parameters. */
    val addresses: IntArray get() = addrs
    /** The last read of [addresses] on their own was answered: they can join the engine unit's stream. */
    var answers = false
        private set

    /** Brings the list up to date with the ticks and the own addresses; true when it changed. */
    fun refresh(): Boolean {
        // Own addresses or definition files added or edited while connected, or another logger profile.
        com.o2z.subidash.light.data.EcuDefs.stamp(context)
        val newProfile = !tcu && profile != Repo.settings.loggerProfile
        val defsChanged = defsSeen != Repo.defsVersion.value
        if (custom != Repo.customVersion.value || defsChanged || newProfile) {
            if (newProfile) profile = Repo.settings.loggerProfile
            val oldIds = avail.map { it.id }.toSet()
            val nextAvail = init?.let { RomRaider.available(context, it, tcu, profile) }.orEmpty()
            if (newProfile || defsChanged) {
                // A definition edit/removal or profile change invalidates both old and newly resolved values.
                val invalid = oldIds + nextAvail.map { it.id }
                Repo.rrValues.value = Repo.rrValues.value - invalid
                RrValueAge.clear(invalid)
            }
            if (!tcu) invalidateChangedCustomValues(
                init?.romId,
                init?.let { com.o2z.subidash.light.data.CustomParams.listForRom(it.romId) }.orEmpty(),
            )
            custom = Repo.customVersion.value
            defsSeen = Repo.defsVersion.value
            avail = nextAvail
            catalog = init?.let { endpointCatalog(it, avail) }
            onAvailabilityChanged(avail)
            tickVe()
            version = -1
        }
        if (!tcu && priorityVersion != Repo.priorityVersion.value) {
            priorityVersion = Repo.priorityVersion.value
            priorityIds = Repo.settings.priorityIds
            updatePreferred()
        }
        if (version == Repo.watchVersion.value && internal == Repo.internalWatch.value) return false
        version = Repo.watchVersion.value
        internal = Repo.internalWatch.value
        val ids = Repo.settings.watchIds + internal
        evictTelemetryValues(params.filter { it.id !in ids })
        select(avail.filter { it.id in ids })
        fails = 0
        answers = false
        publish()
        return true
    }

    private fun endpointCatalog(init: EcuInit, definitions: List<RrParam>): TelemetryEndpointCatalog? {
        val endpoint = if (tcu) TelemetryEndpoint.TCU else TelemetryEndpoint.ECU
        return runCatching {
            val provenance = RomRaider.provenanceFor(context, init, tcu, profile, definitions)
            TelemetryEndpointCatalog(
                endpoint = endpoint,
                romId = init.romId.uppercase(),
                ssmId = init.ssmId,
                entries = definitions.mapIndexed { index, definition ->
                    TelemetryCatalogEntry(endpoint, definition, provenance.getOrElse(index) { com.o2z.subidash.light.ssm.TelemetryProvenance() })
                },
            )
        }.onFailure { SsmTrace.log("telemetry catalog: ${if (tcu) "TCU" else "ECU"} snapshot unavailable: ${it.message}") }
            .getOrNull()
    }

    /** StateFlow can retain an equal row from a previous publication. Never guess among duplicates. */
    fun provenanceFor(definition: RrParam): com.o2z.subidash.light.ssm.TelemetryProvenance {
        val rows = catalog?.entries.orEmpty()
        val entry = rows.firstOrNull { it.definition === definition }
            ?: rows.singleOrNull { it.definition == definition }
        return entry?.provenance ?: com.o2z.subidash.light.ssm.TelemetryProvenance()
    }

    fun catalogIdentity(): Pair<String, String>? = init?.let { it.romId to it.ssmId }

    /** [poll] after a read of [have] ([haveRaw] in its order): only addresses missing from that read are asked for. */
    suspend fun pollAlongside(
        client: SsmClient,
        have: IntArray,
        haveRaw: ByteArray,
        freshAddresses: Set<Int> = have.toSet(),
        expectedAgeMs: Long = RrValueAge.DEFAULT_VALUE_OLD_MS,
        gentle: GentleKLinePoll? = null,
    ) {
        refresh()
        if (addrs.isEmpty()) return
        decodedFrame = emptyMap()
        val missing = addrs.filter { it !in have }.toIntArray()
        if (missing.size == addrs.size) return poll(client, expectedAgeMs, gentle)
        val result = if (missing.isEmpty()) EcuCommandResult.Completed(ByteArray(0)) else readQueued(client, missing, gentle)
        val raw = when (result) {
            is EcuCommandResult.Completed -> result.value
            EcuCommandResult.NotSent -> return
            is EcuCommandResult.OutcomeUnknown -> {
                result.cause?.let { throw it }
                return
            }
            is EcuCommandResult.Failed -> throw result.cause
        }
        var pruneNeeded = false
        val accepted = EcuLink.mutex.withLock {
            if (!sessionCurrent(client)) false
            else if (raw == null) {
                answers = false
                pruneNeeded = ++fails >= 3
                true
            } else {
                fails = 0
                answers = true
                take(have + missing, haveRaw + raw, freshAddresses + missing.toSet(), expectedAgeMs)
                true
            }
        }
        if (!accepted) return
        if (raw == null && pruneNeeded) prune(client, gentle)
    }

    suspend fun poll(
        client: SsmClient,
        expectedAgeMs: Long = RrValueAge.DEFAULT_VALUE_OLD_MS,
        gentle: GentleKLinePoll? = null,
    ) {
        refresh()
        if (addrs.isEmpty()) return
        val result = readQueued(client, addrs, gentle)
        val raw = when (result) {
            is EcuCommandResult.Completed -> result.value
            EcuCommandResult.NotSent -> return
            is EcuCommandResult.OutcomeUnknown -> {
                result.cause?.let { throw it }
                return
            }
            is EcuCommandResult.Failed -> throw result.cause
        }
        var pruneNeeded = false
        val accepted = EcuLink.mutex.withLock {
            if (!sessionCurrent(client)) false
            else if (raw == null) {
                answers = false
                pruneNeeded = ++fails >= 3
                true
            } else {
                fails = 0
                answers = true
                take(addrs, raw, addrs.toSet(), expectedAgeMs)
                true
            }
        }
        if (!accepted) return
        if (raw == null && pruneNeeded) prune(client, gentle)
    }

    private suspend fun readQueued(
        client: SsmClient,
        addresses: IntArray,
        gentle: GentleKLinePoll?,
    ): EcuCommandResult<ByteArray?> {
        if (gentle != null && dest == SsmClient.ECU) {
            return gentle.read(addresses, groups) { sessionCurrent(client) }
        }
        return EcuLink.executeSsmCommandResult(
            kind = EcuCommandKind.POLL,
            expectedClient = client,
        ) {
            if (!sessionCurrent(client)) throw kotlinx.coroutines.CancellationException("Telemetry watch belongs to a stale SSM init")
            markTransportStarted()
            client.read(addresses, dest)
        }
    }

    fun addressesOf(list: List<RrParam>): Set<Int> = selection.addressesOf(list)

    fun take(
        read: IntArray,
        raw: ByteArray,
        freshAddresses: Set<Int> = read.take(raw.size).toSet(),
        expectedAgeMs: Long = RrValueAge.DEFAULT_VALUE_OLD_MS,
        receivedMs: Long = android.os.SystemClock.elapsedRealtime(),
    ) {
        decodedFrame = emptyMap()
        if (params.isEmpty()) return
        if (!tcu) observeDefog(read, raw, freshAddresses, receivedMs)
        val decoded = selection.decodeFresh(read, raw, freshAddresses, receivedMs, expectedAgeMs)
        if (decoded.isEmpty()) return
        decodedFrame = decoded
        Repo.rrValues.update { it + decoded }
    }

    /** The unit keeps refusing the request: keep only the parameters that answer on their own. */
    private suspend fun prune(client: SsmClient, gentle: GentleKLinePoll?) {
        val original = selection
        val ok = ArrayList<RrParam>(original.params.size)
        for (parameter in original.params) {
            val addresses = original.addressesFor(parameter)
            if (addresses.isEmpty()) continue
            when (val result = readQueued(client, addresses, gentle)) {
                is EcuCommandResult.Completed -> if (result.value != null) ok += parameter
                EcuCommandResult.NotSent -> return
                is EcuCommandResult.OutcomeUnknown -> {
                    result.cause?.let { throw it }
                    return
                }
                is EcuCommandResult.Failed -> throw result.cause
            }
        }
        val applied = EcuLink.mutex.withLock {
            if (!sessionCurrent(client) || selection !== original || definitions !== original.definitions) false
            else {
                val dropped = original.params - ok.toSet()
                SsmTrace.log("RomRaider: dropped ${dropped.joinToString(" ") { it.id }}")
                evictTelemetryValues(dropped)
                select(ok)
                fails = 0
                publish()
                true
            }
        }
        if (!applied) return
    }
}
