package io.github.surechigai.ble

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat

/** Which runtime permissions this app needs on the current Android version (spec 2). */
object BlePermissions {

    /** Required to run at all. */
    val required: Array<String>
        get() = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_ADVERTISE,
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            )
            else -> emptyArray()
        }

    /** Location permission is part of [required] on Android 6-11. */
    val needsLocation: Boolean
        get() = Build.VERSION.SDK_INT in Build.VERSION_CODES.M..Build.VERSION_CODES.R

    val notification: String?
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.POST_NOTIFICATIONS else null

    /** Permissions for optional Wi-Fi Aware (NAN) hybrid mode. */
    val wifiAwarePermissions: Array<String>
        get() = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
                Manifest.permission.NEARBY_WIFI_DEVICES,
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
            )
            else -> emptyArray()
        }

    fun hasWifiAware(context: Context): Boolean =
        wifiAwarePermissions.all { isGranted(context, it) }

    fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun hasRequired(context: Context): Boolean = required.all { isGranted(context, it) }

    fun hasNotification(context: Context): Boolean = notification?.let { isGranted(context, it) } ?: true

    /** Android 6-11 return no scan results while location services are off. */
    fun isLocationServiceOff(context: Context): Boolean {
        if (!needsLocation) return false
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return !LocationManagerCompat.isLocationEnabled(lm)
    }

    fun isBluetoothOn(context: Context): Boolean {
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        return try {
            adapter?.isEnabled == true
        } catch (_: SecurityException) {
            false
        }
    }
}
