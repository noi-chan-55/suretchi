package io.github.surechigai.protocol

import io.github.surechigai.core.MeshConfig

/** IDs this device is currently willing to relay, newest first. */
data class Inventory(val messageIds: List<String>, val ackIds: List<String>)

/** What a receive call actually stored. */
data class ReceiveResult(
    val newMessageIds: List<String> = emptyList(),
    val newAckIds: List<String> = emptyList(),
    /** Acks this device created for [newMessageIds]; sent back within the same session. */
    val createdAcks: List<WireAck> = emptyList(),
) {
    val isEmpty: Boolean get() = newMessageIds.isEmpty() && newAckIds.isEmpty()
    operator fun plus(other: ReceiveResult) = ReceiveResult(
        newMessageIds + other.newMessageIds,
        newAckIds + other.newAckIds,
        createdAcks + other.createdAcks,
    )
}

/** Storage operations the sync protocol needs. Implemented by the Room repository and by test fakes. */
interface SyncStore {
    suspend fun inventory(now: Long): Inventory

    /** Returns the subset of [ids] that this store does not have at all. */
    suspend fun unknownMessageIds(ids: List<String>): List<String>
    suspend fun unknownAckIds(ids: List<String>): List<String>

    /** Returns stored messages among [ids] that are still relayable. Hops are sent as stored. */
    suspend fun relayableMessages(ids: List<String>, now: Long): List<WireMessage>
    suspend fun relayableAcks(ids: List<String>, now: Long): List<WireAck>

    /** Validates, normalises (hops + 1, clock clamp) and stores; creates acks for new messages. */
    suspend fun receive(messages: List<WireMessage>, acks: List<WireAck>, now: Long): ReceiveResult
}

/** Sends one request frame and returns the peer's response frame. */
fun interface FrameTransport {
    suspend fun exchange(request: SyncFrame): SyncFrame
}

class ProtocolException(message: String) : Exception(message)

data class SyncStats(val sentMessages: Int, val sentAcks: Int, val received: ReceiveResult)

private fun List<String>.sanitizedIds(limit: Int): List<String> =
    asSequence().mapNotNull { MessageRules.normalizeUuid(it) }.distinct().take(limit).toList()

/**
 * Client side (the GATT central) of the exchange (spec 3.3):
 * 1. hello: both sides send the IDs they relay and learn what the other lacks.
 * 2. push rounds: client pushes what the server wants and pulls what it wants, in batches.
 */
