package com.o2z.subidash.light.data

import android.content.Context
import androidx.core.content.edit
import android.content.SharedPreferences
import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.TelemetryCatalogEntry
import com.o2z.subidash.light.ssm.TelemetryProvenance
import com.o2z.subidash.light.ssm.TcuSnapshot
import kotlinx.coroutines.flow.MutableStateFlow

enum class LinkState { NO_CABLE, NO_PERMISSION, CONNECTING, CONNECTED, NO_ECU, ERROR }

data class GpsFix(
    val speedKmh: Float,
    val altitudeM: Double,
    val accuracyM: Float,
    val satellites: Int,
    val timeMs: Long,
    /** Course over ground, degrees clockwise from north; null when GPS has none (standing still). */
    val bearing: Float? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    /** Signal of the 4 strongest satellites in the fix, mean C/N0 dB-Hz (Dragy qualifies its runs on it); null unknown. */
    val cn0: Float? = null,
    /** False when the source gives no speed: [speedKmh] then says nothing. */
    val speedKnown: Boolean = true,
    /** When it got here, elapsedRealtime; 0 not known. Unlike [timeMs], free of the source's clock. */
    val arrivedMs: Long = 0L,
    /** From the network provider, not GPS: good for the map only, passed over when poor soon after a good fix. */
    val network: Boolean = false,
) {
    /** An absent speed is stored as zero by Android, but it does not mean the car stopped. */
    val measuredSpeedKmh: Float? get() = speedKmh.takeIf { speedKnown && !network && it.isFinite() && it >= 0f }

    companion object {
        /** A network fix: a place and no speed ([speedKnown] false), never better than 50 m. */
        fun fromNetwork(lat: Double, lon: Double, altitudeM: Double, accuracyM: Float, hasAccuracy: Boolean, satellites: Int, timeMs: Long, arrivedMs: Long) =
            GpsFix(
                speedKmh = 0f, altitudeM = altitudeM, accuracyM = if (hasAccuracy) maxOf(accuracyM, 50f) else 99f,
                satellites = satellites, timeMs = timeMs, bearing = null, lat = lat, lon = lon,
                speedKnown = false, arrivedMs = arrivedMs, network = true,
            )
    }
}

data class BatteryState(
    val restingV: Float? = null,
    val restingTimeMs: Long = 0,
    val crankMinV: Float? = null,
    val crankTimeMs: Long = 0,
    val crankMs: Long? = null,
    val chargingV: Float? = null,
    val chargingMinV: Float? = null,
    val chargingMaxV: Float? = null,
    /** Hours the car stood before the resting reading (under ~2 h the battery still has surface charge). */
    val restingParkedH: Float? = null,
    /** After the start: seconds until the voltage came back to 13.2 V (null = not yet / not known, -1 = not within a minute). */
    val crankRecoveryS: Float? = null,
    /** Intake air temperature at the start (≈ outside air on a cold engine) and cranking speed. */
    val crankTempC: Int? = null,
    val crankRpm: Int? = null,
    /** Alternator output at idle and at 1800–3500 rpm. */
    val chargeIdleV: Float? = null,
    val chargeRevV: Float? = null,
)

/** Live trip accumulators, updated by the service on every sample. */
data class TripState(
    val trip: Trip? = null,
    val instLh: Double = 0.0,
    /** False when the link or the inputs needed to estimate flow are missing. */
    val instKnown: Boolean = true,
    val instPer100: Double? = null,
    val fuelLeftL: Double? = null,
    /** [fuelLeftL] comes from the ECU's fuel sender, not from counting since the refill. */
    val fuelFromSensor: Boolean = false,
    val rangeKm: Double? = null,
    /** Speed used for this consumption sample, null when neither car nor GPS supplied it. */
    val instSpeedKmh: Double? = null,
)

internal fun instantPer100(lh: Double?, speedKmh: Double?): Double? =
    if (lh != null && speedKmh != null && speedKmh >= 20.0) lh / speedKmh * 100 else null

/** The trip's totals stay, the readings of the moment go: no instantaneous consumption without a car. */
fun TripState.afterLinkLoss() = copy(instLh = 0.0, instKnown = false, instPer100 = null, instSpeedKmh = null)

/** The instantaneous consumption in l/h, null when there is none (the link was lost). */
val TripState.lhNow: Double? get() = if (instKnown) instLh else null

/** Keep only the last parsed preference. Check the stored text on every read, including after a restore. */
internal class IdSetPreference {
    @Volatile private var last: Pair<String, Set<String>>? = null

    fun parse(text: String): Set<String> {
        last?.let { if (it.first == text) return it.second }
        val ids = java.util.Collections.unmodifiableSet(text.split(',').filter { it.isNotBlank() }.toSet())
        last = text to ids
        return ids
    }
}

class Settings(ctx: Context) {
    private val p: SharedPreferences = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    /** A phone leaves the car with its owner: there the service should not start on its own. */
    private val phone = com.o2z.subidash.light.isPhone(ctx)

    init {
        // installs from before the currency setting priced fuel in KGS: keep that for them
        if (!p.contains("currency") && p.contains("price")) p.edit().putString("currency", "KGS").apply()
    }

    var tankL: Double
        get() = p.getFloat("tank", 60f).toDouble() // 0 = unknown
        set(v) = p.edit().putFloat("tank", v.toFloat()).apply()

    var pricePerL: Double
        get() = p.getFloat("price", 82f).toDouble()
        set(v) = p.edit().putFloat("price", v.toFloat()).apply()

    /** Currency shown next to prices (₽, ₸, $, KGS…). */
    var currency: String
        get() = p.getString("currency", null) ?: localCurrency()
        set(v) = p.edit().putString("currency", v.trim().ifEmpty { localCurrency() }).apply()

    /** Currency of the device's country, as people write it on fuel prices. */
    private fun localCurrency(): String {
        val country = java.util.Locale.getDefault().country
        return when (country) {
            "RU" -> "₽"
            "KZ" -> "₸"
            "KG" -> "KGS"
            "BY" -> "BYN"
            "UZ" -> "сум"
            "UA" -> "₴"
            "AM" -> "֏"
            "GE" -> "₾"
            "AZ" -> "₼"
            "TJ" -> "TJS"
            else -> runCatching { java.util.Currency.getInstance(java.util.Locale.getDefault()).symbol }.getOrDefault("")
        }
    }

    /** Fuel calculation correction, learned from full-to-full refills. */
    var fuelK: Double
        get() {
            val v = p.getFloat("fuelK", 1f).toDouble()
            // the calibration of older versions could run far off: start over instead of sitting at a limit
            if (v !in 0.7..1.4) { p.edit().putFloat("fuelK", 1f).apply(); return 1.0 }
            return v
        }
        set(v) = p.edit().putFloat("fuelK", v.toFloat()).apply()

    /** Real speed / ECU speed, learned from GPS. */
    var speedK: Double
        get() = p.getFloat("speedK", 1f).toDouble()
        set(v) = p.edit().putFloat("speedK", v.toFloat()).apply()

    /** Litres in the tank at the moment of the last refill. */
    var fuelAtRefillL: Double
        get() = p.getFloat("fuelAtRefill", -1f).toDouble()
        set(v) = p.edit().putFloat("fuelAtRefill", v.toFloat()).apply()

    /** Computed fuel used since the last refill. */
    var usedSinceRefillL: Double
        get() = p.getFloat("usedSinceRefill", 0f).toDouble()
        set(v) = p.edit().putFloat("usedSinceRefill", v.toFloat()).apply()

    /** Computed fuel used since the last FULL refill (for calibration). */
    var usedSinceFullL: Double
        get() = p.getFloat("usedSinceFull", 0f).toDouble()
        set(v) = p.edit().putFloat("usedSinceFull", v.toFloat()).apply()

