package com.o2z.subidash.light.rom

import com.o2z.subidash.light.ecuflash.*
import kg.forester.sg.rom.RomChecksum
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer

/** All identities, XML and images are synthetic, including the second read. */
class RomHardwareTest {
    @get:Rule val temp = TemporaryFolder()
    private val engine = EngineIdentity("A101B202C3", "010203", DiagnosticCable.KKL, DiagnosticBus.K_LINE)

    private fun definition(
        profile: DensoModel = DensoModel.STI04, id: String = engine.ecuId, name: String = "CAL1",
    ) = """
        <rom>
          <romid><xmlid>$name</xmlid><internalidaddress>20</internalidaddress>
            <internalidstring>DEMOA001</internalidstring><ecuid>$id</ecuid>
            <flashmethod>${profile.method}</flashmethod><memmodel>${profile.chip}</memmodel>
            <checksummodule>subarudbw</checksummodule></romid>
          <scaling name="cell" storagetype="uint8" toexpr="x" frexpr="x" units="u" format="%.0f"/>
          <table name="Cell" type="1D" scaling="cell" address="10020"/>
        </rom>
    """.trimIndent()

    private fun sample(profile: DensoModel = DensoModel.STI04) = ByteArray(profile.size).apply {
        "DEMOA001".toByteArray().copyInto(this, 0x20)
        this[0x10020] = 10
        val table = RomChecksum.tableAt(size)!!
        fill(-1, table, table + 17 * 12)
        ByteBuffer.wrap(this).putInt(table, 0x10000).putInt(table + 4, 0x100ff)
        RomChecksum.fix(this)
    }

    private fun RomLibrary.add(xml: String) = importDefinitions("example.xml", "xml", xml.byteInputStream())
    private fun RomLibrary.image(data: ByteArray) = importBin("demo.bin", "original", data.inputStream())
    private fun RomLibrary.openSample() = open(image(sample()).hash)

    @Test fun exactlySevenCombinationsAcrossBothChipFamiliesAndNoCanOnSerial() {
        var seen = 0
        for (model in DensoModel.entries) {
            val lib = RomLibrary(temp.newFolder())
            lib.add(definition(model, engine.ecuId.lowercase()))
            val file = lib.image(sample(model))
            assertEquals(model, lib.open(file.hash).hardware?.model)
            for (cable in DiagnosticCable.entries) for (bus in DiagnosticBus.entries) {
                val valid = bus == model.bus && (bus != DiagnosticBus.CAN || cable == DiagnosticCable.OPENPORT_20)
                assertEquals(valid, model.accepts(cable, bus))
                if (!valid) continue
                val result = lib.engineFiles(engine.copy(bus = bus, cable = cable))
                assertEquals(EngineMatch.SAME_METADATA, result.match)
                assertEquals(model, result.model)
                assertEquals(listOf(file), result.images)
                seen++
            }
        }
        assertEquals(7, seen)
        assertThrows(IllegalArgumentException::class.java) { engine.copy(bus = DiagnosticBus.CAN) }
    }

    @Test fun identificationIgnoresSizeOnlySiblingIdsAndUnrelatedXmlComments() {
        for (bad in listOf("", "A101", "A101B202CZ", "0000000000", "FFFFFFFFFF"))
            assertThrows(IllegalArgumentException::class.java) { engine.copy(ecuId = bad) }
        val lib = RomLibrary(temp.newFolder())
        lib.add(definition().replace("<memmodel>SH7055</memmodel>", "<!-- <memmodel>SH7055</memmodel> -->"))
        val doc = lib.openSample()
        assertNull(doc.hardware!!.model)
        assertEquals(EngineMatch.UNKNOWN, lib.engineFiles(engine).match)
        val other = engine.copy(ecuId = "A101B202C4")
        assertEquals(EngineMatch.NO_ID, lib.engineFiles(other).match)
        assertEquals(EngineMatch.OTHER_ECU, doc.hardware!!.match(other))
    }

