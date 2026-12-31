package at.stefl.kinora.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** The colours of the design. Each stands for one kind of thing, see design/. */
@Immutable
data class Palette(
    val dark: Boolean,
    val background: Color,
    val card: Color,
    val text: Color,
    val quiet: Color,
    /** Movement and distance. */
    val lake: Color,
    val onLake: Color,
    /** A lighter lake, for what is not today. */
    val shallow: Color,
    val pale: Color,
    /** Now, today, the best one, energy. */
    val sun: Color = Color(0xFFE8934A),
    val sunPale: Color,
    val heart: Color,
    /** Night and recovery. */
    val dusk: Color,
    val moss: Color = Color(0xFF7A9C86),
    val dream: Color = Color(0xFFA9C3E6),
    val light: Color = Color(0xFF6F8CC4),
    val deep: Color,
    val awake: Color = Color(0xFFF0B98D),
) {
    val zones: List<Color>
        get() =
            listOf(
                if (dark) Color(0xFF3B6B6C) else Color(0xFFBCD9D5),
                Color(0xFF8DBDB8),
                Color(0xFF4F9A9C),
                sun,
                heart,
            )

    companion object {
        val Light =
            Palette(
                dark = false,
                background = Color(0xFFEAF1EE),
                card = Color.White,
                text = Color(0xFF17302F),
                quiet = Color(0xFF4F6665),
                lake = Color(0xFF1C626B),
                onLake = Color.White,
                shallow = Color(0xFFA5CBC7),
                pale = Color(0xFFE0EDEA),
                sunPale = Color(0xFFFBECDC),
                heart = Color(0xFFD2574F),
                dusk = Color(0xFF5A6FA8),
                deep = Color(0xFF3A5494),
            )
        val Dark =
            Palette(
                dark = true,
                background = Color(0xFF071A1E),
                card = Color(0xFF10292E),
                text = Color(0xFFE6F0EE),
                quiet = Color(0xFFA3BCBA),
                lake = Color(0xFF63B3B1),
                onLake = Color(0xFF06171A),
                shallow = Color(0xFF2F6468),
                pale = Color(0xFF1D424A),
                sunPale = Color(0xFF3B2F22),
                heart = Color(0xFFE77A71),
                dusk = Color(0xFF93A8DE),
                deep = Color(0xFF4C6BB5),
            )
        /** The watch. Google Play accepts only apps with a black background there. */
        val Watch = Dark.copy(background = Color.Black)
    }
}

val LocalPalette = staticCompositionLocalOf { Palette.Light }

/** The colours of where we are. */
val palette: Palette
    @Composable get() = LocalPalette.current

@OptIn(ExperimentalTextApi::class)
private fun hanken(weight: FontWeight) =
    Font(
        R.font.hanken_grotesk,
        weight,
        variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
    )

val Hanken =
    FontFamily(
        hanken(FontWeight.Light),
        hanken(FontWeight.Normal),
        hanken(FontWeight.Medium),
        hanken(FontWeight.SemiBold),
        hanken(FontWeight.Bold),
    )

/** The icons of the design: one line, 24 units, round ends. */
object Icons {
    private fun icon(name: String, path: String, filled: Boolean = false) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(
                addPathNodes(path),
                fill = if (filled) SolidColor(Color.Black) else null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()

    val Day = icon("day", "M3 16c3-5 5-8 7-8s3 5 5 5 3-2 6 3M3 20h18")
    val Training = icon("training", "M4 12h4l3-8 4 16 3-8h3")
    val Play = icon("play", "M8 5l11 7-11 7z", filled = true)
    val Sleep = icon("sleep", "M19 14a8 8 0 1 1-9-10 6.5 6.5 0 0 0 9 10z")
    private const val HEART = "M12 20s-8-5-8-11a4.4 4.4 0 0 1 8-2 4.4 4.4 0 0 1 8 2c0 6-8 11-8 11z"
    val Body = icon("body", HEART)
    val Heart = icon("heart", HEART, filled = true)
    val Flame =
        icon(
            "flame",
            "M12 3c1 4 6 6 6 11a6 6 0 0 1-12 0c0-3 2-4 3-6 1 1 2 2 2 3 1-2 1-5 1-8z",
            filled = true,
        )
    val Stairs = icon("stairs", "M3 19h5v-5h5V9h5V4h3")
    val Back = icon("back", "M15 5l-7 7 7 7")
    val Next = icon("next", "M9 5l7 7-7 7")
    val More = icon("more", "M12 5.5v.01M12 12v.01M12 18.5v.01")
    val Gear = icon("gear", "M4 7h9M17 7h3M4 17h3M11 17h9M15 4.500v5M9 14.500v5")
    val Plus = icon("plus", "M12 5v14M5 12h14")
    val Check = icon("check", "M5 12.500l4.500 4.500L19 7.500")
    val Pause = icon("pause", "M9 6v12M15 6v12")
    val Lap = icon("lap", "M6 21V4M6 5h12l-3 4 3 4H6")
    val Stop = icon("stop", "M7 7h10v10H7z", filled = true)
    val Whole = icon("whole", "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5")
    val Share = icon("share", "M12 15V4M8 7.500L12 4l4 3.500M5 13v6h14v-6")
    private const val RUNNER = "M13.700 4.300a1.800 1.800 0 1 0 3.600 0 1.800 1.800 0 1 0-3.600 0"
    val Run =
        icon(
            "run",
            RUNNER +
                "M6 11.500l2.500-3.200 4-.3-2.300 6 3.600 2.600-1 5M12.500 8l2.500 3h3.500M9.800 15L8 18H4",
        )
    val Walk =
        icon(
            "walk",
            "M11.200 4a1.800 1.800 0 1 0 3.600 0 1.800 1.800 0 1 0-3.600 0" +
                "M12.500 8.500l-2 6-2.500 6.500M10.700 14l3.300 2.700 1 4.300M12.500 8.500l-4 2-1 3M12.700 9l2.300 2.700 3 .8",
        )
    val Hike =
        icon("hike", "M2.500 19l6.500-11 4 6.500 2.500-4L21.500 19zM9 8V3.500l3.500 1.500L9 6.500")
    val Ride =
        icon(
            "ride",
            "M2 16a3.800 3.800 0 1 0 7.600 0 3.800 3.800 0 1 0-7.600 0" +
                "M14.400 16a3.800 3.800 0 1 0 7.600 0 3.800 3.800 0 1 0-7.600 0" +
                "M5.800 16l3.400-7h6l3 7M9.200 9l3 7H5.800M12.200 16l3-7M7.700 6.500h3M15.200 9l-1-3.500h2.800",
        )
    val Strength =
        icon(
            "strength",
            "M8 12h8M8 6.500v11M16 6.500v11M5 8.500v7M19 8.500v7M2.500 11v2M21.500 11v2",
        )
    val Other =
        icon(
            "other",
            "M4.500 13.500a7.500 7.500 0 1 0 15 0 7.500 7.500 0 1 0-15 0M12 9.500v4l2.500 1.500M10 2.500h4",
        )
    val Steps =
        icon(
            "steps",
            "M8 4c2 0 3 2 2.500 5L10 12H7L6 8c-.5-2 .5-4 2-4zM7 15h3v1.500a1.500 1.500 0 0 1-3 0zM16 8c1.500 0 2.500 2 2 4l-1 4h-3l-.5-3c-.5-3 .5-5 2.500-5zM14 19h3v.500a1.500 1.500 0 0 1-3 0z",
        )
}
