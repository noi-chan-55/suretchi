package io.github.surechigai.core

import java.util.concurrent.TimeUnit

/**
 * Every tunable rule of the mesh lives here so it can be adjusted in one place.
 * None of these are exposed to users.
 */
object MeshConfig {
    /** Wire protocol version written to every message, ack and frame. */
    const val PROTOCOL_VERSION = 1

    /** Messages (and replies) are relayed only while `createdAt` is within this window. Spec: 7 days (may be tightened to 3). */
    val RELAY_WINDOW_SECONDS: Long = TimeUnit.DAYS.toSeconds(7)

    /** Acks are relayed while `ackedAt` is within the same window (spec: do not add another constant). */
    val ACK_RELAY_WINDOW_SECONDS: Long = RELAY_WINDOW_SECONDS

    /** A message whose stored hops reached this value is kept for reading but no longer forwarded. */
    const val MAX_HOPS = 100

    const val MAX_BODY_CHARS = 140
    const val MAX_BODY_BYTES = 600
    const val MAX_NICK_CHARS = 20
    const val MAX_SIG_CHARS = 512

    /** A received `createdAt` further in the future than this is replaced by the receive time. */
    val CLOCK_SKEW_TOLERANCE_SECONDS: Long = TimeUnit.MINUTES.toSeconds(10)

    /** Once a message has this many acks stored, further acks for it are ignored. */
    const val ACK_CAP_PER_MESSAGE = 1000

    /** Acks of own posts that trigger a notification. The first one is mandatory per spec. */
    val ACK_MILESTONES = intArrayOf(1, 10, 50, 100, 500, 1000)

    /** Newest-first caps on the ID inventories exchanged in the hello round. */
    const val MAX_INVENTORY_MESSAGE_IDS = 1000
    const val MAX_INVENTORY_ACK_IDS = 1000

    /** Per push round. */
    const val MAX_MESSAGES_PER_ROUND = 25
    const val MAX_ACKS_PER_ROUND = 200

    /** Hard upper bound of one decoded frame (protects against malicious peers). */
    const val MAX_FRAME_BYTES = 512 * 1024

    /** One GATT sync session must finish within this time. */
    const val SESSION_TIMEOUT_MS = 45_000L

    /** Re-sync with the same peer at most this often when nothing changed locally. */
    const val PEER_RESYNC_INTERVAL_MS = 10 * 60_000L

    /** If local content changed since the last sync with a peer, re-sync after at least this long. */
    const val PEER_CHANGED_RESYNC_MIN_MS = 20_000L

    /** The higher-token side starts a sync itself if the lower-token side has not done so by then. */
    const val PEER_INITIATE_FALLBACK_MS = 30_000L

    /** A peer counts as "nearby" if seen within this window. */
    const val NEARBY_WINDOW_MS = 60_000L

    /** Only peers seen this recently are candidates for a connection. */
    const val PEER_CONNECTABLE_WINDOW_MS = 15_000L

    /** Rotate the advertised random token this often (privacy). */
    const val TOKEN_ROTATION_MS = 30 * 60_000L

    /** New-post notifications are batched for this long. */
    const val NOTIFICATION_DEBOUNCE_MS = 3_000L
}
