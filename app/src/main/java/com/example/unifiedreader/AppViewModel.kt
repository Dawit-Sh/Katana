package com.example.unifiedreader

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import com.example.unifiedreader.core.model.LibraryFilterState
import com.example.unifiedreader.core.model.LibraryFilterPanel
import com.example.unifiedreader.core.model.LibrarySortMode
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.model.SyncState
import com.example.unifiedreader.data.repository.JournalEntrySaveUseCase
import com.example.unifiedreader.feature.downloads.DownloadEntriesSnapshot
import com.example.unifiedreader.feature.downloads.DownloadQueueActionResult
import com.example.unifiedreader.journal.JournalItemRef
import com.example.unifiedreader.journal.JournalRepository
import com.example.unifiedreader.feature.library.LibraryCoverImageVariant
import com.example.unifiedreader.feature.library.LibraryScrollPosition
import com.example.unifiedreader.feature.navigation.SourceOrderMoveDirection
import com.example.unifiedreader.feature.reader.comics.ComicPageSource
import com.example.unifiedreader.feature.reader.comics.ComicReaderPreferencesStore
import com.example.unifiedreader.feature.reader.comics.ComicReaderProgressStore
import com.example.unifiedreader.feature.reader.core.ReaderScreenFactory
import com.example.unifiedreader.feature.reader.preferences.ComicReaderMode
import com.example.unifiedreader.feature.reader.preferences.ComicReadingDirection
import com.example.unifiedreader.feature.reader.core.ReaderSessionStore
import com.example.unifiedreader.feature.reader.core.ReaderWorkCoordinator
import com.example.unifiedreader.feature.settings.ThemeMode
import com.example.unifiedreader.ui.components.AppStartupLog
import com.example.unifiedreader.ui.components.AppToastState
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.jvm.JvmSuppressWildcards
import kotlinx.coroutines.launch

