package com.asha.voicediary.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Colours. Warm paper, deep ink, one calm primary, one accent for "needs you", one danger. See DESIGN.md. */
object C {
    val Paper = Color(0xFFF7F3EC)
    val Surface = Color(0xFFFFFFFF)
    val Ink = Color(0xFF1E1A15)
    val InkSoft = Color(0xFF6B6259)
    val Line = Color(0x1A1E1A15)
    val Primary = Color(0xFF0E6B4E)
    val PrimarySoft = Color(0xFFE2F0E9)
    val Accent = Color(0xFFC75D12)
    val AccentSoft = Color(0xFFFBEADB)
    val Danger = Color(0xFFB42318)
    val DangerSoft = Color(0xFFFDE8E6)
}

/**
 * Type scale. Weight + size + leading as a set (apple-design §15).
 * No negative letter-spacing anywhere: it breaks Devanagari conjuncts and matras.
 * Line heights are generous because Hindi has tall ascenders and descenders.
 */
object T {
    val Hero = TextStyle(fontSize = 28.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, color = C.Ink)
    val Title = TextStyle(fontSize = 21.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold, color = C.Ink)
    val Body = TextStyle(fontSize = 18.sp, lineHeight = 27.sp, color = C.Ink)
    val Caption = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.2.sp, fontWeight = FontWeight.Medium, color = C.InkSoft)
    /** Tabular figures so ₹ amounts and counts don't jiggle when they change. */
    val Number = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum", color = C.Ink)
}

/** Motion tokens from emil-design-eng. Never ease-in; UI stays under 300 ms except sheets. */
object Motion {
    val EaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
    val EaseInOut = CubicBezierEasing(0.77f, 0f, 0.175f, 1f)
}

/** Press feedback: a subtle 0.97 scale (100 ms in, 160 ms out), no Material ripple. */
fun Modifier.pressable(role: Role = Role.Button, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(
        if (pressed) 0.97f else 1f,
        tween(if (pressed) 100 else 160, easing = Motion.EaseOut), label = "press",
    )
    graphicsLayer { scaleX = s; scaleY = s }
        .clickable(interactionSource = source, indication = null, role = role, onClick = onClick)
}

@Composable
fun AshaTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = lightColorScheme(
        primary = C.Primary, onPrimary = Color.White, primaryContainer = C.PrimarySoft,
        secondary = C.Accent, secondaryContainer = C.AccentSoft,
        background = C.Paper, surface = C.Surface, onBackground = C.Ink, onSurface = C.Ink,
        surfaceVariant = C.Paper, outline = C.Line, error = C.Danger,
    ),
    content = content,
)
