package io.github.surechigai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.surechigai.ui.theme.AppTheme
import io.github.surechigai.ui.theme.ChipTextStyle

private val CardShape = RoundedCornerShape(20.dp)

/** White card with a dashed inner stitch. */
@Composable
fun StitchedCard(
    modifier: Modifier = Modifier,
    stitchColor: Color = AppTheme.colors.stitchMint,
    onClick: (() -> Unit)? = null,
    contentPadding: Dp = 18.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val inner: @Composable () -> Unit = {
        Column(
            Modifier
                .stitched(stitchColor.copy(alpha = 0.75f), cornerRadius = 15.dp, inset = 5.dp)
                .padding(contentPadding),
            content = content,
        )
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = CardShape,
            color = AppTheme.colors.card,
            shadowElevation = 1.dp,
            content = inner,
        )
    } else {
        Surface(modifier = modifier, shape = CardShape, color = AppTheme.colors.card, shadowElevation = 1.dp, content = inner)
    }
}

/** Small filled badge with a white stitch, like the "LAUNDRY DAY" label. */
@Composable
fun StitchChip(text: String, color: Color, modifier: Modifier = Modifier, leading: (@Composable () -> Unit)? = null) {
    Row(
        modifier
            .background(color, RoundedCornerShape(8.dp))
            .stitched(AppTheme.colors.onChip.copy(alpha = 0.8f), cornerRadius = 5.dp, inset = 2.5.dp, strokeWidth = 1.dp, dash = 3.dp, gap = 2.5.dp)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = ChipTextStyle, color = AppTheme.colors.onChip, maxLines = 1)
    }
}

/** Mint header with a cloud edge; draws behind the status bar (edge-to-edge). */
@Composable
fun MintHeader(
    title: String,
    modifier: Modifier = Modifier,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    below: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val colors = AppTheme.colors
    Column(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().background(colors.topBar)) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            CompositionLocalProvider(LocalContentColor provides colors.onTopBar) {
                Row(
                    Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (navigationIcon != null) navigationIcon() else Spacer(Modifier.width(12.dp))
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.onTopBar,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
                    )
                    actions()
                }
                below?.invoke(this@Column)
            }
        }
        CloudEdge(top = colors.topBar, bottom = MaterialTheme.colorScheme.background)
    }
}

/** Coral floating action button with a stitched border. */
@Composable
fun StitchedFab(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        color = colors.chipCoral,
        contentColor = colors.onChip,
        shadowElevation = 6.dp,
    ) {
        Row(
            Modifier
                .stitched(colors.onChip.copy(alpha = 0.85f), cornerRadius = 17.dp, inset = 4.dp)
                .padding(horizontal = 22.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Large mint button with a stitched border. */
@Composable
fun StitchedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = AppTheme.colors.chipMint,
) {
    val colors = AppTheme.colors
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 52.dp),
        shape = RoundedCornerShape(14.dp),
        color = if (enabled) color else MaterialTheme.colorScheme.outlineVariant,
        contentColor = colors.onChip,
    ) {
        Box(
            Modifier
                .stitched(colors.onChip.copy(alpha = if (enabled) 0.85f else 0.5f), cornerRadius = 10.dp, inset = 4.dp)
                .padding(horizontal = 24.dp, vertical = 15.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Inline notice with an optional action, used for Bluetooth/permission problems. */
@Composable
fun NoticeBanner(
    text: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    color: Color = AppTheme.colors.stitchCoral,
) {
    StitchedCard(modifier = modifier, stitchColor = color, contentPadding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction) { Text(actionLabel, color = MaterialTheme.colorScheme.secondary) }
            }
        }
    }
}
