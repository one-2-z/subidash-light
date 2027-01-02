package com.o2z.subidash.light.rom

import kg.forester.sg.rom.RomDefParser
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.StringReader
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.text.Normalizer
import java.util.zip.CRC32
import java.util.zip.ZipException
import java.util.zip.ZipFile

enum class RomIssue {
    LIMIT, BIN, XML, ZIP, CONFLICT, CORRUPT, SPACE, SOURCE, EXPORT,
    NO_DEFS, NO_MATCH, AMBIGUOUS, MISSING_BASE, CYCLE, SCHEMA, RANGE, FORMULA, STATE,
    CHECKSUM, VALUE, SELECTION, UNITS, OVERLAP, AXIS, SIMULATION
}

class RomFailure(val issue: RomIssue) : Exception(issue.name)

internal fun ensureRom(condition: Boolean, issue: RomIssue) {
    if (!condition) throw RomFailure(issue)
}

internal fun sha256(data: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

internal fun InputStream.bounded(limit: Int): ByteArray {
    val buffer = ByteArray(16 * 1024)
    val out = ByteArrayOutputStream()
    while (true) {
        val n = read(buffer)
        if (n < 0) return out.toByteArray()
        ensureRom(n > 0 && n <= limit - out.size(), RomIssue.LIMIT)
        out.write(buffer, 0, n)
    }
}

internal const val XML_LIMIT = 6 * 1024 * 1024
internal const val MAX_ENTRIES = 256
private const val EXPANDED_LIMIT = 16 * 1024 * 1024
private const val MAX_TAGS = 50_000

internal class DefinitionBudget {
    private var tags = 0
    private var tables = 0

    // CarPulse's parser tolerates malformed input. Admit only strict, bounded XML before calling it.
    fun parse(data: ByteArray, hash: String): Definition {
        try {
            val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString().removePrefix("\uFEFF")
            ensureRom(!text.contains("<!DOCTYPE", true) && !text.contains("<!ENTITY", true) &&
                '\u0000' !in text, RomIssue.XML)
            val xml = XmlPullParserFactory.newInstance().newPullParser()
            xml.setInput(StringReader(text))
            var roots = 0
            var ids = 0
            val fields = mutableSetOf<String>()
            var method = ""
            var chip = ""
            val scales = mutableSetOf<String>()
            val readOnly = mutableSetOf<String>()
            var parent = ""
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType != XmlPullParser.START_TAG) continue
                ensureRom(++tags <= MAX_TAGS && xml.depth <= 16 && xml.attributeCount <= 40, RomIssue.LIMIT)
                val tag = xml.name.lowercase()
                if (xml.depth == 1) ensureRom(++roots == 1 && tag == "rom", RomIssue.XML)
                if (xml.depth == 2) parent = tag
                when (tag) {
                    "rom" -> ensureRom(xml.depth == 1, RomIssue.XML)
                    "romid" -> ensureRom(xml.depth == 2 && ++ids == 1, RomIssue.XML)
                    "include", "scaling" -> ensureRom(xml.depth == 2, RomIssue.XML)
                    "table" -> {
                        ensureRom(xml.depth == 2 || xml.depth == 3 && parent == "table", RomIssue.XML)
                        ensureRom(++tables <= 12_000, RomIssue.LIMIT)
                    }
                }
                if (xml.depth == 3 && parent == "romid") ensureRom(fields.add(tag), RomIssue.XML)
                // The upstream editor discards these fields. Read them from the validated
                // romid element only, never from comments, free text or similarly named tables.
                if (xml.depth == 3 && parent == "romid" && (tag == "flashmethod" || tag == "memmodel")) {
                    val value = xml.nextText().trim()
                    ensureRom(value.length <= 128, RomIssue.XML)
                    if (tag == "flashmethod") method = value else chip = value
                    continue
                }
                val attrs = mutableMapOf<String, String>()
                for (i in 0 until xml.attributeCount) {
                    val name = xml.getAttributeName(i).lowercase()
                    val value = xml.getAttributeValue(i)
                    ensureRom(value.length <= 4096 && attrs.put(name, value) == null, RomIssue.XML)
                    when (name) {
                        "toexpr", "frexpr" -> ensureRom(value.length <= 256 &&
                            value.count { it in "()+-*/" } <= 64, RomIssue.LIMIT)
                        "endian" -> ensureRom(value.lowercase() in setOf("big", "little"), RomIssue.SCHEMA)
                        "swapxy" -> ensureRom(value.lowercase() in setOf("true", "false"), RomIssue.SCHEMA)
                        "elements" -> ensureRom((value.toIntOrNull() ?: 0) in 1..1024, RomIssue.SCHEMA)
                    }
                }
                if (tag == "scaling") {
                    val name = attrs["name"] ?: throw RomFailure(RomIssue.XML)
                    if (!attrs["storagetype"].equals("bloblist", true)) ensureRom(scales.add(name), RomIssue.CONFLICT)
                    // The upstream parser treats malformed bounds as absent. Keep existing definitions
                    // viewable, but don't let an invalid bound turn into an unrestricted edit.
                    if (listOf("min", "max", "inc").any { it in attrs && attrs[it]?.toDoubleOrNull()?.isFinite() != true }) {
                        readOnly += name
                    }
                }
            }
            ensureRom(roots == 1 && ids == 1, RomIssue.XML)
            val parsed = RomDefParser.parse(text) ?: throw RomFailure(RomIssue.XML)
            ensureRom(parsed.xmlId.length in 1..128 && parsed.internalId.length <= 128 &&
                parsed.internalId.all { it.code in 32..126 } && parsed.includes.size <= 32, RomIssue.XML)
            ensureRom("internalidaddress" !in fields || parsed.internalIdAt != null, RomIssue.RANGE)
            ensureRom(parsed.tables.all { it.name.isNotBlank() && it.axes.size <= 2 } &&
                parsed.tables.distinctBy { it.name }.size == parsed.tables.size, RomIssue.SCHEMA)
            return Definition(hash, parsed, readOnly.mapNotNull { parsed.scalings[it] }.toSet(), method, chip)
        } catch (e: RomFailure) {
            throw e
        } catch (_: Exception) {
            throw RomFailure(RomIssue.XML)
        }
    }
}

