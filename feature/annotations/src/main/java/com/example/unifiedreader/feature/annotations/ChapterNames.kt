package com.example.unifiedreader.feature.annotations

import java.util.Locale

// A chapter's name and number, read the same way by Notes and the reader's sheets.

/**
 * [title] as a chapter's name, its spaces tidied; null when it names no chapter: blank, no letter or digit, or only
 * small words ("BY": the title page's line a Gutenberg book's contents can name its first chapter after).
 */
fun chapterName(title: String?): String? {
    val name = title.orEmpty().replace(NAME_SPACES, " ").trim()
    val words = name.lowercase(Locale.ROOT).split(NOT_WORD).filter(String::isNotEmpty)
    return name.takeIf { words.isNotEmpty() && !words.all { it in SMALL_WORDS } }
}

/**
 * The chapter's number in its name: "VIII" for "VIII. THE ADVENTURE OF THE SPECKLED BAND", "II" for "ADVENTURE II. THE
 * RED-HEADED LEAGUE", "3" for "Chapter 3: The Fall", "IV" for "ch. iv". Null when the name has none ("Prologue").
 */
fun chapterNumeral(name: String): String? {
    val tidy = name.replace(NAME_SPACES, " ").trim()
    val candidates = CHAPTER_WORD.findAll(tidy).map { it.groupValues[1] } +
        sequenceOf(LEADING_NUMERAL, LABELLED_NUMERAL).mapNotNull { it.find(tidy)?.groupValues?.get(1) }
    return candidates.firstNotNullOfOrNull(::numeral)
}

// A number as the footer writes it ("03" -> "3", "viii" -> "VIII"); null for a word that only looks like one ("Mix").
private fun numeral(token: String): String? = when {
    token.all(Char::isDigit) -> token.trimStart('0').ifEmpty { null }
    ROMAN.matches(token) && (token == token.uppercase(Locale.ROOT) || token == token.lowercase(Locale.ROOT)) -> token.uppercase(Locale.ROOT)
    else -> null
}

/**
 * A chapter the board's short way: "ch. VIII" for "VIII. THE ADVENTURE OF THE SPECKLED BAND", the name itself when it has
 * no number ("Prologue"), null when [title] names no chapter ("BY").
 */
fun shortChapter(title: String?): String? = chapterName(title)?.let { name -> chapterNumeral(name)?.let { "ch. $it" } ?: name }

private val NAME_SPACES = Regex("[\\s\\u00A0]+")
private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

// Words a title page's lines are made of ("by", "and"), never a chapter's whole name.
private val SMALL_WORDS = setOf("by", "and", "of", "the", "to", "in", "on", "at", "for", "from", "with", "or", "as")

// "Chapter 3", "ch. III", "chap. iv", anywhere in the name ("Book II, Chapter 4" is chapter 4).
private val CHAPTER_WORD = Regex("\\b(?:chapter|chap\\.?|ch\\.?)\\s*([0-9]+|[ivxlcdm]+)\\b", RegexOption.IGNORE_CASE)

// "VIII. THE ADVENTURE…", "12 The Fall", "I": a number first (a roman one only before a stop or at the end, so the
// "I" of "I Am Legend" isn't one).
private val LEADING_NUMERAL = Regex("^([0-9]+\\b|[ivxlcdm]+(?=[.:)\\]]|$))", RegexOption.IGNORE_CASE)

// "ADVENTURE II. THE RED-HEADED LEAGUE", "Stave I: Marley's Ghost", "Part 2": a word and its number.
private val LABELLED_NUMERAL = Regex("^\\p{L}+\\.? ([0-9]+|[ivxlcdm]+)(?=[.:,)\\]]|$| [-–—:])", RegexOption.IGNORE_CASE)

private val ROMAN = Regex("(?=[MDCLXVI])M{0,4}(?:CM|CD|D?C{0,3})(?:XC|XL|L?X{0,3})(?:IX|IV|V?I{0,3})", RegexOption.IGNORE_CASE)
