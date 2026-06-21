package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme =
  darkColorScheme(
    primary = ElegantPrimary,
    secondary = ElegantSecondary,
    tertiary = ElegantTertiary,
    background = ElegantBackground,
    surface = ElegantSurface,
    onPrimary = ElegantTertiary, // High contrast deep purple text on primary color
    onSecondary = ElegantBackground,
    onBackground = ElegantTextOnDark,
    onSurface = ElegantTextOnDark,
    error = ElegantError
  )

private val LightColorScheme = DarkColorScheme // Default both light and dark to terminal slate theme for gorgeous brand consistency!

@Composable
fun MyApplicationTheme(
  darkTheme: Boolean = true, // Force our premium dark terminal theme for developer consistency
  dynamicColor: Boolean = false, // Keep developer branding colors instead of overriding them dynamically
  content: @Composable () -> Unit,
) {
  val colorScheme = DarkColorScheme

  MaterialTheme(colorScheme = colorScheme, typography = Typography, content = content)
}