    var hadFullRefill: Boolean
        get() = p.getBoolean("hadFull", false)
        set(v) = p.edit().putBoolean("hadFull", v).apply()

    /** The litres in the tank are known (a full tank since, partial refills on top of it), not guessed from an unknown level. */
    var fuelLevelKnown: Boolean
        get() = p.getBoolean("fuelKnown", false)
        set(v) = p.edit().putBoolean("fuelKnown", v).apply()

    var logEnabled: Boolean
        get() = p.getBoolean("log", true)
        set(v) = p.edit().putBoolean("log", v).apply()

    /** How long detailed CSV logs are kept. */
    var logRetentionHours: Int
        get() = p.getInt("logHours", 24)
        set(v) = p.edit().putInt("logHours", v).apply()

    /** Navigation panel position: left, right, top, bottom. */
    var navPosition: String
        get() = str("navPos", "left")
        set(v) { p.edit().putString("navPos", v).apply(); Repo.navPosition.value = v }

    /** The driver's menu: order and hidden screens; nothing stored is the factory's (see [NavMenu]). */
    var navMenu: NavMenu
        get() = NavMenu.parse(str("navOrder", ""), str("navHidden", ""))
        set(v) { p.edit().putString("navOrder", v.orderText()).putString("navHidden", v.hiddenText()).apply(); Repo.navMenu.value = v }

    /** The mini player: "bottom", "top", "off". */
    var miniPlayer: String
        get() = str("miniPlayer", "bottom")
        set(v) { p.edit().putString("miniPlayer", v).apply(); Repo.miniPlayer.value = v }

    /** Screens a sideways swipe goes through, in order (Screen names); empty: no carousel. */
    var carousel: List<String>
        get() = str("carousel", "").split(',').filter { it.isNotBlank() && it != "Video" } // «Видео» is gone: an old list loses it
        set(v) { p.edit().putString("carousel", v.joinToString(",")).apply(); Repo.carousel.value = v }

    /** Cells the free layout snaps cards to: "10x6", "8x5", "12x8" or "" (half-percent steps). */
    var freeGrid: String
        get() = str("freeGrid", "10x6")
        set(v) { p.edit().putString("freeGrid", v).apply(); Repo.freeGrid.value = v }

    /** Value shown by the «Датчик k» card ("" = the k-th parameter ticked on «Датчики»). */
    fun slot(k: Int): String = str("slot$k", "")
    fun setSlot(k: Int, id: String) { p.edit().putString("slot$k", id).apply(); Repo.slotVersion.value++ }

    /** The page the «Спорт-дисплей» card at [card] ("home.defi", "drive.defi") was left on. */
    fun sportPage(card: String): Int = p.getInt("sport.$card", 0)
    fun setSportPage(card: String, page: Int) = p.edit().putInt("sport.$card", page).apply()

    /** The one-time tip on the home screen (how to customise it) was closed. */
    /** «Для опытных»: the settings tabs and fields that a driver needs once (or a tuner always) are shown. */
    var expertMode: Boolean
        get() = p.getBoolean("expertMode", false)
        set(v) = p.edit().putBoolean("expertMode", v).apply()
    /** How the navigation panel looks: "normal", "icons" (no captions) or "auto" (hidden, a button on the edge opens it). */
    var navStyle: String
        get() = str("navStyle", if (p.getBoolean("railCompact", false)) "icons" else "normal")
        set(v) { p.edit().putString("navStyle", v).apply(); Repo.navStyle.value = v }
    var homeTipSeen: Boolean
        get() = p.getBoolean("homeTipSeen", false)
        set(v) = p.edit().putBoolean("homeTipSeen", v).apply()

    /** Exposes the advanced «Датчики и экраны» settings tab through the developer menu. */
    var showSensorSettings: Boolean
        get() = p.getBoolean("showSensorSettings", false)
        set(v) = p.edit().putBoolean("showSensorSettings", v).apply()

    /** What the bottom bar shows: "id:bar,…" (see BottomBarCfg); "" = nothing. */
    var bottomBar: String
        get() = p.getString("bottomBar", null) ?: com.o2z.subidash.light.ui.BottomBarCfg.DEFAULT
        set(v) { p.edit().putString("bottomBar", v).apply(); Repo.bottomBar.value = v }

    var deviceCharge: Boolean
        get() = p.getBoolean("deviceCharge", false)
        set(v) {
            p.edit { putBoolean("deviceCharge", v) }
            Repo.deviceCharge.value = v
        }

    /** Values in the top bar next to the car's name, same catalogue as the bottom bar. */
    var topBar: String
        get() = p.getString("topBar", null) ?: com.o2z.subidash.light.ui.BottomBarCfg.TOP_DEFAULT
        set(v) { p.edit().putString("topBar", v).apply(); Repo.topBar.value = v }

    /**
     * Diagnostic adapter: "auto" (find it), "kkl" (USB KKL cable or OpenPort 1.3), "op2" (Tactrix OpenPort 2.0 /
     * clone), "elm_usb", "elm_bt", "elm_wifi" (ELM327 by USB, Bluetooth or Wi-Fi), "canable", "mt_bt" (a Multitronics
     * trip computer on Bluetooth).
     */
    var adapter: String
        get() = str("adapter", "auto")
        set(v) = p.edit().putString("adapter", v).apply()

    /** Paired Bluetooth adapter used when [adapter] is "elm_bt" or "mt_bt" (an ELM327 or a Multitronics). */
    var btAddress: String
        get() = str("btAddress", "")
        set(v) = p.edit().putString("btAddress", v).apply()

    var btName: String
        get() = str("btName", "")
        set(v) = p.edit().putString("btName", v).apply()

    /** The SSM logger profile: "stock", or "carberry42" (CarBerry 4.2 channels on top of the stock ones, ROM 3D04EA4605 only). */
    var loggerProfile: String
        get() = str("loggerProfile", "stock")
        set(v) = p.edit().putString("loggerProfile", v).apply()

    /** Parameters from the RomRaider list the user ticked on the «Датчики» screen, comma-separated ids. */
    /** The driver's own ECU addresses (JSON, see CustomParams). */
    var customParams: String
        get() = str("customParams", "[]")
        set(v) = p.edit().putString("customParams", v).apply()

    /** Capability bits turned on by hand per ROM, for sensors the ECU has but doesn't list (JSON, see EcuCaps). */
    var capsForced: String
        get() = str("capsForced", "{}")
        set(v) = p.edit().putString("capsForced", v).apply()

    /** The driver's own RomRaider definition files in files/defs, in the order they apply (JSON, see EcuDefs). */
    var ecuDefs: String
        get() = str("ecuDefs", "[]")
        set(v) = p.edit().putString("ecuDefs", v).apply()

    /** Roles given to parameters of those files: role → id (JSON, see EcuDefs). */
    var ecuDefRoles: String
        get() = str("ecuDefRoles", "{}")
        set(v) = p.edit().putString("ecuDefRoles", v).apply()

    /** Values the driver reads off a CAN stream by id and bytes (see CanChannels), JSON. */
    var canChannels: String
        get() = str("canChannels", "[]")
        set(v) = p.edit().putString("canChannels", v).apply()

    /** Speed of the bus a CANable listens to, kbit/s: what the sports ECU's dash CAN is set to in its software. */
    var canKbit: Int
        get() = p.getInt("canKbit", 500)
        set(v) = p.edit().putInt("canKbit", v).apply()

    /** The CANable never drives the bus (no ACK, no error frames): a car's own bus. Set by the CAN wizard. */
    var canListenOnly: Boolean
        get() = p.getBoolean("canListenOnly", false)
        set(v) = p.edit().putBoolean("canListenOnly", v).apply()

