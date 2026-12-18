package com.o2z.subidash.light

import com.o2z.subidash.light.data.Db
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

class DbLockTest {
    @Test fun everyDatabaseEntryPointUsesTheSameInstanceMonitorAsRestoreExclusive() {
        val methods = Db::class.java.declaredMethods.filter {
            Modifier.isPublic(it.modifiers) && !Modifier.isStatic(it.modifiers) && !it.isSynthetic && it.name !in setOf("onCreate", "onUpgrade")
        }
        assertTrue("Db must expose database accessors", methods.isNotEmpty())
        methods.forEach { method ->
            assertTrue("Db.${method.name} must serialize with restore", Modifier.isSynchronized(method.modifiers))
        }
    }
}
