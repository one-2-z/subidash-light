package com.o2z.subidash.light

import com.o2z.subidash.light.data.EcuDefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class EcuDefsBaseExportTest {
    @Test fun currentLegacyExportIsCopiedToTheNewNameWithoutReplacingDriverBytes() {
        val root = Files.createTempDirectory("subidash-base-export-").toFile()
        try {
            val oldBytes = "driver reference copy".toByteArray()
            File(root, "carpulse_base.xml").writeBytes(oldBytes)
            File(root, ".base_stamp").writeText("same-version")

            val result = EcuDefs.writeBaseExport(root, "same-version", "new export")

            assertEquals("subidash-light_base.xml", result.name)
            assertTrue(result.readBytes().contentEquals(oldBytes))
            assertTrue(File(root, "carpulse_base.xml").readBytes().contentEquals(oldBytes))
            assertEquals("same-version", File(root, ".base_stamp").readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun changedBaseWritesBothNamesAndKeepsTheLegacyCopyAvailable() {
        val root = Files.createTempDirectory("subidash-base-export-").toFile()
        try {
            File(root, "carpulse_base.xml").writeText("old export")
            File(root, ".base_stamp").writeText("old-version")

            val result = EcuDefs.writeBaseExport(root, "new-version", "current export")

            assertEquals("current export", result.readText())
            assertEquals(result.readText(), File(root, "carpulse_base.xml").readText())
            assertEquals("new-version", File(root, ".base_stamp").readText())
        } finally {
            root.deleteRecursively()
        }
    }
}
