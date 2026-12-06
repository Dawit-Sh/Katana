package com.example.unifiedreader.core.model

enum class SourceType {
    KAVITA,
    STUMP,
    GRIMMORY,
    LOCAL,

    /** The whole library Katana Desk on the PC serves (its protocol-2 routes), beside the books brought here. */
    KATANA_DESK,
}

enum class FormatType {
    CBZ,
    CBR,

    /** A comic in a 7-Zip archive (`.cb7`, `.7z`). */
    CB7,

    /** A comic in a tar archive (`.cbt`, `.tar`). */
    CBT,
    PDF,
    EPUB,

    /** Mobipocket (MOBI 6, or a MOBI holding a KF8 book too). Read as an EPUB Katana makes from it. */
    MOBI,

    /** Kindle's AZW: MOBI 6 or KF8 inside. Read as an EPUB Katana makes from it. */
    AZW,

    /** Kindle's KF8. Read as an EPUB Katana makes from it. */
    AZW3,

    /** FictionBook 2 (plain or zipped). Read as an EPUB Katana makes from it. */
    FB2,

    /** DjVu scans, read page by page like a PDF. */
    DJVU,
}

enum class ReadableItemKind {
    BOOK,
    COMIC,
}

enum class LocatorType {
    PAGE,
    CFI,
    PERCENT,
}

enum class SyncState {
    CLEAN,
    DIRTY,
    SYNCING,
    FAILED,

    /**
     * Kept on this device only: no upload picks it up and no server refresh replaces it. A journal
     * entry or reading session the reader kept for a book its server no longer has.
     */
    LOCAL_ONLY,
}

data class Library(
    val id: String,
    val sourceType: SourceType,
    val title: String,
    val remoteId: String? = null,
    val contentType: LibraryContentType = LibraryContentType.UNKNOWN,
)

enum class LibraryContentType {
    BOOKS,
    COMICS,
    UNKNOWN,
}

data class ReadableItem(
    val id: String,
    val sourceType: SourceType,
    val libraryId: String,
    val remoteId: String? = null,
    val isLocalImport: Boolean = false,
    val remoteFileId: String? = null,
    val remoteFileType: String? = null,
    /** The server file's size in KB, rounded down (Grimmory's books): a local file that is the same file has it too. */
    val remoteFileSizeKb: Long? = null,
    val title: String,
    val format: FormatType,
    val kind: ReadableItemKind = format.defaultReadableItemKind(),
    val pageCount: Int? = null,
    val coverUrl: String? = null,
    val seriesCoverUrl: String? = null,
    val description: String? = null,
    val addedAtEpochMillis: Long? = null,
    /** The year it came out, as its server records it. */
    val publishedYear: Int? = null,
    val issueCount: Int? = null,
    val bookMetadata: BookMetadata? = null,
    val comicMetadata: ComicMetadata? = null,
) {
    // facetMetadata(), worked out once per book: the library's filters and facets ask for it many
    // times per book on every recompute (on the main thread for most servers). Not part of
    // equals, hashCode or copy; it depends only on the metadata above, which never changes.
    internal val facetMetadataOnce: ReadableItemFacetMetadata by lazy(LazyThreadSafetyMode.PUBLICATION) {
        computeFacetMetadata()
    }

    // What the library's search compares with, normalized once per book (applyLibrarySearch). Every
    // key typed used to normalize every field of every book again: 2+ s a key on a 25,000-book
    // library. Same rules as above: not part of equals, hashCode or copy.
    internal val librarySearchFieldsOnce: LibrarySearchFields by lazy(LazyThreadSafetyMode.PUBLICATION) {
        computeLibrarySearchFields()
    }
}

data class ReadingProgress(
    val itemId: String,
    val locatorType: LocatorType,
    val page: Int? = null,
    val cfi: String? = null,
    val percent: Double? = null,
    val isFinished: Boolean = false,
    val syncState: SyncState = SyncState.CLEAN,
    val updatedAtEpochMillis: Long? = null,
)

fun ReadableItem.libraryPrimaryText(): String = when (kind) {
    ReadableItemKind.BOOK -> title
    ReadableItemKind.COMIC -> comicMetadata?.series?.takeIf(String::isNotBlank) ?: title
}

