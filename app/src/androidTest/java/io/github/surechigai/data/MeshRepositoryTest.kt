package io.github.surechigai.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.surechigai.core.MeshConfig
import io.github.surechigai.data.db.AppDatabase
import io.github.surechigai.protocol.MessageRules
import io.github.surechigai.protocol.WireAck
import io.github.surechigai.protocol.WireMessage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the real SQL (Room) behind the repository. */
@RunWith(AndroidJUnit4::class)
class MeshRepositoryTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: MeshRepository
    private var now = 1_800_000_000L

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        repo = MeshRepository(db) { now }
    }

    @After
    fun tearDown() = db.close()

    private fun foreign(
        body: String = "hi",
        author: String = "aaaaaaaaaaaaaaaa",
        type: Int = 0,
        parentId: String? = null,
        hops: Int = 0,
        createdAt: Long = now - 10,
        id: String = MessageRules.newMessageId(),
    ) = WireMessage(id = id, type = type, parentId = parentId, authorId = author, nick = "them", body = body, createdAt = createdAt, hops = hops)

    @Test
    fun identityIsCreatedOnceAndPersisted() = runBlocking {
        val s1 = repo.settings()
        val s2 = MeshRepository(db) { now }.settings()
        assertEquals(s1.authorId, s2.authorId)
        assertEquals(s1.receiverId, s2.receiverId)
        assertTrue(s1.authorId != s1.receiverId)
    }

    @Test
    fun receiveStoresWithHopsPlusOneAndCreatesAck() = runBlocking {
        val m = foreign(hops = 2)
        val result = repo.receive(listOf(m), emptyList(), now)
        assertEquals(listOf(m.id), result.newMessageIds)
        assertEquals(1, result.createdAcks.size)

        val row = repo.observeMessage(m.id).first()!!
        assertEquals(3, row.message.hops)
        assertEquals(now, row.message.receivedAt)
        assertFalse(row.message.isMine)

        // Duplicate is ignored.
        assertTrue(repo.receive(listOf(m), emptyList(), now).isEmpty)
        val inv = repo.inventory(now)
        assertEquals(listOf(m.id), inv.messageIds)
        assertEquals(listOf(result.createdAcks.single().ackId), inv.ackIds)
    }

    @Test
    fun timelineAnchorHidesNewArrivalsUntilShown() = runBlocking {
        val anchor = now
        repo.receive(listOf(foreign(body = "old")), emptyList(), now)
        now += 5
        repo.receive(listOf(foreign(body = "new")), emptyList(), now)
        repo.post("mine")

        val visible = repo.timeline(anchor, 100).first().map { it.message.body }
        assertEquals(listOf("mine", "old"), visible)
        assertEquals(1, repo.countArrivedAfter(anchor).first())
        assertEquals(3, repo.timeline(now, 100).first().size)
    }

    @Test
    fun timelineCountsRepliesAndOwnAcks() = runBlocking {
        val posted = repo.post("count me") as MeshRepository.PostResult.Posted
        repo.receive(
            listOf(foreign(type = 1, parentId = posted.id, body = "reply")),
            listOf(
                WireAck(ackId = MessageRules.newMessageId(), messageId = posted.id, receiverId = "1111111111111111", ackedAt = now + 60),
                WireAck(ackId = MessageRules.newMessageId(), messageId = posted.id, receiverId = "2222222222222222", ackedAt = now + 120),
                // Same receiver again with another ackId: deduplicated by (messageId, receiverId).
                WireAck(ackId = MessageRules.newMessageId(), messageId = posted.id, receiverId = "2222222222222222", ackedAt = now + 130),
            ),
            now,
        )
        val row = repo.timeline(now, 10).first().single()
        assertEquals(1, row.replyCount)
        assertEquals(2, row.ackCount)
        val stats = repo.observeAckStats(posted.id).first()
        assertEquals(2, stats.count)
        assertEquals(now + 60, stats.firstAckedAt)
        assertEquals(now + 120, stats.lastAckedAt)
        // Replies are listed in the thread, not on the timeline.
        assertEquals(listOf("reply"), repo.observeReplies(posted.id).first().map { it.message.body })
    }

    @Test
    fun orphanReplyIsKeptUntilParentArrives() = runBlocking {
        val parentId = MessageRules.newMessageId()
        repo.receive(listOf(foreign(type = 1, parentId = parentId, body = "early reply")), emptyList(), now)
        assertEquals(1, repo.observeReplies(parentId).first().size)
        repo.receive(listOf(foreign(id = parentId, body = "parent")), emptyList(), now + 1)
        assertEquals(1, repo.timeline(now + 1, 10).first().single().replyCount)
    }

    @Test
    fun blockingHidesButKeepsRelaying() = runBlocking {
        val m = foreign(author = "bbbbbbbbbbbbbbbb")
        repo.receive(listOf(m), emptyList(), now)
        repo.block(m.authorId, m.nick)
        assertTrue(repo.timeline(now, 10).first().isEmpty())
        assertTrue(m.id in repo.inventory(now).messageIds) // still relayed
        assertEquals(1, repo.observeBlocked().first().size)
        repo.unblock(m.authorId)
        assertEquals(1, repo.timeline(now, 10).first().size) // comes back immediately
    }

    @Test
    fun relayRulesApplyInSql() = runBlocking {
        val old = foreign(createdAt = now - MeshConfig.RELAY_WINDOW_SECONDS - 5)
        val maxed = foreign(hops = MeshConfig.MAX_HOPS - 1) // stored as MAX_HOPS
        val fresh = foreign()
        repo.receive(listOf(old, maxed, fresh), emptyList(), now)
        val inv = repo.inventory(now)
        assertEquals(listOf(fresh.id), inv.messageIds)
        assertEquals(listOf(fresh.id), repo.relayableMessages(listOf(old.id, maxed.id, fresh.id), now).map { it.id })
        // All three are readable.
        assertEquals(3, repo.timeline(now, 10).first().size)
    }

    @Test
    fun ackCapStopsCounting() = runBlocking {
        val posted = repo.post("popular") as MeshRepository.PostResult.Posted
        val acks = (0 until MeshConfig.ACK_CAP_PER_MESSAGE + 10).map {
            WireAck(ackId = MessageRules.newMessageId(), messageId = posted.id, receiverId = "%016x".format(it.toLong()), ackedAt = now)
        }
        acks.chunked(200).forEach { repo.receive(emptyList(), it, now) }
        assertEquals(MeshConfig.ACK_CAP_PER_MESSAGE, repo.observeAckStats(posted.id).first().count)
    }

    @Test
    fun repostCreatesNewMessage() = runBlocking {
        val posted = repo.post("again") as MeshRepository.PostResult.Posted
        now += MeshConfig.RELAY_WINDOW_SECONDS + 1
        assertTrue(repo.inventory(now).messageIds.isEmpty())
        val again = repo.repost(posted.id) as MeshRepository.PostResult.Posted
        assertTrue(again.id != posted.id)
        assertEquals(listOf(again.id), repo.inventory(now).messageIds)
    }

    @Test
    fun invalidLocalPostIsRejected() = runBlocking {
        assertTrue(repo.post("   ") is MeshRepository.PostResult.Invalid)
        assertTrue(repo.post("x".repeat(141)) is MeshRepository.PostResult.Invalid)
    }

    @Test
    fun deleteAllKeepsIdentity() = runBlocking {
        val id = repo.settings().authorId
        repo.post("bye")
        repo.receive(listOf(foreign()), emptyList(), now)
        repo.block("cccccccccccccccc", "x")
        repo.deleteAllData()
        assertTrue(repo.timeline(now, 10).first().isEmpty())
        assertTrue(repo.observeBlocked().first().isEmpty())
        assertEquals(id, repo.settings().authorId)
    }

    @Test
    fun largeIdListsAreChunkedForOldSqlite() = runBlocking {
        val ids = (0 until 1500).map { MessageRules.newMessageId() }
        assertEquals(1500, repo.unknownMessageIds(ids).size)
        assertNotNull(repo.relayableMessages(ids, now))
    }
}
