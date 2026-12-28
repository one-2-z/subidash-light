package com.o2z.subidash.light.service

import android.content.Intent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BootReceiverActionTest {
    @Test fun acceptsOnlyDeclaredSystemAndSupportedOemWakeActions() {
        listOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON",
            "com.fyt.boot.ACCON",
            "com.glsx.boot.ACCON",
            "android.intent.action.ACC_ON",
        ).forEach { assertTrue("$it should be accepted", isSupportedBootAction(it)) }

        listOf("com.example.UNRELATED", "com.fyt.boot.ACCOFF", "", "android.intent.action.SCREEN_ON")
            .forEach { assertFalse("$it must be ignored", isSupportedBootAction(it)) }
    }
}
