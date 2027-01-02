package com.o2z.subidash.light.rom

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RomLibraryTest {
    @get:Rule val temp = TemporaryFolder()

    private val base = """
        <rom>
          <romid><xmlid>BASE</xmlid></romid>
          <scaling name="load" storagetype="uint16" endian="little" toexpr="x" units="g" format="%.0f"/>
          <scaling name="temp" storagetype="int8" toexpr="x" units="C" format="%.0f"/>
          <scaling name="cell" storagetype="uint8" toexpr="x*2" units="u" format="%.0f"/>
          <table name="Sample" category="Demo" type="3D" scaling="cell">
            <table name="Load" type="X Axis" elements="3" scaling="load"/>
            <table name="Temperature" type="Y Axis" elements="3" scaling="temp"/>
          </table>
        </rom>
    """.trimIndent()
    private val child = """
        <rom>
          <romid><xmlid>LEAF</xmlid><internalidaddress>10</internalidaddress>
            <internalidstring>DEMO0001</internalidstring></romid>
          <include>BASE</include>
          <table name="Sample" address="40">
            <table name="X" address="20"/><table name="Y" address="30"/>
          </table>
        </rom>
    """.trimIndent()

    private val original = ByteArray(0x28000).apply {
        "DEMO0001".toByteArray().copyInto(this, 0x10)
        byteArrayOf(100, 0, -56, 0, 44, 1).copyInto(this, 0x20)
        byteArrayOf(-5, 0, 10).copyInto(this, 0x30)
        byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9).copyInto(this, 0x40)
    }

    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { out ->
            for ((name, xml) in entries) {
                out.putNextEntry(ZipEntry(name))
                out.write(xml.toByteArray())
                out.closeEntry()
            }
        }
        return bytes.toByteArray()
    }
    private fun RomLibrary.bin(data: ByteArray = original) = importBin("stock.bin", "source", data.inputStream())
    private fun RomLibrary.xml(data: String) = importDefinitions("same.xml", "xml", data.byteInputStream())
    private fun RomLibrary.archive(data: ByteArray) = importDefinitions("set", "zip", data.inputStream())
    private fun failure(reason: RomIssue, action: () -> Unit) =
        assertEquals(reason, assertThrows(RomFailure::class.java) { action() }.issue)

    @Test fun binAndSeparateXmlOrZipInEitherOrderPreserveTheOriginal() {
        val expected = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(original))
        val versions = mutableSetOf<String>()
        for (binFirst in listOf(true, false)) for (useZip in listOf(true, false)) {
            val folder = temp.newFolder()
            val library = RomLibrary(folder)
            if (binFirst) assertEquals(RomIssue.NO_DEFS, library.open(library.bin().hash).issue)
            if (useZip) {
                val set = zip("folder/base.xml" to base, "leaf.XML" to child, "README" to "ignore")
                assertEquals(ImportResult(2, 0, 1), library.archive(set))
                assertEquals(ImportResult(0, 2, 1), library.archive(set))
            } else {
                library.xml(child)
                if (binFirst) assertEquals(RomIssue.MISSING_BASE, library.open(expected).issue)
                library.xml(base)
            }
            assertEquals(expected, library.bin().hash)
            assertEquals(expected, library.bin().hash)
            assertEquals(1, library.catalog().images.size)
            val reopened = RomLibrary(folder)
            val doc = reopened.open(expected)
            versions += doc.version
            assertNull(doc.issue)
            assertEquals("LEAF", doc.selected?.xmlId)
            assertEquals("UNKNOWN", doc.checksum)
            failure(RomIssue.CHECKSUM) { doc.workingCopy() }
            val grid = doc.table("Sample")
            assertEquals(AxisView("Load", "g", listOf("100", "200", "300")), grid.x)
            assertEquals(AxisView("Temperature", "C", listOf("-5", "0", "10")), grid.y)
            assertEquals(listOf(listOf("2", "4", "6"), listOf("8", "10", "12"), listOf("14", "16", "18")), grid.values)
            val out = ByteArrayOutputStream()
            assertEquals(ExportResult.VERIFIED, reopened.exportOriginal(expected, "new", { out }) {
                out.toByteArray().inputStream()
            })
            assertArrayEquals(original, out.toByteArray())
            assertEquals(expected, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(out.toByteArray())))
        }
        assertEquals(1, versions.size)
    }

    @Test fun originalAndDuplicateSourcesAreNeverExportDestinations() {
        val library = RomLibrary(temp.newFolder())
        val hash = library.bin().hash
        library.importBin("alias", "alias", original.inputStream())
        for (source in listOf("source", "alias")) failure(RomIssue.SOURCE) {
            library.exportOriginal(hash, source, { error("opened source") }) { null }
        }
        failure(RomIssue.EXPORT) {
            library.exportOriginal(hash, "new", { ByteArrayOutputStream() }) { original.copyOf(30).inputStream() }
        }
        assertThrows(IOException::class.java) { library.exportOriginal(hash, "new", { throw IOException() }) { null } }
        assertEquals(ExportResult.WRITTEN, library.exportOriginal(hash, "new", { ByteArrayOutputStream() }) { null })
        library.bin(original.copyOf().also { it[0] = 4 })
        assertEquals(2, library.catalog().images.map { it.hash }.distinct().size)
    }

    @Test fun twoMatchesNeedExplicitSelectionAndAnOpenViewKeepsItsMap() {
        val library = RomLibrary(temp.newFolder())
        library.xml(base)
        library.xml(child)
        val id = library.bin().hash
        val first = library.open(id)
        library.xml(child.replace("LEAF", "OTHER").replace("address=\"40\"", "address=\"41\""))
        val ambiguous = library.open(id)
        assertEquals(RomIssue.AMBIGUOUS, ambiguous.issue)
        failure(RomIssue.AMBIGUOUS) { ambiguous.workingCopy() }
        assertTrue(ambiguous.tables.isEmpty())
        assertNotEquals(ambiguous.version, first.version)
        val other = library.open(id, ambiguous.choices.single { it.xmlId == "OTHER" }.hash)
        assertEquals("4", other.table("Sample").values[0][0])
        assertEquals("2", first.table("Sample").values[0][0])
        assertEquals(RomIssue.AMBIGUOUS, library.open(id, "stale").issue)
    }

    @Test fun noGuessesOnMissingParentsCyclesIdOrAddressOverflow() {
        val library = RomLibrary(temp.newFolder())
        val id = library.bin().hash
        library.xml(child)
        assertEquals(RomIssue.MISSING_BASE, library.open(id).issue)
        library.xml(base.replace("</rom>", "<include>LEAF</include></rom>"))
        assertEquals(RomIssue.CYCLE, library.open(id).issue)
        val different = RomLibrary(temp.newFolder())
        different.xml(child.replace(">10<", ">7fffffff<"))
        assertEquals(RomIssue.NO_MATCH, different.open(different.bin().hash).issue)
        val outside = RomLibrary(temp.newFolder())
        outside.xml(base)
        outside.xml(child.replace("address=\"40\"", "address=\"7fffffff\""))
        assertEquals(RomIssue.RANGE, outside.open(outside.bin().hash).excluded["Sample"])
    }

    @Test fun swappedAxesLastByteAndUnusableFormula() {
        val library = RomLibrary(temp.newFolder())
        library.xml(base.replace("type=\"3D\"", "type=\"3D\" swapxy=\"true\""))
        library.xml(child.replace("address=\"40\"", "address=\"27ff7\""))
        val image = original.copyOf().also { original.copyInto(it, 0x27ff7, 0x40, 0x49) }
        assertEquals(listOf("2", "8", "14"), library.open(library.bin(image).hash).table("Sample").values[0])
        val broken = RomLibrary(temp.newFolder())
        broken.xml(base.replace("x*2", "x/0"))
        broken.xml(child)
        failure(RomIssue.FORMULA) { broken.open(broken.bin().hash).table("Sample") }
    }

    @Test fun damagedDefinitionDoesNotPreventVerifiedExport() {
        val folder = temp.newFolder()
        val library = RomLibrary(folder)
        val id = library.bin().hash
        library.xml(base)
        val xml = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(base.toByteArray()))
        File(folder, xml).writeText("damaged")
        val view = RomLibrary(folder).open(id)
        assertEquals(RomIssue.CORRUPT, view.issue)
        assertTrue(view.tables.isEmpty())
        val out = ByteArrayOutputStream()
        assertEquals(ExportResult.VERIFIED, library.exportOriginal(id, "new", { out }) {
            out.toByteArray().inputStream()
        })
    }

    @Test fun sizeAndDepthLimitsApplyBeforePublication() {
        val library = RomLibrary(temp.newFolder())
        val deep = "<rom><romid><xmlid>X</xmlid></romid>" + "<x>".repeat(17) + "</x>".repeat(17) + "</rom>"
        failure(RomIssue.LIMIT) { library.xml(deep) }
        failure(RomIssue.LIMIT) { library.archive(zip("file.xml" to " ".repeat(XML_LIMIT + 1))) }
        failure(RomIssue.LIMIT) {
            library.archive(zip(*(0..MAX_ENTRIES).map { "$it.xml" to child }.toTypedArray()))
        }
        assertEquals(0, library.catalog().definitionCount)
    }

    @Test fun failedBatchLeavesPriorCatalogAndBytesUntouched() {
        val folder = temp.newFolder()
        val library = RomLibrary(folder)
        val id = library.bin().hash
        library.xml(base)
        val before = library.catalog()
        failure(RomIssue.CONFLICT) {
            library.archive(zip("leaf.xml" to child, "new.xml" to base.replace("x*2", "x*3")))
        }
        failure(RomIssue.XML) { library.xml("<!DOCTYPE rom SYSTEM 'file:///missing'><rom/>") }
        failure(RomIssue.XML) { library.xml("<rom>") }
        failure(RomIssue.BIN) { library.bin(ByteArray(0)) }
        failure(RomIssue.LIMIT) { library.bin(ByteArray(0x200001)) }
        failure(RomIssue.ZIP) { library.archive(zip("a/../escape.xml" to child)) }
        failure(RomIssue.ZIP) { library.archive(zip("a.xml" to child, "A.xml" to child)) }
        failure(RomIssue.ZIP) { library.archive(zip("a.zip" to "nested")) }
        failure(RomIssue.ZIP) { library.archive(zip("a.xml" to child).dropLast(22).toByteArray()) }
        assertEquals(before, RomLibrary(folder).catalog())
        assertArrayEquals(original, File(folder, id).readBytes())
        File(folder, id).writeBytes(original.copyOf().also { it[1] = 1 })
        failure(RomIssue.CORRUPT) { library.exportOriginal(id, "new", { error("opened destination") }) { null } }
    }
}
