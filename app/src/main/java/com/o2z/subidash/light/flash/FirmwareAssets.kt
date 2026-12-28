package com.o2z.subidash.light.flash

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Runtime access to shipped small assets and large ESP firmware. BIN files are deliberately not packaged in the APK:
 * they are fetched from an immutable repository commit, checked against manifests embedded in the APK, and cached.
 */
object FirmwareAssets {
    // This commit contains the firmware whose hashes are in the bundled manifests. Never point this at a moving branch.
    private const val FIRMWARE_COMMIT = "75d404e11c6700f6912c3a3d08d9540c9f805e58"
    private const val RAW_BASE = "https://raw.githubusercontent.com/one-2-z/subidash-light/$FIRMWARE_COMMIT/hardware/"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 45_000
    private val lock = Any()

    data class Metadata(val bytes: Long, val sha256: String)

    class DownloadException(val userMessage: String, cause: Throwable? = null) : Exception(userMessage, cause)

    /** Opens a normal bundled asset, or downloads/verifies a BIN before opening its cached copy. */
    fun open(context: Context, path: String, progress: ((Float) -> Unit)? = null): InputStream {
        require(path.startsWith("sensorbox/bin/") || path.startsWith("usbscreen/bin/")) {
            "Only firmware BIN assets are fetched remotely"
        }
        return FileInputStream(ensureDownloaded(context.applicationContext, path, progress))
    }

    fun bytes(context: Context, path: String, progress: ((Float) -> Unit)? = null): ByteArray =
        open(context, path, progress).use { it.readBytes() }

    /** Metadata comes from the small manifests embedded in this signed APK, not from the download server. */
    fun metadata(context: Context, path: String): Metadata {
        fun read(name: String) = context.assets.open(name).bufferedReader().use { it.readText() }
        return metadata(path, read("sensorbox/bin/manifest.json"), read("usbscreen/bin/manifest.json"), read("usbscreen/bin/manifest-big.json"))
    }

    internal fun metadata(path: String, sensorManifest: String, screenManifest: String, bigManifest: String): Metadata {
        val file = path.substringAfterLast('/')
        val key = when {
            path.startsWith("sensorbox/bin/") -> file.removePrefix("sensorbox-").removeSuffix(".bin")
            path.startsWith("usbscreen/bin/") -> file.removePrefix("usbscreen-").removeSuffix(".bin")
            else -> throw IllegalArgumentException("Unknown firmware path: $path")
        }
        val manifest = when {
            path.startsWith("sensorbox/bin/") -> "sensorbox/bin/manifest.json"
            path.startsWith("usbscreen/bin/") && (key.startsWith("ws_s3_") || key.startsWith("ws_p4_")) ->
                "usbscreen/bin/manifest-big.json"
            path.startsWith("usbscreen/bin/") -> "usbscreen/bin/manifest.json"
            else -> error("Unknown firmware path: $path")
        }
        val json = when (manifest) {
            "sensorbox/bin/manifest.json" -> sensorManifest
            "usbscreen/bin/manifest.json" -> screenManifest
            else -> bigManifest
        }
        val entry = JSONObject(json)
            .getJSONObject("files").getJSONObject(key)
        return Metadata(entry.getLong("bytes"), entry.getString("sha256").lowercase())
    }

    internal fun isValid(bytes: ByteArray, expected: Metadata): Boolean =
        bytes.size.toLong() == expected.bytes && sha256(bytes) == expected.sha256

    private fun ensureDownloaded(context: Context, path: String, progress: ((Float) -> Unit)?): File = synchronized(lock) {
        val expected = try {
            metadata(context, path)
        } catch (e: Exception) {
            throw DownloadException("Не удалось прочитать встроенный каталог прошивок. Обновите приложение.", e)
        }
        val root = File(context.filesDir, "firmware-cache")
        val target = File(root, path)
        if (target.isFile && target.length() == expected.bytes && sha256(target) == expected.sha256) {
            progress?.invoke(1f)
            return@synchronized target
        }
        if (target.exists()) target.delete()
        val parent = target.parentFile ?: throw IllegalStateException("Некорректный путь к кэшу прошивок")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IllegalStateException("Не удалось создать каталог кэша прошивок")
        }

        val temp = File(parent, target.name + ".part")
        temp.delete()
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(RAW_BASE + path).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("User-Agent", "SubiDash-Light/$FIRMWARE_COMMIT")
            }
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IllegalStateException("Сервер прошивок ответил HTTP $code")
            val declared = connection.contentLengthLong
            if (declared >= 0 && declared != expected.bytes) {
                throw IllegalStateException("Размер прошивки на сервере не совпадает с каталогом (${declared} байт вместо ${expected.bytes})")
            }
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            connection.inputStream.use { input -> FileOutputStream(temp).use { output ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > expected.bytes) throw IllegalStateException("Прошивка больше ожидаемого размера")
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                    progress?.invoke((total.toFloat() / expected.bytes).coerceIn(0f, 1f))
                }
                output.fd.sync()
            } }
            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            if (total != expected.bytes) throw IllegalStateException("Загрузка неполная: $total байт из ${expected.bytes}")
            if (actualHash != expected.sha256) throw SecurityException("SHA-256 прошивки не совпадает с подписанным каталогом")
            if (!temp.renameTo(target)) throw IllegalStateException("Не удалось сохранить проверенную прошивку в кэш")
            progress?.invoke(1f)
            target
        } catch (e: Exception) {
            temp.delete()
            if (e is DownloadException) throw e
            throw DownloadException("Не удалось загрузить прошивку. Проверьте подключение к интернету и попробуйте ещё раз.", e)
        } finally {
            connection?.disconnect()
        }
    }

    private fun sha256(file: File): String = sha256(FileInputStream(file).use { it.readBytes() })

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }
}
