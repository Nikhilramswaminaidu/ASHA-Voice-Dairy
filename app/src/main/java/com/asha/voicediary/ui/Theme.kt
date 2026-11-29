package com.asha.voicediary.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import com.asha.voicediary.ui.theme.AshaTypography
import com.asha.voicediary.ui.theme.LightAshaColors

/**
 * Short names for the design-system tokens (ui/theme/Color.kt, tokens.json). Each colour means one thing:
 * rose (Primary) = the app and its actions, green (Success) = saved, red (Danger) = danger only,
 * marigold (Money) = money, and its tint (AccentSoft) = missing / pending.
 * ponytail: light theme only, because these are static; read Asha.colors in composables if dark mode is needed.
 */
object C {
    private val t = LightAshaColors
    val Paper = t.surfaceSoft
    val Surface = t.surface
    val Ink = t.ink
    val InkSoft = t.inkMuted
    val Line = t.border
    val Primary = t.brand
    val PrimaryDeep = t.brandDeep
    val PrimaryGlow = t.brandGlow
    val PrimarySoft = t.brandTint
    val Accent = t.marigoldInk
    val AccentSoft = t.marigoldTint
    val Money = t.marigoldInk
    val MoneySoft = t.marigoldTint
    val Success = t.success
    val SuccessSoft = t.successTint
    val Danger = t.danger
    val DangerSoft = t.dangerTint
}

/**
 * Type scale on the design-system fonts: Baloo 2 for headings and figures, Mukta for reading text.
 * Sizes stay a step above the token sheet for a bright doorstep. No negative letter-spacing anywhere:
 * it breaks Devanagari conjuncts and matras.
 */
object T {
    private val a = AshaTypography
    val Hero = a.title.copy(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold, color = C.Ink)
    val Title = a.heading.copy(fontSize = 21.sp, lineHeight = 28.sp, color = C.Ink)
    val Body = a.bodyLarge.copy(fontWeight = FontWeight.Normal, color = C.Ink)
    val Caption = a.subtitle.copy(fontSize = 13.sp, lineHeight = 18.sp, color = C.InkSoft)
    /** Tabular figures so ₹ amounts and counts don't jiggle when they change. */
    val Number = a.heading.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum", color = C.Ink)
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
