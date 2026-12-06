package com.example.unifiedreader.feature.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.pow

/**
 * The board's two faces (its ref 1): Geist for words, titles and big figures, Geist Mono for the small labels and the
 * figures in cards. Both bundled as variable fonts (weight axis, OFL; see THIRD_PARTY_NOTICES.md).
 */
internal val HomeSans = FontFamily(
    geist(R.font.geist, FontWeight.Normal),
    geist(R.font.geist, FontWeight.Medium),
    geist(R.font.geist, FontWeight.SemiBold),
    geist(R.font.geist, FontWeight.Bold),
    geist(R.font.geist, FontWeight.ExtraBold),
)

internal val HomeMono = FontFamily(
    geist(R.font.geist_mono, FontWeight.Normal),
    geist(R.font.geist_mono, FontWeight.Medium),
    geist(R.font.geist_mono, FontWeight.SemiBold),
    geist(R.font.geist_mono, FontWeight.Bold),
)

/** The board's passages on Notes and in the peek: Newsreader (variable, OFL; see THIRD_PARTY_NOTICES.md). */
internal val HomeSerif = FontFamily(
    geist(R.font.newsreader, FontWeight.Normal),
    geist(R.font.newsreader, FontWeight.Medium),
)

@Composable
internal fun serifStyle(size: TextUnit, color: Color = LocalHomePalette.current.ink): TextStyle =
    TextStyle(fontFamily = HomeSerif, fontSize = size, lineHeight = size * SERIF_LINE, color = color)

