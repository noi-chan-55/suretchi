package io.github.surechigai.data

import androidx.room.withTransaction
import io.github.surechigai.core.MeshConfig
import io.github.surechigai.data.db.AckEntity
import io.github.surechigai.data.db.AckStats
import io.github.surechigai.data.db.AppDatabase
import io.github.surechigai.data.db.BlockedAuthorEntity
import io.github.surechigai.data.db.CollectedUser
import io.github.surechigai.data.db.MessageEntity
import io.github.surechigai.data.db.MessageRow
import io.github.surechigai.data.db.SettingsEntity
import io.github.surechigai.protocol.Inventory
import io.github.surechigai.protocol.MessageRules
import io.github.surechigai.protocol.ReceiveResult
import io.github.surechigai.protocol.SyncStore
import io.github.surechigai.protocol.WireAck
import io.github.surechigai.protocol.WireMessage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** SQLite on Android 5-10 allows at most 999 bound variables per statement. */
private const val SQL_CHUNK = 500

private suspend fun <T> List<String>.chunkedQuery(block: suspend (List<String>) -> List<T>): List<T> =
    if (isEmpty()) emptyList() else chunked(SQL_CHUNK).flatMap { block(it) }

/**
 * Single source of truth for messages, acks, blocks and identity.
 * Also implements [SyncStore] so the BLE layer can sync directly against the database.
 */