    /** The CAN wizard's answers: "sensor", "car" or "ecu", and the bus picked (CanBusGuide ids). */
    var canScenario: String
        get() = str("canScenario", "")
        set(v) = p.edit().putString("canScenario", v).apply()
    var canBusId: String
        get() = str("canBusId", "")
        set(v) = p.edit().putString("canBusId", v).apply()

    /** The fuel gauge wire's hand-made calibration, "volts,litres;…" (see FuelLine). */
    var fuelLinePoints: String
        get() = str("fuelLinePoints", "")
        set(v) = p.edit().putString("fuelLinePoints", v).apply()

    /** The colour screen on its own USB (JSON, see UsbScreen). */
    var usbScreen: String
        get() = str("usbScreen", "{}")
        set(v) = p.edit().putString("usbScreen", v).apply()

    /** The SensorBox displays (JSON, see Displays). */
    var displays: String
        get() = p.getString("displays", "[]")!!
        set(v) = p.edit().putString("displays", v).apply()

    /** The SensorBox outputs (relays) and their rules (JSON, see Relays). */
    var relays: String
        get() = p.getString("relays", "[]")!!
        set(v) = p.edit().putString("relays", v).apply()

    /** The driver's persistent «all outputs off» safety latch. */
    var relaysAllOff: Boolean
        get() = p.getBoolean("relaysAllOff", false)
        set(v) { p.edit().putBoolean("relaysAllOff", v).commit() }


    /** The SensorBox: on or off, the board, what is wired to which input (JSON, see SensorBox). */
    var sensorBox: String
        get() = p.getString("sensorBox", "{}")!!
        set(v) = p.edit().putString("sensorBox", v).apply()

    /** Only used by rotating ECU reads. Changing this must not restart a live stream. */
    var priorityIds: Set<String>
        get() = str("watchPriority", "").split(',').filter { it.isNotBlank() }.toSet()
        set(v) { putStr("watchPriority", v.joinToString(",")); Repo.priorityVersion.value++ }

    var mixtureLambda: Boolean
        get() = p.getBoolean("mixtureLambda", false)
        set(v) { p.edit().putBoolean("mixtureLambda", v).apply(); MixtureDisplay.preferLambda = v }

    var sensorTiles: Boolean
        get() = p.getBoolean("sensorTiles", false)
        set(v) { p.edit().putBoolean("sensorTiles", v).apply() }

    fun sensorZoom(key: String): Float = p.getFloat(key, 1f)
    fun setSensorZoom(key: String, zoom: Float) { p.edit().putFloat(key, zoom).apply() }

    private val watchSelection = IdSetPreference()
    var watchIds: Set<String>
        get() = watchSelection.parse(str("watch", ""))
        set(v) { p.edit().putString("watch", v.joinToString(",")).apply(); Repo.watchVersion.value++ }

    private fun str(k: String, d: String): String = p.getString(k, d) ?: d
    private fun putStr(k: String, v: String) = p.edit().putString(k, v).apply()

    /**
     * Optional features, on by default but the G-meter, and switched in Настройки → «Функции»: "knock" (IAM/knock warnings),
     * "turbo" (turbo timer), "warmup", "cooling" (overheating, thermostat, coolant spike), "atf", "service"
     * (maintenance reminders), "motion" (G-meter, tilt),
     * "sensors" and "health" (those screens in the menu).
     */
    // off until switched on: the G-meter ("motion") reads the accelerometer ~50 times a second, a load a head unit does without
    fun feature(id: String) = p.getBoolean("f_$id", id != "motion")
    fun setFeature(id: String, on: Boolean) { p.edit().putBoolean("f_$id", on).apply(); Repo.featureVersion.value++ }

    /** Override continuous polling without changing either saved Fast Poll preference. */
    var gentleKLine: Boolean
        get() = p.getBoolean("gentleKLine", false)
        set(v) = p.edit { putBoolean("gentleKLine", v) }

    /** K-line: the ECU sends the values by itself (SSM continuous mode, RomRaider's «fast poll»), where it can. */
    // A previous global choice must never opt the STI into continuous polling.
    var stiFastPoll: Boolean
        get() = p.getBoolean("stiFastPoll", false)
        set(v) = p.edit { putBoolean("stiFastPoll", v) }

    fun fastPollFor(rom: String) = com.o2z.subidash.light.service.FastPollPolicy.enabled(rom, fastPoll, stiFastPoll, gentleKLine)

    var fastPoll: Boolean
        get() = p.getBoolean("fastPoll", true)
        set(v) {
            p.edit().putBoolean("fastPoll", v).apply()
            // the switch turned on again is "try once more": the per-ROM decisions that turned it off go
            if (v) { fastPollOffRoms = emptyMap(); Repo.fastPollRetry.value++ }
        }

    /**
     * ROMs whose fast-poll stream fell silent on restarts twice this drive, with when each was last connected (wall
     * clock, see StreamRestarts.DRIVE_GAP_MS): the ECU polling stays plain until the drive is over, the app is updated
     * (new [com.o2z.subidash.light.BuildConfig.VERSION_CODE]) or the Fast Poll switch is toggled off and on again. Saved so a
     * service restart or an app relaunch inside the drive doesn't make the ECU choke on the same stream again
     * (Серёга's Legacy BP, ROM 2F04207006, 1.0-beta8 log); kept for good as in 1.0-beta12, it took the stream from an
     * ECU that went mute once in one drive and streamed fine in every other (Enderold's 572).
     */
    var fastPollOffRoms: Map<String, Long>
        get() {
            val built = p.getInt("fastPollOffBuild", 0)
            if (built != com.o2z.subidash.light.BuildConfig.VERSION_CODE) return emptyMap()
            // "ROM@ms"; a bare ROM (1.0-beta12) has no time and is a drive long over
            return str("fastPollOffRoms", "").split(',').mapNotNull { e ->
                val at = e.substringAfter('@', "").toLongOrNull() ?: return@mapNotNull null
                e.substringBefore('@').takeIf { it.isNotBlank() }?.let { it to at }
            }.toMap()
        }
        set(v) {
            p.edit()
                .putString("fastPollOffRoms", v.entries.joinToString(",") { "${it.key}@${it.value}" })
                .putInt("fastPollOffBuild", com.o2z.subidash.light.BuildConfig.VERSION_CODE)
                .apply()
        }

    /** The transmission unit is read every N-th engine poll (3 = as before; more = faster engine data). */
    var tcuEvery: Int
        get() = p.getInt("tcuEvery", 3)
        set(v) = p.edit().putInt("tcuEvery", v).apply()

    /** Read only the ATF temperature (and gear selector) from the transmission unit. */
    var tcuAtfOnly: Boolean
        get() = p.getBoolean("tcuAtfOnly", false)
        set(v) { p.edit().putBoolean("tcuAtfOnly", v).apply(); Repo.watchVersion.value++ }

    private val disabledColumns = IdSetPreference()
    /** CSV log columns switched off (keys of LogColumns); everything else is written. */
    var logOff: Set<String>
        get() = disabledColumns.parse(str("logOff", ""))
        set(v) = p.edit().putString("logOff", v.joinToString(",")).apply()

    /** Player app the Media screen's «Приложения» shows and controls: a package, "fyt" for the unit's stock player. */
    var musicApp: String
        get() = str("musicApp", "")
        set(v) = p.edit().putString("musicApp", v).apply()

    /** The Media screen's source: "files" (own player), "bt", "radio" (the head unit's tuner), "yandex" (Yandex Music
     *  in the own player), "apps". */
    var mediaSource: String
        get() = str("mediaSource", "files")
        set(v) = p.edit().putString("mediaSource", v).apply()

