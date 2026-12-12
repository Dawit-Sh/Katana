package com.example.unifiedreader.feature.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

// The board's phone Home cards (round 3): TODAY with its ring, STREAK with four weeks of days, TIME with a sparkline,
// PAGES with a row of spines. Each its own picture.

/** TODAY on the goal's gradient: the percent of the goal, what's left, and a ring with the minutes in it. */
@Composable
internal fun TodayCard(todaySeconds: Long, goalMinutes: Int, countKey: String, onGoal: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalHomePalette.current
    val read = (todaySeconds / SECONDS_PER_MINUTE.toDouble()).roundToInt()
    val fraction = if (goalMinutes > 0) read.toDouble() / goalMinutes else 0.0
    val percent = (fraction * 100).roundToInt()
    val left = max(0, goalMinutes - read)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.radialGradient(listOf(p.goal[0], p.goal[1], p.goal[2]), center = Offset(60f, 0f), radius = 700f))
            .clickable(onClickLabel = "Change the daily goal", onClick = onGoal)
            .padding(12.dp),
    ) {
        HomeLabel("Today", color = Color.White.copy(alpha = 0.75f), size = 10.5.sp)
        Row(modifier = Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                CountUpText(percent.toDouble(), "$countKey/today", sansStyle(if ("$percent%".length > 3) 23.sp else 28.sp, FontWeight.Bold, Color.White).copy(lineHeight = 30.sp)) { "${it.roundToInt()}%" }
                Text(if (left > 0) "$left min to go" else "goal met", style = sansStyle(12.sp, color = Color.White.copy(alpha = 0.85f)), maxLines = 1, modifier = Modifier.padding(top = 3.dp))
            }
            GoalRing(fraction, if (read < 60) "${read}m" else "${read / 60}h${(read % 60).toString().padStart(2, '0')}", "$read of $goalMinutes minutes today")
        }
        Text("$read of $goalMinutes min", style = sansStyle(12.sp, color = Color.White.copy(alpha = 0.85f)), maxLines = 1, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun GoalRing(fraction: Double, centre: String, description: String) {
    Box(modifier = Modifier.size(54.dp).semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(54.dp)) {
            val stroke = size.width * 7f / 60f
            val inset = size.width * 5f / 60f
            val arc = Size(size.width - 2 * inset, size.height - 2 * inset)
            drawArc(Color.White.copy(alpha = 0.28f), 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
            val sweep = (360 * fraction.coerceIn(0.0, 1.0)).toFloat()
            if (sweep > 0f) drawArc(Color.White, -90f, sweep, false, Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Text(centre, style = monoStyle(12.sp, FontWeight.SemiBold, Color.White), maxLines = 1)
    }
}

/**
 * STREAK: the days in a row, and the last four calendar weeks as small squares (Monday first): read days in the
 * accent (full in the streak, faded before it), today ringed, the days to come dashed.
 */
@Composable
internal fun StreakCard(dashboard: HomeDashboard, countKey: String, modifier: Modifier = Modifier) {
    val p = LocalHomePalette.current
    val streak = dashboard.streak
    val cells = remember(dashboard) { dashboard.fourWeeks() }
    val read = cells.count { it.read }
    val past = cells.count { !it.future }
    HomeCard(modifier = modifier, padding = 12.dp) {
        HomeLabel("Streak", size = 10.5.sp)
        Row(modifier = Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                CountUpText(streak.days.toDouble(), "$countKey/streak", monoStyle(28.sp, FontWeight.SemiBold).copy(lineHeight = 30.sp)) { formatCount(it) }
                Text(if (streak.days == 1) "day" else "days", style = sansStyle(12.sp, color = p.mute), maxLines = 1, modifier = Modifier.padding(top = 3.dp))
            }
            Column(
                modifier = Modifier.semantics { contentDescription = "The last four weeks: $read of $past days read" },
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                cells.chunked(DAYS_A_WEEK).forEach { week ->
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        week.forEach { cell ->
                            val shape = RoundedCornerShape(2.dp)
                            Box(
                                Modifier
                                    .size(6.dp)
                                    .then(
                                        when {
                                            cell.future -> Modifier.dashedSquare(p.mute)
                                            cell.read -> Modifier.clip(shape).background(p.accent.copy(alpha = if (cell.inStreak) 1f else 0.45f))
                                            else -> Modifier.clip(shape).background(p.faint)
                                        },
                                    )
                                    .then(if (cell.today) Modifier.border(1.5.dp, p.ink, shape) else Modifier),
                            )
                        }
                    }
                }
            }
        }
        Text(if (streak.best > 0) "best ${streak.best}" else "read today to start one", style = sansStyle(12.sp, color = p.mute), maxLines = 1, modifier = Modifier.padding(top = 6.dp))
    }
}

// A day to come: a dashed outline (.scal i.f).
private fun Modifier.dashedSquare(color: Color): Modifier = drawBehind {
    drawRoundRect(
        color,
        cornerRadius = CornerRadius(2.dp.toPx()),
        style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.5.dp.toPx(), 1.dp.toPx()))),
    )
}

