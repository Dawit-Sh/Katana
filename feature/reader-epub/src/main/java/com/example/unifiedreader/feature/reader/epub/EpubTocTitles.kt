package com.example.unifiedreader.feature.reader.epub

import com.example.unifiedreader.core.model.runSuspendCatching
import java.io.ByteArrayInputStream
import java.util.Locale
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.mediatype.MediaType
import org.readium.r2.shared.util.use

/**
 * Whether a contents title names a chapter. One with no letter or digit, or made only of small words, doesn't: the
 * Gutenberg books AMF converts can name a chapter after a line of the title page before it ("The Adventures of Sherlock
 * Holmes" names its first file "BY", the line between the title and the author), and every mark kept in that file was
 * filed under chapter "BY".
 */
internal fun isEpubChapterName(title: String?): Boolean {
    val words = title.orEmpty().lowercase(Locale.ROOT).split(NOT_WORD).filter(String::isNotEmpty)
    return words.isNotEmpty() && !words.all { it in SMALL_WORDS }
}

/**
 * The contents with each title that names no chapter ([isEpubChapterName]) swapped for the chapter's own heading: the
 * next heading in its file at the level of the heading the title was taken from ("BY" is an h3 of the title page; the
 * next h3 is "ADVENTURE I. A SCANDAL IN BOHEMIA"). A title stays as it is when its file has no such heading, or when
 * another entry already has that name.
 */
internal suspend fun Publication.withChapterNames(entries: List<EpubTocEntry>): List<EpubTocEntry> {
    if (entries.all { isEpubChapterName(it.title) }) return entries
    val taken = entries.mapTo(HashSet()) { it.title.headingKey() }
    return entries.map { entry ->
        if (isEpubChapterName(entry.title)) {
            entry
        } else {
            headingAfterTitle(entry)?.takeIf { it.headingKey() !in taken }?.let { entry.copy(title = it) } ?: entry
        }
    }
}

private suspend fun Publication.headingAfterTitle(entry: EpubTocEntry): String? = runSuspendCatching {
    val url = (locatorFromLink(entry.link)?.href ?: entry.link.url()).removeFragment()
    val isHtml = entry.link.mediaType?.matches(MediaType.HTML) == true ||
        entry.href.endsWith(".html", ignoreCase = true) || entry.href.endsWith(".htm", ignoreCase = true)
    get(url)?.use { resource -> resource.read().getOrNull() }?.let { bytes -> epubHeadingAfter(bytes, isHtml, entry.title) }
}.getOrNull()

/**
 * In a chapter's file ([bytes]; [isHtml] for an HTML, not XHTML, file): the first heading after the one that reads
 * [title], at its level, that names a chapter. Null when no heading reads [title] or none after it does.
 */
internal fun epubHeadingAfter(bytes: ByteArray, isHtml: Boolean, title: String): String? {
    val parser = if (isHtml) Parser.htmlParser() else Parser.xmlParser()
    val headings = Jsoup.parse(ByteArrayInputStream(bytes), null, "", parser).allElements.filter { it.headingLevel() != null }
    val key = title.headingKey()
    val from = headings.indexOfFirst { it.text().headingKey() == key }
    if (from < 0) return null
    val level = headings[from].headingLevel()
    return headings.drop(from + 1)
        .filter { it.headingLevel() == level }
        .map { it.text().tidy() }
        .firstOrNull(::isEpubChapterName)
}

// 1 to 6 for h1 to h6 (a prefixed "xhtml:h3" too), else null.
private fun Element.headingLevel(): Int? {
    val name = tagName().substringAfter(':').lowercase(Locale.ROOT)
    return if (name.length == 2 && name[0] == 'h' && name[1] in '1'..'6') name[1] - '0' else null
}

private fun String.tidy(): String = replace(SPACES, " ").trim()

private fun String.headingKey(): String = tidy().lowercase(Locale.ROOT)

private val SPACES = Regex("[\\s\\u00A0]+")
private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

// Words a title page's lines are made of ("by", "and"), never a chapter's whole name.
private val SMALL_WORDS = setOf("by", "and", "of", "the", "to", "in", "on", "at", "for", "from", "with", "or", "as")
