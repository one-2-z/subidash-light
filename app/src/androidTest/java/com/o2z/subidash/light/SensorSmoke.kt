package com.o2z.subidash.light

import android.content.Intent
import android.os.SystemClock
import com.o2z.subidash.light.data.I18n
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.RrValueAge
import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.RrExpr
import com.o2z.subidash.light.ssm.RrParam

/** Synthetic data on a disposable emulator only. */
abstract class SensorSmoke : DashboardSmoke() {
    protected fun exerciseSensors(en: Boolean) {
        val ctx = targetContext
        runOnMainSync { Repo.init(ctx) }
        val lang = if (en) "en" else "ru"
        Repo.settings.language = lang
        Repo.settings.inchesAsked = true
        Repo.settings.screenInches = 7f
        I18n.choose(ctx, lang)
        Repo.settings.watchIds = emptySet()
        Repo.settings.priorityIds = emptySet()
        val p = RrParam("SMOKE", RrParam.Kind.EXT, 1, "TEST RPM", "TEST RPM", "", 100, 2,
            -1, "rpm", "0", "", RrExpr.parse("x"), emptyList(), emptyMap())
        startActivitySync(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("skipSetup", true).putExtra("demo", true).putExtra("openscreen", "Sensors"))
        val reset = if (en) "Reset min/max" else "Сбросить мин/макс"
        expect(reset)
        val now = SystemClock.elapsedRealtime()
        Repo.ecuInit.value = EcuInit("TEST", "0000000000", ByteArray(0))
        Repo.rrRotating.value = true
        Repo.rrPolled.value = listOf(p)
        RrValueAge.note(listOf(p), now - 500)
        RrValueAge.note(listOf(p), now)
        Repo.rrAvailable.value = listOf(p)
        Repo.rrValues.value = mapOf(p.id to 1234.0)
        expect(if (en) "1 available" else "доступно 1")
        Repo.settings.watchIds = setOf(p.id)
        Repo.rrAgeTick.value = now
        SystemClock.sleep(700)
        check(p.id in Repo.settings.watchIds) { "Selection lost" }
        check(Repo.rrAvailable.value.singleOrNull()?.id == p.id) { "Availability changed" }
        check(Repo.rrValues.value[p.id] == 1234.0) { "Value evicted" }
        expect("1234", if (en) "2.0 Hz" else "2.0 Гц")
        tap(if (en) "Normal" else "Обычно")
        expect(if (en) "Faster" else "Чаще")
        check(p.id in Repo.settings.priorityIds)
        tap(reset)
        val undo = if (en) "Undo reset" else "Отменить сброс"
        expect(undo)
        Repo.rrValues.value = mapOf(p.id to 1350.0)
        expect("1350")
        tap(undo)
        expect(reset, "1234", "1350")
        RrValueAge.note(listOf(p), now - 12_000)
        Repo.rrAgeTick.value = SystemClock.elapsedRealtime()
        expect(if (en) "Stale" else "Устарело")
        Repo.rrValues.value = emptyMap()
        RrValueAge.clear()
        Repo.rrSession.value++
        SystemClock.sleep(600)
        check(!visible("1234") && !visible("1350"))
    }
}
