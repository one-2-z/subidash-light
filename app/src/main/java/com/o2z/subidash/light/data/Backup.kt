package com.o2z.subidash.light.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.system.Os
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Backup of everything the user built up: the database (trips, refills, charts, battery), all settings
 * (calibration, layouts, own gauge designs…) and the user's pictures. A zip with the app's own folder layout:
 * databases/, shared_prefs/, files/. Daily copies go to Download/SubiDash Light, which outlives the app,
 * so data survives a reinstall (e.g. a release signed with another key).
 */
object Backup {
    private const val DB = "forester.db"
    // until the rename to CarPulse (0.9-beta21) the copies went to Download/SubaruDashboard as subaru-dashboard-*.zip:
    // those stay where they are and still restore (the check is the database inside, not the name)
    private const val FOLDER = "SubiDash Light"
/** The name of a copy: new ones carry this prefix; the copies of CarPulse («carpulse-») in the old folder are left as they are. */
private const val PREFIX = "subidash-light-"
private const val OLD_PREFIX = "carpulse-"
    private const val KEEP = 7
    /** Prefs files worth keeping; "gauge_images" only holds a pending gallery request. */
    private val PREFS = listOf("settings", "shortcuts", "custom_gauges")
    /** Files under files/ (pictures); logs and caches are left out. */
    private val FILES = listOf("gauges", "plate.png", "defs")

    private const val MAX_ENTRIES = 4096
    private const val MAX_ENTRY_BYTES = 128L * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 512L * 1024 * 1024
    private val REQUIRED_TABLES = setOf("trips", "refills", "buckets", "battery", "volts")
    private val REQUIRED_COLUMNS = mapOf(
        "trips" to setOf("id", "start", "end", "km", "fuel", "city_km", "city_l", "hwy_km", "hwy_l", "mix_km", "mix_l", "idle_s", "hard_accel", "hard_brake", "max_boost", "max_rpm"),
        "refills" to setOf("id", "time", "liters", "price", "full", "computed"),
        "buckets" to setOf("time", "fuel", "km"),
    )

    private fun dataDir(ctx: Context) = File(ctx.applicationInfo.dataDir)