@OptIn(ExperimentalTextApi::class)
private fun geist(resId: Int, weight: FontWeight): Font =
    Font(resId = resId, weight = weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

@Composable
internal fun sansStyle(size: TextUnit, weight: FontWeight = FontWeight.Normal, color: Color = LocalHomePalette.current.ink): TextStyle =
    TextStyle(fontFamily = HomeSans, fontSize = size, lineHeight = size * LINE, fontWeight = weight, color = color, letterSpacing = 0.sp)

@Composable
internal fun monoStyle(size: TextUnit, weight: FontWeight = FontWeight.Medium, color: Color = LocalHomePalette.current.ink): TextStyle =
    TextStyle(fontFamily = HomeMono, fontSize = size, lineHeight = size * LINE, fontWeight = weight, color = color)

/** The board's card: the panel colour, 16 corners, a one-pixel line around it, 12 inside on a phone. */
@Composable
internal fun HomeCard(
    modifier: Modifier = Modifier,
    padding: Dp = 12.dp,
    background: Color = LocalHomePalette.current.panel,
    outlined: Boolean = true,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalHomePalette.current
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(background)
            .then(if (outlined) Modifier.border(1.dp, p.line, shape) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

/** The small monospaced capital label over a card ("TODAY", "ON THE GO"). */
@Composable
internal fun HomeLabel(text: String, modifier: Modifier = Modifier, color: Color = LocalHomePalette.current.mute, size: TextUnit = 11.sp) {
    Text(text.uppercase(), style = monoStyle(size, color = color).copy(letterSpacing = 0.4.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

/** A card's head: the label and its 18-point line under it, with something on the right (a ↗ button, a legend). */
@Composable
internal fun HomeCardHead(label: String, title: String? = null, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier = modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            HomeLabel(label)
            if (title != null) {
                Text(title, style = sansStyle(17.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

/** The board's round ↗ button in a card's corner: opens the full page (Library, Journal, Words). */
@Composable
internal fun GoButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: String = "go") {
    val p = LocalHomePalette.current
    Box(
        modifier = modifier
            .size(30.dp)
            .clip(CircleShape)
            .border(1.dp, p.line, CircleShape)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        HomeIcon(icon, p.ink, Modifier.size(14.dp))
    }
}

/** The thin progress bar: faint track, ink fill. */
@Composable
internal fun HomeProgress(fraction: Double, modifier: Modifier = Modifier, height: Dp = 6.dp, track: Color = LocalHomePalette.current.faint, fill: Color = LocalHomePalette.current.ink) {
    Box(modifier = modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(9.dp)).background(track)) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.toFloat().coerceIn(0f, 1f))
                .height(height)
                .clip(RoundedCornerShape(9.dp))
                .background(fill),
        )
    }
}

/** The board's filled pill ("Continue", "Finish it"): ink on the ground's colour. */
@Composable
internal fun HomePillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, small: Boolean = false) {
    val p = LocalHomePalette.current
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(p.ink)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = if (small) 12.dp else 15.dp, vertical = if (small) 6.dp else 8.dp),
    ) {
        Text(text, style = sansStyle(if (small) 12.5.sp else 13.5.sp, FontWeight.SemiBold, p.bg), maxLines = 1)
    }
}

/** The board's outlined pill ("Download", "All words"). */
@Composable
internal fun HomeGhostButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalHomePalette.current
    Box(
        modifier = modifier
            .clip(CircleShape)
            .border(1.5.dp, p.line, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            // The pill's 8 dp, so the two stand side by side at one height and baseline.
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(text, style = sansStyle(13.5.sp, FontWeight.SemiBold), maxLines = 1)
    }
}

/**
 * A small chip ("Goal 30 min", a book in the word web), filled when it's the one picked. Its width has a ceiling so a
 * long title ellipsizes even in a row that scrolls sideways (unbounded there, a weighted title would get no room).
 */
@Composable
internal fun HomeChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, count: Int? = null) {
    val p = LocalHomePalette.current
    Row(
        modifier = modifier
            .widthIn(max = CHIP_MAX_WIDTH)
            .clip(CircleShape)
            .then(if (selected) Modifier.background(p.ink) else Modifier.border(1.dp, p.line, CircleShape))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = sansStyle(12.sp, color = if (selected) p.bg else p.mute), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (count != null) {
            Text(" $count", style = monoStyle(11.sp, FontWeight.SemiBold, (if (selected) p.bg else p.mute).copy(alpha = 0.7f)), maxLines = 1)
        }
    }
}

/** The board's Week / 30 days / Year switch. */
@Composable
internal fun <T> HomeSegments(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalHomePalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(p.panel)
            .border(1.dp, p.line, RoundedCornerShape(12.dp))
            .padding(3.dp),
    ) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .then(if (on) Modifier.background(p.ink) else Modifier)
                    .clickable(role = Role.Tab, onClick = { onSelect(value) })
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = sansStyle(13.sp, FontWeight.Medium, if (on) p.bg else p.mute), maxLines = 1)
            }
        }
    }
}

/** A legend dot: the board's 8-point dot, square-ish for a chart's key. */
@Composable
internal fun LegendDot(color: Color, modifier: Modifier = Modifier, square: Boolean = false, size: Dp = 8.dp) {
    Box(modifier = modifier.size(size).clip(if (square) RoundedCornerShape(2.dp) else CircleShape).background(color))
}

@Composable
internal fun LegendItem(color: Color, text: String, square: Boolean = true) {
    val p = LocalHomePalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        LegendDot(color, square = square)
        Text(text, style = sansStyle(11.5.sp, color = p.mute), maxLines = 1)
    }
}

/** The numbers already counted up, by key: each counts once per layout, period and colour, like the board. */
internal val LocalCountedNumbers = staticCompositionLocalOf<MutableSet<String>> { mutableSetOf() }

private val CountUpEasing = Easing { k -> 1f - (1f - k).pow(3) }

/**
 * A headline number that counts up from zero the first time it shows (800 ms, the board's ease), landing exactly on
 * [value]; one below the fold waits at zero until it scrolls into view.
 */
