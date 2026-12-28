package com.o2z.subidash.light.ssm

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader

/**
 * The driver's own RomRaider logger definition: a whole logger.xml (logger_METRIC_EN_v*.xml) or a piece of one with
 * only <parameter> / <ecuparam> / <switch> elements, the way people share addresses for one ECU. Read into the same
 * [RrParam]s as the bundled base, with tools/romraider/build_defs.py's choices: the SSM protocol only, a metric
 * conversion first. [merge] then lays it over the base: an unscoped parameter replaces it globally, a parameter with
 * the app-specific `rom` attribute replaces it only for those ROMs, and an extended one adds or replaces its address
 * per ROM.
 */
object RomRaiderXml {
    class Addr(val addr: Int, val len: Int, val bit: Int)

    /** An extended parameter: [param] without an address, and where it sits on each ROM it lists. */
    class Ext(val param: RrParam, val roms: Map<String, Addr>)

    /** A standard parameter/switch explicitly limited by the app-specific `rom` attribute. */
    class Scoped(val param: RrParam, val roms: Set<String>)

    class Defs(
        val params: List<RrParam>, val ext: List<Ext>, val version: String, val warnings: List<String> = emptyList(),
        val scoped: List<Scoped> = emptyList(),
    ) {
        val size: Int get() = params.size + ext.size + scoped.size
    }

    /** Why a file is not a definition, in words for the driver. */
    class BadFile(message: String) : Exception(message)

    private val IMPERIAL = setOf("psi", "mmhg", "mph", "f", "inhg")
    private val EXPR_FIX = mapOf("(x*.002542923463176)-.1999836" to "(x*.002542923463176)-19.99836")

    private class Conv(val units: String, val expr: String, val format: String, val storage: String)

    /** [bytes] as the file came: UTF-8 with or without a BOM, UTF-16, or what its declaration says. */
    fun parse(bytes: ByteArray): Defs = parse(text(bytes))

    fun text(bytes: ByteArray): String {
        fun at(i: Int) = bytes.getOrNull(i)?.toInt()?.and(0xFF)
        return when {
            at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF -> String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            at(0) == 0xFE && at(1) == 0xFF -> String(bytes, Charsets.UTF_16)
            at(0) == 0xFF && at(1) == 0xFE -> String(bytes, Charsets.UTF_16)
            else -> {
                val head = String(bytes, 0, minOf(bytes.size, 200), Charsets.ISO_8859_1)
                val enc = Regex("""<\?xml[^>]*encoding\s*=\s*["']([\w.-]+)["']""").find(head)?.groupValues?.get(1)
                val cs = enc?.let { runCatching { charset(it) }.getOrNull() } ?: Charsets.UTF_8
                String(bytes, cs)
            }
        }
    }

    fun parse(text: String): Defs {
        val xp = XmlPullParserFactory.newInstance().newPullParser()
        // hand-made snippets have a bare "&" or an HTML entity in a description more often than not
        runCatching { xp.setFeature("http://xmlpull.org/v1/doc/features.html#relaxed", true) }
        // one root around everything: a snippet is a list of elements, not a document
        xp.setInput(StringReader("<defs>" + body(text) + "</defs>"))
        val params = ArrayList<RrParam>()
        val ext = ArrayList<Ext>()
        val scoped = ArrayList<Scoped>()
        val warnings = ArrayList<String>()
        val ids = HashMap<String, String>()
        fun noteId(id: String, kind: String) {
            val old = ids.put(id, kind)
            if (old != null) warnings += "повторяется id $id ($old и $kind); внутри файла победит последнее определение"
        }
        var version = ""
        var protocols = 0
        try {
            while (true) {
                val ev = xp.next()
                if (ev == XmlPullParser.END_DOCUMENT) break
                if (ev != XmlPullParser.START_TAG) continue
                when (xp.name) {
                    "logger" -> version = xp.attr("version")
                    "protocol" -> { protocols++; if (!xp.attr("id").equals("SSM", true)) skip(xp) }
                    "parameter" -> {
                        val roms = scopedRoms(xp, warnings)
                        parameter(xp).also { p -> noteId(p.id, "parameter"); if (roms == null) params += p else scoped += Scoped(p, roms) }
                    }
                    "switch" -> {
                        val roms = scopedRoms(xp, warnings)
                        switch(xp).also { p -> noteId(p.id, "switch"); if (roms == null) params += p else scoped += Scoped(p, roms) }
                    }
                    "ecuparam" -> ecuparam(xp, warnings).also { noteId(it.param.id, "ecuparam"); ext += it }
                    "transports", "dtcodes" -> skip(xp)
                }
            }
        } catch (e: XmlPullParserException) {
            SsmTrace.log("defs xml: $e")
            throw BadFile("ошибка в XML, строка ${e.lineNumber}")
        }
        if (params.isEmpty() && ext.isEmpty() && scoped.isEmpty())
            throw BadFile(if (protocols > 0) "в файле нет параметров протокола SSM" else "в файле нет элементов parameter, ecuparam или switch")
        return Defs(params, ext, version, warnings, scoped)
    }

