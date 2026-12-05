package com.example.unifiedreader.feature.home

import com.example.unifiedreader.core.model.FormatType
import com.example.unifiedreader.core.model.ReadableItemKind
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.journal.JournalMediaType
import com.example.unifiedreader.journal.JournalReadingSession
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalHomeDashboardTest {
    private val zone = ZoneOffset.UTC

    // Saturday 5 December 2026, 18:00.
    private val now = at("2026-12-05T18:00")

    @Test
    fun `the phone's journal becomes Home's figures`() {
        val sessions = listOf(
            session("a1", "moby", "Moby-Dick", "2026-12-05T10:00", minutes = 30, from = 20.0, to = 25.0, fromPage = 10, toPage = 30),
            session("a2", "moby", "Moby-Dick", "2026-12-05T15:00", minutes = 20, from = 25.0, to = 30.0, fromPage = 30, toPage = 40),
            session("a3", "moby", "Moby-Dick", "2026-12-04T21:00", minutes = 20, from = 15.0, to = 20.0, fromPage = 0, toPage = 10),
            session("b1", "middle", "Middlemarch", "2026-11-30T08:00", minutes = 40, from = 80.0, to = 90.0),
            session("c1", "emma", "Emma", "2026-11-25T08:00", minutes = 60, from = 90.0, to = 100.0),
            session("c0", "emma", "Emma", "2026-11-23T08:00", minutes = 30, from = 70.0, to = 90.0),
            // Opened and closed at once: not reading.
            session("z1", "moby", "Moby-Dick", "2026-12-05T17:00", minutes = 0, from = 30.0, to = 30.0),
        )
        val home = LocalHomeDashboard.from(sessions, goalMinutes = 30, nowEpochMillis = now, zone = zone, authorOf = { if (it == "moby") "Herman Melville" else "" })

        assertEquals("2026-12-05", home.today)
        assertEquals(HomeGoal(minutes = 30, todaySeconds = 50 * 60L), home.goal)
        assertEquals(HomeStreak(days = 2, best = 2), home.streak)
        // This week: Monday 30 Nov to today.
        assertEquals((50 + 20 + 40) * 60L, home.week.seconds)
        assertEquals(home.week.seconds, home.week.deviceSeconds)
        assertEquals(0L, home.week.pcSeconds)
        assertEquals(4, home.week.sittings)
        assertEquals(20L + 10L + 10L, home.week.pages)
        // Last week up to the same weekday: Monday 23 and Wednesday 25 Nov.
        assertEquals((30 + 60) * 60L, home.week.lastWeekSeconds)
        assertEquals(7, home.week.days.size)
        assertEquals("2026-11-30", home.week.days.first().date)
        assertEquals(0L, home.week.days.last().seconds)

        assertEquals(2, home.todayDetail.sittings.size)
        assertTrue(home.todayDetail.sittings.none(HomeSitting::onPc))
        assertEquals(at("2026-12-05T10:00"), home.todayDetail.firstAtEpochMillis)

        val going = home.continueBook!!
        assertEquals("moby", going.bookId)
        assertEquals("Herman Melville", going.author)
        assertEquals("epub", going.format)
        assertEquals(0.30, going.fraction, 1e-9)
        assertEquals(LocalHomeDashboard.THIS_PHONE, going.lastDevice)
        assertEquals(14, home.bookDays.size)
        assertEquals(50 * 60L, home.bookDays.last().deviceSeconds)
        assertEquals(20 * 60L, home.bookDays[12].deviceSeconds)

        assertEquals(listOf("middle"), home.almostDone.map(HomeBook::bookId))
        assertEquals(listOf("moby", "middle"), home.reading.map(HomeBook::bookId))
        assertEquals(listOf("moby", "middle", "emma"), home.recent.map(HomeBook::bookId))
        assertEquals(HomeTopBook("moby", "Moby-Dick", 70 * 60L), home.topWeek.first())
        assertEquals(HomeFinished(year = 1, month = 0, week = 0), home.finished)
        assertEquals(24, home.hours.size)
        assertEquals((40 + 60 + 30) * 60L, home.hours[8])
        assertEquals(12, home.months.size)
        assertEquals(7, home.weekdays.size)
    }

    @Test
    fun `nothing read yet leaves nothing to continue`() {
        val home = LocalHomeDashboard.from(emptyList(), goalMinutes = 15, nowEpochMillis = now, zone = zone)
        assertNull(home.continueBook)
        assertTrue(home.bookDays.isEmpty())
        assertEquals(HomeStreak(), home.streak)
        assertEquals(0L, home.week.seconds)
        assertEquals(15, home.goal.minutes)
    }

    @Test
    fun `a streak holds through today until today is read`() {
        val days = setOf(LocalDate.parse("2026-12-02"), LocalDate.parse("2026-12-03"), LocalDate.parse("2026-12-04"))
        assertEquals(HomeStreak(days = 3, best = 3), LocalHomeDashboard.streak(days, LocalDate.parse("2026-12-05")))
        assertEquals(HomeStreak(days = 0, best = 3), LocalHomeDashboard.streak(days, LocalDate.parse("2026-12-06")))
    }

    private fun at(text: String): Long = LocalDateTime.parse(text).toInstant(zone).toEpochMilli()

    private fun session(
        id: String,
        itemId: String,
        title: String,
        start: String,
        minutes: Int,
        from: Double,
        to: Double,
        fromPage: Int? = null,
        toPage: Int? = null,
    ): JournalReadingSession {
        val started = at(start)
        val duration = minutes * 60_000L
        return JournalReadingSession(
            id = id,
            itemId = itemId,
            sourceType = SourceType.LOCAL,
            libraryId = "local",
            itemTitle = title,
            coverUrl = null,
            itemKind = ReadableItemKind.BOOK,
            format = FormatType.EPUB,
            mediaType = JournalMediaType.BOOK,
            startedAtEpochMillis = started,
            endedAtEpochMillis = started + duration,
            durationMillis = duration,
            fromPercent = from,
            toPercent = to,
            fromPage = fromPage,
            toPage = toPage,
            pageCount = 600,
        )
    }
}
