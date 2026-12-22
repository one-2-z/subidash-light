package com.o2z.subidash.light.flash

import android.content.Context
import com.o2z.subidash.light.ssm.SsmTrace
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * The .bin images are not in the APK: fetched from the repository on first use and kept. The APK carries
 * firmware.txt (made by the build, see build.gradle.kts): the commit, then "sha256 path" per image. Only a file
 * with that exact SHA-256 is ever handed out, so what goes onto a board is what the build saw.
 */
object Firmware {
    private const val RAW = "https://raw.githubusercontent.com/one-2-z/subidash-light"

    class Entry(val url: String, val sha256: String)

    fun entry(manifest: String, path: String): Entry? {
        val lines = manifest.lines()
        val sha = lines.drop(1).firstOrNull { it.substringAfter(' ') == path }?.substringBefore(' ') ?: return null
        return Entry("$RAW/${lines[0].trim()}/hardware/$path", sha)
    }

    fun sha256(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    /** Blocking (disk and network): never on the main thread. */
    @Synchronized
    fun bytes(ctx: Context, path: String): ByteArray {
        val e = entry(ctx.assets.open("firmware.txt").bufferedReader().use { it.readText() }, path)
            ?: throw IllegalStateException("Нет такой прошивки: $path")
        val dir = File(ctx.noBackupFilesDir, "firmware").apply { mkdirs() }
        val f = File(dir, e.sha256)
        if (f.isFile) f.readBytes().let { if (sha256(it) == e.sha256) return it }
        val b = try {
            val c = URL(e.url).openConnection() as HttpURLConnection
            c.connectTimeout = 10_000; c.readTimeout = 20_000
            try {
                if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
                c.inputStream.use { it.readBytes() }
            } finally {
                c.disconnect()
            }
        } catch (x: IOException) {
            SsmTrace.log("firmware: $path: $x")
            throw IllegalStateException("Не удалось скачать прошивку: проверьте интернет")
        }
        if (sha256(b) != e.sha256) throw IllegalStateException("Контрольная сумма прошивки не сошлась")
        val part = File(dir, e.sha256 + ".part")
        part.writeBytes(b)
        part.renameTo(f)
        return b
    }
}
