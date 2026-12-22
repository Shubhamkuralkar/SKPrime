package com.shubham.speakingclock.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val Light = lightColorScheme(
    primary = Color(0xFF1F5FA8), onPrimary = Color.White,
    primaryContainer = Color(0xFFD5E3FF), onPrimaryContainer = Color(0xFF001B3D),
    secondary = Color(0xFF00897B), secondaryContainer = Color(0xFFB2DFDB),
    tertiary = Color(0xFFE65100), tertiaryContainer = Color(0xFFFFDBC8),
    background = Color(0xFFF7F9FC), surface = Color(0xFFF7F9FC),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFA7C8FF), onPrimary = Color(0xFF003063),
    primaryContainer = Color(0xFF00468C), onPrimaryContainer = Color(0xFFD5E3FF),
    secondary = Color(0xFF80CBC4), secondaryContainer = Color(0xFF00504A),
    tertiary = Color(0xFFFFB68E), tertiaryContainer = Color(0xFF7A3000),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
