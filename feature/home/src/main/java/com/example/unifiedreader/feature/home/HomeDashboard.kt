package com.example.unifiedreader.feature.home

/**
 * What Home shows: Katana Desk's dashboard (GET /katana-sync/v1/dashboard, PC and phone together), or the
 * phone's own reading when it isn't paired. Times are seconds, moments epoch milliseconds, days "YYYY-MM-DD".
 * Nothing in it comes from inside a book: no synopsis, no page text, no pictures but the cover.
 */
data class HomeDashboard(
    val atEpochMillis: Long = 0L,
    val today: String = "",
    val goal: HomeGoal = HomeGoal(),
    val streak: HomeStreak = HomeStreak(),
    val week: HomeWeek = HomeWeek(),
    val todayDetail: HomeToday = HomeToday(),
    val year: HomeYear = HomeYear(),
    /** Twelve months of the year, January first. */
    val months: List<Long> = emptyList(),
    /** Twenty-four hours of the day, midnight first. */
    val hours: List<Long> = emptyList(),
    /** Seven days of the week, Monday first. */
    val weekdays: List<Long> = emptyList(),
    val continueBook: HomeContinue? = null,
    /** The book being continued, its last 14 days. */
    val bookDays: List<HomeBookDay> = emptyList(),
    val reading: List<HomeBook> = emptyList(),
    val recent: List<HomeBook> = emptyList(),
    val almostDone: List<HomeBook> = emptyList(),
    val upNext: List<HomeBook> = emptyList(),
    val topWeek: List<HomeTopBook> = emptyList(),
    val finished: HomeFinished = HomeFinished(),
    val library: HomeLibrary = HomeLibrary(),
    val kept: HomeKept = HomeKept(),
    // Round 2 of the contract (dashboard-build.md). Every one is optional: an older desk leaves them empty and Home
    // falls back to what it drew before.
    /**
     * 14 days, oldest first, each with its 24 hours of seconds (midnight first): to today, or to this week's Sunday
     * as the board draws it; either way the grid shows the calendar week(s) and leaves the days to come empty.
     */
    val twoWeekHours: List<HomeHourDay> = emptyList(),
    /** The last 7 days' sittings, oldest first, today last. */
    val weekSittings: List<HomeSittingDay> = emptyList(),
    /** The last 30 days, oldest first, today last: PC and phone time, pages, sittings. */
    val recentDays: List<HomeRecentDay> = emptyList(),
    /** The last 30 days and this year as figures (the week is [week]); null from a desk that doesn't send them. */
    val periods: HomePeriods? = null,
    /** The Local folder name(s) on the PC, for the pie's title ("D:\Books"); blank when not sent. */
    val libraryPath: String = "",
    /** The books added last, newest first (the folder check's first fill not counted). */
    val recentlyAdded: List<HomeBook> = emptyList(),
    // Round 3 (round3-build.md "Data contract"), optional like round 2's.
    /** His last three kept things, newest first: his own note words or "word · meaning", never a passage. */
    val keptLatest: List<HomeKeptItem> = emptyList(),
    /** The desk and the phones paired with it. */
    val devices: List<HomeDevice> = emptyList(),
    /** The last seven days against the goal, oldest first: day and seconds read. */
    val goalDays: List<HomeYearDay> = emptyList(),
)

/** One of [HomeDashboard.keptLatest]: a note ([isWord] false; [kind] its kind) or a word. */
data class HomeKeptItem(val isWord: Boolean, val id: String, val kind: String, val text: String, val bookId: String, val chapter: String)

/** A device of [HomeDashboard.devices]: the PC with Katana Desk or a phone paired with it. */
data class HomeDevice(val id: String, val name: String, val isPc: Boolean, val lastSeenAtEpochMillis: Long?, val online: Boolean)

/** A day of [HomeDashboard.twoWeekHours]: 24 hours of seconds, midnight first. */
data class HomeHourDay(val date: String, val hours: List<Long>)

/** A day of [HomeDashboard.weekSittings]. */
data class HomeSittingDay(val date: String, val sittings: List<HomeSitting>) {
    val seconds: Long get() = sittings.sumOf { (it.endEpochMillis - it.startEpochMillis) / 1000L }
}

