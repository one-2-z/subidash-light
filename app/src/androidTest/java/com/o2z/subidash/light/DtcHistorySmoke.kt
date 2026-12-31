package com.o2z.subidash.light

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.o2z.subidash.light.data.DtcCheck
import com.o2z.subidash.light.data.DtcHistory
import com.o2z.subidash.light.data.DtcKind
import com.o2z.subidash.light.data.I18n
import com.o2z.subidash.light.data.Repo

/** Run twice on a disposable emulator. The second process must recover the first process's scans. */
class DtcHistorySmoke : MonitorSmoke() {
    private var monitor = false
    private var only: String? = null
    private var logs = false
    private var sensors: String? = null
    private var restore = false

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        sensors = arguments?.getString("lang")
        restore = arguments?.getString("phase") == "restore"
        logs = arguments?.getString("phase") == "logs"
        monitor = arguments?.getString("phase") == "monitor"
        only = arguments?.getString("only")
        start()
    }

    override fun onStart() {
        val result = Bundle()
        val run = runCatching {
            check(Build.HARDWARE.startsWith("ranchu") || Build.HARDWARE == "goldfish") { "Emulator only" }
            val lang = sensors
            if (monitor) exerciseMonitor(requireNotNull(lang), only)
            else if (logs) exerciseLogs(requireNotNull(lang)) else if (lang == null) exercise() else exerciseSensors(lang == "en")
        }
        val message = if (monitor) "MONITOR PASS $sensors" else if (logs) "LOGS PASS $sensors" else sensors?.let { "SENSORS PASS $it" } ?: if (restore) "DTC PASS EN restore" else "DTC PASS RU seed"
        result.putString("stream", run.exceptionOrNull()?.stackTraceToString() ?: message)
        finish(if (run.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED, result)
    }

    private fun exercise() {
        val ctx = targetContext
        val vin = "JF1TEST0000000001"
        val session = Any()
        val lang = if (restore) "en" else "ru"
        runOnMainSync { Repo.init(ctx) }
        Repo.settings.language = lang
        Repo.settings.inchesAsked = true
        Repo.settings.screenInches = 7f
        I18n.choose(ctx, lang)
        Repo.vin.value = vin
        val at = 1_800_000_000_000L
        if (!restore) {
            ctx.getSharedPreferences("dtc_history", Context.MODE_PRIVATE).edit().remove(checkNotNull(DtcHistory.carKey(vin))).apply()
            DtcHistory.record(ctx, vin, session, listOf(
                DtcCheck(DtcKind.ECU_CURRENT, setOf("P0301")),
                DtcCheck(DtcKind.TCU_MEMORY, setOf("P0700")),
            ), at)
            DtcHistory.record(ctx, vin, session, listOf(DtcCheck(DtcKind.ECU_CURRENT, emptySet())), at + 60_000)
            DtcHistory.record(ctx, vin, session, listOf(DtcCheck(DtcKind.OBD_PENDING, setOf("P0171"))), at + 90_000)
            // Wait for SharedPreferences.apply() writes before instrumentation tears down the process.
            @Suppress("ApplySharedPref")
            check(ctx.getSharedPreferences("dtc_history", Context.MODE_PRIVATE).edit().commit())
        }
        val log = DtcHistory.read(ctx, vin.lowercase(), Any())
        check(log.events.size == 3 && log.events.single { it.code == "P0301" }.gone == at + 60_000)
        check(DtcHistory.read(ctx, vin.dropLast(1) + "2", session).events.isEmpty())
        check(DtcHistory.read(ctx, "", session).events.isEmpty())

        startActivitySync(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("skipSetup", true).putExtra("openscreen", "Dtc").putExtra("vin", vin))
        fun label(ru: String, en: String) = if (restore) en else ru
        val history = label("История", "History")
        val engine = label("История ошибок двигателя", "Engine code history")
        val gearbox = label("История ошибок АКПП", "Transmission code history")
        tap(history)
        expect(engine, "P0171", "P0301", label("Ожидающая", "Pending"), label("Не обнаружен при проверке", "Absent on scan"))
        check(nodes().none { it.text?.toString() == "P0700" })
        tap(label("АКПП", "Gearbox"))
        expect(gearbox, "P0700", label("В памяти", "Stored"))
        check(nodes().none { it.text?.toString() in setOf("P0171", "P0301") })
        tap(label("Двигатель", "Engine"))
        expect(engine, "P0301")
        tap(label("Диагностика", "Diagnostics"))
        expect(label("Коды ещё не прочитаны", "Codes not read yet"))
        check(!visible(engine))
    }

}

abstract class DashboardSmoke : Instrumentation() {
    protected fun nodes(): List<AccessibilityNodeInfo> = buildList {
        fun visit(node: AccessibilityNodeInfo) {
            // API 30 may retain the empty LazyColumn after Compose has replaced its rows.
            if (!node.refresh()) return
            if (node.isVisibleToUser) add(node)
            for (i in 0 until node.childCount) node.getChild(i)?.let { visit(it) }
        }
        uiAutomation.rootInActiveWindow?.let { visit(it) }
    }

    protected fun visible(part: String) = nodes().any { it.text?.contains(part, ignoreCase = true) == true }

    protected fun expect(vararg parts: String) {
        repeat(65) {
            val texts = nodes().mapNotNull { it.text }
            if (parts.all { part -> texts.any { it.contains(part, ignoreCase = true) } }) return
            SystemClock.sleep(150)
        }
        error("Missing " + parts.filterNot(::visible) + " on " + nodes().mapNotNull { it.text }.take(60))
    }

    protected fun tap(label: String) {
        repeat(50) {
            // The navigation rail also has an "АКПП" item before the diagnostic panel.
            var node = nodes().lastOrNull { it.text?.toString()?.equals(label, ignoreCase = true) == true }
            while (node != null && !node.isClickable) node = node.parent
            if (node != null && node.isEnabled && !Rect().also(node::getBoundsInScreen).isEmpty &&
                node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                waitForIdleSync()
                return
            }
            SystemClock.sleep(150)
        }
        error("Cannot tap " + label + " on " + nodes().mapNotNull { it.text }.take(50))
    }
}
