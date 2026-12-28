package io.github.surechigai.nan

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.aware.AttachCallback
import android.net.wifi.aware.DiscoverySession
import android.net.wifi.aware.DiscoverySessionCallback
import android.net.wifi.aware.PeerHandle
import android.net.wifi.aware.PublishConfig
import android.net.wifi.aware.PublishDiscoverySession
import android.net.wifi.aware.SubscribeConfig
import android.net.wifi.aware.SubscribeDiscoverySession
import android.net.wifi.aware.WifiAwareManager
import android.net.wifi.aware.WifiAwareSession
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import io.github.surechigai.core.MeshConfig
import io.github.surechigai.data.MeshRepository
import io.github.surechigai.protocol.SyncClient
import io.github.surechigai.protocol.SyncServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages Wi-Fi Aware (NAN) publish, subscribe, and sync session scheduling.
 * Operates alongside BLE GATT to establish the HYBRID mesh transport.
 */
@RequiresApi(Build.VERSION_CODES.O)
@SuppressLint("MissingPermission")
class NanManager(
    private val context: Context,
    private val repository: MeshRepository,
    private val scope: CoroutineScope,
    private val onStateChanged: (Boolean) -> Unit,
) {
    private val awareManager = context.getSystemService(Context.WIFI_AWARE_SERVICE) as? WifiAwareManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val clock = { repository.now() }
    private val syncServer = SyncServer(repository, clock)
    private val syncClient = SyncClient(repository, clock)
    private val transport = NanTransport(scope, syncServer)

    private var awareSession: WifiAwareSession? = null
    private var publishSession: PublishDiscoverySession? = null
    private var subscribeSession: SubscribeDiscoverySession? = null

    private var running = false
    private var syncJob: Job? = null

    // Track peer sync timestamps to prevent rapid-fire redundant syncs
    private val peerSyncTimestamps = ConcurrentHashMap<Int, Long>()

    val isRunning: Boolean get() = running && awareSession != null

    fun start() {
        if (running) return
        if (!WifiAwareCompat.canUse(context)) {
            Log.i(TAG, "Wi-Fi Aware not available or missing permissions, staying in BLE-only mode")
            return
        }
        val manager = awareManager ?: return
        running = true
        Log.i(TAG, "Starting Wi-Fi Aware attach...")

        try {
            manager.attach(object : AttachCallback() {
                override fun onAttached(session: WifiAwareSession) {
                    if (!running) {
                        session.close()
                        return
                    }
                    Log.i(TAG, "Wi-Fi Aware attached successfully")
                    awareSession = session
                    startPublishAndSubscribe(session)
                    onStateChanged(true)
                }

                override fun onAttachFailed() {
                    Log.w(TAG, "Wi-Fi Aware attach failed")
                    awareSession = null
                    running = false
                    onStateChanged(false)
                }
            }, mainHandler)
        } catch (e: Exception) {
            Log.e(TAG, "Exception attaching to Wi-Fi Aware: ${e.message}")
            running = false
            onStateChanged(false)
        }
    }

    fun stop() {
        if (!running && awareSession == null) return
        running = false
        syncJob?.cancel()
        syncJob = null
        transport.reset()
        peerSyncTimestamps.clear()

        try {
            publishSession?.close()
        } catch (_: Exception) {}
        publishSession = null

        try {
            subscribeSession?.close()
        } catch (_: Exception) {}
        subscribeSession = null

        try {
            awareSession?.close()
        } catch (_: Exception) {}
        awareSession = null

        Log.i(TAG, "Wi-Fi Aware stopped")
        onStateChanged(false)
    }

    private fun startPublishAndSubscribe(session: WifiAwareSession) {
        val pubConfig = PublishConfig.Builder()
            .setServiceName(SERVICE_NAME)
            .setPublishType(PublishConfig.PUBLISH_TYPE_UNSOLICITED)
            .build()

        val pubCallback = object : DiscoverySessionCallback() {
            override fun onPublishStarted(session: PublishDiscoverySession) {
                Log.d(TAG, "NAN publish started")
                publishSession = session
            }

            override fun onMessageReceived(peerHandle: PeerHandle, message: ByteArray) {
                publishSession?.let { transport.onRawPacketReceived(it, peerHandle, message) }
            }

            override fun onSessionTerminated() {
                publishSession = null
            }
        }

        try {
            session.publish(pubConfig, pubCallback, mainHandler)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to publish NAN service: ${e.message}")
        }

        val subConfig = SubscribeConfig.Builder()
            .setServiceName(SERVICE_NAME)
            .setSubscribeType(SubscribeConfig.SUBSCRIBE_TYPE_PASSIVE)
            .build()

        val subCallback = object : DiscoverySessionCallback() {
            override fun onSubscribeStarted(session: SubscribeDiscoverySession) {
                Log.d(TAG, "NAN subscribe started")
                subscribeSession = session
            }

            override fun onServiceDiscovered(peerHandle: PeerHandle, serviceSpecificInfo: ByteArray?, matchFilter: MutableList<ByteArray>?) {
                Log.i(TAG, "NAN service discovered from peer $peerHandle")
                onPeerDiscovered(peerHandle)
            }

            override fun onMessageReceived(peerHandle: PeerHandle, message: ByteArray) {
                subscribeSession?.let { transport.onRawPacketReceived(it, peerHandle, message) }
            }

            override fun onSessionTerminated() {
                subscribeSession = null
            }
        }

        try {
            session.subscribe(subConfig, subCallback, mainHandler)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to subscribe NAN service: ${e.message}")
        }
    }

    private fun onPeerDiscovered(peerHandle: PeerHandle) {
        if (!running) return
        val now = SystemClock.elapsedRealtime()
        val peerId = peerHandle.hashCode()
        val lastSynced = peerSyncTimestamps[peerId] ?: 0L

        // Respect cooldown between consecutive syncs with the same NAN peer
        if (now - lastSynced < NAN_PEER_COOLDOWN_MS) {
            return
        }

        if (syncJob?.isActive == true) {
            // Already syncing with a peer, wait for next discovery cycle
            return
        }

        val session = subscribeSession ?: return
        syncJob = scope.launch {
            runPeerSync(session, peerHandle)
        }
    }

    private suspend fun runPeerSync(session: DiscoverySession, peerHandle: PeerHandle) {
        val peerId = peerHandle.hashCode()
        Log.i(TAG, "Starting NAN sync session with peer $peerHandle")
        val clientTransport = transport.createClientTransport(session, peerHandle, timeoutMs = NAN_SESSION_TIMEOUT_MS)

        try {
            withTimeout(NAN_SESSION_TIMEOUT_MS) {
                val stats = syncClient.run(clientTransport, myToken = null)
                Log.i(
                    TAG,
                    "NAN sync succeeded with $peerHandle: sent=${stats.sentMessages}/${stats.sentAcks} " +
                        "received=${stats.received.newMessageIds.size}/${stats.received.newAckIds.size}",
                )
                peerSyncTimestamps[peerId] = SystemClock.elapsedRealtime()
            }
        } catch (e: Exception) {
            if (e is CancellationException && !scope.isActive) throw e
            Log.w(TAG, "NAN sync with $peerHandle failed: ${e.message}")
            // Shorter cooldown on failure to retry later
            peerSyncTimestamps[peerId] = SystemClock.elapsedRealtime() - (NAN_PEER_COOLDOWN_MS - NAN_RETRY_BACKOFF_MS)
        } finally {
            transport.onPeerLost(peerHandle)
        }
    }

    companion object {
        private const val TAG = "NanManager"
        private const val SERVICE_NAME = "surechigai_mesh"
        private const val NAN_PEER_COOLDOWN_MS = 25_000L
        private const val NAN_RETRY_BACKOFF_MS = 10_000L
        private const val NAN_SESSION_TIMEOUT_MS = 12_000L
    }
}
