package com.example.unifiedreader

import com.example.unifiedreader.core.model.FormatType
import com.example.unifiedreader.core.model.Library
import com.example.unifiedreader.core.model.LibraryFileLocation
import com.example.unifiedreader.core.model.LibraryFilterFacets
import com.example.unifiedreader.core.model.LibraryFilterPanel
import com.example.unifiedreader.core.model.LibraryFilterState
import com.example.unifiedreader.core.model.LibrarySortMode
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.model.SourceConnectivityState
import com.example.unifiedreader.core.model.belongsToKavitaSeries
import com.example.unifiedreader.core.model.belongsToStumpSeries
import com.example.unifiedreader.core.model.kavitaSeriesContainerId
import com.example.unifiedreader.core.model.kavitaSeriesGroupKey
import com.example.unifiedreader.core.model.resolveLibraryFilterPanels
import com.example.unifiedreader.core.model.stumpSeriesContainerId
import com.example.unifiedreader.core.model.stumpSeriesGroupKey
import com.example.unifiedreader.feature.library.ItemProgressSummary
import com.example.unifiedreader.feature.library.LibraryRatingBadgeState
import com.example.unifiedreader.feature.library.RemoteDownloadActionAvailability
import com.example.unifiedreader.feature.library.defaultLibraryGridCellSizeDp
import com.example.unifiedreader.feature.library.shelves.LibraryShelvesState
import com.example.unifiedreader.journal.JournalSnapshot
import com.example.unifiedreader.feature.reader.preferences.ComicReaderModePreferences
import com.example.unifiedreader.feature.reader.preferences.ComicReadingDirectionPreferences
import com.example.unifiedreader.feature.library.defaultLibrarySortMode
import com.example.unifiedreader.feature.reader.core.ReaderOpenMode
import com.example.unifiedreader.feature.settings.RemoteSourceConnectionUiState
import com.example.unifiedreader.feature.settings.ThemeMode

internal data class AppCatalogSnapshot(
    val libraries: List<Library>,
    val catalogItems: List<ReadableItem>,
    val items: List<ReadableItem>,
    val downloadedRemoteItemIds: Set<String>,
    val locallyAvailableRemoteItemIds: Set<String>,
    val includesRemoteItemLocalState: Boolean,
    val remoteItemLocalStateKnownSourceLibraryScopeIds: Set<String>,
    val progressByItemId: Map<String, ItemProgressSummary>,
    val hydratedSources: Set<SourceType>,
    val themeMode: ThemeMode,
)

enum class TopLevelDestination {
    /** The first screen: what you're reading and how much, PC and phone together (feature:home). */
    Home,
    Library,
    Lists,

    /** Every book's highlights, bookmarks and saved words (feature:annotations). */
    Bookmarks,

    /** Every saved word, with the sentence it was met in (feature:annotations). */
    MyWords,
    Journal,
    Settings,

    /** His cards: the phone's highlights and notes with Katana Desk's, one card each (feature:home NotesScreen). */
    Notes,
}

data class AppReaderCompletionState(
    val itemId: String,
    val nextItemId: String?,
)

/**
 * A book about to open whose server place is behind this device's ([offer]): it opens once you pick
 * stay or go. [item], [selectedReaderItem] and [openMode] are how it was being opened.
 */
data class AppProgressOfferPrompt(
    val item: ReadableItem,
    val selectedReaderItem: ReadableItem?,
    val openMode: ReaderOpenMode,
    val offer: BackwardProgressOffer,
)

/**
 * The list a book was opened from, in [itemIds]' order: while it holds the open book, Read next
 * follows the list instead of the series. Opening a book from anywhere else clears it.
 */
data class AppReaderListContext(
    val listId: String,
    val title: String,
    val itemIds: List<String>,
)

