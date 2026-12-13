package com.example.unifiedreader.feature.home

import com.example.unifiedreader.journal.JournalReadingSession
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * What the phone's catalog says of a book, by item id, for Home's own figures: its author, where it stands now (0 to 1,
 * null when the catalog has no place for it) and whether it's still on this phone.
 */
class HomePhoneCatalog(
    val authorOf: (String) -> String = { "" },
    val progressOf: (String) -> Double? = { null },
    val has: (String) -> Boolean = { true },
)

/**
 * Home's figures from the phone's own journal, for a phone not paired with Katana Desk: the same shape as the desk's
 * dashboard, every sitting a device sitting (this phone), pages from the places the sessions moved through.
 * [catalog] names a book's author and its place from the phone's catalog; [goalMinutes] is the phone's reading goal.
 * Only a book still on the phone is offered to go on with.
 */
object LocalHomeDashboard {
    fun from(
        sessions: List<JournalReadingSession>,
        goalMinutes: Int,
        nowEpochMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        catalog: HomePhoneCatalog = HomePhoneCatalog(),
        library: HomeLibrary = HomeLibrary(),
        kept: HomeKept = HomeKept(),
    ): HomeDashboard {
        val today = Instant.ofEpochMilli(nowEpochMillis).atZone(zone).toLocalDate()
        fun dayOf(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        val read = sessions.filter { it.durationMillis > 0L }.sortedBy(JournalReadingSession::startedAtEpochMillis)
        val secondsByDay = read.groupBy { dayOf(it.startedAtEpochMillis) }.mapValues { (_, list) -> list.sumOf { it.durationMillis } / MILLIS }
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weekDays = (0L until DAYS_IN_WEEK).map { monday.plusDays(it) }
        val thisWeek = read.filter { dayOf(it.startedAtEpochMillis) in monday..today }
        val lastMonday = monday.minusWeeks(1)
        val lastWeekSeconds = (0..today.dayOfWeek.value - 1).sumOf { secondsByDay[lastMonday.plusDays(it.toLong())] ?: 0L }
        val weekSeconds = thisWeek.sumOf { it.durationMillis } / MILLIS
        val todays = read.filter { dayOf(it.startedAtEpochMillis) == today }
        val thisYear = read.filter { dayOf(it.startedAtEpochMillis).year == today.year }

        // Each book's latest session: where it is now.
        val latest = read.groupBy(JournalReadingSession::itemId).mapValues { (_, list) -> list.maxBy(JournalReadingSession::endedAtEpochMillis) }
        // Where a book stands now: the catalog's place, the one Library shows, else the journal's last. A sitting closed
        // before the book reported its place saves 0, which mustn't hide a book half read.
        fun nowOf(session: JournalReadingSession): Double =
            catalog.progressOf(session.itemId)?.takeIf { it > 0.0 }?.coerceIn(0.0, 1.0) ?: fractionOf(session)
        fun book(session: JournalReadingSession) = HomeBook(
            bookId = session.itemId,
            title = session.itemTitle,
            author = catalog.authorOf(session.itemId),
            format = session.format.name.lowercase(),
            fraction = nowOf(session),
            openedAtEpochMillis = session.endedAtEpochMillis,
            lastDevice = THIS_PHONE,
            secondsLeft = null,
        )
        val byRecent = latest.values.sortedByDescending(JournalReadingSession::endedAtEpochMillis)
        val going = byRecent.filter { catalog.has(it.itemId) && nowOf(it) in STARTED..UNDER_FINISHED }
        val reading = going.map(::book)
        val continueSession = going.firstOrNull()
        val finishedAt = read.filter { (it.toPercent ?: 0.0) / PERCENT >= FINISHED }
            .groupBy(JournalReadingSession::itemId).mapValues { (_, list) -> dayOf(list.minOf(JournalReadingSession::endedAtEpochMillis)) }

        return HomeDashboard(
            atEpochMillis = nowEpochMillis,
            today = today.toString(),
            goal = HomeGoal(minutes = goalMinutes, todaySeconds = todays.sumOf { it.durationMillis } / MILLIS),
            streak = streak(secondsByDay.filterValues { it > 0L }.keys, today),
            week = HomeWeek(
                seconds = weekSeconds,
                pcSeconds = 0L,
                deviceSeconds = weekSeconds,
                lastWeekSeconds = lastWeekSeconds,
                pages = thisWeek.sumOf(::pagesOf),
                sittings = thisWeek.size,
                avgSittingSeconds = if (thisWeek.isEmpty()) 0L else weekSeconds / thisWeek.size,
                days = weekDays.map { day -> HomeDay(day.toString(), 0L, if (day > today) 0L else secondsByDay[day] ?: 0L) },
            ),
            todayDetail = HomeToday(
                seconds = todays.sumOf { it.durationMillis } / MILLIS,
                pages = todays.sumOf(::pagesOf),
                firstAtEpochMillis = todays.firstOrNull()?.startedAtEpochMillis,
                sittings = todays.map { HomeSitting(it.startedAtEpochMillis, it.endedAtEpochMillis, onPc = false, bookId = it.itemId) },
            ),
            year = HomeYear(
                year = today.year,
                days = secondsByDay.filterKeys { it.year == today.year }.toSortedMap().map { (day, seconds) -> HomeYearDay(day.toString(), seconds) },
            ),
            months = (1..MONTHS).map { month -> thisYear.filter { dayOf(it.startedAtEpochMillis).monthValue == month }.sumOf { it.durationMillis } / MILLIS },
            hours = (0 until HOURS).map { hour ->
                thisYear.filter { Instant.ofEpochMilli(it.startedAtEpochMillis).atZone(zone).hour == hour }.sumOf { it.durationMillis } / MILLIS
            },
            weekdays = DayOfWeek.entries.map { weekday ->
                thisYear.filter { dayOf(it.startedAtEpochMillis).dayOfWeek == weekday }.sumOf { it.durationMillis } / MILLIS
            },
            continueBook = continueSession?.let { session ->
                HomeContinue(
                    bookId = session.itemId,
                    title = session.itemTitle,
                    author = catalog.authorOf(session.itemId),
                    format = session.format.name.lowercase(),
                    fraction = nowOf(session),
                    page = session.toPage,
                    pages = session.pageCount,
                    lastDevice = THIS_PHONE,
                    lastAtEpochMillis = session.endedAtEpochMillis,
                )
            },
            bookDays = continueSession?.let { current ->
                // Only sittings that saved a place say where the book stood at a day's end.
                val mine = read.filter { it.itemId == current.itemId }
                val placed = mine.filter { fractionOf(it) > 0.0 }
                (BOOK_DAYS - 1 downTo 0).map { back ->
                    val day = today.minusDays(back.toLong())
                    val that = mine.filter { dayOf(it.startedAtEpochMillis) == day }
                    HomeBookDay(
                        date = day.toString(),
                        pcSeconds = 0L,
                        deviceSeconds = that.sumOf { it.durationMillis } / MILLIS,
                        sittings = that.size,
                        fractionAtEnd = placed.filter { dayOf(it.endedAtEpochMillis) <= day }
                            .maxByOrNull(JournalReadingSession::endedAtEpochMillis)?.let(::fractionOf),
                    )
                }
            }.orEmpty(),
            reading = reading,
            recent = byRecent.take(RECENT).map(::book),
            almostDone = going.filter { nowOf(it) >= ALMOST }.sortedByDescending(::nowOf).take(ALMOST_COUNT).map(::book),
            upNext = emptyList(),
            topWeek = thisWeek.groupBy(JournalReadingSession::itemId)
                .map { (id, list) -> HomeTopBook(id, list.last().itemTitle, list.sumOf { it.durationMillis } / MILLIS) }
                .sortedByDescending(HomeTopBook::seconds).take(TOP),
            finished = HomeFinished(
                year = finishedAt.values.count { it.year == today.year },
                month = finishedAt.values.count { it.year == today.year && it.month == today.month },
                week = finishedAt.values.count { it in monday..today },
            ),
            library = library,
            kept = kept,
        )
    }

    /** Days read in a row up to today, or up to yesterday while today isn't read yet; and the longest run ever. */
    fun streak(days: Set<LocalDate>, today: LocalDate): HomeStreak {
        var end = if (today in days) today else today.minusDays(1)
        var run = 0
        while (end in days) {
            run++
            end = end.minusDays(1)
        }
        var best = 0
        var current = 0
        var previous: LocalDate? = null
        days.sorted().forEach { day ->
            current = if (previous?.plusDays(1) == day) current + 1 else 1
            best = maxOf(best, current)
            previous = day
        }
        return HomeStreak(days = run, best = best)
    }

    private fun fractionOf(session: JournalReadingSession): Double = ((session.toPercent ?: 0.0) / PERCENT).coerceIn(0.0, 1.0)

    private fun pagesOf(session: JournalReadingSession): Long {
        val from = session.fromPage ?: return 0L
        val to = session.toPage ?: return 0L
        return (to - from).coerceAtLeast(0).toLong()
    }

    /** What a phone-only book's lastDevice says: not the PC. */
    const val THIS_PHONE = "this device"

    private const val MILLIS = 1000L
    private const val PERCENT = 100.0
    private const val DAYS_IN_WEEK = 7L
    private const val MONTHS = 12
    private const val HOURS = 24
    private const val BOOK_DAYS = 14
    private const val RECENT = 8
    private const val ALMOST_COUNT = 6
    private const val TOP = 5
    private const val STARTED = 0.004
    private const val UNDER_FINISHED = 0.9949
    private const val ALMOST = 0.8
    private const val FINISHED = 0.995
}
