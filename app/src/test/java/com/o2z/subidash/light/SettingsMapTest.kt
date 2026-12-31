package com.o2z.subidash.light

import com.o2z.subidash.light.ui.SETTINGS_TABS
import com.o2z.subidash.light.ui.settingsTabs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** What a driver could reach from Настройки before the regrouping must stay reachable: by the code's own call graph. */
class SettingsMapTest {
    private val ui = File("src/main/java/com/o2z/subidash/light/ui")

    /** Everything in the top-level composables reached from SettingsScreen. */
    private val reachable: String by lazy {
        val funs = HashMap<String, String>()
        val head = Regex("(?m)^(?:private |internal |public )?fun (?:[\\w.<>]+\\.)?(\\w+)\\(")
        ui.listFiles()!!.filter { it.extension == "kt" }.forEach { f ->
            val t = f.readText()
            val ms = head.findAll(t).toList()
            ms.forEachIndexed { i, m ->
                val end = ms.getOrNull(i + 1)?.range?.first ?: t.length
                funs[m.groupValues[1]] = (funs[m.groupValues[1]] ?: "") + t.substring(m.range.first, end)
            }
        }
        val seen = HashSet<String>()
        val todo = ArrayDeque(listOf("SettingsScreen"))
        while (todo.isNotEmpty()) {
            val n = todo.removeFirst()
            val body = funs[n]
            if (body == null || !seen.add(n)) continue
            Regex("\\b([A-Z]\\w+)\\b\\s*[({]").findAll(body).forEach { if (it.groupValues[1] in funs) todo.add(it.groupValues[1]) }
        }
        seen.joinToString("\n") { funs.getValue(it) }
    }

    @Test fun everySettingReachableBeforeStaysReachable() {
        val written = Regex("\\b(?:s|settings|Repo\\.settings)\\.(\\w+)\\s*=[^=]").findAll(reachable).map { it.groupValues[1] }.toSet()
        val missing = BEFORE_KEYS - written
        assertEquals("settings no longer reachable", emptySet<String>(), missing)
    }

    @Test fun gentleKLineIsReachableAlongsideFastPolling() {
        assertTrue(reachable.contains("s.gentleKLine = "))
        assertTrue(reachable.contains("s.fastPoll = "))
        assertTrue(reachable.contains("s.stiFastPoll = "))
    }

    @Test fun everyFeatureSwitchStays() {
        val f = Regex("\\bF\\(\"(\\w+)\"").findAll(reachable).map { it.groupValues[1] }.toSet()
        assertEquals(emptySet<String>(), BEFORE_FEATURES - f)
    }

    @Test fun everySwitchRowStays() {
        val r = Regex("(?:SwitchRow\\(|SegSwitch\\([^,]+, [^,]+, )\\s*\"([^\"]+)\"").findAll(reachable).map { it.groupValues[1] }.toSet()
        assertEquals(emptySet<String>(), BEFORE_SWITCHES - r)
    }

    @Test fun whatEachOldTabLedToIsStillThere() {
        for (f in listOf("ShortcutSettings", "SoundSettings", "FeatureSettings", "ExtraSensorSettings", "UsbScreenSettings", "CarAdapterSettings", "BackupSettings", "BackgroundSettings", "BrandSettings", "MapAppChooser", "ScreenInchesChooser", "LanguageRow", "UiThemeChooser", "MenuEditorDialog", "MiniPlayerSetting", "ExchangeLogSettings", "FuelSettings", "CarouselSettings")) {
            assertTrue(f, Regex("\\b$f\\b").containsMatchIn(reachable))
        }
    }

    @Test fun tabsAreFewEnoughAndEachHasItsPanel() {
        assertTrue("about 4-6", SETTINGS_TABS.size in 4..6)
        assertEquals(SETTINGS_TABS.size, SETTINGS_TABS.map { it.id }.toSet().size)
        val src = File(ui, "LogSettingsScreens.kt").readText()
        val screen = src.substring(src.indexOf("fun SettingsScreen"), src.indexOf("class SettingsTab"))
        // the last tab and the ones like it share the else branch (SystemSettings)
        val shared = setOf(SETTINGS_TABS.last().id, "system")
        for (t in SETTINGS_TABS.dropLast(1)) assertTrue(t.id, t.id in shared || screen.contains("\"${t.id}\" ->"))
        // Back goes to the first tab, then out
        assertTrue(screen.contains("BackHandler(enabled = tab != 0) { tab = 0 }"))
    }

    @Test fun advancedSensorSettingsAreHiddenUntilEnabled() {
        assertFalse(settingsTabs(false).any { it.id == "sensors" })
        assertTrue(settingsTabs(true).any { it.id == "sensors" })
        assertEquals(SETTINGS_TABS.size - 1, settingsTabs(false).size)
    }