class SyncClient(
    private val store: SyncStore,
    private val clock: () -> Long,
) {
    suspend fun run(transport: FrameTransport, myToken: String?): SyncStats {
        val inventory = store.inventory(clock())
        val hello = transport.exchange(
            SyncFrame(t = SyncFrame.HELLO, tok = myToken, ids = inventory.messageIds, ackIds = inventory.ackIds),
        )
        if (hello.t != SyncFrame.HELLO_OK) throw ProtocolException("unexpected ${hello.t}")
        if (hello.ver < 1) throw ProtocolException("bad version ${hello.ver}")

        val myIds = inventory.messageIds.toHashSet()
        val myAckIds = inventory.ackIds.toHashSet()
        val toSend = ArrayDeque(hello.want.sanitizedIds(MeshConfig.MAX_INVENTORY_MESSAGE_IDS).filter { it in myIds })
        val toSendAcks = ArrayDeque(hello.wantAcks.sanitizedIds(MeshConfig.MAX_INVENTORY_ACK_IDS).filter { it in myAckIds })
        val toFetch = ArrayDeque(store.unknownMessageIds(hello.ids.sanitizedIds(MeshConfig.MAX_INVENTORY_MESSAGE_IDS)))
        val toFetchAcks = ArrayDeque(store.unknownAckIds(hello.ackIds.sanitizedIds(MeshConfig.MAX_INVENTORY_ACK_IDS)))

        var sentMessages = 0
        var sentAcks = 0
        var received = ReceiveResult()
        while (toSend.isNotEmpty() || toSendAcks.isNotEmpty() || toFetch.isNotEmpty() || toFetchAcks.isNotEmpty()) {
            val now = clock()
            val outMessages = store.relayableMessages(toSend.takeBatch(MeshConfig.MAX_MESSAGES_PER_ROUND), now)
            val outAcks = store.relayableAcks(toSendAcks.takeBatch(MeshConfig.MAX_ACKS_PER_ROUND), now)
            val want = toFetch.takeBatch(MeshConfig.MAX_MESSAGES_PER_ROUND)
            val wantAcks = toFetchAcks.takeBatch(MeshConfig.MAX_ACKS_PER_ROUND)
            if (outMessages.isEmpty() && outAcks.isEmpty() && want.isEmpty() && wantAcks.isEmpty()) continue
            val pushedIds = outMessages.mapTo(HashSet()) { it.id }

            val reply = transport.exchange(
                SyncFrame(t = SyncFrame.PUSH, messages = outMessages, acks = outAcks, want = want, wantAcks = wantAcks),
            )
            if (reply.t != SyncFrame.PUSH_OK) throw ProtocolException("unexpected ${reply.t}")
            sentMessages += outMessages.size
            sentAcks += outAcks.size
            // Only accept what we asked for, plus the server's acks for what we just pushed.
            val wantSet = want.toHashSet()
            val wantAckSet = wantAcks.toHashSet()
            val result = store.receive(
                reply.messages.filter { MessageRules.normalizeUuid(it.id) in wantSet },
                reply.acks.filter {
                    MessageRules.normalizeUuid(it.ackId) in wantAckSet || MessageRules.normalizeUuid(it.messageId) in pushedIds
                },
                clock(),
            )
            received += result
            // Acknowledge what we just received right away, so a direct encounter is counted
            // by the author without waiting for the next meeting (spec 7.1).
            result.createdAcks.forEach { toSendAcks.addLast(it.ackId) }
        }
        return SyncStats(sentMessages, sentAcks, received)
    }

    private fun ArrayDeque<String>.takeBatch(n: Int): List<String> {
        val out = ArrayList<String>(minOf(n, size))
        while (out.size < n && isNotEmpty()) out += removeFirst()
        return out
    }
}

/** Server side (the GATT peripheral). Stateless: every request is answered from storage. */
class SyncServer(
    private val store: SyncStore,
    private val clock: () -> Long,
) {
    suspend fun handle(request: SyncFrame): Pair<SyncFrame, ReceiveResult> {
        if (request.ver < 1) return SyncFrame(t = SyncFrame.ERROR) to ReceiveResult()
        return when (request.t) {
            SyncFrame.HELLO -> {
                val inventory = store.inventory(clock())
                val want = store.unknownMessageIds(request.ids.sanitizedIds(MeshConfig.MAX_INVENTORY_MESSAGE_IDS))
                val wantAcks = store.unknownAckIds(request.ackIds.sanitizedIds(MeshConfig.MAX_INVENTORY_ACK_IDS))
                SyncFrame(
                    t = SyncFrame.HELLO_OK,
                    ids = inventory.messageIds,
                    ackIds = inventory.ackIds,
                    want = want,
                    wantAcks = wantAcks,
                ) to ReceiveResult()
            }
            SyncFrame.PUSH -> {
                val now = clock()
                val result = store.receive(
                    request.messages.take(MeshConfig.MAX_MESSAGES_PER_ROUND),
                    request.acks.take(MeshConfig.MAX_ACKS_PER_ROUND),
                    now,
                )
                val messages = store.relayableMessages(request.want.sanitizedIds(MeshConfig.MAX_MESSAGES_PER_ROUND), now)
                // Requested acks plus acks for the messages just received from the client.
                val acks = store.relayableAcks(request.wantAcks.sanitizedIds(MeshConfig.MAX_ACKS_PER_ROUND), now) +
                    result.createdAcks
                SyncFrame(t = SyncFrame.PUSH_OK, messages = messages, acks = acks.distinctBy { it.ackId }) to result
            }
            else -> SyncFrame(t = SyncFrame.ERROR) to ReceiveResult()
        }
    }
}
