package com.o2z.subidash.light.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnedSessionHandleTest {
    @Test fun oldSessionCannotClearAReplacementSessionHandle() {
        val oldOwner = Any()
        val newOwner = Any()
        val oldHandle = Any()
        val newHandle = Any()

        assertFalse(ownsSessionHandle(newHandle, newOwner, oldHandle, oldOwner))
        assertFalse(ownsSessionHandle(newHandle, newOwner, newHandle, oldOwner))
        assertTrue(ownsSessionHandle(newHandle, newOwner, newHandle, newOwner))
    }
}
