package com.o2z.subidash.light.service

import android.content.Context
import java.io.File

/**
 * Where the detailed CSV logs go: one folder per car under Android/data/<package>/files/logs, named by the ROM ID of its
 * engine ECU (logs/6202154007/2026-12-03_19-37-12.csv). A drive with no ECU answer yet goes to [NO_ECU]. The files that
 * were there before (a flat list) and the journals (battery.csv, knock.csv, ssm_trace.txt) stay in logs itself.
 */
object LogDirs {
    const val NO_ECU = "no-ecu"

    /** The folder name for [romId]: its letters and digits in capitals, [NO_ECU] when there is none. */
    fun folderFor(romId: String?): String =
        romId?.uppercase()?.filter { it.isLetterOrDigit() }?.takeIf { it.isNotEmpty() } ?: NO_ECU

    fun root(ctx: Context): File = File(ctx.getExternalFilesDir(null), "logs")

    fun dirFor(ctx: Context, romId: String?): File = File(root(ctx), folderFor(romId)).apply { mkdirs() }

    /**
     * The first lines of a log: the ROM ID, the VIN when the car gave it, the car's name when the base knows it and the
     * gearbox the driver chose ("at" or "mt", as kept in the settings; anything else is left out). Each starts with «# »
     * so a reader of the table skips it ([isComment]); the gearbox line comes last, right before the table's header.
     */
    fun preface(romId: String?, vin: String?, car: String?, gearbox: String? = null): List<String> = buildList {
        add("# ROM ID: " + (romId?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: "-"))
        if (!vin.isNullOrBlank()) add("# VIN: " + vin.trim())
        if (!car.isNullOrBlank()) add("# Car: " + car.trim().replace('\n', ' '))
        gearbox?.trim()?.lowercase()?.takeIf { it == "at" || it == "mt" }?.let { add("# Gearbox: $it") }
    }

    private val episodeName = Regex("""\d{4}-\d{2}-\d{2}_\d{2}-\d{2}-\d{2}_episode(?:_\d+)?\.csv""")
    internal fun isEpisode(name: String) = episodeName.matches(name)

    /** A column/vehicle change can rotate logs within the same wall-clock second. */
    internal fun createCsv(dir: File, stamp: String): File {
        var index = 1
        while (true) {
            val name = if (index == 1) stamp else "${stamp}_$index"
            val file = File(dir, "$name.csv")
            if (file.createNewFile()) return file
            index++
        }
    }

    /** A line of the preface. «#,Time» of another program's header is not one: the space after the sign is. */
    fun isComment(line: String): Boolean = line.startsWith("# ")

    /** The cars' folders, by name. */
    fun carFolders(root: File): List<File> = root.listFiles { f -> f.isDirectory }.orEmpty().sortedBy { it.name }

    /** Every CSV log: the files of the root itself, then those in the cars' folders. */
    fun csvFiles(root: File): List<File> =
        root.listFiles { f -> f.isFile && f.name.endsWith(".csv") }.orEmpty().toList() +
            carFolders(root).flatMap { d -> d.listFiles { f -> f.isFile && f.name.endsWith(".csv") }.orEmpty().toList() }

    /** A car's folder with nothing left in it goes (its logs aged out). */
    fun dropEmptyFolders(root: File) {
        carFolders(root).forEach { d -> if (d.listFiles().isNullOrEmpty()) d.delete() }
    }
}