    /** Missing `rom` means legacy/global. The app-specific attribute accepts one or more 10-digit ROM IDs. */
    private fun scopedRoms(xp: XmlPullParser, warnings: MutableList<String>): Set<String>? {
        val raw = xp.attr("rom")
        if (raw.isEmpty()) return null
        val listed = raw.split(',', ';', ' ').map { it.trim().uppercase() }.filter { it.isNotEmpty() }
        if (listed.any { !it.matches(Regex("[0-9A-F]{10}")) })
            throw BadFile("${xp.name} ${xp.attr("id")}: атрибут rom должен содержать десятизначные HEX ROM ID")
        val duplicates = listed.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        duplicates.forEach { warnings += "${xp.name} ${xp.attr("id")}: ROM ID $it повторяется в атрибуте rom" }
        return listed.toSet().also { if (it.isEmpty()) throw BadFile("${xp.name} ${xp.attr("id")}: пустой атрибут rom") }
    }

    /**
     * The bundled base ([json], assets/romraider_ssm.json) back as a RomRaider logger.xml: the same parameters, switches
     * and extended parameters this app reads, each with its Russian name in a comment, for the driver to copy what
     * needs fixing into a file of their own (a parameter under the base's id replaces it). Read back it is the base.
     */
    fun exportBase(json: String): String {
        val o = org.json.JSONObject(json)
        val sb = StringBuilder()
        fun esc(v: String) = v.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
        fun comment(v: String) = v.replace("--", "—")
        fun hex(a: Int) = "0x%06X".format(a)
        fun addr(a: Int, len: Int, bit: Int) =
            "<address" + (if (len > 1) " length=\"$len\"" else "") + (if (bit >= 0) " bit=\"$bit\"" else "") + ">${hex(a)}</address>"
        fun convs(c: org.json.JSONArray, pad: String) {
            sb.append("$pad<conversions>\n")
            for (k in 0 until c.length()) {
                val cv = c.getJSONArray(k)
                sb.append("$pad  <conversion units=\"${esc(cv.getString(0))}\" expr=\"${esc(cv.getString(1))}\" format=\"${esc(cv.getString(2))}\"" +
                    cv.getString(3).takeIf { it.isNotEmpty() }?.let { " storagetype=\"${esc(it)}\"" }.orEmpty() + " />\n")
            }
            sb.append("$pad</conversions>\n")
        }
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<!-- База параметров SSM, по которой работает SubiDash Light: ${comment(o.optString("source"))}.\n")
        sb.append("     Это копия для справки, приложение её не читает. Чтобы поправить адрес или формулу, скопируйте parameter\n")
        sb.append("     или ecuparam в свой .xml в папке defs (уровнем выше): параметр с тем же id заменит базовый. -->\n")
        sb.append("<logger version=\"SubiDash Light base\">\n<protocols>\n<protocol id=\"SSM\">\n<parameters>\n")
        val ps = o.getJSONArray("params")
        for (i in 0 until ps.length()) {
            val p = ps.getJSONObject(i)
            p.optString("ru").takeIf { it.isNotEmpty() }?.let { sb.append("  <!-- ${comment(it)} -->\n") }
            sb.append("  <parameter id=\"${esc(p.getString("id"))}\" name=\"${esc(p.getString("n"))}\"")
            p.optString("d").takeIf { it.isNotEmpty() }?.let { sb.append(" desc=\"${esc(it)}\"") }
            sb.append(" target=\"${p.getInt("t")}\"")
            if (p.has("b")) sb.append(" ecubyteindex=\"${p.getInt("b")}\" ecubit=\"${p.getInt("cb")}\"")
            sb.append(">\n")
            p.optJSONArray("a")?.let { a -> sb.append("    ${addr(a.getInt(0), a.getInt(1), a.getInt(2))}\n") }
            p.optJSONArray("aa")?.let { aa -> for (k in 0 until aa.length()) aa.getJSONArray(k).let { x -> sb.append("    ${addr(x.getInt(0), x.getInt(1), -1)}\n") } }
            p.optJSONArray("dep")?.takeIf { it.length() > 0 }?.let { d ->
                sb.append("    <depends>\n")
                for (k in 0 until d.length()) sb.append("      <ref parameter=\"${esc(d.getString(k))}\" />\n")
                sb.append("    </depends>\n")
            }
            convs(p.getJSONArray("c"), "    ")
            sb.append("  </parameter>\n")
        }
        sb.append("</parameters>\n<switches>\n")
        val ss = o.getJSONArray("switches")
        for (i in 0 until ss.length()) {
            val p = ss.getJSONObject(i)
            p.optString("ru").takeIf { it.isNotEmpty() }?.let { sb.append("  <!-- ${comment(it)} -->\n") }
            sb.append("  <switch id=\"${esc(p.getString("id"))}\" name=\"${esc(p.getString("n"))}\" byte=\"${hex(p.getInt("a"))}\" bit=\"${p.getInt("bit")}\"" +
                " target=\"${p.getInt("t")}\"" + (if (p.has("b")) " ecubyteindex=\"${p.getInt("b")}\"" else "") + " />\n")
        }
        sb.append("</switches>\n<ecuparams>\n")
        val es = o.getJSONArray("ecuparams")
        for (i in 0 until es.length()) {
            val p = es.getJSONObject(i)
            p.optString("ru").takeIf { it.isNotEmpty() }?.let { sb.append("  <!-- ${comment(it)} -->\n") }
            sb.append("  <ecuparam id=\"${esc(p.getString("id"))}\" name=\"${esc(p.getString("n"))}\"")
            p.optString("d").takeIf { it.isNotEmpty() }?.let { sb.append(" desc=\"${esc(it)}\"") }
            sb.append(" target=\"${p.getInt("t")}\">\n")
            // the ROMs with the same address in one <ecu>, as RomRaider writes them
            val r = p.getJSONObject("r")
            val byAddr = LinkedHashMap<String, MutableList<String>>()
            for (rom in r.keys()) {
                val a = r.getJSONArray(rom)
                byAddr.getOrPut(addr(a.getInt(0), a.getInt(1), a.getInt(2))) { ArrayList() } += rom
            }
            for ((a, roms) in byAddr) sb.append("    <ecu id=\"${roms.joinToString(",")}\">\n      $a\n    </ecu>\n")
            convs(p.getJSONArray("c"), "    ")
            sb.append("  </ecuparam>\n")
        }
        sb.append("</ecuparams>\n</protocol>\n</protocols>\n</logger>\n")
        return sb.toString()
    }

