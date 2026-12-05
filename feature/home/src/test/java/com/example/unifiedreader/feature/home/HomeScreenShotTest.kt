package com.example.unifiedreader.feature.home

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.TimeZone
import kotlin.math.roundToLong
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Home's three layouts, dark and light (and Overview in Ocean), as pictures for review (Roborazzi, test-only), at 3x.
 * The data is the dashboard board's sample: real-looking books, sizes and progress, sample reading times and words,
 * every round-2 field filled. Covers come from the board's covers folder when it is on this PC (never part of the
 * repository); without it the letter stand-ins show. A tall window, so each picture shows the whole page.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h3400dp-xxhdpi")
class HomeScreenShotTest {
    @get:Rule
    val compose = createComposeRule()

    private var zone: TimeZone? = null

    @Before
    fun fixZone() {
        zone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @After
    fun restoreZone() {
        zone?.let(TimeZone::setDefault)
    }

    @Test fun overviewDark() = shoot(HomeLayout.Overview, dark = true)

    @Test fun overviewLight() = shoot(HomeLayout.Overview, dark = false)

    @Test fun shelfDark() = shoot(HomeLayout.Shelf, dark = true)

    @Test fun shelfLight() = shoot(HomeLayout.Shelf, dark = false)

    @Test fun statsDark() = shoot(HomeLayout.Stats, dark = true)

    @Test fun statsLight() = shoot(HomeLayout.Stats, dark = false)

    @Test fun overviewOceanDark() = shoot(HomeLayout.Overview, dark = true, colour = HomeColour.Ocean)

    private fun shoot(layout: HomeLayout, dark: Boolean, colour: HomeColour = HomeColour.Lime) {
        val model = HomeUiModel(
            dashboard = SAMPLE,
            source = HomeSource.Desk,
            layout = layout,
            colour = colour,
            goalMinutes = 30,
            wordBooks = WORDS,
            nowEpochMillis = NOW,
            phoneName = "Galaxy A15",
        )
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                HomeScreen(model = model, actions = HomeActions.None, dark = dark, cover = BOARD_COVER)
            }
        }
        // Past the count-ups and the pie's grow.
        compose.mainClock.advanceTimeBy(3_000)
        File(SHOTS).mkdirs()
        val tone = if (colour == HomeColour.Lime) "" else "-${colour.name.lowercase()}"
        compose.onRoot().captureRoboImage("$SHOTS/home-${layout.name.lowercase()}$tone-${if (dark) "dark" else "light"}.png")
    }

    private companion object {
        /** Where the pictures go (KATANA_HOME_SHOTS, else the module's build folder) and a folder of `<bookId>.jpg` covers (KATANA_HOME_COVERS). */
        val SHOTS: String = System.getenv("KATANA_HOME_SHOTS") ?: "build/home-shots"
        val COVERS: String = System.getenv("KATANA_HOME_COVERS") ?: ""

        /** The board's cover files by book id; a book without one gets the stand-in. */
        val BOARD_COVER: HomeCover = { book, modifier ->
            val bitmap = remember(book.bookId) {
                COVERS.takeIf(String::isNotEmpty)?.let { File(it, "${book.bookId}.jpg") }?.takeIf(File::isFile)?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }
            }
            if (bitmap != null) {
                Image(bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
            } else {
                CoverStandIn(book, modifier)
            }
        }

        fun at(text: String): Long = LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli()

        val NOW = at("2026-12-05T19:30")
        val TODAY: LocalDate = LocalDate.parse("2026-12-05")

        // The board's books: id, title, author, format, % read, last device, last opened, size.
        class Book(val id: String, val title: String, val author: String, val format: String, val percent: Int, val phone: Boolean?, val opened: String?, val size: String) {
            fun item(secondsLeft: Long? = null, added: String? = null) = HomeBook(
                id, title, author, format, percent / 100.0, opened?.let(::at), if (phone == null) "" else if (phone) "Galaxy A15" else "pc",
                secondsLeft, added?.let(::at), size,
            )
        }

        val CLOVER = Book("25777", "Clover v01", "Tetsuhiro Hirakawa", "cbz", 9, true, "2026-12-05T17:30", "68.7 MB")
        val BOICHI2 = Book("25776", "Boichi Original SF Short Story Collection v02", "Boichi", "cbz", 80, false, "2026-12-04T20:15", "2.0 MB")
        val BOICHI1 = Book("25775", "Boichi Original SF Short Story Collection v01", "Boichi", "cbz", 30, false, "2026-12-01T21:00", "92.8 MB")
        val PRINCE = Book("40", "The Prince", "Niccolò Machiavelli", "epub", 28, false, "2026-12-05T07:58", "0.5 MB")
        val KEATON = Book("22", "Master Keaton v01", "Naoki Urasawa", "cbz", 17, false, "2026-12-05T17:29", "546 MB")
        val HOTEL = Book("25774", "Hotel since 2079", "Boichi", "cbz", 94, true, "2026-12-03T23:50", "8.1 MB")
        val ZARA = Book("44", "Thus Spake Zarathustra", "Friedrich Nietzsche", "epub", 5, false, "2026-11-30T08:05", "0.7 MB")
        val SHERLOCK = Book("25", "The Complete Sherlock Holmes", "Arthur Conan Doyle", "epub", 1, false, "2026-11-26T21:00", "52.1 MB")
        val DRACULA = Book("1", "Dracula", "Bram Stoker", "mobi", 2, true, "2026-11-27T22:00", "0.6 MB")
        val MOBY = Book("18", "Moby Dick; or The Whale", "Herman Melville", "epub", 1, false, "2026-11-25T20:00", "0.8 MB")
        val UZUMAKI = Book("25863", "Uzumaki 01", "Junji Ito", "cbr", 3, true, "2026-11-28T22:30", "46.5 MB")
        val HARVARD = Book("16862", "The Harvard Classics 40: English Poetry I", "Charles W. Eliot", "epub", 18, false, "2026-11-24T19:00", "0.4 MB")
        val GHOST = Book("21653", "The Ghost", "William Douglas O'Connor", "epub", 0, null, null, "0.1 MB")

        fun top(book: Book, minutes: Int) = HomeTopBook(book.id, book.title, minutes * 60L)

        // The board's last seven days of sittings (Sat 5 Dec is today, 25 m).
        val WEEK_SITTINGS: List<HomeSittingDay> = listOf(
            "2026-11-29" to listOf(Triple("09:10", "09:40", PRINCE to false), Triple("21:30", "22:20", CLOVER to true)),
            "2026-11-30" to listOf(Triple("07:50", "08:05", ZARA to false), Triple("13:00", "13:20", HOTEL to true), Triple("22:10", "23:05", CLOVER to true)),
            "2026-12-01" to listOf(Triple("08:00", "08:30", PRINCE to false), Triple("18:40", "19:30", KEATON to false)),
            "2026-12-02" to listOf(Triple("12:30", "12:50", BOICHI2 to true), Triple("20:00", "21:10", BOICHI2 to false)),
            "2026-12-03" to listOf(Triple("07:45", "08:10", PRINCE to false), Triple("23:00", "00:20", HOTEL to true)),
            "2026-12-04" to listOf(Triple("10:15", "10:40", KEATON to false), Triple("19:30", "20:15", CLOVER to true)),
            "2026-12-05" to listOf(Triple("07:49", "07:58", PRINCE to false), Triple("12:40", "12:47", CLOVER to true), Triple("17:20", "17:29", KEATON to false)),
        ).map { (date, rows) ->
            HomeSittingDay(
                date,
                rows.map { (from, to, who) ->
                    val start = at("${date}T$from")
                    var end = at("${date}T$to")
                    if (end < start) end += 86_400_000L
                    HomeSitting(start, end, onPc = !who.second, bookId = who.first.id)
                },
            )
        }

        // This week, Monday to Sunday: PC and phone seconds (402 min in all, Saturday the 25 m of today's sittings).
        val WEEK_DAYS = listOf(
            HomeDay("2026-11-30", 2_400, 1_200),
            HomeDay("2026-12-01", 3_600, 1_800),
            HomeDay("2026-12-02", 1_800, 2_400),
            HomeDay("2026-12-03", 4_200, 1_200),
            HomeDay("2026-12-04", 2_820, 1_200),
            HomeDay("2026-12-05", 1_080, 420),
            HomeDay("2026-12-06", 0, 0),
        )
        const val WEEK_PAGES = 1_284L

        // The last 30 days (6 Nov to 5 Dec): the board's 30-day squares before this week, this week's days from it on.
        val RECENT_DAYS: List<HomeRecentDay> = (0 until 30).map { i ->
            val date = LocalDate.parse("2026-11-06").plusDays(i.toLong()).toString()
            val thisWeek = WEEK_DAYS.firstOrNull { it.date == date }
            if (thisWeek != null) {
                val pages = (thisWeek.seconds / 60.0 * WEEK_PAGES / 402.0).roundToLong()
                HomeRecentDay(date, thisWeek.pcSeconds, thisWeek.deviceSeconds, pages, WEEK_SITTINGS.firstOrNull { it.date == date }?.sittings?.size ?: 2)
            } else {
                val s = (i * 7919) % 13
                val pc = minOf(8, 2 + s % 7) * 600L
                val phone = maxOf(0, (s * 3) % 6 - 1) * 600L
                HomeRecentDay(date, pc, phone, ((pc + phone) / 60.0 * 3.27).roundToLong(), if (phone > 0) 2 else 1)
            }
        }

        // The board's "When you read" squares: Mon 23 Nov to Sun 6 Dec, minutes per two-hour row, Sunday still to come.
        val TWO_WEEK_HOURS: List<HomeHourDay> = (0 until 14).map { c ->
            val date = LocalDate.parse("2026-11-23").plusDays(c.toLong()).toString()
            val hours = LongArray(24)
            if (c < 13) {
                HEAT_ROWS.forEachIndexed { r, hour ->
                    val seed = ((r + 3L) * (c + 5L) * 2_654_435_761L % 4_294_967_296L % 100L).toInt()
                    var m = (if (r in 7..9) seed % 45 else seed % 28) - (if (r == 0 || r == 10) 18 else 6)
                    if (c == 1 && r in 2..6) m = 8 + seed % 10
                    hours[hour] = maxOf(0, m) * 60L
                }
            }
            HomeHourDay(date, hours.toList())
        }

        val YEAR_DAYS = (0L..338L).mapNotNull { back ->
            val day = TODAY.minusDays(back)
            val seed = (day.dayOfYear * 37 + day.monthValue * 11) % 100
            if (seed < 18) null else HomeYearDay(day.toString(), (600L + seed * 45L) * (if (day.dayOfWeek.value >= 6) 2 else 1))
        }.reversed()

        // Clover's 14 days: from 2% on 22 Nov to 9% today, read on five of them.
        val CLOVER_DAYS = (0 until 14).map { i ->
            val date = LocalDate.parse("2026-11-22").plusDays(i.toLong()).toString()
            when (date) {
                "2026-11-25" -> HomeBookDay(date, 1_500, 0, 1, 0.03)
                "2026-11-29" -> HomeBookDay(date, 0, 3_000, 1, 0.05)
                "2026-11-30" -> HomeBookDay(date, 0, 3_300, 1, 0.06)
                "2026-12-04" -> HomeBookDay(date, 0, 2_700, 1, 0.08)
                "2026-12-05" -> HomeBookDay(date, 0, 420, 1, 0.09)
                else -> HomeBookDay(date, 0, 0, 0, if (date < "2026-11-25") 0.02 else if (date < "2026-11-29") 0.03 else if (date < "2026-12-04") 0.06 else 0.08)
            }
        }

        val SAMPLE = HomeDashboard(
            atEpochMillis = NOW,
            today = TODAY.toString(),
            goal = HomeGoal(minutes = 30, todaySeconds = 1_500),
            streak = HomeStreak(days = 9, best = 14),
            week = HomeWeek(
                seconds = 24_120,
                pcSeconds = 15_900,
                deviceSeconds = 8_220,
                lastWeekSeconds = 20_400,
                pages = WEEK_PAGES,
                sittings = 23,
                avgSittingSeconds = 1_050,
                days = WEEK_DAYS,
            ),
            todayDetail = HomeToday(seconds = 1_500, pages = 80, firstAtEpochMillis = at("2026-12-05T07:49"), sittings = WEEK_SITTINGS.last().sittings),
            year = HomeYear(2026, YEAR_DAYS),
            months = listOf(7L, 9, 7, 11, 8, 10, 12, 9, 13, 10, 14, 4).map { it * 3_600L },
            hours = listOf(0L, 1_200, 0, 0, 0, 0, 0, 3_300, 3_000, 0, 1_500, 0, 1_200, 1_200, 0, 0, 0, 540, 600, 4_200, 4_200, 3_300, 2_700, 2_400),
            weekdays = listOf(84_000L, 77_500, 69_800, 81_200, 72_600, 118_400, 126_900),
            continueBook = HomeContinue(
                bookId = CLOVER.id,
                title = CLOVER.title,
                author = CLOVER.author,
                format = CLOVER.format,
                size = CLOVER.size,
                fraction = 0.0901,
                page = 20,
                pages = 222,
                lastDevice = "Galaxy A15",
                lastAtEpochMillis = at("2026-12-05T17:30"),
                secondsLeft = 4_200,
                startFraction = 0.02,
            ),
            bookDays = CLOVER_DAYS,
            reading = listOf(
                CLOVER.item(4_200), BOICHI2.item(120), PRINCE.item(9_000), KEATON.item(7_800), HOTEL.item(600), BOICHI1.item(5_400),
                HARVARD.item(), ZARA.item(), UZUMAKI.item(), DRACULA.item(), MOBY.item(), SHERLOCK.item(),
            ),
            recent = emptyList(),
            almostDone = listOf(HOTEL.item(600), BOICHI2.item(120)),
            topWeek = listOf(top(CLOVER, 107), top(BOICHI2, 91), top(PRINCE, 64), top(KEATON, 42), top(HOTEL, 33)),
            finished = HomeFinished(year = 41, month = 7, week = 2),
            library = HomeLibrary(
                books = 25_428,
                bytes = 66_931_470_224,
                authors = 8_032,
                gone = 1_316,
                formats = listOf(
                    HomeFormatShare("CBZ", 206, 48_232_443_698),
                    HomeFormatShare("CBR", 35, 11_468_353_602),
                    HomeFormatShare("EPUB", 24_873, 6_350_000_000),
                    HomeFormatShare("MOBI", 280, 610_000_000),
                    HomeFormatShare("PDF", 34, 270_672_924),
                ),
            ),
            kept = HomeKept(highlights = 4, words = 26, notes = 2),
            twoWeekHours = TWO_WEEK_HOURS,
            weekSittings = WEEK_SITTINGS,
            recentDays = RECENT_DAYS,
            periods = HomePeriods(
                month = HomePeriodStats(105_000, 5_630, 7, "+11%", listOf(top(CLOVER, 380), top(BOICHI2, 302), top(PRINCE, 255), top(KEATON, 220), top(ZARA, 125))),
                year = HomePeriodStats(407_520, 24_900, 41, "+42%", listOf(top(CLOVER, 840), top(PRINCE, 660), top(BOICHI2, 570), top(SHERLOCK, 480), top(KEATON, 440))),
            ),
            libraryPath = "D:\\Books",
            recentlyAdded = listOf(
                UZUMAKI.item(added = "2026-12-04T10:00"),
                CLOVER.item(added = "2026-12-03T10:00"),
                BOICHI2.item(added = "2026-12-02T10:00"),
                BOICHI1.item(added = "2026-12-02T09:00"),
                HOTEL.item(added = "2026-12-01T10:00"),
                GHOST.item(added = "2026-11-30T10:00"),
                HARVARD.item(added = "2026-11-28T10:00"),
            ),
        )

        private fun words(book: Book, vararg rows: String): HomeWordBook = HomeWordBook(
            bookId = book.id,
            title = book.title,
            fraction = book.percent / 100.0,
            words = rows.mapIndexed { i, row ->
                val (word, meaning, chapter, state) = row.split("|")
                val s = when (state) {
                    "ed" -> HomeWordState.Learned
                    "ing" -> HomeWordState.Learning
                    else -> HomeWordState.New
                }
                HomeWord("${book.id}-$i", word, meaning, chapter, s, book.id, locatorJson = null)
            },
        )

        // The board's sample words, from the chapters each book has been read to.
        val WORDS = listOf(
            words(
                PRINCE,
                "principality|a state ruled by a prince|ch. I|ed", "republic|a state ruled by its people, not by a prince|ch. I|ed",
                "hereditary|handed down from parent to child|ch. II|ed", "dominions|the lands a ruler holds|ch. III|ing",
                "colonies|settlements sent out to hold new land|ch. III|ing", "successors|those who come after and take over|ch. IV|ed",
                "annexed|added on to a state that already exists|ch. V|ing", "innovator|one who brings in a new order of things|ch. VI|new",
                "fortune|luck: what chance hands you|ch. VII|ing", "wickedness|evil done on purpose|ch. VIII|new",
                "cruelties|acts meant to cause pain|ch. VIII|new",
            ),
            words(
                ZARA,
                "superman|the higher human Zarathustra teaches|Prologue 3|ing", "contempt|scorn for what seems worthless|Prologue 3|new",
                "abyss|a gap with no bottom|Prologue 4|new", "blink|to shut the eyes for a moment|Prologue 5|ed",
                "rope-dancer|a tightrope walker|Prologue 6|ed",
            ),
            words(
                DRACULA,
                "calèche|a light horse-drawn carriage|ch. 1|new", "diligence|a public stagecoach|ch. 1|ing",
                "paprika|red pepper powder|ch. 1|ed", "crucifix|a cross with the figure of Christ|ch. 1|ed",
            ),
            words(MOBY, "hypos|low spirits, gloom|ch. 1|new", "insular|of an island; cut off|ch. 1|ing", "reveries|daydreams|ch. 1|ed"),
            words(
                SHERLOCK,
                "orderly|a soldier who looks after an officer|A Study in Scarlet 1|ed", "jezail|a long Afghan musket|A Study in Scarlet 1|new",
                "enteric|of the gut, as in enteric fever|A Study in Scarlet 1|ing",
            ),
        )
    }
}