/** A day of [HomeDashboard.recentDays]. */
data class HomeRecentDay(val date: String, val pcSeconds: Long, val deviceSeconds: Long, val pages: Long, val sittings: Int) {
    val seconds: Long get() = pcSeconds + deviceSeconds
}

/** The last 30 days ("month") and this year as the desk counts them. */
data class HomePeriods(val month: HomePeriodStats? = null, val year: HomePeriodStats? = null)

/**
 * One period's figures. [change] is the time against the period before, as the desk words it ("+11%"), or null
 * when there is nothing before to compare with.
 */
data class HomePeriodStats(
    val seconds: Long = 0L,
    val pages: Long = 0L,
    val finished: Int = 0,
    val change: String? = null,
    val topBooks: List<HomeTopBook> = emptyList(),
)

data class HomeGoal(val minutes: Int = 0, val todaySeconds: Long = 0L)

data class HomeStreak(val days: Int = 0, val best: Int = 0)

data class HomeWeek(
    val seconds: Long = 0L,
    val pcSeconds: Long = 0L,
    val deviceSeconds: Long = 0L,
    val lastWeekSeconds: Long = 0L,
    val pages: Long = 0L,
    val sittings: Int = 0,
    val avgSittingSeconds: Long = 0L,
    /** The last seven days, oldest first, today last. */
    val days: List<HomeDay> = emptyList(),
)

data class HomeDay(val date: String, val pcSeconds: Long, val deviceSeconds: Long) {
    val seconds: Long get() = pcSeconds + deviceSeconds
}

data class HomeToday(
    val seconds: Long = 0L,
    val pages: Long = 0L,
    val firstAtEpochMillis: Long? = null,
    val sittings: List<HomeSitting> = emptyList(),
)

/** A sitting: when, on the PC or a phone, which book. */
data class HomeSitting(val startEpochMillis: Long, val endEpochMillis: Long, val onPc: Boolean, val bookId: String)

data class HomeYear(val year: Int = 0, val days: List<HomeYearDay> = emptyList())

data class HomeYearDay(val date: String, val seconds: Long)

/** The book to continue: where it is, how far, and on which device it was read last. */
data class HomeContinue(
    val bookId: String,
    val title: String,
    val author: String = "",
    val format: String = "",
    /** Its size as the desk sends it: bytes, already written out for a person. */
    val size: String = "",
    val fraction: Double = 0.0,
    val page: Int? = null,
    val pages: Int? = null,
    /** "pc" or the phone's name. */
    val lastDevice: String = "",
    val lastAtEpochMillis: Long? = null,
    val secondsLeft: Long? = null,
    /** Where it stood when the 14 days of [HomeDashboard.bookDays] began; null when the desk doesn't know. */
    val startFraction: Double? = null,
)

data class HomeBookDay(
    val date: String,
    val pcSeconds: Long,
    val deviceSeconds: Long,
    val sittings: Int,
    val fractionAtEnd: Double?,
)

data class HomeBook(
    val bookId: String,
    val title: String,
    val author: String = "",
    val format: String = "",
    val fraction: Double = 0.0,
    val openedAtEpochMillis: Long? = null,
    val lastDevice: String = "",
    val secondsLeft: Long? = null,
    /** When it came into the library (recentlyAdded only). */
    val addedAtEpochMillis: Long? = null,
    /** Its size written out for a person, when the desk sends one. */
    val size: String = "",
)

data class HomeTopBook(val bookId: String, val title: String, val seconds: Long)

data class HomeFinished(val year: Int = 0, val month: Int = 0, val week: Int = 0)

data class HomeLibrary(
    val books: Long = 0L,
    val bytes: Long = 0L,
    val authors: Long = 0L,
    val gone: Long = 0L,
    /** Formats, biggest first: name, how many, bytes. */
    val formats: List<HomeFormatShare> = emptyList(),
    /** Kinds of book (Fiction, Non-fiction, Comics, Unsorted...), most books first: name, how many, bytes. */
    val kinds: List<HomeFormatShare> = emptyList(),
)

data class HomeFormatShare(val name: String, val count: Long, val bytes: Long)

data class HomeKept(val highlights: Long = 0L, val words: Long = 0L, val notes: Long = 0L)

/** Whether [device] (a book's lastDevice) is the PC rather than a phone. */
fun isPcDevice(device: String): Boolean = device.equals("pc", ignoreCase = true)