    /** [text] without what can't stand inside another element: the BOM, the declaration, the DOCTYPE (lines kept). */
    private fun body(text: String): String {
        var s = text.removePrefix("\uFEFF")
        s = Regex("""<\?xml\s[^>]*\?>""").replace(s, "")
        val dt = s.indexOf("<!DOCTYPE")
        if (dt >= 0) {
            val gt = s.indexOf('>', dt)
            val br = s.indexOf('[', dt)
            val end = if (br in dt until (if (gt < 0) Int.MAX_VALUE else gt)) Regex("""]\s*>""").find(s, br)?.range?.last ?: -1 else gt
            if (end > dt) s = s.substring(0, dt) + "\n".repeat(s.substring(dt, end + 1).count { it == '\n' }) + s.substring(end + 1)
        }
        return s
    }

    private fun XmlPullParser.attr(name: String): String = getAttributeValue(null, name)?.trim().orEmpty()

    private fun skip(xp: XmlPullParser) {
        val depth = xp.depth
        while (true) {
            val ev = xp.next()
            if (ev == XmlPullParser.END_DOCUMENT || (ev == XmlPullParser.END_TAG && xp.depth == depth)) return
        }
    }

    /** Every element inside the current one, in order; [tag] may read its text. */
    private fun children(xp: XmlPullParser, tag: (String) -> Unit) {
        val depth = xp.depth
        while (true) {
            val ev = xp.next()
            if (ev == XmlPullParser.END_DOCUMENT || (ev == XmlPullParser.END_TAG && xp.depth == depth)) return
            if (ev == XmlPullParser.START_TAG) tag(xp.name)
        }
    }

