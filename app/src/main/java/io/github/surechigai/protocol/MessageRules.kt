package io.github.surechigai.protocol

import io.github.surechigai.core.MeshConfig
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID

/** Validation and normalisation rules shared by local posting and remote receiving. */
object MessageRules {

    private val UUID_REGEX = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
    private val DEVICE_ID_REGEX = Regex("^[0-9a-f]{16}$")
    private val secureRandom = SecureRandom()

    fun newMessageId(): String = UUID.randomUUID().toString()

    /** 8 random bytes as lowercase hex (authorId / receiverId). */
    fun newDeviceId(): String {
        val bytes = ByteArray(8)
        secureRandom.nextBytes(bytes)
        return bytes.toHex()
    }

    /** 4 random bytes as lowercase hex, advertised so peers can tell devices apart. */
    fun newToken(): String {
        val bytes = ByteArray(4)
        secureRandom.nextBytes(bytes)
        return bytes.toHex()
    }

    /**
     * Ack IDs are derived from (messageId, receiverId) so that the same receiver always produces
     * the same ack, even after wiping local data. This keeps inventories free of duplicates.
     */
    fun ackIdFor(messageId: String, receiverId: String): String =
        UUID.nameUUIDFromBytes("$messageId:$receiverId".toByteArray(StandardCharsets.UTF_8)).toString()

    fun normalizeUuid(value: String?): String? {
        val v = value?.trim()?.lowercase(Locale.ROOT) ?: return null
        return if (UUID_REGEX.matches(v)) v else null
    }

    fun normalizeDeviceId(value: String?): String? {
        val v = value?.trim()?.lowercase(Locale.ROOT) ?: return null
        return if (DEVICE_ID_REGEX.matches(v)) v else null
    }

    fun codePointLength(text: String): Int = text.codePointCount(0, text.length)

    fun utf8Length(text: String): Int = text.toByteArray(StandardCharsets.UTF_8).size

    /** Control characters other than line feed are rejected in bodies; none at all in nicknames. */
    private fun hasForbiddenControlChars(text: String, allowNewline: Boolean): Boolean =
        text.any { c ->
            (Character.isISOControl(c) && !(allowNewline && c == '\n')) ||
                c == ' ' || c == ' '
        }

    /** Normalises line endings and trims surrounding whitespace of user input. */
    fun cleanBody(input: String): String =
        input.replace("\r\n", "\n").replace('\r', '\n').trim()

    fun cleanNickname(input: String): String =
        input.replace(Regex("\\s+"), " ").trim()

    fun isValidBody(body: String): Boolean =
        body.isNotBlank() &&
            codePointLength(body) <= MeshConfig.MAX_BODY_CHARS &&
            utf8Length(body) <= MeshConfig.MAX_BODY_BYTES &&
            !hasForbiddenControlChars(body, allowNewline = true)

    fun isValidNickname(nick: String): Boolean =
        codePointLength(nick) <= MeshConfig.MAX_NICK_CHARS &&
            !hasForbiddenControlChars(nick, allowNewline = false)

    /** Truncates to at most [maxCodePoints] code points without splitting surrogate pairs. */
    fun truncateCodePoints(text: String, maxCodePoints: Int): String {
        if (codePointLength(text) <= maxCodePoints) return text
        val end = text.offsetByCodePoints(0, maxCodePoints)
        return text.substring(0, end)
    }

    /**
     * Validates a message received from a peer and prepares it for storage:
     * hops is incremented, and a `createdAt` too far in the future is replaced by [now].
     * Returns null if the message must be dropped.
     */
    fun normalizeIncoming(msg: WireMessage, now: Long): WireMessage? {
        if (msg.ver < 1 || msg.ver > MeshConfig.PROTOCOL_VERSION) return null
        val id = normalizeUuid(msg.id) ?: return null
        val authorId = normalizeDeviceId(msg.authorId) ?: return null
        val parentId = when (msg.type) {
            WireMessage.TYPE_POST -> null
            WireMessage.TYPE_REPLY -> normalizeUuid(msg.parentId) ?: return null
            else -> return null
        }
        if (parentId == id) return null
        if (!isValidNickname(msg.nick)) return null
        if (!isValidBody(msg.body)) return null
        if (msg.sig.length > MeshConfig.MAX_SIG_CHARS) return null
        if (msg.createdAt <= 0) return null
        if (msg.hops < 0 || msg.hops >= Int.MAX_VALUE - 1) return null
        val createdAt =
            if (msg.createdAt > now + MeshConfig.CLOCK_SKEW_TOLERANCE_SECONDS) now else msg.createdAt
        return msg.copy(
            id = id,
            authorId = authorId,
            parentId = parentId,
            createdAt = createdAt,
            hops = msg.hops + 1,
        )
    }

    fun normalizeIncomingAck(ack: WireAck, now: Long): WireAck? {
        if (ack.ver < 1 || ack.ver > MeshConfig.PROTOCOL_VERSION) return null
        val ackId = normalizeUuid(ack.ackId) ?: return null
        val messageId = normalizeUuid(ack.messageId) ?: return null
        val receiverId = normalizeDeviceId(ack.receiverId) ?: return null
        if (ack.ackedAt <= 0) return null
        val ackedAt = if (ack.ackedAt > now + MeshConfig.CLOCK_SKEW_TOLERANCE_SECONDS) now else ack.ackedAt
        return ack.copy(ackId = ackId, messageId = messageId, receiverId = receiverId, ackedAt = ackedAt)
    }

    fun relayCutoff(now: Long): Long = now - MeshConfig.RELAY_WINDOW_SECONDS

    fun ackRelayCutoff(now: Long): Long = now - MeshConfig.ACK_RELAY_WINDOW_SECONDS

    /** Spec 5: relay while `createdAt > now - 7 days` and `hops < MAX_HOPS`. */
    fun isRelayable(createdAt: Long, hops: Int, now: Long): Boolean =
        createdAt > relayCutoff(now) && hops < MeshConfig.MAX_HOPS

    /** Epoch second at which a message stops being relayed. */
    fun relayEndsAt(createdAt: Long): Long = createdAt + MeshConfig.RELAY_WINDOW_SECONDS

    /**
     * Canonical bytes covered by a future signature: every field above `hops`, in spec order,
     * excluding `sig` itself. Kept here so that the format is fixed from v1.
     */
    fun signingPayload(msg: WireMessage): ByteArray =
        listOf(
            msg.ver.toString(), msg.id, msg.type.toString(), msg.parentId.orEmpty(),
            msg.authorId, msg.nick, msg.body, msg.createdAt.toString(),
        ).joinToString("\u001f").toByteArray(StandardCharsets.UTF_8)

    private const val HEX = "0123456789abcdef"

    private fun ByteArray.toHex(): String {
        val sb = StringBuilder(size * 2)
        for (b in this) {
            val v = b.toInt() and 0xff
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0f])
        }
        return sb.toString()
    }
}
