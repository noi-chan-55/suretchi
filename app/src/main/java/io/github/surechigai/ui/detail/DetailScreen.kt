package io.github.surechigai.ui.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.surechigai.ui.components.stitched
import io.github.surechigai.R
import io.github.surechigai.core.MeshConfig
import io.github.surechigai.data.db.AckStats
import io.github.surechigai.data.db.MessageRow
import io.github.surechigai.protocol.MessageRules
import io.github.surechigai.protocol.WireMessage
import io.github.surechigai.ui.components.MessageCard
import io.github.surechigai.ui.components.MintHeader
import io.github.surechigai.ui.components.StitchChip
import io.github.surechigai.ui.components.UserNickWithTag
import io.github.surechigai.ui.components.StitchedCard
import io.github.surechigai.ui.components.displayNick
import io.github.surechigai.ui.components.polkaDots
import io.github.surechigai.ui.format.DateTimeFormats
import io.github.surechigai.ui.format.elapsedAfterPosting
import io.github.surechigai.ui.format.rememberDateTimeFormats
import io.github.surechigai.ui.nav.appViewModel
import io.github.surechigai.ui.nav.rememberNowSeconds
import io.github.surechigai.ui.theme.AppTheme
import kotlinx.coroutines.launch

private data class BlockTarget(val authorId: String, val nick: String, val isMainAuthor: Boolean)

