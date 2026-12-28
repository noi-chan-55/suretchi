package io.github.surechigai.ui.setup

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.surechigai.R
import io.github.surechigai.ble.BlePermissions
import io.github.surechigai.container
import io.github.surechigai.core.MeshConfig
import io.github.surechigai.core.UserTag
import io.github.surechigai.protocol.MessageRules
import io.github.surechigai.service.MeshService
import io.github.surechigai.ui.components.Clothesline
import io.github.surechigai.ui.components.CloudEdge
import io.github.surechigai.ui.components.StitchChip
import io.github.surechigai.ui.components.StitchedButton
import io.github.surechigai.ui.components.StitchedCard
import io.github.surechigai.ui.components.findActivity
import io.github.surechigai.ui.components.isPermanentlyDenied
import io.github.surechigai.ui.components.openAppSettings
import io.github.surechigai.ui.components.openLocationSettings
import io.github.surechigai.ui.components.polkaDots
import io.github.surechigai.ui.theme.AppTheme
import kotlinx.coroutines.launch

private const val STEP_WELCOME = 0
private const val STEP_RELAY = 1
private const val STEP_PUBLIC = 2
private const val STEP_PERMISSIONS = 3
private const val STEP_NICKNAME = 4
private const val STEP_COUNT = 5

/** First-run setup (spec 8.1): explanation, permissions, nickname. */
@Composable
fun SetupScreen(onFinished: () -> Unit) {
    val context = LocalContext.current
    val colors = AppTheme.colors
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableIntStateOf(STEP_WELCOME) }
    var nickname by rememberSaveable { mutableStateOf("") }
    var authorId by rememberSaveable { mutableStateOf("") }
    var permissionTick by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        authorId = context.container.repository.settings().authorId
    }

    LifecycleResumeEffect(Unit) {
        permissionTick++
        onPauseOrDispose { }
    }
    val hasRequired = remember(permissionTick) { BlePermissions.hasRequired(context) }

    BackHandler(enabled = step > STEP_WELCOME) { step-- }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .polkaDots(colors.dot),
    ) {
        Column(Modifier.fillMaxWidth().background(colors.topBar)) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            Column(
                Modifier
                    .fillMaxWidth()
                    .height(162.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.img_setup_logo),
                        contentDescription = stringResource(R.string.app_name),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .padding(top = 4.dp, bottom = 2.dp, start = 24.dp, end = 24.dp)
                            .fillMaxSize(),
                    )
                }
                Clothesline(
                    showBirds = false,
                    compact = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        CloudEdge(top = colors.topBar, bottom = MaterialTheme.colorScheme.background)

        AnimatedContent(
            targetState = step,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            modifier = Modifier.weight(1f),
            label = "setup-step",
        ) { s ->
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                when (s) {
                    STEP_WELCOME -> InfoPage(
                        title = stringResource(R.string.setup_welcome_title),
                        body = stringResource(R.string.setup_welcome_body),
                        chip = stringResource(R.string.setup_welcome_chip),
                        large = true,
                    )
                    STEP_RELAY -> InfoPage(
                        title = stringResource(R.string.setup_relay_title),
                        body = stringResource(R.string.setup_relay_body),
                    )
                    STEP_PUBLIC -> InfoPage(
                        title = stringResource(R.string.setup_public_title),
                        body = stringResource(R.string.setup_public_body),
                    )
                    STEP_PERMISSIONS -> PermissionsPage(
                        tick = permissionTick,
                        onChanged = { permissionTick++ },
                    )
                    else -> NicknamePage(
                        nickname = nickname,
                        authorId = authorId,
                        onChange = { nickname = it },
                    )
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            StepDots(current = step, total = STEP_COUNT, modifier = Modifier.align(Alignment.CenterHorizontally))
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (step > STEP_WELCOME) {
                    TextButton(onClick = { step-- }) { Text(stringResource(R.string.action_back)) }
                }
                Spacer(Modifier.weight(1f))
                if (step < STEP_NICKNAME) {
                    StitchedButton(
                        text = stringResource(R.string.action_next),
                        enabled = step != STEP_PERMISSIONS || hasRequired,
                        onClick = { step++ },
                    )
                } else {
                    val clean = MessageRules.cleanNickname(nickname)
                    StitchedButton(
                        text = stringResource(R.string.setup_start),
                        enabled = clean.isNotEmpty() && !saving && hasRequired,
                        color = colors.chipCoral,
                        onClick = {
                            saving = true
                            scope.launch {
                                context.container.repository.completeOnboarding(clean)
                                MeshService.start(context.applicationContext)
                                onFinished()
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoPage(title: String, body: String, chip: String? = null, large: Boolean = false) {
    StitchedCard(Modifier.fillMaxWidth()) {
        if (chip != null) {
            StitchChip(chip, AppTheme.colors.chipMint)
            Spacer(Modifier.height(14.dp))
        }
        Text(
            title,
            style = if (large) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(12.dp))
        Text(body, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun PermissionsPage(tick: Int, onChanged: () -> Unit) {
    val context = LocalContext.current
    var permanentlyDenied by remember { mutableStateOf(false) }
    val requiredGranted = remember(tick) { BlePermissions.hasRequired(context) }
    val notificationGranted = remember(tick) { BlePermissions.hasNotification(context) }
    val locationOff = remember(tick) { BlePermissions.isLocationServiceOff(context) }

    val requiredLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        onChanged()
        permanentlyDenied = !BlePermissions.hasRequired(context) && context.findActivity()?.isPermanentlyDenied() == true
    }
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        onChanged()
    }

    StitchedCard(Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.setup_permissions_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.setup_permissions_body), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(16.dp))

        val requiredTitle = if (BlePermissions.needsLocation) R.string.perm_location else R.string.perm_bluetooth
        val requiredDesc = if (BlePermissions.needsLocation) R.string.perm_location_desc else R.string.perm_bluetooth_desc
        PermissionRow(
            title = stringResource(requiredTitle),
            description = stringResource(requiredDesc),
            granted = requiredGranted,
            actionLabel = stringResource(if (permanentlyDenied) R.string.perm_open_settings else R.string.perm_grant),
            onAction = {
                if (permanentlyDenied) context.openAppSettings() else requiredLauncher.launch(BlePermissions.required)
            },
        )
        if (locationOff && requiredGranted) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.banner_location_off),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { context.openLocationSettings() }) { Text(stringResource(R.string.action_open_settings)) }
            }
        }
        BlePermissions.notification?.let { perm ->
            Spacer(Modifier.height(16.dp))
            PermissionRow(
                title = stringResource(R.string.perm_notifications),
                description = stringResource(R.string.perm_notifications_desc),
                granted = notificationGranted,
                actionLabel = stringResource(R.string.perm_grant),
                onAction = { notificationLauncher.launch(perm) },
            )
        }
        if (!requiredGranted) {
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.perm_required_hint),
                style = MaterialTheme.typography.bodySmall,
                color = AppTheme.colors.inkSoft,
            )
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall, color = AppTheme.colors.inkSoft)
        }
        Spacer(Modifier.width(12.dp))
        if (granted) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.perm_granted), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        } else {
            StitchChipButton(actionLabel, onAction)
        }
    }
}