@Composable
internal fun CountUpText(value: Double, key: String, style: TextStyle, modifier: Modifier = Modifier, format: (Double) -> String) {
    val counted = LocalCountedNumbers.current
    val progress = remember(key, value) { Animatable(if (key in counted) 1f else 0f) }
    var seen by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key, value, seen) {
        if (seen && progress.value < 1f) {
            progress.animateTo(1f, tween(COUNT_MILLIS, easing = CountUpEasing))
            counted += key
        }
    }
    val shown = if (progress.value >= 1f) value else value * progress.value
    Text(
        text = format(shown),
        style = style,
        maxLines = 1,
        modifier = modifier.onGloballyPositioned { coordinates ->
            if (!seen) {
                val bounds = coordinates.boundsInWindow()
                if (bounds.width > 0f && bounds.height > 0f) seen = true
            }
        },
    )
}

/**
 * A sideways row under a mouse wheel scrolls sideways, smoothly; at either end the wheel goes back to the page.
 * Swiping the row works as any row does.
 */
internal fun Modifier.wheelScrollsSideways(state: ScrollableState): Modifier = composed {
    val scope = rememberCoroutineScope()
    pointerInput(state) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type != PointerEventType.Scroll) continue
                val change = event.changes.firstOrNull() ?: continue
                val delta = change.scrollDelta.let { if (abs(it.x) > abs(it.y)) it.x else it.y }
                if (delta == 0f) continue
                val forward = delta > 0f
                if (forward && !state.canScrollForward || !forward && !state.canScrollBackward) continue
                change.consume()
                scope.launch { state.animateScrollBy(delta * WHEEL_STEP, tween(WHEEL_MILLIS, easing = FastOutSlowInEasing)) }
            }
        }
    }
}