    fun write(ctx: Context, out: OutputStream) {
        val snapshot = File(ctx.cacheDir, "backup-db-${System.nanoTime()}.snapshot")
        try {
            // Checkpoint and copy while no Db method can write; compression then runs without stalling live polling.
            Repo.db.exclusive {
                val checkpointed = Repo.db.writableDatabase.rawQuery("PRAGMA wal_checkpoint(FULL)", null).use {
                    it.moveToFirst() && it.getInt(0) == 0
                }
                if (!checkpointed) error("Не удалось сохранить базу перед созданием резервной копии")
                ctx.getDatabasePath(DB).copyTo(snapshot, overwrite = true)
                FileOutputStream(snapshot, true).use { it.fd.sync() }
            }
            ZipOutputStream(out.buffered()).use { zip ->
                var entryCount = 0
                var totalBytes = 0L
                fun put(f: File, name: String) {
                    if (!f.isFile) return
                    if (!allowedArchiveEntry(name)) error("Недопустимое имя файла в резервной копии: ${f.name}")
                    if (++entryCount > MAX_ENTRIES) error("В резервной копии слишком много файлов")
                    zip.putNextEntry(ZipEntry(name))
                    f.inputStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var entryBytes = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            entryBytes += n
                            totalBytes += n
                            if (entryBytes > MAX_ENTRY_BYTES || totalBytes > MAX_TOTAL_BYTES) {
                                error("Резервная копия превышает допустимый размер")
                            }
                            zip.write(buffer, 0, n)
                        }
                    }
                    zip.closeEntry()
                }
                put(snapshot, "databases/$DB")
                PREFS.forEach { put(File(dataDir(ctx), "shared_prefs/$it.xml"), "shared_prefs/$it.xml") }
                FILES.forEach { name ->
                    val f = File(ctx.filesDir, name)
                    if (f.isDirectory) f.listFiles()?.forEach { put(it, "files/$name/${it.name}") } else put(f, "files/$name")
                }
            }
        } finally {
            snapshot.delete()
        }
    }

    /**
     * Replaces the current data with the backup in [input] and restarts the app (the open database and the
     * settings cached in memory would otherwise keep the old data). Returns an error text if the file is not
     * a backup of this app; then nothing is changed.
     */
    suspend fun restore(ctx: Context, input: InputStream): String? = withContext(NonCancellable + Dispatchers.IO) {
        val tmp = File(ctx.cacheDir, "restore").apply { deleteRecursively(); mkdirs() }
        var restoreAdmission: com.o2z.subidash.light.service.ServiceRestoreAdmission.Lease? = null
        try {
            extractArchive(input, tmp)
            val sourceDb = File(tmp, "databases/$DB")
            if (!isValidDatabase(sourceDb)) return@withContext "Это не резервная копия SubiDash Light или база данных повреждена"
            val restart = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                ?: return@withContext "Не удалось перезапустить SubiDash Light"

            // Build the exact replacement set before touching the live data. Unknown prefs/files were rejected on extract.
            val replacements = restoreFiles(tmp, ctx)
            val db = ctx.getDatabasePath(DB)
            val applied = ArrayList<AppliedFile>()
            // Close admission before stopping the current service: a concurrent Android restart must not install
            // new database writers between stopForRestore() and the atomic replacement/rollback.
            restoreAdmission = com.o2z.subidash.light.service.ServiceRestoreAdmission.acquireForRestore()
            // stopService() is asynchronous with respect to the IO dispatcher: quiesce and join every service writer first.
            val serviceWasRunning = com.o2z.subidash.light.service.EcuService.stopForRestore(ctx)
            var restoreFailure: Throwable? = null
            var rollbackComplete = true
            Repo.db.exclusive {
                try {
                    val checkpointed = Repo.db.writableDatabase.rawQuery("PRAGMA wal_checkpoint(FULL)", null).use {
                        it.moveToFirst() && it.getInt(0) == 0
                    }
                    if (!checkpointed) error("Не удалось сохранить текущую базу перед восстановлением")
                    Repo.db.close()

                    listOf(File(db.path + "-wal"), File(db.path + "-shm"), File(db.path + "-journal")).forEach {
                        if (it.exists() && !it.delete()) error("Не удалось подготовить базу к восстановлению")
                    }
                    replaceAtomically(sourceDb, db, applied)
                    replacements.forEach { (source, target) -> replaceAtomically(source, target, applied) }
                } catch (t: Throwable) {
                    // Keep the Db monitor until rollback finishes: queued readers must not reopen a half-replaced file.
                    applied.asReversed().forEach { item ->
                        runCatching {
                            if (item.backup == null) deleteNewTarget(item.target)
                            else {
                                try {
                                    Os.rename(item.backup.absolutePath, item.target.absolutePath)
                                } catch (_: Throwable) {
                                    item.backup.copyTo(item.target, overwrite = true)
                                    item.backup.delete()
                                }
                            }
                        }.onFailure { rollbackComplete = false; t.addSuppressed(it) }
                    }
                    restoreFailure = t
                }
            }
            restoreFailure?.let { t ->
                if (serviceWasRunning && rollbackComplete) {
                    runCatching { com.o2z.subidash.light.service.EcuService.restartAfterRestoreFailure(ctx) }
                        .onFailure { t.addSuppressed(it) }
                }
                throw t
            }
            applied.forEach { it.backup?.delete() }
            tmp.deleteRecursively()
            withContext(Dispatchers.Main) {
                ctx.applicationContext.startActivity(restart)
                Runtime.getRuntime().exit(0)
            }
            null
        } finally {
            restoreAdmission?.close()
            tmp.deleteRecursively()
        }
    }

    /** Only members emitted by [write] are accepted; this also keeps auth/device prefs and unrelated private files out. */
    internal fun allowedArchiveEntry(rawName: String): Boolean {
        if (rawName.isBlank() || rawName.startsWith('/') || '\\' in rawName || '\u0000' in rawName) return false
        val directory = rawName.endsWith('/')
        val name = if (directory) rawName.dropLast(1) else rawName
        val parts = name.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) return false
        if (directory) return name in setOf("databases", "shared_prefs", "files", "files/gauges", "files/defs")
        if (name == "databases/$DB" || name == "files/plate.png") return true
        if (name.startsWith("shared_prefs/")) return name.removePrefix("shared_prefs/") in PREFS.map { "$it.xml" }
        val prefix = when {
            name.startsWith("files/gauges/") -> "files/gauges/"
            name.startsWith("files/defs/") -> "files/defs/"
            else -> return false
        }
        val leaf = name.removePrefix(prefix)
        return leaf.isNotBlank() && '/' !in leaf && '\\' !in leaf && leaf !in setOf(".", "..")
    }

    /** Extract with hard entry and expansion limits; no untrusted archive path reaches the live app directories. */
    internal fun extractArchive(
        input: InputStream,
        tmp: File,
        maxEntries: Int = MAX_ENTRIES,
        maxEntryBytes: Long = MAX_ENTRY_BYTES,
        maxTotalBytes: Long = MAX_TOTAL_BYTES,
    ): Long {
        val root = tmp.canonicalFile
        val seen = HashSet<String>()
        var entries = 0
        var total = 0L
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (++entries > maxEntries) throw IOException("Резервная копия содержит слишком много файлов")
                if (!allowedArchiveEntry(entry.name)) throw IOException("В резервной копии есть недопустимый файл: ${entry.name}")
                if (!seen.add(entry.name)) throw IOException("В резервной копии повторяется файл: ${entry.name}")
                if (entry.size > maxEntryBytes || (entry.size > 0 && entry.size > maxTotalBytes - total)) {
                    throw IOException("Резервная копия превышает допустимый размер")
                }
                val target = File(root, entry.name).canonicalFile
                if (!target.path.startsWith(root.path + File.separator)) throw IOException("Недопустимый путь в резервной копии")
                if (entry.isDirectory) {
                    target.mkdirs()
                    zip.closeEntry()
                    continue
                }
                target.parentFile?.mkdirs()
                var entryBytes = 0L
                target.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = zip.read(buffer)
                        if (n < 0) break
                        entryBytes += n
                        total += n
                        if (entryBytes > maxEntryBytes || total > maxTotalBytes) {
                            throw IOException("Резервная копия превышает допустимый размер")
                        }
                        out.write(buffer, 0, n)
                    }
                }
                zip.closeEntry()
            }
        }
        return total
    }

    internal fun schemaCompatible(version: Int, columns: Map<String, Set<String>>): Boolean {
        if (version !in 1..5) return false
        val required = REQUIRED_COLUMNS.toMutableMap()
        if (version >= 3) required["trips"] = required.getValue("trips") + "idle_l"
        if (version >= 2) {
            required["volts"] = setOf("time", "v", "running")
            required["battery"] = setOf("time", "type", "value", "extra") + if (version >= 4) setOf("info") else emptySet()
        } else {
            // Version 1 predates both tables. If either is present, require the complete post-v2 shape because the
            // v1→v2 migration uses CREATE TABLE IF NOT EXISTS and cannot repair a partial pre-existing table.
            val hasBattery = columns["battery"]?.isNotEmpty() == true
            val hasVolts = columns["volts"]?.isNotEmpty() == true
            if (hasBattery || hasVolts) {
                required["volts"] = setOf("time", "v", "running")
                required["battery"] = setOf("time", "type", "value", "extra", "info")
            }
        }
        return required.all { (table, names) -> columns[table]?.containsAll(names) == true }
    }

    private fun isValidDatabase(file: File): Boolean = runCatching {
        if (!file.isFile || file.length() < 100) return@runCatching false
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val integrityOk = db.rawQuery("PRAGMA quick_check", null).use { cursor ->
                cursor.moveToFirst() && cursor.getString(0) == "ok" && !cursor.moveToNext()
            }
            val columns = REQUIRED_TABLES.associateWith { table ->
                db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
                    buildSet { while (cursor.moveToNext()) add(cursor.getString(1)) }
                }
            }
            integrityOk && schemaCompatible(db.version, columns)
        }
    }.getOrDefault(false)

    private fun restoreFiles(tmp: File, ctx: Context): List<Pair<File, File>> {
        val result = ArrayList<Pair<File, File>>()
        val prefs = File(tmp, "shared_prefs")
        PREFS.forEach { name -> File(prefs, "$name.xml").takeIf { it.isFile }?.let { result += it to File(dataDir(ctx), "shared_prefs/${it.name}") } }
        val files = File(tmp, "files")
        File(files, "plate.png").takeIf { it.isFile }?.let { result += it to File(ctx.filesDir, it.name) }
        listOf("gauges", "defs").forEach { folder ->
            File(files, folder).listFiles()?.filter { it.isFile }?.forEach { result += it to File(File(ctx.filesDir, folder), it.name) }
        }
        return result
    }

    private data class AppliedFile(val target: File, val backup: File?)

    internal fun deleteNewTarget(target: File, delete: (File) -> Boolean = { it.delete() }) {
        if (target.exists() && !delete(target)) error("Не удалось удалить новый файл при откате восстановления")
    }

    /** Stage beside the target, then rename; keep the old file until the whole restore transaction succeeds. */
    private fun replaceAtomically(source: File, target: File, applied: MutableList<AppliedFile>) {
        val parent = target.parentFile ?: error("Не удалось определить папку для восстановления")
        if (!parent.exists() && !parent.mkdirs()) error("Не удалось создать папку для восстановления")
        val token = ".restore-${System.nanoTime()}"
        val staged = File(parent, target.name + token)
        val backup = File(parent, target.name + token + ".old")
        try {
            source.copyTo(staged, overwrite = true)
            FileOutputStream(staged, true).use { it.fd.sync() }
        } catch (t: Throwable) {
            staged.delete()
            throw t
        }
        val hadOriginal = target.exists()
        if (hadOriginal) {
            try {
                // A hard link is constant-time and preserves the old inode for rollback; copy only if unsupported.
                runCatching { Os.link(target.absolutePath, backup.absolutePath) }.getOrElse {
                    target.copyTo(backup, overwrite = true)
                    FileOutputStream(backup, true).use { it.fd.sync() }
                }
            } catch (t: Throwable) {
                staged.delete()
                backup.delete()
                throw t
            }
        }
        try {
            // POSIX rename replaces the target atomically on the same filesystem; the live path is never absent.
            Os.rename(staged.absolutePath, target.absolutePath)
        } catch (t: Throwable) {
            staged.delete()
            backup.delete()
            throw IllegalStateException("Не удалось атомарно заменить файл при восстановлении", t)
        }
        applied += AppliedFile(target, backup.takeIf { hadOriginal })
    }

    fun suggestedName() = PREFIX + SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date()) + ".zip"

    /** Daily copy into Download/SubiDash Light (kept: the last [KEEP]); called from the hourly housekeeping. */
    fun autoBackupIfDue(ctx: Context) {
        val s = Repo.settings
        if (!s.autoBackup) return
        val now = System.currentTimeMillis()
        if (now - s.lastAutoBackupMs < 23 * 3600_000L) return
        if (!Repo.db.hasBackupData()) return // no trips, refills, battery, voltage or chart history yet
        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= 29) writeToDownloads(ctx) else writeToLegacyDownloads(ctx)
        }.getOrDefault(false)
        if (ok) s.lastAutoBackupMs = now
    }

    @androidx.annotation.RequiresApi(29)
    private fun writeToDownloads(ctx: Context): Boolean {
        val cr = ctx.contentResolver
        val coll = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val uri = cr.insert(coll, ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, suggestedName())
            put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER")
        }) ?: return false
        val stream = cr.openOutputStream(uri)
        if (stream == null) {
            cr.delete(uri, null, null)
            return false
        }
        try {
            stream.use { write(ctx, it) }
        } catch (t: Throwable) {
            runCatching { cr.delete(uri, null, null) }
            throw t
        }
        // older copies made by this install; the user's other files in the folder are not visible to the app anyway
        cr.query(
            coll, arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME),
            "${MediaStore.Downloads.RELATIVE_PATH} LIKE ? AND (${MediaStore.Downloads.DISPLAY_NAME} LIKE 'subidash-light-%' OR ${MediaStore.Downloads.DISPLAY_NAME} LIKE 'carpulse-%')",
            arrayOf("%$FOLDER%"), "${MediaStore.Downloads.DATE_ADDED} DESC",
        )?.use { c ->
            var n = 0
            while (c.moveToNext()) if (++n > KEEP) cr.delete(Uri.withAppendedPath(coll, c.getLong(0).toString()), null, null)
        }
        return true
    }

    @Suppress("DEPRECATION")
    private fun writeToLegacyDownloads(ctx: Context): Boolean {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FOLDER)
        if (!dir.isDirectory && !dir.mkdirs()) return false
        val output = File(dir, suggestedName())
        try {
            output.outputStream().use { write(ctx, it) }
        } catch (t: Throwable) {
            output.delete()
            throw t
        }
        dir.listFiles { f -> f.name.startsWith(PREFIX) || f.name.startsWith(OLD_PREFIX) }?.sortedByDescending { it.name }?.drop(KEEP)?.forEach { it.delete() }
        return true
    }

    fun lastAutoText(): String {
        val t = Repo.settings.lastAutoBackupMs
        return if (t == 0L) "ещё не было" else SimpleDateFormat("dd.MM.yy HH:mm", Locale.getDefault()).format(Date(t))
    }
}
