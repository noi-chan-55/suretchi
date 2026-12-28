package io.github.surechigai.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.util.Log
import io.github.surechigai.protocol.FrameAssembler
import io.github.surechigai.protocol.FrameTransport
import io.github.surechigai.protocol.Packets
import io.github.surechigai.protocol.ProtocolException
import io.github.surechigai.protocol.SyncFrame
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/**
 * One short-lived GATT client connection ("the phone call" in spec 3.1).
 * Usage: `GattClientConnection(context, device).use { it.connect(); it.transport() ... }`.
 * GATT operations are strictly sequential.
 */
@SuppressLint("MissingPermission")
class GattClientConnection(
    private val context: Context,
    private val device: BluetoothDevice,
) {
    private var gatt: BluetoothGatt? = null
    private var inbox: BluetoothGattCharacteristic? = null
    private var outbox: BluetoothGattCharacteristic? = null
    private var mtu = 23

    @Volatile private var connected = CompletableDeferred<Unit>()

    @Volatile private var disconnected = CompletableDeferred<Unit>()

    @Volatile private var pending: CompletableDeferred<Result>? = null

    private class Result(val status: Int, val value: ByteArray? = null, val intValue: Int = 0)

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                connected.complete(Unit)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                val error = IOException("disconnected (status=$status)")
                connected.completeExceptionally(error)
                disconnected.complete(Unit)
                pending?.completeExceptionally(error)
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            pending?.complete(Result(status, intValue = mtu))
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            pending?.complete(Result(status))
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            pending?.complete(Result(status))
        }

        @Deprecated("Used on Android 12L and below")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            @Suppress("DEPRECATION")
            pending?.complete(Result(status, c.value))
        }

        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            pending?.complete(Result(status, value))
        }
    }

    /** Connects, negotiates MTU and discovers the service. Throws on failure. */
    suspend fun connect() {
        val g = withContext(Dispatchers.Main) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            } else {
                device.connectGatt(context, false, callback)
            }
        } ?: throw IOException("connectGatt returned null")
        gatt = g
        withTimeout(CONNECT_TIMEOUT_MS) { connected.await() }

        g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
        val mtuResult = runCatching { op(OP_TIMEOUT_MS) { g.requestMtu(BleIds.REQUEST_MTU) } }.getOrNull()
        if (mtuResult != null && mtuResult.status == BluetoothGatt.GATT_SUCCESS) {
            mtu = mtuResult.intValue.coerceIn(23, BleIds.REQUEST_MTU)
        }
        // Some older stacks drop discovery requests issued immediately after MTU exchange.
        delay(100)
        val disc = op(DISCOVERY_TIMEOUT_MS) { g.discoverServices() }
        if (disc.status != BluetoothGatt.GATT_SUCCESS) throw IOException("discovery failed ${disc.status}")
        val service = g.getService(BleIds.SERVICE) ?: throw IOException("service not found")
        inbox = service.getCharacteristic(BleIds.INBOX) ?: throw IOException("inbox not found")
        outbox = service.getCharacteristic(BleIds.OUTBOX) ?: throw IOException("outbox not found")
    }

    fun transport(): FrameTransport = FrameTransport { request -> exchange(request) }

    private suspend fun exchange(request: SyncFrame): SyncFrame {
        val g = gatt ?: throw IOException("not connected")
        val inboxChar = inbox ?: throw IOException("not connected")
        val outboxChar = outbox ?: throw IOException("not connected")

        for (packet in Packets.encodeFrame(request, packetSize = mtu - 3, mtuHint = mtu)) {
            val r = op(OP_TIMEOUT_MS) { write(g, inboxChar, packet) }
            if (r.status != BluetoothGatt.GATT_SUCCESS) throw IOException("write failed ${r.status}")
        }

        val assembler = FrameAssembler()
        val deadline = System.currentTimeMillis() + RESPONSE_TIMEOUT_MS
        while (true) {
            if (System.currentTimeMillis() > deadline) throw IOException("response timeout")
            val r = op(OP_TIMEOUT_MS) { g.readCharacteristic(outboxChar) }
            if (r.status != BluetoothGatt.GATT_SUCCESS) throw IOException("read failed ${r.status}")
            val packet = r.value ?: throw IOException("empty read")
            when {
                Packets.isPending(packet) -> delay(PENDING_POLL_MS)
                Packets.isEmpty(packet) -> throw ProtocolException("no response")
                else -> when (val result = assembler.accept(packet)) {
                    is FrameAssembler.Result.Complete -> return Packets.decodeFrame(result.payload)
                    FrameAssembler.Result.Incomplete -> Unit
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun write(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(c, value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
        } else {
            c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            c.value = value
            g.writeCharacteristic(c)
        }

    /** Starts one GATT operation and waits for its callback. */
    private suspend fun op(timeoutMs: Long, start: () -> Boolean): Result {
        val d = CompletableDeferred<Result>()
        pending = d
        try {
            if (disconnected.isCompleted) throw IOException("disconnected")
            if (!start()) throw IOException("operation rejected")
            return withTimeout(timeoutMs) { d.await() }
        } finally {
            pending = null
        }
    }

    /** Disconnects and releases the GATT client. Always call, also after failures. */
    suspend fun close() {
        val g = gatt ?: return
        gatt = null
        try {
            g.disconnect()
            withTimeoutOrNull(DISCONNECT_TIMEOUT_MS) { disconnected.await() }
        } catch (e: Exception) {
            Log.w(TAG, "disconnect failed", e)
        } finally {
            try {
                g.close()
            } catch (_: Exception) {
            }
        }
    }

    private companion object {
        const val TAG = "GattClient"
        const val CONNECT_TIMEOUT_MS = 10_000L
        const val DISCOVERY_TIMEOUT_MS = 10_000L
        const val OP_TIMEOUT_MS = 5_000L
        const val RESPONSE_TIMEOUT_MS = 10_000L
        const val PENDING_POLL_MS = 40L
        const val DISCONNECT_TIMEOUT_MS = 1_000L
    }
}