/** The board's line icons (18 x 18, 1.6 stroke), drawn from its own SVG paths. */
@Composable
internal fun HomeIcon(name: String, color: Color, modifier: Modifier = Modifier) {
    val path = remember(name) { PathParser().parsePathString(HomeIconPaths[name] ?: HomeIconPaths.getValue("go")).toPath() }
    val box = if (name in Box16Icons) 16f else 18f
    Canvas(modifier = modifier) {
        val k = size.minDimension / box
        scale(k, k, pivot = Offset.Zero) {
            drawPath(path, color, style = Stroke(width = if (box == 16f) 1.8f else 1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

internal val HomeIconPaths: Map<String, String> = mapOf(
    "dash" to "M3 3h5v6H3zM10 3h5v3h-5zM10 8h5v7h-5zM3 11h5v4H3z",
    "menu" to "M3 5h12M3 9h12M3 13h12",
    "local" to "M3 4h4l1.5 2H15v8H3z",
    "lists" to "M6 5h9M6 9h9M6 13h9M3 5h.01M3 9h.01M3 13h.01",
    "words" to "M3 14 7 4l4 10M4.5 10.5h5M12 8h3M12 11h3",
    "journal" to "M4 3h9v12H4zM7 3v12",
    "set" to "M9 6.5a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5zM9 2v2M9 14v2M2 9h2M14 9h2M4 4l1.4 1.4M12.6 12.6 14 14M4 14l1.4-1.4M12.6 5.4 14 4",
    "overview" to "M2.5 2.5h5.5v5.5H2.5zM10 2.5h5.5v3H10zM10 7.5h5.5v8H10zM2.5 10h5.5v5.5H2.5z",
    "shelf" to "M3 3h3v12H3zM7.5 3h3v12h-3zM12 4.2l2.8-.7 2 11.2-2.8.6zM2 15.5h14",
    "stats" to "M3 15V9M7 15V4M11 15v-7M15 15V6M2 15.5h14",
    "expand" to "M10 3h5v5M8 15H3v-5M15 3l-5 5M3 15l5-5",
    "go" to "M5 11 11 5M6 5h5v5",
    "back" to "M10 3 5 8l5 5",
    "fwd" to "M6 3l5 5-5 5",
    // round 2 and 3 (the board's svgI / svgA paths)
    "note" to "M4 2.5h7l3 3v10H4zM11 2.5v3h3M6.5 9h5M6.5 12h3.5",
    "sun" to "M12.4 9a3.4 3.4 0 1 1-6.8 0 3.4 3.4 0 0 1 6.8 0zM9 1.5v1.8M9 14.7v1.8M1.5 9h1.8M14.7 9h1.8M3.7 3.7l1.3 1.3M13 13l1.3 1.3M3.7 14.3 5 13M13 5l1.3-1.3",
    "moon" to "M14.8 11.2A6.3 6.3 0 0 1 6.8 3.2a6.3 6.3 0 1 0 8 8z",
    "review" to "M13 8A5 5 0 1 1 11.5 4.5M13 2.5v3h-3",
    "export" to "M8 2.5v8M4.8 7.5 8 10.7l3.2-3.2M3 13.5h10",
    "search" to "M7 12A5 5 0 1 0 7 2a5 5 0 0 0 0 10zM11 11l4 4",
    "pc" to "M3 2.5h10a1.5 1.5 0 0 1 1.5 1.5v5.5A1.5 1.5 0 0 1 13 11H3a1.5 1.5 0 0 1-1.5-1.5V4A1.5 1.5 0 0 1 3 2.5zM6 14h4M8 11v3",
    "phone" to "M6 1.5h4a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-9a2 2 0 0 1 2-2zM7 12.3h2",
    "plus" to "M8 3v10M3 8h10",
    "eye" to "M2 8s2.2-4 6-4 6 4 6 4-2.2 4-6 4-6-4-6-4zM8 6.3a1.7 1.7 0 1 0 0 3.4 1.7 1.7 0 0 0 0-3.4z",
    "edit" to "M3 13l1-3.2 6.6-6.6 2.2 2.2L6.2 12z",
    "close" to "M4 4l8 8M12 4l-8 8",
    // the first run's choices (firstrun.js I.server, I.away)
    "server" to "M4 2.7h10a1.3 1.3 0 0 1 1.3 1.3v2.4A1.3 1.3 0 0 1 14 7.7H4a1.3 1.3 0 0 1-1.3-1.3V4A1.3 1.3 0 0 1 4 2.7zM4 10.3h10a1.3 1.3 0 0 1 1.3 1.3V14a1.3 1.3 0 0 1-1.3 1.3H4A1.3 1.3 0 0 1 2.7 14v-2.4A1.3 1.3 0 0 1 4 10.3zM5.4 5.2h.01M5.4 12.9h.01",
    "away" to "M9 2.2a6.8 6.8 0 1 0 0 13.6A6.8 6.8 0 0 0 9 2.2zM2.2 9h13.6M9 2.2c2 2 2.9 4.3 2.9 6.8S11 13.8 9 15.8C7 13.8 6.1 11.5 6.1 9S7 4.2 9 2.2z",
)

private val Box16Icons = setOf("go", "back", "fwd", "review", "export", "search", "pc", "phone", "plus", "eye", "edit", "close")

internal fun layoutIcon(layout: HomeLayout): String = when (layout) {
    HomeLayout.Overview -> "overview"
    HomeLayout.Shelf -> "shelf"
    HomeLayout.Stats -> "stats"
}

/** Path ops for a [Path] built point by point from the pie's outline, scaled into [sizePx] from the 200 box. */
internal fun pebblePath(outline: List<PebblePoint>, sizePx: Float, pad: Float): Path = Path().apply {
    val k = sizePx / (PEBBLE_BOX + 2 * pad)
    outline.forEachIndexed { i, pt ->
        val x = ((pt.x + pad) * k).toFloat()
        val y = ((pt.y + pad) * k).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

internal const val PEBBLE_BOX = 200.0
private const val LINE = 1.3f
private const val SERIF_LINE = 1.5f
private const val COUNT_MILLIS = 800
private const val WHEEL_STEP = 1.6f
private const val WHEEL_MILLIS = 220

private val CHIP_MAX_WIDTH = 240.dp