data class AppUiState(
    val topLevel: TopLevelDestination = TopLevelDestination.Library,
    val sourceOrder: List<SourceType> = SourceType.entries.toList(),
    /** The servers connected when the app last knew; see [SourceNavigationState.lastConnectedSources]. */
    val lastConnectedSources: Set<SourceType>? = null,
    val selectedSource: SourceType = SourceType.KAVITA,
    val selectedItemId: String? = null,
    val activeReader: FormatType? = null,
    val selectedReaderOpenMode: ReaderOpenMode = ReaderOpenMode.Default,
    val libraries: List<Library> = emptyList(),
    val items: List<ReadableItem> = emptyList(),
    val selectedReaderItem: ReadableItem? = null,
    val libraryFiltersBySource: Map<SourceType, LibraryFilterState> = emptyMap(),
    val librarySearchQueriesBySource: Map<SourceType, String> = emptyMap(),
    val librarySortsBySource: Map<SourceType, LibrarySortMode> = emptyMap(),
    val libraryFilterPanelsBySource: Map<SourceType, List<LibraryFilterPanel>> = emptyMap(),
    val libraryGridCellSizeDp: Int = defaultLibraryGridCellSizeDp,
    val libraryFadeReadItems: Boolean = false,
    val libraryCoverAsPrinted: Boolean = false,
    val progressByItemId: Map<String, ItemProgressSummary> = emptyMap(),
    val downloadedRemoteItemIds: Set<String> = emptySet(),
    val locallyAvailableRemoteItemIds: Set<String> = emptySet(),
    val remoteItemLocalStateItemIds: Set<String> = emptySet(),
    val remoteItemLocalAvailabilityScopeIds: Set<String> = emptySet(),
    val remoteItemLocalStateKnownSourceLibraryScopeIds: Set<String> = emptySet(),
    val isRemoteItemLocalStateKnown: Boolean = false,
    val isRemoteItemLocalStateRefreshing: Boolean = false,
    val downloadingRemoteItemIds: Set<String> = emptySet(),
    val hydratedSources: Set<SourceType> = emptySet(),
    val themeMode: ThemeMode = ThemeMode.SystemDynamic,
    val comicReadingDirectionPreferences: ComicReadingDirectionPreferences = ComicReadingDirectionPreferences(),
    val comicReaderModePreferences: ComicReaderModePreferences = ComicReaderModePreferences(),
    val kavitaConnection: RemoteSourceConnectionUiState = RemoteSourceConnectionUiState(SourceType.KAVITA),
    val stumpConnection: RemoteSourceConnectionUiState = RemoteSourceConnectionUiState(SourceType.STUMP),
    val grimmoryConnection: RemoteSourceConnectionUiState = RemoteSourceConnectionUiState(SourceType.GRIMMORY),
    // The desk's whole library; paired in Settings' Katana Desk row, so it has no sign-in form of its own.
    val katanaDeskConnection: RemoteSourceConnectionUiState = RemoteSourceConnectionUiState(SourceType.KATANA_DESK),
    val selectedKavitaSeriesKey: String? = null,
    val selectedStumpSeriesKey: String? = null,
    val sourceItems: List<ReadableItem> = emptyList(),
    val selectedLibraryFilterFacets: LibraryFilterFacets = LibraryFilterFacets(),
    val selectedSourceLibraryTitlesById: Map<String, String> = emptyMap(),
    val displayProgressByItemId: Map<String, ItemProgressSummary> = emptyMap(),
    val displayRatingByItemId: Map<String, LibraryRatingBadgeState> = emptyMap(),
    val displayPageCountByItemId: Map<String, Int> = emptyMap(),
    val remoteDownloadActionAvailability: RemoteDownloadActionAvailability = RemoteDownloadActionAvailability(),
    // The badge maps above are a full compute's (download availability included); see LibraryDerivedState.hasAllBadges.
    val libraryHasAllBadges: Boolean = false,
    val visibleItems: List<ReadableItem> = emptyList(),
    val libraryBrowseContextKey: String = "",
    // Ordered item ids restored from the last-rendered cold-start view, per source. Applied only
    // while the source is not yet hydrated so the grid renders in the saved order without a
    // reshuffle; it stops being used automatically once the full catalog hydrates.
    val coldStartOrderedItemIdsBySource: Map<SourceType, List<String>> = emptyMap(),
    val libraryScrollToTopRequest: Long = 0L,
    val libraryShelvesState: LibraryShelvesState = LibraryShelvesState(),
    val journalSnapshot: JournalSnapshot = JournalSnapshot(),
    val progressSyncNotice: AppProgressSyncNotice? = null,
    val pendingRemoteSyncSummary: AppPendingRemoteSyncSummary = AppPendingRemoteSyncSummary(),
    val sourceConnectivityBySource: Map<SourceType, SourceConnectivityState> = emptyMap(),
    val readerCompletionState: AppReaderCompletionState? = null,
    val progressOfferPrompt: AppProgressOfferPrompt? = null,
    val readerListContext: AppReaderListContext? = null,
) {
    val selectedLibraryFilters: LibraryFilterState
        get() = libraryFiltersBySource[selectedSource] ?: LibraryFilterState()

    val selectedLibrarySearchQuery: String
        get() = librarySearchQueriesBySource[selectedSource].orEmpty()

    val selectedLibrarySortMode: LibrarySortMode
        get() = librarySortsBySource[selectedSource] ?: defaultLibrarySortMode

    val selectedLibraryFilterPanels: List<LibraryFilterPanel>
        get() = resolveLibraryFilterPanels(
            sourceType = selectedSource,
            preferredPanels = libraryFilterPanelsBySource[selectedSource],
        )

    val isSelectedSourceHydrated: Boolean
        get() = selectedSource in hydratedSources

    val isSelectedLibraryLocalAvailabilityPending: Boolean
        get() = selectedSource != SourceType.LOCAL &&
            LibraryFileLocation.LOCAL in selectedLibraryFilters.fileLocations &&
            !isSelectedLibraryRemoteItemLocalStateKnown

    private val isSelectedLibraryRemoteItemLocalStateKnown: Boolean
        get() {
            val requiredScopeIds = selectedLibraryRemoteItemLocalStateSourceLibraryScopeIds()
            return isRemoteItemLocalStateKnown ||
                (requiredScopeIds.isNotEmpty() &&
                    remoteItemLocalStateKnownSourceLibraryScopeIds.containsAll(requiredScopeIds))
        }

    val isSeriesBrowseActive: Boolean
        get() = when (selectedSource) {
            SourceType.KAVITA -> selectedKavitaSeriesKey != null
            SourceType.STUMP -> selectedStumpSeriesKey != null
            SourceType.GRIMMORY,
            SourceType.LOCAL,
            SourceType.KATANA_DESK -> false
        }

    val selectedItem: ReadableItem?
        get() = items.firstOrNull { it.id == selectedItemId } ?: selectedReaderItem?.takeIf { item ->
            item.id == selectedItemId
        }

    val selectedKavitaSeriesTitle: String?
        get() = selectedKavitaSeriesKey?.let { seriesKey ->
            items.firstOrNull { item -> item.belongsToKavitaSeries(seriesKey) }?.let { item ->
                item.comicMetadata?.series?.takeIf(String::isNotBlank) ?: item.title
            }
        }

    val selectedStumpSeriesTitle: String?
        get() = selectedStumpSeriesKey?.let { seriesKey ->
            items.firstOrNull { item -> item.belongsToStumpSeries(seriesKey) }?.let { item ->
                item.comicMetadata?.series?.takeIf(String::isNotBlank) ?: item.title
            }
        }

    val selectedSeriesTitle: String?
        get() = when (selectedSource) {
            SourceType.KAVITA -> selectedKavitaSeriesTitle
            SourceType.STUMP -> selectedStumpSeriesTitle
            SourceType.GRIMMORY,
            SourceType.LOCAL,
            SourceType.KATANA_DESK -> null
        }

    val selectedLibraryContextTitle: String?
        get() = selectedSeriesTitle

    val shouldShowLibraryShelves: Boolean
        get() = shouldReserveLibraryShelvesSlot &&
            (libraryShelvesState.hasContent || libraryShelvesState.isLoading)

    val shouldReserveLibraryShelvesSlot: Boolean
        get() = selectedLibrarySearchQuery.isBlank() &&
            !isSeriesBrowseActive

    val selectedSourceConnectivity: SourceConnectivityState
        get() = sourceConnectivityBySource[selectedSource] ?: SourceConnectivityState.Unknown
}