    /** "0x00000E", "0xFF4DC0" or a decimal number, as RomRaider writes addresses. */
    fun number(s: String): Int? {
        val t = s.trim()
        val value = if (t.startsWith("0x") || t.startsWith("0X")) t.substring(2).toLongOrNull(16) else t.toLongOrNull()
        return value?.takeIf { it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() }?.toInt()
    }

    private fun address(xp: XmlPullParser, id: String): Addr {
        val len = xp.attr("length").toIntOrNull() ?: 1
        val bit = xp.attr("bit").toIntOrNull() ?: -1
        val text = xp.nextText()
        val a = number(text) ?: throw BadFile("у параметра $id непонятный адрес «${text.trim()}»")
        if (a !in 0..0xFFFFFF || len !in 1..4) throw BadFile("у параметра $id адрес ${text.trim()} длиной $len вне памяти ЭБУ")
        return Addr(a, len, bit)
    }

    private fun conversion(xp: XmlPullParser): Conv {
        val units = xp.attr("units")
        var expr = xp.attr("expr").ifEmpty { "x" }
        if (units.lowercase().startsWith("kpa")) expr = EXPR_FIX[expr] ?: expr
        return Conv(units, expr, xp.attr("format").ifEmpty { "0" }, xp.attr("storagetype"))
    }

    private fun parameter(xp: XmlPullParser): RrParam {
        val id = xp.attr("id")
        if (id.isEmpty()) throw BadFile("parameter без id, строка ${xp.lineNumber}")
        val name = xp.attr("name").ifEmpty { id }
        val desc = xp.attr("desc")
        val target = xp.attr("target").toIntOrNull() ?: 1
        val capByte = xp.attr("ecubyteindex").toIntOrNull() ?: -1
        val capBit = xp.attr("ecubit").toIntOrNull() ?: -1
        var a: Addr? = null
        val more = ArrayList<Int>()
        val deps = ArrayList<String>()
        val cs = ArrayList<Conv>()
        children(xp) { t ->
            when (t) {
                // several addresses are one value, their bytes in order, as RomRaider's convertor reads them
                // (P148: the steering angle's high byte at 0x8D, its low byte at 0x15A)
                "address" -> address(xp, id).let { x -> if (a == null) a = x else repeat(x.len) { more += x.addr + it } }
                "ref" -> xp.attr("parameter").ifEmpty { xp.attr("ecuparam") }.takeIf { it.isNotEmpty() }?.let { deps += it }
                "conversion" -> cs += conversion(xp)
            }
        }
        return build(id, RrParam.Kind.STD, target, name, desc, a, deps, cs).copy(capByte = capByte, capBit = capBit, more = more)
    }

