package com.o2z.subidash.light.rom

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.HexFormat

class RomWorkingCopyTest {
    @get:Rule val temp = TemporaryFolder()

    private val checksum = 0x7fb80
    private val definition = """
        <rom>
          <romid><xmlid>TEST</xmlid><internalidaddress>10</internalidaddress>
            <internalidstring>EDIT0001</internalidstring><checksummodule>subarudbw</checksummodule></romid>
          <scaling name="axis" storagetype="uint8" toexpr="x" frexpr="x" units="n" format="%.0f"/>
          <scaling name="cell" storagetype="uint8" toexpr="x/2" frexpr="x*2" units="u"
                   format="%.1f" min="0" max="100" inc=".1"/>
          <table name="Grid" type="3D" scaling="cell" address="40">
            <table name="X" elements="3" scaling="axis" address="20"/>
            <table name="Y" elements="3" scaling="axis" address="24"/>
          </table>
          <table name="Other" type="2D" scaling="cell" address="50">
            <table name="X" elements="3" scaling="axis" address="20"/>
          </table>
          <scaling name="switch" storagetype="bloblist">
            <data name="A" value="0012"/><data name="A" value="1234"/><data name="B" value="5678"/>
          </scaling>
          <table name="Switch" scaling="switch" address="60"/>
        </rom>
    """.trimIndent()

    // One active record, with a separately computed reference sum of big-endian words.
    private fun signed(bytes: ByteArray): ByteArray {
        val buffer = ByteBuffer.wrap(bytes)
        val sum = (0x10 until 0x100 step 4).sumOf { buffer.getInt(it).toLong() }
        buffer.putInt(checksum, 0x10).putInt(checksum + 4, 0xff).putInt(checksum + 8, (0x5aa5a55aL - sum).toInt())
        return bytes
    }

    private val original = signed(ByteArray(0x80000).apply {
        "EDIT0001".toByteArray().copyInto(this, 0x10)
        byteArrayOf(10, 20, 50).copyInto(this, 0x20)
        byteArrayOf(40, 30, 10).copyInto(this, 0x24)
        byteArrayOf(2, 4, 10, 6, 18, 16, 14, 20, 22).copyInto(this, 0x40)
        byteArrayOf(0x12, 0x34).copyInto(this, 0x60)
        fill(-1, checksum, checksum + 17 * 12)
    })

    private fun hash(bytes: ByteArray) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
    private fun failure(reason: RomIssue, action: () -> Unit) =
        assertEquals(reason, assertThrows(RomFailure::class.java) { action() }.issue)

    private fun open(
        xml: String = definition, data: ByteArray = original, library: RomLibrary = RomLibrary(temp.newFolder()),
    ): RomDocument {
        library.importDefinitions("demo.xml", "xml", xml.byteInputStream())
        val image = library.importBin("stock.bin", "source", data.inputStream())
        return library.open(image.hash)
    }

    private fun extra(xml: String) = definition.replace("</rom>", "${xml}</rom>")

    @Test fun singleCellReadsRoundedStorageAndOnlyChangesThatByteAndTheVersionChecksum() {
        val dir = temp.newFolder()
        val lib = RomLibrary(dir)
        val id = hash(original)
        val doc = open(library = lib)
        assertEquals("OK", doc.checksum)
        val edit = doc.workingCopy()
        val cell = edit.select("Grid", 4)
        assertFalse(edit.dirty)
        assertArrayEquals(original, edit.prepareVersion().bytes())
        assertEquals(listOf(9.0), cell.set(9.25)) // 18.5 rounds to even
        assertFalse(edit.canUndo)
        assertEquals(listOf(10.0), cell.set(9.75))
        assertTrue(cell.changed)
        assertTrue(edit.dirty)
        assertEquals("10.0", edit.table("Grid").values[1][1])
        assertEquals("9.0", doc.table("Grid").values[1][1])
        val version = edit.prepareVersion()
        val expected = signed(original.copyOf().apply { this[0x44] = 20 })
        assertArrayEquals(expected, version.bytes())
        assertEquals(listOf(0x44, checksum + 8), original.indices.filter { original[it] != expected[it] })
        assertEquals(id, version.parentHash)
        assertEquals(hash(expected), version.hash)
        assertEquals(doc.version, version.definitions)
        assertEquals(doc.selected!!.hash, version.definitionHash)
        assertEquals("OK", version.checksum)
        version.bytes().fill(0)
        val out = ByteArrayOutputStream()
        assertEquals(ExportResult.VERIFIED, lib.exportOriginal(id, "out", { out }) { out.toByteArray().inputStream() })
        assertArrayEquals(original, out.toByteArray())
        assertEquals(id, hash(out.toByteArray()))
        assertArrayEquals(original, File(dir, id).readBytes())
        assertEquals(listOf("Grid"), edit.undo())
        assertFalse(edit.canUndo)
        assertFalse(edit.dirty)
        assertFalse(cell.changed)
        assertArrayEquals(original, edit.prepareVersion().bytes())
        assertArrayEquals(expected, version.bytes())
    }