    @Test fun theTabsHaveEqualWidths() {
        val src = File(ui, "LogSettingsScreens.kt").readText()
        val screen = src.substring(src.indexOf("fun SettingsScreen"), src.indexOf("class SettingsTab"))
        assertTrue(screen.contains("Modifier.weight(1f)"))
        assertFalse(screen.contains("horizontalScroll(tabsScroll)"))
        assertFalse("two lines of tabs took a 7\" panel's height", screen.contains("FlowRow"))
    }

    @Test fun theSoundIsAnOrdinarySwitchInTheSoundBlock() {
        val src = File(ui, "LogSettingsScreens.kt").readText()
        val sound = src.substring(src.indexOf("internal fun SoundSettings"), src.indexOf("/** Which columns the CSV log gets"))
        assertTrue(sound.contains("SegSwitch(0, 1, \"Звук кнопок\""))
        assertTrue(sound.contains("s.buttonSound = it"))
        assertTrue(sound.contains("\"Сигнал предупреждений\""))
    }

    @Test fun screenSizeIsBesideTheScaleOnTheFirstTab() {
        val setup = File(ui, "CarSetup.kt").readText()
        val size = setup.substring(setup.indexOf("internal fun ScreenSizeSettings"), setup.indexOf("internal fun ExchangeLogSettings"))
        assertTrue(size.indexOf("ScreenInchesChooser()") in 0 until size.indexOf("Масштаб интерфейса"))
        val chooser = setup.substring(setup.indexOf("internal fun ScreenInchesChooser"))
        assertTrue(chooser.contains("T(\"Размер экрана\""))
        assertEquals("look", SETTINGS_TABS.first().id)
        val src = File(ui, "LogSettingsScreens.kt").readText()
        val appearance = src.substring(src.indexOf("private fun AppearanceSettings"), src.indexOf("internal fun FuelSettings"))
        assertTrue(appearance.contains("ScreenSizeSettings()"))
        assertEquals("both appearance columns split the available width equally", 2, Regex("Panel\\(Modifier\\.weight\\(1f\\)").findAll(appearance).count())
        assertFalse("frosted glass control is deferred", appearance.contains("GlassSwitch()"))
        // applied at once: read from a state, no restart anywhere near
        assertTrue(File("src/main/java/com/o2z/subidash/light/MainActivity.kt").readText().contains("val inches by Repo.screenInches.collectAsState()"))
        assertFalse(size.contains("recreate"))
    }

    @Test fun noTextSendsTheDriverToAnOldTab() {
        val old = listOf("Авто и адаптер", "Настройки, Доп датчики", "«Доп датчики»", "вкладка «Цветной экран»")
        val root = File("src/main/java/com/o2z/subidash/light")
        val strings = Regex("\"(?:[^\"\\\\\\n]|\\\\.)*\"")
        val offenders = root.walkTopDown().filter { it.extension == "kt" }.flatMap { f ->
            strings.findAll(f.readText()).map { it.value }.filter { lit -> old.any { it in lit } || "Настройки, Основные" in lit || "Настройки → «Основные»" in lit }.map { f.name + ": " + it }
        }.toList()
        assertEquals(emptyList<String>(), offenders)
    }

    companion object {
        /** Taken from the sources as they were before the regrouping. */
        val BEFORE_KEYS = setOf(
            "accentTheme", "adapter", "autoBackup", "autostartApp", "autostartService", "awd", "backgroundWork", "bottomBar", "btAddress", "btName", "bus", "buttonSound", "canKbit", "canListen", "carKind", "carTitle", "carTitleCustom", "carousel", "currency", "demo", "fastPoll", "fuelAtRefillL", "fuelK", "fuelLinePoints", "gearbox", "injectorCc", "injectorDeadMs", "language", "loggerProfile", "logoMode", "mapApp", "navPosition", "pricePerL", "screenInches", "shiftLight", "shiftRpm", "splashMode", "tankL", "tcuAtfOnly", "tcuEvery", "tierChoice", "topBar", "traceEnabled", "uiScale", "uiTheme", "usedSinceRefillL", "alertBeep", "wifiHost"
        )
        val BEFORE_FEATURES = setOf("altAlert", "atf", "awd", "battAlert", "boost", "cooling", "health", "idle", "knock", "mine", "minmax", "mixture", "motion", "sensors", "service", "turbo", "warmup")
        val BEFORE_SWITCHES = setOf("Автокопия раз в сутки", "Быстрый опрос (K-Line)", "Сигнал предупреждений", "Запускать при включении", "Звук кнопок", "Лампа переключения передач", "Открывать приложение при включении", "Работать в фоне", "Только температура ATF")
    }
}