internal fun AppUiState.withRemoteItemLocalState(
    downloadedRemoteItemIds: Set<String>,
    locallyAvailableRemoteItemIds: Set<String>,
    itemIds: Set<String> = items.remoteItemLocalStateScopeItemIds(),
    availabilityScopeIds: Set<String> = items.remoteItemLocalAvailabilityScopeIds(),
    isKnown: Boolean = true,
    knownSourceLibraryScopeIds: Set<String> = if (isKnown) {
        items.remoteItemLocalStateSourceLibraryScopeIds()
    } else {
        emptySet()
    },
    isRefreshing: Boolean = false,
): AppUiState = copy(
    downloadedRemoteItemIds = downloadedRemoteItemIds,
    locallyAvailableRemoteItemIds = locallyAvailableRemoteItemIds,
    remoteItemLocalStateItemIds = itemIds,
    remoteItemLocalAvailabilityScopeIds = availabilityScopeIds,
    remoteItemLocalStateKnownSourceLibraryScopeIds = knownSourceLibraryScopeIds,
    isRemoteItemLocalStateKnown = isKnown && knownSourceLibraryScopeIds.containsAll(
        items.remoteItemLocalStateSourceLibraryScopeIds(),
    ),
    isRemoteItemLocalStateRefreshing = isRefreshing,
)

