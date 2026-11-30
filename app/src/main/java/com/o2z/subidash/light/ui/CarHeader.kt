package com.o2z.subidash.light.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.EngineId
import com.o2z.subidash.light.ssm.EngineInfo
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * The car in the header from what the ECU says (its ROM: "JDM Forester XT 2003 AT" → «FORESTER XT», «2003 · EJ205 ·
 * 2.0 · турбо»), so nobody has to type it in. A name the driver gave the car himself stays; without an ECU yet the
 * settings' text is shown as before.
 */
@Composable
fun rememberCarHeader(): Pair<String, String> {
    val ctx = LocalContext.current
    val init by Repo.ecuInit.collectAsStateWithLifecycle()
    val demo by Repo.demoOn.collectAsStateWithLifecycle()
    Repo.carVersion.collectAsStateWithLifecycle().value
    val s = Repo.settings
    val guard = Repo.guard.collectAsStateWithLifecycle()
    val turbo by remember { androidx.compose.runtime.derivedStateOf { guard.value.turboCar } }
    val engine = remember(init, demo, turbo) { EngineId.detect(ctx) }
    // another make: what its VIN says (the make, the model year), no Subaru model or engine
    val other by com.o2z.subidash.light.data.CarKind.other.collectAsStateWithLifecycle()
    if (other) {
        val make by com.o2z.subidash.light.data.CarKind.make.collectAsStateWithLifecycle()
        val vin by Repo.vin.collectAsStateWithLifecycle()
        val link by Repo.link.collectAsStateWithLifecycle()
        return com.o2z.subidash.light.data.CarKind.header(
            make?.name, vin.ifEmpty { s.lastVin }, link == com.o2z.subidash.light.data.LinkState.CONNECTED,
            java.util.Calendar.getInstance().get(java.util.Calendar.YEAR), s.carTitle, s.carTitleCustom,
        )
    }
    return carHeader(engine, s.carTitle, s.carSub, s.carTitleCustom)
}

/** Title and caption for [e]; [ownTitle] is kept when [custom] (the driver typed it). */
fun carHeader(e: EngineInfo, title: String, sub: String, custom: Boolean): Pair<String, String> {
    // nothing typed in: no ECU yet means nothing known, not a made-up "2003 EJ20 turbo"
    if (!e.known) return (if (custom && title.isNotBlank()) title else "SUBARU") to when (e.source) {
        "демо" -> "демо-данные"
        "ЭБУ без модели" -> "ЭБУ ${e.romId}"
        // a sports ECU on a CANable has no ROM to tell the car by
        else -> if (!com.o2z.subidash.light.data.CanEcu.active) "подключите ЭБУ"
            else if (com.o2z.subidash.light.ssm.LinkDash.id != null) "ЭБУ Link по CAN" else "CANable на шине"
    }
    val car = e.car
    val words = car?.split(' ')?.filter { it.isNotBlank() }.orEmpty()
    val year = words.firstOrNull { w -> w.toIntOrNull()?.let { it in 1990..2030 } == true }
    // the model: without the market, the year and the gearbox ("MT", "AT", "MT/AT", "5EAT", "CVT")
    val model = words.drop(1).filter { w ->
        w != year && w.uppercase() !in setOf("MT", "AT", "MT/AT", "AT/MT", "5EAT", "4EAT", "CVT", "6MT")
    }.joinToString(" ").uppercase().replace(Regex("\\(.*?\\)"), "").replace(Regex("\\s+"), " ").trim()
    // the driver's own name, else the model by the ECU's ROM, else just the make (never a made-up model)
    val t = if (custom && title.isNotBlank()) title else model.ifEmpty { "SUBARU" }
    val engine = listOf(e.code, e.litres, if (e.diesel) "дизель" else if (e.turbo) "турбо" else "атмо").filter { it.isNotEmpty() }.joinToString(" · ")
    return t to listOfNotNull(year, engine).joinToString(" · ")
}
