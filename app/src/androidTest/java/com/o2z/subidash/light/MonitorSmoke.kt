package com.o2z.subidash.light

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo as Node
import com.o2z.subidash.light.data.*
import com.o2z.subidash.light.service.*
import com.o2z.subidash.light.ssm.EcuSnapshot
import java.io.File

/** Synthetic UI cases for the disposable 800 x 480 emulator. No ECU, uploads or production data. */
abstract class MonitorSmoke : LogSmoke() {
    private lateinit var language: String
    private val start = 1_800_000_000_000L

    protected fun exerciseMonitor(lang: String, only: String?) {
        require(lang == "ru" || lang == "en")
        language = lang
        val ctx = targetContext
        runOnMainSync { Repo.init(ctx) }
        Repo.settings.apply {
            language = lang
            inchesAsked = true
            screenInches = 7f
            engine3d = false
            iamSixteen = false
            logEnabled = false
            iamLog = """[{"t":$start,"v":0.75}]"""
        }
        I18n.choose(ctx, lang)
        startActivitySync(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("skipSetup", true).putExtra("demo", false).putExtra("openscreen", "Health"))
        expect(tr("Мотор"))
        // Prevent the real adapter discovery loop from clearing the fake connection.
        ctx.stopService(Intent(ctx, EcuService::class.java))
        settle(700)
        val event = KnockEvent(start, 500L, -3.5f, 3210, 1.5f, 65f, 80, 86, 18f,
            active = false, boostKpa = 48.5f, afr = 12.25f, source = "FBKC*")
        Repo.knock.value = KnockStats(start, listOf(event, event.copy(startMs = start + 1000, maxPullDeg = -2f,
            loadGRev = 1.9f, source = "FLKC"), event.copy(startMs = start + 2000, maxPullDeg = -4f, bump = true)))
        val map = KnockMap(start).add(3210, 1.5f, -3.5f, false).add(3210, 1.9f, -2f, false)
        RulesHost.diag.value = DiagState(tripKnock = map, allKnock = map.add(4500, 1f, -1f, false))
        Repo.guard.value = GuardState(iam = 0.875f, fbkc = -1.5f, flkc = -0.5f)
        val failures = mutableListOf<String>()
        fun test(name: String, block: () -> Unit) {
            if (only != null && name !in only.split(',')) return
            try {
                block()
                sendStatus(0, Bundle().apply { putString("case", "$name PASS $lang") })
            } catch (e: Exception) {
                runCatching { capture("failure-$name") }
                failures += "$name ${e.message?.take(125)} ${e.stackTrace.firstOrNull { it.fileName == "MonitorSmoke.kt" }}"
                sendStatus(0, Bundle().apply { putString("case", failures.last()) })
                if (visible(tr("Закрыть"))) runCatching { press("Закрыть") }
            }
        }
        test("iam") {
            expect(tr("Шкала IAM"), "0.88")
            capture("iam")
            press("0–16")
            expect("IAM 0–16", "14.00")
            capture("iam16")
            scrollTo("12.00", 200)
            expect("12.00")
            capture("iam-history")
            val list = nodes().first { it.isScrollable && Rect().of(it).contains(200, 290) }
            check(list.performAction(Node.ACTION_SCROLL_BACKWARD))
            settle(600)
            press("0–1")
            expect("IAM 0–1", "0.88")
        }
        test("idle") { idle() }
        test("map") { knockMap() }
        test("drive") { drive() }
        test("meters") { meters() }
        test("record") { recording() }
        test("csv") { knockCsv() }
        test("afr") { afr() }
        test("trace") { trace() }
        check(failures.isEmpty()) { failures.joinToString("\n") }
    }

    private fun settle(ms: Long = 380) {
        waitForIdleSync()
        SystemClock.sleep(ms)
    }

    private fun Rect.of(node: Node) = apply { node.getBoundsInScreen(this) }
    private fun capture(name: String) {
        settle()
        val shot = checkNotNull(uiAutomation.takeScreenshot())
        check(shot.width == 800 && shot.height == 480)
        val base = File(targetContext.cacheDir, "monitor-$name-$language")
        File("$base.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        shot.recycle()
        val fields = nodes().mapNotNull { n ->
            (n.text ?: n.contentDescription)?.let { "$it " + Rect().of(n).toShortString() }
        }
        File("$base.txt").writeText(fields.joinToString("\n"))
        if (language == "en" && !name.startsWith("failure")) check(fields.none { Regex("[А-Яа-яЁё]").containsMatchIn(it) }) { "Cyrillic on $name" }
    }

    private fun open(screen: Screen) {
        Repo.openScreen.value = System.nanoTime() to screen.name
        settle(650)
    }

    private fun press(label: String) {
        tap(tr(label))
        settle()
    }

    private fun touch(node: Node) {
        val b = Rect().of(node)
        check(!b.isEmpty)
        val time = SystemClock.uptimeMillis()
        for (a in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), a, b.exactCenterX(), b.exactCenterY(), 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            check(uiAutomation.injectInputEvent(event, true))
            event.recycle()
        }
        settle()
    }

