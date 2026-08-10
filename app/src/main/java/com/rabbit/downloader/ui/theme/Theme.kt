package com.rabbit.downloader.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = RabbitGazePrimary,
    secondary = RabbitGazeSecondary,
    tertiary = RabbitGazePrimary,
    background = RabbitGazeBackground,
    surface = RabbitGazeSurface,
    onPrimary = RabbitGazeOnPrimary,
    onSecondary = RabbitGazeOnPrimary,
    onBackground = RabbitGazeOnBackground,
    onSurface = RabbitGazeOnSurface,
    surfaceVariant = RabbitGazeSurface, // Ensure value containers are also dark
    onSurfaceVariant = RabbitGazeOnSurface
)

private val LightColorScheme = lightColorScheme(
    primary = RabbitTeal, // Changed from Purple to Teal as per user request
    secondary = RabbitPurple, // Secondary can be purple for subtle accents
    tertiary = Tertiary40,
    background = androidx.compose.ui.graphics.Color(0xFFF5F5F5),
    surface = androidx.compose.ui.graphics.Color.White,
    onPrimary = androidx.compose.ui.graphics.Color.White,
    onSecondary = androidx.compose.ui.graphics.Color.White,
    onBackground = androidx.compose.ui.graphics.Color(0xFF1C1B1F),
    onSurface = androidx.compose.ui.graphics.Color(0xFF1C1B1F)
)

@Composable
fun RabbitDownloaderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Enable dynamic color for adaptive theming
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            // Android 15 (API 35) and above ignore window.statusBarColor / navigationBarColor and
            // always draw edge-to-edge, so we only drive the system bar icon appearance here.
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