    @Test fun sessionsHaveIndependentHistoriesAndKeepTheSelectedDefinitionAfterImport() {
        val lib = RomLibrary(temp.newFolder())
        val doc = open(library = lib)
        val a = doc.workingCopy()
        val b = doc.workingCopy()
        a.select("Grid", 1).set(11.0)
        b.select("Grid", 1).set(13.0)
        val another = definition.replace(">TEST<", ">OTHER<").replace("address=\"40\"", "address=\"41\"")
        lib.importDefinitions("other.xml", "xml2", another.byteInputStream())
        val fresh = lib.open(doc.image.hash)
        failure(RomIssue.AMBIGUOUS) { fresh.workingCopy() }
        val choice = fresh.choices.single { it.xmlId == "OTHER" }
        val c = lib.open(doc.image.hash, choice.hash).workingCopy()
        assertNotEquals(doc.version, c.document.version)
        assertEquals(listOf(5.0), c.select("Grid", 1).copy().values)
        a.undo()
        assertEquals(listOf(2.0), a.select("Grid", 1).copy().values)
        assertEquals(listOf(13.0), b.select("Grid", 1).copy().values)
        assertEquals(doc.version, b.prepareVersion().definitions)
        b.select("Grid", 1).revert()
        assertFalse(b.dirty)
        assertTrue(b.canUndo)
        b.undo()
        assertEquals("13.0", b.table("Grid").values[0][1])
        b.undo()
        assertFalse(b.dirty)
        assertFalse(a.canUndo)
        assertFalse(c.canUndo)
    }

    @Test fun badOffAndUnknownDoNotSilentlyBecomeVerified() {
        val damaged = original.copyOf().apply { this[0x40] = 9 }
        val bad = open(data = damaged)
        assertEquals("BAD", bad.checksum)
        val edit = bad.workingCopy()
        failure(RomIssue.CHECKSUM) { edit.prepareVersion() }
        assertArrayEquals(signed(damaged.copyOf()), edit.prepareVersion(repairBadChecksum = true).bytes())
        assertFalse(edit.dirty)
        val off = original.copyOf().apply {
            ByteBuffer.wrap(this).putLong(checksum, 0L).putInt(checksum + 8, 0x5aa5a55a)
        }
        val disabled = open(data = off).workingCopy()
        disabled.select("Grid", 3).set(11.0)
        val candidate = disabled.prepareVersion()
        assertEquals("OFF", candidate.checksum)
        assertArrayEquals(off.copyOf().apply { this[0x43] = 22 }, candidate.bytes())
        val unknown = open(data = original.copyOf().apply { fill(0, checksum) })
        failure(RomIssue.CHECKSUM) { unknown.workingCopy() }
        assertEquals("9.0", unknown.table("Grid").values[1][1])
    }

    @Test fun entireRectangleIsOneUndoEvenWithSwappedStorage() {
        val edit = open(definition.replace("type=\"3D\"", "type=\"3D\" swapxy=\"true\"")).workingCopy()
        val area = edit.select("Grid", 7, 3)
        assertEquals(RomBlock(2, 2, "u", listOf(2.0, 9.0, 5.0, 8.0)), area.copy())
        assertEquals(List(4) { 10.0 }, area.set(parseRomNumber("10,0")))
        assertEquals(List(4) { 10.5 }, area.step(1))
        assertEquals(List(4) { 10.0 }, area.step(-1))
        assertEquals(List(4) { 12.0 }, area.add(2.0))
        assertEquals(List(4) { 15.0 }, area.scale(25.0))
        val block = edit.select("Grid", 0, 1).copy()
        val target = edit.select("Grid", 7, 6)
        assertEquals(listOf(1.0, 3.0), target.paste(block))
        assertArrayEquals(signed(original.copyOf().apply {
            this[0x41] = 30
            this[0x44] = 30
            this[0x42] = 2
            this[0x45] = 6
        }), edit.prepareVersion().bytes())
        edit.undo()
        assertEquals(List(4) { 15.0 }, area.copy().values)
        area.revert()
        assertFalse(edit.dirty)
        edit.undo()
        assertEquals(List(4) { 15.0 }, area.copy().values)
        repeat(5) { edit.undo() }
        assertFalse(edit.dirty)
        assertFalse(edit.canUndo)
    }