fun ReadableItem.librarySecondaryText(): String? = when (kind) {
    // A file without an author often has its own name there: the title again is no author line.
    ReadableItemKind.BOOK -> bookMetadata?.primaryAuthor()
        ?.takeIf(String::isNotBlank)
        ?.takeUnless { author -> author.trim().equals(title.trim(), ignoreCase = true) }
    ReadableItemKind.COMIC -> {
        val metadata = comicMetadata ?: return null
        // A Kavita volume's generated "Chapter v1" reads "Volume 1".
        val issueTitle = metadata.ownIssueTitle() ?: metadata.volumeNumber()?.let(::comicVolumeLabel) ?: return null
        if (issueTitle == libraryPrimaryText()) null else issueTitle
    }
}

fun ReadableItem.libraryDisplayLabel(): String = when (kind) {
    ReadableItemKind.BOOK -> title
    ReadableItemKind.COMIC -> listOfNotNull(
        libraryPrimaryText().takeIf(String::isNotBlank),
        librarySecondaryText(),
    ).distinct().joinToString(": ").ifBlank { title }
}

private fun FormatType.defaultReadableItemKind(): ReadableItemKind =
    if (isComicReaderFormat()) ReadableItemKind.COMIC else ReadableItemKind.BOOK

fun SourceType.remoteLibraryId(
    remoteId: String,
): String = "${name.lowercase()}:library:$remoteId"

fun SourceType.remoteItemId(
    remoteId: String,
): String = "${name.lowercase()}:item:$remoteId"

/** The server behind an id [remoteItemId] made ("grimmory:item:12" is Grimmory's), or null. */
fun remoteItemSourceType(
    itemId: String,
): SourceType? = SourceType.entries.firstOrNull { sourceType ->
    itemId.startsWith("${sourceType.name.lowercase()}:item:")
}

fun kavitaSeriesContainerId(
    seriesKey: String,
): String = "kavita:series:$seriesKey"

fun stumpSeriesContainerId(
    seriesKey: String,
): String = "stump:series:$seriesKey"

fun ReadableItem.isKavitaSeriesContainer(): Boolean =
    sourceType == SourceType.KAVITA && id.startsWith("kavita:series:")

fun ReadableItem.isStumpSeriesContainer(): Boolean =
    sourceType == SourceType.STUMP && id.startsWith("stump:series:")

fun ReadableItem.supportsManualReadStatusAction(): Boolean = when (sourceType) {
    SourceType.KAVITA -> !isKavitaSeriesContainer()
    // Stump completion/unread mutations are still unreliable for direct user-triggered actions.
    // Keep the workaround source-scoped so we can re-enable this once the Stump path matures.
    SourceType.STUMP -> false
    SourceType.GRIMMORY -> true
    // Nothing to tell a server: the status only changes on this device.
    SourceType.LOCAL -> true
    // The desk takes a status as Grimmory does (POST /api/v1/books/status).
    SourceType.KATANA_DESK -> true
}

fun ReadableItem.kavitaSeriesGroupKey(): String? {
    if (sourceType != SourceType.KAVITA || kind != ReadableItemKind.COMIC || isKavitaSeriesContainer()) {
        return null
    }
    val seriesKey = remoteFileType?.takeIf(String::isNotBlank)
        ?: comicMetadata?.series?.takeIf(String::isNotBlank)
        ?: title.takeIf(String::isNotBlank)
        ?: return null
    return "$libraryId::$seriesKey"
}

fun ReadableItem.stumpSeriesGroupKey(): String? {
    if (sourceType != SourceType.STUMP || kind != ReadableItemKind.COMIC || isStumpSeriesContainer()) {
        return null
    }
    val seriesKey = remoteFileType?.takeIf(String::isNotBlank)
        ?: comicMetadata?.series?.takeIf(String::isNotBlank)
        ?: title.takeIf(String::isNotBlank)
        ?: return null
    return "$libraryId::$seriesKey"
}

fun ReadableItem.comicSeriesPreferenceKey(): String? {
    if (kind != ReadableItemKind.COMIC) return null
    return when (sourceType) {
        SourceType.KAVITA -> {
            when {
                isKavitaSeriesContainer() -> remoteId?.takeIf(String::isNotBlank)
                else -> kavitaSeriesGroupKey()
            }
        }

        SourceType.STUMP -> {
            when {
                isStumpSeriesContainer() -> remoteId?.takeIf(String::isNotBlank)
                else -> stumpSeriesGroupKey()
            }
        }

        SourceType.GRIMMORY,
        SourceType.LOCAL,
        SourceType.KATANA_DESK -> null
    }
}

fun ReadableItem.belongsToKavitaSeries(
    seriesKey: String,
): Boolean = kavitaSeriesGroupKey() == seriesKey

