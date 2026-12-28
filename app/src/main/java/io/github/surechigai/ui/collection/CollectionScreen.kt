package io.github.surechigai.ui.collection

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.surechigai.AppContainer
import io.github.surechigai.R
import io.github.surechigai.core.UserTag
import io.github.surechigai.data.db.CollectedUser
import io.github.surechigai.ui.components.MintHeader
import io.github.surechigai.ui.components.StitchChip
import io.github.surechigai.ui.components.StitchedCard
import io.github.surechigai.ui.components.displayNick
import io.github.surechigai.ui.components.polkaDots
import io.github.surechigai.ui.components.stitched
import io.github.surechigai.ui.nav.appViewModel
import io.github.surechigai.ui.theme.AppTheme
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

class CollectionViewModel(container: AppContainer) : ViewModel() {
    val users: StateFlow<List<CollectedUser>?> = container.repository.observeCollectedUsers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/** QSL-card-inspired collection of peers whose messages have been received. */
@Composable
fun CollectionScreen(onBack: () -> Unit) {
    val vm = appViewModel { CollectionViewModel(it) }
    val users by vm.users.collectAsStateWithLifecycle()
    val colors = AppTheme.colors

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .polkaDots(colors.dot),
    ) {
        Column(Modifier.fillMaxSize()) {
            MintHeader(
                title = stringResource(R.string.collection_title),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                below = {
                    val count = users?.size
                    if (count != null) {
                        Row(
                            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StitchChip(
                                text = pluralStringResource(R.plurals.collection_count, count, count),
                                color = colors.chipCoral,
                            )
                        }
                    }
                },
            )

            val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            LazyColumn(
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 6.dp,
                    bottom = navBottom + 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.weight(1f),
            ) {
                val list = users
                if (list != null && list.isEmpty()) {
                    item(key = "empty") { EmptyCollection() }
                }
                if (list != null) {
                    items(list, key = { it.authorId }) { user ->
                        QslCard(user = user, modifier = Modifier.animateItem())
                    }
                }
            }
        }
    }
}

/**
 * Cute pastel QSL postcard for a single peer.
 * Displays the 3 core fields: nickname, 8-char ID tag, and maximum observed hop count.
 */
@Composable
private fun QslCard(user: CollectedUser, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    val tag = UserTag.format(user.authorId)
    val nick = displayNick(user.nick)
    // Deterministic pastel card theme per user so the same friend always has the same card color.
    val isCoral = (UserTag.fromAuthorId(user.authorId).firstOrNull()?.code ?: 0) % 2 == 0
    val stitchColor = if (isCoral) colors.stitchCoral else colors.stitchMint
    val chipColor = if (isCoral) colors.chipCoral else colors.chipMint
    val accentText = if (isCoral) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
    val stampColor = if (isCoral) colors.stitchCoral else colors.stitchMint
    val stripeColorA = colors.stitchMint.copy(alpha = 0.55f)
    val stripeColorB = colors.stitchCoral.copy(alpha = 0.55f)
    val cardCd = stringResource(R.string.collection_card_cd, nick, tag, user.maxHops)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { contentDescription = cardCd },
        shape = RoundedCornerShape(20.dp),
        color = colors.card,
        shadowElevation = 2.dp,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp)),
        ) {
            // Cute soft airmail ribbon along the top edge
            AirmailStripe(colorA = stripeColorA, colorB = stripeColorB)

            Box(
                Modifier
                    .fillMaxWidth()
                    .stitched(
                        color = stitchColor.copy(alpha = 0.72f),
                        cornerRadius = 15.dp,
                        inset = 6.dp,
                    )
                    .padding(horizontal = 18.dp, vertical = 16.dp),
            ) {
                Column(Modifier.fillMaxWidth()) {
                    // Header row: mini QSL badge + delicate dotted line + wavy postmark flourish
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .background(stitchColor.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.collection_card_badge),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.2.sp,
                                    fontSize = 10.sp,
                                ),
                                color = accentText,
                                maxLines = 1,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Canvas(Modifier.weight(1f).height(2.dp)) {
                            drawLine(
                                color = stitchColor.copy(alpha = 0.45f),
                                start = Offset(0f, size.height / 2f),
                                end = Offset(size.width, size.height / 2f),
                                strokeWidth = 1.4.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        PostmarkWaves(color = stampColor.copy(alpha = 0.55f))
                    }

                    Spacer(Modifier.height(12.dp))

                    // Main QSL content: nickname + 8-char ID on the left, max hops stamp on the right
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            // 1. User nickname
                            Text(
                                text = nick,
                                style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                                color = accentText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(10.dp))
                            // 2. User ID (8-character tag)
                            Row(
                                modifier = Modifier
                                    .background(
                                        color = stitchColor.copy(alpha = 0.13f),
                                        shape = RoundedCornerShape(10.dp),
                                    )
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.collection_card_id_label),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.6.sp,
                                    ),
                                    color = accentText,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = tag,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.8.sp,
                                        fontSize = 13.sp,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }

                        Spacer(Modifier.width(12.dp))

                        // 3. Max hop count as a cute tilted circular postmark stamp
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            MaxHopStamp(
                                maxHops = user.maxHops,
                                stampColor = chipColor,
                                accentText = accentText,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.collection_card_max_hops_label),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = colors.inkSoft,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Soft pastel airmail stripe across the top of a QSL card. */
@Composable
private fun AirmailStripe(colorA: Color, colorB: Color) {
    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
        val h = size.height
        val seg = 16.dp.toPx()
        val skew = 6.dp.toPx()
        var x = -skew
        var i = 0
        while (x < size.width + skew) {
            val path = Path().apply {
                moveTo(x + skew, 0f)
                lineTo(x + seg + skew, 0f)
                lineTo(x + seg, h)
                lineTo(x, h)
                close()
            }
            if (i % 2 == 0) {
                drawPath(path, if ((i / 2) % 2 == 0) colorA else colorB)
            }
            x += seg
            i++
        }
    }
}

