package io.github.surechigai.nan

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test

class WifiAwareCompatTest {

    @Test
    fun testObjectExists() {
        assertNotNull(WifiAwareCompat)
    }

    @Test
    fun testWifiAwarePermissions() {
        // BlePermissions wifiAwarePermissions check
        val perms = io.github.surechigai.ble.BlePermissions.wifiAwarePermissions
        assertNotNull(perms)
    }
}