fun ReadableItem.kavitaCatalogSeriesKey(): String? {
    if (sourceType != SourceType.KAVITA) return null
    if (isKavitaSeriesContainer()) return remoteId?.takeIf(String::isNotBlank)
    val seriesId = remoteFileType?.takeIf(String::isNotBlank) ?: return null
    return "$libraryId::$seriesId"
}

fun ReadableItem.belongsToStumpSeries(
    seriesKey: String,
): Boolean = stumpSeriesGroupKey() == seriesKey

fun buildKavitaSeriesContainer(
    seriesKey: String,
    issues: List<ReadableItem>,
): ReadableItem {
    val firstIssue = issues.first()
    val aggregatedMetadata = issues.aggregateFacetMetadata()
    val seriesTitle = issues.firstNotNullOfOrNull { issue ->
        issue.comicMetadata?.series?.takeIf(String::isNotBlank)
    } ?: firstIssue.title
    val issueCount = issues.size
    return ReadableItem(
        id = kavitaSeriesContainerId(seriesKey),
        sourceType = SourceType.KAVITA,
        libraryId = firstIssue.libraryId,
        remoteId = seriesKey,
        title = seriesTitle,
        format = firstIssue.format,
        kind = ReadableItemKind.COMIC,
        coverUrl = firstIssue.kavitaSeriesCoverUrl() ?: firstIssue.coverUrl,
        description = issues.firstNotNullOfOrNull { issue ->
            issue.description?.takeIf(String::isNotBlank)
        },
        addedAtEpochMillis = issues.mapNotNull(ReadableItem::addedAtEpochMillis).maxOrNull(),
        // A series came out when its first issue did.
        publishedYear = issues.mapNotNull(ReadableItem::publishedYear).minOrNull(),
        issueCount = issueCount,
        comicMetadata = ComicMetadata(
            series = seriesTitle,
            issueTitle = if (issueCount == 1) "1 issue" else "$issueCount issues",
            publishers = aggregatedMetadata.publishers,
            genres = aggregatedMetadata.genres,
            tags = aggregatedMetadata.tags,
            languages = aggregatedMetadata.languages,
            locations = aggregatedMetadata.locations,
        ),
    )
}

fun buildStumpSeriesContainer(
    seriesKey: String,
    issues: List<ReadableItem>,
): ReadableItem {
    val firstIssue = issues.first()
    val aggregatedMetadata = issues.aggregateFacetMetadata()
    val seriesTitle = issues.firstNotNullOfOrNull { issue ->
        issue.comicMetadata?.series?.takeIf(String::isNotBlank)
    } ?: firstIssue.title
    val issueCount = issues.size
    return ReadableItem(
        id = stumpSeriesContainerId(seriesKey),
        sourceType = SourceType.STUMP,
        libraryId = firstIssue.libraryId,
        remoteId = seriesKey,
        remoteFileId = firstIssue.remoteFileType,
        title = seriesTitle,
        format = firstIssue.format,
        kind = ReadableItemKind.COMIC,
        coverUrl = firstIssue.seriesCoverUrl?.takeIf(String::isNotBlank),
        description = issues.firstNotNullOfOrNull { issue ->
            issue.description?.takeIf(String::isNotBlank)
        },
        addedAtEpochMillis = issues.mapNotNull(ReadableItem::addedAtEpochMillis).maxOrNull(),
        // A series came out when its first issue did.
        publishedYear = issues.mapNotNull(ReadableItem::publishedYear).minOrNull(),
        issueCount = issueCount,
        comicMetadata = ComicMetadata(
            series = seriesTitle,
            issueTitle = if (issueCount == 1) "1 issue" else "$issueCount issues",
            publishers = aggregatedMetadata.publishers,
            genres = aggregatedMetadata.genres,
            tags = aggregatedMetadata.tags,
            languages = aggregatedMetadata.languages,
        ),
    )
}

private fun ReadableItem.kavitaSeriesCoverUrl(): String? {
    val seriesId = remoteFileType?.takeIf(String::isNotBlank) ?: return null
    val existingCoverUrl = coverUrl?.takeIf(String::isNotBlank) ?: return null
    val baseUrl = existingCoverUrl.substringBefore("/api/Image/", missingDelimiterValue = "")
        .takeIf(String::isNotBlank)
        ?: return null
    val apiKey = existingCoverUrl.substringAfter("apiKey=", missingDelimiterValue = "")
        .substringBefore('&')
        .takeIf(String::isNotBlank)
    return buildString {
        append(baseUrl.trimEnd('/'))
        append("/api/Image/series-cover?seriesId=")
        append(seriesId)
        apiKey?.let { key ->
            append("&apiKey=")
            append(key)
        }
    }
}