    private fun scrollTo(label: String, x: Int = 450) {
        repeat(10) {
            if (visible(tr(label))) return
            val list = nodes().filter { it.isScrollable && x in Rect().of(it).left..Rect().of(it).right }
                .maxByOrNull { Rect().of(it).height() } ?: error("No scroll area for $label")
            if (!list.performAction(Node.ACTION_SCROLL_FORWARD)) error("End before $label")
            settle(530)
        }
        error("Missing $label after scrolling")
    }

    private fun edit(index: Int, value: String) {
        val field = nodes().filter { it.isEditable }[index]
        check(field.performAction(Node.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }))
        settle()
    }

    private fun idle() {
        RulesHost.idleProfile.value = "demo"
        val samples = (0..5).map { IdleSample(start + it * 3600000L, mapOf("rpm" to 680f + it * 10)) }
        RulesHost.idleHistory.value = samples
        RulesHost.idle.value = samples.last()
        press("Проверка")
        capture("idle")
        expect(tr("На ходу"))
        press("На ходу")
        expect(tr("Закрыть"))
        capture("checks")
        press("Закрыть")
        scrollTo("690…710")
        expect("690…710", "730")
        capture("ranges")
        press("690…710")
        expect(tr("По истории"), tr("Сохранить"))
        edit(0, "760")
        expect(tr("Введите числа от меньшего к большему"))
        capture("range-error")
        edit(0, "650")
        edit(1, "750")
        capture("range-editor")
        press("Сохранить")
        expect("650…750")
        press("650…750")
        press("По истории")
        expect("690…710")
    }

    private fun knockMap() {
        press("Откаты и наддув")
        expect(tr("Карта откатов"))
        capture("map")
        touch(nodes().single { it.text?.toString() == "2" })
        scrollTo("Отчёт по ячейке")
        expect("FBKC*", "48.5", "AFR 12.25", "-3.5°")
        capture("peak")
        press("Отчёт по ячейке")
        expect("2 / 2", "FLKC")
        capture("cell")
        press("Предпросмотр")
        expect("Knock events (2)", "FBKC*", "FLKC")
        check(!visible("possible bump"))
        capture("cell-preview")
        press("Закрыть")
        open(Screen.Drive)
        open(Screen.Health)
        Repo.guard.value = Repo.guard.value.copy(turboCar = true)
        press("Откаты и наддув")
        press("Всё время")
        capture("turbo")
        press("Наддув")
        expect(tr("Карта откатов"))
        capture("boost")
        press("Карта откатов")
        expect(tr("Поездка"))
    }

    private fun drive() {
        Repo.driveTiles.value = "knock:1:3"
        open(Screen.Drive)
        press("Детонация")
        expect(tr("Отчёт об откатах"), "3210", "48.5", "AFR 12.25")
        expect("0.3°", tr("кПа"))
        capture("journal")
        press("Отчёт об откатах")
        expect("3 / 3")
        press("Снять выбор")
        expect("0 / 3")
        touch(nodes().first { it.text?.contains("FLKC") == true })
        expect("1 / 3")
        edit(0, "UI 071")
        capture("selection")
        press("Предпросмотр")
        expect("Comment: UI 071", "Knock events (1)", "FLKC")
        check(!visible("FBKC*"))
        capture("preview")
        press("Сохранить в Загрузки")
        expect(tr("Сохранено"))
        capture("saved")
        val downloads = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val filename = nodes().mapNotNull { it.text?.toString() }.first { "Download/Subidash/knock-" in it }.substringAfterLast('/')
        val resolver = targetContext.contentResolver
        resolver.query(downloads, arrayOf("_id"), "_display_name=?", arrayOf(filename), null)!!.use { rows ->
            check(rows.moveToFirst())
            val file = android.content.ContentUris.withAppendedId(downloads, rows.getLong(0))
            val saved = resolver.openInputStream(file)!!.bufferedReader().use { it.readText() }
            val event = Repo.knock.value.events.single { it.source == "FLKC" }
            check(saved.trim() == ("SubiDash Light\n" + ManualReport(listOf(event), "UI 071").section()).trim())
        }
        press("Назад")
        expect("1 / 3", "UI 071")
        press("Закрыть")
        press("Закрыть")
    }

    private fun meters() {
        val initial = MeterPair("session/test", TripMeter(123.45, 12.35, 3723.0), TripMeter(456.78, 43.5, 7505.0))
        TripMeters.current.value = initial
        open(Screen.Fuel)
        press("Поездки")
        press("Счётчики A/B")
        expect("123.45", "456.78", "1:02:03", "2:05:05")
        capture("meters")
        press("Сброс A")
        expect(tr("Сбросить A?"))
        capture("confirm")
        press("Отмена")
        check(TripMeters.current.value == initial)
        press("Сброс A")
        press("Сбросить")
        expect("0:00:00", "456.78")
        check(TripMeters.current.value == initial.reset(true))
        press("Сброс B")
        expect(tr("Сбросить B?"))
        press("Сбросить")
        check(TripMeters.current.value == MeterPair(initial.owner))
        capture("reset")
    }

    private fun recording() {
        open(Screen.Log)
        expect(tr("Для ручной записи подключитесь к ЭБУ."))
        Repo.live.value = EcuSnapshot(rpm = 0)
        Repo.link.value = LinkState.CONNECTED
        Repo.recording.value = Recording(Any())
        expect(tr("Можно записывать при включённом зажигании."))
        press("Ручная запись")
        expect(tr("Ручная запись до отключения от ЭБУ."))
        check(Repo.recording.value.manual)
        capture("record")
        press("Пауза")
        expect(if (language == "en") "Resume" else "Продолжить")
        check(Repo.recording.value.mode == LogCtl.PAUSED)
        capture("paused")
        press("Продолжить")
        check(Repo.recording.value.mode == LogCtl.AUTO)
        press("Стоп")
        check(Repo.recording.value.mode == LogCtl.STOPPED && !Repo.recording.value.manual)
        capture("stopped")
        Repo.recording.value = Recording()
        Repo.link.value = LinkState.NO_CABLE
    }

    private fun knockCsv() {
        val file = File(LogDirs.dirFor(targetContext, "TEST071"), "test071-knock.csv")
        check(file.createNewFile()) { "Test CSV name is already in use" }
        file.writeText("time,duration_s,max_pull_deg,rpm,load_g_rev,throttle_pct,speed_kmh,coolant_c,timing_deg,bump,shock_g,boost_kpa,afr,knock_source\n" +
            "12:10:00.000,0.5,-2,3100,1.7,62,80,85,18,0,\n" +
            "12:10:03.000,0.5,-3.5,3210,1.5,65,80,86,18,0,,48.5,12.25,FBKC*\n")
        try {
            open(Screen.Drive)
            open(Screen.Log)
            scrollTo(file.name, 235)
            press(file.name)
            expect("duration_s")
            settle(750)
            touch(nodes().single { it.contentDescription?.toString() == tr("Таблица") })
            expect(tr("Источник"), "FBKC*", tr("FBKC* — сигнал из определения родственной прошивки."))
            capture("knock-csv")
        } finally { file.delete() }
    }

    private fun afr() {
        Repo.homeTiles.value = "afr:1:3;coolant:1:3"
        open(Screen.Home)
        val cold = EcuSnapshot(rpm = 1400, speedKmh = 0, coolantC = 12, lambda = 1.5f, boostKpa = -50f,
            injPwMs = 2f, throttlePct = 5f)
        fun show(e: EcuSnapshot, expected: AfrReading) {
            val monitor = AfrMonitor()
            monitor.read(e, 1000, false)
            val status = monitor.read(e, 3000, false)
            check(status == expected)
            Repo.live.value = e
            Repo.guard.value = Repo.guard.value.copy(afrReading = status)
            settle(550)
        }
        show(cold, AfrReading.WARMING)
        expect(tr("Возможен прогрев датчика"))
        capture("cold")
        show(cold.copy(coolantC = 90), AfrReading.NORMAL)
        check(!visible(tr("Возможен прогрев датчика")))
        capture("hot")
        show(cold.copy(coolantC = 90, rpm = 2200, speedKmh = 48, throttlePct = 0f, injPwMs = 0f), AfrReading.FUEL_CUT)
        expect(tr("Отсечка топлива"))
        capture("cut")
        Repo.homeTiles.value = "afr:1:3:classic;coolant:1:3"
        show(cold, AfrReading.WARMING)
        expect(tr("Возможен прогрев датчика"))
        capture("dial")
        fun readable() = nodes().any { it.text?.toString() == "22.0" && Rect().of(it).height() >= 14 }
        check(readable())
        show(cold.copy(coolantC = 90), AfrReading.NORMAL)
        check(readable() && !visible(tr("Возможен прогрев датчика")))
        capture("dial-hot")
    }

    private fun trace() {
        open(Screen.Settings)
        press("Система")
        scrollTo("Подготовить отчёт", 620)
        press("Подготовить отчёт")
        expect(tr("Комментарий"), "0 / 3")
        press("Все")
        expect("3 / 3", tr("Предпросмотр"))
        capture("trace")
        // Stop before adding any device or connection details to a report.
        press("Закрыть")
    }
}
