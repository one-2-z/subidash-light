package com.o2z.subidash.light

import com.o2z.subidash.light.data.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The release check of SubiDash Light: the file it takes, the versions it compares, the checksum it insists on. */
class UpdaterTest {
    @Test fun picksFirstSupportedAbiThenUniversal() {
        val apks = listOf("notes.pdf", "subidash-light-0.50-armeabi-v7a.apk", "subidash-light-0.50.apk", "subidash-light-0.50-arm64-v8a.apk")
        assertEquals("subidash-light-0.50-arm64-v8a.apk", Updater.pickApk(apks, "v0.50", listOf("arm64-v8a", "armeabi-v7a")))
        assertEquals("subidash-light-0.50-armeabi-v7a.apk", Updater.pickApk(apks, "0.50", listOf("x86", "armeabi-v7a")))
        assertEquals("subidash-light-0.50.apk", Updater.pickApk(apks, "0.50", listOf("x86", "x86_64")))
    }

    @Test fun skipsReleaseWithoutCompatibleOrUniversalApk() {
        assertNull(Updater.pickApk(listOf("subidash-light-test.apk", "subidash-light-0.50-arm64-v8a.apk"), "v0.50", listOf("x86")))
    }

    @Test fun neverAnotherAppsFile() {
        assertNull(Updater.pickApk(listOf("carpulse-1.0.apk", "other.apk", "notes.txt"), "v0.50", listOf("arm64-v8a")))
        assertNull(Updater.pickApk(emptyList(), "v0.50", listOf("arm64-v8a")))
    }

    @Test fun fileNames() {
        assertEquals("subidash-light-v0.50.apk", Updater.apkName("v0.50"))
        assertEquals("subidash-light-v0.50.apk.part", Updater.partName("v0.50"))
        assertTrue(Updater.partName("v0.50") != Updater.apkName("v0.50"))
        assertEquals("subidash-light-v0.5_.._x.apk", Updater.apkName("v0.5/../x"))
    }

    @Test fun versionsAreNumbersNotText() {
        assertTrue(Updater.isNewer("v0.49", "0.48"))
        assertTrue(Updater.isNewer("0.100", "0.99"))
        assertTrue(Updater.isNewer("v1.0", "0.99"))
        assertFalse(Updater.isNewer("v0.48", "0.48"))
        assertFalse(Updater.isNewer("v0.47", "0.48"))
    }

    @Test fun checksumFromTheReleaseNotes() {
        val hex = "ab".repeat(32)
        assertEquals(hex, Updater.shaFromNotes("Что нового\nsha256: $hex\n"))
        assertEquals(hex, Updater.shaFromNotes("SHA-256 = ${hex.uppercase()}"))
        assertEquals("", Updater.shaFromNotes("sha256: коротко"))
        assertEquals("", Updater.shaFromNotes(null))
        // GitHub's own digest of the asset has a prefix
        assertEquals(hex, Updater.shaOf("sha256:$hex"))
        assertEquals("", Updater.shaOf("sha1:abc"))
    }

    @Test fun aFileWithAnotherChecksumIsRefused() {
        val ok = "cd".repeat(32)
        assertNull(Updater.checkApk(1000, 1000, 1000, ok, ok))
        assertTrue(Updater.checkApk(1000, 1000, 1000, "ef".repeat(32), ok) != null)
        assertTrue(Updater.checkApk(900, 1000, 1000, ok, ok) != null)
        assertTrue(Updater.checkApk(0, -1, 0, "", "") != null)
    }

    @Test fun nothingIsDownloadedWithoutAChecksum() {
        val src = java.io.File("src/main/java/com/o2z/subidash/light/data/Updater.kt").readText()
        // the check comes first in download(): before the cache folder, the space check and the network
        val d = src.indexOf("fun download(ctx: Context")
        assertTrue(d > 0)
        val guard = src.indexOf("r.sha256.isEmpty()", d)
        assertTrue("the checksum guard is in download()", guard > d)
        assertTrue(guard < src.indexOf("val dir = File(ctx.cacheDir", d))
    }

    @Test fun onlyOurOwnRepositoryAndHttps() {
        val src = java.io.File("src/main/java/com/o2z/subidash/light/data/Updater.kt").readText()
        assertTrue(src.contains("\"one-2-z/subidash-light\""))
        assertFalse(src.contains("surtaeff"))
        assertTrue(src.contains("https://api.github.com/repos/\$REPO/releases"))
    }

    @Test fun freeSpaceAndInstallerWords() {
        assertNull(Updater.spaceProblem(10L * 1024 * 1024 * 1024, 12L * 1024 * 1024))
        assertTrue(Updater.spaceProblem(1024, 12L * 1024 * 1024) != null)
        assertEquals("Обновление установлено", Updater.installText(0, null))
        assertTrue(Updater.installText(5, null).contains("подпись"))
    }
}
