package at.stefl.kinora.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import at.stefl.kinora.shared.Hanken
import at.stefl.kinora.shared.LocalPalette
import at.stefl.kinora.shared.Palette

/** The type of the design: numbers large and light, their labels small. */
object Type {
    val huge =
        TextStyle(
            fontFamily = Hanken,
            fontSize = 120.sp,
            fontWeight = FontWeight.Light,
            letterSpacing = (-0.055).em,
        )
    val hero =
        TextStyle(
            fontFamily = Hanken,
            fontSize = 76.sp,
            fontWeight = FontWeight.Light,
            letterSpacing = (-0.05).em,
        )
    val live =
        TextStyle(
            fontFamily = Hanken,
            fontSize = 52.sp,
            fontWeight = FontWeight.Light,
            letterSpacing = (-0.04).em,
        )
    val headline =
        TextStyle(
            fontFamily = Hanken,
            fontSize = 34.sp,
            lineHeight = 39.sp,
            letterSpacing = (-0.025).em,
        )
    val number =
        TextStyle(
            fontFamily = Hanken,
            fontSize = 31.sp,
            lineHeight = 35.sp,
            letterSpacing = (-0.03).em,
        )
    val numberSmall =
        TextStyle(
            fontFamily = Hanken,
            fontSize = 25.sp,
            lineHeight = 30.sp,
            letterSpacing = (-0.025).em,
        )
    val sentence =
        TextStyle(
            fontFamily = Hanken,
            fontSize = 24.sp,
            lineHeight = 29.sp,
            letterSpacing = (-0.015).em,
        )
    val title =
        TextStyle(
            fontFamily = Hanken,
            fontSize = 20.sp,
            lineHeight = 25.sp,
            fontWeight = FontWeight.SemiBold,
        )
    val body = TextStyle(fontFamily = Hanken, fontSize = 17.sp, lineHeight = 23.sp)
    val label = TextStyle(fontFamily = Hanken, fontSize = 16.sp, lineHeight = 21.sp)
    val button = TextStyle(fontFamily = Hanken, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
fun KinoraTheme(content: @Composable () -> Unit) {
    val p = if (isSystemInDarkTheme()) Palette.Dark else Palette.Light
    val base = if (p.dark) darkColorScheme() else lightColorScheme()
    MaterialTheme(
        colorScheme =
            base.copy(
                primary = p.lake,
                onPrimary = p.onLake,
                primaryContainer = p.pale,
                onPrimaryContainer = p.text,
                secondaryContainer = p.pale,
                onSecondaryContainer = p.text,
                background = p.background,
                onBackground = p.text,
                surface = p.background,
                onSurface = p.text,
                onSurfaceVariant = p.quiet,
                surfaceVariant = p.pale,
                surfaceContainer = p.card,
                surfaceContainerLow = p.card,
                surfaceContainerHigh = p.card,
                surfaceContainerHighest = p.pale,
                outline = p.quiet,
                outlineVariant = p.pale,
                error = p.heart,
            ),
        typography =
            Typography().run {
                copy(
                    bodyLarge = Type.body,
                    bodyMedium = Type.label,
                    bodySmall = bodySmall.copy(fontFamily = Hanken),
                    labelLarge = Type.button.copy(fontSize = 16.sp),
                    headlineSmall = Type.sentence,
                    titleLarge = Type.title,
                )
            },
    ) {
        CompositionLocalProvider(
            LocalPalette provides p,
            LocalContentColor provides p.text,
            LocalTextStyle provides Type.body.copy(color = p.text),
            content = content,
        )
    }
}