@HiltViewModel
class AppViewModel @Inject constructor(
    private val navigationController: AppNavigationController,
    private val activeRouteStore: AppActiveRouteStore,
    private val initialUiStateFactory: AppInitialUiStateFactory,
    private val libraryBrowseController: AppLibraryBrowseController,
    private val settingsController: AppSettingsController,
    private val remoteDownloadController: AppRemoteDownloadController,
    private val catalogStateCoordinator: AppCatalogStateCoordinator,
    private val libraryActionsCoordinator: AppLibraryActionsCoordinator,
    private val libraryReadStatusController: AppLibraryReadStatusController,
    private val comicReadingDirectionController: AppComicReadingDirectionController,
    private val comicReaderModeController: AppComicReaderModeController,
    private val readerCoordinator: AppReaderCoordinator,
    private val remoteSourcesCoordinator: AppRemoteSourcesCoordinator,
    private val remoteSourceConnectivityStartupCoordinator: RemoteSourceConnectivityStartupCoordinator,
    private val remoteSourceConnectivityPolicy: RemoteSourceConnectivityPolicy,
    private val appNetworkChangeCoordinator: AppNetworkChangeCoordinator,
    private val progressSyncNoticeController: AppProgressSyncNoticeController,
    private val journalEntrySaveUseCase: JournalEntrySaveUseCase,
    private val keepUploadsOnDeviceUseCase: KeepUploadsOnDeviceUseCase,
    private val journalRepository: JournalRepository,
    private val progressSyncStartupRetryCoordinator: AppProgressSyncStartupRetryCoordinator,
    private val coverPreloadController: AppCoverPreloadController,
    private val comicPageSourceCacheController: ComicPageSourceCacheController,
    val comicPageSource: ComicPageSource,
    val comicReaderProgressStore: ComicReaderProgressStore,
    val comicReaderPreferencesStore: ComicReaderPreferencesStore,
    val readerSessionStore: ReaderSessionStore,
    val readerFactories: List<@JvmSuppressWildcards ReaderScreenFactory>,
    val readerWorkCoordinator: ReaderWorkCoordinator,
    private val libraryStateRecomputeCoordinator: AppLibraryStateRecomputeCoordinator,
    private val coldStartLibraryViewCoordinator: AppColdStartLibraryViewCoordinator,
    private val libraryGridPager: LibraryGridPager,
    private val pagedWindowBadgeResolver: AppPagedWindowBadgeResolver,
    private val libraryAutoRefreshCoordinator: AppLibraryAutoRefreshCoordinator,
    private val highlightSync: HighlightSyncTriggers = HighlightSyncTriggers.None,
) : ViewModel() {
    var uiState by mutableStateOf(initialUiStateFactory.create())
        private set
    var downloadsSnapshot by mutableStateOf(DownloadEntriesSnapshot(emptyList()))
        private set
    var isDownloadsSheetVisible by mutableStateOf(false)
        private set
    /** The app's toasts; every screen and sheet shows them through `LocalAppToastState`. */
    val toasts = AppToastState()
    private var lastDownloadedAvailabilitySignature: Set<String>? = null

    init {
        AppStartupLog.mark("appViewModel.init")
        viewModelScope.launch { highlightSync.deskPlacesChanged.collect { refreshProgress() } }
        viewModelScope.launch { remoteSourceConnectivityStartupCoordinator.checkConfiguredSources() }
        remoteSourcesCoordinator.initialize(::updateUiState)
        settingsController.restoreState(updateState = ::updateUiState)
        libraryBrowseController.restoreState(updateState = ::updateUiState)
        coldStartLibraryViewCoordinator.restore(viewModelScope, uiState.selectedSource, ::updateUiState)
        // Show shelves from the DB as soon as reading progress is loaded, instead of waiting for the
        // whole catalog to hydrate into memory. (No reading progress -> no shelves anyway.)
        viewModelScope.launch {
            readerSessionStore.progressByItemIdFlow.first { progress -> progress.isNotEmpty() }
            if (!uiState.isSelectedSourceHydrated) {
                libraryStateRecomputeCoordinator.seedColdStartShelves(viewModelScope) { nextState ->
                    uiState = nextState
                    activeRouteStore.save(nextState.toActiveRouteSnapshot())
                }
            }
        }
        reopenRestoredServerBook()
        observeAppState()
        coldStartLibraryViewCoordinator.startCapture(viewModelScope, snapshotFlow { uiState })
        viewModelScope.launch { initialUiStateFactory.hydrateAfterInitialState() }
        viewModelScope.launch { libraryGridPager.rebuildGridRootsIfEmpty() }
        AppStartupLog.mark("appViewModel.init.done")
    }

    private val libraryGridPagingCache = LibraryGridPagingCache(viewModelScope, libraryGridPager)

    /** Paged library grid for [source] in [sortMode]; consumed while [LibraryPagingFeature.isPageable] holds. */
    fun libraryGridPagingData(
        source: SourceType,
        sortMode: LibrarySortMode,
        filters: LibraryFilterState,
    ): Flow<PagingData<ReadableItem>> = libraryGridPagingCache.pagingData(source, sortMode, filters)

    /**
     * Resolves the paged grid's per-card badges (read/progress, rating, download status) for the roots
     * currently on screen, from bounded sources, so they paint with the grid instead of ~1s after.
     * Reads [uiState] fresh (not a captured composition snapshot) for the current source, ratings, and
     * in-flight downloads. Only invoked on the paged path; see [AppPagedWindowBadgeResolver].
     */
    suspend fun resolvePagedWindowBadges(
        rootItems: List<ReadableItem>,
    ): com.example.unifiedreader.feature.library.LibraryWindowBadges {
        val state = uiState
        return pagedWindowBadgeResolver.resolve(
            source = state.selectedSource,
            rootItems = rootItems,
            ratingByItemId = state.journalRatingByItemId(),
            downloadingItemIds = state.downloadingRemoteItemIds,
        )
    }

    /**
     * The SQL-computed alphabet rail (present letters + their grid offsets) for a paged rail sort, so
     * the paged grid can render + jump the A–Z rail without the in-memory ordered list. Empty for the
     * rail-less sorts. Reads the current source from [uiState].
     */
    fun pagedAlphabetSections(
        sortMode: com.example.unifiedreader.core.model.LibrarySortMode,
    ): kotlinx.coroutines.flow.Flow<List<com.example.unifiedreader.core.model.LibraryAlphabetSection>> =
        libraryGridPager.alphabetSections(uiState.selectedSource, sortMode)

    fun onTopLevelSelected(destination: TopLevelDestination) {
        readerCoordinator.onTopLevelSelected(
            destination = destination,
            updateState = ::updateUiState,
        )
    }

    fun openLibrarySource(sourceType: SourceType) {
        readerCoordinator.onLibrarySourceSelected(
            sourceType = sourceType,
            updateState = ::updateUiState,
        )
    }

    fun onSourceSelected(sourceType: SourceType) {
        openLibrarySource(sourceType)
    }

    fun moveSourceUp(sourceType: SourceType) {
        navigationController.moveSource(
            currentState = uiState,
            updateState = ::updateUiState,
            scope = viewModelScope,
            sourceType = sourceType,
            direction = SourceOrderMoveDirection.Up,
        )
    }

    fun reorderSources(sourceOrder: List<SourceType>) {
        navigationController.reorderSources(
            currentState = uiState,
            updateState = ::updateUiState,
            scope = viewModelScope,
            sourceOrder = sourceOrder,
        )
    }

    fun recordConnectedSources(connectedSources: Set<SourceType>) {
        navigationController.recordConnectedSources(uiState, ::updateUiState, connectedSources)
    }

    fun moveSourceDown(sourceType: SourceType) {
        navigationController.moveSource(
            currentState = uiState,
            updateState = ::updateUiState,
            scope = viewModelScope,
            sourceType = sourceType,
            direction = SourceOrderMoveDirection.Down,
        )
    }

    fun onLibraryFiltersChanged(
        filters: LibraryFilterState,
        sourceType: SourceType = uiState.selectedSource,
        persist: Boolean = true,
    ) {
        libraryBrowseController.onLibraryFiltersChanged(
            currentState = uiState,
            updateState = ::updateUiState,
            scope = viewModelScope,
            filters = filters,
            sourceType = sourceType,
            persist = persist,
        )
    }

    fun onLibrarySearchQueryChanged(query: String) {
        libraryBrowseController.onLibrarySearchQueryChanged(
            currentState = uiState,
            updateState = ::updateUiState,
            query = query,
        )
    }

    fun clearLibraryFilters() {
        if (uiState.selectedLibraryFilters.isEmpty) return
        libraryBrowseController.clearLibraryFilters(
            currentState = uiState,
            updateState = ::updateUiState,
            scope = viewModelScope,
        )
    }

    fun onLibrarySortModeChanged(sortMode: LibrarySortMode) {
        libraryBrowseController.onLibrarySortModeChanged(
            currentState = uiState,
            updateState = ::updateUiState,
            scope = viewModelScope,
            sortMode = sortMode,
        )
        readerCoordinator.clearLibraryScrollPosition(uiState.libraryBrowseContextKey)
        updateUiState { state ->
            state.copy(libraryScrollToTopRequest = state.libraryScrollToTopRequest + 1L)
        }
    }

    fun onLibraryGridCellSizeChanged(gridCellSizeDp: Int) {
        libraryBrowseController.onLibraryGridCellSizeChanged(
            updateState = ::updateUiState,
            scope = viewModelScope,
            gridCellSizeDp = gridCellSizeDp,
        )
    }

    fun onLibraryFadeReadItemsChanged(fadeReadItems: Boolean) {
        libraryBrowseController.onLibraryFadeReadItemsChanged(
            updateState = ::updateUiState,
            scope = viewModelScope,
            fadeReadItems = fadeReadItems,
        )
    }

    fun onLibraryCoverAsPrintedChanged(coverAsPrinted: Boolean) {
        libraryBrowseController.onLibraryCoverAsPrintedChanged(::updateUiState, viewModelScope, coverAsPrinted)
    }

    fun onLibraryFilterPanelsChanged(
        sourceType: SourceType,
        panels: List<LibraryFilterPanel>,
    ) {
        libraryBrowseController.onLibraryFilterPanelsChanged(
            currentState = uiState,
            updateState = ::updateUiState,
            scope = viewModelScope,
            sourceType = sourceType,
            panels = panels,
        )
    }

    fun onItemSelected(item: ReadableItem) {
        onListItemSelected(item, listContext = null)
    }

    /**
     * Starting up inside a server's book: opens it the library's way, asking the server for its place
     * ([reopeningServerBookThroughOpen]), once this device's places have loaded to weigh it against.
     */
    private fun reopenRestoredServerBook() {
        val (startState, book) = uiState.reopeningServerBookThroughOpen(readerCoordinator::asksServerBeforeOpen)
        book ?: return
        uiState = startState
        viewModelScope.launch {
            readerSessionStore.isHydratedFlow.first { hydrated -> hydrated }
            readerCoordinator.onItemSelected(
                item = book,
                updateState = ::updateUiState,
                scope = viewModelScope,
                refreshProgress = ::refreshProgress,
                onSyncFailures = ::reportProgressSyncFailures,
                placeWaitMillis = RESTORED_BOOK_PLACE_WAIT_MILLIS,
            )
        }
    }

    /** A book opened from a list: with a [listContext], Read next follows the list instead of the series. */
    fun onListItemSelected(item: ReadableItem, listContext: AppReaderListContext?) {
        updateUiState { state -> state.copy(readerListContext = listContext) }
        readerCoordinator.onItemSelected(
            item = item,
            updateState = ::updateUiState,
            scope = viewModelScope,
            refreshProgress = ::refreshProgress,
            onSyncFailures = ::reportProgressSyncFailures,
            selectedReaderItem = null,
        )
    }

    /** The list a book was opened from, put back after the app was stopped while that book was open. */
    fun restoreReaderListContext(listContext: AppReaderListContext) {
        updateUiState { state ->
            if (state.readerListContext == null && state.selectedItemId in listContext.itemIds) state.copy(readerListContext = listContext) else state
        }
    }

    fun onLibraryDirectionSelected(
        libraryId: String,
        direction: ComicReadingDirection,
    ) {
        comicReadingDirectionController.onLibraryDirectionSelected(
            scope = viewModelScope,
            libraryId = libraryId,
            direction = direction,
        )
    }

    fun onSeriesDirectionSelected(
        item: ReadableItem,
        direction: ComicReadingDirection,
    ) {
        comicReadingDirectionController.onSeriesDirectionSelected(
            scope = viewModelScope,
            item = item,
            direction = direction,
        )
    }

    fun seriesReadingDirectionFor(
        item: ReadableItem,
    ): ComicReadingDirection? = comicReadingDirectionController.effectiveSeriesDirection(
        item = item,
        currentPreferences = uiState.comicReadingDirectionPreferences,
    )

    fun onLibraryReaderModeSelected(
        libraryId: String,
        mode: ComicReaderMode,
    ) {
        comicReaderModeController.onLibraryModeSelected(
            scope = viewModelScope,
            libraryId = libraryId,
            mode = mode,
        )
    }

    fun onSeriesReaderModeSelected(
        item: ReadableItem,
        mode: ComicReaderMode,
    ) {
        comicReaderModeController.onSeriesModeSelected(
            scope = viewModelScope,
            item = item,
            mode = mode,
        )
    }

    fun seriesReaderModeFor(
        item: ReadableItem,
    ): ComicReaderMode? = comicReaderModeController.effectiveSeriesMode(
        item = item,
        currentPreferences = uiState.comicReaderModePreferences,
    )

    fun libraryScrollPositionFor(contextKey: String): LibraryScrollPosition {
        return readerCoordinator.libraryScrollPositionFor(contextKey)
    }

    fun onLibraryScrollPositionChanged(
        contextKey: String,
        position: LibraryScrollPosition,
    ) {
        readerCoordinator.onLibraryScrollPositionChanged(
            contextKey = contextKey,
            position = position,
        )
    }

    fun coverImageUrlFor(
        item: ReadableItem,
        variant: LibraryCoverImageVariant,
    ): String? {
        return libraryActionsCoordinator.coverImageUrlFor(item, variant)
    }

    fun prepareCoverSource(
        sourceType: SourceType,
    ) {
        libraryActionsCoordinator.prepareCoverSource(sourceType)
    }

    fun coverPrefetchKeyFor(
        item: ReadableItem,
        variant: LibraryCoverImageVariant,
    ): String? {
        return libraryActionsCoordinator.coverPrefetchKeyFor(item, variant)
    }

    /** Ticks when covers are reset or refreshed; the library asks again for the covers on screen. */
    val coverResetGeneration: StateFlow<Long>
        get() = libraryActionsCoordinator.coverResetGeneration

    fun ensureCoverCached(
        item: ReadableItem,
        variant: LibraryCoverImageVariant,
    ) {
        libraryActionsCoordinator.ensureCoverCached(
            item = item,
            variant = variant,
            scope = viewModelScope,
            onError = {},
        )
    }

    fun onLibraryViewportScrollingChanged(
        isScrolling: Boolean,
    ) {
        libraryActionsCoordinator.onLibraryViewportScrollingChanged(isScrolling)
    }

    fun onBackPressed() {
        trimReaderCachesBeforeLeavingReader()
        readerCoordinator.onBackPressed(
            stateProvider = { uiState },
            updateState = ::updateUiState,
            scope = viewModelScope,
            catalogItemsProvider = catalogStateCoordinator::catalogItems,
            refreshProgress = ::refreshProgress,
            onSyncFailures = ::reportProgressSyncFailures,
        )
    }

    fun onReaderNextRequested() {
        readerCoordinator.onReaderNextRequested(
            stateProvider = { uiState },
            updateState = ::updateUiState,
            scope = viewModelScope,
            refreshProgress = ::refreshProgress,
            onSyncFailures = ::reportProgressSyncFailures,
        )
    }

    fun onReaderCompletionRequested() {
        readerCoordinator.onReaderCompletionRequested(
            stateProvider = { uiState },
            updateState = ::updateUiState,
            scope = viewModelScope,
            refreshProgress = ::refreshProgress,
        )
    }

    fun dismissReaderCompletion() {
        readerCoordinator.dismissReaderCompletion(updateState = ::updateUiState)
    }

    /**
     * The stay-or-go question before a book opens ([AppUiState.progressOfferPrompt]): go to the server's
     * older place, or stay on this device's and send it to the server as the latest read. Then it opens.
     */
    fun answerProgressOffer(goToServer: Boolean) {
        val prompt = uiState.progressOfferPrompt ?: return
        val item = prompt.item
        val pageCount = readerSessionStore.getSession(item)?.pageCount ?: item.pageCount
        if (goToServer) {
            val server = prompt.offer.toServerSnapshot()
            readerSessionStore.saveProgress(
                item = item,
                locator = server.toReaderLocator(),
                isFinished = server.isFinished,
                syncState = SyncState.CLEAN,
                pageCount = pageCount,
                updatedAtEpochMillis = server.updatedAtEpochMillis,
            )
        } else {
            readerSessionStore.getProgress(item)?.let { local ->
                readerSessionStore.saveProgress(
                    item = item,
                    locator = local.toReaderLocator(),
                    isFinished = local.isFinished,
                    syncState = SyncState.DIRTY,
                    pageCount = pageCount,
                )
            }
        }
        readerCoordinator.openAfterProgressOffer(prompt = prompt, updateState = ::updateUiState)
    }

    /** Closes the stay-or-go question without opening the book; it asks again next time. */
    fun dismissProgressOffer() {
        updateUiState { it.copy(progressOfferPrompt = null) }
    }

    fun startReaderCompletionNextItem() {
        readerCoordinator.startReaderCompletionNextItem(
            stateProvider = { uiState },
            updateState = ::updateUiState,
            scope = viewModelScope,
            refreshProgress = ::refreshProgress,
            onSyncFailures = ::reportProgressSyncFailures,
        )
    }

    fun refreshProgress() {
        readerCoordinator.refreshProgress(
            scope = viewModelScope,
            stateProvider = { uiState },
            updateState = ::updateUiState,
            refreshDownloadedRemoteItemIds = { items ->
                catalogStateCoordinator.refreshDownloadedRemoteItemIdsAsync(
                    scope = viewModelScope,
                    stateProvider = { uiState },
                    updateState = ::updateUiState,
                    items = items,
                )
            },
        )
    }

    fun flushPendingRemoteProgress() {
        readerCoordinator.flushPendingProgress(
            catalogItems = catalogStateCoordinator.catalogItems(),
            selectedItem = uiState.selectedItem,
            scope = viewModelScope,
            onSyncFailures = ::reportProgressSyncFailures,
        )
    }

    fun onAppStopped() {
        activeRouteStore.save(uiState.toActiveRouteSnapshot())
        flushPendingRemoteProgress()
        // Writes already run on the store's own scope, which outlives this stop; this only makes sure
        // they are drained, without holding the main thread on Room I/O.
        readerSessionStore.requestFlushPendingWrites()
        comicPageSourceCacheController.clearReaderMemoryCaches()
    }

    fun onTrimMemory(
        level: Int,
    ) {
        val request = readerMemoryTrimRequestForAndroid(
            level = level,
            retention = activeReaderPageCacheRetention(),
        ) ?: return
        comicPageSourceCacheController.trimReaderMemoryCaches(request)
    }

    private fun activeReaderPageCacheRetention(): ReaderPageCacheRetention? {
        val item = uiState.selectedItem?.takeIf { uiState.activeReader != null } ?: return null
        val pages = comicPageSource.getPages(item)
        return readerPageCacheRetentionFor(
            item = item,
            pages = pages,
            currentPageIndex = comicReaderProgressStore.loadPage(item),
        )
    }

    private fun trimReaderCachesBeforeLeavingReader() {
        if (uiState.activeReader == null || uiState.selectedItem == null) return
        val request = ReaderMemoryTrimRequest.dropPreviewsAndDistantPages(
            retention = activeReaderPageCacheRetention(),
        )
        comicPageSourceCacheController.trimReaderMemoryCaches(request)
    }

    /**
     * Katana back on screen: the places shown are refreshed, and a server marked offline is checked again at
     * once, so a Wi-Fi drop that has ended doesn't keep it offline until the retry loop's next turn.
     */
    fun onAppResumed() {
        refreshProgress()
        highlightSync.onAppResumed()
        if (remoteSourceConnectivityPolicy.offlineRemoteSources().isNotEmpty()) retryPendingRemoteSync()
    }

    /** Retry (Settings, a failure notice) and the retry loop: what waits to upload, and every server marked offline. */
    fun retryPendingRemoteSync() {
        retryPendingRemoteSync(
            pendingRemoteSyncSummary = uiState.pendingRemoteSyncSummary,
            extraSourceTypes = remoteSourceConnectivityPolicy.offlineRemoteSources(),
        )
        highlightSync.retry()
    }

    /** Settings › Reading progress sync: Keep on this device, for the books no longer in the library. */
    fun keepGoneUploadsOnDevice() {
        val itemIds = uiState.pendingRemoteSyncSummary.goneItemIds
        if (itemIds.isEmpty()) return
        viewModelScope.launch { keepUploadsOnDeviceUseCase(itemIds) }
    }

    private fun retryPendingRemoteSync(
        pendingRemoteSyncSummary: AppPendingRemoteSyncSummary,
        extraSourceTypes: Set<SourceType> = emptySet(),
        flushAfterProbe: Boolean = true,
    ) {
        val pendingSourceTypes = pendingRemoteSyncSummary.groups
            .mapTo(linkedSetOf(), AppPendingRemoteSyncSourceGroup::sourceType)
            .also { sourceTypes -> sourceTypes += extraSourceTypes }
            .filter { sourceType -> sourceType != SourceType.LOCAL }
            .toSet()
        if (pendingSourceTypes.isEmpty()) return
        viewModelScope.launch {
            val probeFailures = pendingSourceTypes.mapNotNull { sourceType ->
                when (val result = remoteSourceConnectivityStartupCoordinator.retrySource(sourceType)) {
                    RemoteSourceConnectivityProbeResult.NoHealthCheck,
                    RemoteSourceConnectivityProbeResult.NotConfigured,
                    RemoteSourceConnectivityProbeResult.Online -> null
                    is RemoteSourceConnectivityProbeResult.Offline -> SourceProgressSyncFailure(
                        sourceType = sourceType,
                        throwable = result.throwable,
                    )
                    is RemoteSourceConnectivityProbeResult.Failed -> SourceProgressSyncFailure(
                        sourceType = sourceType,
                        throwable = result.throwable,
                    )
                }
            }
            if (probeFailures.isNotEmpty()) {
                readerCoordinator.recordRemoteSyncAttempt(
                    attemptedSourceTypes = probeFailures.mapTo(mutableSetOf(), SourceProgressSyncFailure::sourceType),
                    failures = probeFailures,
                )
            }
            if (flushAfterProbe) {
                readerCoordinator.flushPendingProgress(
                    catalogItems = catalogStateCoordinator.catalogItems(),
                    selectedItem = uiState.selectedItem,
                    scope = viewModelScope,
                    onSyncFailures = ::reportProgressSyncFailures,
                )
            }
        }
    }

    fun onDeleteImportedItem(item: ReadableItem) {
        viewModelScope.launch {
            if (deleteImportedItem(item)) toasts.show(AppToasts.removedFromLibrary(item))
        }
    }

    fun onDocumentImported(uri: Uri) {
        viewModelScope.launch {
            val result = importDocumentResult(uri)
            val imported = result.importedItem
            toasts.show(if (imported != null) AppToasts.imported(imported) else AppToasts.unreadableFile(result.unreadableReason))
        }
    }

    fun onDownloadRemoteItem(item: ReadableItem) = remoteDownloadController.onDownloadRemoteItem(
        stateProvider = { uiState },
        updateState = ::updateUiState,
        scope = viewModelScope,
        item = item,
        canScheduleSource = remoteSourceConnectivityPolicy::canScheduleDownload,
        onResult = ::showDownloadResult,
    )

    fun onDownloadRemoteItems(items: List<ReadableItem>) = remoteDownloadController.onDownloadRemoteItems(
        stateProvider = { uiState },
        updateState = ::updateUiState,
        scope = viewModelScope,
        items = items,
        canScheduleSource = remoteSourceConnectivityPolicy::canScheduleDownload,
        onResult = ::showDownloadResult,
    )

    /** Downloads queued by a list that keeps its next books downloaded: no toast, it happens on its own. */
    fun onKeepDownloaded(items: List<ReadableItem>) = remoteDownloadController.onDownloadRemoteItems(
        stateProvider = { uiState },
        updateState = ::updateUiState,
        scope = viewModelScope,
        items = items,
        canScheduleSource = remoteSourceConnectivityPolicy::canScheduleDownload,
    )

    /** "Download again" from a reader whose downloaded file is gone or broken. */
    fun onDownloadAgain(item: ReadableItem) = remoteDownloadController.onDownloadAgain(
        stateProvider = { uiState },
        updateState = ::updateUiState,
        scope = viewModelScope,
        item = item,
        canScheduleSource = remoteSourceConnectivityPolicy::canScheduleDownload,
        onResult = ::showDownloadResult,
    )

    private fun showDownloadResult(result: DownloadQueueActionResult) {
        toasts.show(AppToasts.download(result, onView = ::showDownloadsSheet))
    }

    fun onDeleteRemoteLocalFile(item: ReadableItem) {
        remoteDownloadController.onDeleteRemoteLocalFile(
            stateProvider = { uiState },
            updateState = ::updateUiState,
            scope = viewModelScope,
            item = item,
            showToast = toasts::show,
        )
    }

    /** Files that left the tablet from Settings or the Downloads sheet: the library drops their marks. */
    fun onLocalCopiesRemoved(itemIds: Set<String>) = updateUiState { state ->
        state.copy(
            downloadedRemoteItemIds = state.downloadedRemoteItemIds - itemIds,
            locallyAvailableRemoteItemIds = state.locallyAvailableRemoteItemIds - itemIds,
        )
    }

    fun onSetReadStatus(item: ReadableItem, markAsRead: Boolean) = onSetReadStatus(listOf(item), markAsRead)

    fun onSetReadStatus(items: List<ReadableItem>, markAsRead: Boolean) {
        viewModelScope.launch {
            libraryReadStatusController.setReadStatus(items, markAsRead) { changed ->
                refreshProgress()
                toasts.show(AppToasts.readStatus(markedAsRead = markAsRead, count = changed))
            }
        }
    }

    fun dismissProgressSyncNotice(noticeId: Long) {
        progressSyncNoticeController.dismissNotice(
            noticeId = noticeId,
            stateProvider = { uiState },
            updateState = ::updateUiState,
        )
    }

    fun showDownloadsSheet() {
        isDownloadsSheetVisible = true
    }

    fun hideDownloadsSheet() {
        isDownloadsSheetVisible = false
    }

    fun cancelDownload(entryId: String) {
        remoteDownloadController.cancelDownload(
            scope = viewModelScope,
            entryId = entryId,
        )
    }

    fun retryDownload(entryId: String) = remoteDownloadController.retryDownload(
        scope = viewModelScope,
        entryId = entryId,
        canScheduleSource = remoteSourceConnectivityPolicy::canScheduleDownload,
    )

    fun removeDownload(entryId: String) = remoteDownloadController.removeDownload(scope = viewModelScope, entryId = entryId)

    fun clearCompletedDownloads() = remoteDownloadController.clearCompletedDownloads(viewModelScope)

    fun openDownloadedEntry(entryId: String) {
        viewModelScope.launch {
            val item = remoteDownloadController.resolveOpenItem(entryId) ?: return@launch
            val catalogItem = uiState.items.firstOrNull { catalogEntry -> catalogEntry.id == item.id }
            hideDownloadsSheet()
            readerCoordinator.onItemSelected(
                item = catalogItem ?: item,
                updateState = ::updateUiState,
                scope = viewModelScope,
                refreshProgress = ::refreshProgress,
                onSyncFailures = ::reportProgressSyncFailures,
                selectedReaderItem = item.takeIf { catalogItem == null },
            )
        }
    }

    fun onThemeModeSelected(themeMode: ThemeMode) {
        settingsController.onThemeModeSelected(
            currentState = uiState,
            updateState = ::updateUiState,
            scope = viewModelScope,
            themeMode = themeMode,
        )
    }

    fun saveJournalEntry(
        item: JournalItemRef,
        rating: Int?,
        reviewText: String,
    ) {
        viewModelScope.launch {
            journalEntrySaveUseCase(
                item = item,
                rating = rating,
                reviewText = reviewText,
            )
        }
    }

    fun deleteItemJournal(itemId: String) {
        viewModelScope.launch {
            journalRepository.deleteItemJournal(itemId)
        }
    }

    fun onKavitaDisplayNameChanged(displayName: String) {
        remoteSourcesCoordinator.onKavitaDisplayNameChanged(
            displayName = displayName,
            updateState = ::updateUiState,
        )
    }

    fun onKavitaBaseUrlChanged(baseUrl: String) {
        remoteSourcesCoordinator.onKavitaBaseUrlChanged(
            baseUrl = baseUrl,
            updateState = ::updateUiState,
        )
    }

    fun onKavitaBackupBaseUrlChanged(backupBaseUrl: String) {
        remoteSourcesCoordinator.onKavitaBackupBaseUrlChanged(
            backupBaseUrl = backupBaseUrl,
            updateState = ::updateUiState,
        )
    }

    fun onKavitaUsernameChanged(username: String) {
        remoteSourcesCoordinator.onKavitaUsernameChanged(
            username = username,
            updateState = ::updateUiState,
        )
    }

    fun onKavitaPasswordChanged(password: String) {
        remoteSourcesCoordinator.onKavitaPasswordChanged(
            password = password,
            updateState = ::updateUiState,
        )
    }

    fun onStumpDisplayNameChanged(displayName: String) {
        remoteSourcesCoordinator.onStumpDisplayNameChanged(
            displayName = displayName,
            updateState = ::updateUiState,
        )
    }

    fun onStumpBaseUrlChanged(baseUrl: String) {
        remoteSourcesCoordinator.onStumpBaseUrlChanged(
            baseUrl = baseUrl,
            updateState = ::updateUiState,
        )
    }

    fun onStumpBackupBaseUrlChanged(backupBaseUrl: String) {
        remoteSourcesCoordinator.onStumpBackupBaseUrlChanged(
            backupBaseUrl = backupBaseUrl,
            updateState = ::updateUiState,
        )
    }

    fun onStumpUsernameChanged(username: String) {
        remoteSourcesCoordinator.onStumpUsernameChanged(
            username = username,
            updateState = ::updateUiState,
        )
    }

    fun onStumpPasswordChanged(password: String) {
        remoteSourcesCoordinator.onStumpPasswordChanged(
            password = password,
            updateState = ::updateUiState,
        )
    }

    fun onGrimmoryDisplayNameChanged(displayName: String) {
        remoteSourcesCoordinator.onGrimmoryDisplayNameChanged(
            displayName = displayName,
            updateState = ::updateUiState,
        )
    }

    fun onGrimmoryBaseUrlChanged(baseUrl: String) {
        remoteSourcesCoordinator.onGrimmoryBaseUrlChanged(
            baseUrl = baseUrl,
            updateState = ::updateUiState,
        )
    }

    fun onGrimmoryBackupBaseUrlChanged(backupBaseUrl: String) {
        remoteSourcesCoordinator.onGrimmoryBackupBaseUrlChanged(
            backupBaseUrl = backupBaseUrl,
            updateState = ::updateUiState,
        )
    }

    fun onGrimmoryUsernameChanged(username: String) {
        remoteSourcesCoordinator.onGrimmoryUsernameChanged(
            username = username,
            updateState = ::updateUiState,
        )
    }

    fun onGrimmoryPasswordChanged(password: String) {
        remoteSourcesCoordinator.onGrimmoryPasswordChanged(
            password = password,
            updateState = ::updateUiState,
        )
    }

    fun connectKavitaServer() {
        remoteSourcesCoordinator.connectKavitaServer(
            stateProvider = { uiState },
            updateState = ::updateUiState,
            scope = viewModelScope,
        )
    }

    fun connectStumpServer() {
        remoteSourcesCoordinator.connectStumpServer(
            stateProvider = { uiState },
            updateState = ::updateUiState,
            scope = viewModelScope,
        )
    }

    fun connectGrimmoryServer() {
        remoteSourcesCoordinator.connectGrimmoryServer(
            stateProvider = { uiState },
            updateState = ::updateUiState,
            scope = viewModelScope,
        )
    }

    fun retrySelectedSourceConnection() {
        val sourceType = uiState.selectedSource
        if (!remoteSourceConnectivityPolicy.canRunExplicitProbe(sourceType)) return
        viewModelScope.launch {
            remoteSourceConnectivityStartupCoordinator.retrySource(sourceType)
        }
    }

    fun refreshSelectedRemoteLibrary() {
        remoteSourcesCoordinator.refreshSelectedRemoteLibrary(
            stateProvider = { uiState },
            updateState = ::updateUiState,
            scope = viewModelScope,
        )
    }

    /** The library pulled down: its server's Sync now, checked first when it's offline. */
    internal val libraryPullRefresh = AppLibraryPullRefresh(
        state = { uiState },
        checkServer = remoteSourceConnectivityStartupCoordinator::retrySource,
        sync = ::refreshSelectedRemoteLibrary,
        scope = viewModelScope,
    )

    /**
     * The library is on screen: every signed-in server whose last sync was a while ago refreshes by itself, the
     * one on screen or not, so a device left on its own files still gets the places read elsewhere.
     */
    fun onLibraryShown() {
        libraryAutoRefreshCoordinator.refreshIfDue(uiState) { source ->
            remoteSourcesCoordinator.refreshRemoteLibraryInPlace(
                source = source,
                stateProvider = { uiState },
                updateState = ::updateUiState,
                scope = viewModelScope,
            )
        }
    }

    fun refreshKavitaLibrary() {
        remoteSourcesCoordinator.refreshKavitaLibrary(
            stateProvider = { uiState },
            updateState = ::updateUiState,
            scope = viewModelScope,
        )
    }

    fun fastSyncKavitaLibrary() {
        remoteSourcesCoordinator.fastSyncKavitaLibrary(
            stateProvider = { uiState },
            updateState = ::updateUiState,
            scope = viewModelScope,
        )
    }

    fun refreshStumpLibrary() {
        remoteSourcesCoordinator.refreshStumpLibrary(
            stateProvider = { uiState },
            updateState = ::updateUiState,
            scope = viewModelScope,
        )
    }

    fun refreshGrimmoryLibrary() {
        remoteSourcesCoordinator.refreshGrimmoryLibrary(
            stateProvider = { uiState },
            updateState = ::updateUiState,
            scope = viewModelScope,
        )
    }

    fun preloadCovers(sourceType: SourceType) {
        coverPreloadController.preloadCovers(
            sourceType = sourceType,
            stateProvider = { uiState },
            updateState = ::updateUiState,
            scope = viewModelScope,
        )
    }

    fun retryFailedCovers(sourceType: SourceType) {
        coverPreloadController.retryFailedCovers(
            sourceType = sourceType,
            stateProvider = { uiState },
            updateState = ::updateUiState,
            scope = viewModelScope,
        )
    }

    fun cancelCoverPreload(sourceType: SourceType) {
        coverPreloadController.cancelPreload(
            sourceType = sourceType,
            updateState = ::updateUiState,
        )
    }

    fun clearCachedCovers(sourceType: SourceType) {
        coverPreloadController.clearCachedCovers(
            sourceType = sourceType,
            updateState = ::updateUiState,
            scope = viewModelScope,
        )
    }

    internal suspend fun importDocument(uri: Uri): ReadableItem? = importDocumentResult(uri).importedItem

    private suspend fun importDocumentResult(uri: Uri): ImportDocumentResult {
        val result = libraryActionsCoordinator.importDocument(uri)
        val importedItem = result.importedItem
        catalogStateCoordinator.updateLibraryState(
            currentState = uiState,
            updateState = ::updateUiState,
            topLevel = if (importedItem != null) TopLevelDestination.Library else uiState.topLevel,
            selectedSource = importedItem?.sourceType ?: uiState.selectedSource,
            selectedItemId = importedItem?.id,
            activeReader = importedItem?.format,
        )
        return result
    }

    internal suspend fun deleteImportedItem(item: ReadableItem): Boolean {
        val result = libraryActionsCoordinator.deleteImportedItem(item)
        val removed = result.removed
        val isDeletedSelection = removed && uiState.selectedItemId == item.id
        catalogStateCoordinator.updateLibraryState(
            currentState = uiState,
            updateState = ::updateUiState,
            selectedSource = uiState.selectedSource,
            selectedItemId = if (isDeletedSelection) null else uiState.selectedItemId,
            activeReader = if (isDeletedSelection) null else uiState.activeReader,
        )
        return removed
    }

    private fun observeAppState() {
        comicReadingDirectionController.observePreferences(
            scope = viewModelScope,
            updateState = ::updateUiState,
        )
        comicReaderModeController.observePreferences(
            scope = viewModelScope,
            updateState = ::updateUiState,
        )
        remoteSourcesCoordinator.observeStoredSessions(
            scope = viewModelScope,
            stateProvider = { uiState },
            updateState = ::updateUiState,
        )
        viewModelScope.launch {
            val backOnline = ServersBackOnline()
            remoteSourceConnectivityPolicy.reachabilityFlow.collect { connectivityBySource ->
                updateUiState { state ->
                    state.copy(sourceConnectivityBySource = connectivityBySource)
                }
                remoteDownloadController.scheduleQueuedDownloads(
                    scope = viewModelScope,
                    canScheduleSource = remoteSourceConnectivityPolicy::canScheduleDownload,
                )
                // A server answering again after being offline catches up now, not at the next library visit.
                if (backOnline.next(connectivityBySource).isNotEmpty()) onLibraryShown()
            }
        }
        viewModelScope.launch {
            remoteSourceConnectivityStartupCoordinator.sourceErrorsFlow.collect { errorsBySource ->
                if (errorsBySource.isEmpty()) return@collect
                updateUiState { state ->
                    state.withStartupSourceErrors(errorsBySource)
                }
            }
        }
        readerCoordinator.observeDirtyProgress(
            scope = viewModelScope,
            catalogItemsProvider = catalogStateCoordinator::catalogItems,
            stateProvider = { uiState },
            onSyncFailures = ::reportProgressSyncFailures,
            onPendingRemoteSyncSummaryChanged = { summary ->
                updateUiState { state ->
                    state.copy(pendingRemoteSyncSummary = summary)
                }
            },
        )
        viewModelScope.launch {
            appNetworkChangeCoordinator.observeNewConnections {
                val unavailableSourceTypes = remoteSourceConnectivityPolicy.offlineRemoteSources()
                if (unavailableSourceTypes.isEmpty()) return@observeNewConnections
                retryPendingRemoteSync(
                    pendingRemoteSyncSummary = uiState.pendingRemoteSyncSummary,
                    extraSourceTypes = unavailableSourceTypes,
                    flushAfterProbe = true,
                )
            }
        }
        viewModelScope.launchPendingSyncRetries(
            hasWork = {
                uiState.pendingRemoteSyncSummary.groups.isNotEmpty() ||
                    remoteSourceConnectivityPolicy.offlineRemoteSources().isNotEmpty()
            },
            retry = ::retryPendingRemoteSync,
        )
        highlightSync.start()
        progressSyncStartupRetryCoordinator.retryAfterHydration(
            scope = viewModelScope,
            onSyncFailures = ::reportProgressSyncFailures,
            onSyncAttempt = readerCoordinator::recordRemoteSyncAttempt,
        )
        catalogStateCoordinator.observeCatalog(
            scope = viewModelScope,
            stateProvider = { uiState },
            updateState = ::updateUiState,
        )
        viewModelScope.launch {
            remoteDownloadController.observeEntries().collect { snapshot ->
                downloadsSnapshot = snapshot
                updateUiState { state ->
                    state.copy(
                        downloadingRemoteItemIds = snapshot.activeTrackedItemIds,
                    )
                }
                val availabilitySignature = snapshot.completionSignature
                if (lastDownloadedAvailabilitySignature != availabilitySignature) {
                    lastDownloadedAvailabilitySignature = availabilitySignature
                    catalogStateCoordinator.refreshDownloadedRemoteItemIdsAsync(
                        scope = viewModelScope,
                        stateProvider = { uiState },
                        updateState = ::updateUiState,
                        items = uiState.items,
                    )
                }
            }
        }
        viewModelScope.launch {
            journalRepository.observeWriteState().collect { snapshot ->
                updateUiState { state ->
                    state.copy(journalSnapshot = snapshot)
                }
            }
        }
    }

    /**
     * The full journal snapshot (stats/timelines/summaries + catalog join), null until the first
     * one is built. This is expensive, so the shell only wires the lightweight
     * [JournalRepository.observeWriteState] into [uiState]; the shell collects this while it is on
     * screen once the library has loaded (so the Journal tab opens on a finished snapshot), and the
     * last snapshot is kept for [JournalSnapshotKeepAliveMillis] after, which a reader outlasts. The
     * books are matched to the catalog already in [uiState], not to a fresh read of the stored one.
     */
    val journalFullSnapshotFlow: StateFlow<com.example.unifiedreader.journal.JournalSnapshot?> =
        journalRepository.observeSnapshotForCatalog(
            catalogItems = androidx.compose.runtime.snapshotFlow { uiState.items }.distinctUntilChanged(),
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(JournalSnapshotKeepAliveMillis), null)

    private fun updateUiState(
        transform: (AppUiState) -> AppUiState,
    ) {
        libraryStateRecomputeCoordinator.updateState(
            currentState = uiState,
            transform = transform,
            scope = viewModelScope,
            publishState = { nextState ->
                uiState = nextState
                activeRouteStore.save(nextState.toActiveRouteSnapshot())
            },
        )
    }

    private fun reportProgressSyncFailures(
        failures: List<SourceProgressSyncFailure>,
    ) {
        progressSyncNoticeController.reportFailures(
            failures = failures,
            updateState = ::updateUiState,
        )
    }
}

