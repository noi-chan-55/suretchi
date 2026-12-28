package io.github.surechigai.nan

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.aware.WifiAwareManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Checks compatibility and runtime availability of Wi-Fi Aware (NAN) on this device.
 * Conforms to Android 8.0+ (API 26+) Wi-Fi Aware specification.
 */
object WifiAwareCompat {

    /** Returns true if this device has the Wi-Fi Aware hardware feature (API 26+). */
    fun isSupported(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_AWARE)
    }

    /** Returns true if the Wi-Fi Aware service is available right now (e.g. Wi-Fi turned on). */
    fun isAvailable(context: Context): Boolean {
        if (!isSupported(context)) return false
        val manager = context.getSystemService(Context.WIFI_AWARE_SERVICE) as? WifiAwareManager ?: return false
        return try {
            manager.isAvailable
        } catch (_: SecurityException) {
            false
        }
    }

    /**
     * Checks if runtime permissions required for Wi-Fi Aware are granted.
     * - Android 13+ (API 33+): NEARBY_WIFI_DEVICES
     * - Android 8.0 - 12 (API 26-32): ACCESS_FINE_LOCATION
     */
    fun hasPermissions(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.NEARBY_WIFI_DEVICES,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    /** Returns true if Wi-Fi Aware can be actively used (supported, available, and permissions granted). */
    fun canUse(context: Context): Boolean = isSupported(context) && isAvailable(context) && hasPermissions(context)
}