    /** Media's source starts on its own when the unit or the app comes on (Ruen16, Михаил: Медиа, play, back each time). */
    var musicOnStart: Boolean
        get() = p.getBoolean("musicOnStart", false)
        set(v) = p.edit().putBoolean("musicOnStart", v).apply()

    /** The screen the dashboard was on: it opens there again after the unit's sleep or a restart. */
    var lastScreen: String
        get() = str("lastScreen", "")
        set(v) = p.edit().putString("lastScreen", v).apply()

    /** The last «Обучение» reading (LearnedValues.Result as JSON), shown until the next one. */
    var learnedLast: String
        get() = str("learnedLast", "")
        set(v) = p.edit().putString("learnedLast", v).apply()





    /** «Мотор» in «Мониторинг»: the 3D engine with callouts, or the classic three panels. */
    var engine3d: Boolean
        get() = p.getBoolean("engine3d", true)
        set(v) = p.edit().putBoolean("engine3d", v).apply()

    /** Read the ROM's Knock Sum 1–4 (16 bytes more per poll, so off until asked for in «Откаты и наддув»). */
    var knockSums: Boolean
        get() = p.getBoolean("knockSums", false)
        set(v) { p.edit().putBoolean("knockSums", v).apply(); Repo.featureVersion.value++ }

    /** Beep on a timing pull from this many degrees (0 = off), and only from [knockBeepRpm]: −1° low down beeps all the time. */
    var knockBeepDeg: Float
        get() = p.getFloat("knockBeepDeg", 0f)
        set(v) = p.edit().putFloat("knockBeepDeg", v).apply()
    var knockBeepRpm: Int
        get() = p.getInt("knockBeepRpm", 3000)
        set(v) = p.edit().putInt("knockBeepRpm", v).apply()
    internal val sensorRules by lazy {
        val rules = ctx.applicationContext.getSharedPreferences("sensor_rules", Context.MODE_PRIVATE)
        com.o2z.subidash.light.service.SensorRuleStore(
            { key -> rules.getString(key, null) },
            { key, value -> rules.edit { putString(key, value) } },
        )
    }

    /** Opt-outs only. Existing installations and new categories keep both channels by default. */
    internal var disabledAlertChannels: Set<String>
        get() = p.getStringSet("disabledAlertChannels", emptySet()).orEmpty()
        set(v) = p.edit { putStringSet("disabledAlertChannels", v) }

    /** Master switch for warning sounds (Настройки → «Звук»). */
    var alertBeep: Boolean
        get() = p.getBoolean("alertBeep", true)
        set(v) = p.edit().putBoolean("alertBeep", v).apply()

    /** Shift light: the screen edges flash from [shiftRpm]. */
    var shiftLight: Boolean
        get() = p.getBoolean("shiftLight", false)
        set(v) {
            p.edit { putBoolean("shiftLight", v) }
            Repo.shiftVersion.value++
        }
    var shiftRpm: Int
        // until the driver sets it: a little under this engine's redline when it is known
        get() = p.getInt("shiftRpm", Repo.engineProfile.value.redlineRpm?.let { it - 200 } ?: 6300)
        set(v) {
            p.edit { putInt("shiftRpm", v) }
            Repo.shiftVersion.value++
        }


    /** Odometer the user typed in, and the app's own trip total at that moment (km). */
    var odoBaseKm: Double
        get() = p.getFloat("odoBase", -1f).toDouble()
        set(v) = p.edit().putFloat("odoBase", v.toFloat()).apply()
    var odoBaseTripsKm: Double
        get() = p.getFloat("odoBaseTrips", 0f).toDouble()
        set(v) = p.edit().putFloat("odoBaseTrips", v.toFloat()).apply()

    /** Engine running hours the app has counted (plus what the user set), for oil changes by hours. */
    /** When the engine was last switched off (for how long the car stood before a resting reading). */
    var lastEngineOffMs: Long
        get() = p.getLong("lastEngineOffMs", 0L)
        set(v) = p.edit().putLong("lastEngineOffMs", v).apply()

    var engineHours: Double
        get() = p.getFloat("engineHours", 0f).toDouble()
        set(v) = p.edit().putFloat("engineHours", v.toFloat()).apply()

    /** Maintenance items as JSON (see Maintenance). */
    var maintenance: String
        get() = str("maintenance", "")
        set(v) = putStr("maintenance", v)

    /** IAM display preference, independent of the ECU scaling. */
    var iamSixteen: Boolean
        get() = p.getBoolean("iamSixteen", false)
        set(value) {
            p.edit().putBoolean("iamSixteen", value).apply()
            IamScale.sixteen = value
        }

    /** IAM readings worth keeping (start of each drive), JSON list. */
    var iamLog: String
        get() = str("iamLog", "[]")
        set(v) = putStr("iamLog", v)

    /** Per ROM id: the IAM constants read from it, or that the reads were refused (EcuService.readRomIam), JSON object. */
    var romIamCache: String
        get() = str("romIamCache", "{}")
        set(v) = putStr("romIamCache", v)









    /** Head unit tilt sensor zero: gravity at rest "x,y,z", "" = not calibrated. */
    var tiltZero: String
        get() = str("tiltZero", "")
        set(v) = putStr("tiltZero", v)

    /** What a USB adapter turned out to be in "Auto": ELM327 speed, 0 = KKL, null = not asked yet. */
    fun usbKind(id: String): Int? = if (p.contains("usb:$id")) p.getInt("usb:$id", 0) else null
    fun setUsbKind(id: String, baud: Int) = p.edit().putInt("usb:$id", baud).apply()

    /** USB devices that once answered as the SensorBox, "VID:PID" or "VID:PID/serial", comma separated. */
    var boxUsbIds: String
        get() = p.getString("boxUsbIds", "")!!
        set(v) = putStr("boxUsbIds", v)

    /** Last automatic look for a newer release (see Updater.checkDaily). */
    var lastUpdateCheckMs: Long
        get() = p.getLong("updCheck", 0L)
        set(v) = p.edit().putLong("updCheck", v).apply()

    /** Look for a newer release by itself once a day and say so in a banner: off until the person turns it on. */
    var updateAuto: Boolean
        get() = p.getBoolean("updateAuto", false)
        set(v) = p.edit().putBoolean("updateAuto", v).apply()

    /** Sending the exchange log to the developer: off until the person turns it on (see LogUpload). */
    var logUploadEnabled: Boolean
        get() = p.getBoolean("logUploadEnabled", false)
        set(v) = p.edit().putBoolean("logUploadEnabled", v).apply()

    /** Times of the automatic sends (comma-separated, ms): the hour and day limits read them. */
    var logUploadHistory: String
        get() = str("logUploadHistory", "")
        set(v) = p.edit().putString("logUploadHistory", v).apply()

    /** Wi-Fi ELM327 address, "host:port"; almost all of them are 192.168.0.10:35000. */
    var wifiHost: String
        get() = str("wifiHost", "192.168.0.10:35000")
        set(v) = p.edit().putString("wifiHost", v).apply()

    /** Bus the ECU is on: "kline", "can" or "auto" (K-line first, then CAN). CAN needs the OpenPort. */
    var bus: String
        get() = str("bus", "auto")
        set(v) = p.edit().putString("bus", v).apply()

    /** OpenPort 2.0: also listen to what the units send on CAN by themselves (ssm/CanBroadcast). */
    var canListen: Boolean
        get() = p.getBoolean("canListen", false)
        set(v) = p.edit().putBoolean("canListen", v).apply()