internal data class StreakCell(val date: LocalDate, val read: Boolean, val inStreak: Boolean, val today: Boolean, val future: Boolean)

/** The streak card's 28 days: the four calendar weeks (Monday first) up to this week's Sunday. */
internal fun HomeDashboard.fourWeeks(): List<StreakCell> {
    val today = parseDay(today) ?: LocalDate.now()
    val seconds = HashMap<String, Long>()
    year.days.forEach { seconds[it.date] = it.seconds }
    recentDays.forEach { seconds[it.date] = maxOf(seconds[it.date] ?: 0L, it.seconds) }
    week.days.forEach { seconds[it.date] = maxOf(seconds[it.date] ?: 0L, it.seconds) }
    if (goal.todaySeconds > 0L) seconds[today.toString()] = maxOf(seconds[today.toString()] ?: 0L, goal.todaySeconds)
    val sunday = today.plusDays((DayOfWeek.SUNDAY.value - today.dayOfWeek.value).toLong())
    val first = sunday.minusDays(FOUR_WEEKS - 1L)
    val streakFrom = today.minusDays(max(0, streak.days - 1).toLong())
    return (0 until FOUR_WEEKS).map { i ->
        val date = first.plusDays(i.toLong())
        val read = (seconds[date.toString()] ?: 0L) > 0L
        StreakCell(date, read && date <= today, read && streak.days > 0 && date >= streakFrom && date <= today, date == today, date > today)
    }
}

/**
 * TIME for the period: the figure counting up, its change (else [noteWithoutChange]), and a sparkline of the period's
 * days; [across] names the period for the line's description.
 */
@Composable
internal fun TimeCard(
    label: String,
    seconds: Long,
    change: String?,
    spark: List<Long>,
    countKey: String,
    modifier: Modifier = Modifier,
    across: String = label.substringAfter("· "),
    noteWithoutChange: String = "",
) {
    val p = LocalHomePalette.current
    HomeCard(modifier = modifier, padding = 12.dp) {
        HomeLabel(label, size = 10.5.sp)
        CountUpText(seconds.toDouble(), countKey, monoStyle(22.sp, FontWeight.SemiBold), Modifier.padding(top = 6.dp)) { formatSeconds(it.toLong()) }
        Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val note = change?.substringBefore(' ') ?: noteWithoutChange
            Text(note.ifEmpty { " " }, style = sansStyle(12.sp, color = if (note.startsWith("+")) p.up else p.mute), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Sparkline(spark, across)
        }
    }
}

