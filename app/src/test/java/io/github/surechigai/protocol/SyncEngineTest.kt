package io.github.surechigai.protocol

import io.github.surechigai.core.MeshConfig
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * In-memory [SyncStore] with the same semantics as the Room repository: validation and
 * hops + 1 on receive, an ack for every new foreign message, the per-message ack cap.
 */
private class MemoryStore(val authorId: String, val receiverId: String) : SyncStore {
    val messages = LinkedHashMap<String, WireMessage>()
    val acks = LinkedHashMap<String, WireAck>()

    fun post(body: String, createdAt: Long, type: Int = WireMessage.TYPE_POST, parentId: String? = null): WireMessage {
        val m = WireMessage(
            id = MessageRules.newMessageId(),
            type = type,
            parentId = parentId,
            authorId = authorId,
            nick = "n-$authorId",
            body = body,
            createdAt = createdAt,
            hops = 0,
        )
        messages[m.id] = m
        return m
    }

    fun ackCountFor(id: String) = acks.values.count { it.messageId == id }

    override suspend fun inventory(now: Long) = Inventory(
        messages.values.filter { MessageRules.isRelayable(it.createdAt, it.hops, now) }
            .sortedByDescending { it.createdAt }.map { it.id }.take(MeshConfig.MAX_INVENTORY_MESSAGE_IDS),
        acks.values.filter { it.ackedAt > MessageRules.ackRelayCutoff(now) }
            .sortedByDescending { it.ackedAt }.map { it.ackId }.take(MeshConfig.MAX_INVENTORY_ACK_IDS),
    )

    override suspend fun unknownMessageIds(ids: List<String>) = ids.filter { it !in messages }
    override suspend fun unknownAckIds(ids: List<String>) = ids.filter { it !in acks }

    override suspend fun relayableMessages(ids: List<String>, now: Long) =
        ids.mapNotNull { messages[it] }.filter { MessageRules.isRelayable(it.createdAt, it.hops, now) }

    override suspend fun relayableAcks(ids: List<String>, now: Long) =
        ids.mapNotNull { acks[it] }.filter { it.ackedAt > MessageRules.ackRelayCutoff(now) }

    override suspend fun receive(messages: List<WireMessage>, acks: List<WireAck>, now: Long): ReceiveResult {
        val newM = ArrayList<String>()
        val newA = ArrayList<String>()
        val created = ArrayList<WireAck>()
        for (raw in messages) {
            val m = MessageRules.normalizeIncoming(raw, now) ?: continue
            if (m.id in this.messages) continue
            this.messages[m.id] = m
            newM += m.id
            if (m.authorId != authorId) {
                val ack = WireAck(ackId = MessageRules.ackIdFor(m.id, receiverId), messageId = m.id, receiverId = receiverId, ackedAt = now)
                if (this.acks.putIfAbsent(ack.ackId, ack) == null) created += ack
            }
        }
        for (raw in acks) {
            val a = MessageRules.normalizeIncomingAck(raw, now) ?: continue
            if (ackCountFor(a.messageId) >= MeshConfig.ACK_CAP_PER_MESSAGE) continue
            if (a.ackId in this.acks || this.acks.values.any { it.messageId == a.messageId && it.receiverId == a.receiverId }) continue
            this.acks[a.ackId] = a
            newA += a.ackId
        }
        return ReceiveResult(newM, newA, created)
    }
}

class SyncEngineTest {

    private var now = 1_800_000_000L
    private val clock = { now }

    private var exchanges = 0

    /** Runs a full session where [client] connects to [server], through packets and JSON. */
    private suspend fun sync(client: MemoryStore, server: MemoryStore, packetSize: Int = 182): SyncStats {
        val syncServer = SyncServer(server, clock)
        val transport = FrameTransport { request ->
            exchanges++
            val assembler = FrameAssembler()
            val req = Packets.encodeFrame(request, packetSize, packetSize + 3)
                .map { assembler.accept(it) }.last() as FrameAssembler.Result.Complete
            val (response, _) = syncServer.handle(Packets.decodeFrame(req.payload))
            val back = FrameAssembler()
            val res = Packets.encodeFrame(response, 512).map { back.accept(it) }.last() as FrameAssembler.Result.Complete
            Packets.decodeFrame(res.payload)
        }
        return SyncClient(client, clock).run(transport, myToken = "0000aaaa")
    }

    private fun device(n: Int) = MemoryStore(
        authorId = "%016x".format(n.toLong()),
        receiverId = "%016x".format(0x1000L + n),
    )

