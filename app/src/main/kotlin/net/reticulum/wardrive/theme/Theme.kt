package net.reticulum.wardrive.theme

import androidx.compose.ui.unit.dp
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Spinifex Gold, the Warrigal theme: gold and ochre on black.
internal val SpinifexGold = Color(0xFFC29A52)
internal val SpinifexOchre = Color(0xFFD96C34)
internal val SpinifexStar = Color(0xFFE6F0FF)
internal val SpinifexText = Color(0xFFF2E8DC)
internal val SpinifexMuted = Color(0xFFCFC5A4)
internal val SpinifexCard = Color(0xFF1C1708)
internal val SpinifexBar = Color(0xFF110E04)
internal val SpinifexLine = Color(0xFF3D3210)

private val DarkColors = darkColorScheme(
    primary = SpinifexGold,
    onPrimary = Color.Black,
    primaryContainer = SpinifexLine,
    onPrimaryContainer = SpinifexText,
    secondary = SpinifexOchre,
    onSecondary = Color.Black,
    secondaryContainer = SpinifexLine,
    onSecondaryContainer = SpinifexText,
    tertiary = SpinifexStar,
    onTertiary = Color.Black,
    background = Color.Black,
    onBackground = SpinifexText,
    surface = Color.Black,
    onSurface = SpinifexText,
    surfaceVariant = SpinifexCard,
    onSurfaceVariant = SpinifexMuted,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = SpinifexBar,
    surfaceContainer = SpinifexBar,
    surfaceContainerHigh = SpinifexCard,
    surfaceContainerHighest = SpinifexCard,
    outline = Color(0xFF8A7A45),
    outlineVariant = SpinifexLine,
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF7A5600),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDF9E),
    onPrimaryContainer = Color(0xFF261900),
    secondary = Color(0xFF9A4214),
    onSecondary = Color.White,
    tertiary = Color(0xFF41617F),
    onTertiary = Color.White,
    background = Color(0xFFFFF8F0),
    onBackground = Color(0xFF1F1B13),
    surface = Color(0xFFFFF8F0),
    onSurface = Color(0xFF1F1B13),
    surfaceVariant = Color(0xFFEFE1C8),
    onSurfaceVariant = Color(0xFF4F4630),
    outline = Color(0xFF817660),
    outlineVariant = Color(0xFFD3C5A8),
)

// Pill chips and main buttons, softly rounded cards, as in Warrigal chat.
private val WarrigalShapes = Shapes(
    small = RoundedCornerShape(50),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(50),
)

@Composable
fun WardriveTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        shapes = WarrigalShapes,
        content = content,
    )
}
