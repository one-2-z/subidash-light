package com.o2z.subidash.light.service

import android.content.Context
import androidx.core.content.edit
import com.o2z.subidash.light.data.Repo
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/** The [Analyzer] in the app: its memory in the preferences, its findings through [Alerts], the last idle sample. */
object RulesHost {
    /** The last half minute of warm idle (for «Проверка»), restored at start. */
    val idle = MutableStateFlow<IdleSample?>(null)
    /** Where the idle measurement stands (every condition and its value), once a second; null = no data yet. */
    val idleStatus = MutableStateFlow<IdleStatus?>(null)
    /** Earlier idle samples, oldest first, one per half hour at most: the trend (a MAF getting dirty, a leak growing). */
    val idleHistory = MutableStateFlow<List<IdleSample>>(emptyList())
    /** The knock map, the spool trend, the last pull, the gears: «Мониторинг → Откаты и наддув». */
    val diag = MutableStateFlow(DiagState())
    /** The ECU's A/F reading is a constant 14.7 (no sensor): the AFR card says «нет ШДК» instead. */
    val noWideband = MutableStateFlow(false)

    val idleProfile = MutableStateFlow("")
    internal var oilEngine: String? = null
        private set
    internal fun idleKey(engine: com.o2z.subidash.light.ssm.EngineInfo, vin: String): String {
        if (engine.source == "демо") return "demo"
        val car = com.o2z.subidash.light.data.DtcHistory.carKey(vin) ?: engine.romId?.takeIf { it.isNotBlank() } ?: return ""
        return "$car/${engine.romId.orEmpty()}/${engine.family}/${engine.code}/${engine.turbo}"
    }

    private var litresFor: Pair<String?, Float?>? = null
    private var profileFor: Pair<String, com.o2z.subidash.light.ssm.EngineProfile>? = null

    /** The displacement [displacement] found for the connected ROM, for places without a Context (gauges, the log); null before it ran. */
    fun displacementNow(): Float? = litresFor?.takeIf { it.first == Repo.ecuInit.value?.romId }?.second

    /** Engine displacement by what the ECU says (EJ20 2.0, EJ25 2.5…), null when the size isn't known; cached per ROM. */
    fun displacement(ctx: Context): Float? {
        val rom = Repo.ecuInit.value?.romId
        litresFor?.let { (r, l) -> if (r == rom) return l }
        val family = runCatching { com.o2z.subidash.light.ssm.EngineId.detect(ctx).family }.getOrDefault("EJ")
        val l = litresOf(family)
        litresFor = rom to l
        return l
    }

    /** Litres of an engine family (EJ20 2.0, EJ25 2.5…), null for one of no single size ("EJ", "FB"). */
    fun litresOf(family: String): Float? =
        when (family) { "EJ20", "FA20" -> 2.0f; "EJ22" -> 2.2f; "EJ25" -> 2.5f; "EZ30" -> 3.0f; "EZ36" -> 3.6f; else -> null }

    /**
     * What is normal for this engine, by what the ECU says; cached per ROM and for whatever else detect goes by (boost
     * seen, a sports ECU, the demo). Another make never gets a Subaru's numbers, not even the last connected one's.
     */
    fun profile(ctx: Context): com.o2z.subidash.light.ssm.EngineProfile {
        val other = com.o2z.subidash.light.data.CarKind.other.value
        val state = "${Repo.ecuInit.value?.romId} ${Repo.vin.value} ${Repo.guard.value.turboCar} $other ${com.o2z.subidash.light.data.CanEcu.active} ${Repo.settings.demo} ${Repo.linkDemo.value} ${Repo.obdMode.value} ${Repo.link.value}"
        profileFor?.let { (s, p) -> if (s == state) return p }
        val engine = runCatching { com.o2z.subidash.light.ssm.EngineId.detect(ctx) }.getOrNull()
        val key = engine?.let { historyKey(ctx, it, other) }.orEmpty()
        if (key != idleProfile.value) {
            analyzer?.discardIdleWindow()
            loadIdle(ctx, key)
        }
        val p = if (other || engine == null) com.o2z.subidash.light.ssm.EngineProfiles.GENERIC
            else com.o2z.subidash.light.ssm.EngineProfiles.of(engine)
        oilEngine = engine?.code?.takeIf {
            p.sure && it.startsWith("EJ") && !Repo.settings.demo && !Repo.obdMode.value &&
                !Repo.ecuInit.value?.romId.isNullOrEmpty()
        }
        profileFor = state to p
        Repo.engineProfile.value = p
        return p
    }