    @Test
    fun messagePropagatesAcrossThreeDevicesWithHops() = runTest {
        val a = device(1)
        val b = device(2)
        val c = device(3)
        val post = a.post("hello world", now)

        sync(b, a) // B connects to A
        assertEquals(1, b.messages[post.id]!!.hops)

        now += 600
        sync(b, c) // B meets C later; C receives a copy relayed by B
        assertEquals(2, c.messages[post.id]!!.hops)
        assertEquals(post.body, c.messages[post.id]!!.body)
        assertEquals(post.createdAt, c.messages[post.id]!!.createdAt)
    }

    @Test
    fun serverAcknowledgesPushedMessagesInSameSession() = runTest {
        val a = device(1)
        val b = device(2)
        val post = a.post("client pushes this", now)
        sync(a, b) // A is the client and pushes; B (server) acks in its reply
        assertTrue(post.id in b.messages)
        assertEquals(1, a.ackCountFor(post.id))
    }

    @Test
    fun syncIsBidirectional() = runTest {
        val a = device(1)
        val b = device(2)
        val fromA = a.post("from a", now)
        val fromB = b.post("from b", now)
        sync(a, b)
        assertTrue(fromB.id in a.messages)
        assertTrue(fromA.id in b.messages)
    }

    @Test
    fun acksTravelBackToTheAuthor() = runTest {
        val a = device(1)
        val b = device(2)
        val c = device(3)
        val post = a.post("count me", now)

        sync(b, a) // B receives the post and acknowledges it within the same session
        assertEquals(1, b.ackCountFor(post.id))
        assertEquals(1, a.ackCountFor(post.id))
        sync(c, b) // C gets the post (and B's ack), creates its own ack
        now += 60
        sync(a, c) // A meets C: receives C's ack
        assertEquals(2, a.ackCountFor(post.id))

        // Meeting again does not duplicate.
        now += 3600
        sync(a, b)
        sync(a, c)
        assertEquals(2, a.ackCountFor(post.id))
    }

    @Test
    fun secondSyncTransfersNothing() = runTest {
        val a = device(1)
        val b = device(2)
        repeat(5) { a.post("p$it", now - it) }
        sync(b, a)
        exchanges = 0
        val stats = sync(b, a)
        assertTrue(stats.received.isEmpty)
        assertEquals(0, stats.sentMessages)
        assertEquals(1, exchanges) // only the hello round
    }

    @Test
    fun messagesOlderThanRelayWindowAreNotForwarded() = runTest {
        val a = device(1)
        val b = device(2)
        val old = a.post("old", now - MeshConfig.RELAY_WINDOW_SECONDS - 1)
        val fresh = a.post("fresh", now - 10)
        sync(b, a)
        assertNull(b.messages[old.id])
        assertTrue(fresh.id in b.messages)
        // The author still has it for reading.
        assertTrue(old.id in a.messages)
    }

    @Test
    fun messageAtHopLimitIsStoredButNotForwarded() = runTest {
        val a = device(1)
        val b = device(2)
        val c = device(3)
        val near = a.post("near limit", now).copy(hops = MeshConfig.MAX_HOPS - 1)
        a.messages[near.id] = near

        sync(b, a)
        assertEquals(MeshConfig.MAX_HOPS, b.messages[near.id]!!.hops) // stored for reading
        sync(c, b)
        assertFalse(near.id in c.messages) // no longer relayed
    }

    @Test
    fun manyMessagesAreTransferredInSeveralRounds() = runTest {
        val a = device(1)
        val b = device(2)
        repeat(MeshConfig.MAX_MESSAGES_PER_ROUND * 3 + 7) { a.post("message number $it", now - it) }
        exchanges = 0
        sync(b, a, packetSize = 20)
        assertEquals(a.messages.keys, b.messages.keys)
        assertTrue(exchanges >= 4)
    }

    @Test
    fun repliesArriveBeforeParent() = runTest {
        val a = device(1)
        val b = device(2)
        val c = device(3)
        val parent = a.post("parent", now)
        sync(b, a)
        val reply = b.post("reply", now + 1, WireMessage.TYPE_REPLY, parent.id)
        // C receives the reply on its own first (e.g. relayed by someone who skipped the parent).
        c.receive(listOf(reply), emptyList(), now + 2)
        assertEquals(parent.id, c.messages[reply.id]!!.parentId)
        assertFalse(parent.id in c.messages)
        sync(c, b)
        assertTrue(parent.id in c.messages)
    }

    @Test
    fun serverRejectsUnknownFrameTypes() = runTest {
        val server = SyncServer(device(1), clock)
        assertEquals(SyncFrame.ERROR, server.handle(SyncFrame(t = "nope")).first.t)
    }

    @Test
    fun serverIgnoresMalformedIds() = runTest {
        val a = device(1)
        val server = SyncServer(a, clock)
        val (reply, _) = server.handle(SyncFrame(t = SyncFrame.HELLO, ids = listOf("garbage", "../../etc")))
        assertTrue(reply.want.isEmpty())
    }
}