    @Test fun sharedBaseCanSupplyChipAndMethodButNotEngineIdentity() {
        val parent = "<rom><romid><xmlid>BASE</xmlid><memmodel>SH7055</memmodel>" +
            "<flashmethod>STI04</flashmethod></romid></rom>"
        val leaf = definition().replace("<flashmethod>sti04</flashmethod><memmodel>SH7055</memmodel>", "")
            .replace("</romid>", "</romid><include>BASE</include>")
        val lib = RomLibrary(temp.newFolder())
        lib.add(leaf)
        assertEquals(EngineMatch.AMBIGUOUS, lib.engineFiles(engine).match)
        lib.add(parent)
        assertEquals(DensoModel.STI04, lib.openSample().hardware!!.model)
        assertEquals(EngineMatch.SAME_METADATA, lib.engineFiles(engine).match)
        val other = RomLibrary(temp.newFolder())
        other.add(leaf.replace(engine.ecuId, ""))
        other.add(parent.replace("</romid>", "<ecuid>${engine.ecuId}</ecuid></romid>"))
        assertEquals(EngineMatch.NO_ID, other.openSample().hardware!!.match(engine))
        assertTrue(other.engineFiles(engine).images.isEmpty())
    }

    @Test fun unrelatedBusConflictingDescriptionsAndWrongImageNeverBecomeMatches() {
        val lib = RomLibrary(temp.newFolder())
        lib.add(definition())
        lib.image(sample(DensoModel.STI05))
        lib.image(sample().apply { this[0x20] = 0 })
        assertTrue(lib.engineFiles(engine).images.isEmpty())
        val can = engine.copy(bus = DiagnosticBus.CAN, cable = DiagnosticCable.OPENPORT_20)
        assertEquals(EngineMatch.OTHER_BUS, lib.engineFiles(can).match)
        lib.add(definition(DensoModel.CAN, name = "CAL2"))
        assertEquals(EngineMatch.AMBIGUOUS, lib.engineFiles(engine).match)
        assertTrue(lib.engineFiles(can).images.isEmpty())
    }

    @Test fun cleanLocalVersionReopensKeepsOriginalAndReportsBothCellAndChecksumRegions() {
        val dir = temp.newFolder()
        val lib = RomLibrary(dir)
        lib.add(definition())
        val doc = lib.openSample()
        val copy = doc.workingCopy()
        copy.select("Cell", 0).set(22.0)
        assertTrue(copy.preview(emptySet()).audit!!.warnings.isEmpty())
        val version = copy.prepareVersion()
        val saved = lib.saveVersion("copy.bin", version)
        assertEquals(saved, lib.saveVersion("again.bin", version))
        val again = RomLibrary(dir)
        val target = again.open(saved.hash)
        assertEquals("OK", target.checksum)
        assertEquals(2, again.catalog().images.size)
        val (diff, audit) = doc.reviewFiles(target)
        assertEquals(setOf("Cell"), diff.tables)
        assertEquals(emptySet<FileWarning>(), audit.warnings)
        // The cell and its checksum record are in distinct regions of this synthetic image.
        assertEquals(0x10020..0x10020, diff.differences.single { it.table == "Cell" }.addresses)
        assertTrue(diff.checksumBytes > 0)
        assertEquals(1 + diff.checksumBytes, diff.byteCount)
        val checksum = RomChecksum.span(doc.image.size)
        assertTrue(diff.differences.any { it.checksum && it.addresses.first in checksum })
        assertEquals(2, audit.changedRegions)
        assertEquals(setOf(FileWarning.UNCHANGED), doc.reviewFiles(doc).second.warnings)
        assertTrue(again.verifyCopy(doc.image.hash, sample().inputStream()).identical)
        assertTrue(again.verifyCopy(saved.hash, version.bytes().inputStream()).identical)
        assertTrue(copy.closeAfterExport(version, ExportResult.VERIFIED))
    }

