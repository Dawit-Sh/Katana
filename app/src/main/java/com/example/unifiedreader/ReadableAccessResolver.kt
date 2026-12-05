package com.example.unifiedreader

import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.model.isBookReaderFormat
import com.example.unifiedreader.core.model.isComicReaderFormat
import javax.inject.Inject

sealed interface ReadableAccessDecision {
    data object LocalFile : ReadableAccessDecision
    data object DownloadedRemoteFile : ReadableAccessDecision
    data object PrepareRemoteFile : ReadableAccessDecision
    data object RemoteStream : ReadableAccessDecision
    data class BlockedRemoteUnavailable(
        val sourceType: SourceType,
    ) : ReadableAccessDecision
}

class ReadableAccessResolver @Inject constructor(
    private val remoteItemLocalAvailability: RemoteItemLocalAvailability,
    private val remoteSourceConnectivityPolicy: RemoteSourceConnectivityPolicy,
    // Which Katana Desk books open as streams: those the paired desk serves by range or a page at a time.
    private val katanaDeskStreams: KatanaDeskStreams? = null,
) {
    fun resolve(
        item: ReadableItem,
    ): ReadableAccessDecision {
        if (item.sourceType == SourceType.LOCAL) {
            return ReadableAccessDecision.LocalFile
        }
        if (remoteItemLocalAvailability.hasStoredDocument(item)) {
            return ReadableAccessDecision.DownloadedRemoteFile
        }
        if (!remoteSourceConnectivityPolicy.canAttemptReaderContent(item.sourceType)) {
            return ReadableAccessDecision.BlockedRemoteUnavailable(item.sourceType)
        }
        if (item.canOpenRemoteStream(katanaDeskStreams)) {
            return ReadableAccessDecision.RemoteStream
        }
        if (remoteItemLocalAvailability.canStoreDocument(item)) {
            return ReadableAccessDecision.PrepareRemoteFile
        }
        return ReadableAccessDecision.PrepareRemoteFile
    }
}

private fun ReadableItem.canOpenRemoteStream(katanaDeskStreams: KatanaDeskStreams?): Boolean = when (sourceType) {
    SourceType.GRIMMORY -> format.isBookReaderFormat()
    SourceType.KAVITA,
    SourceType.STUMP -> format.isComicReaderFormat()
    // EPUB and PDF by range, comics and DjVu a page at a time; the rest (MOBI and the like) is downloaded to open.
    SourceType.KATANA_DESK -> katanaDeskStreams?.canStream(this) == true
    SourceType.LOCAL -> true
}
