package com.nga.next.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// NGA 官方绿（原 CSS 主色系，见 00-conventions §9.22）
private val NgaGreen = Color(0xFF1D7A46)
private val NgaGreenDark = Color(0xFF0E2A1C)
private val NgaAmber = Color(0xFFB26A00)

private val LightColors = lightColorScheme(
    primary = NgaGreen,
    secondary = NgaAmber,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF4FBF87),
    secondary = Color(0xFFE0A24B),
    surface = NgaGreenDark,
)

@Composable
fun NgaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
