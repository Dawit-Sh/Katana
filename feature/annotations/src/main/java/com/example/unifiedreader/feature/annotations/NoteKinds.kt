package com.example.unifiedreader.feature.annotations

/**
 * His note kinds, as Katana Desk keeps them (setting `notes.kinds`): an id, a name and a colour (`#rrggbb`). The six
 * below are where everyone starts; he renames, recolours, adds and removes them on the Desk (a phone that isn't
 * paired keeps these). [PLAIN] (Highlight) always stays: the cards of a kind he removes become plain highlights.
 */
data class NoteKind(
    val id: String,
    val name: String,
    val color: String,
)

object NoteKinds {
    const val PLAIN = "hl"
    const val IDEA = "idea"

    val Defaults: List<NoteKind> = listOf(
        NoteKind(IDEA, "Idea", "#ff8a6b"),
        NoteKind("insp", "Inspiration", "#ffd84d"),
        NoteKind("interp", "Interpretation", "#7cc4ff"),
        NoteKind("q", "Question", "#ff9cc8"),
        NoteKind("fact", "Fact", "#8fd9a8"),
        NoteKind(PLAIN, "Highlight", "#b79cff"),
    )

    /** The kind a new card gets when none is picked: an idea when he wrote a note, else a plain highlight. */
    fun defaultFor(note: String?): String = if (note.isNullOrBlank()) PLAIN else IDEA

    /** [kind] if it is one of [kinds], else [PLAIN] (a kind removed on the Desk). */
    fun known(kind: String?, kinds: List<NoteKind> = Defaults): String =
        kind?.takeIf { id -> kinds.any { it.id == id } } ?: PLAIN
}

/** Tags as he types them ("#Stoic  #rome, ideas") to the stored list: lowercase, no '#', no repeats, in order. */
fun parseTags(text: String): List<String> =
    text.split(TAG_BREAKS)
        .map { tag -> tag.trim().trimStart('#').lowercase() }
        .filter(String::isNotEmpty)
        .distinct()

/** The stored form: space-separated. */
fun List<String>.toStoredTags(): String = joinToString(" ") { tag -> tag.trim().trimStart('#').lowercase() }.trim()

fun String.storedTagsToList(): List<String> = parseTags(this)

private val TAG_BREAKS = Regex("[\\s,]+")