    /** IAM at the start of the last drive before [timeMs], from the guard's IAM log. */
    private fun iamLogBefore(timeMs: Long): Float? = runCatching {
        val a = org.json.JSONArray(Repo.settings.iamLog)
        (0 until a.length()).map { a.getJSONObject(it) }.lastOrNull { it.getLong("t") < timeMs }?.getDouble("v")?.toFloat()
    }.getOrNull()

    private fun toJson(s: IdleSample): JSONObject {
        val v = JSONObject(); s.values.forEach { (k, x) -> v.put(k, x.toDouble()) }
        return JSONObject().put("t", s.timeMs).put("v", v)
    }

    private fun fromJson(o: JSONObject): IdleSample {
        val v = o.getJSONObject("v")
        return IdleSample(o.getLong("t"), v.keys().asSequence().associateWith { v.getDouble(it).toFloat() })
    }

    /** A new sample: the latest one replaces a sample of the same half hour, the list keeps the last 40. */
    internal fun addToHistory(list: List<IdleSample>, s: IdleSample, sameStopMs: Long = 30 * 60_000L): List<IdleSample> {
        val last = list.lastOrNull()
        val kept = if (last != null && s.timeMs - last.timeMs < sameStopMs) list.dropLast(1) else list
        return (kept + s).takeLast(40)
    }

    private class Store(ctx: Context) : RuleStore {
        private val p = ctx.applicationContext.getSharedPreferences("analyzer", Context.MODE_PRIVATE)
        private val journal = java.io.File(ctx.getExternalFilesDir(null), "logs/knock.csv")
        override var lastRunMs: Long
            get() = p.getLong("lastRun", 0L)
            set(v) = p.edit { putLong("lastRun", v) }
        override var lastIam: Float
            get() = p.getFloat("lastIam", Float.NaN)
            set(v) = p.edit { putFloat("lastIam", v) }
        override var iamResetMs: Long
            // Never trust the old "iamReset" key: older builds inferred it from IAM alone.
            get() {
                val rom = Repo.ecuInit.value?.romId ?: return 0L
                return if (rom == p.getString("clearedEcuRom", null)) p.getLong("clearedEcuAt", 0L) else 0L
            }
            set(v) = p.edit { putLong("clearedEcuAt", v) }
        override var boostBase: Float
            get() = p.getFloat("boostBase", 0f)
            set(v) = p.edit { putFloat("boostBase", v) }
        override var boostNorm: String
            get() = p.getString("boostNorm", "").orEmpty()
            set(v) = p.edit { putString("boostNorm", v) }
        override var lastAfLearn: Float
            get() = p.getFloat("lastAfLearn", Float.NaN)
            set(v) = p.edit { putFloat("lastAfLearn", v) }
        override var ambientC: Float
            get() = p.getFloat("ambientC", 0f)
            set(v) = p.edit { putFloat("ambientC", v) }
        override var ambientMs: Long
            get() = p.getLong("ambientMs", 0L)
            set(v) = p.edit { putLong("ambientMs", v) }
        override var gears: String
            get() = p.getString("gears", "").orEmpty()
            set(v) = p.edit { putString("gears", v) }
        override var spool: String
            get() = p.getString("spool", "").orEmpty()
            set(v) = p.edit { putString("spool", v) }
        // the all-time knock map: a few KB, saved at most every half minute (see Analyzer.commit)
        override var knockMap: String
            get() {
                val raw = p.getString("knockMap", "").orEmpty()
                val updated = KnockMigration.upgrade(raw, journal) ?: return raw
                p.edit { putString("knockMap", updated) }
                return updated
            }
            set(v) = p.edit { putString("knockMap", v) }
        override var spikeDrives: Int
            get() = p.getInt("spikeDrives", 0)
            set(v) = p.edit { putInt("spikeDrives", v) }
        override var spikeLastMs: Long
            get() = p.getLong("spikeLastMs", 0L)
            set(v) = p.edit { putLong("spikeLastMs", v) }
        override fun lastRefillMs(): Long? = runCatching { Repo.db.refills().maxOfOrNull { it.timeMs } }.getOrNull()
        override fun iamBefore(timeMs: Long) = iamLogBefore(timeMs)
    }

