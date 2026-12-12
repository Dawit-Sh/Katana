package com.example.unifiedreader

import android.util.Log
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.model.isBookReaderFormat
import com.example.unifiedreader.core.model.isKavitaSeriesContainer
import com.example.unifiedreader.core.model.isStumpSeriesContainer
import com.example.unifiedreader.feature.library.LibraryScrollPosition
import com.example.unifiedreader.feature.reader.core.ReaderOpenMode
import com.example.unifiedreader.feature.reader.core.ReaderWorkCoordinator
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class AppReaderCoordinator @Inject constructor(
    private val libraryProgressRefreshCoordinator: AppLibraryProgressRefreshCoordinator,
    private val syncItemProgressUseCase: SyncItemProgressUseCase,
    private val pendingProgressFlushCoordinator: AppPendingProgressFlushCoordinator,
    private val nextItemResolver: AppReaderNextItemResolver,
    private val readableItemLookup: ReadableItemLookup,
    private val readableAccessResolver: ReadableAccessResolver,
    private val remoteSourceConnectivityPolicy: RemoteSourceConnectivityPolicy,
    private val remoteReaderContentPreparer: RemoteReaderContentPreparer,
    private val readerWorkCoordinator: ReaderWorkCoordinator = ReaderWorkCoordinator(),
    private val deskCopies: KatanaDeskCopies? = null,
) {
    private var readerSelectionRequestId = 0
    private val libraryScrollPositionByContext =
        object : LinkedHashMap<String, LibraryScrollPosition>(LIBRARY_SCROLL_POSITION_CACHE_LIMIT, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, LibraryScrollPosition>,
            ): Boolean = size > LIBRARY_SCROLL_POSITION_CACHE_LIMIT
        }

    fun onTopLevelSelected(
        destination: TopLevelDestination,
        updateState: AppUiStateUpdater,
    ) {
        readerSelectionRequestId++
        updateState { state ->
            state.copy(
                topLevel = destination,
                selectedReaderOpenMode = ReaderOpenMode.Default,
                selectedReaderItem = state.selectedReaderItem.takeIf { state.selectedItemId != null },
            )
        }
    }

    fun onLibrarySourceSelected(
        sourceType: SourceType,
        updateState: AppUiStateUpdater,
    ) {
        readerSelectionRequestId++
        updateState { state ->
            state.copy(
                topLevel = TopLevelDestination.Library,
                selectedSource = sourceType,
                selectedItemId = null,
                activeReader = null,
                selectedReaderOpenMode = ReaderOpenMode.Default,
                selectedReaderItem = null,
                selectedKavitaSeriesKey = null,
                selectedStumpSeriesKey = null,
            )
        }
    }

    /** A server's book whose place it keeps: opening it asks the server first ([onItemSelected]). */
    fun asksServerBeforeOpen(item: ReadableItem): Boolean =
        item.sourceType != SourceType.LOCAL && syncItemProgressUseCase.hasSyncFor(item)

    fun onItemSelected(
        item: ReadableItem,
        updateState: AppUiStateUpdater,
        scope: CoroutineScope,
        refreshProgress: () -> Unit,
        onSyncFailures: (List<SourceProgressSyncFailure>) -> Unit,
        selectedReaderItem: ReadableItem? = null,
        openMode: ReaderOpenMode = ReaderOpenMode.Default,
        skipProgressSyncBeforeOpen: Boolean = false,
        // How long a downloaded book waits for its place from the server: longer when Katana has just started
        // inside it, where the first request also renews the sign-in.
        placeWaitMillis: Long = DOWNLOADED_PROGRESS_PULL_BEFORE_OPEN_MILLIS,
    ) {
        // A book of Katana Desk's library that's here as a linked copy too opens as the copy ([KatanaDeskCopies]).
        deskCopies?.copyFor(item)?.let { copy ->
            return onItemSelected(
                copy, updateState, scope, refreshProgress, onSyncFailures, selectedReaderItem, openMode,
                skipProgressSyncBeforeOpen, placeWaitMillis,
            )
        }
        val requestId = ++readerSelectionRequestId
        if (item.isKavitaSeriesContainer()) {
            updateState { state ->
                state.copy(
                    selectedKavitaSeriesKey = item.remoteId,
                    selectedStumpSeriesKey = null,
                    selectedItemId = null,
                    activeReader = null,
                    selectedReaderOpenMode = ReaderOpenMode.Default,
                    selectedReaderItem = null,
                    readerCompletionState = null,
                )
            }
            refreshProgress()
            return
        }
        if (item.isStumpSeriesContainer()) {
            updateState { state ->
                state.copy(
                    selectedStumpSeriesKey = item.remoteId,
                    selectedKavitaSeriesKey = null,
                    selectedItemId = null,
                    activeReader = null,
                    selectedReaderOpenMode = ReaderOpenMode.Default,
                    selectedReaderItem = null,
                    readerCompletionState = null,
                )
            }
            refreshProgress()
            return
        }
        val accessDecision = readableAccessResolver.resolve(item)
        val hasProgressSync = !skipProgressSyncBeforeOpen && syncItemProgressUseCase.hasSyncFor(item)
        selectedReaderItem?.let { retainedItem ->
            pendingProgressFlushCoordinator.retainProgressItem(retainedItem)
        }
        refreshProgress()
        when (accessDecision) {
            ReadableAccessDecision.LocalFile -> {
                openReader(
                    item = item,
                    selectedReaderItem = selectedReaderItem,
                    openMode = openMode,
                    updateState = updateState,
                )
                return
            }

            ReadableAccessDecision.DownloadedRemoteFile -> {
                val open = { openReader(item, selectedReaderItem, openMode, updateState) }
                if (!hasProgressSync || !remoteSourceConnectivityPolicy.canAttemptDownloadedProgressSync(item.sourceType)) {
                    open()
                    return
                }
                // The EPUB and PDF readers restore their position once and ignore a later pull, so they
                // open after it (bounded); comics follow a pull that lands after they open.
                val pullFirst = item.format.isBookReaderFormat()
                if (!pullFirst) open()
                scope.launch {
                    val startedAt = System.currentTimeMillis()
                    val pulled = withTimeoutOrNull(placeWaitMillis) {
                        syncProgressForDownloadedItem(item, requestId, refreshProgress, onSyncFailures)
                    }
                    Log.i(
                        LOG_TAG,
                        "Place of ${item.id} from ${item.sourceType}: ${System.currentTimeMillis() - startedAt} ms" +
                            if (pulled == null) ", opened without it" else "",
                    )
                    if (pullFirst && readerSelectionRequestId == requestId) open()
                }
                return
            }

            ReadableAccessDecision.PrepareRemoteFile -> {
                scope.launch {
                    prepareRemoteFileAndOpen(
                        item = item,
                        selectedReaderItem = selectedReaderItem,
                        openMode = openMode,
                        hasProgressSync = hasProgressSync,
                        requestId = requestId,
                        updateState = updateState,
                        refreshProgress = refreshProgress,
                        onSyncFailures = onSyncFailures,
                    )
                }
                return
            }

            is ReadableAccessDecision.BlockedRemoteUnavailable -> {
                onSyncFailures(
                    listOf(
                        SourceProgressSyncFailure(
                            sourceType = accessDecision.sourceType,
                            throwable = RemoteSourceUnavailableException(accessDecision.sourceType),
                        ),
                    ),
                )
                return
            }

            ReadableAccessDecision.RemoteStream -> Unit
        }
        if (hasProgressSync) {
            scope.launch {
                val failures = syncProgressBeforeOpen(item)
                failures.forEach { failure ->
                    Log.w(LOG_TAG, "Unable to sync progress before opening ${item.id}.", failure.throwable)
                }
                if (readerSelectionRequestId != requestId) return@launch
                onSyncFailures(failures)
                refreshProgress()
                if (failures.any { failure -> failure.throwable.isRemoteServerAddressRetryableFailure() }) {
                    return@launch
                }
                openReader(
                    item = item,
                    selectedReaderItem = selectedReaderItem,
                    openMode = openMode,
                    updateState = updateState,
                )
            }
        } else {
            openReader(
                item = item,
                selectedReaderItem = selectedReaderItem,
                openMode = openMode,
                updateState = updateState,
            )
        }
    }

    private suspend fun prepareRemoteFileAndOpen(
        item: ReadableItem,
        selectedReaderItem: ReadableItem?,
        openMode: ReaderOpenMode,
        hasProgressSync: Boolean,
        requestId: Int,
        updateState: AppUiStateUpdater,
        refreshProgress: () -> Unit,
        onSyncFailures: (List<SourceProgressSyncFailure>) -> Unit,
    ) {
        if (hasProgressSync) {
            val failures = syncProgressBeforeOpen(item)
            failures.forEach { failure ->
                Log.w(LOG_TAG, "Unable to sync progress before opening ${item.id}.", failure.throwable)
            }
            if (readerSelectionRequestId != requestId) return
            onSyncFailures(failures)
            refreshProgress()
            if (failures.any { failure -> failure.throwable.isRemoteServerAddressRetryableFailure() }) {
                return
            }
        }
        if (!remoteSourceConnectivityPolicy.canAttemptReaderContent(item.sourceType)) {
            onSyncFailures(
                listOf(
                    SourceProgressSyncFailure(
                        sourceType = item.sourceType,
                        throwable = RemoteSourceUnavailableException(item.sourceType),
                    ),
                ),
            )
            return
        }
        when (val result = remoteReaderContentPreparer.prepare(item)) {
            RemoteReaderContentPreparationResult.Ready -> {
                refreshProgress()
                if (readerSelectionRequestId != requestId) return
                openReader(
                    item = item,
                    selectedReaderItem = selectedReaderItem,
                    openMode = openMode,
                    updateState = updateState,
                )
            }

            is RemoteReaderContentPreparationResult.Failure -> {
                if (readerSelectionRequestId != requestId) return
                onSyncFailures(listOf(result.failure))
            }
        }
    }

    private suspend fun syncProgressForDownloadedItem(
        item: ReadableItem,
        requestId: Int,
        refreshProgress: () -> Unit,
        onSyncFailures: (List<SourceProgressSyncFailure>) -> Unit,
    ) {
        val failure = syncProgressBeforeOpen(item).firstOrNull()
        if (readerSelectionRequestId != requestId) return
        when {
            failure == null -> refreshProgress()
            !failure.throwable.isRemoteServerAddressRetryableFailure() -> onSyncFailures(listOf(failure))
        }
    }

    private suspend fun syncProgressBeforeOpen(
        item: ReadableItem,
    ): List<SourceProgressSyncFailure> = syncItemProgressUseCase(item).fold(
        onSuccess = {
            remoteSourceConnectivityPolicy.recordProgressSyncSuccess(item.sourceType)
            emptyList()
        },
        onFailure = { throwable ->
            if (throwable.isRemoteServerAddressRetryableFailure()) {
                Log.w(LOG_TAG, "Unable to reach ${item.sourceType} before opening ${item.id}.", throwable)
            }
            remoteSourceConnectivityPolicy.recordProgressSyncFailure(item.sourceType, throwable)
            listOf(
                SourceProgressSyncFailure(
                    sourceType = item.sourceType,
                    throwable = throwable,
                ),
            )
        },
    )

    fun libraryScrollPositionFor(
        contextKey: String,
    ): LibraryScrollPosition = libraryScrollPositionByContext[contextKey] ?: LibraryScrollPosition()

    fun onLibraryScrollPositionChanged(
        contextKey: String,
        position: LibraryScrollPosition,
    ) {
        if (libraryScrollPositionByContext[contextKey] == position) return
        libraryScrollPositionByContext[contextKey] = position
    }

    fun clearLibraryScrollPosition(
        contextKey: String,
    ) {
        libraryScrollPositionByContext.remove(contextKey)
    }

    fun onBackPressed(
        stateProvider: AppUiStateProvider,
        updateState: AppUiStateUpdater,
        scope: CoroutineScope,
        catalogItemsProvider: () -> List<ReadableItem>,
        refreshProgress: () -> Unit,
        onSyncFailures: (List<SourceProgressSyncFailure>) -> Unit,
    ) {
        readerSelectionRequestId++
        val state = stateProvider()
        val wasReaderOpen = state.activeReader != null && state.selectedItem != null
        updateState {
            when {
                it.activeReader != null -> it.copy(
                    activeReader = null,
                    selectedItemId = null,
                    selectedReaderOpenMode = ReaderOpenMode.Default,
                    selectedReaderItem = null,
                    readerCompletionState = null,
                )
                it.selectedKavitaSeriesKey != null -> it.copy(
                    selectedKavitaSeriesKey = null,
                )
                it.selectedStumpSeriesKey != null -> it.copy(
                    selectedStumpSeriesKey = null,
                )
                it.selectedItemId != null -> it.copy(selectedItemId = null)
                else -> it
            }
        }
        if (wasReaderOpen) {
            pendingProgressFlushCoordinator.flushPendingProgress(
                catalogItems = catalogItemsProvider(),
                selectedItem = state.selectedItem,
                scope = scope,
                onSyncFailures = onSyncFailures,
                isLeavingReader = true,
            )
        }
        refreshProgress()
    }

    fun onReaderNextRequested(
        stateProvider: AppUiStateProvider,
        updateState: AppUiStateUpdater,
        scope: CoroutineScope,
        refreshProgress: () -> Unit,
        onSyncFailures: (List<SourceProgressSyncFailure>) -> Unit,
    ) {
        refreshProgress()
        val state = stateProvider()
        val currentItem = state.selectedItem ?: return
        val orderedItemIds = state.readerCompletionOrder(currentItem.id)
        scope.launch {
            val nextItem = nextItemResolver.nextUnreadAfter(
                currentItem = currentItem,
                items = nextItemCandidates(currentItem, orderedItemIds, fallbackItems = state.items),
                orderedItemIds = orderedItemIds,
            ) ?: return@launch
            onItemSelected(
                item = nextItem,
                updateState = updateState,
                scope = scope,
                refreshProgress = refreshProgress,
                onSyncFailures = onSyncFailures,
                openMode = ReaderOpenMode.StartFromBeginning,
            )
        }
    }

    fun onReaderCompletionRequested(
        stateProvider: AppUiStateProvider,
        updateState: AppUiStateUpdater,
        scope: CoroutineScope,
        refreshProgress: () -> Unit,
    ) {
        refreshProgress()
        val state = stateProvider()
        if (state.readerCompletionState != null) return
        val currentItem = state.selectedItem ?: return
        val orderedItemIds = state.readerCompletionOrder(currentItem.id)
        scope.launch {
            val nextItem = nextItemResolver.nextUnreadAfter(
                currentItem = currentItem,
                items = nextItemCandidates(currentItem, orderedItemIds, fallbackItems = state.items),
                orderedItemIds = orderedItemIds,
            )
            updateState {
                if (it.readerCompletionState != null) {
                    it
                } else {
                    it.copy(
                        readerCompletionState = AppReaderCompletionState(
                            itemId = currentItem.id,
                            nextItemId = nextItem?.id,
                        ),
                    )
                }
            }
        }
    }

    /**
     * The bounded set of items the next-item resolver needs: the list's items when the book came
     * from a list (one of the user's, or a Kavita reading list), otherwise the current item's series
     * issues. Resolved from SQL; imported files are not in the catalog tables, so a list's local
     * files come from [fallbackItems].
     */
    private suspend fun nextItemCandidates(
        currentItem: ReadableItem,
        orderedItemIds: List<String>,
        fallbackItems: List<ReadableItem>,
    ): List<ReadableItem> = if (orderedItemIds.isNotEmpty()) {
        listCompletionCandidates(readableItemLookup.getItemsByIds(orderedItemIds), fallbackItems, orderedItemIds)
    } else {
        readableItemLookup.getSeriesMemberItems(currentItem)
    }

    fun dismissReaderCompletion(
        updateState: AppUiStateUpdater,
    ) {
        updateState { it.copy(readerCompletionState = null) }
    }

    fun startReaderCompletionNextItem(
        stateProvider: AppUiStateProvider,
        updateState: AppUiStateUpdater,
        scope: CoroutineScope,
        refreshProgress: () -> Unit,
        onSyncFailures: (List<SourceProgressSyncFailure>) -> Unit,
    ) {
        val state = stateProvider()
        val nextItemId = state.readerCompletionState?.nextItemId ?: return
        scope.launch {
            val nextItem = readableItemLookup.getItemById(nextItemId)
                ?: state.items.firstOrNull { item -> item.id == nextItemId }
                ?: return@launch
            updateState { it.copy(readerCompletionState = null) }
            onItemSelected(
                item = nextItem,
                updateState = updateState,
                scope = scope,
                refreshProgress = refreshProgress,
                onSyncFailures = onSyncFailures,
                openMode = ReaderOpenMode.StartFromBeginning,
            )
        }
    }

    fun refreshProgress(
        scope: CoroutineScope,
        stateProvider: AppUiStateProvider,
        updateState: AppUiStateUpdater,
        refreshDownloadedRemoteItemIds: (List<ReadableItem>) -> Unit,
    ) = libraryProgressRefreshCoordinator.refresh(
        scope = scope,
        stateProvider = stateProvider,
        updateState = updateState,
        refreshDownloadedRemoteItemIds = refreshDownloadedRemoteItemIds,
    )

    fun observeDirtyProgress(
        scope: CoroutineScope,
        catalogItemsProvider: () -> List<ReadableItem>,
        stateProvider: AppUiStateProvider,
        onSyncFailures: (List<SourceProgressSyncFailure>) -> Unit,
        onPendingRemoteSyncSummaryChanged: (AppPendingRemoteSyncSummary) -> Unit,
    ) = pendingProgressFlushCoordinator.observeDirtyProgress(
        scope = scope,
        catalogItemsProvider = catalogItemsProvider,
        stateProvider = stateProvider,
        onSyncFailures = onSyncFailures,
        onPendingRemoteSyncSummaryChanged = onPendingRemoteSyncSummaryChanged,
    )

    fun flushPendingProgress(
        catalogItems: List<ReadableItem>,
        selectedItem: ReadableItem?,
        scope: CoroutineScope,
        onSyncFailures: (List<SourceProgressSyncFailure>) -> Unit,
    ) = pendingProgressFlushCoordinator.flushPendingProgress(
        catalogItems = catalogItems,
        selectedItem = selectedItem,
        scope = scope,
        onSyncFailures = onSyncFailures,
    )

    suspend fun recordRemoteSyncAttempt(
        attemptedSourceTypes: Set<SourceType>,
        failures: List<SourceProgressSyncFailure>,
        attemptedItems: List<ReadableItem> = emptyList(),
    ) = pendingProgressFlushCoordinator.recordRemoteSyncAttempt(
        attemptedSourceTypes = attemptedSourceTypes,
        failures = failures,
        attemptedItems = attemptedItems,
    )

    /**
     * Opens the book held by the stay-or-go question ([AppUiState.progressOfferPrompt]) once it is
     * answered; the caller has already saved the place chosen.
     */
    fun openAfterProgressOffer(
        prompt: AppProgressOfferPrompt,
        updateState: AppUiStateUpdater,
    ) {
        BackwardProgressOffers.withdraw(prompt.item.id)
        updateState { it.copy(progressOfferPrompt = null) }
        openReader(prompt.item, prompt.selectedReaderItem, prompt.openMode, updateState)
    }

    private fun openReader(
        item: ReadableItem,
        selectedReaderItem: ReadableItem?,
        openMode: ReaderOpenMode,
        updateState: AppUiStateUpdater,
    ) {
        // The server has an older place than this device, from a newer read: ask before opening.
        val offer = BackwardProgressOffers.current(item.id)
        if (offer != null && openMode == ReaderOpenMode.Default) {
            updateState { it.copy(progressOfferPrompt = AppProgressOfferPrompt(item, selectedReaderItem, openMode, offer)) }
            return
        }
        readerWorkCoordinator.notifyReaderOpening(item.id)
        updateState { state ->
            state.copy(
                selectedItemId = item.id,
                activeReader = item.format,
                selectedReaderOpenMode = openMode,
                selectedReaderItem = selectedReaderItem,
                readerCompletionState = null,
            )
        }
    }
}

private const val LIBRARY_SCROLL_POSITION_CACHE_LIMIT = 64
private const val DOWNLOADED_PROGRESS_PULL_BEFORE_OPEN_MILLIS = 2_000L
private const val LOG_TAG = "UnifiedReader"
