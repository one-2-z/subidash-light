package com.o2z.subidash.light

import com.o2z.subidash.light.data.Db
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupEligibilityTest {
    @Test fun emptyDatabaseDoesNotNeedAutomaticBackup() {
        assertFalse(Db.hasBackupData { false })
    }

    @Test fun everyPersistentHistoryTableIsQueriedForBackupEligibility() {
        val tables = Db.backupTables()
        assertEquals(setOf("refills", "trips", "battery", "volts", "buckets"), tables.toSet())
        tables.forEach { present -> assertTrue("$present must qualify", Db.hasBackupData { it == present }) }
    }
}
