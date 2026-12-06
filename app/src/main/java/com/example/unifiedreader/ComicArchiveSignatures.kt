package com.example.unifiedreader

import android.content.Context
import android.net.Uri
import com.example.unifiedreader.core.model.FormatType
import java.io.File
import java.io.InputStream

/**
 * The comic format a file's first bytes ([head], [COMIC_ARCHIVE_HEAD_BYTES] are plenty) say it is, whatever its name
 * or its server calls it: "PK" a ZIP (CBZ), "Rar!" a RAR (CBR), 37 7A BC AF 27 1C a 7-Zip archive (CB7), "ustar" at
 * byte 257 a tar archive (CBT). Null when they say none of these (an old tar without "ustar", a damaged file).
 */
internal fun comicArchiveFormatOf(head: ByteArray): FormatType? = when {
    ZIP_SIGNATURES.any(head::startsWith) -> FormatType.CBZ
    head.startsWith(RAR_SIGNATURE) -> FormatType.CBR
    head.startsWith(SEVEN_ZIP_SIGNATURE) -> FormatType.CB7
    head.hasAt(TAR_MAGIC_OFFSET, TAR_MAGIC) -> FormatType.CBT
    else -> null
}

/** [comicArchiveFormatOf] this file's first bytes; null when they say no comic format, or it can't be read. */
internal fun File.comicArchiveFormat(): FormatType? =
    runCatching { inputStream().use { input -> comicArchiveFormatOf(input.readHead()) } }.getOrNull()

/** [comicArchiveFormatOf] the first bytes of the file at [uri]; null when they say no comic format, or it can't be read. */
internal fun Context.comicArchiveFormatAt(uri: Uri): FormatType? = runCatching {
    contentResolver.openInputStream(uri)?.use { input -> comicArchiveFormatOf(input.readHead()) }
}.getOrNull()

/**
 * These codecs with the one for each of [formats] first, in that order (a null, or a format no codec reads, is
 * skipped), then the others as they were.
 */
internal fun List<ComicArchiveCodec>.preferring(vararg formats: FormatType?): List<ComicArchiveCodec> {
    val first = formats.mapNotNull { format -> firstOrNull { codec -> codec.format == format } }.distinct()
    return first + filterNot { codec -> codec in first }
}

private fun InputStream.readHead(): ByteArray {
    val head = ByteArray(COMIC_ARCHIVE_HEAD_BYTES)
    var read = 0
    while (read < head.size) {
        val count = read(head, read, head.size - read)
        if (count < 0) break
        read += count
    }
    return head.copyOf(read)
}

private fun ByteArray.startsWith(prefix: ByteArray): Boolean = hasAt(0, prefix)

private fun ByteArray.hasAt(offset: Int, part: ByteArray): Boolean =
    size >= offset + part.size && part.indices.all { index -> this[offset + index] == part[index] }

/** The bytes [comicArchiveFormatOf] looks at: a tar header's first 512. */
internal const val COMIC_ARCHIVE_HEAD_BYTES = 512

// A ZIP's local file header, its end record (an empty ZIP), and a spanned ZIP's marker.
private val ZIP_SIGNATURES = listOf(
    byteArrayOf(0x50, 0x4B, 0x03, 0x04),
    byteArrayOf(0x50, 0x4B, 0x05, 0x06),
    byteArrayOf(0x50, 0x4B, 0x07, 0x08),
)

// RAR 1.5 to 4.x go on 00, RAR 5 01 00.
private val RAR_SIGNATURE = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07)
private val SEVEN_ZIP_SIGNATURE = byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C)

// POSIX ustar and pax ("ustar\0") and GNU tar ("ustar  \0") put it in the first header, after the name and its fields.
private const val TAR_MAGIC_OFFSET = 257
private val TAR_MAGIC = "ustar".toByteArray(Charsets.US_ASCII)
