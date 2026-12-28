package io.github.surechigai.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import io.github.surechigai.R
import io.github.surechigai.core.UserTag
import io.github.surechigai.ui.theme.AppTheme

/**
 * Clickable nickname that displays a balloon popover with the author's deterministic 8-character
 * anti-impersonation tag ID (e.g. "#7KM94P2W") when tapped.
 */
@Composable
fun UserNickWithTag(
    nick: String,
    authorId: String,
    isMine: Boolean,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.titleSmall,
    color: Color = MaterialTheme.colorScheme.primary,
    maxLines: Int = 1,
) {
    val colors = AppTheme.colors
    var showPopup by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { showPopup = !showPopup },
                )
                .padding(vertical = 1.dp),
        ) {
            Text(
                text = displayNick(nick),
                style = textStyle,
                color = color,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.stitchMint.copy(alpha = 0.12f))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            ) {
                Text(
                    text = UserTag.format(authorId),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkSoft,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        if (showPopup) {
            Popup(
                alignment = Alignment.TopStart,
                offset = IntOffset(0, with(LocalDensity.current) { 26.dp.roundToPx() }),
                onDismissRequest = { showPopup = false },
                properties = PopupProperties(focusable = true, dismissOnClickOutside = true),
            ) {
                UserTagBalloon(
                    authorId = authorId,
                    nick = nick,
                    isMine = isMine,
                    onClose = { showPopup = false },
                )
            }
        }
    }
}

@Composable
fun UserTagBalloon(
    authorId: String,
    nick: String,
    isMine: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(180)) +
            scaleIn(animationSpec = tween(180), initialScale = 0.85f, transformOrigin = TransformOrigin(0f, 0f)),
        exit = fadeOut(animationSpec = tween(120)) +
            scaleOut(animationSpec = tween(120), targetScale = 0.85f),
    ) {
        Surface(
            modifier = modifier
                .widthIn(min = 240.dp, max = 300.dp)
                .shadow(10.dp, RoundedCornerShape(14.dp)),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Box(
                Modifier
                    .stitched(colors.stitchMint, cornerRadius = 12.dp, inset = 3.dp)
                    .padding(12.dp),
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            stringResource(R.string.user_tag_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier.size(20.dp),
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.action_cancel),
                                modifier = Modifier.size(14.dp),
                                tint = colors.inkSoft,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StitchChip(
                            text = UserTag.format(authorId),
                            color = colors.chipMint,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            displayNick(nick),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(if (isMine) R.string.user_tag_desc_mine else R.string.user_tag_desc_other),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSoft,
                    )
                }
            }
        }
    }
}
