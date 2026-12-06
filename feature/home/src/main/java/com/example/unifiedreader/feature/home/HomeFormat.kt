package com.example.unifiedreader.feature.home

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** Minutes as the board writes them: "25 m", "2 h 05 m", "3 h", "120 h". */
fun formatMinutes(minutes: Double): String {
    val total = minutes.roundToLong().coerceAtLeast(0L)
    val hours = total / MINUTES_PER_HOUR
    val rest = total % MINUTES_PER_HOUR
    return when {
        hours >= LONG_HOURS -> "$hours h"
        hours == 0L -> "$rest m"
        rest == 0L -> "$hours h"
        else -> "$hours h ${rest.toString().padStart(2, '0')} m"
    }
}

fun formatSeconds(seconds: Long): String = formatMinutes(seconds / SECONDS_PER_MINUTE.toDouble())

/** A whole number with thousands commas: "25,428". */
fun formatCount(value: Double): String = String.format(Locale.US, "%,d", value.roundToLong())

fun formatCount(value: Long): String = formatCount(value.toDouble())

/** Bytes for a person: "48.2 GB", "640 MB", "12 KB". */
fun formatBytes(bytes: Long): String {
    val value = bytes.coerceAtLeast(0L).toDouble()
    return when {
        value >= GB -> String.format(Locale.US, "%.1f GB", value / GB)
        value >= MB -> String.format(Locale.US, if (value >= 100 * MB) "%.0f MB" else "%.1f MB", value / MB)
        value >= KB -> String.format(Locale.US, "%.0f KB", value / KB)
        else -> "${bytes.coerceAtLeast(0L)} B"
    }
}

/** A share as the labels show it: the real percent, rounded ("72%"); a sliver under 1% reads "<1%". */
fun formatShare(share: Double): String {
    val percent = share * PERCENT
    return if (percent > 0.0 && percent < 0.5) "<1%" else "${percent.roundToLong()}%"
}

/** "+12%" or "-5%" against the time before; null when there is nothing to compare with. */
fun changeAgainst(now: Long, before: Long): String? {
    if (before <= 0L) return null
    val change = ((now - before).toDouble() / before * PERCENT).roundToLong()
    return if (change >= 0) "+$change%" else "$change%"
}

/** "Good morning" to "Good night", by the hour of [atEpochMillis]. */
fun greeting(atEpochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val hour = Instant.ofEpochMilli(atEpochMillis).atZone(zone).hour
    return when (hour) {
        in MORNING_FROM until AFTERNOON_FROM -> "Good morning"
        in AFTERNOON_FROM until EVENING_FROM -> "Good afternoon"
        in EVENING_FROM until NIGHT_FROM -> "Good evening"
        else -> "Good night"
    }
}

/** "07:49": the clock time of [epochMillis]. */
fun clockTime(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalTime().format(CLOCK)

/** How long ago [thenMillis] was, for the cached dashboard's line: "2 min ago", "3 h ago", "yesterday", "4 days ago". */
fun ageLine(thenMillis: Long, nowMillis: Long): String {
    val minutes = abs(nowMillis - thenMillis) / MILLIS_PER_MINUTE
    return when {
        minutes < 1 -> "just now"
        minutes < MINUTES_PER_HOUR -> "$minutes min ago"
        minutes < MINUTES_PER_DAY -> "${minutes / MINUTES_PER_HOUR} h ago"
        minutes < 2 * MINUTES_PER_DAY -> "yesterday"
        else -> "${minutes / MINUTES_PER_DAY} days ago"
    }
}

fun parseDay(date: String): LocalDate? = try {
    LocalDate.parse(date)
} catch (_: DateTimeParseException) {
    null
}

/** "Sat 5 Dec" for a day of the contract. */
fun dayLabel(date: String): String = parseDay(date)?.format(DAY) ?: date

/** "S" for Saturday. */
fun dayInitial(date: String): String = parseDay(date)?.dayOfWeek?.name?.take(1) ?: ""

/** "Sa" for Saturday: the dot chart's week labels, as the board writes them. */
fun dayShort(date: String): String = parseDay(date)?.dayOfWeek?.name?.let { it.take(1) + it.substring(1, 2).lowercase() } ?: ""

/** "Thu 3": the timeline's day labels. */
fun dayShortLabel(date: String): String = parseDay(date)?.format(DAY_SHORT) ?: date

/** "24 Nov": when a book was added. */
fun dateLabel(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate().format(DATE)

/** Where a book is, in words: "p. 41 of 120", or the percent for a book without pages. */
fun placeLine(fraction: Double, page: Int?, pages: Int?): String = when {
    page != null && pages != null && pages > 0 -> "p. $page of $pages"
    fraction > 0.0 -> "${(fraction * PERCENT).roundToLong()}% in"
    else -> "not started"
}

fun percentOf(fraction: Double): Int = (fraction * PERCENT).roundToLong().toInt().coerceIn(0, 100)

/** A book's progress as its card writes it (the board's "9% · p. 20 of 222"), or the percent alone without its pages. */
fun progressLine(fraction: Double, page: Int?, pages: Int?): String {
    val percent = "${percentOf(fraction)}%"
    return if (page != null && pages != null && pages > 0) "$percent · p. $page of $pages" else percent
}

/** The avatar's letter: the first letter or digit of the first of [names] that has one ("abrham" → "A"); blank if none. */
fun homeInitial(vararg names: String?): String =
    names.asSequence().filterNotNull().mapNotNull { name -> name.firstOrNull(Char::isLetterOrDigit) }.firstOrNull()?.uppercase().orEmpty()

/** A device's name as short as it still reads: the maker dropped from "samsung SM-A155F" ("SM-A155F"), others as they are. */
fun shortDeviceName(name: String): String {
    val words = name.trim().split(SPACES)
    return if (words.size > 1 && words.first().lowercase() in DEVICE_MAKERS) words.drop(1).joinToString(" ") else name.trim()
}

/** The makers Android puts before a phone's model in its name (Build.MANUFACTURER). */
private val DEVICE_MAKERS = setOf(
    "samsung", "google", "xiaomi", "oneplus", "motorola", "oppo", "vivo", "realme", "huawei", "honor", "nokia", "hmd", "sony",
    "lge", "lg", "asus", "lenovo", "fairphone", "tcl", "zte", "infinix", "tecno", "itel",
)
private val SPACES = Regex("\\s+")

private val CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.US)
private val DAY_SHORT = DateTimeFormatter.ofPattern("EEE d", Locale.US)
private val DATE = DateTimeFormatter.ofPattern("d MMM", Locale.US)

internal const val SECONDS_PER_MINUTE = 60L
internal const val MINUTES_PER_HOUR = 60L
private const val MINUTES_PER_DAY = 24L * 60L
private const val MILLIS_PER_MINUTE = 60_000L
private const val LONG_HOURS = 100L
private const val PERCENT = 100.0
private const val KB = 1024.0
private const val MB = KB * 1024.0
private const val GB = MB * 1024.0
private const val MORNING_FROM = 5
private const val AFTERNOON_FROM = 12
private const val EVENING_FROM = 17
private const val NIGHT_FROM = 22