    private fun switch(xp: XmlPullParser): RrParam {
        val id = xp.attr("id")
        if (id.isEmpty()) throw BadFile("switch без id, строка ${xp.lineNumber}")
        val addr = number(xp.attr("byte"))?.takeIf { it in 0..0xFFFFFF } ?: throw BadFile("у переключателя $id непонятный байт «${xp.attr("byte")}»")
        val bit = xp.attr("bit").toIntOrNull()?.takeIf { it in 0..7 } ?: throw BadFile("у переключателя $id непонятный бит «${xp.attr("bit")}»")
        val name = xp.attr("name").ifEmpty { id }
        return RrParam(
            id = id, kind = RrParam.Kind.SWITCH, target = xp.attr("target").toIntOrNull() ?: 1, name = name, nameEn = name, desc = "",
            addr = addr, len = 1, bit = bit, units = "", format = "0", storage = "", expr = RrExpr.parse("x"),
            deps = emptyList(), conversions = emptyMap(), capByte = xp.attr("ecubyteindex").toIntOrNull() ?: -1, capBit = bit,
        ).also { skip(xp) }
    }

    private fun ecuparam(xp: XmlPullParser, warnings: MutableList<String>): Ext {
        val id = xp.attr("id")
        if (id.isEmpty()) throw BadFile("ecuparam без id, строка ${xp.lineNumber}")
        val name = xp.attr("name").trimEnd('*').trim().ifEmpty { id }
        val desc = xp.attr("desc")
        val target = xp.attr("target").toIntOrNull() ?: 1
        val roms = LinkedHashMap<String, Addr>()
        var ecu = emptyList<String>()
        val cs = ArrayList<Conv>()
        children(xp) { t ->
            when (t) {
                "ecu" -> {
                    val listed = xp.attr("id").split(',').map { it.trim().uppercase() }.filter { it.isNotEmpty() }
                    val repeated = listed.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
                    repeated.forEach { warnings += "ecuparam $id: ROM ID $it повторяется в одном списке ECU" }
                    ecu = listed.distinct()
                }
                "address" -> {
                    val a = address(xp, id)
                    ecu.forEach { rom ->
                        val old = roms.put(rom, a)
                        if (old != null) warnings += if (old.addr == a.addr && old.len == a.len && old.bit == a.bit)
                            "ecuparam $id: ROM $rom указан повторно с тем же адресом 0x%06X".format(a.addr)
                        else "ecuparam $id: конфликт адресов ROM $rom: 0x%06X/%d и 0x%06X/%d; внутри файла победит последнее".format(old.addr, old.len, a.addr, a.len)
                    }
                    ecu = emptyList()
                }
                "conversion" -> cs += conversion(xp)
            }
        }
        return Ext(build(id, RrParam.Kind.EXT, target, name, desc, null, emptyList(), cs), roms)
    }

    private fun build(id: String, kind: RrParam.Kind, target: Int, name: String, desc: String, a: Addr?, deps: List<String>, all: List<Conv>): RrParam {
        // some ecuparams list psi or mmHg before kPa: a metric one first, like the converter
        val cs = all.sortedBy { it.units.lowercase().substringBefore(' ') in IMPERIAL }
        val convs = LinkedHashMap<String, RrExpr>()
        cs.forEach { c -> RrExpr.parse(c.expr)?.let { convs.getOrPut(c.units.lowercase()) { it } } }
        val first = cs.firstOrNull()
        return RrParam(
            id = id, kind = kind, target = target, name = name, nameEn = name, desc = desc,
            addr = a?.addr ?: -1, len = a?.len ?: 0, bit = a?.bit ?: -1,
            // one value in memory, one storage: E36 leaves it out on its kPa conversion only, the others say float
            units = first?.units ?: "", format = first?.format ?: "0",
            storage = first?.storage?.ifEmpty { cs.firstOrNull { it.storage.isNotEmpty() }?.storage.orEmpty() } ?: "",
            expr = first?.let { RrExpr.parse(it.expr) }, deps = deps, conversions = convs,
        )
    }

    /**
     * What one file did over the base and the files before it: [std] the standard parameters and switches it added
     * or changed, [ext] the extended ones with the ROMs where it added or changed an address. [same] counts what was
     * already there exactly so (a whole logger.xml repeats most of the base).
     */
    class Stats(
        val added: Int, val replaced: Int, val same: Int, val std: Set<String>, val ext: Map<String, Set<String>>,
        /** The prior source for every definition this file actually replaced; extended keys include the ROM ID. */
        val overrides: Map<String, String> = emptyMap(),
        /** Standard parameters/switches explicitly scoped to ROM IDs. */
        val scoped: Map<String, Set<String>> = emptyMap(),
    ) {
        /** The ids this file changes on [rom]. */
        fun ids(rom: String): Set<String> = std + scoped.filterValues { rom.uppercase() in it }.keys + ext.filterValues { rom.uppercase() in it }.keys
        val roms: Int get() = (ext.values.flatten() + scoped.values.flatten()).toSet().size
    }