    /**
     * Another device polls the ECU on the same K-line all the time (a Blitz gauge on an OBD splitter): the app sends
     * nothing on it (no init, no line hold, no ELM probe) and shows what that device asks for (KLineTransport.listenOnly).
     */
    var lineShared: Boolean
        get() = p.getBoolean("lineShared", false)
        set(v) = p.edit().putBoolean("lineShared", v).apply()

    /** OBD-II on CAN: the make's own parameters from a downloaded OBDb set (ssm/Obdb), shown on «Датчики». */
    var obdbOn: Boolean
        get() = p.getBoolean("obdbOn", false)
        set(v) = p.edit().putBoolean("obdbOn", v).apply()

    /** The OBDb set picked for this car ("Toyota-RAV4"); "" = the only one downloaded for the VIN's make. */
    var obdbRepo: String
        get() = str("obdbRepo", "")
        set(v) = p.edit().putString("obdbRepo", v).apply()

    /** The header text when the ECU has not said which car it is (or the driver's own name). */
    var carTitle: String
        get() = str("carTitle", "SUBIEDASH")
        set(v) { p.edit().putString("carTitle", v).apply(); Repo.carVersion.value++ }

    /** The driver typed the header's name himself: it stays even when the ECU says which car it is. */
    var carTitleCustom: Boolean
        // before the flag: a name that isn't one of the model presets was typed by the driver
        get() = p.getBoolean("carTitleCustom", carTitle !in setOf("SUBIEDASH", "FORESTER SG5", "FORESTER SH", "IMPREZA", "LEGACY", "SUBARU", ""))
        set(v) { p.edit().putBoolean("carTitleCustom", v).apply(); Repo.carVersion.value++ }
    var carSub: String
        get() = str("carSub", "2003   EJ20 turbo")
        set(v) { p.edit().putString("carSub", v).apply(); Repo.carVersion.value++ }

    /** "at" (automatic, TCU at 0x18) or "mt" (manual: no transmission unit, no АКПП screen). */
    var gearbox: String
        get() = str("gearbox", "at")
        set(v) { p.edit().putString("gearbox", v).apply(); Repo.carVersion.value++ }

    /** Automatic AWD layout for the split estimate: "mpt" (front-biased clutch) or "vtd" (45:55 centre diff). */
    var awd: String
        get() = str("awd", "mpt")
        set(v) { p.edit().putString("awd", v).apply(); Repo.carVersion.value++ }


    /** «Тип машины»: "auto" (by the ECU and the VIN), "subaru", "other" (any car on plain OBD-II, see CarKind). */
    var carKind: String
        get() = str("carKind", "auto")
        set(v) { p.edit().putString("carKind", v).apply(); Repo.carVersion.value++ }
    /** What "auto" decided at the last connection ("subaru" / "other"), for the start before the car answers. */
    var carKindLast: String
        get() = str("carKindLast", "subaru")
        set(v) = p.edit().putString("carKindLast", v).apply()
    /** The VIN of the last car that gave one: its make for the header, the logo and the start-up screen. */
    var lastVin: String
        get() = str("lastVin", "")
        set(v) = p.edit().putString("lastVin", v).apply()
    /** «Логотип в шапке»: "auto" (by the car), "subaru", "custom" (own picture, [logoImage]), "none". */
    var logoMode: String
        get() = str("logoMode", "auto")
        set(v) { p.edit().putString("logoMode", v).apply(); Repo.carVersion.value++ }
    var logoImage: String
        get() = str("logoImage", "")
        set(v) { p.edit().putString("logoImage", v).apply(); Repo.carVersion.value++ }
    /**
     * «Экран загрузки»: "subaru" (the Subaru emblem, the default), "car" (the logo of the car's make), "custom" (own
     * picture, [splashImage]), "name".
     */
    var splashMode: String
        get() = str("splashMode", "subaru")
        set(v) { p.edit().putString("splashMode", v).apply(); Repo.carVersion.value++ }
    var splashImage: String
        get() = str("splashImage", "")
        set(v) { p.edit().putString("splashImage", v).apply(); Repo.carVersion.value++ }

    /** The ROM ID of the last ECU: another one = another car (its own boost, MAF and load scales). */
    var lastRomId: String
        get() = str("lastRomId", "")
        set(v) = p.edit().putString("lastRomId", v).apply()

    /** «Цвет предупреждений» as ARGB; 0 = the theme's orange (ui.WarnColor). */
    var warnColor: Long
        get() = p.getLong("warnColor", 0L)
        set(v) = p.edit().putLong("warnColor", v).apply()


    /** The car on the sports ECU (CanEcu) is a turbo: boost was seen once; a Link says nothing about its engine. */
    var linkTurbo: Boolean
        get() = p.getBoolean("linkTurbo", false)
        set(v) = p.edit().putBoolean("linkTurbo", v).apply()

    /** Injector flow, cc/min, for the fuel count without a MAF (a Link car's injectors are rarely stock); 0 = by the engine. */
    var injectorCc: Int
        get() = p.getInt("injectorCc", 0)
        set(v) = p.edit().putInt("injectorCc", v).apply()

    /** «Доработки машины» (see [CarMods]); read by the rules on every sample, so kept parsed. */
    @Volatile private var carModsCache: CarMods? = null
    var carMods: CarMods
        get() = carModsCache ?: CarMods.parse(str("carMods", "")).also { carModsCache = it }
        set(v) { carModsCache = v; p.edit().putString("carMods", v.encode()).apply() }

    /** Injector opening time (dead time) at 14 V, ms, for the same count; 0 = the usual 0.6 (see FuelCalc.deadTimeMs). */
    var injectorDeadMs: Float
        get() = p.getFloat("injectorDeadMs", 0f)
        set(v) = p.edit().putFloat("injectorDeadMs", v).apply()

    /** Engine displacement, litres, for the fuel count by the manifold pressure (no MAF, no injection time); 0 = by the ECU or 2.0. */
    var engineLitres: Float
        get() = p.getFloat("engineLitres", 0f)
        set(v) = p.edit().putFloat("engineLitres", v).apply()


    /** What this app last wrote as another make's home layout (see OtherLayoutMark); "" = nothing. */
    var otherLayoutMark: String
        get() = str("otherLayoutMark", "")
        set(v) { p.edit().putString("otherLayoutMark", v).apply() }

    /** Home screen cards (see HomeLayout), "" = factory layout. */
    var homeTiles: String
        get() = str("homeTiles", "")
        set(v) { p.edit().putString("homeTiles", v).apply(); Repo.homeTiles.value = v }

    /** Keep polling, fuel counting and logging when the app is not on screen (the service outlives the UI). */
    var backgroundWork: Boolean
        get() = p.getBoolean("backgroundWork", true)
        set(v) { p.edit().putBoolean("backgroundWork", v).apply() }

    /** «Не гасить экран»: while the app is on the screen it doesn't go dark or lock, like a navigator (MainActivity). */
    var keepScreenOn: Boolean
        get() = p.getBoolean("keepScreenOn", true)
        set(v) { p.edit().putBoolean("keepScreenOn", v).apply(); Repo.keepScreenOn.value = v }

    /** Start the service when the head unit / phone starts or wakes up (ACC on). */
    var autostartService: Boolean
        get() = p.getBoolean("autostartService", !phone)
        set(v) { p.edit().putBoolean("autostartService", v).apply() }

    /** Also bring the app on screen then (needs "display over other apps" on Android 10+). */
    var autostartApp: Boolean
        get() = p.getBoolean("autostartApp", false)
        set(v) { p.edit().putBoolean("autostartApp", v).apply() }

    /** App the mini-map opens on a tap: a package, or "" for the "Навигатор" shortcut. */
    var mapApp: String
        get() = str("mapApp", "")
        set(v) { p.edit().putString("mapApp", v).apply() }

