package com.example.unifiedreader.feature.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.math.roundToInt

/** How a book's cover is drawn: the app hands in its cover cache; previews draw a plain stand-in. */
typealias HomeCover = @Composable (book: HomeBookRef, modifier: Modifier) -> Unit

val LocalHomeCover = staticCompositionLocalOf<HomeCover> { { book, modifier -> CoverStandIn(book, modifier) } }

/** A cover with the board's corners, 2:3; [shadow] for the board's soft shadow under the big cover and the shelf. */
@Composable
internal fun HomeCoverBox(book: HomeBookRef, modifier: Modifier = Modifier, corner: Dp = 8.dp, shadow: Dp = 0.dp) {
    val p = LocalHomePalette.current
    val shape = RoundedCornerShape(corner)
    Box(modifier = modifier.aspectRatio(2f / 3f).then(if (shadow > 0.dp) Modifier.shadow(shadow, shape) else Modifier).clip(shape).background(p.faint)) {
        LocalHomeCover.current(book, Modifier.fillMaxSize())
    }
}

/** The stand-in while a cover isn't there: the book's first letter on a tone of its own. */
@Composable
fun CoverStandIn(book: HomeBookRef, modifier: Modifier = Modifier) {
    val hue = (book.bookId.hashCode() and 0x7fffffff) % 360
    val top = Color.hsl(hue.toFloat(), 0.35f, 0.42f)
    val bottom = Color.hsl(((hue + 40) % 360).toFloat(), 0.45f, 0.24f)
    Box(modifier = modifier.background(Brush.verticalGradient(listOf(top, bottom))), contentAlignment = Alignment.Center) {
        Text(book.title.take(1).uppercase(), style = sansStyle(18.sp, FontWeight.Bold, Color.White.copy(alpha = 0.85f)))
    }
}

// ---------- the header ----------

@Composable
internal fun HomeHeader(
    title: String,
    subtitle: String,
    layout: HomeLayout,
    initial: String,
    onLayout: () -> Unit,
    onAvatar: () -> Unit,
    dark: Boolean = LocalHomePalette.current.dark,
    onTheme: (() -> Unit)? = null,
) {
    val p = LocalHomePalette.current
    Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = sansStyle(26.sp, FontWeight.ExtraBold).copy(letterSpacing = (-0.5).sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = sansStyle(12.5.sp, color = p.mute), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onTheme != null) {
            ThemeButton(dark, onTheme)
            Spacer(Modifier.width(8.dp))
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(p.panel)
                .border(1.dp, p.line, CircleShape)
                .clickable(onClickLabel = "Layout and colour", onClick = onLayout)
                .semantics { contentDescription = "Layout and colour" },
            contentAlignment = Alignment.Center,
        ) { HomeIcon(layoutIcon(layout), p.ink, Modifier.size(17.dp)) }
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(Color(0xFFFF9A3C), Color(0xFFFF7AB8))))
                .clickable(onClickLabel = "Devices and settings", onClick = onAvatar)
                .semantics { contentDescription = "Devices and settings" },
            contentAlignment = Alignment.Center,
        ) {
            if (initial.isBlank()) {
                HomeIcon("menu", Color(0xFF111111), Modifier.size(15.dp))
            } else {
                Text(initial.take(1).uppercase(), style = sansStyle(14.sp, FontWeight.Bold, Color(0xFF111111)))
            }
        }
    }
}

/** Under the header while the desk can't be reached: how old the figures are, and a way to ask again. */
@Composable
internal fun StaleLine(savedAt: Long, now: Long, checking: Boolean, onRetry: () -> Unit) {
    val p = LocalHomePalette.current
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.panel2).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LegendDot(p.phone)
        Text(
            (if (checking) "Asking Katana Desk" else "Katana Desk isn't reachable") + " · figures from ${ageLine(savedAt, now)}",
            style = sansStyle(12.5.sp, color = p.mute),
            modifier = Modifier.weight(1f).padding(start = 8.dp),
            maxLines = 2,
        )
        if (!checking) Text("Try again", style = sansStyle(12.5.sp, FontWeight.SemiBold), modifier = Modifier.clip(CircleShape).clickable(onClick = onRetry).padding(6.dp))
    }
}

// ---------- your book ----------

/**
 * Where a book was read last: "your PC", "this device" (by any name this device goes by on the desk), or another
 * phone's short name ("SM-A155F").
 */
internal fun deviceWhere(device: String, thisPhone: Collection<String>): String = when {
    isPcDevice(device) -> "your PC"
    device.isBlank() || device == LocalHomeDashboard.THIS_PHONE -> "this device"
    thisPhone.any { it.equals(device.trim(), ignoreCase = true) } -> "this device"
    else -> shortDeviceName(device)
}

/** "Last read on your PC · 2 h ago", then the same without its age, for a card too narrow for the whole line. */
internal fun deviceLines(device: String, at: Long?, now: Long, thisPhone: Collection<String>): List<String> {
    val where = "Last read on ${deviceWhere(device, thisPhone)}"
    return listOfNotNull(at?.let { "$where · ${ageLine(it, now)}" }, where)
}

