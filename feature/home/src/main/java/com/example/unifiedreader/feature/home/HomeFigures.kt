package com.example.unifiedreader.feature.home

import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * The figures for one period. With the desk's round-2 fields (periods, recentDays) each period has its own pages,
 * finished books and top books; from an older desk, pages are this week's on the PC and the top books this week's.
 */
internal data class PeriodFigures(
    val seconds: Long,
    val change: String?,
    val pages: Long,
    val pagesChange: String?,
    /** What the Pages tile says under its figure: the change when there is one, else pages a day, else the old line. */
    val pagesNote: String,
    val finished: Int,
    val finishedWords: String,
    val top: List<HomeTopBook>,
    /** The words for the top list's title: "this week", "last 30 days", "this year". */
    val topWords: String,
)

internal fun HomeDashboard.figures(period: HomePeriod): PeriodFigures {
    val today = parseDay(today) ?: LocalDate.now()
    val byDay = year.days.associate { it.date to it.seconds }
    fun window(from: Long, to: Long): Long = (from..to).sumOf { back -> byDay[today.minusDays(back).toString()] ?: 0L }
    val recent = recentDays.associateBy(HomeRecentDay::date)
    fun recentPages(from: Long, to: Long): Long? {
        val days = (from..to).map { back -> recent[today.minusDays(back).toString()] }
        return if (days.all { it == null }) null else days.sumOf { it?.pages ?: 0L }
    }
    fun perDay(pages: Long, days: Long): String = "${formatCount(pages.toDouble() / days.coerceAtLeast(1L))} a day"
    return when (period) {
        HomePeriod.Week -> {
            // This week from Monday, against the same days of last week (both inside the 30 days the desk sends).
            val elapsed = (today.dayOfWeek.value - 1).toLong()
            val before = recentPages(DAYS.toLong(), DAYS + elapsed)
            val pagesChange = before?.let { changeAgainst(week.pages, it) }
            PeriodFigures(
                seconds = week.seconds,
                change = changeAgainst(week.seconds, week.lastWeekSeconds),
                pages = week.pages,
                pagesChange = pagesChange,
                pagesNote = pagesChange ?: if (recentDays.isNotEmpty()) perDay(week.pages, elapsed + 1) else "this week · PC",
                finished = finished.week,
                finishedWords = "this week",
                top = topWeek,
                topWords = HomePeriod.Week.words,
            )
        }
        HomePeriod.Month -> {
            val stats = periods?.month
            val pages = stats?.pages ?: recentPages(0, MONTH_DAYS - 1)
            val seconds = stats?.seconds ?: recentDays.takeIf { it.isNotEmpty() }?.sumOf(HomeRecentDay::seconds) ?: window(0, MONTH_DAYS - 1)
            // The 30 days before, only while they fall inside this year (the desk sends this year's days).
            val before = if (today.minusDays(2L * MONTH_DAYS - 1).year == today.year) window(MONTH_DAYS, 2L * MONTH_DAYS - 1) else 0L
            PeriodFigures(
                seconds = seconds,
                change = if (stats != null) stats.change else changeAgainst(seconds, before),
                pages = pages ?: week.pages,
                pagesChange = null,
                pagesNote = if (pages != null) perDay(pages, MONTH_DAYS) else "this week · PC",
                finished = stats?.finished ?: finished.month,
                finishedWords = if (stats != null) HomePeriod.Month.words else "this month",
                top = stats?.topBooks ?: topWeek,
                topWords = if (stats != null) HomePeriod.Month.words else HomePeriod.Week.words,
            )
        }
        HomePeriod.Year -> {
            val stats = periods?.year
            PeriodFigures(
                seconds = stats?.seconds ?: year.days.sumOf(HomeYearDay::seconds),
                change = stats?.change,
                pages = stats?.pages ?: week.pages,
                pagesChange = null,
                pagesNote = if (stats != null) perDay(stats.pages, today.dayOfYear.toLong()) else "this week · PC",
                finished = stats?.finished ?: finished.year,
                finishedWords = HomePeriod.Year.words,
                top = stats?.topBooks ?: topWeek,
                topWords = if (stats != null) HomePeriod.Year.words else HomePeriod.Week.words,
            )
        }
    }
}

/** A column of the dot chart: PC and phone time (or both together, [pc] only), and its label. */
internal data class DotColumn(val label: String, val pcSeconds: Long, val phoneSeconds: Long, val future: Boolean, val full: String)