@Composable
private fun Sparkline(values: List<Long>, across: String) {
    val p = LocalHomePalette.current
    if (values.isEmpty()) return
    val most = values.maxOrNull()?.takeIf { it > 0 } ?: 1L
    Canvas(modifier = Modifier.width(64.dp).height(26.dp).semantics { contentDescription = "Time read across $across" }) {
        if (values.size == 1) {
            // The period's first day (a Monday, the 1st of January): its dot, and the days to come as a dashed line.
            val y = size.height - 3.dp.toPx() - (values[0].toFloat() / most) * (size.height - 7.dp.toPx())
            val dash = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()))
            drawLine(p.mute, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx(), pathEffect = dash)
            drawCircle(p.ink, 2.6.dp.toPx(), Offset(2.6.dp.toPx(), y))
            return@Canvas
        }
        val step = size.width / (values.size - 1)
        val points = values.mapIndexed { i, v -> Offset(i * step, size.height - 3.dp.toPx() - (v.toFloat() / most) * (size.height - 7.dp.toPx())) }
        val line = Path().apply { points.forEachIndexed { i, pt -> if (i == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y) } }
        val fill = Path().apply {
            addPath(line)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(fill, p.ink.copy(alpha = 0.10f))
        drawPath(line, p.ink, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(p.ink, 2.6.dp.toPx(), points.last())
    }
}

/**
 * PAGES: the figure, and beside it a shelf filling with a book spine for every 300 pages; the shelf's other places
 * stand empty, faint, so a week of few pages still shows its shelf. "≈ n books" (or "none yet") under it.
 */
@Composable
internal fun PagesCard(pages: Long, change: String?, countKey: String, modifier: Modifier = Modifier) {
    val p = LocalHomePalette.current
    val books = booksOfPages(pages)
    val figure = monoStyle(22.sp, FontWeight.SemiBold)
    HomeCard(modifier = modifier, padding = 12.dp) {
        HomeLabel("Pages", size = 10.5.sp)
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // The figure keeps its final width while it counts up, so the shelf beside it doesn't shift.
            Box {
                Text(
                    formatCount(pages),
                    style = figure.copy(color = Color.Transparent),
                    maxLines = 1,
                    modifier = Modifier.clearAndSetSemantics {},
                )
                CountUpText(pages.toDouble(), countKey, figure) { formatCount(it) }
            }
            PagesShelf(
                books,
                Modifier.weight(1f).height(SHELF_HEIGHT).semantics {
                    contentDescription = if (books == 0L) "No pages yet" else "About $books ${bookWord(books)} of 300 pages"
                },
            )
        }
        Row(modifier = Modifier.padding(top = 3.dp)) {
            val note = change?.substringBefore(' ').orEmpty()
            if (note.isNotEmpty()) Text(note, style = sansStyle(12.sp, color = if (note.startsWith("+")) p.up else p.mute), maxLines = 1)
            Text((if (note.isNotEmpty()) " · " else "") + pagesWords(books), style = sansStyle(12.sp, color = p.mute), maxLines = 1)
        }
    }
}

/** The shelf: as many places as its width holds, the first [books] of them spines (the board's), the rest faint. */
@Composable
private fun PagesShelf(books: Long, modifier: Modifier) {
    val p = LocalHomePalette.current
    Canvas(modifier = modifier) {
        val spine = SPINE_WIDTH.toPx()
        val minGap = SPINE_GAP.toPx()
        val ledge = 1.dp.toPx()
        val places = ((size.width + minGap) / (spine + minGap)).toInt().coerceIn(1, MAX_SHELF_PLACES)
        val gap = if (places > 1) (size.width - places * spine) / (places - 1) else 0f
        val floor = size.height - ledge
        val unit = floor / SpineHeights.max()
        drawRect(p.line, topLeft = Offset(0f, floor), size = Size(size.width, ledge))
        for (i in 0 until places) {
            val k = i % SpineHeights.size
            val h = SpineHeights[k] * unit
            val color = if (i < books) p.ink.copy(alpha = SpineAlphas[k]) else p.faint
            drawRoundRect(color, Offset(i * (spine + gap), floor - h), Size(spine, h), CornerRadius(1.5.dp.toPx()))
        }
    }
}

