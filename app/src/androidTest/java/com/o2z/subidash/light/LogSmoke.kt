package com.o2z.subidash.light

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.provider.MediaStore
import android.view.accessibility.AccessibilityNodeInfo as Node
import com.o2z.subidash.light.data.I18n
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.service.LogDirs
import java.io.File

/** Two generated files, opened through Screen.Log on a disposable 800 x 480 emulator. */
abstract class LogSmoke : SensorSmoke() {
    protected fun exerciseLogs(lang: String) {
        val ctx = targetContext
        runOnMainSync { Repo.init(ctx) }
        Repo.settings.language = lang
        Repo.settings.inchesAsked = true
        Repo.settings.screenInches = 7f
        I18n.choose(ctx, lang)
        val dir = LogDirs.dirFor(ctx, "TEST071")
        val a = File(dir, "test071-A.csv")
        val b = File(dir, "test071-B.csv")
        val header = "Time (s),RPM,Boost (kPa),Aux (%),Oil (C),Load (%)"
        val sample = listOf(0, 1, 2, 3, 4, 4, 5, 11, 12, 12, 13, 14, 15, 16)
        val lines = sample.mapIndexed { i, t -> "$t,${1000 + i * 100},${100 + i * 10},$i,80,$t" }
        a.writeText((listOf(header) + lines).joinToString("\n"))
        b.writeText("Time (msec),Engine Speed(rpm),MAP (kPa),Boost (psi)\n0,1100,110,2\n5000,2000,130,5\n11000,1700,125,4\n12000,1800,140,6\n")
        startActivitySync(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("skipSetup", true).putExtra("openscreen", "Log"))
        fun bounds(n: Node) = Rect().also(n::getBoundsInScreen)
        fun icon(ru: String) {
            repeat(48) {
                val n = nodes().lastOrNull { it.contentDescription?.toString() == tr(ru) }
                // A parent supplied by the API 30 cache can still be disabled after zooming.
                if (n != null && !bounds(n).isEmpty) {
                    val rect = bounds(n)
                    val time = SystemClock.uptimeMillis()
                    for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                        val event = android.view.MotionEvent.obtain(time, SystemClock.uptimeMillis(), action,
                            rect.exactCenterX(), rect.exactCenterY(), 0)
                        event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                        check(uiAutomation.injectInputEvent(event, true))
                        event.recycle()
                    }
                    waitForIdleSync()
                    SystemClock.sleep(420)
                    return
                }
                SystemClock.sleep(150)
            }
            error("Cannot tap $ru on " + nodes().mapNotNull { it.contentDescription ?: it.text }.take(45))
        }
        fun capture(name: String) {
            SystemClock.sleep(500)
            val image = checkNotNull(uiAutomation.takeScreenshot())
            check(image.width == 800 && image.height == 480)
            File(ctx.cacheDir, "$name-$lang.png").outputStream().use {
                image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            image.recycle()
            val fields = nodes().mapNotNull { n -> (n.contentDescription ?: n.text)?.let { "$it " + bounds(n).toShortString() } }
            File(ctx.cacheDir, "$name-$lang.txt").writeText(fields.joinToString("\n"))
        }
        expect(tr("Запись лога"))
        for (step in 0..9) {
            if (visible(a.name)) break
            nodes().filter { it.isScrollable && bounds(it).centerX() in 135..440 }
                .forEach { it.performAction(Node.ACTION_SCROLL_FORWARD) }
            SystemClock.sleep(450)
        }
        capture("files")
        tap(a.name)
        expect("Boost", "RPM")
        capture("charts")
        icon("Таблица")
        expect(tr("Столбцы"), tr("Среднее"), "1000", "1650", "2300")
        tap(tr("Столбцы"))
        expect("Oil")
        tap("Oil")
        tap(tr("Готово"))
        SystemClock.sleep(400)
        expect("Oil")
        icon("Увеличить")
        expect("4.000", "12.000", "1400", "1650", "1900", "Oil")
        capture("table")
        icon("Сохранить показанный отрезок")
        waitForIdleSync()
        val uri = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val name = "test071-A_0-04_0-12"
        ctx.contentResolver.query(uri, arrayOf("_id"), "_display_name LIKE ?", arrayOf("$name%"), "_id DESC")!!.use { files ->
            check(files.moveToFirst()) { "No saved interval" }
            val id = android.content.ContentUris.withAppendedId(uri, files.getLong(0))
            val saved = ctx.contentResolver.openInputStream(id)!!.bufferedReader().use { it.readLines() }
            check(saved == listOf(header) + lines.subList(4, 10)) { "Incorrect interval $saved" }
        }
        icon("Увеличить")
        expect(tr("На участке нет записей."))
        icon("Уменьшить")
        icon("Сравнить")
        tap("TEST071 / " + b.name)
        expect("A · RPM", "B · Engine Speed")
        tap("A · RPM")
        expect("Boost · " + tr("кПа"))
        tap("Boost · " + tr("кПа"))
        expect("A · Boost", "B · Boost")
        tap("+0.1")
        expect("B 0.100")
        tap("B 0.100")
        expect("B 0.000")
        capture("compare")
        tap(tr("По времени"))
        expect(tr("По оборотам"), "1400", "2000")
        capture("rpm")
        icon("Увеличить")
        expect(tr("На участке нет данных для сравнения."))
        icon("Весь график")
        expect("1000", "2300")
        a.delete()
        b.delete()
    }
}
