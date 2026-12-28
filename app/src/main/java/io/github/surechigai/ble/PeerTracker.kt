package io.github.surechigai.ble

import io.github.surechigai.core.MeshConfig

/**
 * Remembers who is around and decides whom to connect to next.
 *
 * Peers are keyed by the random token in their advertisement. Devices that cannot advertise
 * (receive-only) are only known by the address they connect from.
 *
 * Connection policy:
 * - First encounter: the side with the smaller token connects, so two phones do not dial
 *   each other at the same time. If that does not happen within
 *   [MeshConfig.PEER_INITIATE_FALLBACK_MS], the other side connects too.
 * - A receive-only device always connects (nobody can see it).
 * - Afterwards, re-sync when local content changed (not more often than
 *   [MeshConfig.PEER_CHANGED_RESYNC_MIN_MS]) or every [MeshConfig.PEER_RESYNC_INTERVAL_MS].
 *
 * Not thread-safe; call from a single coroutine context.
 *
 * @param D handle used to connect (a BluetoothDevice in production).
 */
class PeerTracker<D : Any> {

    class Peer<D : Any>(val key: String, val token: String?) {
        var device: D? = null
        var firstSeenMs = 0L
        var lastSeenMs = 0L
        var lastSyncMs = 0L
        var versionAtSync = -1L
        var failures = 0
        var backoffUntilMs = 0L
    }

    private val peers = HashMap<String, Peer<D>>()

    private fun keyFor(token: String?, address: String) = token ?: "addr:$address"

    fun onAdvertisementSeen(token: String?, address: String, device: D, nowMs: Long) {
        val key = keyFor(token, address)
        val peer = peers.getOrPut(key) { Peer(key, token) }
        if (nowMs - peer.lastSeenMs > MeshConfig.NEARBY_WINDOW_MS * 2) {
            // A new encounter after being apart for a while.
            peer.firstSeenMs = nowMs
            peer.failures = 0
            peer.backoffUntilMs = 0
        }
        peer.device = device
        peer.lastSeenMs = nowMs
    }

    /** Records a completed sync, regardless of which side initiated it. */
    fun onSynced(token: String?, address: String, contentVersion: Long, nowMs: Long) {
        val key = keyFor(token, address)
        val peer = peers.getOrPut(key) { Peer<D>(key, token).also { it.firstSeenMs = nowMs } }
        peer.lastSeenMs = nowMs
        peer.lastSyncMs = nowMs
        peer.versionAtSync = contentVersion
        peer.failures = 0
        peer.backoffUntilMs = 0
    }

    fun onFailed(peer: Peer<D>, nowMs: Long) {
        peer.failures++
        val delay = (5_000L shl (peer.failures - 1).coerceAtMost(6)).coerceAtMost(5 * 60_000L)
        peer.backoffUntilMs = nowMs + delay
    }

    fun nearbyCount(nowMs: Long): Int = peers.values.count { nowMs - it.lastSeenMs <= MeshConfig.NEARBY_WINDOW_MS }

    fun pickCandidate(myToken: String?, contentVersion: Long, nowMs: Long): Peer<D>? =
        peers.values
            .filter { it.device != null && nowMs - it.lastSeenMs <= MeshConfig.PEER_CONNECTABLE_WINDOW_MS }
            .filter { nowMs >= it.backoffUntilMs }
            .filter { shouldSync(it, myToken, contentVersion, nowMs) }
            .minByOrNull { it.lastSyncMs }

    private fun shouldSync(peer: Peer<D>, myToken: String?, contentVersion: Long, nowMs: Long): Boolean {
        if (peer.lastSyncMs == 0L) {
            if (myToken == null || peer.token == null) return true
            if (myToken < peer.token) return true
            return nowMs - peer.firstSeenMs >= MeshConfig.PEER_INITIATE_FALLBACK_MS
        }
        val since = nowMs - peer.lastSyncMs
        if (since >= MeshConfig.PEER_RESYNC_INTERVAL_MS) return true
        return contentVersion != peer.versionAtSync && since >= MeshConfig.PEER_CHANGED_RESYNC_MIN_MS
    }

    /** Drops peers not seen for a long time. */
    fun prune(nowMs: Long) {
        peers.values.removeAll { nowMs - it.lastSeenMs > MeshConfig.PEER_RESYNC_INTERVAL_MS * 3 }
    }

    fun clear() = peers.clear()
}
