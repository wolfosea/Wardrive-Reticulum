package net.reticulum.wardrive.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val WardriveGreen = Color(0xFF4CAF50)
private val WardriveGreenDark = Color(0xFF388E3C)

private val LightColors = lightColorScheme(
    primary = WardriveGreen,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC8E6C9),
)

private val DarkColors = darkColorScheme(
    primary = WardriveGreenDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1B5E20),
)

@Composable
fun WardriveTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
