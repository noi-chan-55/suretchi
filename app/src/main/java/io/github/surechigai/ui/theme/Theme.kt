package io.github.surechigai.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Pastel "laundry day" palette: mint, coral pink, cream with polka dots. */
object Palette {
    val Mint = Color(0xFF8FD3C9)
    val MintDeep = Color(0xFF3B8F83)
    val MintSoft = Color(0xFFDDF2EE)
    val Coral = Color(0xFFF19A8E)
    val CoralDeep = Color(0xFFC9604F)
    val CoralSoft = Color(0xFFFDE6E2)
    val Cream = Color(0xFFFBF7F1)
    val Dot = Color(0xFFEDE3D6)
    val Ink = Color(0xFF4B4646)
    val InkSoft = Color(0xFF857D78)

    /** Deeper tones for filled chips/buttons so white text keeps ~4:1 contrast. */
    val MintChip = Color(0xFF388C80)
    val CoralChip = Color(0xFFD86F61)
    val TopBarInk = Color(0xFF1F4D46)

    val NightBg = Color(0xFF1B2422)
    val NightDot = Color(0xFF243230)
    val NightCard = Color(0xFF26332F)
    val NightBar = Color(0xFF2E5751)
}

@Immutable
data class SurechigaiColors(
    val topBar: Color,
    val onTopBar: Color,
    val dot: Color,
    val card: Color,
    val stitchMint: Color,
    val stitchCoral: Color,
    val chipMint: Color,
    val chipCoral: Color,
    val onChip: Color,
    val inkSoft: Color,
)

private val LightExtra = SurechigaiColors(
    topBar = Palette.Mint,
    onTopBar = Palette.TopBarInk,
    dot = Palette.Dot,
    card = Color.White,
    stitchMint = Palette.Mint,
    stitchCoral = Palette.Coral,
    chipMint = Palette.MintChip,
    chipCoral = Palette.CoralChip,
    onChip = Color.White,
    inkSoft = Palette.InkSoft,
)

private val DarkExtra = SurechigaiColors(
    topBar = Palette.NightBar,
    onTopBar = Color(0xFFEAF6F3),
    dot = Palette.NightDot,
    card = Palette.NightCard,
    stitchMint = Color(0xFF5FA79C),
    stitchCoral = Color(0xFFC07A70),
    chipMint = Color(0xFF3F7D74),
    chipCoral = Color(0xFFB0675D),
    onChip = Color(0xFFF5F5F5),
    inkSoft = Color(0xFFA9B3B0),
)

private val LightScheme = lightColorScheme(
    primary = Palette.MintDeep,
    onPrimary = Color.White,
    primaryContainer = Palette.MintSoft,
    onPrimaryContainer = Color(0xFF1E4C45),
    secondary = Palette.CoralDeep,
    onSecondary = Color.White,
    secondaryContainer = Palette.CoralSoft,
    onSecondaryContainer = Color(0xFF5E2A22),
    tertiary = Palette.Coral,
    background = Palette.Cream,
    onBackground = Palette.Ink,
    surface = Palette.Cream,
    onSurface = Palette.Ink,
    surfaceVariant = Color(0xFFF2ECE4),
    onSurfaceVariant = Palette.InkSoft,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color.White,
    surfaceContainer = Color.White,
    outline = Color(0xFFCFC5B9),
    outlineVariant = Color(0xFFE6DDD1),
    error = Color(0xFFB3261E),
)

private val DarkScheme = darkColorScheme(
    primary = Palette.Mint,
    onPrimary = Color(0xFF103A34),
    primaryContainer = Color(0xFF2E5751),
    onPrimaryContainer = Color(0xFFD5F1EC),
    secondary = Palette.Coral,
    onSecondary = Color(0xFF4A1C15),
    secondaryContainer = Color(0xFF5B3029),
    onSecondaryContainer = Color(0xFFFFDAD4),
    tertiary = Palette.Coral,
    background = Palette.NightBg,
    onBackground = Color(0xFFE4E9E7),
    surface = Palette.NightBg,
    onSurface = Color(0xFFE4E9E7),
    surfaceVariant = Color(0xFF2B3734),
    onSurfaceVariant = Color(0xFFA9B3B0),
    surfaceContainerHigh = Palette.NightCard,
    surfaceContainerHighest = Palette.NightCard,
    surfaceContainer = Palette.NightCard,
    outline = Color(0xFF55625F),
    outlineVariant = Color(0xFF3A4744),
)

private val AppTypography = Typography().run {
    copy(
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.Bold),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp),
        bodyLarge = bodyLarge.copy(lineHeight = 26.sp),
    )
}

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

val LocalSurechigaiColors = staticCompositionLocalOf { LightExtra }

/** Small label style used for chips ("LAUNDRY DAY" style badges). */
val ChipTextStyle = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)

@Composable
fun SurechigaiTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSurechigaiColors provides if (dark) DarkExtra else LightExtra) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}

object AppTheme {
    val colors: SurechigaiColors
        @Composable get() = LocalSurechigaiColors.current
}
