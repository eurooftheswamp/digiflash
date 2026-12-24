package com.digiflash.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val ObsidianBg = Color(0xFF0D0D0F)
val CardBg = Color(0xFF17171B)
val ElevatedBg = Color(0xFF212128)
val SubtleBorder = Color(0xFF2C2C35)
val AmberAccent = Color(0xFFFF9E2C)
val AmberSoft = Color(0x33FF9E2C)
val TextPrimary = Color(0xFFF5F5F7)
val TextMuted = Color(0xFF9A9AA6)

private val DigiFlashDarkScheme = darkColorScheme(
    primary = AmberAccent,
    onPrimary = Color.Black,
    secondary = Color(0xFFFFC168),
    background = ObsidianBg,
    surface = CardBg,
    onBackground = TextPrimary,
    onSurface = TextPrimary,
)

@Composable
fun DigiFlashTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DigiFlashDarkScheme,
        content = content,
    )
}
