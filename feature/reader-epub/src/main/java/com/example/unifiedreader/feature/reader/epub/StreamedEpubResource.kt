package com.example.unifiedreader.feature.reader.epub

import com.example.unifiedreader.feature.reader.core.StreamedBookBytes
import kotlin.coroutines.cancellation.CancellationException
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.data.ReadError
import org.readium.r2.shared.util.http.HttpError
import org.readium.r2.shared.util.resource.Resource

/**
 * An EPUB its server sends by range, as Readium reads a file: Readium opens the zip from its directory at the end,
 * then reads each chapter's bytes as the chapter is shown, so nothing waits for the whole book. A read the server
 * couldn't answer is an access error to Readium, kept in [failure] so the reader can say the server didn't answer.
 */
internal class StreamedEpubResource(
    private val bytes: StreamedBookBytes,
) : Resource {
    /** The last read that failed, if one did. */
    @Volatile
    var failure: Throwable? = null
        private set

    override val sourceUrl: AbsoluteUrl? = null

    override suspend fun properties(): Try<Resource.Properties, ReadError> = Try.success(Resource.Properties())

    override suspend fun length(): Try<Long, ReadError> = attempt { bytes.length() }

    override suspend fun read(range: LongRange?): Try<ByteArray, ReadError> = attempt {
        val length = bytes.length()
        val start = (range?.first ?: 0L).coerceAtLeast(0L)
        val endExclusive = ((range?.last ?: (length - 1)) + 1).coerceAtMost(length)
        if (start >= endExclusive) ByteArray(0) else bytes.read(start, (endExclusive - start).toInt())
    }

    override fun close() = Unit

    private suspend fun <T> attempt(block: suspend () -> T): Try<T, ReadError> = try {
        Try.success(block())
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        failure = error
        Try.failure(ReadError.Access(HttpError.IO(error)))
    }
}