class MeshRepository(
    private val db: AppDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() / 1000 },
) : SyncStore {

    sealed interface PostResult {
        data class Posted(val id: String) : PostResult
        data object Invalid : PostResult
    }

    private val messageDao = db.messages()
    private val ackDao = db.acks()
    private val blocks = db.blocks()
    private val settingsDao = db.settings()
    private val settingsMutex = Mutex()

    @Volatile
    private var cachedSettings: SettingsEntity? = null

    private val _received = MutableSharedFlow<ReceiveResult>(extraBufferCapacity = 64)

    /** Emits after every receive that stored something new (used for notifications). */
    val received: SharedFlow<ReceiveResult> = _received.asSharedFlow()

    private val _contentVersion = MutableStateFlow(0L)

    /** Increments whenever relayable content changes locally (new post or newly received data). */
    val contentVersion: StateFlow<Long> = _contentVersion.asStateFlow()

    fun now(): Long = clock()

    // ---- identity & settings -------------------------------------------------------------

    /** Returns settings, creating the identity (random authorId / receiverId) on first use. */
    suspend fun settings(): SettingsEntity {
        cachedSettings?.let { return it }
        return settingsMutex.withLock {
            cachedSettings ?: (
                settingsDao.get() ?: SettingsEntity(
                    nickname = "",
                    authorId = MessageRules.newDeviceId(),
                    receiverId = MessageRules.newDeviceId(),
                    onboardingDone = false,
                    lastOpenedAt = clock(),
                ).also { settingsDao.upsert(it) }
                ).also { cachedSettings = it }
        }
    }

    fun observeSettings(): Flow<SettingsEntity?> = settingsDao.observe()

    private suspend fun updateSettings(transform: (SettingsEntity) -> SettingsEntity) {
        settings()
        settingsMutex.withLock {
            val updated = transform(cachedSettings ?: settingsDao.get()!!)
            settingsDao.upsert(updated)
            cachedSettings = updated
        }
    }

    suspend fun completeOnboarding(nickname: String) =
        updateSettings { it.copy(nickname = sanitizeNickname(nickname), onboardingDone = true) }

    suspend fun setNickname(nickname: String) =
        updateSettings { it.copy(nickname = sanitizeNickname(nickname)) }

    suspend fun markTimelineOpened() = updateSettings { it.copy(lastOpenedAt = clock()) }

    private fun sanitizeNickname(input: String): String =
        MessageRules.truncateCodePoints(MessageRules.cleanNickname(input), MeshConfig.MAX_NICK_CHARS)
            .filterNot { Character.isISOControl(it) }

    // ---- local actions ---------------------------------------------------------------------

    suspend fun post(body: String): PostResult = insertOwn(body, WireMessage.TYPE_POST, null)

    suspend fun reply(parentId: String, body: String): PostResult =
        insertOwn(body, WireMessage.TYPE_REPLY, parentId)

    /** "Send it out again": a fresh message with a new ID and timestamp. */
    suspend fun repost(id: String): PostResult {
        val original = messageDao.get(id) ?: return PostResult.Invalid
        if (!original.isMine) return PostResult.Invalid
        return insertOwn(original.body, original.type, original.parentId)
    }

    private suspend fun insertOwn(rawBody: String, type: Int, parentId: String?): PostResult {
        val body = MessageRules.cleanBody(rawBody)
        if (!MessageRules.isValidBody(body)) return PostResult.Invalid
        val s = settings()
        val now = clock()
        val entity = MessageEntity(
            id = MessageRules.newMessageId(),
            type = type,
            parentId = parentId,
            authorId = s.authorId,
            nick = s.nickname,
            body = body,
            createdAt = now,
            hops = 0,
            sig = "",
            receivedAt = now,
            isMine = true,
        )
        messageDao.insertIgnore(entity)
        _contentVersion.update { it + 1 }
        return PostResult.Posted(entity.id)
    }

    suspend fun block(authorId: String, nick: String) {
        if (authorId == settings().authorId) return
        blocks.upsert(BlockedAuthorEntity(authorId, nick, clock()))
    }

    suspend fun unblock(authorId: String) = blocks.delete(authorId)

    /** Deletes messages, acks and the block list. Identity and nickname are kept. */
    suspend fun deleteAllData() {
        db.withTransaction {
            messageDao.deleteAll()
            ackDao.deleteAll()
            blocks.deleteAll()
        }
        _contentVersion.update { it + 1 }
    }

    // ---- queries for UI --------------------------------------------------------------------

    fun timeline(anchor: Long, limit: Int): Flow<List<MessageRow>> = messageDao.timeline(anchor, limit)
    fun countArrivedAfter(anchor: Long): Flow<Int> = messageDao.countArrivedAfter(anchor)
    fun observeMessage(id: String): Flow<MessageRow?> = messageDao.observe(id)
    fun observeReplies(parentId: String): Flow<List<MessageRow>> = messageDao.observeReplies(parentId)
    fun observeAckStats(messageId: String): Flow<AckStats> = ackDao.observeStats(messageId)
    fun observeBlocked(): Flow<List<BlockedAuthorEntity>> = blocks.observeAll()
    fun observeIsBlocked(authorId: String): Flow<Boolean> = blocks.observeIsBlocked(authorId)
    fun observeCollectedUsers(): Flow<List<CollectedUser>> = messageDao.observeCollectedUsers()

    suspend fun countUnseenPosts(): Int = messageDao.countUnseenPosts(settings().lastOpenedAt)
    suspend fun getMessages(ids: List<String>): List<MessageEntity> = ids.chunkedQuery { messageDao.getAll(it) }
    suspend fun blockedIds(): Set<String> = blocks.allIds().toHashSet()

    /** Own messages touched by [ackIds], with their current ack counts. */
    suspend fun ownAckCountsForAcks(ackIds: List<String>) =
        ackIds.chunkedQuery { ackDao.messageIdsOf(it) }.distinct()
            .chunkedQuery { messageDao.ownAckCounts(it) }

    suspend fun setNotifiedMilestone(id: String, milestone: Int) = messageDao.setNotifiedMilestone(id, milestone)

    // ---- SyncStore ---------------------------------------------------------------------------

    override suspend fun inventory(now: Long): Inventory = Inventory(
        messageIds = messageDao.relayIds(MessageRules.relayCutoff(now), MeshConfig.MAX_HOPS, MeshConfig.MAX_INVENTORY_MESSAGE_IDS),
        ackIds = ackDao.relayIds(MessageRules.ackRelayCutoff(now), MeshConfig.MAX_INVENTORY_ACK_IDS),
    )

    override suspend fun unknownMessageIds(ids: List<String>): List<String> {
        val known = ids.chunkedQuery { messageDao.existingIds(it) }.toHashSet()
        return ids.filter { it !in known }
    }

    override suspend fun unknownAckIds(ids: List<String>): List<String> {
        val known = ids.chunkedQuery { ackDao.existingIds(it) }.toHashSet()
        return ids.filter { it !in known }
    }

    override suspend fun relayableMessages(ids: List<String>, now: Long): List<WireMessage> =
        ids.chunkedQuery { messageDao.relayable(it, MessageRules.relayCutoff(now), MeshConfig.MAX_HOPS) }
            .map { it.toWire() }

    override suspend fun relayableAcks(ids: List<String>, now: Long): List<WireAck> =
        ids.chunkedQuery { ackDao.relayable(it, MessageRules.ackRelayCutoff(now)) }
            .map { WireAck(ackId = it.ackId, messageId = it.messageId, receiverId = it.receiverId, ackedAt = it.ackedAt) }

    override suspend fun receive(messages: List<WireMessage>, acks: List<WireAck>, now: Long): ReceiveResult {
        if (messages.isEmpty() && acks.isEmpty()) return ReceiveResult()
        val me = settings()
        val newMessageIds = ArrayList<String>()
        val newAckIds = ArrayList<String>()
        val createdAcks = ArrayList<WireAck>()
        db.withTransaction {
            for (raw in messages) {
                val msg = MessageRules.normalizeIncoming(raw, now) ?: continue
                val isMine = msg.authorId == me.authorId
                val inserted = messageDao.insertIgnore(msg.toEntity(receivedAt = now, isMine = isMine)) != -1L
                if (!inserted) continue
                newMessageIds += msg.id
                if (!isMine) {
                    // Spec 3.3-4: acknowledge every newly received message.
                    val ack = AckEntity(
                        ackId = MessageRules.ackIdFor(msg.id, me.receiverId),
                        messageId = msg.id,
                        receiverId = me.receiverId,
                        ackedAt = now,
                        receivedAt = now,
                    )
                    if (ackDao.insertIgnore(ack) != -1L) {
                        createdAcks += WireAck(ackId = ack.ackId, messageId = ack.messageId, receiverId = ack.receiverId, ackedAt = ack.ackedAt)
                    }
                }
            }
            for (raw in acks) {
                val ack = MessageRules.normalizeIncomingAck(raw, now) ?: continue
                if (ackDao.countFor(ack.messageId) >= MeshConfig.ACK_CAP_PER_MESSAGE) continue
                val inserted = ackDao.insertIgnore(
                    AckEntity(ack.ackId, ack.messageId, ack.receiverId, ack.ackedAt, receivedAt = now),
                ) != -1L
                if (inserted) newAckIds += ack.ackId
            }
        }
        val result = ReceiveResult(newMessageIds, newAckIds, createdAcks)
        if (!result.isEmpty) {
            _contentVersion.update { it + 1 }
            _received.tryEmit(result)
        }
        return result
    }
}

private fun MessageEntity.toWire() = WireMessage(
    id = id,
    type = type,
    parentId = parentId,
    authorId = authorId,
    nick = nick,
    body = body,
    createdAt = createdAt,
    sig = sig,
    hops = hops,
)

private fun WireMessage.toEntity(receivedAt: Long, isMine: Boolean) = MessageEntity(
    id = id,
    type = type,
    parentId = parentId,
    authorId = authorId,
    nick = nick,
    body = body,
    createdAt = createdAt,
    hops = hops,
    sig = sig,
    receivedAt = receivedAt,
    isMine = isMine,
)
