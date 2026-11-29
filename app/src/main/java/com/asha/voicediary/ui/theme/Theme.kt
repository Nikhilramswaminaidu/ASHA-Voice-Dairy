package com.asha.voicediary.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.unit.dp

/** Read tokens anywhere inside AshaTheme: Asha.colors.brand, Asha.type.title */
object Asha {
    val colors: AshaColors
        @Composable @ReadOnlyComposable get() = LocalAshaColors.current
    val type: AshaType
        @Composable @ReadOnlyComposable get() = LocalAshaType.current
}

object AshaSpace {
    val s1 = 4.dp   // Hindi label to English subtitle
    val s2 = 8.dp   // icon to label
    val s3 = 12.dp  // between rows and tiles
    val s4 = 16.dp  // screen side padding, card padding
    val s5 = 20.dp  // inside alert and money card
    val s6 = 24.dp  // between sections
    val s8 = 32.dp  // around the hero mic
    val s12 = 48.dp // top inset of full-screen states
}

object AshaRadius {
    val sm = 10.dp
    val md = 16.dp
    val lg = 22.dp
    val xl = 28.dp
}

object AshaSize {
    val screenBase = 360.dp
    val targetMin = 56.dp
    val targetHero = 72.dp
    val micHero = 168.dp
    val micCompact = 104.dp
    val icon = 28.dp
    val navHeight = 72.dp
    val row = 72.dp
}

@Composable
fun AshaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val c = if (darkTheme) DarkAshaColors else LightAshaColors
    val scheme = if (darkTheme) {
        darkColorScheme(
            primary = c.brand, onPrimary = c.onBrand, primaryContainer = c.brandTint, onPrimaryContainer = c.brandInk,
            secondary = c.marigold, onSecondary = c.onMarigold,
            secondaryContainer = c.brandTint, onSecondaryContainer = c.brandInk, // selected chips: rose, not M3 lavender
            background = c.surface, onBackground = c.ink, surface = c.surface, onSurface = c.ink,
            surfaceVariant = c.surfaceSoft, onSurfaceVariant = c.inkMuted, outline = c.border,
            error = c.danger, onError = c.onBrand,
        )
    } else {
        lightColorScheme(
            primary = c.brand, onPrimary = c.onBrand, primaryContainer = c.brandTint, onPrimaryContainer = c.brandInk,
            secondary = c.marigold, onSecondary = c.onMarigold,
            secondaryContainer = c.brandTint, onSecondaryContainer = c.brandInk, // selected chips: rose, not M3 lavender
            background = c.surface, onBackground = c.ink, surface = c.surface, onSurface = c.ink,
            surfaceVariant = c.surfaceSoft, onSurfaceVariant = c.inkMuted, outline = c.border,
            error = c.danger, onError = c.onBrand,
        )
    }
    val t = AshaTypography
    val m3Type = Typography(
        displaySmall = t.greeting, headlineMedium = t.title, titleLarge = t.heading,
        bodyLarge = t.bodyLarge, bodyMedium = t.body, bodySmall = t.subtitle,
        labelLarge = t.button, labelMedium = t.label, labelSmall = t.label,
    )
    CompositionLocalProvider(LocalAshaColors provides c, LocalAshaType provides t) {
        MaterialTheme(colorScheme = scheme, typography = m3Type, content = content)
    }
}