@Composable
private fun StitchChipButton(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        StitchChip(text, AppTheme.colors.chipCoral)
    }
}

@Composable
private fun NicknamePage(nickname: String, authorId: String, onChange: (String) -> Unit) {
    val colors = AppTheme.colors
    StitchedCard(Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.setup_nickname_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.setup_nickname_body), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(16.dp))
        NicknameField(value = nickname, onChange = onChange)
        if (authorId.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StitchChip(text = UserTag.format(authorId), color = colors.chipMint)
                Text(
                    stringResource(R.string.setup_user_tag_hint, UserTag.format(authorId)),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSoft,
                )
            }
        }
    }
}

/** Nickname input limited to [MeshConfig.MAX_NICK_CHARS] characters, without line breaks. */
@Composable
fun NicknameField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, onDone: () -> Unit = {}) {
    OutlinedTextField(
        value = value,
        onValueChange = { input ->
            val single = input.replace('\n', ' ')
            onChange(MessageRules.truncateCodePoints(single, MeshConfig.MAX_NICK_CHARS))
        },
        label = { Text(stringResource(R.string.nickname_label)) },
        singleLine = true,
        supportingText = {
            Text(
                stringResource(R.string.nickname_counter, MessageRules.codePointLength(value), MeshConfig.MAX_NICK_CHARS),
                textAlign = TextAlign.End,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun StepDots(current: Int, total: Int, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(total) { i ->
            Box(
                Modifier
                    .size(if (i == current) 10.dp else 8.dp)
                    .background(if (i <= current) colors.chipCoral else MaterialTheme.colorScheme.outlineVariant, CircleShape),
            )
        }
    }
}