    /** The «Карта с маршрутом» card's zoom (13…19) and turning (north up), the same on every screen that shows it. */
    var mapCardZoom: Float
        get() = p.getFloat("mapCardZoom", 16f).coerceIn(13f, 19f)
        set(v) { p.edit().putFloat("mapCardZoom", v.coerceIn(13f, 19f)).apply() }
    var mapCardNorth: Boolean
        get() = p.getBoolean("mapCardNorth", false)
        set(v) { p.edit().putBoolean("mapCardNorth", v).apply() }

    /** Daily backup into Download/SubiDash Light; Backup still imports legacy CarPulse archives. */
    var autoBackup: Boolean
        get() = p.getBoolean("autoBackup", true)
        set(v) { p.edit().putBoolean("autoBackup", v).apply() }

    var lastAutoBackupMs: Long
        get() = p.getLong("lastAutoBackupMs", 0L)
        set(v) { p.edit().putLong("lastAutoBackupMs", v).apply() }

    /** Layout of any editable screen (see Board), by its settings key. */
    fun board(key: String) = str(key, "")
    fun setBoard(key: String, v: String) { p.edit().putString(key, v).apply(); Repo.boardFlow(key).value = v }

    /**
     * The background of a dial or the player card: "" (the default, as it always was) or "palette" (the colour of the
     * chosen palette). Kept per card id, so the layout string keeps its format and old layouts read the same.
     */
    fun plateOf(id: String): String = str("plate_$id", "")
    fun setPlate(id: String, v: String) { p.edit().putString("plate_$id", v).apply(); Repo.plateTick.value++ }

    /** EXPERIMENTAL (0.57-ui.5): what a dial's side half-arc shows: [which] "tach"/"speedo", [side] "l"/"r"; "" = nothing. */
    fun sideArc(which: String, side: String): String = str("sidearc_${which}_$side", "")
    fun setSideArc(which: String, side: String, v: String) { p.edit().putString("sidearc_${which}_$side", v).apply(); Repo.plateTick.value++ }

    /** EXPERIMENTAL (0.57-ui.6): what a dial slot ("tach"/"speedo") shows instead of the dial: "" / "player" / "navmap". */
    fun dialSlot(which: String): String = str("dialslot_$which", "")
    fun setDialSlot(which: String, v: String) { p.edit().putString("dialslot_$which", v).apply(); Repo.plateTick.value++ }

    /** EXPERIMENTAL (0.57-ui.6): what the middle of the home block shows: "player" or "arc". */
    var clusterCentre: String
        get() = str("clusterCentre", "player")
        set(v) { p.edit().putString("clusterCentre", v).apply(); Repo.plateTick.value++ }

    /** EXPERIMENTAL (0.57-ui.5): the frosted-glass look: see-through cards over a coloured background. */
    var glass: Boolean
        get() = p.getBoolean("glass", false)
        set(v) { p.edit().putBoolean("glass", v).apply(); com.o2z.subidash.light.ui.C.applyGlass(v) }

    /** A plain text setting by its key: the own presets and each board's layout before a preset (see PresetStore). */
    fun text(key: String): String = str(key, "")
    fun setText(key: String, v: String) = p.edit().putString(key, v).apply()

    /** The cluster route's destination (Place.format, "" = none), kept so the route comes back after a restart. */
    var navDest: String
        get() = str("navDest", "")
        set(v) { p.edit().putString("navDest", v).apply() }

    /** The last places driven to, newest first, one Place.format per line. */
    var navRecent: String
        get() = str("navRecent", "")
        set(v) { p.edit().putString("navRecent", v).apply() }

    /** Also send the destination to the navigator, so it guides along the same way. */
    var navHandoff: Boolean
        get() = p.getBoolean("navHandoff", true)
        set(v) { p.edit().putBoolean("navHandoff", v).apply() }

    /** 3D car + dials block: 0 hidden, 1 normal, 2 large, 3 huge. */
    var clusterSize: Int
        get() = p.getInt("clusterSize", 1)
        set(v) { p.edit().putInt("clusterSize", v).apply(); Repo.clusterSize.value = v }

    /** The click of the menu's buttons (service/TapSound). */
    var buttonSound: Boolean
        get() = p.getBoolean("buttonSound", true)
        set(v) { p.edit().putBoolean("buttonSound", v).apply(); com.o2z.subidash.light.service.TapSound.setEnabled(v) }

    /** Interface colour theme: an ui.AccentTheme id or "custom:RRGGBB". */
    /** The look of the interface (ui/Palette); the hue is [accentTheme], kept when the look changes. */
    var uiTheme: String
        get() = str("uiTheme", com.o2z.subidash.light.ui.Palette.MINIMAL_DARK.id) // EXPERIMENTAL (0.57-ui.1)
        set(v) { p.edit().putString("uiTheme", v).apply(); com.o2z.subidash.light.ui.C.applyPalette(v) }

    var accentTheme: String
        get() = str("accentTheme", "violet")
        set(v) { p.edit().putString("accentTheme", v).apply(); com.o2z.subidash.light.ui.C.applyTheme(v) }

    /** Gauge designs (see DialStyles), separately for the tachometer and the speedometer. */
    var tachStyle: String
        get() = str("tachStyle", "neon")
        set(v) { p.edit().putString("tachStyle", v).apply(); Repo.dialStyles.value = v to speedoStyle }

    var speedoStyle: String
        get() = str("speedoStyle", "neon")
        set(v) { p.edit().putString("speedoStyle", v).apply(); Repo.dialStyles.value = tachStyle to v }

    /** Generated data instead of the car, to look at the screens. */
    /**
     * Demo data instead of the car: only until the app is restarted, never saved. Kept in the preferences it came
     * back on its own (a restart, Android restoring a backup after a reinstall) and people took the made-up drive
     * for their car.
     */
    var demo: Boolean
        get() = Repo.demoOn.value
        set(v) { Repo.demoOn.value = v }

    /** The first-start question (model and adapter) was answered. */
    var setupDone: Boolean
        get() = p.getBoolean("setupDone", false)
        set(v) = p.edit().putBoolean("setupDone", v).apply()

    /** Raw adapter exchange log for testers (logs/ssm_trace.txt). */
    var traceEnabled: Boolean
        get() = p.getBoolean("trace", false)
        set(v) { p.edit().putBoolean("trace", v).apply(); com.o2z.subidash.light.ssm.SsmTrace.enabled = v }

    /** Interface scale in percent, 0 = automatic (fit a 1280×720-like layout). */
    /** «Мощность магнитолы»: auto, low, mid, high. */
    /** The language of the screens, [I18n.RU] or [I18n.EN]. */
    var language: String
        get() = p.getString("language", I18n.RU) ?: I18n.RU
        set(v) { p.edit().putString("language", v).apply() }

    var tierChoice: String
        get() = p.getString("tierChoice", "auto") ?: "auto"
        set(v) { p.edit().putString("tierChoice", v).apply(); DeviceTier.choiceChanged() }

    /** The GPU's name, asked once per firmware ([gpuBuild]). */
    var gpuName: String?
        get() = p.getString("gpuName", null)
        set(v) { p.edit().putString("gpuName", v).apply() }
    var gpuBuild: String
        get() = p.getString("gpuBuild", "") ?: ""
        set(v) { p.edit().putString("gpuBuild", v).apply() }

    /** «Размер текста», percent of the design's: text only, the rest of the interface stays. */
    /** «Единицы расстояния»: what the driver sees; everything stays stored in metric (see [DistanceUnits]). */
    var distanceUnit: String
        get() = p.getString("distanceUnit", DistanceUnits.KM) ?: DistanceUnits.KM
        set(v) { p.edit().putString("distanceUnit", v).apply(); DistanceUnits.miles = v == DistanceUnits.MI }