/** The first of [options] that fits its room on one line; the last one, ellipsized, when none does. */
@Composable
internal fun FirstFitText(options: List<String>, style: TextStyle, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val room = constraints.maxWidth
        val text = options.firstOrNull { option -> measurer.measure(option, style, softWrap = false, maxLines = 1).size.width <= room }
            ?: options.lastOrNull().orEmpty()
        Text(text, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun ContinueCard(
    book: HomeContinue?,
    big: Boolean,
    model: HomeUiModel,
    onOpen: (HomeBookRef) -> Unit,
    onDetails: (HomeBookRef) -> Unit,
    onLibrary: () -> Unit,
    below: (@Composable () -> Unit)? = null,
) {
    val p = LocalHomePalette.current
    if (book == null) {
        EmptyCard(
            label = "Continue reading",
            title = "Nothing open right now",
            text = "Open a book from your library and it waits here, where you left off.",
            action = "Library",
            onAction = onLibrary,
        )
        return
    }
    val ref = book.ref()
    HomeCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HomeCoverBox(ref, Modifier.width(if (big) 104.dp else 78.dp).clickable(onClickLabel = "About ${book.title}") { onDetails(ref) }, corner = 10.dp, shadow = 10.dp)
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LegendDot(if (isPcDevice(book.lastDevice)) p.pc else p.phone)
                    // On this phone it says so; another phone by its short name; the age goes before anything is cut.
                    FirstFitText(
                        deviceLines(book.lastDevice, book.lastAtEpochMillis, model.nowEpochMillis, model.thisPhoneNames),
                        style = sansStyle(12.sp, color = p.mute),
                        modifier = Modifier.weight(1f).padding(start = 6.dp),
                    )
                }
                Text(
                    book.title,
                    style = sansStyle(if (big) 22.sp else 19.sp, if (big) FontWeight.ExtraBold else FontWeight.Bold).copy(lineHeight = (if (big) 22 else 19).sp * 1.1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
                if (big && book.author.isNotBlank()) Text(book.author, style = sansStyle(12.5.sp, color = p.mute), maxLines = 1, overflow = TextOverflow.Ellipsis)
                HomeProgress(book.fraction, Modifier.padding(top = 8.dp, bottom = 4.dp))
                // The board's "9% · p. 20 of 222", the percent alone without pages; the time left only where it fits.
                val progress = progressLine(book.fraction, book.page, book.pages)
                FirstFitText(
                    listOfNotNull(book.secondsLeft?.let { "$progress · ${formatSeconds(it)} left" }, progress),
                    style = sansStyle(12.sp, color = p.mute),
                    modifier = Modifier.fillMaxWidth(),
                )
                HomePillButton("Continue", onClick = { onOpen(ref) }, small = true, modifier = Modifier.padding(top = 8.dp))
            }
        }
        below?.invoke()
    }
}

// ---------- the four tiles ----------

@Composable
internal fun GoalTile(todaySeconds: Long, goalMinutes: Int, countKey: String, onGoal: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalHomePalette.current
    val read = todaySeconds / SECONDS_PER_MINUTE.toDouble()
    val fraction = if (goalMinutes > 0) (read / goalMinutes).coerceIn(0.0, 1.0) else 0.0
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.radialGradient(listOf(p.goal[0], p.goal[1], p.goal[2]), center = Offset(60f, 0f), radius = 700f))
            .clickable(onClickLabel = "Change the daily goal", onClick = onGoal)
            .padding(12.dp),
    ) {
        HomeLabel("Today", color = Color.White.copy(alpha = 0.75f), size = 10.5.sp)
        CountUpText(fraction * 100, "$countKey/goal", sansStyle(28.sp, FontWeight.Bold, Color.White), Modifier.padding(top = 6.dp, bottom = 2.dp)) { "${it.roundToInt()}%" }
        Text("${read.roundToInt()} of $goalMinutes min", style = sansStyle(12.sp, color = Color.White.copy(alpha = 0.85f)), maxLines = 1)
        HomeProgress(fraction, Modifier.padding(top = 10.dp), track = Color.White.copy(alpha = 0.25f), fill = Color.White)
    }
}

@Composable
internal fun StreakTile(streak: HomeStreak, lastSeven: List<Boolean>, countKey: String, modifier: Modifier = Modifier) {
    val p = LocalHomePalette.current
    HomeCard(modifier = modifier) {
        HomeLabel("Streak", size = 10.5.sp)
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)) {
            CountUpText(streak.days.toDouble(), "$countKey/streak", monoStyle(28.sp, FontWeight.SemiBold)) { formatCount(it) }
            Text(if (streak.days == 1) " day" else " days", style = sansStyle(12.sp, FontWeight.Medium, p.mute), modifier = Modifier.padding(bottom = 5.dp))
        }
        Text(if (streak.best > 0) "best ${streak.best}" else "read today to start one", style = sansStyle(12.sp, color = p.mute), maxLines = 1)
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(top = 12.dp)) {
            lastSeven.forEach { on -> Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(4.dp)).background(if (on) p.accent else p.faint)) }
        }
    }
}

