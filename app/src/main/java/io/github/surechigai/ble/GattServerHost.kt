package io.github.surechigai.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.util.Log
import io.github.surechigai.protocol.FrameAssembler
import io.github.surechigai.protocol.FrameException
import io.github.surechigai.protocol.Packets
import io.github.surechigai.protocol.SyncFrame
import io.github.surechigai.protocol.SyncServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap

/**
 * GATT peripheral side. A connected central writes request packets to INBOX and then reads the
 * response packets from OUTBOX. While the response is being prepared, reads return PENDING.
 *
 * All permission checks happen before [open] is called (BLUETOOTH_CONNECT on Android 12+).
 */
@SuppressLint("MissingPermission")
class GattServerHost(
    private val context: Context,
    private val bluetoothManager: BluetoothManager,
    private val scope: CoroutineScope,
    private val syncServer: SyncServer,
    /**
     * Called when a central says hello (so we do not dial it at the same time) and again when it
     * disconnects after at least one exchange (so its changes are not re-synced right away).
     */
    private val onPeerSynced: (token: String?, address: String) -> Unit,
) {
    private class Session {
        val assembler = FrameAssembler()
        val outbound = ArrayDeque<ByteArray>()
        var current: ByteArray = Packets.EMPTY
        var processing = false
        var exchanged = false
        var token: String? = null
    }

    private val sessions = ConcurrentHashMap<String, Session>()
    private var server: BluetoothGattServer? = null
    private var onReady: ((Boolean) -> Unit)? = null

    /** Opens the server and registers the service. [ready] reports whether the service was added. */
    fun open(ready: (Boolean) -> Unit) {
        close()
        onReady = ready
        val s = try {
            bluetoothManager.openGattServer(context, callback)
        } catch (e: SecurityException) {
            Log.w(TAG, "openGattServer denied", e)
            null
        }
        if (s == null) {
            ready(false)
            return
        }
        server = s
        val service = BluetoothGattService(BleIds.SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        service.addCharacteristic(
            BluetoothGattCharacteristic(
                BleIds.INBOX,
                BluetoothGattCharacteristic.PROPERTY_WRITE,
                BluetoothGattCharacteristic.PERMISSION_WRITE,
            ),
        )
        service.addCharacteristic(
            BluetoothGattCharacteristic(
                BleIds.OUTBOX,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ,
            ),
        )
        if (!s.addService(service)) {
            ready(false)
        }
    }

    fun close() {
        sessions.clear()
        onReady = null
        try {
            server?.clearServices()
            server?.close()
        } catch (e: Exception) {
            Log.w(TAG, "close failed", e)
        }
        server = null
    }

    private fun respond(device: BluetoothDevice, requestId: Int, status: Int, offset: Int, value: ByteArray?) {
        try {
            server?.sendResponse(device, requestId, status, offset, value)
        } catch (e: Exception) {
            Log.w(TAG, "sendResponse failed", e)
        }
    }

    private val callback = object : BluetoothGattServerCallback() {

        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            if (service.uuid == BleIds.SERVICE) {
                val ready = onReady
                onReady = null
                ready?.invoke(status == BluetoothGatt.GATT_SUCCESS)
            }
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            val address = device.address
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    if (sessions.size >= MAX_SESSIONS) {
                        try {
                            server?.cancelConnection(device)
                        } catch (_: Exception) {
                        }
                    } else {
                        sessions[address] = Session()
                    }
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    val session = sessions.remove(address) ?: return
                    if (session.exchanged) onPeerSynced(session.token, address)
                }
            }
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?,
        ) {
            val session = sessions.getOrPut(device.address) { Session() }
            if (characteristic.uuid != BleIds.INBOX || preparedWrite || offset != 0 || value == null) {
                if (responseNeeded) respond(device, requestId, BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED, offset, null)
                return
            }
            val complete = synchronized(session) {
                try {
                    if (session.processing) throw FrameException("request while processing")
                    when (val r = session.assembler.accept(value)) {
                        is FrameAssembler.Result.Complete -> {
                            session.processing = true
                            session.outbound.clear()
                            session.current = Packets.EMPTY
                            r
                        }
                        FrameAssembler.Result.Incomplete -> null
                    }
                } catch (e: FrameException) {
                    Log.w(TAG, "bad packet from peer: ${e.message}")
                    if (responseNeeded) respond(device, requestId, BluetoothGatt.GATT_FAILURE, offset, null)
                    return
                }
            }
            if (responseNeeded) respond(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, null)
            if (complete != null) process(session, device.address, complete)
        }

        override fun onCharacteristicReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            characteristic: BluetoothGattCharacteristic,
        ) {
            if (characteristic.uuid != BleIds.OUTBOX) {
                respond(device, requestId, BluetoothGatt.GATT_READ_NOT_PERMITTED, offset, null)
                return
            }
            val session = sessions[device.address]
            if (session == null) {
                respond(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, Packets.EMPTY)
                return
            }
            val value = synchronized(session) {
                if (offset == 0) {
                    session.current = session.outbound.pollFirst()
                        ?: if (session.processing) Packets.PENDING else Packets.EMPTY
                }
                val cur = session.current
                if (offset > cur.size) null else cur.copyOfRange(offset, cur.size)
            }
            if (value == null) {
                respond(device, requestId, BluetoothGatt.GATT_INVALID_OFFSET, offset, null)
            } else {
                respond(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
            }
        }
    }

    private fun process(session: Session, address: String, request: FrameAssembler.Result.Complete) {
        scope.launch {
            val packets = try {
                val frame = Packets.decodeFrame(request.payload)
                if (frame.t == SyncFrame.HELLO) {
                    session.token = frame.tok?.takeIf { TOKEN_REGEX.matches(it) }
                    onPeerSynced(session.token, address)
                }
                val (response, _) = syncServer.handle(frame)
                val mtu = if (request.mtuHint in 23..BleIds.REQUEST_MTU) request.mtuHint else 23
                Packets.encodeFrame(response, packetSize = minOf(Packets.MAX_ATTRIBUTE_SIZE, mtu - 1))
            } catch (e: Exception) {
                Log.w(TAG, "failed to handle request", e)
                null
            }
            synchronized(session) {
                session.outbound.clear()
                session.outbound.addAll(packets ?: Packets.encodeFrame(SyncFrame(t = SyncFrame.ERROR), packetSize = 22))
                session.processing = false
                if (packets != null) session.exchanged = true
            }
        }
    }

    private companion object {
        const val TAG = "GattServerHost"
        const val MAX_SESSIONS = 4
        val TOKEN_REGEX = Regex("^[0-9a-f]{8}$")
    }
}