    var textScale: Int
        get() = p.getInt("textScale", 100)
        set(v) { p.edit().putInt("textScale", v.coerceIn(80, 150)).apply(); Repo.textScale.value = v.coerceIn(80, 150) }
    /** [com.o2z.subidash.light.ssm.RomRaider.CARBERRY_VE] was ticked by itself: unticking it stays. */
    var carberryVeTicked: Boolean
        get() = p.getBoolean("carberryVeTicked", false)
        set(v) = p.edit().putBoolean("carberryVeTicked", v).apply()
    /** «Поправка оценки масла», °C: added to the estimated oil temperature only. */
    var oilCorrection: Int
        get() = p.getInt("oilCorrection", 0)
        set(v) { p.edit().putInt("oilCorrection", v.coerceIn(-15, 15)).apply() }
    var uiScale: Int
        get() = p.getInt("uiScale", 0)
        set(v) { p.edit().putInt("uiScale", v).apply(); Repo.uiScale.value = v }

    /** The one-time reset of a percent from before the sizes went by the panel is done (see migrateScale). */
    var scaleMigrated: Boolean
        get() = p.getBoolean("scaleMigrated", false)
        set(v) { p.edit().putBoolean("scaleMigrated", v).apply() }
    /** That reset took place and the driver hasn't been told yet. */
    var scaleResetNotice: Boolean
        get() = p.getBoolean("scaleResetNotice", false)
        set(v) { p.edit().putBoolean("scaleResetNotice", v).apply() }
    /** The prompt for the diagonal was shown and closed, or the first setup asked. */
    var inchesAsked: Boolean
        get() = p.getBoolean("inchesAsked", false)
        set(v) { p.edit().putBoolean("inchesAsked", v).apply() }

    /**
     * Whether the car has a turbo, for the factory «Динамика» on a small screen: written once per connection when it
     * begins (see HomeLayout.carHasTurbo), kept for the next start, so the screen doesn't change in a drive.
     */
    /** The ROM ID real boost was last seen on: a ROM nobody knows is a turbo from the next connection on, too. */
    var boostRom: String
        get() = p.getString("boostRom", "") ?: ""
        set(v) = p.edit().putString("boostRom", v).apply()

    var carTurbo: Boolean
        get() = p.getBoolean("carTurbo", true)
        set(v) { p.edit().putBoolean("carTurbo", v).apply(); Repo.carTurbo.value = v }

    /** What is known of another make's turbo (see [OtherTurbo]). */
    val otherTurbo: OtherTurbo
        get() = OtherTurbo.parse(p.getString("otherTurbo", "") ?: "")

    private val turboLock = Any()

    /**
     * The one way to change [otherTurbo]: read, change and write under one lock, since the car-kind watcher, the engine
     * guard and a new connection all write it. Returns the new value.
     */
    fun updateOtherTurbo(f: (OtherTurbo) -> OtherTurbo): OtherTurbo = synchronized(turboLock) {
        val old = otherTurbo
        val new = f(old)
        if (new != old) p.edit().putString("otherTurbo", new.format()).apply()
        new
    }

    /** The screen's diagonal in inches as the driver told it; 0 = not told. */
    var screenInches: Float
        get() = p.getFloat("screenInches", 0f)
        set(v) { p.edit().putFloat("screenInches", v).apply(); Repo.screenInches.value = v }

    var currentTripId: Long
        get() = p.getLong("tripId", 0)
        set(v) = p.edit().putLong("tripId", v).apply()
}

/** Process-wide state shared between the service and the UI. */
object Repo {
    lateinit var db: Db
    lateinit var settings: Settings

    val link = MutableStateFlow(LinkState.NO_CABLE)
    /** Monotonic elapsed-realtime deadline until which a lost link keeps the last values during recovery. */
    val linkHoldUntil = MutableStateFlow(0L)
    val linkMessage = MutableStateFlow("")
    val ecuInit = MutableStateFlow<EcuInit?>(null)
    /** What is normal for this engine (RulesHost.profile), for the rev scales and the shift light. */
    val engineProfile = MutableStateFlow(com.o2z.subidash.light.ssm.EngineProfiles.GENERIC)
    /** The init as the ECU sent it, before the bits turned on by hand (EcuCaps). */
    val ecuInitRaw = MutableStateFlow<EcuInit?>(null)
    /** Bumped when those bits change: the connection starts over with them. */
    val capsVersion = MutableStateFlow(0)
    val live = MutableStateFlow(EcuSnapshot())
    val gps = MutableStateFlow<GpsFix?>(null)
    /** Why there is no GPS position ("" = there is one), for the GPS card and the mini-map. */
    val gpsStatus = MutableStateFlow("")
    /** Satellites used in the fix and seen, from GnssStatus (the header's satellite icon); 0 to 0 before the first report. */
    val gnssSats = MutableStateFlow(0 to 0)
    val trip = MutableStateFlow(TripState(instKnown = false))
    val dataVersion = MutableStateFlow(0L) // bump to make screens re-query the DB
    val logFile = MutableStateFlow<String?>(null)
    val episodeFile = MutableStateFlow<String?>(null)
    /** The record button of the «Лог» screen: written as usual, held, or stopped for the rest of this run. */
    val recording = MutableStateFlow(Recording())