    class Merged(
        val all: List<RrParam>, val byRom: Map<String, List<RrParam>>, val stats: List<Stats>,
        val scopedByRom: Map<String, List<RrParam>> = emptyMap(),
        /** Final source filename for each global definition; "база" denotes the bundled RomRaider JSON. */
        val globalSources: Map<String, String> = emptyMap(),
        /** Final source filename for each extended definition, scoped by the ROM whose address it supplies. */
        val extendedSourcesByRom: Map<String, Map<String, String>> = emptyMap(),
        /** Final source filename for each standard/switch override scoped to a ROM. */
        val scopedSourcesByRom: Map<String, Map<String, String>> = emptyMap(),
    )

    /**
     * [files] (name and contents, later ones win) over the base. A parameter with the base's id replaces it; an
     * extended one replaces the base's only on the ROMs it lists, the other ROMs keep theirs. A name the base has in
     * Russian stays Russian when the English one is the same.
     */
    fun merge(base: List<RrParam>, baseByRom: Map<String, List<RrParam>>, files: List<Pair<String, Defs>>): Merged {
        val baseById = base.associateBy { it.id }
        val baseExt = HashMap<String, RrParam>()
        baseByRom.values.forEach { l -> l.forEach { baseExt.getOrPut(it.id) { it } } }
        val all = LinkedHashMap<String, RrParam>()
        base.forEach { all[it.id] = it }
        val stdSource = HashMap<String, String>().also { m -> base.forEach { m[it.id] = "база" } }
        val extSource = HashMap<String, MutableMap<String, String>>()
        baseByRom.forEach { (rom, params) -> extSource[rom] = HashMap<String, String>().also { m -> params.forEach { m[it.id] = "база" } } }
        val touched = HashMap<String, LinkedHashMap<String, RrParam>>()
        fun romMap(rom: String) = touched.getOrPut(rom) { LinkedHashMap<String, RrParam>().also { m -> baseByRom[rom]?.forEach { m[it.id] = it } } }
        val scopedTouched = HashMap<String, LinkedHashMap<String, RrParam>>()
        val scopedSource = HashMap<String, MutableMap<String, String>>()
        fun scopedMap(rom: String) = scopedTouched.getOrPut(rom) { LinkedHashMap() }
        val stats = files.map { (file, d) ->
            var added = 0; var replaced = 0; var same = 0
            val std = LinkedHashSet<String>()
            val scoped = LinkedHashMap<String, Set<String>>()
            val ext = LinkedHashMap<String, Set<String>>()
            val overrides = LinkedHashMap<String, String>()
            for (p in d.params) {
                val q = named(p, baseById[p.id], file)
                val old = all[p.id]
                // A later unscoped definition is global and supersedes any earlier ROM-only override of this ID.
                scopedTouched.values.forEach { it.remove(p.id) }
                scopedSource.values.forEach { it.remove(p.id) }
                if (old != null && sameDefinition(old, q)) { same++; continue }
                if (old != null) { replaced++; overrides[p.id] = stdSource[p.id] ?: "база" } else added++
                all[p.id] = q
                stdSource[p.id] = file
                std += p.id
            }
            for (entry in d.scoped) {
                val p = entry.param
                val q = named(p, baseById[p.id], file)
                var had = false
                val applied = LinkedHashSet<String>()
                for (rom in entry.roms) {
                    val m = scopedMap(rom)
                    val old = m[p.id] ?: all[p.id]
                    if (old != null && sameDefinition(old, q)) continue
                    if (old != null) {
                        had = true
                        overrides["${p.id} · $rom"] = scopedSource[rom]?.get(p.id) ?: stdSource[p.id] ?: "база"
                    }
                    m[p.id] = q
                    scopedSource.getOrPut(rom) { HashMap() }[p.id] = file
                    applied += rom
                }
                when {
                    applied.isEmpty() -> same++
                    had -> replaced++
                    else -> added++
                }
                if (applied.isNotEmpty()) scoped[p.id] = applied
            }
            for (e in d.ext) {
                val b = baseExt[e.param.id]
                val q = named(e.param, b, file)
                val roms = LinkedHashSet<String>()
                var had = false
                for ((rom, a) in e.roms) {
                    val m = romMap(rom)
                    val p = q.copy(addr = a.addr, len = a.len, bit = a.bit)
                    val old = m[p.id]
                    if (old != null && sameDefinition(old, p)) continue
                    if (old != null) { had = true; overrides["${p.id} · $rom"] = extSource[rom]?.get(p.id) ?: "база" }
                    m[p.id] = p
                    extSource.getOrPut(rom) { HashMap() }[p.id] = file
                    roms += rom
                }
                // a known id on ROMs that didn't have it yet adds, not replaces
                when {
                    roms.isEmpty() -> same++
                    had -> replaced++
                    else -> added++
                }
                if (roms.isNotEmpty()) ext[q.id] = roms
            }
            Stats(added, replaced, same, std, ext, overrides, scoped)
        }
        val byRom = if (touched.isEmpty()) baseByRom else HashMap(baseByRom).apply { touched.forEach { (rom, m) -> put(rom, m.values.toList()) } }
        return Merged(
            all = all.values.toList(),
            byRom = byRom,
            stats = stats,
            scopedByRom = scopedTouched.mapValues { it.value.values.toList() },
            globalSources = stdSource.toMap(),
            extendedSourcesByRom = extSource.mapValues { it.value.toMap() },
            scopedSourcesByRom = scopedSource.mapValues { it.value.toMap() },
        )
    }

