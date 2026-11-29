package com.asha.voicediary.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** ASHA Voice Diary colour tokens. Names match the design system's tokens.json. */
@Immutable
data class AshaColors(
    val surface: Color,
    val surfaceSoft: Color,
    val surfaceRaised: Color,
    val border: Color,
    val ink: Color,
    val inkMuted: Color,
    val brand: Color,
    val brandDeep: Color,
    val brandGlow: Color,
    val onBrand: Color,
    val brandInk: Color,
    val brandTint: Color,
    val marigold: Color,
    val onMarigold: Color,
    val marigoldInk: Color,
    val marigoldTint: Color,
    val success: Color,
    val successInk: Color,
    val successTint: Color,
    val danger: Color,
    val dangerInk: Color,
    val dangerTint: Color,
    val isDark: Boolean,
)

val LightAshaColors = AshaColors(
    surface = Color(0xFFFFFFFF),
    surfaceSoft = Color(0xFFFBF5F8),
    surfaceRaised = Color(0xFFFFFFFF),
    border = Color(0xFFEEDDE6),
    ink = Color(0xFF24121C),
    inkMuted = Color(0xFF6B5763),
    brand = Color(0xFFB0166A),
    brandDeep = Color(0xFF8E0F55),
    brandGlow = Color(0xFFE04A9C),
    onBrand = Color(0xFFFFFFFF),
    brandInk = Color(0xFFA3135F),
    brandTint = Color(0xFFFCE8F2),
    marigold = Color(0xFFF4A300),
    onMarigold = Color(0xFF24121C),
    marigoldInk = Color(0xFF8A5300),
    marigoldTint = Color(0xFFFFF1D6),
    success = Color(0xFF127A47),
    successInk = Color(0xFF127A47),
    successTint = Color(0xFFE2F4E9),
    danger = Color(0xFFB42318),
    dangerInk = Color(0xFFB42318),
    dangerTint = Color(0xFFFDE6E3),
    isDark = false,
)

val DarkAshaColors = AshaColors(
    surface = Color(0xFF160C12),
    surfaceSoft = Color(0xFF22141C),
    surfaceRaised = Color(0xFF2B1A24),
    border = Color(0xFF3B2733),
    ink = Color(0xFFF8EEF4),
    inkMuted = Color(0xFFC4AFBC),
    brand = Color(0xFFC41D77),
    brandDeep = Color(0xFF8E0F55),
    brandGlow = Color(0xFFE04A9C),
    onBrand = Color(0xFFFFFFFF),
    brandInk = Color(0xFFFF8FC8),
    brandTint = Color(0xFF3D1229),
    marigold = Color(0xFFF4A300),
    onMarigold = Color(0xFF24121C),
    marigoldInk = Color(0xFFFFC861),
    marigoldTint = Color(0xFF3A2608),
    success = Color(0xFF127A47),
    successInk = Color(0xFF5FD493),
    successTint = Color(0xFF10301F),
    danger = Color(0xFFC42A1F),
    dangerInk = Color(0xFFFF9B92),
    dangerTint = Color(0xFF3D1513),
    isDark = true,
)

val LocalAshaColors = staticCompositionLocalOf { LightAshaColors }