/** About how many books [pages] make, at 300 a book: none for none, at least one for any. */
internal fun booksOfPages(pages: Long): Long = if (pages <= 0L) 0L else max(1L, (pages / PAGES_A_BOOK.toDouble()).roundToLong())

/** "book" for one, "books" for any other count. */
private fun bookWord(count: Long): String = if (count == 1L) "book" else "books"

/** "≈ 4 books", "≈ 1 book", or "none yet" for no pages. */
internal fun pagesWords(books: Long): String = when (books) {
    0L -> "none yet"
    1L -> "≈ 1 book"
    else -> "≈ $books books"
}

/**
 * FINISHED for the period: the figure, and the pile of books finished (up to four, one on another), with the books
 * almost done dashed on top of it and the places still free faint.
 */
@Composable
internal fun FinishedCard(finished: Int, words: String, almost: Int, countKey: String, modifier: Modifier = Modifier) {
    val p = LocalHomePalette.current
    HomeCard(modifier = modifier, padding = 12.dp) {
        HomeLabel("Finished", size = 10.5.sp)
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                CountUpText(finished.toDouble(), countKey, monoStyle(28.sp, FontWeight.SemiBold).copy(lineHeight = 30.sp)) {
                    formatCount(it)
                }
                Text(bookWord(finished.toLong()), style = sansStyle(12.sp, color = p.mute), maxLines = 1, modifier = Modifier.padding(top = 3.dp))
            }
            FinishedPile(
                finished,
                almost,
                Modifier.size(PILE_WIDTH, PILE_HEIGHT).semantics {
                    contentDescription = "$finished ${bookWord(finished.toLong())} finished" + if (almost > 0) ", $almost almost there" else ""
                },
            )
        }
        Text(
            words,
            style = sansStyle(12.sp, color = p.mute),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** Books lying flat, one on another from the bottom: the finished ones solid, the ones to come (almost done) dashed. */
@Composable
private fun FinishedPile(finished: Int, almost: Int, modifier: Modifier) {
    val p = LocalHomePalette.current
    Canvas(modifier = modifier) {
        val solid = finished.coerceIn(0, PILE_BOOKS)
        val dashed = almost.coerceIn(0, PILE_BOOKS - solid)
        val book = (size.height - (PILE_BOOKS - 1) * PILE_GAP.toPx()) / PILE_BOOKS
        val corner = CornerRadius(1.5.dp.toPx())
        // The places still free stay faint, like the PAGES shelf's, so an empty week still reads as a pile.
        for (i in 0 until PILE_BOOKS) {
            val k = i % PileWidths.size
            val w = size.width * PileWidths[k]
            val x = size.width * PileShifts[k]
            val y = size.height - (i + 1) * book - i * PILE_GAP.toPx()
            if (i >= solid + dashed) {
                drawRoundRect(p.faint, Offset(x, y), Size(w, book), corner)
            } else if (i < solid) {
                drawRoundRect(p.ink.copy(alpha = SpineAlphas[k]), Offset(x, y), Size(w, book), corner)
                // The pages' edge at its right end.
                val edge = 2.5.dp.toPx()
                val inset = 1.2.dp.toPx()
                drawRect(p.panel.copy(alpha = 0.55f), Offset(x + w - edge - 1.dp.toPx(), y + inset), Size(edge, book - 2 * inset))
            } else {
                val stroke = 1.dp.toPx()
                drawRoundRect(
                    p.mute,
                    Offset(x + stroke / 2, y + stroke / 2),
                    Size(w - stroke, book - stroke),
                    corner,
                    style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 1.5.dp.toPx()))),
                )
            }
        }
    }
}

/** The time read on each day (or month) of [period], for the TIME card's line; the days to come left out. */
internal fun HomeDashboard.sparkOf(period: HomePeriod): List<Long> =
    dotChart(period).columns.filterNot(DotColumn::future).map { it.pcSeconds + it.phoneSeconds }

// ---------- devices ----------