/** Three delicate wavy cancellation lines reminiscent of a postcard postmark. */
@Composable
private fun PostmarkWaves(color: Color) {
    Canvas(Modifier.width(34.dp).height(16.dp)) {
        val stroke = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
        val w = size.width
        val rows = listOf(0.22f, 0.5f, 0.78f)
        for (ry in rows) {
            val y = size.height * ry
            val path = Path().apply {
                moveTo(0f, y)
                quadraticTo(w * 0.25f, y - 2.6.dp.toPx(), w * 0.5f, y)
                quadraticTo(w * 0.75f, y + 2.6.dp.toPx(), w, y)
            }
            drawPath(path, color, style = stroke)
        }
    }
}

/** Cute tilted circular stamp highlighting the user's maximum hop count. */
@Composable
private fun MaxHopStamp(
    maxHops: Int,
    stampColor: Color,
    accentText: Color,
) {
    val rotation = if (maxHops % 2 == 0) -6f else 6f
    Box(
        modifier = Modifier
            .size(72.dp)
            .rotate(rotation),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            // Soft tinted wash inside the stamp
            drawCircle(color = stampColor.copy(alpha = 0.11f), radius = r - 2.dp.toPx(), center = center)
            // Outer crisp ring
            drawCircle(
                color = stampColor.copy(alpha = 0.68f),
                radius = r - 2.dp.toPx(),
                center = center,
                style = Stroke(width = 1.8.dp.toPx()),
            )
            // Inner delicate dashed ring
            drawCircle(
                color = stampColor.copy(alpha = 0.45f),
                radius = r - 6.5.dp.toPx(),
                center = center,
                style = Stroke(
                    width = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.5.dp.toPx())),
                ),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = stringResource(R.string.collection_card_stamp_top),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                ),
                color = accentText.copy(alpha = 0.85f),
                lineHeight = 9.sp,
            )
            Text(
                text = maxHops.toString(),
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = if (maxHops >= 100) 20.sp else 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                ),
                color = accentText,
                lineHeight = 25.sp,
            )
            Text(
                text = stringResource(R.string.collection_card_stamp_bottom),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                ),
                color = accentText.copy(alpha = 0.85f),
                lineHeight = 9.sp,
            )
        }
    }
}

@Composable
private fun EmptyCollection() {
    val colors = AppTheme.colors
    StitchedCard(
        Modifier.fillMaxWidth().padding(top = 24.dp),
        stitchColor = colors.stitchCoral,
    ) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Cute miniature QSL postcard illustration
            Canvas(Modifier.size(width = 76.dp, height = 54.dp)) {
                val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                // Back card peeking out slightly rotated feeling via offset
                drawRoundRect(
                    color = colors.stitchMint.copy(alpha = 0.3f),
                    topLeft = Offset(10.dp.toPx(), 2.dp.toPx()),
                    size = Size(58.dp.toPx(), 38.dp.toPx()),
                    cornerRadius = CornerRadius(8.dp.toPx()),
                )
                // Front postcard
                drawRoundRect(
                    color = colors.card,
                    topLeft = Offset(6.dp.toPx(), 10.dp.toPx()),
                    size = Size(60.dp.toPx(), 38.dp.toPx()),
                    cornerRadius = CornerRadius(8.dp.toPx()),
                )
                drawRoundRect(
                    color = colors.stitchCoral.copy(alpha = 0.8f),
                    topLeft = Offset(6.dp.toPx(), 10.dp.toPx()),
                    size = Size(60.dp.toPx(), 38.dp.toPx()),
                    cornerRadius = CornerRadius(8.dp.toPx()),
                    style = stroke,
                )
                // Cute stamp circle
                drawCircle(
                    color = colors.stitchCoral.copy(alpha = 0.45f),
                    radius = 7.dp.toPx(),
                    center = Offset(52.dp.toPx(), 23.dp.toPx()),
                )
                // Two soft text lines
                drawLine(
                    color = colors.stitchMint.copy(alpha = 0.7f),
                    start = Offset(15.dp.toPx(), 26.dp.toPx()),
                    end = Offset(38.dp.toPx(), 26.dp.toPx()),
                    strokeWidth = 2.6.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = colors.stitchMint.copy(alpha = 0.45f),
                    start = Offset(15.dp.toPx(), 35.dp.toPx()),
                    end = Offset(44.dp.toPx(), 35.dp.toPx()),
                    strokeWidth = 2.6.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                stringResource(R.string.collection_empty_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.collection_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.inkSoft,
                textAlign = TextAlign.Center,
            )
        }
    }
}