    @Test fun checksumBootUnknownDataAndMissingTailAreSeparateWarnings() {
        for (model in DensoModel.entries) {
            val lib = RomLibrary(temp.newFolder())
            lib.add(definition(model))
            val doc = lib.open(lib.image(sample(model)).hash)
            val bytes = sample(model).apply {
                this[1] = 9
                this[0x10020] = 25
                fill(-1, size / 4, 3 * (size / 8))
                fill(-1, size - 4, size)
            }
            val audit = doc.reviewFiles(lib.open(lib.image(bytes).hash)).second
            assertEquals(3, audit.changedRegions)
            assertTrue(audit.warnings.containsAll(listOf(FileWarning.BOOT, FileWarning.CHECKSUM,
                FileWarning.BLANK_REGION, FileWarning.BLANK_END, FileWarning.OUTSIDE_TABLES)))
            val shifted = sample(model).apply {
                ByteBuffer.wrap(this).putInt(RomChecksum.tableAt(size)!! + 4, 0x100ef)
                RomChecksum.fix(this)
            }
            val changed = doc.reviewFiles(lib.open(lib.image(shifted).hash)).second
            assertTrue(FileWarning.CHECKSUM_LAYOUT in changed.warnings)
            val padding = sample(model).apply { this[RomChecksum.span(size).last] = 1 }
            val paddingAudit = doc.reviewFiles(lib.open(lib.image(padding).hash)).second
            assertTrue(FileWarning.CHECKSUM_LAYOUT in paddingAudit.warnings)
        }
    }

    @Test fun differentLengthOrIdentityNeverReusesTheOriginalFilesMapping() {
        val lib = RomLibrary(temp.newFolder())
        lib.add(definition())
        val doc = lib.openSample()
        val other = lib.open(lib.image(sample(DensoModel.CAN)).hash)
        val audit = doc.reviewFiles(other).second
        assertTrue(FileWarning.IDENTITY in audit.warnings)
        assertTrue(FileWarning.LENGTH in audit.warnings)
        assertEquals(0, audit.changedRegions)
    }

    @Test fun shortLongChangedAndCorruptCopiesDoNotLookVerified() {
        val dir = temp.newFolder()
        val lib = RomLibrary(dir)
        val file = lib.image(sample())
        val sample = sample()
        val short = lib.verifyCopy(file.hash, sample.copyOf(9).inputStream())
        assertEquals(9, short.first)
        assertEquals(sample.size - 9, short.differences)
        val long = lib.verifyCopy(file.hash, (sample + 1.toByte()).inputStream())
        assertEquals(sample.size, long.first)
        assertEquals(1, long.differences)
        val changed = lib.verifyCopy(file.hash, sample.apply { this[0] = 12; this[6] = 40 }.inputStream())
        assertFalse(changed.identical)
        assertEquals(2, changed.differences)
        assertEquals(0, changed.first)
        File(dir, file.hash).writeBytes(sample)
        assertEquals(RomIssue.CORRUPT, assertThrows(RomFailure::class.java) {
            lib.verifyCopy(file.hash, sample.inputStream())
        }.issue)
    }

    @Test fun removalIsLocalOnlyAndRequiresTheSameIndexEntry() {
        val dir = temp.newFolder()
        val lib = RomLibrary(dir)
        val a = lib.image(sample())
        val b = lib.image(sample(DensoModel.CAN))
        assertThrows(RomFailure::class.java) { lib.removeImage(a.copy(added = a.added + 1)) }
        lib.removeImage(a)
        assertFalse(File(dir, a.hash).exists())
        assertEquals(listOf(b), RomLibrary(dir).catalog().images)
        assertThrows(RomFailure::class.java) { lib.removeImage(a) }
        assertEquals(RomIssue.SOURCE, assertThrows(RomFailure::class.java) {
            lib.exportOriginal(b.hash, "original", { error("source opened") }) { null }
        }.issue)
    }

    @Test fun staleDefinitionSetRejectsLocalSaveWithoutLosingChanges() {
        val lib = RomLibrary(temp.newFolder())
        lib.add(definition())
        val editor = lib.openSample().workingCopy()
        editor.select("Cell", 0).set(33.0)
        val version = editor.prepareVersion()
        lib.add(definition(DensoModel.CAN, name = "CAL2"))
        assertEquals(RomIssue.CONFLICT, assertThrows(RomFailure::class.java) {
            lib.saveVersion("new.bin", version)
        }.issue)
        assertEquals(1, lib.catalog().images.size)
        assertTrue(editor.dirty)
        assertFalse(editor.close())
    }
}