    /** Last ~60 s of samples for the live charts. */
    val history = SampleLog<EcuSnapshot>(300)
    val tcuInit = MutableStateFlow<EcuInit?>(null)
    val tcu = MutableStateFlow<TcuSnapshot?>(null)
    val tcuHistory = SampleLog<TcuSnapshot>(600)
    val tcuStatus = MutableStateFlow("АКПП: ожидание")
    val battery = MutableStateFlow(BatteryState())
    val knock = MutableStateFlow(KnockStats())
    val navPosition = MutableStateFlow("left")
    val navStyle = MutableStateFlow("normal")
    val miniPlayer = MutableStateFlow("bottom")
    val navMenu = MutableStateFlow(NavMenu.FACTORY)
    val carousel = MutableStateFlow<List<String>>(emptyList())
    val freeGrid = MutableStateFlow("10x6")
    val bottomBar = MutableStateFlow("")
    val topBar = MutableStateFlow("")
    val deviceCharge = MutableStateFlow(false)
    val slotVersion = MutableStateFlow(0)
    val customVersion = MutableStateFlow(0)
    /** Bumped when the driver's own RomRaider files or their roles change: the polled parameters are chosen again. */
    val defsVersion = MutableStateFlow(0)
    /** VIN read from the ECU at connect ("" = not available). */
    val vin = MutableStateFlow("")
    /** Another car's engine unit by OBD mode 09: its name and calibration id ("ECM-EngineControl · CALID …"), "" = unknown. */
    val obdEcu = MutableStateFlow("")
    val uiScale = MutableStateFlow(0)
    val textScale = MutableStateFlow(100)
    val screenInches = MutableStateFlow(0f)
    val carTurbo = MutableStateFlow(true)
    val homeTiles = MutableStateFlow("")
    val driveTiles = MutableStateFlow("")
    val myTiles = MutableStateFlow("")
    val tcuTiles = MutableStateFlow("")
    val fuelTiles = MutableStateFlow("")
    fun boardFlow(key: String) = when (key) {
        "driveTiles" -> driveTiles
        "myTiles" -> myTiles
        "tcuTiles" -> tcuTiles
        "fuelTiles" -> fuelTiles
        else -> homeTiles
    }
    /** tachometer style id to speedometer style id */
    val dialStyles = MutableStateFlow("neon" to "neon")
    /** Bumped when a card's background changes, so the cards that show it draw again. */
    val plateTick = MutableStateFlow(0)
    val clusterSize = MutableStateFlow(1)
    val keepScreenOn = MutableStateFlow(true)
    /** Counts the times the Fast Poll switch was turned on: «try once more» for what the running service has learnt against the stream. */
    val fastPollRetry = MutableStateFlow(0)
    internal val lampSession = MutableStateFlow<com.o2z.subidash.light.service.LampSession?>(null)
    val carVersion = MutableStateFlow(0)
    /** How many parameters the ECU is polled for (fewer than all = some are not supported). */
    val pollAddresses = MutableStateFlow(0)
    /** What the connected engine and transmission units can give from the RomRaider list. */
    val rrAvailable = MutableStateFlow<List<com.o2z.subidash.light.ssm.RrParam>>(emptyList())
    /** SSM rows in rrAvailable order, including unticked definitions. CAN channels follow these rows. */
    val rrCatalog = MutableStateFlow<List<TelemetryCatalogEntry?>>(emptyList())
    /** Latest values of the ticked parameters, by id. */
    val rrValues = MutableStateFlow<Map<String, Double>>(emptyMap())
    /** Monotonic poll heartbeat: lets screens age cached RR values even while the ECU stops answering. */
    val rrAgeTick = MutableStateFlow(0L)
    val rrSession = MutableStateFlow(0L)
    val priorityVersion = MutableStateFlow(0)
    val rrRotating = MutableStateFlow(false)
    /** Ticked parameters that are being read now (the rest are not supported or answered nothing). */
    val rrPolled = MutableStateFlow<List<com.o2z.subidash.light.ssm.RrParam>>(emptyList())
    /** Provenance for the exact live Watch row occurrence, keyed by endpoint and ID. */
    val rrProvenance = MutableStateFlow<Map<String, TelemetryProvenance>>(emptyMap())
    /** ROM-scoped definitions which repeatedly disagree with a contemporaneous standard sensor. */
    val rrTrustConflicts = MutableStateFlow<Set<String>>(emptySet())
    val watchVersion = MutableStateFlow(0)
    /** RomRaider parameters the app itself needs (IAM, knock corrections, target boost, VDC G sensor…). */
    val internalWatch = MutableStateFlow<Set<String>>(emptySet())
    val guard = MutableStateFlow(com.o2z.subidash.light.service.GuardState())
    /** Bumped by «Обновить» in the car settings ([com.o2z.subidash.light.ssm.EngineId.forgetBoost]): the guard forgets its boost latch. */
    val boostForget = MutableStateFlow(0)
    internal val extrema = MutableStateFlow(TripExtrema())
    /** What the units last said about trouble codes (see [com.o2z.subidash.light.service.CodeWatch]); null: not known. */
    val checkEngine = MutableStateFlow<com.o2z.subidash.light.service.CheckEngine?>(null)
    /** A screen asked for from inside a card or the header: its name in MainActivity's Screen, with a stamp so the same one can be asked twice. */
    val openScreen = MutableStateFlow<Pair<Long, String>?>(null)
    val motion = MutableStateFlow(com.o2z.subidash.light.service.MotionState())
    val shiftVersion = MutableStateFlow(0)
    val maintenanceVersion = MutableStateFlow(0)
    val featureVersion = MutableStateFlow(0)
    /** The ECU answers only standard OBD-II (no SSM): basic parameters, no transmission data. */
    val obdMode = MutableStateFlow(false)
    /** What the automatic adapter search found, e.g. "USB 1A86:7523 → KKL". */
    val adapterFound = MutableStateFlow("")

    /** Demo mode on (see [Settings.demo]). */
    val demoOn = MutableStateFlow(false)

    /** A free layout is being edited: the bottom bar steps aside for it (see FreeFrame). */
    val freeEditing = MutableStateFlow(false)

    /**
     * The adapter was let go for another app (BTSSM and the like): no polling, the cable or socket closed, until
     * «Подключиться» or the next start of the app.
     */
    val adapterReleased = MutableStateFlow(false)
    /** "Auto"'s Bluetooth tries; starts over whenever the driver or the car gives a reason to try now. */
    val autoBtPause = autoBtRetryPause()

    /** «Демо Link» (adb only, till the app restarts): a made-up Link G4X on a CANable, see LinkDemo. */
    val linkDemo = MutableStateFlow(false)

    fun init(ctx: Context) {
        if (!::db.isInitialized) {
            db = Db(ctx.applicationContext)
            settings = Settings(ctx.applicationContext)
            IamScale.sixteen = settings.iamSixteen
            MixtureDisplay.preferLambda = settings.mixtureLambda
            TripMeters.init(ctx.applicationContext)
            I18n.init(ctx, settings.language)
            DeviceTier.init(ctx.applicationContext)
            // the rev scales and the shift light of the last connected engine until this drive's first sample; CarKind
            // isn't started yet, so its decision with no car answering: the driver's setting, else the last car's kind
            engineProfile.value = com.o2z.subidash.light.ssm.EngineProfiles.seed(com.o2z.subidash.light.ssm.EngineId.saved(ctx),
                CarKind.decide(settings.carKind, null, obd = false, ssm = false, link = false, lastOther = settings.carKindLast == "other"))
            // older versions saved it: a leftover "on" must not start the demo by itself
            ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().remove("demo").apply()
            // a big JSON from the assets, not needed for the first picture: the built-in list stands in until it is read
            Thread({ BoxPresets.load(ctx.applicationContext) }, "box presets").start()
            SensorBox.load()
            CanConfig.init(ctx.applicationContext)
            Relays.load()
            Displays.load()
            UsbScreen.load()
            FuelLine.load()
            navPosition.value = settings.navPosition
            navStyle.value = settings.navStyle
            miniPlayer.value = settings.miniPlayer
            navMenu.value = settings.navMenu
            carousel.value = settings.carousel
            freeGrid.value = settings.freeGrid
            bottomBar.value = settings.bottomBar
            topBar.value = settings.topBar
            deviceCharge.value = settings.deviceCharge
            com.o2z.subidash.light.ui.migrateScale(settings.uiScale, com.o2z.subidash.light.isPhone(ctx), settings.scaleMigrated).let { m ->
                if (m.scale != settings.uiScale) settings.uiScale = m.scale
                settings.scaleMigrated = m.done
                if (m.notice) settings.scaleResetNotice = true
            }
            uiScale.value = settings.uiScale
            textScale.value = settings.textScale
            DistanceUnits.miles = settings.distanceUnit == DistanceUnits.MI
            screenInches.value = settings.screenInches
            carTurbo.value = settings.carTurbo
            homeTiles.value = settings.homeTiles
            driveTiles.value = settings.board("driveTiles")
            myTiles.value = settings.board("myTiles")
            tcuTiles.value = settings.board("tcuTiles")
            fuelTiles.value = settings.board("fuelTiles")
            dialStyles.value = settings.tachStyle to settings.speedoStyle
            clusterSize.value = settings.clusterSize
            keepScreenOn.value = settings.keepScreenOn
            com.o2z.subidash.light.ui.C.applyPalette(settings.uiTheme)
            // Frosted glass is deferred; ignore any value saved by an earlier experimental build.
            settings.glass = false
            com.o2z.subidash.light.ui.C.applyTheme(settings.accentTheme)
            com.o2z.subidash.light.ssm.SsmTrace.enabled = settings.traceEnabled
            CustomGauges.init(ctx)
            Scales.init(ctx)
            CarKind.start(ctx)
        }
    }

    fun touch() {
        dataVersion.value = System.currentTimeMillis()
    }
}

