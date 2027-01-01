package com.o2z.subidash.light.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class Trip(
    val id: Long = 0,
    val startMs: Long,
    val endMs: Long,
    val distanceKm: Double,
    val fuelL: Double,
    val cityKm: Double = 0.0,
    val cityL: Double = 0.0,
    val hwyKm: Double = 0.0,
    val hwyL: Double = 0.0,
    val mixKm: Double = 0.0,
    val mixL: Double = 0.0,
    val idleS: Double = 0.0,
    val hardAccel: Int = 0,
    val hardBrake: Int = 0,
    val maxBoostKpa: Double = 0.0,
    val maxRpm: Int = 0,
    val idleL: Double = 0.0,
) {
    /** Never negative: trips saved before the clock-jump fix can end before they began. */
    val durationS: Long get() = ((endMs - startMs) / 1000).coerceAtLeast(0)
    val per100: Double? get() = if (distanceKm > 0.5) fuelL / distanceKm * 100 else null
    val avgSpeed: Double get() = if (durationS > 0) distanceKm / (durationS / 3600.0) else 0.0
}

data class Refill(
    val id: Long = 0,
    val timeMs: Long,
    val liters: Double,
    val pricePerL: Double,
    val full: Boolean,
    val odoComputedL: Double, // computed fuel used since previous full refill
)

/** 10-second consumption buckets for the charts. */
data class Bucket(val timeMs: Long, val fuelL: Double, val km: Double)

/** A completed 10 min slot can already have a total at its start. Only the other rows are still detail.
 * Add deltas in a single statement, including late flushes at exactly the slot boundary (SQLite 3.22). */
internal object BucketSql {
    private const val STEP = 600_000L
    private const val MERGE = "INSERT OR REPLACE INTO buckets(time,fuel,km) " +
        "SELECT t, f + IFNULL(b.fuel,0), k + IFNULL(b.km,0) FROM ("
    private const val EXISTING = ") AS incoming LEFT JOIN buckets AS b ON b.time=t"
    const val ADD = MERGE + "SELECT ? AS t, ? AS f, ? AS k" + EXISTING

    // Round the retention boundary up and the detail boundary down. Leave both partial slots alone.
    private const val DETAILS = "time >= ((? + $STEP - 1)/$STEP)*$STEP AND time < (?/$STEP)*$STEP AND time % $STEP != 0"
    const val COMPACT = MERGE + "SELECT (time/$STEP)*$STEP AS t, SUM(fuel) AS f, SUM(km) AS k " +
        "FROM buckets WHERE $DETAILS GROUP BY t" + EXISTING
    const val DELETE_DETAILS = "DELETE FROM buckets WHERE $DETAILS"
}

/** [info]: further numbers of the reading as "key=value;key=value" (parked_h, intake_c, crank_rpm, recovery_s, idle_v, rev_v…). */
data class BatteryEvent(val timeMs: Long, val type: String, val value: Double, val extra: Double, val info: String = "") {
    fun num(key: String): Double? = info.split(';').firstOrNull { it.startsWith("$key=") }?.substringAfter('=')?.toDoubleOrNull()
}

class Db(ctx: Context) : SQLiteOpenHelper(ctx, "forester.db", null, 5) {

    companion object {
        private val BACKUP_TABLES = listOf("refills", "trips", "battery", "volts", "buckets")

        /** Whether any user-owned database history exists that the automatic backup should preserve. */
        internal fun hasBackupData(hasRows: (String) -> Boolean) = BACKUP_TABLES.any(hasRows)

        internal fun backupTables() = BACKUP_TABLES.toList()
    }

