package com.example.unifiedreader.feature.reader.core

import android.net.Uri

/**
 * Server books a reader opens as they are read rather than downloaded whole first (Katana Desk's): the document
 * Uri the reader is handed names one. For any other Uri every answer is null or nothing, and the reader reads the
 * file as it always has.
 */
interface StreamedBooks {
    /** Whether [documentUri] is a streamed book's. */
    fun isStreamed(documentUri: Uri): Boolean = false

    /** The bytes behind [documentUri], read a range at a time (an EPUB); null for a file read as a file. */
    fun bytes(documentUri: Uri): StreamedBookBytes? = null

    /** The pages behind [documentUri] when the server draws them (a DjVu book); null for a file read as a file. */
    fun pages(documentUri: Uri): StreamedBookPages? = null

    /**
     * How many reads of [documentUri] have failed so far. A page drawn while this went up may be missing what
     * couldn't be read, so it isn't shown as drawn.
     */
    fun readFailures(documentUri: Uri): Int = 0

    /** The server's own words for the last read of [documentUri] that failed, when it answered with some; null otherwise. */
    fun lastProblem(documentUri: Uri): String? = null
}

/** A book's bytes as its server sends them, by range. Each call throws an IOException when the server can't be reached. */
interface StreamedBookBytes {
    /** The file's length. */
    suspend fun length(): Long

    /** [size] bytes from [offset]: fewer only at the end of the file. */
    suspend fun read(offset: Long, size: Int): ByteArray
}

/** A scanned book its server draws a page at a time. Each call throws an IOException when the server can't be reached. */
interface StreamedBookPages {
    /** The book's page count. */
    suspend fun pageCount(): Int

    /** Page [pageIndex]'s width over its height, as the server measured it; null when it didn't. */
    suspend fun pageAspect(pageIndex: Int): Float?

    /** Page [pageIndex] as an image file (PNG or JPEG) about [widthPx] wide. */
    suspend fun pageImage(pageIndex: Int, widthPx: Int): ByteArray
}
