package io.github.surechigai.protocol

import io.github.surechigai.core.MeshConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageRulesTest {

    private val now = 1_800_000_000L

    private fun msg(
        id: String = "0f8fad5b-d9cb-469f-a165-70867728950e",
        type: Int = 0,
        parentId: String? = null,
        authorId: String = "0123456789abcdef",
        nick: String = "nick",
        body: String = "hello",
        createdAt: Long = now - 60,
        hops: Int = 0,
        ver: Int = 1,
    ) = WireMessage(ver, id, type, parentId, authorId, nick, body, createdAt, "", hops)

    @Test
    fun incomingIncrementsHops() {
        assertEquals(1, MessageRules.normalizeIncoming(msg(hops = 0), now)!!.hops)
        assertEquals(8, MessageRules.normalizeIncoming(msg(hops = 7), now)!!.hops)
    }

    @Test
    fun futureCreatedAtIsReplacedByReceiveTime() {
        val farFuture = MessageRules.normalizeIncoming(msg(createdAt = now + 3600), now)!!
        assertEquals(now, farFuture.createdAt)
        // Small skew within tolerance is kept.
        val slight = MessageRules.normalizeIncoming(msg(createdAt = now + 60), now)!!
        assertEquals(now + 60, slight.createdAt)
    }

    @Test
    fun idsAreNormalisedToLowercase() {
        val n = MessageRules.normalizeIncoming(
            msg(id = "0F8FAD5B-D9CB-469F-A165-70867728950E", authorId = "0123456789ABCDEF"),
            now,
        )!!
        assertEquals("0f8fad5b-d9cb-469f-a165-70867728950e", n.id)
        assertEquals("0123456789abcdef", n.authorId)
    }

    @Test
    fun invalidMessagesAreDropped() {
        assertNull(MessageRules.normalizeIncoming(msg(id = "not-a-uuid"), now))
        assertNull(MessageRules.normalizeIncoming(msg(authorId = "short"), now))
        assertNull(MessageRules.normalizeIncoming(msg(type = 2), now))
        assertNull(MessageRules.normalizeIncoming(msg(type = 1, parentId = null), now))
        assertNull(MessageRules.normalizeIncoming(msg(body = "   "), now))
        assertNull(MessageRules.normalizeIncoming(msg(body = "a".repeat(141)), now))
        assertNull(MessageRules.normalizeIncoming(msg(body = "bad\u0000char"), now))
        assertNull(MessageRules.normalizeIncoming(msg(nick = "x".repeat(21)), now))
        assertNull(MessageRules.normalizeIncoming(msg(nick = "line\nbreak"), now))
        assertNull(MessageRules.normalizeIncoming(msg(createdAt = 0), now))
        assertNull(MessageRules.normalizeIncoming(msg(hops = -1), now))
        assertNull(MessageRules.normalizeIncoming(msg(ver = MeshConfig.PROTOCOL_VERSION + 1), now))
    }

    @Test
    fun postsNeverCarryParentId() {
        val n = MessageRules.normalizeIncoming(msg(type = 0, parentId = "0f8fad5b-d9cb-469f-a165-70867728950f"), now)!!
        assertNull(n.parentId)
    }

    @Test
    fun repliesKeepParentId() {
        val parent = "7c9e6679-7425-40de-944b-e07fc1f90ae7"
        val n = MessageRules.normalizeIncoming(msg(type = 1, parentId = parent), now)!!
        assertEquals(parent, n.parentId)
    }

    @Test
    fun bodyLimitCountsCodePointsNotUtf16Units() {
        val emoji140 = "😀".repeat(140) // 280 UTF-16 units, 560 UTF-8 bytes
        assertTrue(MessageRules.isValidBody(emoji140))
        assertFalse(MessageRules.isValidBody(emoji140 + "😀"))
        assertTrue(MessageRules.isValidBody("あ".repeat(140)))
        assertTrue(MessageRules.isValidBody("line1\nline2"))
    }

    @Test
    fun truncateDoesNotSplitSurrogates() {
        val s = "a😀b😀c"
        assertEquals("a😀", MessageRules.truncateCodePoints(s, 2))
        assertEquals(s, MessageRules.truncateCodePoints(s, 10))
    }

    @Test
    fun relayWindowAndHopLimit() {
        val sevenDays = MeshConfig.RELAY_WINDOW_SECONDS
        assertTrue(MessageRules.isRelayable(now - sevenDays + 1, 0, now))
        assertFalse(MessageRules.isRelayable(now - sevenDays, 0, now))
        assertTrue(MessageRules.isRelayable(now, MeshConfig.MAX_HOPS - 1, now))
        assertFalse(MessageRules.isRelayable(now, MeshConfig.MAX_HOPS, now))
    }

    @Test
    fun ackIdIsDeterministicPerReceiver() {
        val m = "0f8fad5b-d9cb-469f-a165-70867728950e"
        assertEquals(MessageRules.ackIdFor(m, "0123456789abcdef"), MessageRules.ackIdFor(m, "0123456789abcdef"))
        assertNotEquals(MessageRules.ackIdFor(m, "0123456789abcdef"), MessageRules.ackIdFor(m, "fedcba9876543210"))
        assertNotNull(MessageRules.normalizeUuid(MessageRules.ackIdFor(m, "0123456789abcdef")))
    }

    @Test
    fun incomingAckValidation() {
        val ack = WireAck(
            ackId = "0f8fad5b-d9cb-469f-a165-70867728950e",
            messageId = "7c9e6679-7425-40de-944b-e07fc1f90ae7",
            receiverId = "0123456789abcdef",
            ackedAt = now + 99_999,
        )
        assertEquals(now, MessageRules.normalizeIncomingAck(ack, now)!!.ackedAt)
        assertNull(MessageRules.normalizeIncomingAck(ack.copy(receiverId = "zz"), now))
        assertNull(MessageRules.normalizeIncomingAck(ack.copy(ackedAt = -5), now))
    }

    @Test
    fun deviceIdsAndTokensHaveExpectedShape() {
        repeat(20) {
            assertNotNull(MessageRules.normalizeDeviceId(MessageRules.newDeviceId()))
            assertTrue(Regex("^[0-9a-f]{8}$").matches(MessageRules.newToken()))
        }
    }

    @Test
    fun signingPayloadExcludesHopsAndSig() {
        val a = msg(hops = 1)
        val b = a.copy(hops = 9, sig = "abc")
        assertEquals(MessageRules.signingPayload(a).toList(), MessageRules.signingPayload(b).toList())
        assertNotEquals(
            MessageRules.signingPayload(a).toList(),
            MessageRules.signingPayload(a.copy(body = "other")).toList(),
        )
    }
}
