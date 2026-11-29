package com.asha.voicediary.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.asha.voicediary.R

/*
 * Fonts in res/font (Google Fonts, OFL). Both cover Devanagari and Latin.
 *   Baloo 2: one variable file (baloo2.ttf, Google ships no static cuts); each weight is a variation of it.
 *   Mukta:   mukta_regular.ttf, mukta_medium.ttf, mukta_bold.ttf
 */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun baloo(w: FontWeight) = Font(R.font.baloo2, w, variationSettings = FontVariation.Settings(FontVariation.weight(w.weight)))
val Baloo2 = FontFamily(baloo(FontWeight.SemiBold), baloo(FontWeight.Bold), baloo(FontWeight.ExtraBold))

val Mukta = FontFamily(
    Font(R.font.mukta_regular, FontWeight.Normal),
    Font(R.font.mukta_medium, FontWeight.Medium),
    Font(R.font.mukta_bold, FontWeight.Bold),
)

/** The nine text styles. Names match tokens.json type styles. */
@Immutable
data class AshaType(
    val greeting: TextStyle,
    val title: TextStyle,
    val heading: TextStyle,
    val figure: TextStyle,
    val button: TextStyle,
    val bodyLarge: TextStyle,
    val body: TextStyle,
    val subtitle: TextStyle,
    val label: TextStyle,
)

val AshaTypography = AshaType(
    greeting = TextStyle(fontFamily = Baloo2, fontWeight = FontWeight.ExtraBold, fontSize = 32.sp, lineHeight = 36.sp),
    title = TextStyle(fontFamily = Baloo2, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp),
    heading = TextStyle(fontFamily = Baloo2, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp),
    figure = TextStyle(fontFamily = Baloo2, fontWeight = FontWeight.ExtraBold, fontSize = 44.sp, lineHeight = 48.sp),
    button = TextStyle(fontFamily = Baloo2, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontFamily = Mukta, fontWeight = FontWeight.Medium, fontSize = 18.sp, lineHeight = 26.sp),
    body = TextStyle(fontFamily = Mukta, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    subtitle = TextStyle(fontFamily = Mukta, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    label = TextStyle(fontFamily = Mukta, fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 16.sp),
)

val LocalAshaType = staticCompositionLocalOf { AshaTypography }
