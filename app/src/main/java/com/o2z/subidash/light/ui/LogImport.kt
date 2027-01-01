package com.o2z.subidash.light.ui

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal fun ContentResolver.csvDisplayName(uri: Uri): String? =
    query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null }

/**
 * Called on IO. A viewer needs the original name for export and the file for every page.
 * Give each request its own directory so a cancelled provider cannot remove a newer copy.
 */
internal suspend fun <T> readImportedCsv(
    cacheDir: File, open: () -> InputStream, name: String? = null, read: suspend (File) -> T,
): T {
    val context = currentCoroutineContext()
    context.ensureActive()
    val safeName = name?.replace('/', '_')?.replace('\\', '_')
        ?.takeUnless { it.isBlank() || it == "." || it == ".." } ?: "import.csv"
    val dir = Files.createTempDirectory(cacheDir.toPath(), "csv-").toFile()
    try {
        val file = File(dir, safeName)
        open().use { input ->
            file.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    context.ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    context.ensureActive()
                    output.write(buffer, 0, n)
                }
            }
        }
        context.ensureActive()
        return read(file)
    } finally {
        dir.deleteRecursively()
    }
}
