package io.github.surechigai.nan

import android.net.wifi.aware.DiscoverySession
import android.net.wifi.aware.PeerHandle
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import io.github.surechigai.protocol.FrameAssembler
import io.github.surechigai.protocol.FrameTransport
import io.github.surechigai.protocol.Packets
import io.github.surechigai.protocol.ProtocolException
import io.github.surechigai.protocol.SyncFrame
import io.github.surechigai.protocol.SyncServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Encapsulates Wi-Fi Aware (NAN) packet-based frame transport over [DiscoverySession.sendMessage].
 * Uses [Packets.encodeFrame] and [FrameAssembler] to safely chunk JSON frames into ~200B packets,
 * ensuring compatibility across all Android 8.0+ devices.
 */
@RequiresApi(Build.VERSION_CODES.O)
class NanTransport(
    private val scope: CoroutineScope,
    private val syncServer: SyncServer,
) {
    private val nextMessageId = AtomicInteger(1)

    // Per-peer assemblers for incoming frame streams
    private val peerAssemblers = ConcurrentHashMap<PeerHandle, FrameAssembler>()

    // Pending client requests waiting for server responses
    private val pendingResponses = ConcurrentHashMap<PeerHandle, CompletableDeferred<SyncFrame>>()

    /**
     * Called when raw bytes arrive from a peer over [DiscoverySessionCallback.onMessageReceived].
     */
    fun onRawPacketReceived(
        session: DiscoverySession,
        peerHandle: PeerHandle,
        packet: ByteArray,
    ) {
        val assembler = peerAssemblers.getOrPut(peerHandle) { FrameAssembler() }
        val result = try {
            assembler.accept(packet)
        } catch (e: Exception) {
            Log.w(TAG, "FrameAssembler error from $peerHandle: ${e.message}")
            return
        }

        val complete = result as? FrameAssembler.Result.Complete ?: return

        // A full frame payload was assembled
        val frame = try {
            Packets.decodeFrame(complete.payload)
        } catch (e: Exception) {
            Log.w(TAG, "failed to decode frame from peer $peerHandle: ${e.message}")
            return
        }

        // Check if this frame is a response to an active client request
        val deferred = pendingResponses[peerHandle]
        if (deferred != null && deferred.isActive && isResponse(frame.t)) {
            deferred.complete(frame)
            return
        }

        // Otherwise, this is an incoming request from the peer acting as client
        scope.launch {
            try {
                val (response, _) = syncServer.handle(frame)
                sendFrame(session, peerHandle, response)
            } catch (e: Exception) {
                Log.w(TAG, "syncServer.handle error: ${e.message}")
            }
        }
    }

    /**
     * Creates a [FrameTransport] to run a [io.github.surechigai.protocol.SyncClient] session with [peerHandle].
     */
    fun createClientTransport(
        session: DiscoverySession,
        peerHandle: PeerHandle,
        timeoutMs: Long = 10_000L,
    ): FrameTransport = FrameTransport { request ->
        val deferred = CompletableDeferred<SyncFrame>()
        pendingResponses[peerHandle] = deferred
        try {
            sendFrame(session, peerHandle, request)
            withTimeout(timeoutMs) {
                deferred.await()
            }
        } finally {
            pendingResponses.remove(peerHandle, deferred)
        }
    }

    /**
     * Chunks a [SyncFrame] and transmits each packet via [DiscoverySession.sendMessage].
     */
    suspend fun sendFrame(
        session: DiscoverySession,
        peerHandle: PeerHandle,
        frame: SyncFrame,
    ) {
        val packets = Packets.encodeFrame(frame, PACKET_MTU)
        for (packet in packets) {
            val id = nextMessageId.incrementAndGet()
            try {
                session.sendMessage(peerHandle, id, packet)
            } catch (e: Exception) {
                Log.w(TAG, "sendMessage error to $peerHandle: ${e.message}")
                throw ProtocolException("NAN send failed: ${e.message}")
            }
            // Small pause between chunks to avoid flooding NAN tx buffers
            if (packets.size > 1) {
                delay(INTER_PACKET_DELAY_MS)
            }
        }
    }

    fun onPeerLost(peerHandle: PeerHandle) {
        peerAssemblers.remove(peerHandle)
        val deferred = pendingResponses.remove(peerHandle)
        deferred?.cancel()
    }

    fun reset() {
        peerAssemblers.clear()
        pendingResponses.values.forEach { it.cancel() }
        pendingResponses.clear()
    }

    private fun isResponse(type: String): Boolean =
        type == SyncFrame.HELLO_OK || type == SyncFrame.PUSH_OK

    companion object {
        private const val TAG = "NanTransport"
        // 200 bytes per packet ensures safe headroom below the standard 255-byte limit
        private const val PACKET_MTU = 200
        private const val INTER_PACKET_DELAY_MS = 15L
    }
}
