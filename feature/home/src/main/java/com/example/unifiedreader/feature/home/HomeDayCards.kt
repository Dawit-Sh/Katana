package com.example.unifiedreader.feature.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

// The cards drawn from the contract's round-2 fields (twoWeekHours, weekSittings, recentlyAdded, bookDays with
// continue.startFraction): the board's own versions of what round 1 stood in for.

/**
 * The board's "When you read" grid (phone: the last seven days): two-hour rows from 6 am down, days across, each
 * rounded tile as strong as the minutes read in it. A tap on a tile says its day, hours and minutes.
 */
@Composable
internal fun HeatCard(grid: HeatGrid, today: String) {
    val p = LocalHomePalette.current
    var picked by remember(grid) { mutableStateOf<Pair<Int, Int>?>(null) }
    HomeCard {
        HomeCardHead("When you read", title = null) {
            Text("less", style = sansStyle(11.sp, color = p.mute))
            listOf(0.25f, 0.45f, 0.7f, 1f).forEach { LegendDot(lerp(p.panel, p.heat, it), square = true) }
            Text("more", style = sansStyle(11.sp, color = p.mute))
        }
        val n = grid.days.size
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            HEAT_ROWS.forEachIndexed { r, hour ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(hour.toString(), style = monoStyle(10.5.sp, color = p.mute), maxLines = 1, modifier = Modifier.width(HEAT_LABEL))
                    for (c in 0 until n) {
                        val minutes = grid.at(r, c) / 60.0
                        val on = picked == r to c
                        val tone = if (grid.days[c] > today) futureTone(r, c) else heatTone(minutes)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(HEAT_ASPECT)
                                .clip(RoundedCornerShape(5.dp))
                                .background(tone)
                                .then(if (on) Modifier.border(2.dp, p.ink, RoundedCornerShape(5.dp)) else Modifier)
                                .clickable(onClickLabel = "${dayLabel(grid.days[c])}, ${heatSlot(r)}") { picked = if (on) null else r to c },
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.width(HEAT_LABEL))
                grid.days.forEach { day ->
                    Text(
                        parseDay(day)?.dayOfMonth?.toString() ?: "",
                        style = monoStyle(10.5.sp, color = p.mute),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.weight(1f).padding(top = 2.dp),
                    )
                }
            }
        }
        picked?.let { (r, c) ->
            val minutes = (grid.at(r, c) / 60.0).roundToInt()
            Text(
                when {
                    grid.days[c] > today -> "${dayLabel(grid.days[c])} · not yet"
                    minutes > 0 -> "${dayLabel(grid.days[c])} · ${heatSlot(r)} · $minutes min"
                    else -> "${dayLabel(grid.days[c])} · ${heatSlot(r)} · nothing read"
                },
                style = monoStyle(11.5.sp, color = p.mute),
                modifier = Modifier.padding(top = 10.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The board's tile colour: faint when nothing was read, else the heat colour from 20% (a minute) to full (40 min). */
@Composable
private fun heatTone(minutes: Double): Color {
    val p = LocalHomePalette.current
    return if (minutes <= 0.0) p.faint else lerp(p.panel, p.heat, ((20 + minOf(80.0, minutes * 2)) / 100).toFloat())
}

/** A day still to come: the board's faint grey, a little stronger or weaker tile by tile. */
@Composable
private fun futureTone(row: Int, day: Int): Color {
    val seed = ((row + 3L) * (day + 5L) * 2_654_435_761L % 4_294_967_296L % 20L).toFloat()
    return LocalHomePalette.current.mute.copy(alpha = 0.12f + seed / 100f)
}

/** "8 pm–10 pm"; the last row runs from 2 am to 6 am. */
internal fun heatSlot(row: Int): String {
    val from = HEAT_ROWS[row]
    val to = if (row == HEAT_ROWS.lastIndex) 6 else (from + 2) % 24
    return "${clockHour(from)}–${clockHour(to)}"
}

/**
 * The board's sittings timeline: one row per day (the last few, today last) with its bar from 6 am to 2 am (or on to
 * the hour after the latest sitting, the same for every row), PC and phone each in their colour, and the day's total.
 * A tap opens the journal.
 */
@Composable
internal fun TimelineCard(days: List<HomeSittingDay>, today: String, onDay: () -> Unit) {
    val p = LocalHomePalette.current
    val several = days.size > 1
    HomeCard(onClick = onDay) {
        HomeCardHead(if (several) "Sittings · last ${days.size} days" else "Sittings · today", "When and where you read") {
            LegendItem(p.pc, "PC", square = false)
            LegendItem(p.phone, "phone", square = false)
        }
        if (days.all { it.sittings.isEmpty() }) {
            Text(
                if (several) "Nothing read these days. Each sitting shows here as a bar, PC and phone in their own colour." else "Nothing read yet today. Each sitting shows here as a bar, PC and phone in their own colour.",
                style = sansStyle(13.sp, color = p.mute),
            )
            return@HomeCard
        }
        val end = barEndMinutes(days.flatMap { it.sittings })
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            days.forEach { day ->
                val isToday = day.date == today
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        if (isToday) "Today" else dayShortLabel(day.date),
                        style = monoStyle(11.5.sp, FontWeight.Medium, if (isToday) p.ink else p.mute),
                        maxLines = 1,
                        modifier = Modifier.width(TL_DAY),
                    )
                    SittingsBar(day.sittings, 22.dp, Modifier.weight(1f), endMinutes = end)
                    Text(
                        formatSeconds(day.seconds),
                        style = monoStyle(12.5.sp, FontWeight.SemiBold),
                        modifier = Modifier.width(TL_SUM),
                        textAlign = TextAlign.End,
                        maxLines = 1,
                    )
                }
            }
        }
        Row(modifier = Modifier.padding(start = TL_DAY + 12.dp, end = TL_SUM + 12.dp)) { BarAxis(end) }
    }
}

/**
 * "Your days with it", under the book being continued: its last 14 days, minutes a day on the PC and the phone, how
 * far in it stood at each day's end, and three figures read off them. A tap on a day opens the journal.
 */
@Composable
internal fun BookDaysStrip(days: List<HomeBookDay>, figures: BookDaysFigures, today: String, onDay: () -> Unit) {
    val p = LocalHomePalette.current
    Column(modifier = Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
        Row(modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            HomeLabel("Your days with it", modifier = Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                LegendItem(p.pc, "PC")
                LegendItem(p.phone, "phone")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.width(12.dp).height(1.5.dp).background(p.ink.copy(alpha = 0.45f)))
                    Text("how far in", style = sansStyle(11.5.sp, color = p.mute), maxLines = 1)
                }
            }
        }
        val most = maxOf(BD_SCALE_SECONDS, days.maxOf { it.pcSeconds + it.deviceSeconds })
        // How far in, drawn as a step line between where the 14 days started and where they ended.
        val places = days.map { it.fractionAtEnd }
        val known = places.filterNotNull()
        val lo = minOf(known.minOrNull() ?: 0.0, (figures.endPercent ?: 0) / 100.0)
        val hi = maxOf(known.maxOrNull() ?: 0.0, (figures.endPercent ?: 0) / 100.0)
        Box(modifier = Modifier.fillMaxWidth().height(BD_HEIGHT)) {
            Canvas(modifier = Modifier.fillMaxSize().padding(bottom = 16.dp)) {
                val n = days.size
                val gap = 4.dp.toPx()
                val colW = (size.width - gap * (n - 1)) / n
                val inset = 2.dp.toPx()
                if (known.isNotEmpty()) {
                    fun y(f: Double): Float {
                        val k = if (hi - lo > 1e-9) ((f - lo) / (hi - lo)).toFloat() else 0.5f
                        return size.height - k * size.height * 0.93f
                    }
                    var last = places.firstNotNullOfOrNull { it } ?: lo
                    val step = size.width / n
                    val line = Path()
                    places.forEachIndexed { i, f ->
                        val v = f ?: last
                        last = v
                        val yy = y(v)
                        if (i == 0) line.moveTo(0f, yy) else line.lineTo(i * step, yy)
                        line.lineTo((i + 1) * step, yy)
                    }
                    val area = Path().apply {
                        addPath(line)
                        lineTo(size.width, size.height)
                        lineTo(0f, size.height)
                        close()
                    }
                    drawPath(area, p.ink.copy(alpha = 0.06f))
                    drawPath(line, p.ink.copy(alpha = 0.38f), style = Stroke(width = 1.4.dp.toPx()))
                }
                // Each day: the phone's minutes on top of the PC's, from the bottom; a faint stub for a day not read.
                days.forEachIndexed { i, day ->
                    val x = i * (colW + gap) + inset
                    val w = colW - 2 * inset
                    val corner = CornerRadius(3.dp.toPx())
                    if (day.pcSeconds + day.deviceSeconds == 0L) {
                        val h = 3.dp.toPx()
                        drawRoundRect(p.faint, Offset(x, size.height - h), Size(w, h), CornerRadius(2.dp.toPx()))
                        return@forEachIndexed
                    }
                    var bottom = size.height
                    listOf(day.pcSeconds to p.pc, day.deviceSeconds to p.phone).forEach { (secs, color) ->
                        if (secs <= 0L) return@forEach
                        val h = maxOf(3.dp.toPx(), size.height * secs / most)
                        drawRoundRect(color, Offset(x, bottom - h), Size(w, h), corner)
                        bottom -= h + 2.dp.toPx()
                    }
                }
            }
            figures.endPercent?.let {
                Text("$it%", style = monoStyle(10.5.sp, FontWeight.SemiBold, p.mute), modifier = Modifier.align(Alignment.TopEnd).padding(end = 2.dp))
            }
            Row(modifier = Modifier.fillMaxSize().padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                days.forEach { day ->
                    val total = day.pcSeconds + day.deviceSeconds
                    val words = if (total > 0) {
                        "${dayLabel(day.date)}, ${day.sittings} sitting${if (day.sittings == 1) "" else "s"}, ${formatSeconds(total)}" +
                            (day.fractionAtEnd?.let { ", ${percentOf(it)}% in by the end" } ?: "")
                    } else {
                        "${dayLabel(day.date)}, not read"
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .clip(RoundedCornerShape(5.dp))
                            .clickable(onClickLabel = "Open the journal", onClick = onDay)
                            .semantics { contentDescription = words },
                    )
                }
            }
            Row(modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                days.forEach { day ->
                    val now = day.date == today
                    Text(
                        dayInitial(day.date),
                        style = monoStyle(10.sp, if (now) FontWeight.Bold else FontWeight.Medium, if (now) p.ink else p.mute),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DayFigure("${figures.daysRead} of ${figures.days}", "days you read it", Modifier.weight(1f))
            DayFigure(figures.averageSittingSeconds?.let(::formatSeconds) ?: "–", "an average sitting", Modifier.weight(1f))
            DayFigure(figures.gain ?: "–", figures.sinceWords.ifBlank { "how far it moved" }, Modifier.weight(1.25f))
        }
    }
}

@Composable
private fun DayFigure(value: String, label: String, modifier: Modifier = Modifier) {
    val p = LocalHomePalette.current
    Column(modifier = modifier) {
        Text(value, style = monoStyle(15.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = sansStyle(11.5.sp, color = p.mute).copy(lineHeight = 14.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The board's "Recently added" (phone): the books that came into the PC's folder last, newest first; cover, title,
 * author and size. A tap opens the book's sheet; ↗ opens the library.
 */
@Composable
internal fun RecentlyAddedCard(books: List<HomeBook>, libraryPath: String, count: Int, onBook: (HomeBookRef) -> Unit, onLibrary: () -> Unit) {
    val p = LocalHomePalette.current
    HomeCard {
        HomeCardHead("Recently added", if (libraryPath.isNotBlank()) "New in $libraryPath" else "New in your library") {
            GoButton("Open the library", onLibrary)
        }
        books.take(count).forEachIndexed { i, book ->
            val ref = book.ref().copy(size = book.size)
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
                val side = book.size.ifBlank { book.addedAtEpochMillis?.let { dateLabel(it) } ?: book.format.uppercase() }
                Text(side, style = monoStyle(12.sp, color = p.mute), maxLines = 1, textAlign = TextAlign.End)
            }
        }
    }
}

private val HEAT_LABEL = 26.dp
private const val HEAT_ASPECT = 2.1f
private val TL_DAY = 64.dp
private val TL_SUM = 72.dp
private val BD_HEIGHT = 86.dp
private const val BD_SCALE_SECONDS = 3600L