/** The dot chart's columns and what one square is worth, for the period. */
internal data class DotChart(val columns: List<DotColumn>, val unitSeconds: Long, val split: Boolean) {
    val unitLabel: String get() = if (unitSeconds >= HOUR) "1 square = ${unitSeconds / HOUR} h" else "1 square = ${unitSeconds / MINUTE} min"
}

internal fun HomeDashboard.dotChart(period: HomePeriod): DotChart {
    val today = parseDay(today) ?: LocalDate.now()
    val columns = when (period) {
        HomePeriod.Week -> week.days.map { day ->
            val date = parseDay(day.date)
            DotColumn(dayShort(day.date), day.pcSeconds, day.deviceSeconds, date != null && date > today, dayLabel(day.date))
        }
        HomePeriod.Month -> {
            val byDay = year.days.associate { it.date to it.seconds }
            val recent = recentDays.associateBy(HomeRecentDay::date)
            (MONTH_DAYS - 1 downTo 0).map { back ->
                val date = today.minusDays(back)
                val split = recent[date.toString()]
                if (split != null) {
                    DotColumn(date.dayOfMonth.toString(), split.pcSeconds, split.deviceSeconds, false, dayLabel(date.toString()))
                } else {
                    DotColumn(date.dayOfMonth.toString(), byDay[date.toString()] ?: 0L, 0L, false, dayLabel(date.toString()))
                }
            }
        }
        HomePeriod.Year -> months.mapIndexed { i, seconds ->
            val month = java.time.Month.of(i + 1)
            DotColumn(month.getDisplayName(TextStyle.NARROW, Locale.US), seconds, 0L, i + 1 > today.monthValue, month.getDisplayName(TextStyle.FULL, Locale.US))
        }
    }
    val most = columns.maxOfOrNull { it.pcSeconds + it.phoneSeconds } ?: 0L
    val unit = UNITS.firstOrNull { it * SQUARES >= most } ?: (most / SQUARES + 1)
    return DotChart(columns, unit, split = period == HomePeriod.Week || period == HomePeriod.Month && recentDays.isNotEmpty())
}

/**
 * The board's "When you read" grid: [days] columns (oldest first, today last) by eleven two-hour rows from 6 am
 * (the last one 2 am to 6 am), each cell the minutes read in it. From [HomeDashboard.twoWeekHours]; null without it.
 */
internal data class HeatGrid(val days: List<String>, val cells: List<List<Long>>) {
    /** Seconds in row [row] (a two-hour slot), column [day]. */
    fun at(row: Int, day: Int): Long = cells[day][row]
    val rowSums: List<Long> get() = HEAT_ROWS.indices.map { r -> cells.sumOf { it[r] } }
    val daySums: List<Long> get() = cells.map { it.sum() }
    val total: Long get() = cells.sumOf { it.sum() }
}

/** The rows' first hours: 6 am, 8 am ... 10 pm, 12 am, and 2 am (whose row runs to 6 am). */
internal val HEAT_ROWS = listOf(6, 8, 10, 12, 14, 16, 18, 20, 22, 0, 2)

internal fun HomeDashboard.heatGrid(days: Int): HeatGrid? {
    if (twoWeekHours.isEmpty()) return null
    val byDate = twoWeekHours.associateBy(HomeHourDay::date)
    // As on the board, the grid ends on this week's Sunday; the days still to come show as "not yet".
    val end = parseDay(today)?.let { it.plusDays((DAYS_A_WEEK - it.dayOfWeek.value).toLong()) }
        ?: parseDay(twoWeekHours.last().date)
        ?: return null
    val shown = (days - 1 downTo 0).map { end.minusDays(it.toLong()).toString() }
    val cells = shown.map { date ->
        val hours = byDate[date]?.hours.orEmpty()
        HEAT_ROWS.mapIndexed { r, h ->
            val span = if (r == HEAT_ROWS.lastIndex) 4 else 2
            (0 until span).sumOf { hours.getOrNull((h + it) % HOURS) ?: 0L }
        }
    }
    return HeatGrid(shown, cells)
}

private const val DAYS_A_WEEK = 7

/** The board's sittings timeline: the last [count] days, oldest first, today last; from weekSittings, else today. */
internal fun HomeDashboard.timelineDays(count: Int): List<HomeSittingDay> =
    if (weekSittings.isNotEmpty()) {
        weekSittings.takeLast(count)
    } else {
        listOf(HomeSittingDay(today, todayDetail.sittings))
    }

