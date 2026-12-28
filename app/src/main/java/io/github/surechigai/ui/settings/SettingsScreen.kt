package io.github.surechigai.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.surechigai.AppContainer
import io.github.surechigai.BuildConfig
import io.github.surechigai.R
import io.github.surechigai.ble.MeshState
import io.github.surechigai.core.UserTag
import io.github.surechigai.data.db.BlockedAuthorEntity
import io.github.surechigai.data.db.SettingsEntity
import io.github.surechigai.nan.WifiAwareCompat
import io.github.surechigai.protocol.MessageRules
import io.github.surechigai.service.MeshService
import io.github.surechigai.ui.components.MintHeader
import io.github.surechigai.ui.components.StitchChip
import io.github.surechigai.ui.components.StitchedButton
import io.github.surechigai.ui.components.StitchedCard
import io.github.surechigai.ui.components.displayNick
import io.github.surechigai.ui.components.findActivity
import io.github.surechigai.ui.components.polkaDots
import io.github.surechigai.ui.format.rememberDateTimeFormats
import io.github.surechigai.ui.nav.appViewModel
import io.github.surechigai.ui.setup.NicknameField
import io.github.surechigai.ui.theme.AppTheme
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(container: AppContainer) : ViewModel() {
    private val repository = container.repository
    val meshState: StateFlow<MeshState> = container.meshState

    val settings: StateFlow<SettingsEntity?> = repository.observeSettings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val blocked: StateFlow<List<BlockedAuthorEntity>> = repository.observeBlocked()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setNickname(nickname: String) = viewModelScope.launch { repository.setNickname(nickname) }
    fun unblock(authorId: String) = viewModelScope.launch { repository.unblock(authorId) }
    suspend fun deleteAll() = repository.deleteAllData()
}

/** Settings (spec 8.5): nickname, block list, delete all data. Nothing else. */
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val vm = appViewModel { SettingsViewModel(it) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val blocked by vm.blocked.collectAsStateWithLifecycle()
    val meshState by vm.meshState.collectAsStateWithLifecycle()
    val formats = rememberDateTimeFormats()
    val colors = AppTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var editingNickname by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .polkaDots(colors.dot),
    ) {
        Column(Modifier.fillMaxSize()) {
            MintHeader(
                title = stringResource(R.string.settings_title),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
            )
            val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = navBottom + 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.weight(1f),
            ) {
                // 1. Nickname
                item(key = "nickname") {
                    val authorId = settings?.authorId.orEmpty()
                    StitchedCard(Modifier.fillMaxWidth(), onClick = { editingNickname = true }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            SectionTitle(stringResource(R.string.settings_nickname))
                            if (authorId.isNotEmpty()) {
                                StitchChip(text = UserTag.format(authorId), color = colors.chipMint)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                displayNick(settings?.nickname.orEmpty()),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(Icons.Filled.Edit, contentDescription = null, tint = colors.stitchMint)
                        }
                    }
                }
                // 1.5 Mesh Transport Mode
                item(key = "transport") {
                    val isHybrid = meshState.mode == MeshState.Mode.HYBRID || (meshState.wifiAwareActive)
                    val isNanSupported = remember { WifiAwareCompat.isSupported(context) }
                    StitchedCard(Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            SectionTitle(stringResource(R.string.settings_transport_title))
                            StitchChip(
                                text = if (isHybrid) {
                                    stringResource(R.string.settings_transport_hybrid)
                                } else {
                                    stringResource(R.string.settings_transport_ble)
                                },
                                color = if (isHybrid) colors.chipCoral else colors.chipMint,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (isHybrid) {
                                stringResource(R.string.settings_transport_hybrid_detail)
                            } else if (isNanSupported) {
                                stringResource(R.string.status_hybrid_desc)
                            } else {
                                stringResource(R.string.settings_transport_ble_detail)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkSoft,
                        )
                    }
                }
                // 2. Block list
                item(key = "blocklist") {
                    StitchedCard(Modifier.fillMaxWidth()) {
                        SectionTitle(stringResource(R.string.settings_blocklist))
                        Spacer(Modifier.height(6.dp))
                        if (blocked.isEmpty()) {
                            Text(
                                stringResource(R.string.settings_blocklist_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.inkSoft,
                            )
                        } else {
                            blocked.forEachIndexed { index, entry ->
                                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(displayNick(entry.nick), style = MaterialTheme.typography.bodyLarge)
                                        Text(
                                            stringResource(R.string.blocked_at, formats.dateTime(entry.blockedAt)),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.inkSoft,
                                        )
                                    }
                                    TextButton(onClick = { vm.unblock(entry.authorId) }) {
                                        Text(stringResource(R.string.unblock))
                                    }
                                }
                            }
                        }
                    }
                }
                // 3. Delete all
                item(key = "delete") {
                    StitchedCard(Modifier.fillMaxWidth(), stitchColor = colors.stitchCoral, onClick = { confirmDelete = true }) {
                        Text(
                            stringResource(R.string.settings_delete_all),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.settings_delete_all_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkSoft,
                        )
                    }
                }
                item(key = "version") {
                    Text(
                        stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSoft,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        textAlign = TextAlign.Center,
                    )
                }
                item(key = "exit_app") {
                    StitchedButton(
                        text = stringResource(R.string.settings_exit_app),
                        onClick = { confirmExit = true },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        color = colors.chipCoral,
                    )
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }

    if (editingNickname) {
        val authorId = settings?.authorId.orEmpty()
        var value by rememberSaveable { mutableStateOf(settings?.nickname.orEmpty()) }
        val clean = MessageRules.cleanNickname(value)
        fun save() {
            if (clean.isEmpty()) return
            vm.setNickname(clean)
            editingNickname = false
        }
        AlertDialog(
            onDismissRequest = { editingNickname = false },
            title = { Text(stringResource(R.string.settings_nickname)) },
            text = {
                Column {
                    NicknameField(value = value, onChange = { value = it }, onDone = { save() })
                    if (authorId.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            stringResource(R.string.setup_user_tag_hint, UserTag.format(authorId)),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkSoft,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = clean.isNotEmpty(), onClick = { save() }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { editingNickname = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_dialog_title)) },
            text = { Text(stringResource(R.string.delete_dialog_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        vm.deleteAll()
                        snackbar.showSnackbar(context.getString(R.string.delete_done))
                    }
                }) { Text(stringResource(R.string.delete_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            title = { Text(stringResource(R.string.exit_dialog_title)) },
            text = { Text(stringResource(R.string.exit_dialog_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmExit = false
                    MeshService.stop(context)
                    NotificationManagerCompat.from(context).cancelAll()
                    val activity = context.findActivity()
                    activity?.finishAffinity()
                    android.os.Process.killProcess(android.os.Process.myPid())
                    kotlin.system.exitProcess(0)
                }) { Text(stringResource(R.string.exit_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmExit = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.semantics { heading() },
    )
}