/** Post detail with its reply thread (spec 8.4). */
@Composable
fun DetailScreen(messageId: String, onBack: () -> Unit) {
    val vm = appViewModel(key = "detail-$messageId") { DetailViewModel(it, messageId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val replies by vm.replies.collectAsStateWithLifecycle()
    val ackStats by vm.ackStats.collectAsStateWithLifecycle()
    val formats = rememberDateTimeFormats()
    val now = rememberNowSeconds()
    val colors = AppTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    var menuOpen by remember { mutableStateOf(false) }
    var blockTarget by remember { mutableStateOf<BlockTarget?>(null) }
    var confirmRepost by remember { mutableStateOf(false) }
    var showSpreadPopup by remember { mutableStateOf(false) }

    val loaded = state as? DetailState.Loaded

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .polkaDots(colors.dot),
    ) {
        Column(Modifier.fillMaxSize()) {
            MintHeader(
                title = stringResource(R.string.detail_title),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                actions = {
                    if (loaded != null && !loaded.row.message.isMine && !loaded.blocked) {
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.cd_more))
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.detail_menu_block)) },
                                    onClick = {
                                        menuOpen = false
                                        val m = loaded.row.message
                                        blockTarget = BlockTarget(m.authorId, m.nick, isMainAuthor = true)
                                    },
                                )
                            }
                        }
                    }
                },
            )

            when (val s = state) {
                DetailState.Loading -> Spacer(Modifier.weight(1f))
                DetailState.NotFound -> CenterNote(stringResource(R.string.detail_not_found), Modifier.weight(1f))
                is DetailState.Loaded -> if (s.blocked) {
                    CenterNote(stringResource(R.string.detail_blocked), Modifier.weight(1f))
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item(key = "main") {
                            MessageCard(
                                row = s.row,
                                formats = formats,
                                nowSeconds = now,
                                showReplies = false,
                                action = if (s.row.message.isMine) {
                                    {
                                        Box {
                                            Box(
                                                modifier = Modifier
                                                    .size(28.dp)
                                                    .clip(CircleShape)
                                                    .background(colors.chipCoral.copy(alpha = 0.5f))
                                                    .clickable { showSpreadPopup = !showSpreadPopup },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Info,
                                                    contentDescription = stringResource(R.string.cd_spread_info),
                                                    tint = Color.White,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                            if (showSpreadPopup) {
                                                Popup(
                                                    alignment = Alignment.TopEnd,
                                                    offset = IntOffset(0, with(LocalDensity.current) { 34.dp.roundToPx() }),
                                                    onDismissRequest = { showSpreadPopup = false },
                                                    properties = PopupProperties(focusable = true, dismissOnClickOutside = true),
                                                ) {
                                                    SpreadBalloon(
                                                        row = s.row,
                                                        stats = ackStats,
                                                        formats = formats,
                                                        now = now,
                                                        onRepost = {
                                                            showSpreadPopup = false
                                                            confirmRepost = true
                                                        },
                                                        onClose = { showSpreadPopup = false },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else null,
                            )
                        }
                        if (!s.row.message.isMine) {
                            item(key = "received") {
                                Text(
                                    stringResource(R.string.detail_received_at, formats.dateTime(s.row.message.receivedAt)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkSoft,
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                )
                            }
                        }
                        item(key = "replies-header") {
                            Text(
                                if (replies.isEmpty()) {
                                    stringResource(R.string.replies_empty)
                                } else {
                                    pluralStringResource(R.plurals.replies_header, replies.size, replies.size)
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = if (replies.isEmpty()) colors.inkSoft else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 8.dp, top = 8.dp),
                            )
                        }
                        items(replies, key = { it.message.id }) { reply ->
                            ReplyItem(
                                row = reply,
                                formats = formats,
                                onBlock = {
                                    blockTarget = BlockTarget(reply.message.authorId, reply.message.nick, isMainAuthor = false)
                                },
                            )
                        }
                    }
                    if (s.row.message.type == WireMessage.TYPE_POST) {
                        ReplyBar(
                            onSend = { body ->
                                val ok = vm.reply(body)
                                if (ok) listState.animateScrollToItem(listState.layoutInfo.totalItemsCount.coerceAtLeast(1) - 1)
                                ok
                            },
                        )
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 72.dp))
    }

    blockTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { blockTarget = null },
            title = { Text(stringResource(R.string.block_dialog_title)) },
            text = { Text(stringResource(R.string.block_dialog_message)) },
            confirmButton = {
                TextButton(onClick = {
                    blockTarget = null
                    scope.launch {
                        vm.block(target.authorId, target.nick)
                        if (target.isMainAuthor) onBack()
                    }
                }) { Text(stringResource(R.string.block_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { blockTarget = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    if (confirmRepost) {
        AlertDialog(
            onDismissRequest = { confirmRepost = false },
            title = { Text(stringResource(R.string.repost_dialog_title)) },
            text = { Text(stringResource(R.string.repost_dialog_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRepost = false
                    scope.launch {
                        if (vm.repost()) snackbar.showSnackbar(context.getString(R.string.repost_done))
                    }
                }) { Text(stringResource(R.string.detail_repost)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRepost = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

/** Reach information balloon for own posts (spec 7.2). Counts are lower bounds. */
@Composable
private fun SpreadBalloon(
    row: MessageRow,
    stats: AckStats?,
    formats: DateTimeFormats,
    now: Long,
    onRepost: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = AppTheme.colors
    val res = LocalContext.current.resources
    val m = row.message
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(200)) +
            scaleIn(animationSpec = tween(200), initialScale = 0.85f, transformOrigin = TransformOrigin(1f, 0f)),
        exit = fadeOut(animationSpec = tween(150)) +
            scaleOut(animationSpec = tween(150), targetScale = 0.85f),
    ) {
        Surface(
            modifier = Modifier
                .widthIn(min = 220.dp, max = 290.dp)
                .shadow(12.dp, RoundedCornerShape(16.dp)),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Box(
                Modifier
                    .stitched(colors.stitchCoral, cornerRadius = 14.dp, inset = 4.dp)
                    .padding(14.dp),
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        StitchChip(stringResource(R.string.detail_spread_title), colors.chipCoral)
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier.size(24.dp),
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.action_cancel),
                                modifier = Modifier.size(16.dp),
                                tint = colors.inkSoft,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    val count = stats?.count ?: row.ackCount
                    Text(
                        if (count > 0) {
                            pluralStringResource(R.plurals.detail_ack_count, count, count)
                        } else {
                            stringResource(R.string.detail_ack_none)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                    val first = stats?.firstAckedAt
                    val last = stats?.lastAckedAt
                    if (count > 0 && first != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.detail_first_arrival, res.elapsedAfterPosting(first - m.createdAt)),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (count > 0 && last != null) {
                        Text(
                            stringResource(R.string.detail_last_ack, formats.dateTime(last)),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    val relaying = MessageRules.isRelayable(m.createdAt, m.hops, now)
                    Text(
                        if (relaying) {
                            stringResource(R.string.detail_relay_active, formats.dateTime(MessageRules.relayEndsAt(m.createdAt)))
                        } else {
                            stringResource(R.string.detail_relay_ended)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSoft,
                    )
                    if (m.type == WireMessage.TYPE_POST) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = onRepost, contentPadding = PaddingValues(horizontal = 0.dp)) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.detail_repost))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReplyItem(row: MessageRow, formats: DateTimeFormats, onBlock: () -> Unit) {
    val colors = AppTheme.colors
    val m = row.message
    var menu by remember { mutableStateOf(false) }
    StitchedCard(
        Modifier.fillMaxWidth().padding(start = 16.dp),
        stitchColor = if (m.isMine) colors.stitchCoral else colors.stitchMint,
        contentPadding = 14.dp,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            UserNickWithTag(
                nick = m.nick,
                authorId = m.authorId,
                isMine = m.isMine,
                modifier = Modifier.weight(1f),
            )
            if (!m.isMine) {
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.cd_more), tint = colors.inkSoft)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.detail_menu_block)) },
                            onClick = {
                                menu = false
                                onBlock()
                            },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(m.body, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(6.dp))
        Text(formats.dateTime(m.createdAt), style = MaterialTheme.typography.bodySmall, color = colors.inkSoft)
        if (m.isMine) {
            Spacer(Modifier.height(4.dp))
            Text(
                if (row.ackCount > 0) {
                    pluralStringResource(R.plurals.card_acks, row.ackCount, row.ackCount)
                } else {
                    stringResource(R.string.reply_status_pending)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary,
            )
        }
    }
}

@Composable
private fun ReplyBar(onSend: suspend (String) -> Boolean) {
    val colors = AppTheme.colors
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    var text by rememberSaveable { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val clean = MessageRules.cleanBody(text)
    val canSend = !sending && MessageRules.isValidBody(clean)
    val length = MessageRules.codePointLength(clean)

    Surface(color = colors.card, shadowElevation = 8.dp, shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = MessageRules.truncateCodePoints(it, MeshConfig.MAX_BODY_CHARS + 20) },
                placeholder = { Text(stringResource(R.string.reply_hint)) },
                maxLines = 4,
                shape = RoundedCornerShape(16.dp),
                supportingText = if (length > 0) {
                    {
                        Text(
                            stringResource(R.string.compose_counter, length, MeshConfig.MAX_BODY_CHARS),
                            color = if (length > MeshConfig.MAX_BODY_CHARS) MaterialTheme.colorScheme.error else colors.inkSoft,
                            textAlign = TextAlign.End,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else {
                    null
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.stitchMint,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            IconButton(
                enabled = canSend,
                onClick = {
                    sending = true
                    scope.launch {
                        if (onSend(text)) {
                            text = ""
                            focusManager.clearFocus()
                        }
                        sending = false
                    }
                },
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = stringResource(R.string.reply_send),
                    tint = if (canSend) colors.chipCoral else MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}

@Composable
private fun CenterNote(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.TopCenter) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = AppTheme.colors.inkSoft, textAlign = TextAlign.Center)
    }
}
