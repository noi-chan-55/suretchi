package io.github.surechigai.ui.home

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.surechigai.R
import io.github.surechigai.ble.BlePermissions
import io.github.surechigai.ble.MeshState
import io.github.surechigai.service.MeshService
import io.github.surechigai.ui.components.MessageCard
import io.github.surechigai.ui.components.MintHeader
import io.github.surechigai.ui.components.NoticeBanner
import io.github.surechigai.ui.components.PulsingDot
import io.github.surechigai.ui.components.StitchChip
import io.github.surechigai.ui.components.StitchedCard
import io.github.surechigai.ui.components.StitchedFab
import io.github.surechigai.ui.components.findActivity
import io.github.surechigai.ui.components.isPermanentlyDenied
import io.github.surechigai.ui.components.openAppSettings
import io.github.surechigai.ui.components.openLocationSettings
import io.github.surechigai.ui.components.polkaDots
import io.github.surechigai.ui.components.safeStartActivity
import io.github.surechigai.ui.format.rememberDateTimeFormats
import io.github.surechigai.ui.nav.appViewModel
import io.github.surechigai.ui.nav.rememberNowSeconds
import io.github.surechigai.ui.theme.AppTheme
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    onCompose: () -> Unit,
    onOpen: (String) -> Unit,
    onCollection: () -> Unit,
    onSettings: () -> Unit,
) {
    val vm = appViewModel { HomeViewModel(it) }
    val context = LocalContext.current
    val colors = AppTheme.colors
    val timeline by vm.timeline.collectAsStateWithLifecycle()
    val newCount by vm.newCount.collectAsStateWithLifecycle()
    val mesh by vm.meshState.collectAsStateWithLifecycle()
    val formats = rememberDateTimeFormats()
    val now = rememberNowSeconds()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // Re-check environment whenever the screen is resumed.
    var envTick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        envTick++
        vm.onVisible()
        onPauseOrDispose { }
    }
    val permissionsOk = remember(envTick, mesh) { BlePermissions.hasRequired(context) }
    val bluetoothOn = remember(envTick, mesh) { BlePermissions.isBluetoothOn(context) }
    val locationOff = remember(envTick, mesh) { BlePermissions.isLocationServiceOff(context) }
    var permanentlyDenied by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        envTick++
        if (BlePermissions.hasRequired(context)) {
            MeshService.start(context.applicationContext)
        } else {
            permanentlyDenied = context.findActivity()?.isPermanentlyDenied() == true
        }
    }
    val enableBluetoothLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        envTick++
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 5
        }
    }
    LaunchedEffect(shouldLoadMore) { if (shouldLoadMore) vm.loadMore() }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .polkaDots(colors.dot),
    ) {
        Column(Modifier.fillMaxSize()) {
            MintHeader(
                title = stringResource(R.string.app_name),
                actions = {
                    IconButton(onClick = onCollection) {
                        Icon(
                            painter = painterResource(R.drawable.ic_collection),
                            contentDescription = stringResource(R.string.cd_collection),
                        )
                    }
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.cd_settings))
                    }
                },
                below = { StatusRow(mesh, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp)) },
            )
            Box(Modifier.weight(1f)) {
                val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = navBottom + 104.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (!permissionsOk) {
                        item(key = "banner-perm") {
                            NoticeBanner(
                                text = stringResource(R.string.banner_permission_missing),
                                actionLabel = stringResource(if (permanentlyDenied) R.string.perm_open_settings else R.string.action_fix),
                                onAction = {
                                    if (permanentlyDenied) context.openAppSettings() else permissionLauncher.launch(BlePermissions.required)
                                },
                            )
                        }
                    } else if (!bluetoothOn) {
                        item(key = "banner-bt") {
                            NoticeBanner(
                                text = stringResource(R.string.banner_bluetooth_off),
                                actionLabel = stringResource(R.string.action_enable_bluetooth),
                                onAction = {
                                    try {
                                        enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                                    } catch (_: Exception) {
                                        context.safeStartActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
                                    }
                                },
                            )
                        }
                    } else if (locationOff) {
                        item(key = "banner-loc") {
                            NoticeBanner(
                                text = stringResource(R.string.banner_location_off),
                                actionLabel = stringResource(R.string.action_open_settings),
                                onAction = { context.openLocationSettings() },
                            )
                        }
                    }
                    if (mesh.mode == MeshState.Mode.RECEIVE_ONLY) {
                        item(key = "banner-receive-only") {
                            NoticeBanner(text = stringResource(R.string.banner_receive_only), color = colors.stitchMint)
                        }
                    }

                    val rows = timeline
                    if (rows != null && rows.isEmpty() && newCount == 0) {
                        item(key = "empty") { EmptyTimeline() }
                    }
                    if (rows != null) {
                        items(rows, key = { it.message.id }) { row ->
                            MessageCard(
                                row = row,
                                formats = formats,
                                nowSeconds = now,
                                maxBodyLines = 8,
                                onClick = { onOpen(row.message.id) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                }

                // Fully qualified: the ColumnScope overload would otherwise be picked up implicitly.
                androidx.compose.animation.AnimatedVisibility(
                    visible = newCount > 0,
                    enter = fadeIn() + slideInVertically(),
                    exit = fadeOut() + slideOutVertically(),
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
                ) {
                    NewPostsPill(count = newCount) {
                        vm.showNewPosts()
                        scope.launch { listState.animateScrollToItem(0) }
                    }
                }
            }
        }

        StitchedFab(
            text = stringResource(R.string.fab_post),
            icon = Icons.Filled.Edit,
            onClick = onCompose,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(20.dp),
        )
    }
}

@Composable
private fun StatusRow(state: MeshState, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val (label, active) = when (state.mode) {
            MeshState.Mode.HYBRID -> stringResource(R.string.status_hybrid) to true
            MeshState.Mode.BROADCASTING -> stringResource(R.string.status_broadcasting) to true
            MeshState.Mode.RECEIVE_ONLY -> stringResource(R.string.status_receive_only) to true
            MeshState.Mode.STARTING -> stringResource(R.string.status_starting) to false
            MeshState.Mode.BLUETOOTH_OFF -> stringResource(R.string.status_bluetooth_off) to false
            MeshState.Mode.PERMISSION_MISSING, MeshState.Mode.STOPPED -> stringResource(R.string.status_stopped) to false
        }
        StitchChip(
            text = label,
            color = if (active) colors.chipCoral else colors.inkSoft,
            leading = { PulsingDot(colors.onChip, active = active) },
        )
        StitchChip(
            text = pluralStringResource(R.plurals.status_nearby, state.nearbyCount, state.nearbyCount),
            color = colors.chipMint,
        )
    }
}

@Composable
private fun NewPostsPill(count: Int, onClick: () -> Unit) {
    val colors = AppTheme.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = colors.chipCoral,
        contentColor = colors.onChip,
        shadowElevation = 4.dp,
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.KeyboardArrowUp, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(pluralStringResource(R.plurals.new_posts_banner, count, count), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun EmptyTimeline() {
    StitchedCard(Modifier.fillMaxWidth().padding(top = 24.dp), stitchColor = AppTheme.colors.stitchCoral) {
        Text(
            stringResource(R.string.home_empty_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.home_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = AppTheme.colors.inkSoft,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
