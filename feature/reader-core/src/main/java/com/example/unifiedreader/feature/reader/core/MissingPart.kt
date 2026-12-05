package com.example.unifiedreader.feature.reader.core

/**
 * What an unfinished download left out of a book file. A download program (a browser, a torrent client) makes the
 * file its full size first and fills it in as the parts come, so the parts that never came are zeros; or it stops,
 * and the file is cut short.
 */
enum class MissingPart(val words: String) {
    /** Its first 64 KB are all zero. */
    Start("its start is empty"),

    /** Its last 64 KB are all zero. */
    End("its end is empty"),

    /** A ZIP (CBZ, EPUB) that stops before the directory every ZIP ends with. */
    CutShort("its end is missing"),
}

/** What the reader (and Katana Desk, in the same words) says of [fileName] when [part] of it is missing. */
fun unfinishedDownloadWords(fileName: String, part: MissingPart): String =
    "$fileName looks like an unfinished download: ${part.words}. Download it again."

/** The bytes looked at from a file's start. */
const val UNFINISHED_HEAD_BYTES: Int = 64 * 1024

/** The bytes looked at from a file's end: a ZIP's end record is in its last 22, or up to 64 KB before them. */
const val UNFINISHED_TAIL_BYTES: Int = 64 * 1024 + 22

/**
 * What a book file's first bytes ([head], up to [UNFINISHED_HEAD_BYTES]) and last bytes ([tail], up to
 * [UNFINISHED_TAIL_BYTES]) say a download left out; null when they look like a whole file's. Only asked once a
 * book has failed to open: zeros inside a whole book are fine.
 */
fun unfinishedDownloadPart(head: ByteArray, tail: ByteArray): MissingPart? = when {
    head.isEmpty() -> null
    head.all { it == ZERO } -> MissingPart.Start
    tail.isNotEmpty() && tail.all { it == ZERO } -> MissingPart.End
    head.startsWith(ZIP_LOCAL_FILE) && !tail.contains(ZIP_END_RECORD) -> MissingPart.CutShort
    else -> null
}

private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
    size >= prefix.size && prefix.indices.all { index -> this[index] == prefix[index] }

private fun ByteArray.contains(part: ByteArray): Boolean =
    (0..size - part.size).any { start -> part.indices.all { index -> this[start + index] == part[index] } }

private const val ZERO: Byte = 0
private val ZIP_LOCAL_FILE = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
private val ZIP_END_RECORD = byteArrayOf(0x50, 0x4B, 0x05, 0x06)
