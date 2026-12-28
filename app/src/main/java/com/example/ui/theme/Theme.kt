package com.example.ui.theme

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

private val TubeFlowDarkColorScheme =
  darkColorScheme(
    primary = CoralPrimaryDark,
    onPrimary = Color(0xFF280005),
    primaryContainer = CoralContainerDark,
    onPrimaryContainer = Color(0xFFFFDADE),
    secondary = ShieldGreenDark,
    onSecondary = Color(0xFF052E16),
    background = ObsidianBg,
    onBackground = ObsidianText,
    surface = ObsidianSurface,
    onSurface = ObsidianText,
    surfaceVariant = ObsidianSurfaceElevated,
    onSurfaceVariant = ObsidianTextMuted,
    outline = ObsidianOutline,
    outlineVariant = Color(0xFF282B33),
  )

private val TubeFlowLightColorScheme =
  lightColorScheme(
    primary = CoralPrimary,
    onPrimary = Color.White,
    primaryContainer = CoralContainerLight,
    onPrimaryContainer = Color(0xFF4A060E),
    secondary = ShieldGreenLight,
    onSecondary = Color.White,
    background = LightBg,
    onBackground = LightText,
    surface = LightSurface,
    onSurface = LightText,
    surfaceVariant = Color(0xFFECEEF3),
    onSurfaceVariant = LightTextMuted,
    outline = LightOutline,
    outlineVariant = Color(0xFFE7E9EE),
  )

@Composable
fun TubeFlowTheme(
  darkTheme: Boolean = isSystemInDarkTheme(),
  dynamicColor: Boolean = false,
  content: @Composable () -> Unit,
) {
  val colorScheme =
    when {
      dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
        val context = LocalContext.current
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
      }
      darkTheme -> TubeFlowDarkColorScheme
      else -> TubeFlowLightColorScheme
    }

  MaterialTheme(colorScheme = colorScheme, typography = Typography, content = content)
}