    @Test fun invalidGroupDoesNotWriteFirstCellsOrConsumePreviousUndo() {
        val edit = open().workingCopy()
        edit.select("Grid", 2).set(99.0)
        val before = edit.prepareVersion().bytes()
        val line = edit.select("Grid", 0, 2)
        failure(RomIssue.VALUE) { line.add(2.0) }
        failure(RomIssue.VALUE) { line.scale(10.0) }
        failure(RomIssue.VALUE) { line.set(-0.01) }
        failure(RomIssue.VALUE) { line.step(0) }
        failure(RomIssue.SELECTION) { edit.select("Grid", 0, 9) }
        failure(RomIssue.SELECTION) { edit.select("Grid", -1) }
        val block = line.copy()
        failure(RomIssue.SELECTION) { line.paste(block.copy(cols = 1, rows = 3)) }
        failure(RomIssue.SELECTION) { line.paste(block.copy(values = listOf(1.0))) }
        failure(RomIssue.UNITS) { line.paste(block.copy(units = "other")) }
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, 100.01)) {
            failure(RomIssue.VALUE) { line.paste(block.copy(values = listOf(1.5, 3.0, bad))) }
        }
        assertArrayEquals(before, edit.prepareVersion().bytes())
        edit.undo()
        assertFalse(edit.canUndo)
        assertFalse(edit.dirty)
    }

    @Test fun commaAndPointAreDecimalSeparatorsOnly() {
        assertEquals(-12.5, parseRomNumber(" -12,5 "), 0.0)
        assertEquals(0.25, parseRomNumber(".25"), 0.0)
        for (bad in listOf("NaN", "1e400", "1e-999", "1,2.3", "1 234", "1.000,50", "0x12", "", "1f")) {
            failure(RomIssue.VALUE) { parseRomNumber(bad) }
        }
    }

    @Test fun interpolationUsesRealIncreasingAndDecreasingAxisSteps() {
        val edit = open().workingCopy()
        val all = edit.select("Grid", 0, 8)
        assertEquals(listOf(1.0, 2.0, 5.0, 3.0, 4.0, 8.0, 7.0, 8.0, 11.0), all.interpolate(Interpolation.ACROSS))
        edit.undo()
        assertEquals(listOf(1.0, 2.0, 5.0, 3.0, 4.5, 7.0, 7.0, 10.0, 11.0), all.interpolate(Interpolation.DOWN))
        edit.undo()
        assertEquals(listOf(1.0, 2.0, 5.0, 3.0, 4.0, 7.0, 7.0, 8.0, 11.0), all.interpolate(Interpolation.BOTH))
        edit.undo()
        failure(RomIssue.SELECTION) { edit.select("Grid", 0, 1).interpolate(Interpolation.ACROSS) }
        failure(RomIssue.SELECTION) { edit.select("Grid", 0, 2).interpolate(Interpolation.BOTH) }
        assertFalse(edit.dirty)
        assertFalse(edit.canUndo)
    }

    @Test fun sharedAxesReportAllOwnersAndRejectDuplicatesReversalAndPartialRevert() {
        val edit = open().workingCopy()
        val x = edit.select("Grid", 1, part = RomPart.X)
        val both = listOf("Grid", "Other")
        assertEquals(both, x.owners)
        failure(RomIssue.AXIS) { x.set(10.4) } // rounds onto the first point
        failure(RomIssue.AXIS) { x.set(51.0) }
        failure(RomIssue.AXIS) {
            edit.select("Grid", 0, 2, RomPart.X).paste(RomBlock(3, 1, "n", listOf(50.0, 20.0, 10.0)))
        }
        assertFalse(edit.canUndo)
        x.set(25.0)
        assertEquals(listOf("10", "25", "50"), edit.table("Other").x!!.labels)
        assertTrue(edit.select("Other", 1, part = RomPart.X).changed)
        edit.select("Other", 0, part = RomPart.X).set(22.0)
        failure(RomIssue.AXIS) { x.revert() }
        assertEquals(listOf("22", "25", "50"), edit.table("Grid").x!!.labels)
        assertEquals(both, edit.undo())
        assertEquals(both, edit.undo())
        val y = edit.select("Grid", 1, part = RomPart.Y)
        failure(RomIssue.AXIS) { y.set(40.0) }
        y.set(35.0)
        assertEquals(listOf("Grid"), edit.undo())
        assertFalse(edit.dirty)
    }

    @Test fun ambiguousStorageProtectedSpansAndAxisConflictsAreReadOnly() {
        for (address in listOf("11", "43", "22", "7fb88")) {
            val edit = open(extra("""<table name="Alias" scaling="axis" address="$address"/>""")).workingCopy()
            failure(RomIssue.OVERLAP) { edit.select("Alias", 0).set(3.0) }
            if (address == "43") failure(RomIssue.OVERLAP) { edit.select("Grid", 0).set(3.0) }
            if (address == "22") failure(RomIssue.OVERLAP) { edit.select("Other", 1, part = RomPart.X).set(21.0) }
            assertFalse(edit.canUndo)
            assertFalse(edit.dirty)
        }
        for (attributes in listOf("""scaling="axis" address="21"""", """scaling="cell" address="20"""")) {
            val edit = open(extra("""
                <table name="Third" scaling="cell" address="70">
                  <table name="X" elements="3" $attributes/>
                </table>
            """)).workingCopy()
            val axis = edit.select("Grid", 1, part = RomPart.X)
            assertEquals(listOf("Grid", "Other", "Third"), axis.owners)
            failure(RomIssue.OVERLAP) { axis.set(22.0) }
            assertFalse(edit.dirty)
        }
    }

    @Test fun invalidNumericAxisHasNoSilentUniformFallback() {
        val edit = open(data = signed(original.copyOf().apply { this[0x21] = 10 })).workingCopy()
        failure(RomIssue.AXIS) { edit.select("Grid", 1, part = RomPart.X).set(20.0) }
        failure(RomIssue.AXIS) { edit.select("Grid", 0, 8).interpolate(Interpolation.ACROSS) }
        assertFalse(edit.dirty)
        assertFalse(edit.canUndo)
    }

    @Test fun switchUsesTheExactOriginalVariantAndRejectsAnUnrecognisedState() {
        val edit = open().workingCopy()
        val switch = edit.select("Switch", 0)
        assertEquals(listOf("A", "B"), switch.states)
        failure(RomIssue.STATE) { switch.setState("C") }
        failure(RomIssue.SCHEMA) { switch.set(1.0) }
        assertEquals("B", switch.setState("B"))
        assertArrayEquals(signed(original.copyOf().apply {
            this[0x60] = 0x56
            this[0x61] = 0x78
        }), edit.prepareVersion().bytes())
        assertEquals("A", switch.setState("A"))
        assertFalse(edit.dirty)
        assertEquals(listOf("Switch"), edit.undo())
        assertEquals("B", edit.table("Switch").values.single().single())
        switch.revert()
        assertFalse(edit.dirty)
        val unknown = open(data = signed(original.copyOf().apply { this[0x60] = 0x7f })).workingCopy()
        failure(RomIssue.STATE) { unknown.select("Switch", 0).setState("A") }
        val conflict = open(definition.replace("5678", "1234")).workingCopy()
        failure(RomIssue.STATE) { conflict.select("Switch", 0).setState("B") }
        assertFalse(conflict.dirty)
    }

    @Test fun signedLittleEndianUnsignedBigEndianFloatAndLastByteUseExactWidths() {
        val edit = open(extra("""
            <scaling name="i" storagetype="int16" endian="little" toexpr="x" frexpr="x"/>
            <scaling name="u" storagetype="uint32" endian="big" toexpr="x" frexpr="x"/>
            <scaling name="f" storagetype="float" endian="big" toexpr="x" frexpr="x"/>
            <scaling name="s" storagetype="int8" toexpr="x" frexpr="x"/>
            <table name="I" address="70" scaling="i"/><table name="U" address="72" scaling="u"/>
            <table name="F" address="76" scaling="f"/><table name="S" address="7ffff" scaling="s"/>
        """)).workingCopy()
        val i = edit.select("I", 0)
        val u = edit.select("U", 0)
        val f = edit.select("F", 0)
        val s = edit.select("S", 0)
        failure(RomIssue.VALUE) { i.set(-32768.1) }
        failure(RomIssue.VALUE) { u.set(4294967296.0) }
        failure(RomIssue.VALUE) { u.set(-1.0) }
        failure(RomIssue.VALUE) { f.set(4e38) }
        failure(RomIssue.VALUE) { f.set(1e-50) }
        failure(RomIssue.VALUE) { s.set(128.0) }
        assertFalse(edit.canUndo)
        i.set(-259.0)
        u.set(4294967294.0)
        assertEquals(listOf(0.1f.toDouble()), f.set(0.1))
        s.set(-128.0)
        assertArrayEquals(signed(original.copyOf().apply {
            byteArrayOf(-3, -2, -1, -1, -1, -2, 0x3d, -52, -52, -51).copyInto(this, 0x70)
            this[lastIndex] = -128
        }), edit.prepareVersion().bytes())
        failure(RomIssue.VALUE) { s.step(-1) }
        repeat(4) { edit.undo() }
        assertFalse(edit.dirty)
    }

    @Test fun missingOrWrongInverseAndNonFiniteConversionsLeaveOtherTablesUsable() {
        for (formula in listOf("", """frexpr="x*2"""", """frexpr="x/0"""", """frexpr="x*x"""")) {
            val edit = open(extra("""
                <scaling name="broken" storagetype="uint8" toexpr="x*2" $formula/>
                <table name="Zero" address="80" scaling="broken"/>
            """)).workingCopy()
            assertEquals("0.00", edit.table("Zero").values.single().single())
            failure(RomIssue.FORMULA) { edit.select("Zero", 0).set(4.0) }
            assertFalse(edit.dirty)
            assertFalse(edit.canUndo)
            edit.select("Grid", 0).set(4.0)
            assertTrue(edit.dirty)
        }
    }

    @Test fun cancelledUnverifiedOrStaleExportNeverClosesTheCurrentEditor() {
        val doc = open()
        val edit = doc.workingCopy()
        val cell = edit.select("Grid", 4)
        cell.set(6.0)
        val version = edit.prepareVersion()
        assertFalse(edit.close())
        assertFalse(edit.closeAfterExport(version, null))
        assertFalse(edit.closeAfterExport(version, ExportResult.WRITTEN))
        assertTrue(edit.dirty)
        assertTrue(edit.canUndo)
        cell.set(7.0)
        assertFalse(edit.closeAfterExport(version, ExportResult.VERIFIED))
        val current = edit.prepareVersion()
        assertTrue(edit.closeAfterExport(current, ExportResult.VERIFIED))
        assertTrue(edit.closed)
        assertThrows(IllegalStateException::class.java) { cell.set(8.0) }
        val another = doc.workingCopy()
        another.select("Grid", 0).set(7.0)
        assertFalse(another.closeAfterExport(current, ExportResult.VERIFIED))
        assertTrue(another.close(discardChanges = true))
        assertTrue(doc.workingCopy().close())
        assertEquals("9.0", doc.table("Grid").values[1][1])
    }

    @Test fun rejectedAddressedDescriptionsCannotHideOverlapsButUnplacedTemplatesAreHarmless() {
        val bad = open(extra("""<table name="Bad" address="42" scaling="missing"/>"""))
        assertEquals(RomIssue.SCHEMA, bad.excluded["Bad"])
        assertEquals("9.0", bad.table("Grid").values[1][1])
        failure(RomIssue.SCHEMA) { bad.workingCopy() }
        val outside = open(extra("""<table name="Far" address="80000" scaling="axis"/>"""))
        failure(RomIssue.RANGE) { outside.workingCopy() }
        val template = open(extra("""<table name="Unplaced" scaling="axis"/>"""))
        assertEquals(listOf(2.0), template.workingCopy().select("Grid", 0).set(2.0))
    }

    @Test fun malformedBoundsDoNotRemoveLimitsOrBlockUnrelatedScales() {
        for (maximum in listOf("?", "NaN", "Infinity")) {
            val edit = open(definition.replace("max=\"100\"", "max=\"$maximum\"")).workingCopy()
            assertEquals("9.0", edit.table("Grid").values[1][1])
            failure(RomIssue.SCHEMA) { edit.select("Grid", 4).set(10.0) }
            assertFalse(edit.canUndo)
            assertEquals(listOf(25.0), edit.select("Grid", 1, part = RomPart.X).set(25.0))
        }
        val rounded = open(definition.replace("max=\"100\"", "max=\"9.8\"")).workingCopy()
        failure(RomIssue.VALUE) { rounded.select("Grid", 4).set(9.75) }
        assertFalse(rounded.dirty)
    }

    @Test fun inverseStepsFollowPhysicalDirectionAndImpreciseFloatInversesAreReadOnly() {
        val edit = open(extra("""
            <scaling name="down" storagetype="uint8" toexpr="100-x/2" frexpr="(100-x)*2" inc=".1"/>
            <scaling name="float" storagetype="float" toexpr="x" frexpr="x*1.00001"/>
            <table name="Down" address="80" scaling="down"/>
            <table name="Float" address="84" scaling="float"/>
        """), signed(original.copyOf().apply { ByteBuffer.wrap(this).putFloat(0x84, 1f) })).workingCopy()
        failure(RomIssue.FORMULA) { edit.select("Float", 0).requireEditable() }
        val down = edit.select("Down", 0)
        assertEquals(listOf(99.5), down.step(-1))
        assertEquals(listOf(100.0), down.step(1))
        assertFalse(edit.dirty)
    }

    @Test fun sheetReportsRawValuesSharedAxesAndCurrentSelectionChanges() {
        val editor = open().workingCopy()
        val grid = editor.inspect("Grid")
        assertNull(editor.tableIssue("Grid"))
        val blocked = open(definition.replace("frexpr=\"x*2\"", "")).workingCopy()
        assertEquals(RomIssue.FORMULA, blocked.tableIssue("Grid"))
        assertNull(blocked.tableIssue("Switch"))
        assertTrue(grid.hasSurface)
        val data = grid.fields.getValue(RomPart.CELLS)
        assertEquals(9.0, data.values!![4], 0.0)
        assertEquals(18.0, data.raw!![4], 0.0)
        assertFalse(editor.inspect("Other").hasSurface)
        assertFalse(editor.inspect("Switch").hasSurface)
        assertEquals(listOf("A", "B"), editor.inspect("Switch").fields.getValue(RomPart.CELLS).states)
        editor.select("Other", 1, part = RomPart.X).set(25.0)
        val axis = editor.inspect("Grid").fields.getValue(RomPart.X)
        assertEquals(listOf("Grid", "Other"), axis.owners)
        assertEquals(setOf(1), axis.changed)
        assertEquals(20.0, grid.fields.getValue(RomPart.X).values!![1], 0.0)
        val diff = editor.compare()
        assertEquals(1, diff.byteCount)
        assertEquals(setOf("Grid", "Other"), diff.tables)
        assertEquals(2, diff.differences.size)
        assertTrue(diff.differences.all { it.part == RomPart.X && it.column == 1 && it.before.startsWith("20.0") })
    }

    @Test fun previewAndReopenedComparisonDistinguishChecksumAndUnknownChanges() {
        val doc = open()
        val editor = doc.workingCopy()
        assertEquals(0, doc.compare(open()).byteCount)
        editor.select("Grid", 4).set(10.0)
        val preview = editor.preview(setOf("stock-edit1.bin"))
        assertEquals("stock-edit2.bin", preview.name)
        assertEquals("OK", preview.checksum)
        assertEquals(2, preview.comparison.byteCount)
        assertEquals(1, preview.comparison.checksumBytes)
        assertEquals(1, editor.compare().byteCount)
        val next = open(data = signed(original.copyOf().apply { this[0x44] = 20 }))
        assertEquals(preview.comparison, doc.compare(next))
        val other = open(data = signed(original.copyOf().apply { this[0x81] = 5 }))
        assertEquals(1, doc.compare(other).unknownBytes)
        val mismatch = doc.compare(open(definition.replace("name=\"Grid\"", "name=\"Grid2\""),
            signed(original.copyOf().apply { this[0x44] = 20 })))
        assertFalse(mismatch.compatible)
        assertTrue(mismatch.tables.isEmpty())
        assertEquals(2, mismatch.unknownBytes)
        editor.undo()
        assertFalse(editor.dirty)
    }

    @Test fun readOnlyAndDifferentSizesHaveByteComparisonWithoutGuessingCellNames() {
        val doc = open()
        val small = open(data = original.copyOf(0x28000))
        assertEquals(RomIssue.CHECKSUM, small.inspect("Grid").fields.getValue(RomPart.CELLS).issue)
        val diff = doc.compare(small)
        assertFalse(diff.compatible)
        assertEquals(0x80000 - 0x28000, diff.byteCount)
        assertEquals("—", diff.differences.single().after)
        val damaged = open(data = original.copyOf().apply { this[0x40] = 3 })
        assertNull(damaged.workingCopy().preview(emptySet()).checksum)
    }

    @Test fun verifiedNewFileReopensAndEarlierVersionsStayProtected() {
        val folder = temp.newFolder()
        val lib = RomLibrary(folder)
        val doc = open(library = lib)
        val edit = doc.workingCopy()
        val file = temp.newFile("stock-edit1.bin")
        edit.select("Grid", 0, 2).set(12.0)
        edit.select("Other", 1, part = RomPart.X).set(25.0)
        edit.select("Switch", 0).setState("B")
        val version = edit.prepareVersion()
        val result = lib.exportVersion(version, "new", { file.outputStream() }) { file.inputStream() }
        assertEquals(ExportResult.VERIFIED, result)
        val reopened = open(data = file.readBytes())
        assertEquals(version.hash, reopened.image.hash)
        assertEquals("OK", reopened.checksum)
        for (name in listOf("Grid", "Other", "Switch")) assertEquals(edit.table(name), reopened.table(name))
        assertTrue(edit.closeAfterExport(version, result))
        val next = doc.workingCopy()
        next.select("Grid", 4).set(10.0)
        for (dest in listOf("source", "xml", "new")) failure(RomIssue.SOURCE) {
            RomLibrary(folder).exportVersion(next.prepareVersion(), dest, { error("would overwrite") }) { null }
        }
        assertArrayEquals(version.bytes(), file.readBytes())
        assertArrayEquals(original, File(folder, doc.image.hash).readBytes())
        assertEquals(1, lib.catalog().images.size)
    }

    @Test fun failedWritesShortOrCorruptReadBackAndUnavailableVerificationKeepTheDraft() {
        val lib = RomLibrary(temp.newFolder())
        val edit = open(library = lib).workingCopy()
        val empty = edit.prepareVersion()
        assertEquals(ExportResult.VERIFIED, lib.exportVersion(empty, "empty", { ByteArrayOutputStream() }) {
            original.inputStream()
        })
        edit.select("Grid", 0).set(20.0)
        val version = edit.prepareVersion()
        assertThrows(java.io.IOException::class.java) {
            lib.exportVersion(version, "failed", { throw java.io.IOException() }) { null }
        }
        failure(RomIssue.EXPORT) {
            lib.exportVersion(version, "short", { ByteArrayOutputStream() }) { original.copyOf(40).inputStream() }
        }
        failure(RomIssue.EXPORT) {
            lib.exportVersion(version, "wrong", { ByteArrayOutputStream() }) { original.inputStream() }
        }
        val result = lib.exportVersion(version, "unreadable", { ByteArrayOutputStream() }) { null }
        assertFalse(edit.closeAfterExport(version, result))
        assertTrue(edit.dirty)
        edit.undo()
        assertArrayEquals(original, edit.prepareVersion().bytes())
    }

    @Test fun checksumChangesCannotOverwriteMappedValuesAndBadRequiresExplicitRepair() {
        val conflict = open(extra("""<table name="Conflict" scaling="axis" address="7fb88"/>""")).workingCopy()
        conflict.select("Grid", 4).set(10.0)
        assertNull(conflict.preview(emptySet()).checksum)
        failure(RomIssue.OVERLAP) { conflict.prepareVersion() }
        val bad = open(data = original.copyOf().apply { this[0x40] = 8 }).workingCopy()
        assertNull(bad.preview(emptySet()).checksum)
        assertEquals("OK", bad.preview(emptySet(), repairBadChecksum = true).checksum)
        val invalid = original.copyOf().apply { this[0x40] = 4 }
        failure(RomIssue.CHECKSUM) { verifyRomSum(invalid, "OK") }
    }
}