private fun AppUiState.withStartupSourceErrors(
    errorsBySource: Map<SourceType, Throwable>,
): AppUiState {
    var next = this
    errorsBySource[SourceType.KAVITA]?.let { throwable ->
        next = next.copy(
            kavitaConnection = next.kavitaConnection.copy(
                message = "Unable to check Kavita: ${throwable.userFacingMessage()}",
                isError = true,
            ),
        )
    }
    errorsBySource[SourceType.STUMP]?.let { throwable ->
        next = next.copy(
            stumpConnection = next.stumpConnection.copy(
                message = "Unable to check Stump: ${throwable.userFacingMessage()}",
                isError = true,
            ),
        )
    }
    errorsBySource[SourceType.GRIMMORY]?.let { throwable ->
        next = next.copy(
            grimmoryConnection = next.grimmoryConnection.copy(
                message = "Unable to check Grimmory: ${throwable.userFacingMessage()}",
                isError = true,
            ),
        )
    }
    return next
}

/** How long the journal tab's full snapshot is kept after the tab is left. */
private const val JournalSnapshotKeepAliveMillis = 2 * 60_000L

// Katana starting inside a server's book: its first request also renews the sign-in, so it waits longer than a tap.
private const val RESTORED_BOOK_PLACE_WAIT_MILLIS = 8_000L
