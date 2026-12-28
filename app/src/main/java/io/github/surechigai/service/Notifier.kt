package io.github.surechigai.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import io.github.surechigai.MainActivity
import io.github.surechigai.R
import io.github.surechigai.ble.MeshState
import io.github.surechigai.core.MeshConfig
import io.github.surechigai.data.MeshRepository
import io.github.surechigai.protocol.MessageRules
import io.github.surechigai.protocol.ReceiveResult
import io.github.surechigai.protocol.WireMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * All notifications (spec 7.3 / 10):
 * - status: quiet persistent notification of the foreground service
 * - new posts: one summary, never one per encounter
 * - replies to own posts: immediately, one per reply
 * - reach (acks): only at milestones, merged into one notification
 */
class Notifier(
    private val context: Context,
    private val repository: MeshRepository,
    private val scope: CoroutineScope,
) {
    private val manager = NotificationManagerCompat.from(context)
    private val events = Channel<ReceiveResult>(Channel.UNLIMITED)

    fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        fun channel(id: String, name: Int, desc: Int, importance: Int) =
            NotificationChannel(id, context.getString(name), importance).apply {
                description = context.getString(desc)
                setShowBadge(id != CHANNEL_STATUS)
            }
        nm.createNotificationChannels(
            listOf(
                channel(CHANNEL_STATUS, R.string.channel_status_name, R.string.channel_status_desc, NotificationManager.IMPORTANCE_LOW),
                channel(CHANNEL_POSTS, R.string.channel_posts_name, R.string.channel_posts_desc, NotificationManager.IMPORTANCE_DEFAULT),
                channel(CHANNEL_REPLIES, R.string.channel_replies_name, R.string.channel_replies_desc, NotificationManager.IMPORTANCE_HIGH),
                channel(CHANNEL_SPREAD, R.string.channel_spread_name, R.string.channel_spread_desc, NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    // ---- status --------------------------------------------------------------------------------

    fun statusNotification(state: MeshState): Notification {
        val res = context.resources
        val title = when (state.mode) {
            MeshState.Mode.HYBRID -> res.getString(R.string.notif_status_title_hybrid)
            MeshState.Mode.RECEIVE_ONLY -> res.getString(R.string.notif_status_title_receive_only)
            else -> res.getString(R.string.notif_status_title)
        }
        val text = when {
            state.mode == MeshState.Mode.BLUETOOTH_OFF -> res.getString(R.string.notif_status_bt_off)
            state.nearbyCount > 0 -> res.getQuantityString(R.plurals.notif_status_nearby, state.nearbyCount, state.nearbyCount)
            else -> res.getString(R.string.notif_status_nobody)
        }
        return NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.mint_dark))
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openIntent(null, REQUEST_STATUS))
            .build()
    }

    fun updateStatus(state: MeshState) = notify(ID_STATUS, statusNotification(state))

    // ---- receive events ------------------------------------------------------------------------

    fun startListening() {
        scope.launch { repository.received.collect { events.trySend(it) } }
        scope.launch {
            while (true) {
                var merged = events.receive()
                // Batch everything that arrives within the debounce window into one update.
                delay(MeshConfig.NOTIFICATION_DEBOUNCE_MS)
                while (true) merged += events.tryReceive().getOrNull() ?: break
                runCatching { handle(merged) }
            }
        }
    }

    private suspend fun handle(result: ReceiveResult) {
        val blocked = repository.blockedIds()
        val newMessages = repository.getMessages(result.newMessageIds)
            .filter { !it.isMine && it.authorId !in blocked }

        // Replies to own posts: notify each right away.
        val replies = newMessages.filter { it.type == WireMessage.TYPE_REPLY && it.parentId != null }
        if (replies.isNotEmpty()) {
            val ownParents = repository.getMessages(replies.mapNotNull { it.parentId }.distinct())
                .filter { it.isMine }.map { it.id }.toHashSet()
            for (reply in replies.filter { it.parentId in ownParents }) {
                val nick = reply.nick.ifBlank { context.getString(R.string.anonymous) }
                notify(
                    ("reply:" + reply.id).hashCode(),
                    NotificationCompat.Builder(context, CHANNEL_REPLIES)
                        .setSmallIcon(R.drawable.ic_notification)
                        .setColor(ContextCompat.getColor(context, R.color.coral))
                        .setContentTitle(context.getString(R.string.notif_reply_title, nick))
                        .setContentText(reply.body)
                        .setStyle(NotificationCompat.BigTextStyle().bigText(reply.body))
                        .setWhen(reply.receivedAt * 1000)
                        .setAutoCancel(true)
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                        .setContentIntent(openIntent(reply.parentId, reply.parentId.hashCode()))
                        .build(),
                )
            }
        }

        // New posts: a single summary. Skipped while the timeline is on screen (it shows a banner).
        if (newMessages.any { it.type == WireMessage.TYPE_POST } && !isAppInForeground()) {
            val unseen = repository.countUnseenPosts()
            if (unseen > 0) {
                notify(
                    ID_NEW_POSTS,
                    NotificationCompat.Builder(context, CHANNEL_POSTS)
                        .setSmallIcon(R.drawable.ic_notification)
                        .setColor(ContextCompat.getColor(context, R.color.mint_dark))
                        .setContentTitle(context.resources.getQuantityString(R.plurals.notif_new_posts, unseen, unseen))
                        .setContentText(context.getString(R.string.notif_new_posts_text))
                        .setNumber(unseen)
                        .setOnlyAlertOnce(true)
                        .setAutoCancel(true)
                        .setContentIntent(openIntent(null, REQUEST_POSTS))
                        .build(),
                )
            }
        }

        // Reach milestones of own posts.
        if (result.newAckIds.isNotEmpty()) {
            data class Reached(val id: String, val milestone: Int)
            val reached = repository.ownAckCountsForAcks(result.newAckIds).mapNotNull { row ->
                val milestone = MeshConfig.ACK_MILESTONES.lastOrNull { it <= row.ackCount } ?: return@mapNotNull null
                if (milestone <= row.notifiedMilestone) return@mapNotNull null
                repository.setNotifiedMilestone(row.id, milestone)
                Reached(row.id, milestone)
            }
            if (reached.isNotEmpty()) notifyReach(reached.map { it.id to it.milestone })
        }
    }

    private suspend fun notifyReach(reached: List<Pair<String, Int>>) {
        val bodies = repository.getMessages(reached.map { it.first }).associate { it.id to it.body }
        val res = context.resources
        val builder = NotificationCompat.Builder(context, CHANNEL_SPREAD)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.coral))
            .setAutoCancel(true)
        if (reached.size == 1) {
            val (id, milestone) = reached.single()
            val title = if (milestone == 1) {
                res.getString(R.string.notif_first_ack)
            } else {
                res.getQuantityString(R.plurals.notif_milestone, milestone, milestone)
            }
            val body = bodies[id].orEmpty()
            builder.setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(openIntent(id, REQUEST_SPREAD))
        } else {
            val style = NotificationCompat.InboxStyle()
            reached.forEach { (id, _) -> style.addLine(MessageRules.truncateCodePoints(bodies[id].orEmpty(), 40)) }
            builder.setContentTitle(res.getQuantityString(R.plurals.notif_spread_multiple, reached.size, reached.size))
                .setStyle(style)
                .setContentIntent(openIntent(null, REQUEST_SPREAD))
        }
        notify(ID_SPREAD, builder.build())
    }

    /** Called when the timeline becomes visible. */
    fun clearNewPosts() = manager.cancel(ID_NEW_POSTS)

    // ---- helpers -------------------------------------------------------------------------------

    private fun isAppInForeground(): Boolean =
        ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    private fun canNotify(): Boolean =
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            manager.areNotificationsEnabled()

    @SuppressLint("MissingPermission")
    private fun notify(id: Int, notification: Notification) {
        if (!canNotify()) return
        try {
            manager.notify(id, notification)
        } catch (_: SecurityException) {
        }
    }

    private fun openIntent(messageId: String?, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .apply { if (messageId != null) putExtra(MainActivity.EXTRA_MESSAGE_ID, messageId) }
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags = flags or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(context, requestCode, intent, flags)
    }

    suspend fun onTimelineOpened() = withContext(Dispatchers.Default) {
        clearNewPosts()
        repository.markTimelineOpened()
    }

    companion object {
        const val CHANNEL_STATUS = "status"
        const val CHANNEL_POSTS = "posts"
        const val CHANNEL_REPLIES = "replies"
        const val CHANNEL_SPREAD = "spread"

        const val ID_STATUS = 1
        private const val ID_NEW_POSTS = 2
        private const val ID_SPREAD = 3

        private const val REQUEST_STATUS = 100
        private const val REQUEST_POSTS = 101
        private const val REQUEST_SPREAD = 102
    }
}
