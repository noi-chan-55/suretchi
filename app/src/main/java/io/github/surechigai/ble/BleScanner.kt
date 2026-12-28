package io.github.surechigai.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.os.Build
import android.util.Log

/** Looks for other phones advertising [BleIds.SERVICE]. */
@SuppressLint("MissingPermission")
class BleScanner(
    private val adapter: BluetoothAdapter,
    private val onPeer: (token: String?, device: BluetoothDevice) -> Unit,
    private val onFailure: (errorCode: Int) -> Unit,
) {
    private var callback: ScanCallback? = null

    val isScanning: Boolean get() = callback != null

    fun start(): Boolean {
        stop()
        val scanner = try {
            adapter.bluetoothLeScanner
        } catch (_: SecurityException) {
            null
        } ?: return false

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_BALANCED)
            .setReportDelay(0)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                    setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
                }
            }
            .build()

        // Hardware filters for 128-bit UUIDs are unreliable on some Android 5/6 devices, so filter
        // in software there. From Android 7 on, unfiltered scans are throttled; from 8.1 on they
        // stop with the screen off. Use the hardware filter there.
        val useFilter = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
        val filters = if (useFilter) {
            listOf(ScanFilter.Builder().setServiceUuid(BleIds.SERVICE_PARCEL).build())
        } else {
            emptyList()
        }

        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) = handle(result)

            override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach(::handle)

            override fun onScanFailed(errorCode: Int) {
                Log.w(TAG, "scan failed: $errorCode")
                callback = null
                onFailure(errorCode)
            }
        }
        return try {
            scanner.startScan(filters, settings, cb)
            callback = cb
            true
        } catch (e: Exception) {
            Log.w(TAG, "startScan threw", e)
            false
        }
    }

    private fun handle(result: ScanResult) {
        val record = result.scanRecord ?: return
        val hasService = record.serviceUuids?.contains(BleIds.SERVICE_PARCEL) == true ||
            record.getServiceData(BleIds.SERVICE_PARCEL) != null
        if (!hasService) return
        onPeer(BleIds.decodeToken(record.getServiceData(BleIds.SERVICE_PARCEL)), result.device)
    }

    fun stop() {
        val cb = callback ?: return
        callback = null
        try {
            adapter.bluetoothLeScanner?.stopScan(cb)
        } catch (e: Exception) {
            Log.w(TAG, "stopScan threw", e)
        }
    }

    private companion object {
        const val TAG = "BleScanner"
    }
}