    /** The idle history lives in a file of its own: the rules' small values are saved every minute, this ~16 KB is not. */
    private fun histPrefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("idle_history", Context.MODE_PRIVATE)

    /** This car's own idle samples from storage, dropping whatever the demo showed. */
    fun restore(ctx: Context) {
        profileFor = null
        val engine = runCatching { com.o2z.subidash.light.ssm.EngineId.detect(ctx) }.getOrNull()
        val key = engine?.let { historyKey(ctx, it, com.o2z.subidash.light.data.CarKind.other.value) }.orEmpty()
        loadIdle(ctx, key)
    }

    private fun historyKey(ctx: Context, engine: com.o2z.subidash.light.ssm.EngineInfo, other: Boolean): String {
        if (Repo.settings.demo) return "demo"
        if (other || Repo.linkDemo.value || Repo.obdMode.value ||
            (engine.source == "прошлое" && Repo.link.value == com.o2z.subidash.light.data.LinkState.CONNECTED)) return ""
        val base = idleKey(engine, "")
        val h = histPrefs(ctx)
        if (engine.source == "прошлое") return h.getString("last/$base", null) ?: base
        val key = idleKey(engine, Repo.vin.value)
        if (base.isNotBlank()) h.edit { putString("last/$base", key) }
        return key
    }

