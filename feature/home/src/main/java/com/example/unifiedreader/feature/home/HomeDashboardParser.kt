package com.example.unifiedreader.feature.home

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Reads Katana Desk's dashboard (the Contract in dashboard-build.md). Forgiving: a field that's missing, null
 * or of another type takes its empty value, so a newer or older desk still shows what it does send. Throws
 * [IllegalArgumentException] only when the answer isn't a JSON object at all.
 */
object HomeDashboardParser {
    private val json = Json { isLenient = true }

    fun parse(text: String): HomeDashboard {
        val root = json.parseToJsonElement(text) as? JsonObject
            ?: throw IllegalArgumentException("Katana Desk's dashboard isn't a JSON object.")
        return HomeDashboard(
            atEpochMillis = root.long("at"),
            today = root.string("today"),
            goal = root.obj("goal").let { HomeGoal(minutes = it.long("minutes").toInt(), todaySeconds = it.long("todaySeconds")) },
            streak = root.obj("streak").let { HomeStreak(days = it.long("days").toInt(), best = it.long("best").toInt()) },
            week = week(root.obj("week")),
            todayDetail = today(root.obj("todayDetail")),
            year = root.obj("year").let { year ->
                HomeYear(
                    year = year.long("year").toInt(),
                    days = year.rows("days").mapNotNull { row ->
                        row.text(0)?.let { date -> HomeYearDay(date, row.number(1)) }
                    },
                )
            },
            months = root.numbers("months"),
            hours = root.numbers("hours"),
            weekdays = root.numbers("weekdays"),
            continueBook = (root["continue"] as? JsonObject)?.let(::continueBook),
            bookDays = root.rows("bookDays").mapNotNull { row ->
                row.text(0)?.let { date ->
                    HomeBookDay(
                        date = date,
                        pcSeconds = row.number(1),
                        deviceSeconds = row.number(2),
                        sittings = row.number(3).toInt(),
                        fractionAtEnd = row.fraction(4),
                    )
                }
            },
            reading = root.books("reading"),
            recent = root.books("recent"),
            almostDone = root.books("almostDone"),
            upNext = root.books("upNext"),
            topWeek = top(root.objects("topWeek")),
            finished = root.obj("finished").let {
                HomeFinished(year = it.long("year").toInt(), month = it.long("month").toInt(), week = it.long("week").toInt())
            },
            library = root.obj("library").let { library ->
                HomeLibrary(
                    books = library.long("books"),
                    bytes = library.long("bytes"),
                    authors = library.long("authors"),
                    gone = library.long("gone"),
                    formats = library.rows("formats").mapNotNull { row ->
                        row.text(0)?.let { name -> HomeFormatShare(name = name, count = row.number(1), bytes = row.number(2)) }
                    }.sortedByDescending(HomeFormatShare::bytes),
                    kinds = library.rows("kinds").mapNotNull { row ->
                        row.text(0)?.let { name -> HomeFormatShare(name = name, count = row.number(1), bytes = row.number(2)) }
                    }.filter { it.count > 0 }.sortedByDescending(HomeFormatShare::count),
                )
            },
            kept = root.obj("kept").let {
                HomeKept(highlights = it.long("highlights"), words = it.long("words"), notes = it.long("notes"))
            },
            twoWeekHours = root.rows("twoWeekHours").mapNotNull { row ->
                row.text(0)?.let { date ->
                    val hours = (row.getOrNull(1) as? JsonArray)?.map { it.asLong()?.coerceAtLeast(0L) ?: 0L }.orEmpty()
                    HomeHourDay(date, List(HOURS_A_DAY) { hours.getOrNull(it) ?: 0L })
                }
            },
            weekSittings = root.rows("weekSittings").mapNotNull { row ->
                row.text(0)?.let { date ->
                    HomeSittingDay(date, (row.getOrNull(1) as? JsonArray)?.filterIsInstance<JsonArray>()?.mapNotNull(::sitting).orEmpty())
                }
            },
            recentDays = root.rows("recentDays").mapNotNull { row ->
                row.text(0)?.let { date ->
                    HomeRecentDay(date, row.number(1), row.number(2), row.number(3), row.number(4).toInt())
                }
            },
            periods = (root["periods"] as? JsonObject)?.let { periods ->
                HomePeriods(month = (periods["month"] as? JsonObject)?.let(::period), year = (periods["year"] as? JsonObject)?.let(::period))
            },
            libraryPath = libraryPath(root["libraryPath"]),
            recentlyAdded = root.books("recentlyAdded"),
            keptLatest = root.obj("kept").objects("latest").mapNotNull { item ->
                val text = item.string("text").takeIf(String::isNotBlank) ?: return@mapNotNull null
                HomeKeptItem(
                    isWord = item.string("type") == "word",
                    id = (item["id"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content.orEmpty(),
                    kind = item.string("kind"),
                    text = text,
                    bookId = item.id().orEmpty(),
                    chapter = item.string("chapter"),
                )
            },
            devices = root.objects("devices").mapNotNull { device ->
                val id = (device["id"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content ?: return@mapNotNull null
                HomeDevice(
                    id = id,
                    name = device.string("name"),
                    isPc = isPcDevice(device.string("kind")),
                    lastSeenAtEpochMillis = device.longOrNull("lastSeenAt"),
                    online = device["online"]?.asLong() == 1L,
                )
            },
            goalDays = root.rows("goalDays").mapNotNull { row -> row.text(0)?.let { date -> HomeYearDay(date, row.number(1)) } },
        )
    }

    private fun period(period: JsonObject) = HomePeriodStats(
        seconds = period.long("seconds"),
        pages = period.long("pages"),
        finished = period.long("finished").toInt(),
        change = change(period["change"]),
        topBooks = top(period.objects("topBooks")),
    )

    private fun top(rows: List<JsonObject>): List<HomeTopBook> = rows.mapNotNull { top ->
        top.id()?.let { id -> HomeTopBook(bookId = id, title = top.string("title"), seconds = top.long("seconds")) }
    }

    // The time against the period before: a number is a percent (11.4 -> "+11%"); words the desk wrote are kept.
    private fun change(value: JsonElement?): String? {
        val primitive = value as? JsonPrimitive ?: return null
        if (primitive is JsonNull) return null
        if (primitive.isString) return primitive.content.trim().takeIf(String::isNotEmpty)
        val percent = primitive.doubleOrNull?.takeIf { it.isFinite() } ?: return null
        val rounded = Math.round(percent)
        return if (rounded >= 0) "+$rounded%" else "$rounded%"
    }

    // One folder ("D:\Books"), or several joined for the title.
    private fun libraryPath(value: JsonElement?): String = when (value) {
        is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.takeUnless { p -> p is JsonNull }?.content?.trim()?.takeIf(String::isNotEmpty) }
            .joinToString(" + ")
        is JsonPrimitive -> value.takeUnless { it is JsonNull }?.content?.trim().orEmpty()
        else -> ""
    }

    private fun sitting(row: JsonArray): HomeSitting? {
        val start = row.numberOrNull(0) ?: return null
        val end = row.numberOrNull(1) ?: return null
        return HomeSitting(
            startEpochMillis = start,
            endEpochMillis = end.coerceAtLeast(start),
            onPc = isPcDevice(row.text(2).orEmpty()),
            bookId = row.text(3).orEmpty(),
        )
    }

    private fun week(week: JsonObject) = HomeWeek(
        seconds = week.long("seconds"),
        pcSeconds = week.long("pcSeconds"),
        deviceSeconds = week.long("deviceSeconds"),
        lastWeekSeconds = week.long("lastWeekSeconds"),
        pages = week.long("pages"),
        sittings = week.long("sittings").toInt(),
        avgSittingSeconds = week.long("avgSittingSeconds"),
        days = week.rows("days").mapNotNull { row ->
            row.text(0)?.let { date -> HomeDay(date = date, pcSeconds = row.number(1), deviceSeconds = row.number(2)) }
        },
    )

    private fun today(today: JsonObject) = HomeToday(
        seconds = today.long("seconds"),
        pages = today.long("pages"),
        firstAtEpochMillis = today.longOrNull("firstAt"),
        sittings = today.rows("sittings").mapNotNull(::sitting),
    )

    private fun continueBook(book: JsonObject): HomeContinue? {
        val id = book.id() ?: return null
        return HomeContinue(
            bookId = id,
            title = book.string("title"),
            author = book.string("author"),
            format = book.string("format"),
            size = book.size("size"),
            fraction = book.fraction("fraction"),
            page = book.longOrNull("page")?.toInt(),
            pages = book.longOrNull("pages")?.toInt(),
            lastDevice = book.string("lastDevice"),
            lastAtEpochMillis = book.longOrNull("lastAt"),
            secondsLeft = book.longOrNull("secsLeft"),
            startFraction = book["startFraction"]?.asFraction(),
        )
    }

    private fun JsonObject.books(key: String): List<HomeBook> = objects(key).mapNotNull { book ->
        book.id()?.let { id ->
            HomeBook(
                bookId = id,
                title = book.string("title"),
                author = book.string("author"),
                format = book.string("format"),
                fraction = book.fraction("fraction"),
                openedAtEpochMillis = book.longOrNull("openedAt"),
                lastDevice = book.string("lastDevice"),
                secondsLeft = book.longOrNull("secsLeft"),
                addedAtEpochMillis = book.longOrNull("addedAt"),
                size = book.size("size"),
            )
        }
    }

    // The book's id: a string, or a number the desk wrote as one.
    private fun JsonObject.id(): String? = (this["bookId"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content?.takeIf(String::isNotBlank)

    private fun JsonObject.obj(key: String): JsonObject = this[key] as? JsonObject ?: JsonObject(emptyMap())

    private fun JsonObject.objects(key: String): List<JsonObject> = (this[key] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()

    private fun JsonObject.rows(key: String): List<JsonArray> = (this[key] as? JsonArray)?.filterIsInstance<JsonArray>().orEmpty()

    private fun JsonObject.numbers(key: String): List<Long> = (this[key] as? JsonArray)?.map { it.asLong() ?: 0L }.orEmpty()

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content.orEmpty()

    private fun JsonObject.long(key: String): Long = this[key]?.asLong() ?: 0L

    private fun JsonObject.longOrNull(key: String): Long? = this[key]?.asLong()

    private fun JsonObject.fraction(key: String): Double = this[key]?.asFraction() ?: 0.0

    // A size in bytes is written out ("48.2 MB"); a size the desk wrote out already is kept as it is.
    private fun JsonObject.size(key: String): String {
        val value = this[key] as? JsonPrimitive ?: return ""
        if (value is JsonNull) return ""
        return value.longOrNull?.let(::formatBytes) ?: value.doubleOrNull?.let { formatBytes(it.toLong()) } ?: value.content
    }

    private fun JsonArray.text(index: Int): String? =
        (getOrNull(index) as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content?.takeIf(String::isNotBlank)

    private fun JsonArray.number(index: Int): Long = getOrNull(index)?.asLong() ?: 0L

    private fun JsonArray.numberOrNull(index: Int): Long? = getOrNull(index)?.asLong()

    private fun JsonArray.fraction(index: Int): Double? = getOrNull(index)?.asFraction()

    private fun JsonElement.asLong(): Long? {
        val value = this as? JsonPrimitive ?: return null
        if (value is JsonNull || value.isString && value.content.isBlank()) return null
        return value.longOrNull ?: value.doubleOrNull?.takeIf { it.isFinite() }?.let { Math.round(it) }
            ?: value.booleanOrNull?.let { if (it) 1L else 0L }
    }

    // 0 to 1; a desk that sends a percent (above 1) is read as one.
    private fun JsonElement.asFraction(): Double? {
        val value = (this as? JsonPrimitive)?.takeUnless { it is JsonNull }?.doubleOrNull?.takeIf { it.isFinite() } ?: return null
        val fraction = if (value > 1.0) value / 100.0 else value
        return fraction.coerceIn(0.0, 1.0)
    }

    private const val HOURS_A_DAY = 24
}