/** "Your days with it": the continued book's 14 days, read off for its three figures. */
internal data class BookDaysFigures(
    val daysRead: Int,
    val days: Int,
    val averageSittingSeconds: Long?,
    /** "+9%" since [sinceWords], or null when nothing says how far it moved. */
    val gain: String?,
    val sinceWords: String,
    val endPercent: Int?,
)

internal fun HomeDashboard.bookDaysFigures(): BookDaysFigures? {
    val book = continueBook ?: return null
    if (bookDays.isEmpty()) return null
    val read = bookDays.filter { it.pcSeconds + it.deviceSeconds > 0 }
    val sittings = read.sumOf { it.sittings }
    val total = read.sumOf { it.pcSeconds + it.deviceSeconds }
    val end = bookDays.lastOrNull { it.fractionAtEnd != null }?.fractionAtEnd ?: book.fraction
    val start = book.startFraction
    val firstRead = read.firstOrNull()?.date
    val (gain, since) = when {
        // Started inside the 14 days: since the first day it was read.
        start != null && start <= 0.0 && firstRead != null -> percentGain(end, 0.0) to "since you started, ${dayLabel(firstRead)}"
        start != null -> percentGain(end, start) to "since ${dayLabel(bookDays.first().date)}"
        else -> {
            // An older desk: from the first day of the 14 with a place to the last.
            val first = bookDays.firstOrNull { it.fractionAtEnd != null }
            if (first?.fractionAtEnd != null && first !== bookDays.last { it.fractionAtEnd != null }) {
                percentGain(end, first.fractionAtEnd) to "since ${dayLabel(first.date)}"
            } else {
                null to ""
            }
        }
    }
    return BookDaysFigures(
        daysRead = read.size,
        days = bookDays.size,
        averageSittingSeconds = if (sittings > 0) total / sittings else null,
        gain = gain,
        sinceWords = since,
        endPercent = percentOf(end),
    )
}

private fun percentGain(end: Double, start: Double): String {
    val points = Math.round((end - start).coerceAtLeast(0.0) * 100)
    return "+$points%"
}

/** The when-you-read strips: this year's time by two-hour slot from 6 am, and by weekday from Monday. */
internal data class WhenYouRead(val slots: List<Long>, val slotLabels: List<String>, val weekdays: List<Long>) {
    val total: Long get() = slots.sum()
    val busiestSlot: Int get() = slots.indices.maxByOrNull { slots[it] } ?: 0
    val busiestDay: Int get() = weekdays.indices.maxByOrNull { weekdays[it] } ?: 0
}

internal fun HomeDashboard.whenYouRead(): WhenYouRead {
    val hour = { h: Int -> hours.getOrNull(h % HOURS) ?: 0L }
    val slots = (0 until SLOTS).map { i -> hour(FIRST_HOUR + 2 * i) + hour(FIRST_HOUR + 2 * i + 1) }
    val labels = (0 until SLOTS).map { i -> clockHour(FIRST_HOUR + 2 * i) }
    return WhenYouRead(slots, labels, List(DAYS) { weekdays.getOrNull(it) ?: 0L })
}

/** The streak tile's seven segments: which of the last seven days, today last, had any reading. */
internal fun HomeDashboard.lastSevenDays(): List<Boolean> {
    val today = parseDay(today) ?: LocalDate.now()
    val byDay = year.days.associate { it.date to it.seconds } + week.days.associate { it.date to it.seconds }
    return (DAYS - 1 downTo 0).map { back -> (byDay[today.minusDays(back.toLong()).toString()] ?: 0L) > 0L }
}

/** "6 am", "12 pm", "12 am". */
internal fun clockHour(hour: Int): String {
    val h = hour % HOURS
    val twelve = if (h % 12 == 0) 12 else h % 12
    return "$twelve ${if (h < 12) "am" else "pm"}"
}

internal val WeekdayNames = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

private const val MONTH_DAYS = 30L
private const val MINUTE = 60L
private const val HOUR = 3600L
private const val SQUARES = 12
private const val HOURS = 24
private const val SLOTS = 12
private const val FIRST_HOUR = 6
private const val DAYS = 7
private val UNITS = listOf(600L, 900L, 1800L, 3600L, 7200L, 3 * 3600L, 6 * 3600L, 12 * 3600L)
