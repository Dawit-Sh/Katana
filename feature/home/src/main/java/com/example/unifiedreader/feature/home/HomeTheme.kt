package com.example.unifiedreader.feature.home

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** Home's three layouts, as the board names and describes them in the Layout and colour sheet. */
enum class HomeLayout(val title: String, val description: String) {
    Overview("Overview", "Figures first, then your book, then every chart."),
    Shelf("Shelf", "Your books first, figures in a slim side rail."),
    Stats("Stats", "The charts big, for looking back."),
}

/**
 * The board's six colour themes: the goal card's gradient, the accent (goal ring, streak), the heat grid, the phone's
 * colour in the charts and the highlight, each with its dark and light value.
 */
enum class HomeColour(
    val title: String,
    internal val goal: LongArray,
    internal val accent: LongArray,
    internal val heat: LongArray,
    internal val phone: LongArray,
    internal val highlight: LongArray,
) {
    Lime("Lime", longArrayOf(0xFF7FD35A, 0xFF2F8F2A, 0xFF17561A), longArrayOf(0xFFC8F26A, 0xFF7CB518), longArrayOf(0xFFFF7AB8, 0xFFFF7AB8), longArrayOf(0xFFFF9A3C, 0xFFF07A12), longArrayOf(0xFF3D6BFF, 0xFF3D6BFF)),
    Ocean("Ocean", longArrayOf(0xFF6FB4FF, 0xFF2563EB, 0xFF13307A), longArrayOf(0xFF7CC4FF, 0xFF1F78D1), longArrayOf(0xFF4FA3FF, 0xFF2B7FE0), longArrayOf(0xFFFF9A3C, 0xFFF07A12), longArrayOf(0xFFC8F26A, 0xFF6AA214)),
    Rose("Rose", longArrayOf(0xFFFF9CC8, 0xFFE0457F, 0xFF7A1440), longArrayOf(0xFFFF9CC8, 0xFFD63A7D), longArrayOf(0xFFFF6F91, 0xFFE0457F), longArrayOf(0xFFFFB347, 0xFFE8860C), longArrayOf(0xFF8B7BFF, 0xFF6D5CE8)),
    Ember("Ember", longArrayOf(0xFFFFBD6B, 0xFFEA6A1F, 0xFF7A2A0C), longArrayOf(0xFFFFBD6B, 0xFFD9620F), longArrayOf(0xFFFF8A3D, 0xFFE8620C), longArrayOf(0xFFB79CFF, 0xFF7B5CE0), longArrayOf(0xFF59DDE6, 0xFF14A7B3)),
    Violet("Violet", longArrayOf(0xFFC3ADFF, 0xFF7048E8, 0xFF2E1A78), longArrayOf(0xFFC3ADFF, 0xFF6D43E0), longArrayOf(0xFFA385FF, 0xFF7B5CE0), longArrayOf(0xFFFF9A3C, 0xFFF07A12), longArrayOf(0xFFFFD84D, 0xFFC99A00)),
    Mono("Mono", longArrayOf(0xFF77777D, 0xFF3A3A40, 0xFF1B1B1E), longArrayOf(0xFFF3F1ED, 0xFF111113), longArrayOf(0xFFBDBAB4, 0xFF6F6C67), longArrayOf(0xFF8D8A85, 0xFF9A9792), longArrayOf(0xFFF3F1ED, 0xFF111113)),
}

/** The board's app tokens for one colour theme, dark or light. */
@Immutable
data class HomePalette(
    val dark: Boolean,
    val bg: Color,
    val panel: Color,
    val panel2: Color,
    val line: Color,
    val ink: Color,
    val mute: Color,
    val faint: Color,
    val pc: Color,
    val phone: Color,
    val accent: Color,
    val heat: Color,
    val highlight: Color,
    val cyan: Color,
    val wordNew: Color,
    val wordLearning: Color,
    val wordLearned: Color,
    val up: Color,
    val goal: List<Color>,
    val pieFill: List<Color>,
    val pieText: List<Color>,
)

fun homePalette(colour: HomeColour, dark: Boolean): HomePalette {
    val i = if (dark) 0 else 1
    return HomePalette(
        dark = dark,
        bg = Color(if (dark) 0xFF0C0C0E else 0xFFEFEEEB),
        panel = Color(if (dark) 0xFF151517 else 0xFFFFFFFF),
        panel2 = Color(if (dark) 0xFF1D1D20 else 0xFFF5F4F1),
        line = Color(if (dark) 0xFF26262A else 0xFFE3E1DC),
        ink = Color(if (dark) 0xFFF3F1ED else 0xFF111113),
        mute = Color(if (dark) 0xFF8D8A85 else 0xFF6F6C67),
        faint = Color(if (dark) 0xFF2A2A2E else 0xFFE8E6E2),
        pc = Color(if (dark) 0xFFF3F1ED else 0xFF111113),
        phone = Color(colour.phone[i]),
        accent = Color(colour.accent[i]),
        heat = Color(colour.heat[i]),
        highlight = Color(colour.highlight[i]),
        cyan = Color(if (dark) 0xFF59DDE6 else 0xFF14A7B3),
        wordNew = Color(if (dark) 0xFFFF9A3C else 0xFFF07A12),
        wordLearning = Color(if (dark) 0xFF59DDE6 else 0xFF14A7B3),
        wordLearned = Color(if (dark) 0xFFC8F26A else 0xFF6AA214),
        up = Color(if (dark) 0xFF3FC27A else 0xFF13894A),
        goal = colour.goal.map(::Color),
        pieFill = (if (dark) longArrayOf(0xFFECEBE7, 0xFFA9A6A0, 0xFF6E6C69, 0xFF48474C) else longArrayOf(0xFF2B2A2E, 0xFF626166, 0xFF9A9894, 0xFFD3D0CA)).map(::Color),
        // The board's textC: dark words on the pale pieces, white on the deep ones, in light as in dark.
        pieText = if (dark) {
            listOf(Color(0xFF111111), Color(0xFF111111), Color.White, Color.White)
        } else {
            listOf(Color.White, Color.White, Color(0xFF111111), Color(0xFF111111))
        },
    )
}

/**
 * Words on the accent (a filled button, a picked control): the ground's colour or the ink, whichever stands out more
 * on it. Dark words on light Lime's green, which white leaves at about 2:1.
 */
val HomePalette.onAccent: Color get() = if (contrastRatio(ink, accent) >= contrastRatio(bg, accent)) ink else bg

/** The WCAG contrast ratio of two colours, 1 to 21. */
internal fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
}

val LocalHomePalette = staticCompositionLocalOf { homePalette(HomeColour.Lime, dark = true) }
