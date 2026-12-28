package io.github.surechigai.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.util.Log

/**
 * The "signboard" (spec 3.1): tells nearby phones that this app is running.
 * Main packet: flags + 128-bit service UUID. Scan response: service data with the random token.
 */
@SuppressLint("MissingPermission")
class BleAdvertiser(private val adapter: BluetoothAdapter) {

    sealed interface Outcome {
        data object Started : Outcome

        /** The hardware cannot advertise: switch to receive-only. */
        data object Unsupported : Outcome
        data class Failed(val errorCode: Int) : Outcome
    }

    private var callback: AdvertiseCallback? = null

    /** True if the device can advertise at all (spec 2: `isMultipleAdvertisementSupported`). */
    fun isSupported(): Boolean = try {
        adapter.isMultipleAdvertisementSupported && adapter.bluetoothLeAdvertiser != null
    } catch (_: SecurityException) {
        false
    }

    fun start(token: String, onOutcome: (Outcome) -> Unit) {
        stop()
        val advertiser = try {
            adapter.bluetoothLeAdvertiser
        } catch (_: SecurityException) {
            null
        }
        if (advertiser == null) {
            onOutcome(Outcome.Unsupported)
            return
        }
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(true)
            .setTimeout(0)
            .build()
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addServiceUuid(BleIds.SERVICE_PARCEL)
            .build()
        val scanResponse = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addServiceData(BleIds.SERVICE_PARCEL, BleIds.encodeServiceData(token))
            .build()
        val cb = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                onOutcome(Outcome.Started)
            }

            override fun onStartFailure(errorCode: Int) {
                Log.w(TAG, "advertise failed: $errorCode")
                when (errorCode) {
                    ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> onOutcome(Outcome.Unsupported)
                    ADVERTISE_FAILED_ALREADY_STARTED -> onOutcome(Outcome.Started)
                    else -> onOutcome(Outcome.Failed(errorCode))
                }
            }
        }
        callback = cb
        try {
            advertiser.startAdvertising(settings, data, scanResponse, cb)
        } catch (e: Exception) {
            Log.w(TAG, "startAdvertising threw", e)
            callback = null
            onOutcome(Outcome.Failed(-1))
        }
    }

    fun stop() {
        val cb = callback ?: return
        callback = null
        try {
            adapter.bluetoothLeAdvertiser?.stopAdvertising(cb)
        } catch (e: Exception) {
            Log.w(TAG, "stopAdvertising threw", e)
        }
    }

    private companion object {
        const val TAG = "BleAdvertiser"
    }
}