internal fun AppUiState.withRemoteItemLocalStateRefreshPending(
    itemIds: Set<String> = items.remoteItemLocalStateScopeItemIds(),
    availabilityScopeIds: Set<String> = items.remoteItemLocalAvailabilityScopeIds(),
): AppUiState {
    val hasKnownStateForScope = isRemoteItemLocalStateKnown &&
        remoteItemLocalStateItemIds == itemIds &&
        remoteItemLocalAvailabilityScopeIds == availabilityScopeIds
    val knownSourceLibraryScopeIds = if (
        remoteItemLocalStateItemIds == itemIds &&
        remoteItemLocalAvailabilityScopeIds == availabilityScopeIds
    ) {
        remoteItemLocalStateKnownSourceLibraryScopeIds.ifEmpty {
            if (isRemoteItemLocalStateKnown) {
                items.remoteItemLocalStateSourceLibraryScopeIds()
            } else {
                emptySet()
            }
        }
    } else {
        emptySet()
    }
    return copy(
        remoteItemLocalStateItemIds = itemIds,
        remoteItemLocalAvailabilityScopeIds = availabilityScopeIds,
        remoteItemLocalStateKnownSourceLibraryScopeIds = knownSourceLibraryScopeIds,
        isRemoteItemLocalStateKnown = hasKnownStateForScope &&
            knownSourceLibraryScopeIds.containsAll(items.remoteItemLocalStateSourceLibraryScopeIds()),
        isRemoteItemLocalStateRefreshing = true,
    )
}

private fun AppUiState.selectedLibraryRemoteItemLocalStateSourceLibraryScopeIds(): Set<String> {
    if (selectedSource == SourceType.LOCAL) return emptySet()
    val selectedLibraryIds = selectedLibraryFilters.libraries
    return items.asSequence()
        .filter { item -> item.sourceType == selectedSource }
        .filter { item -> selectedLibraryIds.isEmpty() || item.libraryId in selectedLibraryIds }
        .mapTo(linkedSetOf()) { item -> item.remoteItemLocalStateSourceLibraryScopeId() }
}

internal fun List<ReadableItem>.remoteItemLocalStateSourceLibraryScopeIds(): Set<String> =
    RemoteItemScopeIds.of(this).sourceLibraryScopeIds

internal fun ReadableItem.remoteItemLocalStateSourceLibraryScopeId(): String = "${sourceType.name}:$libraryId"

internal fun List<ReadableItem>.remoteItemLocalStateScopeItemIds(): Set<String> = RemoteItemScopeIds.of(this).itemIds

internal fun List<ReadableItem>.remoteItemLocalAvailabilityScopeIds(): Set<String> =
    RemoteItemScopeIds.of(this).availabilityScopeIds

/**
 * The remote-item scope sets of one list of items, each worked out once. The catalog's sets are asked
 * for again and again (every catalog update, every progress and downloads refresh, each a pass over
 * every item with a string or two per item), mostly on the main thread, so the last list's are kept.
 * Only the last list's: a catalog update replaces it, and part lists ([computeRemoteItemLocalStateScopeItemIds])
 * don't go through here.
 */
internal class RemoteItemScopeIds private constructor(
    val items: List<ReadableItem>,
) {
    val itemIds: Set<String> by lazy { items.computeRemoteItemLocalStateScopeItemIds() }
    val availabilityScopeIds: Set<String> by lazy { items.computeRemoteItemLocalAvailabilityScopeIds(itemIds) }
    val sourceLibraryScopeIds: Set<String> by lazy {
        items.asSequence()
            .filter { item -> item.sourceType != SourceType.LOCAL }
            .mapTo(linkedSetOf()) { item -> item.remoteItemLocalStateSourceLibraryScopeId() }
    }

    companion object {
        @Volatile
        private var last: RemoteItemScopeIds? = null

        fun of(items: List<ReadableItem>): RemoteItemScopeIds =
            last?.takeIf { cached -> cached.items === items } ?: RemoteItemScopeIds(items).also { last = it }
    }
}

internal fun List<ReadableItem>.computeRemoteItemLocalStateScopeItemIds(): Set<String> = buildSet {
    this@computeRemoteItemLocalStateScopeItemIds.forEach { item ->
        if (item.sourceType != SourceType.LOCAL) {
            add(item.id)
        }
    }
}

internal fun List<ReadableItem>.computeRemoteItemLocalAvailabilityScopeIds(
    itemIds: Set<String> = computeRemoteItemLocalStateScopeItemIds(),
): Set<String> = buildSet {
    addAll(itemIds)
    this@computeRemoteItemLocalAvailabilityScopeIds.forEach { item ->
        when (item.sourceType) {
            SourceType.KAVITA -> item.kavitaSeriesGroupKey()?.let(::kavitaSeriesContainerId)
            SourceType.STUMP -> item.stumpSeriesGroupKey()?.let(::stumpSeriesContainerId)
            SourceType.GRIMMORY,
            SourceType.LOCAL,
            SourceType.KATANA_DESK -> null
        }?.let(::add)
    }
}

