package com.o2z.subidash.light

import com.o2z.subidash.light.service.audio.PlatformProbe
import com.o2z.subidash.light.ui.bluetoothPermissions
import com.o2z.subidash.light.ui.readBluetooth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class AndroidCompatibilityTest {
    private val manifest = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml")
        .map(::File).first { it.isFile }.let { DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it) }

    private fun elements(tag: String) = manifest.getElementsByTagName(tag).let { nodes ->
        (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun permission(name: String) = elements("uses-permission")
        .single { it.getAttribute("android:name") == "android.permission.$name" }

    @Test fun dashboardCanResizeWhenTheSystemIgnoresLandscape() {
        val activity = elements("activity").single { it.getAttribute("android:name") == ".MainActivity" }
        assertEquals("landscape", activity.getAttribute("android:screenOrientation"))
        assertEquals("true", activity.getAttribute("android:resizeableActivity"))
        val changes = activity.getAttribute("android:configChanges").split('|')
        assertTrue(changes.containsAll(listOf("orientation", "screenSize", "smallestScreenSize")))
    }

    @Test fun deviceIdDoesNotRequestPhonePrivileges() {
        val permissions = elements("uses-permission").map { it.getAttribute("android:name") }
        assertFalse("android.permission.READ_PHONE_STATE" in permissions)
        assertFalse("android.permission.READ_PRIVILEGED_PHONE_STATE" in permissions)
    }

    @Test fun storageGrantsStopWhenAndroidReplacesThem() {
        assertEquals("28", permission("WRITE_EXTERNAL_STORAGE").getAttribute("android:maxSdkVersion"))
        assertEquals("32", permission("READ_EXTERNAL_STORAGE").getAttribute("android:maxSdkVersion"))
        assertFalse(permission("READ_MEDIA_AUDIO").hasAttribute("android:maxSdkVersion"))
    }

    @Test fun android12UsesNearbyDevicesForBluetooth() {
        for (name in listOf("BLUETOOTH", "BLUETOOTH_ADMIN")) {
            assertEquals("30", permission(name).getAttribute("android:maxSdkVersion"))
        }
        assertFalse(permission("BLUETOOTH_CONNECT").hasAttribute("android:maxSdkVersion"))
        assertEquals("neverForLocation", permission("BLUETOOTH_SCAN").getAttribute("android:usesPermissionFlags"))
    }

    @Test fun android11CanSeeEveryHeadUnitServiceTheProbeUses() {
        val visible = elements("package").filter { it.parentNode.nodeName == "queries" }.map { it.getAttribute("android:name") }
        assertEquals(emptySet<String>(), PlatformProbe.queriedPackages.toSet() - visible.toSet())
        assertTrue("android.microntek.service" in visible)
        assertFalse(elements("uses-permission").any { it.getAttribute("android:name") == "android.permission.QUERY_ALL_PACKAGES" })
    }

    @Test fun android9Through11OnlyAskForLocationWhenSearchingForBle() {
        for (sdk in 28..30) {
            assertTrue(bluetoothPermissions(scan = false, sdk = sdk).isEmpty())
            assertEquals(listOf("android.permission.ACCESS_FINE_LOCATION"), bluetoothPermissions(scan = true, sdk = sdk).toList())
        }
    }

    @Test fun android12AndLaterCanShowPairedAdaptersWithoutScanAccess() {
        val connect = "android.permission.BLUETOOTH_CONNECT"
        val scan = "android.permission.BLUETOOTH_SCAN"
        for (sdk in listOf(31, 34, 36)) {
            assertEquals(listOf(connect), bluetoothPermissions(scan = false, sdk = sdk).toList())
            assertEquals(setOf(connect, scan), bluetoothPermissions(scan = true, sdk = sdk).toSet())
        }
    }

    @Test fun deniedBluetoothPermissionSkipsAdapterCalls() {
        var calls = 0
        assertNull(readBluetooth(false) { ++calls })
        assertEquals(0, calls)
    }

    @Test fun losingPermissionDuringDeviceLookupDiscardsTheResultAndAllowsRetry() {
        val devices = readBluetooth(true) {
            listOf(1, 2).map { if (it == 2) throw SecurityException() else "paired" }
        }
        assertNull(devices)
        assertEquals(listOf("paired"), readBluetooth(true) { listOf("paired") })
    }

    @Test(expected = IllegalStateException::class)
    fun adapterLogicErrorsAreNotReportedAsPermissionDenials() {
        readBluetooth<Unit>(true) { error("unexpected state") }
    }
}
