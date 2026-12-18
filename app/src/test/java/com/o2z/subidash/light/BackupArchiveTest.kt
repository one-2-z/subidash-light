package com.o2z.subidash.light

import com.o2z.subidash.light.data.Backup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupArchiveTest {
    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { out ->
            entries.forEach { (name, data) ->
                out.putNextEntry(ZipEntry(name))
                out.write(data)
                out.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    @Test fun restoreAcceptsOnlyMembersThatBackupWriteCanProduce() {
        assertTrue(Backup.allowedArchiveEntry("databases/forester.db"))
        assertTrue(Backup.allowedArchiveEntry("shared_prefs/settings.xml"))
        assertTrue(Backup.allowedArchiveEntry("shared_prefs/shortcuts.xml"))
        assertTrue(Backup.allowedArchiveEntry("shared_prefs/custom_gauges.xml"))
        assertTrue(Backup.allowedArchiveEntry("files/plate.png"))
        assertTrue(Backup.allowedArchiveEntry("files/gauges/my-gauge.png"))
        assertTrue(Backup.allowedArchiveEntry("files/defs/my-car.xml"))
    }

    @Test fun restoreRejectsExcludedCredentialsAndUnrelatedPrivateFiles() {
        assertFalse(Backup.allowedArchiveEntry("shared_prefs/yamusic.xml"))
        assertFalse(Backup.allowedArchiveEntry("shared_prefs/device_id.xml"))
        assertFalse(Backup.allowedArchiveEntry("shared_prefs/other.xml"))
        assertFalse(Backup.allowedArchiveEntry("files/logs/private.csv"))
        assertFalse(Backup.allowedArchiveEntry("files/unknown.bin"))
        assertFalse(Backup.allowedArchiveEntry("files/gauges/nested/image.png"))
    }

    @Test fun restoreRejectsTraversalAndPlatformSpecificPathTricks() {
        assertFalse(Backup.allowedArchiveEntry("../shared_prefs/settings.xml"))
        assertFalse(Backup.allowedArchiveEntry("files/../../shared_prefs/settings.xml"))
        assertFalse(Backup.allowedArchiveEntry("files\\plate.png"))
        assertFalse(Backup.allowedArchiveEntry("/databases/forester.db"))
    }

    @Test fun extractionRejectsExcludedPrefsBeforeWritingThem() {
        val root = Files.createTempDirectory("subidash-backup-").toFile()
        try {
            val result = runCatching {
                Backup.extractArchive(ByteArrayInputStream(zip("shared_prefs/yamusic.xml" to byteArrayOf(1, 2, 3))), root)
            }
            assertTrue(result.isFailure)
            assertFalse(File(root, "shared_prefs/yamusic.xml").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun databaseSchemaMustMatchAnUpgradeableAppVersion() {
        fun schema(version: Int): Map<String, Set<String>> = buildMap {
            put("trips", setOf("id", "start", "end", "km", "fuel", "city_km", "city_l", "hwy_km", "hwy_l", "mix_km", "mix_l", "idle_s", "hard_accel", "hard_brake", "max_boost", "max_rpm") + if (version >= 3) setOf("idle_l") else emptySet())
            put("refills", setOf("id", "time", "liters", "price", "full", "computed"))
            put("buckets", setOf("time", "fuel", "km"))
            if (version >= 2) {
                put("battery", setOf("time", "type", "value", "extra") + if (version >= 4) setOf("info") else emptySet())
                put("volts", setOf("time", "v", "running"))
            }
        }
        assertTrue(Backup.schemaCompatible(1, schema(1))) // pre-battery/pre-voltage schema
        assertTrue(Backup.schemaCompatible(2, schema(2))) // battery/volts, before battery.info and trips.idle_l
        assertTrue(Backup.schemaCompatible(3, schema(3))) // trips.idle_l, still before battery.info
        assertTrue(Backup.schemaCompatible(4, schema(4)))
        assertTrue(Backup.schemaCompatible(5, schema(5)))
        assertFalse(Backup.schemaCompatible(1, schema(1) + ("battery" to setOf("time", "type", "value", "extra"))))
        assertFalse(Backup.schemaCompatible(1, schema(1) + mapOf(
            "battery" to setOf("time", "type", "value", "extra"), "volts" to setOf("time", "v", "running"),
        )))
        assertFalse(Backup.schemaCompatible(2, schema(2) - "volts"))
        assertFalse(Backup.schemaCompatible(4, schema(4) + ("battery" to setOf("time", "type", "value", "extra"))))
        assertFalse(Backup.schemaCompatible(6, schema(5)))
    }

    @Test fun rollbackTreatsFailedDeletionOfANewTargetAsIncomplete() {
        val target = Files.createTempFile("subidash-rollback-", ".tmp").toFile()
        try {
            val result = runCatching { Backup.deleteNewTarget(target) { false } }
            assertTrue(result.isFailure)
            assertTrue(target.exists())
        } finally {
            target.delete()
        }
    }

    @Test fun extractionEnforcesPerEntryAndAggregateExpansionLimits() {
        val root = Files.createTempDirectory("subidash-backup-").toFile()
        try {
            val tooLargeEntry = zip("databases/forester.db" to ByteArray(3) { 1 })
            val entryFailure = runCatching {
                Backup.extractArchive(ByteArrayInputStream(tooLargeEntry), root, maxEntryBytes = 2, maxTotalBytes = 10)
            }
            assertTrue(entryFailure.isFailure)

            root.deleteRecursively(); root.mkdirs()
            val tooLargeTotal = zip(
                "databases/forester.db" to ByteArray(3) { 1 },
                "files/plate.png" to ByteArray(3) { 2 },
            )
            val totalFailure = runCatching {
                Backup.extractArchive(ByteArrayInputStream(tooLargeTotal), root, maxEntryBytes = 4, maxTotalBytes = 5)
            }
            assertTrue(totalFailure.isFailure)

            root.deleteRecursively(); root.mkdirs()
            val tooManyEntries = zip(
                "databases/forester.db" to byteArrayOf(1),
                "files/plate.png" to byteArrayOf(2),
            )
            val countFailure = runCatching {
                Backup.extractArchive(ByteArrayInputStream(tooManyEntries), root, maxEntries = 1)
            }
            assertTrue(countFailure.isFailure)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun extractionKeepsTheExactAllowedPayload() {
        val root = Files.createTempDirectory("subidash-backup-").toFile()
        try {
            val db = byteArrayOf(1, 2, 3)
            val plate = byteArrayOf(4, 5)
            val size = Backup.extractArchive(ByteArrayInputStream(zip(
                "databases/forester.db" to db,
                "files/plate.png" to plate,
            )), root)
            assertEquals(5L, size)
            assertTrue(File(root, "databases/forester.db").readBytes().contentEquals(db))
            assertTrue(File(root, "files/plate.png").readBytes().contentEquals(plate))
        } finally {
            root.deleteRecursively()
        }
    }
}
