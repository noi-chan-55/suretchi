package io.github.surechigai.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.surechigai.R
import io.github.surechigai.data.db.MessageRow
import io.github.surechigai.protocol.MessageRules
import io.github.surechigai.ui.format.DateTimeFormats
import io.github.surechigai.ui.theme.AppTheme

@Composable
fun displayNick(nick: String): String = nick.ifBlank { stringResource(R.string.anonymous) }

/**
 * Timeline card (spec 8.2): nickname, body, absolute time, "arrived after N hops", reply count,
 * and for own posts the number of people who received it.
 */
@Composable
fun MessageCard(
    row: MessageRow,
    formats: DateTimeFormats,
    nowSeconds: Long,
    modifier: Modifier = Modifier,
    maxBodyLines: Int = Int.MAX_VALUE,
    onClick: (() -> Unit)? = null,
    showReplies: Boolean = true,
    action: @Composable (() -> Unit)? = null,
) {
    val m = row.message
    val colors = AppTheme.colors
    StitchedCard(
        modifier = modifier.fillMaxWidth(),
        stitchColor = if (m.isMine) colors.stitchCoral else colors.stitchMint,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UserNickWithTag(
                    nick = m.nick,
                    authorId = m.authorId,
                    isMine = m.isMine,
                )
                if (m.isMine) {
                    Spacer(Modifier.width(8.dp))
                    val relaying = MessageRules.isRelayable(m.createdAt, m.hops, nowSeconds)
                    StitchChip(
                        text = stringResource(if (relaying) R.string.card_mine_spreading else R.string.card_mine_ended),
                        color = if (relaying) colors.chipCoral else colors.inkSoft,
                    )
                }
            }
            if (action != null) {
                Spacer(Modifier.width(8.dp))
                action()
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            m.body,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = maxBodyLines,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(10.dp))
        val meta = buildList {
            add(formats.dateTime(m.createdAt))
            if (!m.isMine && m.hops > 0) add(pluralStringResource(R.plurals.card_hops, m.hops, m.hops))
        }.joinToString(stringResource(R.string.card_separator))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                meta,
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkSoft,
                modifier = Modifier.weight(1f),
            )
            if (showReplies && row.replyCount > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Email, contentDescription = null, tint = colors.stitchMint, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        pluralStringResource(R.plurals.card_replies, row.replyCount, row.replyCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSoft,
                    )
                }
            }
        }
        if (m.isMine && row.ackCount > 0) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Favorite, contentDescription = null, tint = colors.stitchCoral, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    pluralStringResource(R.plurals.card_acks, row.ackCount, row.ackCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
        }
    }
}