    private fun named(p: RrParam, base: RrParam?, file: String): RrParam {
        val matchingBase = base?.takeIf {
            it.nameEn.trimEnd('*').trim().equals(p.nameEn.trimEnd('*').trim(), ignoreCase = true)
        }
        // RomRaider's own descriptions start with the id ("E51-MAP is limited…") or are only the id
        val own = p.desc.removePrefix(p.id).removePrefix("-").trim()
        val desc = matchingBase?.desc ?: own
        return p.copy(name = matchingBase?.name ?: p.name, desc = listOf("из файла $file", desc).filter { it.isNotBlank() }.joinToString(". "))
    }

    /** The same reading: address, storage, primary and alternate conversions, capability and display format. */
    fun same(a: RrParam, b: RrParam): Boolean =
        a.kind == b.kind && a.target == b.target && a.addr == b.addr && a.len == b.len && a.bit == b.bit && a.more == b.more &&
            a.storage == b.storage && a.units.equals(b.units, ignoreCase = true) && a.format == b.format &&
            a.capByte == b.capByte && a.capBit == b.capBit && a.deps.toSet() == b.deps.toSet() && sameExpr(a.expr, b.expr) &&
            a.conversions.keys == b.conversions.keys && a.conversions.all { (units, expr) -> b.conversions[units]?.let { sameExpr(expr, it) } == true }

    /** A merge is a no-op only when both the read semantics and the effective display label are unchanged. */
    private fun sameDefinition(a: RrParam, b: RrParam): Boolean =
        same(a, b) && a.name == b.name && a.nameEn.equals(b.nameEn, ignoreCase = true)

    private fun sameExpr(a: RrExpr?, b: RrExpr?): Boolean {
        if (a == null || b == null) return a == null && b == null
        if (a.refs.toSet() != b.refs.toSet()) return false
        val ref = { id: String, u: String? -> 50.0 + ("$id:$u".hashCode() and 0xFF) }
        return listOf(0.0, 1.0, 37.0, 200.0, 1234.5, -3.0).all { x ->
            val p = a.eval(x, ref)
            val q = b.eval(x, ref)
            p == q || (p != null && q != null && kotlin.math.abs(p - q) <= 1e-9 * maxOf(1.0, kotlin.math.abs(p)))
        }
    }
}
