package io.github.surechigai.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

private const val NOT_BLOCKED = "authorId NOT IN (SELECT authorId FROM blocked_authors)"

@Dao
interface MessageDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(message: MessageEntity): Long

    @Query("SELECT * FROM messages WHERE id = :id")
    suspend fun get(id: String): MessageEntity?

    /** Callers must chunk [ids] (SQLite variable limit on old Android is 999). */
    @Query("SELECT id FROM messages WHERE id IN (:ids)")
    suspend fun existingIds(ids: List<String>): List<String>

    @Query(
        """SELECT id FROM messages
           WHERE createdAt > :cutoff AND hops < :maxHops
           ORDER BY createdAt DESC LIMIT :limit""",
    )
    suspend fun relayIds(cutoff: Long, maxHops: Int, limit: Int): List<String>

    @Query("SELECT * FROM messages WHERE id IN (:ids) AND createdAt > :cutoff AND hops < :maxHops")
    suspend fun relayable(ids: List<String>, cutoff: Long, maxHops: Int): List<MessageEntity>

    @Query(
        """SELECT m.*,
             (SELECT COUNT(*) FROM messages r WHERE r.parentId = m.id
                AND r.authorId NOT IN (SELECT authorId FROM blocked_authors)) AS replyCount,
             (CASE WHEN m.isMine THEN (SELECT COUNT(*) FROM acks a WHERE a.messageId = m.id) ELSE 0 END) AS ackCount
           FROM messages m
           WHERE m.type = 0 AND m.authorId NOT IN (SELECT authorId FROM blocked_authors)
             AND (m.receivedAt <= :anchor OR m.isMine = 1)
           ORDER BY m.receivedAt DESC, m.createdAt DESC
           LIMIT :limit""",
    )
    fun timeline(anchor: Long, limit: Int): Flow<List<MessageRow>>

    /** Posts that arrived after the timeline anchor ("N new posts" banner). */
    @Query(
        """SELECT COUNT(*) FROM messages
           WHERE type = 0 AND isMine = 0 AND receivedAt > :anchor AND $NOT_BLOCKED""",
    )
    fun countArrivedAfter(anchor: Long): Flow<Int>

    @Query(
        """SELECT COUNT(*) FROM messages
           WHERE type = 0 AND isMine = 0 AND receivedAt > :since AND $NOT_BLOCKED""",
    )
    suspend fun countUnseenPosts(since: Long): Int

    @Query(
        """SELECT m.*,
             (SELECT COUNT(*) FROM messages r WHERE r.parentId = m.id
                AND r.authorId NOT IN (SELECT authorId FROM blocked_authors)) AS replyCount,
             (CASE WHEN m.isMine THEN (SELECT COUNT(*) FROM acks a WHERE a.messageId = m.id) ELSE 0 END) AS ackCount
           FROM messages m WHERE m.id = :id""",
    )
    fun observe(id: String): Flow<MessageRow?>

    @Query(
        """SELECT m.*, 0 AS replyCount,
             (CASE WHEN m.isMine THEN (SELECT COUNT(*) FROM acks a WHERE a.messageId = m.id) ELSE 0 END) AS ackCount
           FROM messages m
           WHERE m.parentId = :parentId AND m.authorId NOT IN (SELECT authorId FROM blocked_authors)
           ORDER BY m.createdAt ASC, m.receivedAt ASC""",
    )
    fun observeReplies(parentId: String): Flow<List<MessageRow>>

    @Query("SELECT * FROM messages WHERE id IN (:ids)")
    suspend fun getAll(ids: List<String>): List<MessageEntity>

    @Query(
        """SELECT m.id AS id, m.notifiedMilestone AS notifiedMilestone,
             (SELECT COUNT(*) FROM acks a WHERE a.messageId = m.id) AS ackCount
           FROM messages m WHERE m.isMine = 1 AND m.id IN (:ids)""",
    )
    suspend fun ownAckCounts(ids: List<String>): List<MessageAckCount>

    @Query("UPDATE messages SET notifiedMilestone = :milestone WHERE id = :id")
    suspend fun setNotifiedMilestone(id: String, milestone: Int)

    /**
     * Collected users (QSL card style): one entry per non-self, non-blocked author with their
     * latest received nickname and maximum hop count among all received messages.
     * Uses correlated subquery for SQLite 3.8+ compatibility (minSdk 21).
     */
    @Query(
        """SELECT m.authorId AS authorId,
             (SELECT m2.nick FROM messages m2
               WHERE m2.authorId = m.authorId AND m2.isMine = 0
               ORDER BY m2.createdAt DESC, m2.receivedAt DESC, m2.id DESC
               LIMIT 1) AS nick,
             MAX(m.hops) AS maxHops,
             MAX(m.receivedAt) AS lastReceivedAt
           FROM messages m
           WHERE m.isMine = 0 AND m.$NOT_BLOCKED
           GROUP BY m.authorId
           ORDER BY lastReceivedAt DESC, maxHops DESC, m.authorId ASC""",
    )
    fun observeCollectedUsers(): Flow<List<CollectedUser>>

    /** Cheap fingerprint used to notice local changes. */
    @Query("SELECT COUNT(*) FROM messages")
    suspend fun count(): Int

    @Query("DELETE FROM messages")
    suspend fun deleteAll()
}

@Dao
interface AckDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(ack: AckEntity): Long

    @Query("SELECT ackId FROM acks WHERE ackId IN (:ids)")
    suspend fun existingIds(ids: List<String>): List<String>

    @Query("SELECT ackId FROM acks WHERE ackedAt > :cutoff ORDER BY ackedAt DESC LIMIT :limit")
    suspend fun relayIds(cutoff: Long, limit: Int): List<String>

    @Query("SELECT * FROM acks WHERE ackId IN (:ids) AND ackedAt > :cutoff")
    suspend fun relayable(ids: List<String>, cutoff: Long): List<AckEntity>

    @Query("SELECT COUNT(*) FROM acks WHERE messageId = :messageId")
    suspend fun countFor(messageId: String): Int

    @Query("SELECT messageId FROM acks WHERE ackId IN (:ackIds)")
    suspend fun messageIdsOf(ackIds: List<String>): List<String>

    @Query("SELECT COUNT(*) AS count, MIN(ackedAt) AS firstAckedAt, MAX(ackedAt) AS lastAckedAt FROM acks WHERE messageId = :messageId")
    fun observeStats(messageId: String): Flow<AckStats>

    @Query("DELETE FROM acks")
    suspend fun deleteAll()
}

@Dao
interface BlockDao {
    @Upsert
    suspend fun upsert(entity: BlockedAuthorEntity)

    @Query("DELETE FROM blocked_authors WHERE authorId = :authorId")
    suspend fun delete(authorId: String)

    @Query("SELECT * FROM blocked_authors ORDER BY blockedAt DESC")
    fun observeAll(): Flow<List<BlockedAuthorEntity>>

    @Query("SELECT authorId FROM blocked_authors")
    suspend fun allIds(): List<String>

    @Query("SELECT EXISTS(SELECT 1 FROM blocked_authors WHERE authorId = :authorId)")
    fun observeIsBlocked(authorId: String): Flow<Boolean>

    @Query("DELETE FROM blocked_authors")
    suspend fun deleteAll()
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM settings WHERE id = 0")
    suspend fun get(): SettingsEntity?

    @Query("SELECT * FROM settings WHERE id = 0")
    fun observe(): Flow<SettingsEntity?>

    @Upsert
    suspend fun upsert(settings: SettingsEntity)
}
