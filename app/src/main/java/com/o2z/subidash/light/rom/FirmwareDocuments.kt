package com.o2z.subidash.light.rom

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException

/** SAF boundary. No retained URI grants, shared storage permissions, logs or service dependencies. */
internal class FirmwareDocuments(private val context: Context) {
    val library by lazy { RomLibrary(File(context.noBackupFilesDir, "ecu-rom")) }
    private val resolver get() = context.contentResolver

    private fun key(uri: Uri): String {
        require(uri.scheme == "content")
        return if (DocumentsContract.isDocumentUri(context, uri)) {
            uri.authority + "/" + DocumentsContract.getDocumentId(uri)
        } else uri.buildUpon().clearQuery().fragment(null).build().toString()
    }

    private fun name(uri: Uri, fallback: String): String = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: fallback

    fun importBin(uri: Uri): RomImage {
        val source = key(uri)
        return resolver.openInputStream(uri)?.use { library.importBin(name(uri, "ROM.bin"), source, it) }
            ?: throw IOException()
    }

    fun verifyCopy(hash: String, uri: Uri): CopyCheck {
        key(uri)
        return resolver.openInputStream(uri)?.use { library.verifyCopy(hash, it) } ?: throw IOException()
    }

    fun importDefinitions(uri: Uri): ImportResult {
        val source = key(uri)
        return resolver.openInputStream(uri)?.use { library.importDefinitions(name(uri, "ECUFlash.xml"), source, it) }
            ?: throw IOException()
    }

    fun export(hash: String, uri: Uri) = library.exportOriginal(hash, key(uri),
        create = { resolver.openOutputStream(uri, "wt") ?: throw IOException() },
        readBack = {
            try {
                resolver.openInputStream(uri)
            } catch (_: SecurityException) {
                null // A write-only provider cannot confirm the copy.
            }
        },
    )

    fun exportVersion(version: RomVersion, uri: Uri) = library.exportVersion(version, key(uri),
        create = { resolver.openOutputStream(uri, "wt") ?: throw IOException() },
        readBack = {
            try {
                resolver.openInputStream(uri)
            } catch (_: SecurityException) {
                null
            }
        })
}