private fun ByteArray.zipSignature() = size >= 2 && this[0] == 80.toByte() && this[1] == 75.toByte()

// ZipFile requires the central directory. Stream every entry within the budget and verify its CRC.
// Entry names are display data only. Nothing is ever extracted to an archive-supplied path.
internal fun readDefinitions(dir: File, input: InputStream, name: String, accept: (String, ByteArray) -> Unit): Int {
    val bytes = input.bounded(XML_LIMIT)
    if (!bytes.zipSignature()) {
        accept(name, bytes)
        return 0
    }
    ensureRom(dir.usableSpace > bytes.size, RomIssue.SPACE)
    val temp = File.createTempFile("defs-", ".zip", dir)
    var ignored = 0
    try {
        temp.writeBytes(bytes)
        ZipFile(temp).use { zip ->
            ensureRom(zip.size() in 1..MAX_ENTRIES, RomIssue.LIMIT)
            val names = mutableSetOf<String>()
            var remaining = EXPANDED_LIMIT
            var seen = false
            for (entry in zip.entries().asSequence()) {
                val path = Normalizer.normalize(entry.name, Normalizer.Form.NFC).replace('\\', '/').removeSuffix("/")
                ensureRom(path.length <= 512 && ':' !in path && path.none { it.isISOControl() } &&
                    path.split('/').all { it.isNotBlank() && it != "." && it != ".." } &&
                    names.add(path.lowercase()) && !path.endsWith(".zip", true), RomIssue.ZIP)
                ensureRom(entry.size in 0L..remaining.toLong(), RomIssue.LIMIT)
                val data = zip.getInputStream(entry).use { it.bounded(minOf(remaining, XML_LIMIT)) }
                remaining -= data.size
                ensureRom(data.size.toLong() == entry.size && !data.zipSignature() &&
                    CRC32().apply { update(data) }.value == entry.crc, RomIssue.ZIP)
                if (!entry.isDirectory && path.endsWith(".xml", true)) {
                    accept(path.substringAfterLast('/'), data)
                    seen = true
                } else if (!entry.isDirectory) ignored++
            }
            ensureRom(seen, RomIssue.ZIP)
        }
    } catch (_: ZipException) {
        throw RomFailure(RomIssue.ZIP)
    } catch (_: IllegalArgumentException) {
        throw RomFailure(RomIssue.ZIP)
    } finally {
        temp.delete()
    }
    return ignored
}
