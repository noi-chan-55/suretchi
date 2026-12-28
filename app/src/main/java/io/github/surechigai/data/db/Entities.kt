package io.github.surechigai.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Spec 4.3 `messages`. Time columns are UTC epoch seconds. */
@Entity(
    tableName = "messages",
    indices = [
        Index("parentId"),
        Index("receivedAt"),
        Index("createdAt"),
        Index("authorId"),
    ],
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val type: Int,
    val parentId: String?,
    val authorId: String,
    val nick: String,
    val body: String,
    val createdAt: Long,
    val hops: Int,
    /** Kept verbatim so it can be relayed once signing exists. */
    val sig: String,
    /** When this message arrived on this device. */
    val receivedAt: Long,
    val isMine: Boolean,
    /** Internal: highest ack milestone already notified (own posts only). */
    @ColumnInfo(defaultValue = "0") val notifiedMilestone: Int = 0,
)

/**
 * Spec 4.3 `acks`. Acks for other people's posts are stored too so they can be relayed;
 * only acks for own posts are counted.
 */
@Entity(
    tableName = "acks",
    indices = [
        Index(value = ["messageId", "receiverId"], unique = true),
        Index("ackedAt"),
    ],
)
data class AckEntity(
    @PrimaryKey val ackId: String,
    val messageId: String,
    val receiverId: String,
    val ackedAt: Long,
    val receivedAt: Long,
)

@Entity(tableName = "blocked_authors")
data class BlockedAuthorEntity(
    @PrimaryKey val authorId: String,
    val nick: String,
    val blockedAt: Long,
)

/** Spec 4.3 `settings` (internal state). Single row with id 0. */
@Entity(tableName = "settings")
data class SettingsEntity(
    @PrimaryKey val id: Int = 0,
    val nickname: String,
    val authorId: String,
    val receiverId: String,
    val onboardingDone: Boolean,
    /** Last time the timeline was opened; used to count unseen posts for the summary notification. */
    val lastOpenedAt: Long,
)

/** A message with the counts shown on cards. */
data class MessageRow(
    @Embedded val message: MessageEntity,
    val replyCount: Int,
    val ackCount: Int,
)

data class AckStats(
    val count: Int,
    val firstAckedAt: Long?,
    val lastAckedAt: Long?,
)

data class MessageAckCount(
    val id: String,
    val ackCount: Int,
    val notifiedMilestone: Int,
)

/** Summary of a collected peer derived from received messages (QSL card collection). */
data class CollectedUser(
    val authorId: String,
    val nick: String,
    val maxHops: Int,
    val lastReceivedAt: Long,
)