@Composable
internal fun FigureTile(label: String, value: Double, countKey: String, note: String?, noteUp: Boolean, modifier: Modifier = Modifier, format: (Double) -> String) {
    val p = LocalHomePalette.current
    HomeCard(modifier = modifier) {
        HomeLabel(label, size = 10.5.sp)
        CountUpText(value, countKey, monoStyle(22.sp, FontWeight.SemiBold), Modifier.padding(top = 6.dp), format)
        Text(note ?: " ", style = sansStyle(12.sp, color = if (noteUp && note?.startsWith("+") == true) p.up else p.mute), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The 2 x 2 figures of Stats: a figure, a word under it. */
@Composable
internal fun NumberTile(label: String, value: Double, unit: String, countKey: String, note: String, modifier: Modifier = Modifier, format: (Double) -> String) {
    val p = LocalHomePalette.current
    HomeCard(modifier = modifier) {
        HomeLabel(label, size = 10.5.sp)
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 6.dp)) {
            CountUpText(value, countKey, monoStyle(24.sp, FontWeight.SemiBold), format = format)
            if (unit.isNotEmpty()) Text(" $unit", style = sansStyle(12.sp, FontWeight.Medium, p.mute), modifier = Modifier.padding(bottom = 4.dp))
        }
        Text(note, style = sansStyle(12.sp, color = if (note.startsWith("+")) p.up else p.mute), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------- today's sittings ----------

private fun minutesFromSix(millis: Long, zone: ZoneId): Float {
    val time = Instant.ofEpochMilli(millis).atZone(zone).toLocalTime()
    return ((time.hour * 60 + time.minute - 360 + 1440) % 1440).toFloat()
}

/**
 * Where a sittings bar ends, in minutes after 6 am: 2 am, or on to the hour after the latest sitting when one runs
 * later (6 am the next morning at most), so every sitting of the day shown has its own place on the bar.
 */
internal fun barEndMinutes(sittings: List<HomeSitting>, zone: ZoneId = ZoneId.systemDefault()): Int {
    val latest = sittings.maxOfOrNull { s -> minutesFromSix(s.startEpochMillis, zone) + (s.endEpochMillis - s.startEpochMillis).coerceAtLeast(0L) / 60_000f } ?: 0f
    return ((ceil(latest / 60f) * 60f).toInt()).coerceIn(BAR_END_MINUTES, BAR_MAX_MINUTES)
}

/**
 * The day's sittings on a track from 6 am to [endMinutes] after it, with a line every two hours. The hours sit
 * inside the track's rounded ends, so the first and last sittings are never cut by them.
 */
@Composable
internal fun SittingsBar(
    sittings: List<HomeSitting>,
    height: Dp,
    modifier: Modifier = Modifier,
    endMinutes: Int = barEndMinutes(sittings),
    zone: ZoneId = ZoneId.systemDefault(),
) {
    val p = LocalHomePalette.current
    Canvas(modifier = modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(BAR_CORNER)).background(p.faint)) {
        val inset = BAR_CORNER.toPx()
        val span = size.width - 2 * inset
        val end = endMinutes.toFloat()
        var line = BAR_LINE_MINUTES
        while (line < endMinutes) {
            drawRect(p.line.copy(alpha = 0.7f), topLeft = Offset(inset + span * line / end, 0f), size = Size(1f, size.height))
            line += BAR_LINE_MINUTES
        }
        sittings.forEach { s ->
            val from = minutesFromSix(s.startEpochMillis, zone)
            val a = from.coerceIn(0f, end) / end
            val b = (from + (s.endEpochMillis - s.startEpochMillis).coerceAtLeast(0L) / 60_000f).coerceIn(0f, end) / end
            val w = span * maxOf(MIN_SITTING, b - a)
            val x = (inset + span * a).coerceAtMost(inset + span - w)
            drawRoundRect(if (s.onPc) p.pc else p.phone, topLeft = Offset(x, 0f), size = Size(w, size.height), cornerRadius = CornerRadius(2.dp.toPx()))
        }
    }
}

/**
 * The hours under a sittings bar (6 am to its end, 2 am or later), each centred where it falls on the bar: every four
 * hours and the end, or only the start, the middle and the end on a bar too narrow for those to stand apart.
 */
@Composable
internal fun BarAxis(endMinutes: Int = BAR_END_MINUTES) {
    val p = LocalHomePalette.current
    val style = monoStyle(10.5.sp, color = p.mute)
    val every = remember(endMinutes) { axisMarks(endMinutes, narrow = false) }
    val narrow = remember(endMinutes) { axisMarks(endMinutes, narrow = true) }
    Layout(
        content = { (every + narrow).forEach { (label, _) -> Text(label, style = style, maxLines = 1, softWrap = false) } },
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
    ) { measurables, constraints ->
        val labels = measurables.map { it.measure(Constraints()) }
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else labels.sumOf { it.width }
        val inset = BAR_CORNER.roundToPx()
        val wide = labels.take(every.size)
        val few = labels.drop(every.size)
        val wideAt = axisStarts(wide.map { it.width }, every.map { it.second }, width, inset)
        val fits = axisFits(wideAt, wide.map { it.width }, AXIS_GAP.roundToPx())
        val shown = if (fits) wide else few
        val at = if (fits) wideAt else axisStarts(few.map { it.width }, narrow.map { it.second }, width, inset)
        layout(width, shown.maxOf { it.height }) {
            shown.forEachIndexed { i, label -> label.placeRelative(at[i], 0) }
        }
    }
}

/**
 * Where each axis label starts: centred on its place along the bar ([places], 0 to 1, between the bar's rounded ends
 * [inset] in from each side), kept inside the bar.
 */
internal fun axisStarts(widths: List<Int>, places: List<Float>, width: Int, inset: Int = 0): List<Int> =
    widths.mapIndexed { i, w -> (inset + (width - 2 * inset) * places[i] - w / 2f).roundToInt().coerceIn(0, maxOf(0, width - w)) }

/** Whether labels starting at [starts] leave at least [gap] between each and the next. */
internal fun axisFits(starts: List<Int>, widths: List<Int>, gap: Int): Boolean =
    starts.indices.drop(1).all { i -> starts[i - 1] + widths[i - 1] + gap <= starts[i] }

/**
 * A bar's hours with their places (0 to 1) for a bar from 6 am to [endMinutes] after it: every four hours and the end
 * ("6 am", "10 am" ... "2 am"), an hour too close to the end left out; or, [narrow], the start, the middle and the end.
 */
internal fun axisMarks(endMinutes: Int, narrow: Boolean): List<Pair<String, Float>> {
    val end = endMinutes.toFloat()
    val inner = if (narrow) {
        listOf(0, (endMinutes / 120f).roundToInt() * 60)
    } else {
        (0 until endMinutes step AXIS_STEP_MINUTES).filter { it == 0 || it <= endMinutes - AXIS_STEP_MINUTES / 2 }
    }
    return inner.map { barHour(it) to it / end } + (barHour(endMinutes) to 1f)
}

/** "6 am", "2 pm", "12 am": the hour [minutes] after 6 am. */
internal fun barHour(minutes: Int): String {
    val hour = (6 + minutes / 60) % 24
    val twelve = if (hour % 12 == 0) 12 else hour % 12
    return "$twelve ${if (hour < 12) "am" else "pm"}"
}

private val AXIS_GAP = 10.dp
private val BAR_CORNER = 8.dp
private const val AXIS_STEP_MINUTES = 240
private const val BAR_LINE_MINUTES = 120
private const val BAR_END_MINUTES = 1200
private const val BAR_MAX_MINUTES = 1440
private const val MIN_SITTING = 0.012f

@Composable
internal fun SittingsCard(
    model: HomeUiModel,
    titleOf: (String) -> String,
    onBook: (HomeBookRef) -> Unit,
    onDay: () -> Unit,
    list: Boolean = true,
    label: String = "Today's sittings",
) {
    val p = LocalHomePalette.current
    val today = model.dashboard?.todayDetail ?: HomeToday()
    HomeCard(onClick = if (list) null else onDay) {
        HomeCardHead(label, title = null) {
            Text(dayLabel(model.dashboard?.today.orEmpty()), style = monoStyle(12.sp, color = p.mute))
            GoButton("Open the journal", onDay)
        }
        if (today.sittings.isEmpty()) {
            Text("No reading yet today. Your first sitting shows here, PC and phone together.", style = sansStyle(13.sp, color = p.mute))
            return@HomeCard
        }
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp), modifier = Modifier.padding(bottom = 10.dp)) {
            SmallFigure(formatCount(today.sittings.size.toLong()), if (today.sittings.size == 1) "sitting" else "sittings")
            SmallFigure(formatSeconds(today.seconds), "read")
            SmallFigure(today.firstAtEpochMillis?.let(::clockTime) ?: "–", "first page")
        }
        val end = barEndMinutes(today.sittings)
        SittingsBar(today.sittings, if (list) 56.dp else 22.dp, endMinutes = end)
        BarAxis(end)
        if (!list) return@HomeCard
        Column(modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
            today.sittings.forEach { s ->
                val title = titleOf(s.bookId).ifBlank { if (s.bookId.isBlank()) "A book on this device" else "A book" }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = s.bookId.isNotBlank()) { onBook(HomeBookRef(s.bookId, title)) }
                        .padding(horizontal = 4.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LegendDot(if (s.onPc) p.pc else p.phone)
                    Text("${clockTime(s.startEpochMillis)}–${clockTime(s.endEpochMillis)}", style = monoStyle(12.sp), modifier = Modifier.width(92.dp))
                    Text(title, style = sansStyle(13.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text("${(s.endEpochMillis - s.startEpochMillis) / 60_000} m", style = monoStyle(12.sp, color = p.mute))
                }
            }
        }
    }
}

@Composable
internal fun SmallFigure(value: String, label: String) {
    val p = LocalHomePalette.current
    Column {
        Text(value, style = monoStyle(22.sp, FontWeight.Bold), maxLines = 1)
        Text(label, style = sansStyle(13.sp, color = p.mute), maxLines = 1)
    }
}

// ---------- books ----------

@Composable
internal fun TopBooksCard(top: List<HomeTopBook>, count: Int, books: Map<String, HomeBookRef>, onBook: (HomeBookRef) -> Unit, onJournal: () -> Unit, words: String = HomePeriod.Week.words) {
    val p = LocalHomePalette.current
    HomeCard {
        HomeCardHead("Most read", "Top $count $words") { GoButton("Open the journal", onJournal) }
        if (top.isEmpty()) {
            Text("Nothing read ${words.removePrefix("the ")} yet. The books you read most land here.", style = sansStyle(13.sp, color = p.mute))
            return@HomeCard
        }
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            top.take(count).forEachIndexed { i, t ->
                val ref = books[t.bookId] ?: HomeBookRef(t.bookId, t.title)
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onBook(ref) }.padding(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HomeCoverBox(ref, Modifier.width(34.dp), corner = 5.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(t.title, style = sansStyle(13.5.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sub = listOfNotNull(ref.author.takeIf(String::isNotBlank), "${percentOf(ref.fraction)}% read".takeIf { ref.fraction > 0 }).joinToString(" · ")
                        if (sub.isNotEmpty()) Text(sub, style = sansStyle(11.5.sp, color = p.mute), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(formatSeconds(t.seconds), style = monoStyle(13.sp, FontWeight.SemiBold))
                        Text("#${i + 1}", style = monoStyle(11.sp, color = p.mute))
                    }
                }
            }
        }
    }
}

@Composable
internal fun OnTheGoCard(reading: List<HomeBook>, onBook: (HomeBookRef) -> Unit, onLibrary: () -> Unit) {
    val p = LocalHomePalette.current
    HomeCard {
        HomeCardHead("On the go", if (reading.size == 1) "1 book you're reading" else "${reading.size} books you're reading") {
            GoButton("Open the library", onLibrary)
        }
        if (reading.isEmpty()) {
            Text("No book open. Start one from the library and it joins this shelf.", style = sansStyle(13.sp, color = p.mute))
            return@HomeCard
        }
        val state = rememberLazyListState()
        BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Two and a bit cards across, so the shelf shows it goes on.
        val cardWidth = ((maxWidth - SHELF_GAP * 2) / SHELF_CARDS_ACROSS).coerceIn(96.dp, 132.dp)
        LazyRow(
            state = state,
            horizontalArrangement = Arrangement.spacedBy(SHELF_GAP),
            // Room inside the row for the covers' shadows, so its edges don't cut them.
            contentPadding = PaddingValues(start = 6.dp, top = 4.dp, end = 10.dp, bottom = 4.dp),
            modifier = Modifier.requiredWidth(maxWidth + 12.dp).wheelScrollsSideways(state),
        ) {
            items(reading, key = HomeBook::bookId) { book ->
                val ref = book.ref()
                // No clip on the card: it would cut the cover's shadow at its sides.
                Column(modifier = Modifier.width(cardWidth).clickable(onClickLabel = "About ${book.title}") { onBook(ref) }) {
                    HomeCoverBox(ref, Modifier.fillMaxWidth(), shadow = 6.dp)
                    Text(book.title, style = sansStyle(13.sp, FontWeight.SemiBold).copy(lineHeight = 16.sp), maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 9.dp))
                    Text(book.author.ifBlank { book.format.uppercase() }, style = sansStyle(11.5.sp, color = p.mute), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    HomeProgress(book.fraction, Modifier.padding(top = 7.dp, bottom = 4.dp), height = 4.dp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LegendDot(if (isPcDevice(book.lastDevice)) p.pc else p.phone)
                        Text(" ${percentOf(book.fraction)}% read", style = monoStyle(11.5.sp, color = p.mute))
                    }
                }
            }
        }
        }
    }
}

private val SHELF_GAP = 14.dp

/** A book with at most this much left reads as one to finish this week. */
private const val FINISH_THIS_WEEK_SECONDS = 3 * 3600L
private const val SHELF_CARDS_ACROSS = 2.65f

@Composable
internal fun GoalRingCard(todaySeconds: Long, goalMinutes: Int, figures: PeriodFigures, period: HomePeriod, streak: HomeStreak, onGoal: () -> Unit) {
    val p = LocalHomePalette.current
    // Rounded like the TODAY card, so both say the same minutes.
    val read = (todaySeconds / 60.0).roundToInt()
    val fraction = if (goalMinutes > 0) (read.toFloat() / goalMinutes).coerceIn(0f, 1f) else 0f
    HomeCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(modifier = Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val sw = 8.dp.toPx()
                    val inset = sw / 2
                    drawArc(p.faint, 0f, 360f, false, topLeft = Offset(inset, inset), size = Size(size.width - sw, size.height - sw), style = Stroke(sw))
                    drawArc(p.accent, -90f, 360f * fraction, false, topLeft = Offset(inset, inset), size = Size(size.width - sw, size.height - sw), style = Stroke(sw, cap = StrokeCap.Round))
                }
                Text("$read m", style = monoStyle(14.sp, FontWeight.Bold))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(if (read < goalMinutes) "${goalMinutes - read} min to today's goal" else "Goal met today", style = sansStyle(14.5.sp, FontWeight.Bold))
                Text("${formatSeconds(figures.seconds)} ${period.words} · ${streak.days}-day streak", style = sansStyle(12.5.sp, color = p.mute), maxLines = 1, overflow = TextOverflow.Ellipsis)
                HomeChip("Goal $goalMinutes min", selected = false, onClick = onGoal, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
internal fun AlmostCard(books: List<HomeBook>, onBook: (HomeBookRef) -> Unit, onFinish: (HomeBookRef) -> Unit) {
    val p = LocalHomePalette.current
    HomeCard {
        val shown = books.take(2)
        val within = if (shown.all { (it.secondsLeft ?: Long.MAX_VALUE) <= FINISH_THIS_WEEK_SECONDS }) "this week" else "soon"
        HomeCardHead("Almost there", "${if (shown.size == 1) "One" else "Two"} you can finish $within")
        if (books.isEmpty()) {
            Text("No book past 80% yet. The ones you're about to finish show here.", style = sansStyle(13.sp, color = p.mute))
            return@HomeCard
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            books.take(2).forEach { book ->
                val ref = book.ref()
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.panel2).clickable { onBook(ref) }.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HomeCoverBox(ref, Modifier.width(64.dp), corner = 6.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(book.title, style = sansStyle(14.sp, FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${percentOf(book.fraction)}%", style = monoStyle(30.sp, FontWeight.SemiBold, p.accent), modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                        val left = book.secondsLeft?.let { "${formatSeconds(it)} left" } ?: "nearly done"
                        Text("$left · last on ${if (isPcDevice(book.lastDevice)) "PC" else "phone"}", style = sansStyle(12.sp, color = p.mute), maxLines = 1)
                        HomePillButton("Finish it", onClick = { onFinish(ref) }, small = true, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun RecentCard(books: List<HomeBook>, count: Int, onBook: (HomeBookRef) -> Unit, onLibrary: () -> Unit) {
    val p = LocalHomePalette.current
    HomeCard {
        HomeCardHead("Recently opened", "Back where you were") { GoButton("Open the library", onLibrary) }
        if (books.isEmpty()) {
            Text("Books you open show here, last opened first.", style = sansStyle(13.sp, color = p.mute))
            return@HomeCard
        }
        books.take(count).forEachIndexed { i, book ->
            val ref = book.ref()
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onBook(ref) }.padding(horizontal = 6.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HomeCoverBox(ref, Modifier.width(28.dp), corner = 4.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(book.title, style = sansStyle(13.5.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(book.author.ifBlank { book.format.uppercase() }, style = sansStyle(11.5.sp, color = p.mute), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("${percentOf(book.fraction)}%", style = monoStyle(12.sp, color = p.mute))
            }
        }
    }
}

// ---------- charts ----------

@Composable
internal fun DotsCard(chart: DotChart, period: HomePeriod, onDay: () -> Unit, showUnit: Boolean = true) {
    val p = LocalHomePalette.current
    HomeCard(onClick = onDay) {
        HomeCardHead("Reading time · ${period.words}", title = null) {
            if (chart.split) {
                LegendItem(p.pc, "PC")
                LegendItem(p.phone, "phone")
            } else {
                LegendItem(p.pc, "PC and phone")
            }
        }
        val most = chart.unitSeconds * SQUARES
        Row(modifier = Modifier.fillMaxWidth().height(140.dp)) {
            Column(modifier = Modifier.width(34.dp).fillMaxSize().padding(end = 6.dp), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.End) {
                listOf(most, most / 2, 0L).forEach { Text(if (it == 0L) "0" else formatSeconds(it), style = monoStyle(10.sp, color = p.mute), maxLines = 1) }
            }
            Canvas(modifier = Modifier.weight(1f).fillMaxSize()) {
                val n = chart.columns.size.coerceAtLeast(1)
                val gap = 3.dp.toPx()
                val cw = (size.width - gap * (n - 1)) / n
                val ch = (size.height - gap * (SQUARES - 1)) / SQUARES
                chart.columns.forEachIndexed { i, c ->
                    val pc = (c.pcSeconds.toDouble() / chart.unitSeconds).roundToInt()
                    val ph = (c.phoneSeconds.toDouble() / chart.unitSeconds).roundToInt()
                    for (r in 0 until SQUARES) {
                        val color = when {
                            c.future -> p.faint.copy(alpha = 0.5f)
                            r < pc -> p.pc
                            r < pc + ph -> p.phone
                            else -> p.faint
                        }
                        drawRoundRect(color, topLeft = Offset(i * (cw + gap), size.height - (r + 1) * ch - r * gap), size = Size(cw, ch), cornerRadius = CornerRadius(2.dp.toPx()))
                    }
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth().padding(start = 34.dp, top = 6.dp)) {
            // The board's labels: every column up to 14, else every third and the last; a label may run past its column.
            val every = if (chart.columns.size > 14) 3 else 1
            chart.columns.forEachIndexed { i, c ->
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                    Text(
                        if (i % every == 0 || i == chart.columns.lastIndex) c.label else "",
                        style = monoStyle(10.sp, color = p.mute),
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.wrapContentWidth(Alignment.CenterHorizontally, unbounded = true),
                    )
                }
            }
        }
        if (showUnit) Text(chart.unitLabel, style = monoStyle(10.5.sp, color = p.mute), modifier = Modifier.padding(top = 6.dp))
    }
}

/** When you read, this year: the two-hour slots of the day and the days of the week, as the board's rounded tiles. */
@Composable
internal fun WhenCard(data: WhenYouRead, onOpen: () -> Unit) {
    val p = LocalHomePalette.current
    HomeCard(onClick = onOpen) {
        HomeCardHead("When you read · this year", title = null) {
            Text("less", style = sansStyle(11.sp, color = p.mute))
            listOf(0.25f, 0.45f, 0.7f, 1f).forEach { LegendDot(lerp(p.panel, p.heat, it), square = true) }
            Text("more", style = sansStyle(11.sp, color = p.mute))
        }
        if (data.total == 0L) {
            Text("Read a little and the hours you read at show here.", style = sansStyle(13.sp, color = p.mute))
            return@HomeCard
        }
        fun tone(v: Long, most: Long) = if (v == 0L) p.faint else lerp(p.panel, p.heat, 0.2f + 0.8f * v / most.coerceAtLeast(1L))
        val slotMost = data.slots.max()
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            data.slots.forEach { v -> Box(Modifier.weight(1f).aspectRatio(0.8f).clip(RoundedCornerShape(5.dp)).background(tone(v, slotMost))) }
        }
        Row(modifier = Modifier.padding(top = 4.dp)) {
            data.slotLabels.forEachIndexed { i, l ->
                Text(if (i % 2 == 0) l.substringBefore(' ') + l.substringAfter(' ').take(1) else "", style = monoStyle(9.5.sp, color = p.mute), modifier = Modifier.weight(1f), maxLines = 1)
            }
        }
        val dayMost = data.weekdays.max()
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 10.dp)) {
            data.weekdays.forEachIndexed { i, v ->
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(5.dp)).background(tone(v, dayMost)))
                    Text(WeekdayNames[i].take(2), style = monoStyle(10.sp, color = p.mute), modifier = Modifier.padding(top = 3.dp))
                }
            }
        }
        val total = data.total.toDouble()
        // Slots run from 6 am in two-hour steps: 7 onwards is 8 pm through to 6 am.
        val after8 = data.slots.drop(7).sum()
        val beforeNoon = data.slots.take(3).sum()
        Row(modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
        }
        Row(modifier = Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val slot = data.busiestSlot
            SmallStat("${data.slotLabels[slot]}–${clockHour(6 + 2 * slot + 2)}", "your busiest two hours", Modifier.weight(1f))
            SmallStat(WeekdayNames[data.busiestDay], "your busiest day", Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallStat("${(after8 / total * 100).roundToInt()}%", "read after 8 pm", Modifier.weight(1f))
            SmallStat("${(beforeNoon / total * 100).roundToInt()}%", "read before noon", Modifier.weight(1f))
        }
    }
}

@Composable
internal fun SmallStat(value: String, label: String, modifier: Modifier = Modifier) {
    val p = LocalHomePalette.current
    Column(modifier = modifier) {
        Text(value, style = monoStyle(15.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = sansStyle(11.5.sp, color = p.mute), maxLines = 1)
    }
}

// ---------- what fills the books folder ----------

@Composable
internal fun PieCard(library: HomeLibrary, countKey: String, onLibrary: () -> Unit, paired: Boolean, libraryPath: String = "") {
    val p = LocalHomePalette.current
    // Books: what the books are (the desk's kinds); Space: the room each file type takes. Space alone from an older desk.
    val hasKinds = library.kinds.any { it.count > 0L }
    var bySpace by rememberSaveable { mutableStateOf(false) }
    val byBooks = hasKinds && !bySpace
    val slices = remember(library.formats, library.kinds, byBooks) { if (byBooks) PebblePie.kindSlices(library.kinds) else PebblePie.slices(library.formats) }
    val layout = remember(slices) { PebblePie.layout(slices) }
    var picked by rememberSaveable(slices) { mutableIntStateOf(-1) }
    HomeCard {
        // A short head that always fits beside the switch; the folders (long on a PC with several) on a line of their own.
        Row(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                HomeLabel(if (byBooks) "What's in your library" else "What fills your library")
                if (libraryPath.isNotBlank()) {
                    Text(shortFolders(libraryPath), style = sansStyle(12.sp, color = p.mute), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (hasKinds) PieModeSwitch(bySpace) { bySpace = it }
                GoButton("Open the library", onLibrary)
            }
        }
        if (layout == null) {
            Text(
                if (paired) "No books on your PC yet. Add a folder in Katana Desk and its kinds show here." else "Pair with Katana Desk to see what fills your PC's books.",
                style = sansStyle(13.sp, color = p.mute),
            )
            return@HomeCard
        }
        // The figure and the library's two counts beside the pie, as tall as it; the legend under both at the card's
        // full width, so each piece's name, share and count stay on one line.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val pie = (maxWidth - PIE_GAP) * PIE_WEIGHT / (1f + PIE_WEIGHT)
            Row(horizontalArrangement = Arrangement.spacedBy(PIE_GAP)) {
                // The figure and its two counts as one block, centred beside the pie: no gap in the middle of it.
                Column(modifier = Modifier.weight(1f).heightIn(min = pie), verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
                    Column {
                        if (byBooks) {
                            CountUpText(library.books.toDouble(), "$countKey/books", sansStyle(34.sp, FontWeight.Bold).copy(letterSpacing = (-1).sp)) { formatCount(it) }
                            Text("books, by what they are", style = sansStyle(13.sp, color = p.mute))
                        } else if (hasKinds) {
                            Text(formatBytes(library.bytes), style = sansStyle(34.sp, FontWeight.Bold).copy(letterSpacing = (-1).sp), maxLines = 1)
                            Text("${formatCount(library.books)} books, by the room they take", style = sansStyle(13.sp, color = p.mute))
                        } else {
                            CountUpText(library.books.toDouble(), "$countKey/books", sansStyle(34.sp, FontWeight.Bold).copy(letterSpacing = (-1).sp)) { formatCount(it) }
                            Text("books · ${formatBytes(library.bytes)}", style = sansStyle(13.sp, color = p.mute))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        SmallStat(formatCount(library.authors), "Authors")
                        SmallStat(formatCount(library.gone), "Files gone")
                    }
                }
                PebbleCanvas(layout, picked, onPick = { picked = if (picked == it) -1 else it }, modifier = Modifier.width(pie).aspectRatio(1f).padding(top = 6.dp))
            }
        }
        Column(modifier = Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            layout.pieces.forEachIndexed { i, piece ->
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(5.dp)).background(if (picked == i) p.panel2 else Color.Transparent)
                        .clickable { picked = if (picked == i) -1 else i }.padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(9.dp).clip(RoundedCornerShape(3.dp)).background(p.pieFill[i]))
                    Text(
                        "${piece.slice.name} · ${formatShare(piece.slice.share)}",
                        style = sansStyle(13.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 7.dp),
                    )
                    Text(
                        if (byBooks) formatCount(piece.slice.count) else formatBytes(piece.slice.bytes),
                        style = monoStyle(12.sp, color = p.mute),
                        maxLines = 1,
                        modifier = Modifier.padding(start = 10.dp),
                    )
                }
            }
        }
        val detail = layout.pieces.getOrNull(picked)?.slice
        Text(
            detail?.let { if (byBooks) "${it.detail} · ${formatShare(it.share)} of your books" else "${it.detail} · ${formatShare(it.share)} of the space · ${formatBytes(it.bytes)}" } ?: "Tap a piece for what's in it.",
            style = sansStyle(12.5.sp, color = p.mute),
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

private val PIE_GAP = 14.dp

/** The pie's share of the row beside the figure (the board's 1fr : 1.12fr). */
private const val PIE_WEIGHT = 1.12f

/** The pie's small Books | Space switch (.pmode). */
@Composable
private fun PieModeSwitch(bySpace: Boolean, onChange: (Boolean) -> Unit) {
    val p = LocalHomePalette.current
    Row(
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(p.panel).border(1.dp, p.line, RoundedCornerShape(10.dp)).padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        listOf(false to "Books", true to "Space").forEach { (space, label) ->
            val on = space == bySpace
            Box(
                modifier = Modifier
                    .height(24.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .then(if (on) Modifier.background(p.ink) else Modifier)
                    .clickable(role = Role.Tab, onClickLabel = "Count by $label") { onChange(space) }
                    .semantics { selected = on }
                    .padding(horizontal = 9.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, style = sansStyle(12.sp, FontWeight.Medium, if (on) p.bg else p.mute), maxLines = 1) }
        }
    }
}

/** The pebble pie itself: each piece filled, its real percent on it; a tapped piece stands out a little. */
@Composable
internal fun PebbleCanvas(layout: PebblePieLayout, picked: Int, onPick: (Int) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalHomePalette.current
    val measurer = rememberTextMeasurer()
    val labelStyle = sansStyle(12.sp, FontWeight.SemiBold)
    Canvas(
        modifier = modifier
            .semantics { contentDescription = layout.pieces.joinToString { "${it.slice.name} ${formatShare(it.slice.share)}" } }
            .pointerInput(layout) {
                detectTapGestures { tap ->
                    val k = size.width / (PEBBLE_BOX + 2 * PIE_PAD)
                    val pt = PebblePoint(tap.x / k - PIE_PAD, tap.y / k - PIE_PAD)
                    val hit = layout.pieces.indexOfFirst { PebblePie.inside(pt, it.shape.outline) }
                    if (hit >= 0) onPick(hit)
                }
            },
    ) {
        val k = (size.width / (PEBBLE_BOX + 2 * PIE_PAD)).toFloat()
        layout.pieces.forEachIndexed { i, piece ->
            val shape = piece.shape
            val nudge = if (i == picked) {
                val d = shape.centroid - shape.meet
                val len = d.length.takeIf { it > 1e-6 } ?: 1.0
                Offset((d.x / len * 4 * k).toFloat(), (d.y / len * 4 * k).toFloat())
            } else {
                Offset.Zero
            }
            val alpha = if (picked < 0 || picked == i) 1f else 0.4f
            translate(nudge.x, nudge.y) {
                drawPath(pebblePath(shape.outline, size.width, PIE_PAD.toFloat()), p.pieFill[i].copy(alpha = alpha))
                val text = measurer.measure(formatShare(piece.slice.share), labelStyle.copy(color = p.pieText[i]))
                val cx = ((shape.centroid.x + PIE_PAD) * k).toFloat()
                val cy = ((shape.centroid.y + PIE_PAD) * k).toFloat()
                drawText(text, topLeft = Offset(cx - text.size.width / 2f, cy - text.size.height / 2f), alpha = alpha)
            }
        }
    }
}

// ---------- pair and empty ----------

@Composable
internal fun EmptyCard(label: String, title: String, text: String, action: String?, onAction: () -> Unit) {
    val p = LocalHomePalette.current
    HomeCard {
        HomeLabel(label)
        Text(title, style = sansStyle(17.sp, FontWeight.Bold), modifier = Modifier.padding(top = 4.dp))
        Text(text, style = sansStyle(13.sp, color = p.mute), modifier = Modifier.padding(top = 4.dp))
        if (action != null) HomeGhostButton(action, onAction, Modifier.padding(top = 10.dp))
    }
}

@Composable
internal fun PairCard(onPair: () -> Unit) {
    val p = LocalHomePalette.current
    HomeCard(padding = 16.dp) {
        HomeLabel("Katana Desk")
        Text("Pair with Katana Desk", style = sansStyle(22.sp, FontWeight.ExtraBold), modifier = Modifier.padding(top = 4.dp))
        Text(
            "Your PC's books, what you're reading and how long, PC and phone together. Open Katana Desk on your PC, then pair it here.",
            style = sansStyle(13.5.sp, color = p.mute),
            modifier = Modifier.padding(top = 6.dp),
        )
        HomePillButton("Pair with Katana Desk", onPair, Modifier.padding(top = 12.dp))
    }
}

/** Under the figures when they're the phone's own: what pairing adds, and the way to do it. */
@Composable
internal fun PairHint(older: Boolean, onPair: () -> Unit) {
    val p = LocalHomePalette.current
    HomeCard(background = p.panel2) {
        Text(
            if (older) "Your Katana Desk sends no Home figures yet. Update it on your PC; until then these are this device's own." else "These are this device's own figures. Pair with Katana Desk to add your PC's books and reading.",
            style = sansStyle(13.sp, color = p.mute),
        )
        if (!older) HomeGhostButton("Pair with Katana Desk", onPair, Modifier.padding(top = 10.dp))
    }
}

/** Paired with nothing kept from before: the first answer on its way, or ([unreachable]) the desk didn't answer. */
@Composable
internal fun LoadingCard(unreachable: Boolean, onRetry: () -> Unit) {
    val p = LocalHomePalette.current
    HomeCard {
        HomeLabel("Katana Desk")
        Text(
            if (unreachable) "Katana Desk isn't reachable" else "Getting your figures from Katana Desk",
            style = sansStyle(17.sp, FontWeight.Bold),
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            if (unreachable) {
                "Open Katana Desk on your PC, on the same Wi-Fi or on Tailscale, then try again. Your figures stay on this device once they've come."
            } else {
                "Your books, what you're reading and how long, PC and phone together. This takes a moment the first time."
            },
            style = sansStyle(13.sp, color = p.mute),
            modifier = Modifier.padding(top = 4.dp),
        )
        HomeGhostButton("Try again", onRetry, Modifier.padding(top = 10.dp))
    }
}

private const val SQUARES = 12
private const val PIE_PAD = 6.0

/**
 * The library's folders short enough for the pie's second line: a long one keeps its drive and its own name
 * ("C:\Users\Me\Documents\Apps\books" -> "C:\…\books"); short ones stay whole.
 */
internal fun shortFolders(path: String): String = path.split(" + ").joinToString(" + ") { folder ->
    val parts = folder.split('\\', '/').filter(String::isNotEmpty)
    if (folder.length <= SHORT_FOLDER || parts.size <= 2) {
        folder
    } else {
        val slash = if (folder.contains('\\')) "\\" else "/"
        val lead = if (folder.startsWith(slash)) slash else ""
        "$lead${parts.first()}$slash…$slash${parts.last()}"
    }
}

private const val SHORT_FOLDER = 22
