package io.github.surechigai.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.aware.WifiAwareManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import io.github.surechigai.core.MeshConfig
import io.github.surechigai.data.MeshRepository
import io.github.surechigai.nan.NanManager
import io.github.surechigai.nan.WifiAwareCompat
import io.github.surechigai.protocol.MessageRules
import io.github.surechigai.protocol.SyncClient
import io.github.surechigai.protocol.SyncServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher

/**
 * Runs the whole BLE side: advertising, scanning, GATT server and outgoing sync sessions.
 * Owned by [io.github.surechigai.service.MeshService].
 *
 * All mutable state is confined to a single-threaded dispatcher.
 */
@SuppressLint("MissingPermission")
class MeshEngine(
    private val context: Context,
    private val repository: MeshRepository,
    private val state: MutableStateFlow<MeshState>,
) {
    private val dispatcher = Executors.newSingleThreadExecutor { r -> Thread(r, "mesh-engine") }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val adapter: BluetoothAdapter? = bluetoothManager.adapter
    private val clock = { repository.now() }
    private val syncClient = SyncClient(repository, clock)
    private val syncServer = SyncServer(repository, clock)
    private val peers = PeerTracker<BluetoothDevice>()

    private var advertiser: BleAdvertiser? = null
    private var scanner: BleScanner? = null
    private var server: GattServerHost? = null
    private var nanManager: NanManager? = null
    private var wifiAwareReceiver: BroadcastReceiver? = null
    private var wifiAwareReceiverRegistered = false
    private var bleAdvertising = false

    private var myToken: String? = null
    private var tokenCreatedMs = 0L
    private var receiveOnly = false
    private var stackRunning = false
    private var loopJob: Job? = null
    private var sessionJob: Job? = null
    private var scanStartedMs = 0L

    /** Addresses seen without service data (scan response not yet received). */
    private val tokenless = HashMap<String, Long>()
    private val addressToken = HashMap<String, String>()

    private val wake = Channel<Unit>(Channel.CONFLATED)

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                BluetoothAdapter.STATE_ON -> scope.launch { startStack() }
                BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> scope.launch {
                    stopStack()
                    setMode(MeshState.Mode.BLUETOOTH_OFF)
                }
            }
        }
    }

    private var receiverRegistered = false

    fun start() {
        scope.launch {
            if (!receiverRegistered) {
                ContextCompat.registerReceiver(
                    context,
                    bluetoothReceiver,
                    IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                receiverRegistered = true
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (nanManager == null) {
                    nanManager = NanManager(context, repository, scope) { active ->
                        scope.launch {
                            state.update { it.copy(wifiAwareActive = active) }
                            updateBroadcastingMode()
                        }
                    }
                }
                if (!wifiAwareReceiverRegistered) {
                    val receiver = object : BroadcastReceiver() {
                        override fun onReceive(c: Context, intent: Intent) {
                            if (intent.action == WifiAwareManager.ACTION_WIFI_AWARE_STATE_CHANGED) {
                                scope.launch {
                                    if (stackRunning) {
                                        if (WifiAwareCompat.canUse(context)) {
                                            nanManager?.start()
                                        } else {
                                            nanManager?.stop()
                                        }
                                    }
                                }
                            }
                        }
                    }
                    wifiAwareReceiver = receiver
                    ContextCompat.registerReceiver(
                        context,
                        receiver,
                        IntentFilter(WifiAwareManager.ACTION_WIFI_AWARE_STATE_CHANGED),
                        ContextCompat.RECEIVER_NOT_EXPORTED,
                    )
                    wifiAwareReceiverRegistered = true
                }
            }

            startStack()
        }
    }

    fun stop() {
        scope.launch {
            if (receiverRegistered) {
                runCatching { context.unregisterReceiver(bluetoothReceiver) }
                receiverRegistered = false
            }
            if (wifiAwareReceiverRegistered) {
                wifiAwareReceiver?.let { runCatching { context.unregisterReceiver(it) } }
                wifiAwareReceiver = null
                wifiAwareReceiverRegistered = false
            }
            stopStack()
            state.value = MeshState()
        }.invokeOnCompletion {
            scope.cancel()
            dispatcher.close()
        }
    }

    // ---- stack lifecycle (runs on the engine thread) ------------------------------------------

    private fun setMode(mode: MeshState.Mode) = state.update { it.copy(mode = mode) }

    private fun updateBroadcastingMode() {
        if (!bleAdvertising) return
        val isHybrid = state.value.wifiAwareActive
        setMode(if (isHybrid) MeshState.Mode.HYBRID else MeshState.Mode.BROADCASTING)
    }

    private fun startStack() {
        if (stackRunning) return
        if (!BlePermissions.hasRequired(context)) {
            setMode(MeshState.Mode.PERMISSION_MISSING)
            return
        }
        val adapter = adapter
        if (adapter == null || !BlePermissions.isBluetoothOn(context)) {
            setMode(MeshState.Mode.BLUETOOTH_OFF)
            return
        }
        stackRunning = true
        setMode(MeshState.Mode.STARTING)

        val adv = BleAdvertiser(adapter)
        advertiser = adv
        receiveOnly = !adv.isSupported()

        scanner = BleScanner(
            adapter,
            onPeer = { token, device -> scope.launch { onScanResult(token, device) } },
            onFailure = { code ->
                scope.launch {
                    Log.w(TAG, "scan failure $code; retrying later")
                    delay(SCAN_RETRY_MS)
                    if (stackRunning) startScan()
                }
            },
        )
        startScan()

        if (receiveOnly) {
            myToken = null
            setMode(MeshState.Mode.RECEIVE_ONLY)
        } else {
            val host = GattServerHost(context, bluetoothManager, scope, syncServer) { token, address ->
                scope.launch {
                    peers.onSynced(token, address, repository.contentVersion.value, SystemClock.elapsedRealtime())
                    publishNearby()
                }
            }
            server = host
            host.open { ok ->
                scope.launch {
                    if (!stackRunning) return@launch
                    if (ok) startAdvertising() else switchToReceiveOnly()
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && WifiAwareCompat.canUse(context)) {
            nanManager?.start()
        }

        loopJob = scope.launch { schedulerLoop() }
    }

    private fun stopStack() {
        if (!stackRunning) return
        stackRunning = false
        loopJob?.cancel()
        loopJob = null
        sessionJob?.cancel()
        sessionJob = null
        nanManager?.stop()
        bleAdvertising = false
        advertiser?.stop()
        advertiser = null
        scanner?.stop()
        scanner = null
        server?.close()
        server = null
        peers.clear()
        tokenless.clear()
        addressToken.clear()
        state.update { it.copy(nearbyCount = 0, wifiAwareActive = false) }
    }

    private fun startScan() {
        val ok = scanner?.start() == true
        scanStartedMs = SystemClock.elapsedRealtime()
        if (!ok) Log.w(TAG, "could not start scan")
    }

    private fun startAdvertising() {
        val token = MessageRules.newToken()
        myToken = token
        tokenCreatedMs = SystemClock.elapsedRealtime()
        advertiser?.start(token) { outcome ->
            scope.launch {
                if (!stackRunning) return@launch
                when (outcome) {
                    BleAdvertiser.Outcome.Started -> {
                        bleAdvertising = true
                        updateBroadcastingMode()
                    }
                    BleAdvertiser.Outcome.Unsupported -> switchToReceiveOnly()
                    is BleAdvertiser.Outcome.Failed -> {
                        // Transient (e.g. too many advertisers). Stay reachable as a client and retry.
                        bleAdvertising = false
                        setMode(MeshState.Mode.RECEIVE_ONLY)
                        myToken = null
                        delay(ADVERTISE_RETRY_MS)
                        if (stackRunning && !receiveOnly) startAdvertising()
                    }
                }
            }
        }
    }

    private fun switchToReceiveOnly() {
        Log.i(TAG, "switching to receive-only")
        bleAdvertising = false
        receiveOnly = true
        myToken = null
        advertiser?.stop()
        server?.close()
        server = null
        setMode(MeshState.Mode.RECEIVE_ONLY)
    }

    // ---- discovery & scheduling ---------------------------------------------------------------

    private fun onScanResult(token: String?, device: BluetoothDevice) {
        if (!stackRunning) return
        val now = SystemClock.elapsedRealtime()
        val address = device.address
        val resolved = token ?: addressToken[address]
        if (resolved != null) {
            if (token != null) addressToken[address] = token
            tokenless.remove(address)
            if (resolved == myToken) return
            peers.onAdvertisementSeen(resolved, address, device, now)
        } else {
            // No scan response yet. Give it a moment before treating it as a token-less peer.
            val first = tokenless.getOrPut(address) { now }
            if (now - first < TOKENLESS_GRACE_MS) return
            peers.onAdvertisementSeen(null, address, device, now)
        }
        wake.trySend(Unit)
    }

    private suspend fun schedulerLoop() {
        while (scope.isActive && stackRunning) {
            withTimeoutOrNull(LOOP_INTERVAL_MS) { wake.receive() }
            val now = SystemClock.elapsedRealtime()
            publishNearby()
            peers.prune(now)
            if (tokenless.size > 256) tokenless.clear()
            if (addressToken.size > 256) addressToken.clear()

            if (!receiveOnly && myToken != null && now - tokenCreatedMs > MeshConfig.TOKEN_ROTATION_MS &&
                sessionJob?.isActive != true
            ) {
                startAdvertising()
            }
            if (now - scanStartedMs > SCAN_RESTART_MS) {
                // Some stacks silently stop delivering results on long-running scans.
                startScan()
            }
            if (sessionJob?.isActive != true) {
                val candidate = peers.pickCandidate(myToken, repository.contentVersion.value, now)
                if (candidate != null) sessionJob = scope.launch { runSession(candidate) }
            }
        }
    }

    private fun publishNearby() {
        val count = peers.nearbyCount(SystemClock.elapsedRealtime())
        state.update { if (it.nearbyCount == count) it else it.copy(nearbyCount = count) }
    }

    private suspend fun runSession(peer: PeerTracker.Peer<BluetoothDevice>) {
        val device = peer.device ?: return
        val wakeLock = (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "surechigai:sync")
        wakeLock.acquire(MeshConfig.SESSION_TIMEOUT_MS + 5_000)
        val connection = GattClientConnection(context, device)
        try {
            withTimeout(MeshConfig.SESSION_TIMEOUT_MS) {
                connection.connect()
                val stats = syncClient.run(connection.transport(), myToken)
                Log.i(
                    TAG,
                    "sync ok: sent=${stats.sentMessages}/${stats.sentAcks} " +
                        "received=${stats.received.newMessageIds.size}/${stats.received.newAckIds.size}",
                )
            }
            peers.onSynced(peer.token, device.address, repository.contentVersion.value, SystemClock.elapsedRealtime())
        } catch (e: Exception) {
            if (e is CancellationException && !scope.isActive) throw e
            Log.w(TAG, "sync with ${peer.key} failed: ${e.message}")
            peers.onFailed(peer, SystemClock.elapsedRealtime())
        } finally {
            withContext(NonCancellable) { connection.close() }
            if (wakeLock.isHeld) wakeLock.release()
            publishNearby()
        }
    }

    private companion object {
        const val TAG = "MeshEngine"
        const val LOOP_INTERVAL_MS = 5_000L
        const val SCAN_RETRY_MS = 30_000L
        const val ADVERTISE_RETRY_MS = 60_000L
        const val SCAN_RESTART_MS = 15 * 60_000L
        const val TOKENLESS_GRACE_MS = 10_000L
    }
}