/**
 * The avatar's sheet: the desk and phones in step, this phone (once, as This phone, however many of its pairings the
 * desk lists: [phoneId] and [phoneNames] find them), linking another device, Settings.
 */
@Composable
internal fun DevicesSheet(
    devices: List<HomeDevice>,
    paired: Boolean,
    phoneModel: String,
    phoneId: String,
    phoneNames: List<String>,
    now: Long,
    actions: HomeActions,
    onDismiss: () -> Unit,
) {
    val p = LocalHomePalette.current
    KatanaSheet(onDismiss, "Your devices") {
        Text("Your devices", style = sansStyle(18.sp, FontWeight.ExtraBold))
        Text("Where your books and your place stay in step.", style = sansStyle(13.sp, color = p.mute))
        Box(Modifier.height(4.dp))
        devices.filter(HomeDevice::isPc).forEach { d ->
            DeviceRow("pc", "${d.name} · Katana Desk", if (d.online) "in step · reachable now" else d.lastSeenAtEpochMillis?.let { "last in step ${ageLine(it, now)}" } ?: "not reached yet") {
                Box(Modifier.size(9.dp).clip(CircleShape).background(if (d.online) Color(0xFF3FC27A) else p.faint))
            }
        }
        if (paired && devices.none(HomeDevice::isPc)) DeviceRow("pc", "Katana Desk", "paired") {}
        DeviceRow("phone", "This device", phoneModel.ifBlank { "Android" }) {}
        devices.filterNot(HomeDevice::isPc).filterNot { isThisPhone(it, phoneId, phoneNames) }.forEach { d ->
            DeviceRow("phone", d.name, d.lastSeenAtEpochMillis?.let { "last in step ${ageLine(it, now)}" } ?: "paired with your PC") {}
        }
        DeviceRow("plus", if (paired) "Link another device" else "Link your PC", "A PC with Katana Desk, by its 6-digit code", onClick = {
            onDismiss()
            actions.pair()
        }) {}
        DeviceRow("set", "Settings", "Reading, sync, notes and kinds, look", onClick = {
            onDismiss()
            actions.openSettings()
        }) {}
    }
}

@Composable
private fun DeviceRow(icon: String, title: String, text: String, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit) {
    val p = LocalHomePalette.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .padding(top = 6.dp)
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, p.line, shape)
            .then(if (onClick != null) Modifier.clickable(onClickLabel = title, onClick = onClick) else Modifier)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(p.panel2), contentAlignment = Alignment.Center) { HomeIcon(icon, p.ink, Modifier.size(16.dp)) }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = sansStyle(15.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(text, style = sansStyle(12.5.sp, color = p.mute), maxLines = 2)
        }
        trailing()
    }
}

/** The header's sun / moon: the sun on a dark screen (to light), the moon on a light one (to dark). */
@Composable
internal fun ThemeButton(dark: Boolean, onClick: () -> Unit) {
    PhoneIconButton(if (dark) "sun" else "moon", if (dark) "Switch to light" else "Switch to dark", onClick)
}

private val SpineHeights = listOf(22, 28, 19, 25, 30, 21)
private val SpineAlphas = listOf(0.78f, 0.52f, 0.66f, 0.40f, 0.85f, 0.58f)
private const val PAGES_A_BOOK = 300
private const val MAX_SHELF_PLACES = 16
private const val PILE_BOOKS = 4
private val SHELF_HEIGHT = 30.dp
private val SPINE_WIDTH = 5.dp
private val SPINE_GAP = 2.dp
private val PILE_WIDTH = 46.dp
private val PILE_HEIGHT = 34.dp
private val PILE_GAP = 1.5.dp

/** The finished pile's books: each one's width and how far it sits from the left, as parts of the pile's width. */
private val PileWidths = listOf(0.92f, 0.78f, 0.86f, 0.70f)
private val PileShifts = listOf(0.04f, 0.12f, 0.0f, 0.18f)
private const val FOUR_WEEKS = 28
private const val DAYS_A_WEEK = 7
