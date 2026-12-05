package com.example.unifiedreader

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.io.FileNotFoundException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.runBlocking

/**
 * A desk PDF as a file the PDF reader opens like any other (PdfRenderer and PDFium take a file descriptor): Android
 * hands it a descriptor whose reads come here ([StorageManager.openProxyFileDescriptor]) and become range reads through
 * the kept blocks, so the reader reads only the parts of the file it draws. Its length is asked of the desk when it
 * opens (an IOException then reads as the desk not answering); a read that still fails after the other address and a
 * second try is an I/O error to the reader, and counted, so the page it was drawing isn't shown as drawn.
 */
class KatanaDeskStreamProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Katana Desk books are read only.")
        val appContext = requireNotNull(context).applicationContext
        val streams = EntryPointAccessors.fromApplication(appContext, KatanaDeskStreamEntryPoint::class.java).katanaDeskStreams()
        // A desk that doesn't answer is an IOException, which the reader shows as the desk not answering.
        val reader = runBlocking { streams.openBytes(uri) }
        val thread = HandlerThread("katana-desk-pdf").apply { start() }
        val storage = appContext.getSystemService(Context.STORAGE_SERVICE) as StorageManager
        return storage.openProxyFileDescriptor(
            ParcelFileDescriptor.MODE_READ_ONLY,
            object : ProxyFileDescriptorCallback() {
                override fun onGetSize(): Long = reader.fileLength

                override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
                    val bytes = try {
                        runBlocking { reader.read(offset, size) }
                    } catch (error: CancellationException) {
                        throw ErrnoException("read", OsConstants.EINTR)
                    } catch (error: Throwable) {
                        streams.recordFailure(uri)
                        Log.w(LOG_TAG, "Couldn't read $size bytes at $offset of $uri.", error)
                        throw ErrnoException("read", OsConstants.EIO)
                    }
                    System.arraycopy(bytes, 0, data, 0, bytes.size)
                    return bytes.size
                }

                override fun onRelease() {
                    thread.quitSafely()
                }
            },
            Handler(thread.looper),
        )
    }

    override fun getType(uri: Uri): String? = when (uri.lastPathSegment) {
        "pdf" -> "application/pdf"
        "epub" -> "application/epub+zip"
        "djvu" -> "image/vnd.djvu"
        else -> null
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply {
        addRow(arrayOf<Any>("${uri.pathSegments.getOrNull(2).orEmpty()}.${uri.lastPathSegment.orEmpty()}"))
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    private companion object {
        const val LOG_TAG = "KatanaDeskStream"
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface KatanaDeskStreamEntryPoint {
    fun katanaDeskStreams(): KatanaDeskStreams
}

/** The authority of [KatanaDeskStreamProvider] in this build (the test build's id is its own). */
internal fun katanaDeskStreamAuthority(context: Context): String = "${context.packageName}$KATANA_DESK_STREAM_AUTHORITY_SUFFIX"

private const val KATANA_DESK_STREAM_AUTHORITY_SUFFIX = ".katanadesk"