    private fun loadIdle(ctx: Context, key: String) {
        val h = histPrefs(ctx)
        val stored = key.isNotEmpty() && key != "demo"
        // Pre-0.71 stored just the last ROM. Migrate once, only into that ROM's profile.
        if (stored && h.contains("idleHist") && Repo.settings.lastRomId.isNotBlank() &&
            key.startsWith("${Repo.settings.lastRomId}/") && !h.contains("history/$key")) {
            h.edit {
                putString("history/$key", h.getString("idleHist", null))
                remove("idleHist")
                remove("idle")
            }
        }
        val list = if (!stored) emptyList() else runCatching {
            val a = org.json.JSONArray(h.getString("history/$key", "[]"))
            List(a.length()) { fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())
        idle.value = list.lastOrNull()
        idleHistory.value = list
        idleProfile.value = key
    }

    /** Called only after the engine ECU positively acknowledged the existing SSM clear. */
    fun recordEngineClear(ctx: Context, rom: String) {
        if (rom.isBlank() || Repo.ecuInit.value?.romId != rom || Repo.settings.demo) return
        ctx.applicationContext.getSharedPreferences("analyzer", Context.MODE_PRIVATE).edit {
            putString("clearedEcuRom", rom)
            putLong("clearedEcuAt", System.currentTimeMillis())
        }
    }

    /** Another car on the cable: its own IAM, usual boost and idle history, nothing from the last one. */
    fun forgetCar(ctx: Context) {
        ctx.applicationContext.getSharedPreferences("analyzer", Context.MODE_PRIVATE).edit {
            remove("lastIam")
            remove("iamReset")
            remove("clearedEcuAt")
            remove("clearedEcuRom")
            remove("boostBase")
            remove("lastRun")
            remove("lastAfLearn")
            remove("gears")
            remove("spool")
            remove("knockMap")
            remove("spikeDrives")
            remove("spikeLastMs")
        }
        // The legacy unscoped entries belong to the previous ROM only.
        histPrefs(ctx).edit {
            remove("idle")
            remove("idleHist")
        }
        idleProfile.value = ""
        idle.value = null
        idleStatus.value = null
        idleHistory.value = emptyList()
        diag.value = DiagState()
        litresFor = null
        profileFor = null
    }

    /** «Сбросить» under the all-time knock map: this car's map starts over (after a fix, another fuel). */
    fun clearKnockMap(ctx: Context) {
        ctx.applicationContext.getSharedPreferences("analyzer", Context.MODE_PRIVATE).edit { remove("knockMap") }
        analyzer?.clearKnockMap()
        diag.value = diag.value.copy(allKnock = com.o2z.subidash.light.data.KnockMap(System.currentTimeMillis()))
    }

    /**
     * «Доработки машины» changed what the boost depends on (a tune, a turbo, the exhaust): the usual peak boost, the
     * spool points and the learned norm start over, so underboost and a late spool aren't judged by the old car.
     */
    fun forgetBoostNorms(ctx: Context) {
        ctx.applicationContext.getSharedPreferences("analyzer", Context.MODE_PRIVATE).edit {
            remove("boostBase")
            remove("spool")
            remove("boostNorm")
        }
        analyzer?.forgetBoostNorms()
        diag.value = diag.value.copy(spool = SpoolTrend())
    }

    private var analyzer: Analyzer? = null

    fun create(ctx: Context): Analyzer {
        restore(ctx)
        // in demo mode the findings are shown, not spoken; an info is not spoken either
        val sink = RuleSink { id, text, level, cooldown ->
            Alerts.raise(id, text, level, cooldown, speak = level != Alerts.Level.INFO, input = this)
        }
        // the demo's made-up drives must not become this car's memory (IAM, usual boost, parking time)
        val real = Store(ctx)
        val demo = MemoryRuleStore()
        val store = object : RuleStore {
            private val s get() = if (Repo.settings.demo) demo else real
            override var lastRunMs: Long get() = s.lastRunMs; set(v) { s.lastRunMs = v }
            override var lastIam: Float get() = s.lastIam; set(v) { s.lastIam = v }
            override var iamResetMs: Long get() = s.iamResetMs; set(v) { s.iamResetMs = v }
            override var boostBase: Float get() = s.boostBase; set(v) { s.boostBase = v }
            override var boostNorm: String get() = s.boostNorm; set(v) { s.boostNorm = v }
            override var lastAfLearn: Float get() = s.lastAfLearn; set(v) { s.lastAfLearn = v }
            override var ambientC: Float get() = s.ambientC; set(v) { s.ambientC = v }
            override var ambientMs: Long get() = s.ambientMs; set(v) { s.ambientMs = v }
            override var gears: String get() = s.gears; set(v) { s.gears = v }
            override var spool: String get() = s.spool; set(v) { s.spool = v }
            override var knockMap: String get() = s.knockMap; set(v) { s.knockMap = v }
            override var spikeDrives: Int get() = s.spikeDrives; set(v) { s.spikeDrives = v }
            override var spikeLastMs: Long get() = s.spikeLastMs; set(v) { s.spikeLastMs = v }
            override fun lastRefillMs() = s.lastRefillMs()
            override fun iamBefore(timeMs: Long) = s.iamBefore(timeMs)
        }
        val onDiag: (DiagState) -> Unit = { diag.value = it; noWideband.value = it.noWideband }
        val a = Analyzer(store, sink, { Repo.settings.feature(it) }, onDiag) { sample ->
            idle.value = sample
            // the demo's samples show on the screen (one per stop), they never go into this car's saved history
            if (Repo.settings.demo) idleHistory.value = addToHistory(idleHistory.value, sample, 60_000L)
            else {
                idleHistory.value = addToHistory(idleHistory.value, sample)
                val arr = org.json.JSONArray(); idleHistory.value.forEach { arr.put(toJson(it)) }
                val key = idleProfile.value
                if (key.isNotEmpty() && key != "demo") histPrefs(ctx).edit { putString("history/$key", arr.toString()) }
            }
        }
        a.onStatus = { idleStatus.value = it }
        analyzer = a
        return a
    }
}