    /** Holds the database monitor across a multi-step snapshot/restore; every public DB operation uses the same monitor. */
    @Synchronized
    internal fun <T> exclusive(block: () -> T): T = block()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE trips(id INTEGER PRIMARY KEY AUTOINCREMENT, start INTEGER, end INTEGER,
               km REAL, fuel REAL, city_km REAL, city_l REAL, hwy_km REAL, hwy_l REAL, mix_km REAL, mix_l REAL,
               idle_s REAL, hard_accel INTEGER, hard_brake INTEGER, max_boost REAL, max_rpm INTEGER, idle_l REAL DEFAULT 0)"""
        )
        db.execSQL(
            """CREATE TABLE refills(id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER, liters REAL,
               price REAL, full INTEGER, computed REAL)"""
        )
        db.execSQL("CREATE TABLE buckets(time INTEGER PRIMARY KEY, fuel REAL, km REAL)")
        createV2(db)
        createIndices(db)
    }

    private fun createV2(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS battery(time INTEGER, type TEXT, value REAL, extra REAL, info TEXT DEFAULT '')")
        db.execSQL("CREATE TABLE IF NOT EXISTS volts(time INTEGER PRIMARY KEY, v REAL, running INTEGER)")
    }

    /**
     * Sort keys of the tables kept forever (see Housekeeping: trips, refills and battery events): every screen reads the
     * newest first (ORDER BY … DESC LIMIT), which without an index is a full scan and a sort of the whole table.
     * volts and buckets sort by their INTEGER PRIMARY KEY, which is the rowid, already indexed.
     */
    private fun createIndices(db: SQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS trips_start_idx ON trips(start)")
        db.execSQL("CREATE INDEX IF NOT EXISTS battery_time_idx ON battery(time)")
        db.execSQL("CREATE INDEX IF NOT EXISTS refills_time_idx ON refills(time)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createV2(db)
        if (oldVersion < 3) db.execSQL("ALTER TABLE trips ADD COLUMN idle_l REAL DEFAULT 0")
        if (oldVersion in 2..3) db.execSQL("ALTER TABLE battery ADD COLUMN info TEXT DEFAULT ''")
        if (oldVersion < 5) createIndices(db)
    }

    @Synchronized
    fun addBatteryEvent(e: BatteryEvent) {
        val cv = ContentValues().apply { put("time", e.timeMs); put("type", e.type); put("value", e.value); put("extra", e.extra); put("info", e.info) }
        writableDatabase.insert("battery", null, cv)
    }

    /** Removes implausible crank records (a real start always pulls the battery well below 11.5 V). */
    @Synchronized
    fun purgeBogusCranks() {
        writableDatabase.delete("battery", "type='crank' AND value>11.5", null)
        // 0 V and the like: a dead line read as volts (1.0-beta2), no battery reads that with the ECU awake
        writableDatabase.delete("battery", "type IN ('crank','resting','charging') AND value<${com.o2z.subidash.light.service.BatteryMonitor.MIN_VALID_V}", null)
        writableDatabase.delete("volts", "v<${com.o2z.subidash.light.service.BatteryMonitor.MIN_VALID_V}", null)
    }

    @Synchronized
    fun batteryEvents(limit: Int = 100): List<BatteryEvent> =
        readableDatabase.rawQuery("SELECT time,type,value,extra,info FROM battery ORDER BY time DESC LIMIT $limit", null).use { c ->
            val out = ArrayList<BatteryEvent>()
            while (c.moveToNext()) out += BatteryEvent(c.getLong(0), c.getString(1), c.getDouble(2), c.getDouble(3), c.getString(4) ?: "")
            out
        }

    @Synchronized
    fun addVolt(timeMs: Long, v: Double, running: Boolean) {
        val cv = ContentValues().apply { put("time", timeMs); put("v", v); put("running", if (running) 1 else 0) }
        writableDatabase.insertWithOnConflict("volts", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** (time, avg volts) since [fromMs] grouped by [stepMs]. */
    @Synchronized
    fun volts(fromMs: Long, stepMs: Long): List<Pair<Long, Double>> =
        readableDatabase.rawQuery(
            "SELECT (time/$stepMs)*$stepMs AS t, AVG(v) FROM volts WHERE time>=? GROUP BY t ORDER BY t",
            arrayOf(fromMs.toString())
        ).use { c ->
            val out = ArrayList<Pair<Long, Double>>()
            while (c.moveToNext()) out += c.getLong(0) to c.getDouble(1)
            out
        }

    @Synchronized
    fun upsertTrip(t: Trip): Long {
        val cv = ContentValues().apply {
            put("start", t.startMs); put("end", t.endMs); put("km", t.distanceKm); put("fuel", t.fuelL)
            put("city_km", t.cityKm); put("city_l", t.cityL); put("hwy_km", t.hwyKm); put("hwy_l", t.hwyL)
            put("mix_km", t.mixKm); put("mix_l", t.mixL); put("idle_s", t.idleS)
            put("hard_accel", t.hardAccel); put("hard_brake", t.hardBrake)
            put("max_boost", t.maxBoostKpa); put("max_rpm", t.maxRpm); put("idle_l", t.idleL)
        }
        return if (t.id == 0L) writableDatabase.insert("trips", null, cv)
        else {
            writableDatabase.update("trips", cv, "id=?", arrayOf(t.id.toString())); t.id
        }
    }

    @Synchronized
    fun trips(limit: Int = 200): List<Trip> =
        // explicit columns, not SELECT *: the order of the positional reads below must survive a later ALTER TABLE
        readableDatabase.rawQuery(
            "SELECT id,start,end,km,fuel,city_km,city_l,hwy_km,hwy_l,mix_km,mix_l," +
                "idle_s,hard_accel,hard_brake,max_boost,max_rpm,idle_l FROM trips ORDER BY start DESC LIMIT $limit", null
        ).use { c ->
            val out = ArrayList<Trip>()
            while (c.moveToNext()) {
                out += Trip(
                    id = c.getLong(0), startMs = c.getLong(1), endMs = c.getLong(2),
                    distanceKm = c.getDouble(3), fuelL = c.getDouble(4),
                    cityKm = c.getDouble(5), cityL = c.getDouble(6), hwyKm = c.getDouble(7), hwyL = c.getDouble(8),
                    mixKm = c.getDouble(9), mixL = c.getDouble(10), idleS = c.getDouble(11),
                    hardAccel = c.getInt(12), hardBrake = c.getInt(13), maxBoostKpa = c.getDouble(14),
                    maxRpm = c.getInt(15),
                    idleL = c.getDouble(16),
                )
            }
            out
        }

    @Synchronized
    fun totals(): Pair<Double, Double> =
        readableDatabase.rawQuery("SELECT COALESCE(SUM(km),0), COALESCE(SUM(fuel),0) FROM trips", null).use { c ->
            c.moveToFirst(); c.getDouble(0) to c.getDouble(1)
        }

    @Synchronized
    fun addRefill(r: Refill): Long {
        val cv = ContentValues().apply {
            put("time", r.timeMs); put("liters", r.liters); put("price", r.pricePerL)
            put("full", if (r.full) 1 else 0); put("computed", r.odoComputedL)
        }
        return writableDatabase.insert("refills", null, cv)
    }

    @Synchronized
    fun deleteRefill(id: Long) {
        writableDatabase.delete("refills", "id=?", arrayOf(id.toString()))
    }

    @Synchronized
    fun refills(): List<Refill> =
        readableDatabase.rawQuery("SELECT * FROM refills ORDER BY time DESC", null).use { c ->
            val out = ArrayList<Refill>()
            while (c.moveToNext()) out += Refill(
                c.getLong(0), c.getLong(1), c.getDouble(2), c.getDouble(3), c.getInt(4) == 1, c.getDouble(5)
            )
            out
        }

    @Synchronized
    fun hasBackupData(): Boolean = hasBackupData { table ->
        readableDatabase.rawQuery("SELECT EXISTS(SELECT 1 FROM $table LIMIT 1)", null).use { it.moveToFirst() && it.getInt(0) != 0 }
    }

    /** Merges 10 s buckets older than [compactBefore] into 10 min ones and drops data older than [dropBefore]. */
    @Synchronized
    fun compact(compactBefore: Long, dropBefore: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("buckets", "time<?", arrayOf(dropBefore.toString()))
            db.delete("volts", "time<?", arrayOf(dropBefore.toString()))
            // No high-water mark: a clock change can put new detail into an already compacted slot.
            val bounds = arrayOf<Any>(dropBefore, compactBefore)
            db.execSQL(BucketSql.COMPACT, bounds)
            db.execSQL(BucketSql.DELETE_DETAILS, bounds)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** TripTracker flushes only the new distance and fuel since the previous flush, even within the same 10 s. */
    @Synchronized
    fun addBucket(b: Bucket) {
        writableDatabase.execSQL(BucketSql.ADD, arrayOf<Any>(b.timeMs, b.fuelL, b.km))
    }

    /** Buckets since [fromMs], aggregated into [stepMs] slots. */
    /** Sums per [stepMs], aligned to local time ([offMs] = time zone offset), so days start at local midnight. */
    @Synchronized
    fun buckets(fromMs: Long, stepMs: Long, offMs: Long = 0): List<Bucket> =
        readableDatabase.rawQuery(
            "SELECT ((time+$offMs)/$stepMs)*$stepMs-$offMs AS t, SUM(fuel), SUM(km) FROM buckets WHERE time>=? GROUP BY t ORDER BY t",
            arrayOf(fromMs.toString())
        ).use { c ->
            val out = ArrayList<Bucket>()
            while (c.moveToNext()) out += Bucket(c.getLong(0), c.getDouble(1), c.getDouble(2))
            out
        }
}
