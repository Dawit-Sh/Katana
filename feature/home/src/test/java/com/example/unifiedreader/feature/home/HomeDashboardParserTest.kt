package com.example.unifiedreader.feature.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeDashboardParserTest {
    @Test
    fun `reads the desk's dashboard as api md shows it`() {
        val dashboard = HomeDashboardParser.parse(SAMPLE)

        assertEquals(1764930000000L, dashboard.atEpochMillis)
        assertEquals("2026-12-05", dashboard.today)
        assertEquals(HomeGoal(minutes = 30, todaySeconds = 1500), dashboard.goal)
        assertEquals(HomeStreak(days = 4, best = 11), dashboard.streak)
        assertEquals(24120L, dashboard.week.seconds)
        assertEquals(20400L, dashboard.week.lastWeekSeconds)
        assertEquals(7, dashboard.week.days.size)
        assertEquals(HomeDay("2026-11-30", 1800, 1200), dashboard.week.days[0])
        assertEquals(1764913740000L, dashboard.todayDetail.firstAtEpochMillis)
        assertEquals(listOf(true, false), dashboard.todayDetail.sittings.map(HomeSitting::onPc))
        // A device's sitting on a book this PC doesn't have: no id, still a sitting.
        assertEquals("", dashboard.todayDetail.sittings[1].bookId)
        assertEquals(HomeYear(2026, listOf(HomeYearDay("2026-01-03", 900), HomeYearDay("2026-12-05", 1500))), dashboard.year)
        assertEquals(12, dashboard.months.size)
        assertEquals(24, dashboard.hours.size)
        assertEquals(7, dashboard.weekdays.size)

        val book = requireNotNull(dashboard.continueBook)
        assertEquals("25777", book.bookId)
        assertEquals("Clover v01", book.title)
        assertEquals("", book.author)
        assertEquals("cbz", book.format)
        assertEquals("68.7 MB", book.size)
        assertEquals(0.0901, book.fraction, 1e-9)
        assertEquals(20, book.page)
        assertNull(book.pages)
        assertEquals("samsung SM-A155F", book.lastDevice)
        assertEquals(4200L, book.secondsLeft)

        assertEquals(2, dashboard.bookDays.size)
        assertNull(dashboard.bookDays[0].fractionAtEnd)
        assertEquals(0.0812, dashboard.bookDays[1].fractionAtEnd!!, 1e-9)
        assertEquals(listOf("25777", "31"), dashboard.reading.map(HomeBook::bookId))
        assertEquals("pc", dashboard.reading[1].lastDevice)
        assertNull(dashboard.reading[1].secondsLeft)
        assertEquals(listOf(HomeTopBook("25777", "Clover v01", 3600)), dashboard.topWeek)
        assertEquals(HomeFinished(year = 3, month = 1, week = 0), dashboard.finished)
        assertEquals(25428L, dashboard.library.books)
        assertEquals(listOf("CBZ", "CBR", "EPUB"), dashboard.library.formats.map(HomeFormatShare::name))
        assertEquals(HomeKept(highlights = 4, words = 12, notes = 2), dashboard.kept)
    }

    @Test
    fun `no book to continue means no book days`() {
        val dashboard = HomeDashboardParser.parse("""{"at": 5, "continue": null, "bookDays": []}""")
        assertNull(dashboard.continueBook)
        assertTrue(dashboard.bookDays.isEmpty())
    }

    @Test
    fun `missing, null and odd fields take their empty values`() {
        val dashboard = HomeDashboardParser.parse(
            """{"goal": null, "streak": {"days": "x"}, "week": {"seconds": 12.6, "days": [["2026-12-01"], 5, null]},
               "reading": [{"title": "no id"}, {"bookId": null}, {"bookId": 7, "fraction": 45}], "months": [1, null, "2"],
               "library": {"formats": [["PDF", 1, 10], ["CBZ", 2, 99], [null, 3, 4]]}, "future": {"anything": true}}""",
        )
        assertEquals(HomeGoal(), dashboard.goal)
        assertEquals(0, dashboard.streak.days)
        assertEquals(13L, dashboard.week.seconds)
        assertEquals(listOf(HomeDay("2026-12-01", 0, 0)), dashboard.week.days)
        assertEquals(listOf("7"), dashboard.reading.map(HomeBook::bookId))
        // A desk that sends a percent instead of a fraction.
        assertEquals(0.45, dashboard.reading[0].fraction, 1e-9)
        assertEquals(listOf(1L, 0L, 2L), dashboard.months)
        assertEquals(listOf("CBZ", "PDF"), dashboard.library.formats.map(HomeFormatShare::name))
        assertNull(dashboard.continueBook)
    }

    @Test
    fun `an older desk without the round-2 fields leaves them empty`() {
        val dashboard = HomeDashboardParser.parse(SAMPLE)
        assertTrue(dashboard.twoWeekHours.isEmpty())
        assertTrue(dashboard.weekSittings.isEmpty())
        assertTrue(dashboard.recentDays.isEmpty())
        assertNull(dashboard.periods)
        assertEquals("", dashboard.libraryPath)
        assertTrue(dashboard.recentlyAdded.isEmpty())
        assertNull(dashboard.continueBook?.startFraction)
        // And Home falls back to what it drew before: this week's pages on the PC, this week's top books.
        val month = dashboard.figures(HomePeriod.Month)
        assertEquals(802L, month.pages)
        assertEquals("this week · PC", month.pagesNote)
        assertEquals(dashboard.topWeek, month.top)
        assertEquals("this week", month.topWords)
        assertNull(dashboard.heatGrid(7))
        assertEquals(listOf(HomeSittingDay("2026-12-05", dashboard.todayDetail.sittings)), dashboard.timelineDays(3))
    }

    @Test
    fun `reads the round-2 fields as the plan names them`() {
        val dashboard = HomeDashboardParser.parse(ROUND_TWO)

        assertEquals(14, dashboard.twoWeekHours.size)
        assertEquals("2026-11-22", dashboard.twoWeekHours.first().date)
        assertEquals("2026-12-05", dashboard.twoWeekHours.last().date)
        assertEquals(24, dashboard.twoWeekHours.last().hours.size)
        assertEquals(1500L, dashboard.twoWeekHours.last().hours[20])
        // A short hours row is filled out to 24; a null hour is 0.
        assertEquals(List(24) { if (it == 7) 900L else 0L }, dashboard.twoWeekHours[0].hours)

        assertEquals(7, dashboard.weekSittings.size)
        val today = dashboard.weekSittings.last()
        assertEquals("2026-12-05", today.date)
        assertEquals(listOf(true, false), today.sittings.map(HomeSitting::onPc))
        assertEquals(listOf("25777", ""), today.sittings.map(HomeSitting::bookId))
        assertEquals(900L + 600L, today.seconds)
        assertTrue(dashboard.weekSittings[1].sittings.isEmpty())

        assertEquals(30, dashboard.recentDays.size)
        assertEquals(HomeRecentDay("2026-12-05", 900, 600, 40, 2), dashboard.recentDays.last())

        val month = requireNotNull(dashboard.periods?.month)
        assertEquals(HomePeriodStats(seconds = 63000, pages = 5630, finished = 7, change = "+11%", topBooks = listOf(HomeTopBook("25777", "Clover v01", 22800))), month)
        val year = requireNotNull(dashboard.periods?.year)
        assertEquals(244512L, year.seconds)
        assertNull(year.change)
        assertEquals(listOf("25777", "31"), year.topBooks.map(HomeTopBook::bookId))

        assertEquals("D:\\Books", dashboard.libraryPath)
        assertEquals(0.02, dashboard.continueBook?.startFraction!!, 1e-9)

        assertEquals(listOf("21653", "25863"), dashboard.recentlyAdded.map(HomeBook::bookId))
        assertEquals(1764000000000L, dashboard.recentlyAdded[0].addedAtEpochMillis)
        assertEquals("46.5 MB", dashboard.recentlyAdded[1].size)
        assertEquals("", dashboard.recentlyAdded[0].size)
    }

    @Test
    fun `round-2 fields that are odd take their empty values`() {
        val dashboard = HomeDashboardParser.parse(
            """{"twoWeekHours": [["2026-12-05", null], [null, [1]], "x"], "weekSittings": [["2026-12-05", [[1, null], [5, 2, "pc", 9]]]],
               "recentDays": [["2026-12-05"]], "periods": {"month": {"change": -4.6}, "year": 7}, "libraryPath": ["D:\\Books", "", "E:\\Comics"],
               "recentlyAdded": [{"bookId": 3, "addedAt": "soon"}], "continue": {"bookId": 1, "startFraction": null}}""",
        )
        assertEquals(listOf(HomeHourDay("2026-12-05", List(24) { 0L })), dashboard.twoWeekHours)
        // A sitting without an end is dropped; one that ends before it starts ends where it starts.
        assertEquals(listOf(HomeSitting(5, 5, onPc = true, bookId = "9")), dashboard.weekSittings.single().sittings)
        assertEquals(listOf(HomeRecentDay("2026-12-05", 0, 0, 0, 0)), dashboard.recentDays)
        assertEquals("-5%", dashboard.periods?.month?.change)
        assertNull(dashboard.periods?.year)
        assertEquals("D:\\Books + E:\\Comics", dashboard.libraryPath)
        assertNull(dashboard.recentlyAdded.single().addedAtEpochMillis)
        assertNull(dashboard.continueBook?.startFraction)
        // A desk that writes the change in words keeps its words.
        assertEquals("+3% vs 2025", HomeDashboardParser.parse("""{"periods": {"year": {"change": "+3% vs 2025"}}}""").periods?.year?.change)
    }

    @Test
    fun `each period draws its own figures from the round-2 fields`() {
        val dashboard = HomeDashboardParser.parse(ROUND_TWO)

        val week = dashboard.figures(HomePeriod.Week)
        assertEquals(802L, week.pages)
        // This week's 802 pages against last week's Monday to Saturday in recentDays (6 days, 30 pages each).
        assertEquals("+346%", week.pagesChange)
        assertEquals(dashboard.topWeek, week.top)

        val month = dashboard.figures(HomePeriod.Month)
        assertEquals(63000L, month.seconds)
        assertEquals("+11%", month.change)
        assertEquals(5630L, month.pages)
        assertEquals("188 a day", month.pagesNote)
        assertEquals(7, month.finished)
        assertEquals("last 30 days", month.topWords)
        assertEquals(listOf("25777"), month.top.map(HomeTopBook::bookId))

        val year = dashboard.figures(HomePeriod.Year)
        assertEquals(244512L, year.seconds)
        assertNull(year.change)
        assertEquals(24900L, year.pages)
        assertEquals("73 a day", year.pagesNote)
        assertEquals(41, year.finished)
        assertEquals("this year", year.topWords)

        // The 30-day dot chart splits PC and phone from recentDays.
        val dots = dashboard.dotChart(HomePeriod.Month)
        assertTrue(dots.split)
        assertEquals(30, dots.columns.size)
        assertEquals(900L to 600L, dots.columns.last().let { it.pcSeconds to it.phoneSeconds })
        assertEquals(listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su"), dashboard.dotChart(HomePeriod.Week).columns.map(DotColumn::label))
    }

    @Test
    fun `the heat grid is two-hour rows from 6 am, the last running to 6 am`() {
        val grid = requireNotNull(HomeDashboardParser.parse(ROUND_TWO).heatGrid(7))
        // This week, Monday to Sunday as on the board: Sunday (still to come) is in the grid, empty.
        assertEquals(7, grid.days.size)
        assertEquals("2026-11-30", grid.days.first())
        assertEquals("2026-12-06", grid.days.last())
        assertEquals(0L, grid.daySums.last())
        assertEquals(11, HEAT_ROWS.size)
        // Today (Saturday, column 5): 1500 s at 8 pm (row 7: 8-10 pm), 300 s at 3 am and 200 s at 5 am (row 10: 2-6 am).
        assertEquals(1500L, grid.at(7, 5))
        assertEquals(500L, grid.at(10, 5))
        assertEquals(0L, grid.at(0, 5))
        assertEquals("8 pm–10 pm", heatSlot(7))
        assertEquals("2 am–6 am", heatSlot(10))
        assertEquals(3, HomeDashboardParser.parse(ROUND_TWO).timelineDays(3).size)
    }

    @Test
    fun `your days with it says how far the book moved since the 14 days began`() {
        val dashboard = HomeDashboardParser.parse(ROUND_TWO)
        val figures = requireNotNull(dashboard.bookDaysFigures())
        assertEquals(3, figures.daysRead)
        assertEquals(14, figures.days)
        // 4 sittings on 3 days: 25 + 20 + 10 + 20 min.
        assertEquals(1125L, figures.averageSittingSeconds)
        assertEquals("+7%", figures.gain)
        assertEquals("since Sun 22 Nov", figures.sinceWords)
        assertEquals(9, figures.endPercent)

        // Started inside the 14 days (it stood at 0): since the first day it was read.
        val started = dashboard.copy(continueBook = dashboard.continueBook?.copy(startFraction = 0.0)).bookDaysFigures()
        assertEquals("+9%", started?.gain)
        assertEquals("since you started, Wed 25 Nov", started?.sinceWords)

        // An older desk (no startFraction): from the first day with a place.
        val older = dashboard.copy(continueBook = dashboard.continueBook?.copy(startFraction = null)).bookDaysFigures()
        assertEquals("+6%", older?.gain)
        assertEquals("since Wed 25 Nov", older?.sinceWords)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `an answer that isn't an object is refused`() {
        HomeDashboardParser.parse("[1, 2, 3]")
    }

    @Test
    fun `figures read the way the board writes them`() {
        assertEquals("25 m", formatMinutes(25.0))
        assertEquals("2 h 05 m", formatMinutes(125.0))
        assertEquals("3 h", formatMinutes(180.0))
        assertEquals("120 h", formatMinutes(7210.0))
        assertEquals("25,428", formatCount(25428L))
        assertEquals("+18%", changeAgainst(24120, 20400))
        assertEquals("-50%", changeAgainst(50, 100))
        assertNull(changeAgainst(50, 0))
        assertEquals("<1%", formatShare(0.004))
        assertEquals("72%", formatShare(0.721))
        assertEquals("p. 20 of 222", placeLine(0.09, 20, 222))
        assertEquals("9% in", placeLine(0.09, 20, null))
    }

    private companion object {
        val SAMPLE = """
            { "at": 1764930000000, "today": "2026-12-05",
              "goal": { "minutes": 30, "todaySeconds": 1500 },
              "streak": { "days": 4, "best": 11 },
              "week": { "seconds": 24120, "pcSeconds": 15420, "deviceSeconds": 8700, "lastWeekSeconds": 20400,
                        "pages": 802, "sittings": 14, "avgSittingSeconds": 1080,
                        "days": [["2026-11-30", 1800, 1200], ["2026-12-01", 0, 0], ["2026-12-02", 600, 0],
                                 ["2026-12-03", 0, 3000], ["2026-12-04", 1200, 1200], ["2026-12-05", 900, 600], ["2026-12-06", 0, 0]] },
              "todayDetail": { "seconds": 1500, "pages": 40, "firstAt": 1764913740000,
                               "sittings": [[1764913740000, 1764914640000, "pc", 25777], [1764920000000, 1764920600000, "device", null]] },
              "year": { "year": 2026, "days": [["2026-01-03", 900], ["2026-12-05", 1500]] },
              "months": [0,0,0,0,0,0,0,0,0,0,3600,1500],
              "hours": [0,0,0,0,0,0,0,900,0,0,0,0,0,0,0,0,0,0,0,0,0,600,0,0],
              "weekdays": [1800,0,600,3000,2400,1500,0],
              "continue": { "bookId": 25777, "title": "Clover v01", "author": null, "format": "cbz", "size": 72031232,
                            "fraction": 0.0901, "page": 20, "pages": null, "lastDevice": "samsung SM-A155F",
                            "lastAt": 1764920600000, "secsLeft": 4200 },
              "bookDays": [["2026-11-22", 0, 0, 0, null], ["2026-11-23", 1500, 0, 1, 0.0812]],
              "reading": [ { "bookId": 25777, "title": "Clover v01", "author": null, "format": "cbz", "fraction": 0.0901,
                             "openedAt": 1764920600000, "lastDevice": "samsung SM-A155F", "secsLeft": 4200 },
                           { "bookId": "31", "title": "The Prince", "author": "Niccolò Machiavelli", "format": "epub",
                             "fraction": 0.42, "openedAt": 1764800000000, "lastDevice": "pc", "secsLeft": null } ],
              "recent": [], "almostDone": [], "upNext": [],
              "topWeek": [ { "bookId": 25777, "title": "Clover v01", "seconds": 3600 } ],
              "finished": { "year": 3, "month": 1, "week": 0 },
              "library": { "books": 25428, "bytes": 66931470224, "authors": 8026, "gone": 1316,
                           "formats": [["CBZ", 206, 48232443698], ["CBR", 35, 11468353602], ["EPUB", 24873, 6350000000]] },
              "kept": { "highlights": 4, "words": 12, "notes": 2 } }
        """.trimIndent()

        private fun days(from: String, count: Int): List<String> = (0 until count).map { java.time.LocalDate.parse(from).plusDays(it.toLong()).toString() }

        // The sample with every round-2 field, as dashboard-build.md "Round 2" names them.
        val ROUND_TWO: String = (SAMPLE.removeSuffix("}").trimEnd() + ",\n" + run {
            val hours = days("2026-11-22", 14).mapIndexed { i, d ->
                when (i) {
                    0 -> "[\"$d\", [0,0,0,0,0,0,0,900]]"
                    13 -> "[\"$d\", [0,0,0,300,0,200,0,0,0,0,0,0,0,0,0,0,0,0,0,0,1500,0,0,0]]"
                    else -> "[\"$d\", [0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,600,0,0,null]]"
                }
            }
            val sittings = days("2026-11-29", 7).mapIndexed { i, d ->
                when (i) {
                    6 -> "[\"$d\", [[1764913740000, 1764914640000, \"pc\", 25777], [1764920000000, 1764920600000, \"device\", null]]]"
                    1 -> "[\"$d\", []]"
                    else -> "[\"$d\", [[1764400000000, 1764401800000, \"device\", \"31\"]]]"
                }
            }
            // 30 days to Sat 5 Dec: 30 pages a day before this week's Monday (30 Nov), 40 a day from it on.
            val recent = days("2026-11-06", 30).map { d ->
                if (d == "2026-12-05") "[\"$d\", 900, 600, 40, 2]" else "[\"$d\", 1200, 300, ${if (d >= "2026-11-30") 40 else 30}, 1]"
            }
            """
              "twoWeekHours": [${hours.joinToString(",")}],
              "weekSittings": [${sittings.joinToString(",")}],
              "recentDays": [${recent.joinToString(",")}],
              "periods": { "month": { "seconds": 63000, "pages": 5630, "finished": 7, "change": 11.2,
                                      "topBooks": [ { "bookId": 25777, "title": "Clover v01", "seconds": 22800 } ] },
                           "year": { "seconds": 244512, "pages": 24900, "finished": 41, "change": null,
                                     "topBooks": [ { "bookId": 25777, "title": "Clover v01", "seconds": 50400 },
                                                   { "bookId": "31", "title": "The Prince", "seconds": 39600 } ] } },
              "libraryPath": "D:\\Books",
              "recentlyAdded": [ { "bookId": 21653, "title": "The Ghost", "author": "William Douglas O'Connor", "format": "epub",
                                   "fraction": 0, "openedAt": null, "lastDevice": "", "secsLeft": null, "addedAt": 1764000000000 },
                                 { "bookId": 25863, "title": "Uzumaki 01", "author": "Junji Ito", "format": "cbr",
                                   "fraction": 0.03, "openedAt": null, "lastDevice": "", "secsLeft": null, "addedAt": 1763900000000,
                                   "size": 48758784 } ] }
            """.trimIndent()
        }).replace(
            "\"lastAt\": 1764920600000, \"secsLeft\": 4200 }",
            "\"lastAt\": 1764920600000, \"secsLeft\": 4200, \"startFraction\": 0.02 }",
        ).replace(
            "\"bookDays\": [[\"2026-11-22\", 0, 0, 0, null], [\"2026-11-23\", 1500, 0, 1, 0.0812]]",
            "\"bookDays\": [" + days("2026-11-22", 14).mapIndexed { i, d ->
                when (d) {
                    "2026-11-25" -> "[\"$d\", 1500, 0, 1, 0.03]"
                    "2026-11-29" -> "[\"$d\", 0, 1200, 1, 0.05]"
                    "2026-12-05" -> "[\"$d\", 600, 1200, 2, 0.09]"
                    else -> "[\"$d\", 0, 0, 0, ${if (d < "2026-11-25") "null" else if (d < "2026-11-29") "0.03" else if (d < "2026-12-05") "0.05" else "0.09"}]"
                }
            }.joinToString(",") + "]",
        )
    }
}
