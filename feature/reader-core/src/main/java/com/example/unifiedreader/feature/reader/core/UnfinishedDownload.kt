package com.example.unifiedreader.feature.reader.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.model.runSuspendCatching
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** [unfinishedDownloadPart] of this file; null when it can't be read. */
fun File.unfinishedDownloadPart(): MissingPart? = try {
    RandomAccessFile(this, "r").use { file -> file.channel.unfinishedDownloadPart() }
} catch (_: IOException) {
    null
}

/** [unfinishedDownloadPart] of the file behind [uri] (a file, or a document a provider opens as one); null when it can't tell. */
fun Context.unfinishedDownloadPart(uri: Uri): MissingPart? = try {
    if (uri.scheme == "file") uri.path?.let(::File)?.unfinishedDownloadPart() else documentUnfinishedPart(uri)
} catch (_: Exception) {
    // a provider that streams rather than opening a file (a pipe can't be read from its end), or one that's gone
    null
}

private fun Context.documentUnfinishedPart(uri: Uri): MissingPart? =
    contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
        FileInputStream(descriptor.fileDescriptor).channel.use { channel -> channel.unfinishedDownloadPart() }
    }

/** [unfinishedDownloadPart] of a book its server streams: its first and last bytes, read by range. */
suspend fun StreamedBookBytes.unfinishedDownloadPart(): MissingPart? {
    val length = length()
    if (length <= 0L) return null
    val head = read(0L, minOf(length, UNFINISHED_HEAD_BYTES.toLong()).toInt())
    val tailSize = minOf(length, UNFINISHED_TAIL_BYTES.toLong())
    val tail = read(length - tailSize, tailSize.toInt())
    return unfinishedDownloadPart(head, tail)
}

/**
 * [ReaderOpenFailure.UnfinishedDownload] when the book [item] at [uri] (read through [streamed] when its server streams
 * it, else the file on this phone) looks like an unfinished download; null when it doesn't or that can't be told.
 */
suspend fun Context.unfinishedDownloadFailure(
    item: ReadableItem,
    uri: Uri,
    streamed: StreamedBookBytes? = null,
): ReaderOpenFailure.UnfinishedDownload? = withContext(Dispatchers.IO) {
    val part = if (streamed != null) {
        runSuspendCatching { streamed.unfinishedDownloadPart() }.getOrNull()
    } else {
        unfinishedDownloadPart(uri)
    }
    part?.let { missing -> ReaderOpenFailure.UnfinishedDownload(bookFileName(item, uri), missing) }
}

/**
 * The name a reader gives [item]'s file when it speaks of it: an imported file's own name, else the book's title (a
 * server book's download is kept under a name of Katana's own).
 */
fun Context.bookFileName(item: ReadableItem, uri: Uri?): String {
    if (item.sourceType != SourceType.LOCAL || uri == null) return item.title
    return fileNameOf(uri) ?: item.title
}

/** The name of the file behind [uri] as the phone shows it (a document's display name, a file's own name), if known. */
fun Context.fileNameOf(uri: Uri): String? {
    val shown = try {
        if (uri.scheme == "file") uri.lastPathSegment else displayNameOf(uri)
    } catch (_: Exception) {
        null
    }
    return shown?.takeIf(String::isNotBlank)
}

private fun Context.displayNameOf(uri: Uri): String? =
    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }

private fun FileChannel.unfinishedDownloadPart(): MissingPart? {
    val length = size()
    if (length <= 0L) return null
    val head = readAt(0L, minOf(length, UNFINISHED_HEAD_BYTES.toLong()).toInt())
    val tailSize = minOf(length, UNFINISHED_TAIL_BYTES.toLong())
    val tail = readAt(length - tailSize, tailSize.toInt())
    return unfinishedDownloadPart(head, tail)
}

private fun FileChannel.readAt(position: Long, size: Int): ByteArray {
    val buffer = ByteBuffer.allocate(size)
    while (buffer.hasRemaining()) {
        if (read(buffer, position + buffer.position()) < 0) break
    }
    return buffer.array().copyOf(buffer.position())
}
