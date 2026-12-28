package io.github.surechigai.ui.compose

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.surechigai.R
import io.github.surechigai.container
import io.github.surechigai.core.MeshConfig
import io.github.surechigai.data.MeshRepository
import io.github.surechigai.protocol.MessageRules
import io.github.surechigai.ui.components.MintHeader
import io.github.surechigai.ui.components.StitchedButton
import io.github.surechigai.ui.components.StitchedCard
import io.github.surechigai.ui.components.polkaDots
import io.github.surechigai.ui.theme.AppTheme
import kotlinx.coroutines.launch

/** Post screen (spec 8.3): 140-character field with a counter. */
@Composable
fun ComposeScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val colors = AppTheme.colors
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }

    val length = MessageRules.codePointLength(MessageRules.cleanBody(text))
    val canSend = !sending && MessageRules.isValidBody(MessageRules.cleanBody(text))

    fun close() {
        if (text.isNotBlank()) confirmDiscard = true else onClose()
    }
    BackHandler { close() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .polkaDots(colors.dot),
    ) {
        Column(Modifier.fillMaxSize()) {
            MintHeader(
                title = stringResource(R.string.compose_title),
                navigationIcon = {
                    IconButton(onClick = { close() }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cd_back))
                    }
                },
            )
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                Spacer(Modifier.height(4.dp))
                StitchedCard(Modifier.fillMaxWidth(), stitchColor = colors.stitchCoral, contentPadding = 10.dp) {
                    TextField(
                        value = text,
                        onValueChange = { input ->
                            // Allow a little slack for editing, but never exceed the hard limit by much.
                            text = MessageRules.truncateCodePoints(input, MeshConfig.MAX_BODY_CHARS + 20)
                        },
                        placeholder = { Text(stringResource(R.string.compose_hint)) },
                        textStyle = MaterialTheme.typography.bodyLarge,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 180.dp)
                            .focusRequester(focus),
                    )
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
                        Text(
                            stringResource(R.string.compose_counter, length, MeshConfig.MAX_BODY_CHARS),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (length > MeshConfig.MAX_BODY_CHARS) MaterialTheme.colorScheme.error else colors.inkSoft,
                        )
                    }
                }
                Text(
                    stringResource(R.string.compose_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSoft,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                )
                // 余白：フローティング送信ボタンと重ならないようにスクロール末尾にスペースを確保
                Spacer(Modifier.height(88.dp))
            }
        }

        StitchedButton(
            text = stringResource(R.string.compose_send),
            enabled = canSend,
            color = colors.chipCoral,
            onClick = {
                sending = true
                scope.launch {
                    val result = context.container.repository.post(text)
                    if (result is MeshRepository.PostResult.Posted) onClose() else sending = false
                }
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .imePadding()
                .padding(20.dp),
        )
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.compose_discard_title)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    onClose()
                }) { Text(stringResource(R.string.compose_discard_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}
