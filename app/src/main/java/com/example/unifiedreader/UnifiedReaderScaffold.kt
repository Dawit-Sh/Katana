package com.example.unifiedreader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.unifiedreader.feature.home.KatanaOlderJournalTheme
import com.example.unifiedreader.feature.home.KatanaTab
import com.example.unifiedreader.feature.home.NotesOpenAt
import com.example.unifiedreader.feature.home.NotesView
import com.example.unifiedreader.core.model.DeviceClock
import com.example.unifiedreader.core.model.LibraryTagKind
import com.example.unifiedreader.core.model.LibraryFilterPanel
import com.example.unifiedreader.core.model.LibraryFilterState
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceConnectivityState
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.model.displayName
import com.example.unifiedreader.core.model.resolveLibraryFilterPanels
import com.example.unifiedreader.core.model.shortDayLabel
import com.example.unifiedreader.data.repository.RemoteSyncArtifact
import com.example.unifiedreader.feature.lists.ListLibraryMode
import com.example.unifiedreader.feature.downloads.DownloadsSheet
import com.example.unifiedreader.feature.journal.JournalReadingCard
import com.example.unifiedreader.feature.journal.rememberReadingCardModel
import com.example.unifiedreader.feature.journal.JournalScreen
import com.example.unifiedreader.feature.library.LocalLibraryCoverAsPrinted
import com.example.unifiedreader.feature.library.LibraryPullToRefresh
import com.example.unifiedreader.feature.library.LibraryViewMode
import com.example.unifiedreader.feature.library.LocalLibraryPullToRefresh
import com.example.unifiedreader.feature.library.libraryDownloadSelectableItems
import com.example.unifiedreader.feature.library.librarySelectionRunsOut
import com.example.unifiedreader.feature.library.rememberLibrarySelectionTip
import com.example.unifiedreader.feature.library.shelves.LibraryShelfBrowserKind
import com.example.unifiedreader.feature.library.shelves.LibraryShelfBrowserOptionsButton
import com.example.unifiedreader.feature.library.shelves.LibraryShelfBrowserTopBar
import com.example.unifiedreader.feature.library.shelves.browserState
import com.example.unifiedreader.feature.library.shelves.rememberLibraryShelfBrowserSearchQuery
import com.example.unifiedreader.feature.library.shelves.rememberLibraryShelfBrowserViewState
import com.example.unifiedreader.feature.lists.rememberListsRouteState
import com.example.unifiedreader.feature.navigation.SourceNavigationDestination
import com.example.unifiedreader.feature.navigation.SourceNavigationFrame
import com.example.unifiedreader.feature.navigation.canAddNavigationSource
import com.example.unifiedreader.feature.navigation.knownConnectedServers
import com.example.unifiedreader.feature.navigation.navigationSources
import com.example.unifiedreader.feature.navigation.sourceNavigationUsesRail
import com.example.unifiedreader.feature.reader.preferences.ComicReaderMode
import com.example.unifiedreader.feature.reader.preferences.ComicReadingDirection
import com.example.unifiedreader.feature.settings.SettingsPage
import com.example.unifiedreader.feature.settings.SettingsPageSaver
import com.example.unifiedreader.feature.settings.SettingsTagsPage
import com.example.unifiedreader.feature.library.tags.LocalLibraryTagSorting
import com.example.unifiedreader.feature.settings.SettingsScreen
import com.example.unifiedreader.feature.settings.SourceStartMode
import com.example.unifiedreader.feature.settings.SyncSettingsGoneItem
import com.example.unifiedreader.feature.settings.SyncSettingsItemRow
import com.example.unifiedreader.feature.settings.SyncSettingsSourceGroup
import com.example.unifiedreader.feature.settings.SyncSettingsUiState
import com.example.unifiedreader.feature.settings.direction.ReadingDirectionLibraryUiState
import com.example.unifiedreader.feature.settings.direction.buildComicReadingDirectionLibraryRows
import com.example.unifiedreader.feature.settings.formatSettingsMoment
import com.example.unifiedreader.feature.settings.mode.ReaderModeLibraryUiState
import com.example.unifiedreader.feature.settings.mode.buildComicReaderModeLibraryRows
import com.example.unifiedreader.feature.settings.parent
import com.example.unifiedreader.feature.settings.settingsUsesSidePane
import com.example.unifiedreader.feature.updates.AppUpdateActions
import com.example.unifiedreader.feature.updates.AppUpdateState
import com.example.unifiedreader.ui.components.AppBackground
import com.example.unifiedreader.ui.components.AppBarSwitch
import com.example.unifiedreader.ui.components.AppLayout
import com.example.unifiedreader.ui.components.AppScreenBack
import com.example.unifiedreader.ui.components.AppScreenHost
import com.example.unifiedreader.ui.components.AppToastHost
import com.example.unifiedreader.ui.components.AppTopBarDefaults
import com.example.unifiedreader.ui.components.AppWindowWidth
import com.example.unifiedreader.ui.components.LocalAppGlassState
import com.example.unifiedreader.ui.components.appGlassSource
import com.example.unifiedreader.ui.components.appSystemBars
import com.example.unifiedreader.ui.components.currentAppWindowWidth
import com.example.unifiedreader.ui.components.rememberAppGlassState
import com.example.unifiedreader.ui.theme.UnifiedReaderThemeTokens
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

@Composable
fun UnifiedReaderScaffold(
    uiState: AppUiState,
    libraryViewMode: LibraryViewMode,
    onLibraryViewModeChanged: (LibraryViewMode) -> Unit,
    onImportLocalFileClick: () -> Unit,
    viewModel: AppViewModel,
    updateState: AppUpdateState = AppUpdateState(),
    updateActions: AppUpdateActions = AppUpdateActions(),
    // "Add a server" and Connect on an empty library open the start flow.
    onStartSource: (SourceStartRequest) -> Unit = {},
    // The user's lists; without it there is no Lists screen and no Add to list.
    listsViewModel: AppListsViewModel? = null,
    // Where you put each tag in Filters; without it every tag is in About and Settings has no Tags.
    tagsViewModel: AppLibraryTagsViewModel? = null,
    // Every book's highlights, bookmarks and saved words; without it the Bookmarks screen is empty.
    bookmarks: AppBookmarksScreen? = null,
    // The saved words; without it the menu has no My words.
    myWords: AppMyWordsScreen? = null,
) {
    val themeColors = UnifiedReaderThemeTokens.colors
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val drawerScope = rememberCoroutineScope()
    // With the rail beside the screens, the bars have no menu button.
    val openDrawer: (() -> Unit)? = if (sourceNavigationUsesRail()) {
        null
    } else {
        { drawerScope.launch { drawerState.open() } }
    }
    var isLibraryDownloadSelectionMode by rememberSaveable(uiState.libraryBrowseContextKey) {
        mutableStateOf(false)
    }
    var selectedDownloadItemIds by rememberSaveable(uiState.libraryBrowseContextKey) {
        mutableStateOf<List<String>>(emptyList())
    }
    // The rendered downloadable items reported up by the active library screen (paged snapshot or
    // in-memory). For the paged path that's only the loaded window, so select-all/download add the
    // recompute's [AppUiState.visibleItems] (see libraryDownloadSelectableItems).
    var selectableDownloadItems by remember(uiState.libraryBrowseContextKey) {
        mutableStateOf<List<ReadableItem>>(emptyList())
    }
    var hasScreenSelectableDownloadItems by remember(uiState.libraryBrowseContextKey) {
        mutableStateOf(false)
    }
    var activeLibraryShelfBrowserKind by rememberSaveable(uiState.libraryBrowseContextKey) {
        mutableStateOf<LibraryShelfBrowserKind?>(null)
    }
    // Which library screens (by browse context) have scrolled their grid under the bar.
    val libraryScrolled = remember { mutableStateMapOf<String, Boolean>() }
    var settingsPage by rememberSaveable(stateSaver = SettingsPageSaver) {
        mutableStateOf<SettingsPage?>(null)
    }
    val settingsUsesSidePane = settingsUsesSidePane(currentAppWindowWidth())
    // Settings › Tags opens on the library's source, or on the one Filters sent you from.
    var tagsSettingsSource by rememberSaveable { mutableStateOf(uiState.selectedSource) }
    val tagSorting = rememberLibraryTagSortingContext(
        tagsViewModel = tagsViewModel,
        items = uiState.items,
        coverImageUrlProvider = remember(viewModel) { viewModel::coverImageUrlFor },
    ) { source ->
        tagsSettingsSource = source
        settingsPage = SettingsPage.Tags
        viewModel.onTopLevelSelected(TopLevelDestination.Settings)
    }
    // Whether anything has scrolled under the settings and journal bars (they then need their glass).
    var settingsScrolled by remember { mutableStateOf(false) }
    var journalScrolled by remember { mutableStateOf(false) }
    // The Journal tab shows the new journal; its "Every sitting" opens the older one (sittings, entries, lists).
    var classicJournal by rememberSaveable { mutableStateOf(false) }
    // Where Notes opens next (a kind from the Journal's "What you kept"); a new key each time.
    var notesOpenAt by remember { mutableStateOf<NotesOpenAt?>(null) }
    val listsState = listsViewModel?.routeState ?: rememberListsRouteState()
    var filtersToSave by remember { mutableStateOf<LibraryFilterState?>(null) }
    // The library opened on a list's behalf (a new smart list, a smart list's filters, books to add).
    val listMode = listsState.libraryMode
    var listFilterRequest by remember { mutableStateOf(0) }
    val onListFailure = rememberShelfFailureToast()
    // Leaving that library another way (the rail, another source) ends the mode, the library's own filters back.
    var listModeSeenInLibrary by remember(listMode) { mutableStateOf(false) }
    LaunchedEffect(listMode, uiState.topLevel, uiState.selectedSource) {
        val mode = listMode ?: return@LaunchedEffect
        val inside = uiState.topLevel == TopLevelDestination.Library && uiState.selectedSource == mode.sourceType
        if (inside) {
            listModeSeenInLibrary = true
        } else if (listModeSeenInLibrary) {
            endListLibraryMode(listsState, viewModel, openListId = null)
        }
    }
    val openListOnLists: (String) -> Unit = { listId ->
        listsState.openList(listId)
        viewModel.onTopLevelSelected(TopLevelDestination.Lists)
    }
    // Add to list for a book's page (the page stays under the sheet) or for a selection.
    var addToListItems by remember { mutableStateOf<List<ReadableItem>?>(null) }
    var addToListFromBookPage by remember { mutableStateOf(false) }
    // The journal's "Open in library" and a finished download: the book's page, once its source
    // has loaded it.
    var pendingBookPageItemId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(uiState.topLevel) {
        if (uiState.topLevel != TopLevelDestination.Library) pendingBookPageItemId = null
    }
    var activeLibraryShelfSearchQuery by rememberLibraryShelfBrowserSearchQuery(
        browseContextKey = uiState.libraryBrowseContextKey,
        browserKind = activeLibraryShelfBrowserKind,
    )
    val libraryShelfBrowserViewState = rememberLibraryShelfBrowserViewState(uiState.libraryBrowseContextKey)
    // The library's search panel, opened from the bar's field.
    val librarySearchPanel = rememberLibrarySearchPanelController()
    val activeLibraryShelfBrowser = if (uiState.topLevel == TopLevelDestination.Library) {
        activeLibraryShelfBrowserKind?.let(uiState.libraryShelvesState::browserState)
    } else {
        null
    }
    // The whole view's downloadable roots, once the recompute has landed: the fallback before the
    // screen reports, and the rest of a paged view beyond its loaded window. Picking books for a list,
    // every book in view can be picked.
    val addingToList = listMode is ListLibraryMode.AddBooks
    val visibleDownloadableItems = remember(
        uiState.visibleItems,
        uiState.remoteDownloadActionAvailability.downloadableItemIds,
        uiState.remoteDownloadActionAvailability.activeDownloadingItemIds,
        addingToList,
    ) {
        if (addingToList) {
            uiState.visibleItems
        } else {
            uiState.visibleItems.filter { item ->
                item.id in uiState.remoteDownloadActionAvailability.downloadableItemIds &&
                    item.id !in uiState.remoteDownloadActionAvailability.activeDownloadingItemIds
            }
        }
    }
    val isPagedLibrary = LibraryPagingFeature.isPageable(uiState)
    val effectiveSelectableDownloadItems = remember(
        hasScreenSelectableDownloadItems,
        selectableDownloadItems,
        visibleDownloadableItems,
        isPagedLibrary,
    ) {
        libraryDownloadSelectableItems(
            screenSelectableItems = selectableDownloadItems.takeIf { hasScreenSelectableDownloadItems },
            viewDownloadableItems = visibleDownloadableItems,
            isPaged = isPagedLibrary,
        )
    }
    val effectiveSelectableDownloadItemIds = remember(effectiveSelectableDownloadItems) {
        effectiveSelectableDownloadItems.mapTo(mutableSetOf(), ReadableItem::id)
    }
    val selectedDownloadItemIdSet = selectedDownloadItemIds
        .filter { itemId -> itemId in effectiveSelectableDownloadItemIds }
        .toSet()

    LaunchedEffect(
        effectiveSelectableDownloadItemIds,
        selectedDownloadItemIds,
        isLibraryDownloadSelectionMode,
    ) {
        val sanitizedSelection = selectedDownloadItemIds
            .filter { itemId -> itemId in effectiveSelectableDownloadItemIds }
        if (sanitizedSelection != selectedDownloadItemIds) {
            selectedDownloadItemIds = sanitizedSelection
        }
        // Not while picking books for a list: the library opens before its covers are reported, and
        // ending the selection then left the list's mode on with no selection bar and no way back.
        if (librarySelectionRunsOut(effectiveSelectableDownloadItemIds.size, isLibraryDownloadSelectionMode, addingToList)) {
            isLibraryDownloadSelectionMode = false
            selectedDownloadItemIds = emptyList()
        }
    }
    // See all stays open when its shelf empties (it says so); it closes when the library does.
    LaunchedEffect(uiState.topLevel) {
        if (uiState.topLevel != TopLevelDestination.Library) {
            activeLibraryShelfBrowserKind = null
        }
    }
    BackHandler(enabled = activeLibraryShelfBrowser != null) {
        activeLibraryShelfBrowserKind = null
    }
    // Selection starts with a long-press and has no button of its own, so the tip in the "•••"
    // menu explains it until the first time.
    val librarySelectionTip = rememberLibrarySelectionTip()
    // Pull down on a server's library: Sync now. Once its indicator is back up, the pull is over.
    val libraryPullRefresh = viewModel.libraryPullRefresh
    val libraryPullRefreshing = libraryPullRefresh.isRefreshing
    LaunchedEffect(libraryPullRefreshing) {
        if (!libraryPullRefreshing) libraryPullRefresh.settle()
    }
    val libraryPullToRefresh = if (libraryPullRefresh.canPull) {
        remember(libraryPullRefreshing) { LibraryPullToRefresh(refreshing = libraryPullRefreshing, onPull = libraryPullRefresh::pull) }
    } else {
        null
    }

    fun updateLibraryDownloadSelectionMode(enabled: Boolean) {
        // Closing the selection while picking books for a list goes back to the list, adding nothing.
        val adding = listsState.libraryMode as? ListLibraryMode.AddBooks
        if (!enabled && adding != null) endListLibraryMode(listsState, viewModel, openListId = adding.listId)
        isLibraryDownloadSelectionMode = enabled
        if (enabled) {
            librarySelectionTip.markSelected()
        } else {
            selectedDownloadItemIds = emptyList()
        }
    }
    // Back ends the selection; picking books for a list, it goes back to the list, adding nothing.
    BackHandler(enabled = isLibraryDownloadSelectionMode || (addingToList && uiState.topLevel == TopLevelDestination.Library)) {
        updateLibraryDownloadSelectionMode(false)
    }

    // A list's mode starts: Filters open for a smart list's, the selection for books to add.
    LaunchedEffect(listMode) {
        when (listMode) {
            is ListLibraryMode.AddBooks -> Unit
            null -> listFilterRequest = 0
            else -> listFilterRequest += 1
        }
    }
    // Picking books stays on in the list's library, into a series and back (each view keeps its own selection).
    LaunchedEffect(listMode, uiState.topLevel, uiState.selectedSource, uiState.libraryBrowseContextKey) {
        val adding = listMode as? ListLibraryMode.AddBooks ?: return@LaunchedEffect
        val inside = uiState.topLevel == TopLevelDestination.Library && uiState.selectedSource == adding.sourceType
        if (inside && !isLibraryDownloadSelectionMode) {
            isLibraryDownloadSelectionMode = true
            librarySelectionTip.markSelected()
        }
    }

    // The list's books start picked in each view of its library, once that view's covers are in.
    val seededAddingViews = remember(listMode) { mutableSetOf<String>() }
    LaunchedEffect(listMode, uiState.libraryBrowseContextKey, effectiveSelectableDownloadItemIds) {
        val adding = listMode as? ListLibraryMode.AddBooks ?: return@LaunchedEffect
        val view = uiState.libraryBrowseContextKey
        if (view in seededAddingViews || effectiveSelectableDownloadItemIds.isEmpty()) return@LaunchedEffect
        seededAddingViews += view
        val already = adding.inList.filter { itemId -> itemId in effectiveSelectableDownloadItemIds }
        selectedDownloadItemIds = (selectedDownloadItemIds + already).distinct()
    }

    fun doneAddingBooks() {
        val picked = effectiveSelectableDownloadItems.filter { item -> item.id in selectedDownloadItemIdSet }
        val shown = effectiveSelectableDownloadItems
        if (listsViewModel != null) finishAddingBooks(picked, shown, listsState, viewModel, listsViewModel, onListFailure)
        updateLibraryDownloadSelectionMode(false)
    }

    fun selectAllLibraryDownloadItems() {
        selectedDownloadItemIds = effectiveSelectableDownloadItems.map { item -> item.id }
    }

    fun downloadSelectedLibraryItems() {
        val selectedItems = effectiveSelectableDownloadItems
            .filter { item -> item.id in selectedDownloadItemIdSet }
        if (selectedItems.isEmpty()) return
        viewModel.onDownloadRemoteItems(selectedItems)
        updateLibraryDownloadSelectionMode(false)
    }

    fun markSelectedLibraryItemsRead(markAsRead: Boolean) {
        val selectedItems = effectiveSelectableDownloadItems
            .filter { item -> item.id in selectedDownloadItemIdSet }
        if (selectedItems.isEmpty()) return
        viewModel.onSetReadStatus(selectedItems, markAsRead)
        updateLibraryDownloadSelectionMode(false)
    }

    val kavitaReadingDirectionLibraries = remember(
        uiState.kavitaConnection.availableLibraries,
        uiState.comicReadingDirectionPreferences,
    ) {
        buildComicReadingDirectionLibraryRows(
            availableLibraries = uiState.kavitaConnection.availableLibraries,
            preferences = uiState.comicReadingDirectionPreferences,
            sourceType = SourceType.KAVITA,
        )
    }
    val stumpReadingDirectionLibraries = remember(
        uiState.stumpConnection.availableLibraries,
        uiState.comicReadingDirectionPreferences,
    ) {
        buildComicReadingDirectionLibraryRows(
            availableLibraries = uiState.stumpConnection.availableLibraries,
            preferences = uiState.comicReadingDirectionPreferences,
            sourceType = SourceType.STUMP,
        )
    }
    val kavitaReaderModeLibraries = remember(
        uiState.kavitaConnection.availableLibraries,
        uiState.comicReaderModePreferences,
    ) {
        buildComicReaderModeLibraryRows(
            availableLibraries = uiState.kavitaConnection.availableLibraries,
            preferences = uiState.comicReaderModePreferences,
            sourceType = SourceType.KAVITA,
        )
    }
    val stumpReaderModeLibraries = remember(
        uiState.stumpConnection.availableLibraries,
        uiState.comicReaderModePreferences,
    ) {
        buildComicReaderModeLibraryRows(
            availableLibraries = uiState.stumpConnection.availableLibraries,
            preferences = uiState.comicReaderModePreferences,
            sourceType = SourceType.STUMP,
        )
    }

    // One glass state for the whole shell: the drawer and the top bar both blur the content.
    val glassState = rememberAppGlassState()
    CompositionLocalProvider(
        LocalAppGlassState provides glassState,
        LocalLibraryTagSorting provides tagSorting,
        LocalLibraryCoverAsPrinted provides uiState.libraryCoverAsPrinted,
    ) {
    val waitingUpdateVersion = updateState.newerRelease?.version?.toString()
    // The rail and the drawer list the connected servers; the set is kept for the next launch.
    val connectedServers = uiState.navigationConnectedServers
    val knownConnectedServers = knownConnectedServers(uiState.serverSessions)
    LaunchedEffect(knownConnectedServers) {
        knownConnectedServers?.let(viewModel::recordConnectedSources)
    }
    val warmJournalSnapshot = rememberWarmJournalSnapshot(viewModel, uiState)
    // Home, Notes and the Journal tab share these.
    val journalSessions = (warmJournalSnapshot?.value ?: uiState.journalSnapshot).sessions
    // The top-level screen the one showing was opened over: Settings opened from Home's devices sheet steps back to Home.
    var openedOver by rememberSaveable { mutableStateOf<TopLevelDestination?>(null) }
    var shownTopLevel by rememberSaveable { mutableStateOf(uiState.topLevel) }
    LaunchedEffect(uiState.topLevel) {
        if (shownTopLevel != uiState.topLevel) {
            openedOver = shownTopLevel
            shownTopLevel = uiState.topLevel
        }
    }
    val openTopLevelFromHome: (TopLevelDestination) -> Unit = { destination ->
        if (destination == TopLevelDestination.Settings) settingsPage = null
        if (destination == TopLevelDestination.Journal) classicJournal = false
        viewModel.onTopLevelSelected(destination)
    }
    val openBookPageFromHome: (ReadableItem) -> Unit = { item ->
        pendingBookPageItemId = item.id
        viewModel.openLibrarySource(item.sourceType)
    }
    // The board's tab bar under Library and Words (Home, Notes and the Journal draw their own); none beside the rail.
    val katanaTabs: ((KatanaTab) -> Unit)? = if (sourceNavigationUsesRail()) null else { tab ->
        when (tab) {
            KatanaTab.Home -> openTopLevelFromHome(TopLevelDestination.Home)
            KatanaTab.Library -> viewModel.onTopLevelSelected(TopLevelDestination.Library)
            KatanaTab.Notes -> openTopLevelFromHome(TopLevelDestination.Notes)
            KatanaTab.Words -> {
                myWords?.state?.home()
                openTopLevelFromHome(TopLevelDestination.MyWords)
            }
            KatanaTab.Journal -> openTopLevelFromHome(TopLevelDestination.Journal)
        }
    }
    val (readingGoal, onReadingGoalChange) = rememberReadingGoal()
    val readingCardModel = rememberReadingCardModel(uiState.journalSnapshot, readingGoal)
    val readingCardBook = rememberReadingCardBook(uiState)
    val closeDrawer: () -> Unit = { drawerScope.launch { drawerState.close() } }
    val wordCard = rememberWordOfTheDayCard(myWords) { word ->
        closeDrawer()
        myWords?.state?.openReview(word)
        viewModel.onTopLevelSelected(TopLevelDestination.MyWords)
    }
    SourceNavigationFrame(
        drawerState = drawerState,
        sourceOrder = navigationSources(uiState.sourceOrder, connectedServers),
        showAddSource = canAddNavigationSource(connectedServers),
        settingsBadge = waitingUpdateVersion,
        myWordsCount = myWords?.let { it.count.collectAsStateWithLifecycle().value },
        sourceCounts = rememberSourceCounts(uiState),
        logo = { KatanaMenuLogo() },
        readingCard = readingCardModel?.let { model ->
            {
                JournalReadingCard(
                    model = model,
                    book = readingCardBook,
                    onOpenJournal = {
                        closeDrawer()
                        viewModel.onTopLevelSelected(TopLevelDestination.Journal)
                    },
                    onOpenBook = { item ->
                        closeDrawer()
                        viewModel.onItemSelected(item)
                    },
                    coverImageUrlProvider = viewModel::coverImageUrlFor,
                    onCoverVisible = viewModel::ensureCoverCached,
                )
            }
        },
        wordCard = wordCard,
        selectedDestination = when (uiState.topLevel) {
            TopLevelDestination.Home -> SourceNavigationDestination.Home
            TopLevelDestination.Library -> SourceNavigationDestination.Source(uiState.selectedSource)
            TopLevelDestination.Lists -> SourceNavigationDestination.Lists
            TopLevelDestination.Bookmarks -> SourceNavigationDestination.Bookmarks
            TopLevelDestination.MyWords -> SourceNavigationDestination.MyWords
            TopLevelDestination.Journal -> SourceNavigationDestination.Journal
            TopLevelDestination.Settings -> SourceNavigationDestination.Settings
            // Notes has no row in the menu; its cards are the highlights Bookmarks also lists.
            TopLevelDestination.Notes -> SourceNavigationDestination.Bookmarks
        },
        onDestinationSelected = { destination ->
            drawerScope.launch {
                drawerState.close()
            }
            when (destination) {
                SourceNavigationDestination.Home -> viewModel.onTopLevelSelected(TopLevelDestination.Home)
                is SourceNavigationDestination.Source -> viewModel.openLibrarySource(destination.sourceType)
                SourceNavigationDestination.AddSource -> onStartSource(SourceStartRequest(SourceStartMode.AddSource))
                SourceNavigationDestination.Lists -> viewModel.onTopLevelSelected(TopLevelDestination.Lists)
                SourceNavigationDestination.Bookmarks -> {
                    // Like Settings: picking it in the menu always lands on the books.
                    bookmarks?.state?.home()
                    viewModel.onTopLevelSelected(TopLevelDestination.Bookmarks)
                }
                SourceNavigationDestination.MyWords -> {
                    // Like Bookmarks: picking it in the menu lands on the list, not a review left open.
                    myWords?.state?.home()
                    viewModel.onTopLevelSelected(TopLevelDestination.MyWords)
                }
                SourceNavigationDestination.Journal -> {
                    classicJournal = false
                    viewModel.onTopLevelSelected(TopLevelDestination.Journal)
                }
                SourceNavigationDestination.Settings -> {
                    // Picking Settings in the drawer always lands on the hub, even if a page was open.
                    settingsPage = null
                    viewModel.onTopLevelSelected(TopLevelDestination.Settings)
                }
            }
        },
    ) {
        // A sync with Katana Desk shows a slim bar under the library's top bar; the library moves down under it.
        val deskBar = rememberKatanaDeskBar().takeIf { uiState.topLevel == TopLevelDestination.Library }
        val deskBarShown = deskBar != null
        var deskBarHeight by remember { mutableStateOf(0.dp) }
        val density = LocalDensity.current
        Scaffold(
            // See-through: the root AppBackground under it is the ground, with the theme's pattern.
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.appSystemBars,
        ) { innerPadding ->
            // Content fills the screen and scrolls under the floating glass top bar; each
            // screen keeps AppTopBarDefaults.contentInset of top padding so its first row
            // starts below the bar.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                // Toasts float over the content (beside the rail), blurring it like the bars.
                AppToastHost(modifier = Modifier.zIndex(1f), aboveNavigationBar = false)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .appGlassSource(),
                ) {
                    // Back from a screen returns to Home or the library (with the predictive gesture) once the
                    // screen has nothing of its own left to close. An open menu closes first: its own back is
                    // registered before this one, so this one steps aside.
                    AppScreenHost(
                        screen = uiState.topLevel,
                        back = topLevelBackTarget(uiState.topLevel, openedOver, tabs = katanaTabs != null)
                            ?.takeIf { drawerState.isClosed }?.let { target ->
                            AppScreenBack(target) { viewModel.onTopLevelSelected(target) }
                        },
                        modifier = Modifier.fillMaxSize(),
                    ) { topLevel ->
                        when (topLevel) {
                            TopLevelDestination.Home -> HomeRoute(
                                uiState = uiState,
                                viewModel = viewModel,
                                sessions = journalSessions,
                                readingGoal = readingGoal,
                                onReadingGoalChange = onReadingGoalChange,
                                myWords = myWords,
                                onOpenTopLevel = openTopLevelFromHome,
                                onOpenBookPage = openBookPageFromHome,
                                onOpenMenu = openDrawer,
                                showBottomBar = !sourceNavigationUsesRail(),
                                modifier = Modifier.fillMaxSize(),
                            )

                            TopLevelDestination.Notes -> NotesRoute(
                                parts = rememberHomeParts(
                                    uiState, viewModel, journalSessions, readingGoal, onReadingGoalChange, myWords,
                                    openTopLevelFromHome, openBookPageFromHome, openDrawer,
                                ),
                                viewModel = viewModel,
                                openAt = notesOpenAt,
                                showBottomBar = !sourceNavigationUsesRail(),
                                modifier = Modifier.fillMaxSize(),
                            )

                            TopLevelDestination.Library -> KatanaTabbedScreen(KatanaTab.Library, katanaTabs, Modifier.fillMaxSize()) {
                                CompositionLocalProvider(
                                    LocalLibraryPullToRefresh provides libraryPullToRefresh,
                                ) {
                                    LibraryRoute(
                                        uiState = uiState,
                                        viewMode = libraryViewMode,
                                        pagedGridFlow = if (LibraryPagingFeature.isPageable(uiState)) {
                                            remember(
                                                uiState.selectedSource,
                                                uiState.selectedLibrarySortMode,
                                                uiState.selectedLibraryFilters,
                                            ) {
                                                viewModel.libraryGridPagingData(
                                                    source = uiState.selectedSource,
                                                    sortMode = uiState.selectedLibrarySortMode,
                                                    filters = uiState.selectedLibraryFilters,
                                                )
                                            }
                                        } else {
                                            null
                                        },
                                        pagedWindowBadgeResolver = viewModel::resolvePagedWindowBadges,
                                        pagedAlphabetSectionsProvider = viewModel::pagedAlphabetSections,
                                        browseContextKey = uiState.libraryBrowseContextKey,
                                        initialScrollPosition = viewModel.libraryScrollPositionFor(uiState.libraryBrowseContextKey),
                                        scrollToTopRequest = uiState.libraryScrollToTopRequest,
                                        coverImageUrlProvider = viewModel::coverImageUrlFor,
                                        coverPrefetchKeyProvider = viewModel::coverPrefetchKeyFor,
                                        onPrepareCoverSource = viewModel::prepareCoverSource,
                                        onCoverVisible = viewModel::ensureCoverCached,
                                        onCoverViewportScrollingChanged = viewModel::onLibraryViewportScrollingChanged,
                                        onScrollPositionChanged = { position ->
                                            viewModel.onLibraryScrollPositionChanged(
                                                contextKey = uiState.libraryBrowseContextKey,
                                                position = position,
                                            )
                                        },
                                        isDownloadSelectionMode = isLibraryDownloadSelectionMode,
                                        selectedDownloadItemIds = selectedDownloadItemIds,
                                        onDownloadSelectionModeChanged = ::updateLibraryDownloadSelectionMode,
                                        onSelectedDownloadItemIdsChanged = { selectedIds ->
                                            selectedDownloadItemIds = selectedIds
                                        },
                                        onSelectableDownloadItemsChanged = { selectableItems ->
                                            hasScreenSelectableDownloadItems = true
                                            selectableDownloadItems = selectableItems
                                        },
                                        onItemSelected = viewModel::onItemSelected,
                                        seriesReadingDirectionFor = viewModel::seriesReadingDirectionFor,
                                        onSeriesDirectionSelected = viewModel::onSeriesDirectionSelected,
                                        seriesReaderModeFor = viewModel::seriesReaderModeFor,
                                        onSeriesReaderModeSelected = viewModel::onSeriesReaderModeSelected,
                                        onDeleteImportedItem = viewModel::onDeleteImportedItem,
                                        onDownloadRemoteItem = viewModel::onDownloadRemoteItem,
                                        onDeleteRemoteLocalFile = viewModel::onDeleteRemoteLocalFile,
                                        onSetReadStatus = viewModel::onSetReadStatus,
                                        onFilterStateChanged = { filters -> viewModel.onLibraryFiltersChanged(filters, persist = listMode == null) },
                                        onClearFilters = viewModel::clearLibraryFilters,
                                        onScrolledChanged = { contextKey, scrolled ->
                                            if (scrolled == null) libraryScrolled.remove(contextKey) else libraryScrolled[contextKey] = scrolled
                                        },
                                        onImportLocalFile = onImportLocalFileClick,
                                        onConnectSource = { server -> onStartSource(SourceStartRequest(SourceStartMode.AddSource, server)) },
                                        onRetrySourceConnection = viewModel::retrySelectedSourceConnection,
                                        onSortModeChanged = viewModel::onLibrarySortModeChanged,
                                        onViewModeChanged = onLibraryViewModeChanged,
                                        onGridCellSizeDpChanged = viewModel::onLibraryGridCellSizeChanged,
                                        onFadeReadItemsChanged = viewModel::onLibraryFadeReadItemsChanged,
                                        onCoverAsPrintedChanged = viewModel::onLibraryCoverAsPrintedChanged,
                                        showSortControl = !uiState.isSeriesBrowseActive,
                                        activeShelfBrowserKind = activeLibraryShelfBrowserKind,
                                        onActiveShelfBrowserKindChanged = { activeLibraryShelfBrowserKind = it },
                                        shelfSearchQuery = activeLibraryShelfSearchQuery,
                                        onShelfSearchQueryChanged = { query -> activeLibraryShelfSearchQuery = query },
                                        shelfBrowserViewState = libraryShelfBrowserViewState,
                                        onAddToList = listsViewModel?.let {
                                            { item ->
                                                addToListFromBookPage = true
                                                addToListItems = listOf(item)
                                            }
                                        },
                                        listsContaining = listsViewModel?.let { rememberBookListMemberships(it, uiState) } ?: { emptyList() },
                                        onOpenList = openListOnLists,
                                        readingOrderCard = listsViewModel?.let {
                                            rememberHomeReadingOrderCard(it, viewModel, uiState, onOpenList = openListOnLists)
                                        },
                                        onSaveFiltersAsList = listsViewModel?.let { { filters -> filtersToSave = filters } },
                                        filterListMode = listsViewModel?.let {
                                            listFilterMode(listMode, uiState, listsState, viewModel, it, onSaveAsList = { filters -> filtersToSave = filters }, onFailure = onListFailure)
                                        },
                                        filterPanelRequest = listFilterRequest,
                                        selectAnyItem = listMode is ListLibraryMode.AddBooks,
                                        onLibrarySearchQueryChanged = viewModel::onLibrarySearchQueryChanged,
                                        bookPageRequest = pendingBookPageItemId,
                                        onBookPageRequestHandled = { pendingBookPageItemId = null },
                                        contentTopInset = AppTopBarDefaults.contentInset +
                                            if (deskBarShown) deskBarHeight + AppLayout.headingGap else 0.dp,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }

                            TopLevelDestination.Lists -> if (listsViewModel != null) AppBackground(modifier = Modifier.fillMaxSize()) {
                                ListsRoute(
                                    state = listsState,
                                    uiState = uiState,
                                    viewModel = viewModel,
                                    listsViewModel = listsViewModel,
                                    contentTopInset = AppTopBarDefaults.contentInset,
                                    modifier = Modifier.fillMaxSize(),
                                    onOpenSeries = { series ->
                                        viewModel.openLibrarySource(series.sourceType)
                                        viewModel.onItemSelected(series)
                                    },
                                    tagKindOf = remember(tagSorting.sortingBySource) {
                                        val sortings = tagSorting.sortingBySource.orEmpty()
                                        val kindOf: (String) -> LibraryTagKind = { tag -> sortings.tagKindOf(tag) }
                                        kindOf
                                    },
                                    onOpenBookPage = { item ->
                                        pendingBookPageItemId = item.id
                                        viewModel.openLibrarySource(item.sourceType)
                                    },
                                )
                            }

                            TopLevelDestination.Bookmarks -> if (bookmarks != null) AppBackground(modifier = Modifier.fillMaxSize()) {
                                BookmarksRoute(
                                    bookmarks = bookmarks,
                                    uiState = uiState,
                                    coverImageUrlFor = viewModel::coverImageUrlFor,
                                    onCoverVisible = viewModel::ensureCoverCached,
                                    onOpenBook = viewModel::onItemSelected,
                                    contentTopInset = AppTopBarDefaults.contentInset,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }

                            TopLevelDestination.MyWords -> if (myWords != null) AppBackground(modifier = Modifier.fillMaxSize()) {
                                KatanaTabbedScreen(KatanaTab.Words, katanaTabs, Modifier.fillMaxSize()) {
                                    MyWordsRoute(
                                        myWords = myWords,
                                        uiState = uiState,
                                        onOpenBook = viewModel::onItemSelected,
                                        contentTopInset = AppTopBarDefaults.contentInset,
                                        modifier = Modifier.fillMaxSize(),
                                        coverImageUrlFor = viewModel::coverImageUrlFor,
                                        onCoverVisible = viewModel::ensureCoverCached,
                                    )
                                }
                            }

                            TopLevelDestination.Journal -> if (!classicJournal) {
                                KatanaJournalRoute(
                                    parts = rememberHomeParts(
                                        uiState, viewModel, journalSessions, readingGoal, onReadingGoalChange, myWords,
                                        openTopLevelFromHome, openBookPageFromHome, openDrawer,
                                    ),
                                    sessions = journalSessions,
                                    meanings = myWords?.meanings?.collectAsStateWithLifecycle()?.value.orEmpty(),
                                    onOpenNotes = { kind ->
                                        notesOpenAt = NotesOpenAt(
                                            key = System.nanoTime(),
                                            view = if (kind != null) NotesView.Kind else null,
                                            kind = kind,
                                            query = null,
                                            bookKey = null,
                                        )
                                        viewModel.onTopLevelSelected(TopLevelDestination.Notes)
                                    },
                                    onOlderJournal = { classicJournal = true },
                                    showBottomBar = !sourceNavigationUsesRail(),
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else KatanaTabbedScreen(KatanaTab.Journal, katanaTabs, Modifier.fillMaxSize()) {
                                // Every sitting: in Katana's look, over the tab bar with the Journal tab on.
                                KatanaOlderJournalLook {
                                    AppBackground(modifier = Modifier.fillMaxSize()) {
                                        BackHandler { classicJournal = false }
                                        // The heavy full journal snapshot (stats/timelines/catalog join) is
                                        // built in the background once the library has loaded (see
                                        // rememberWarmJournalSnapshot); until the first one, the lightweight
                                        // write-state stands in (the journal shows its books as loading).
                                        JournalScreen(
                                            snapshot = warmJournalSnapshot?.value ?: uiState.journalSnapshot,
                                            coverImageUrlProvider = viewModel::coverImageUrlFor,
                                            onCoverVisible = viewModel::ensureCoverCached,
                                            onDeleteItemJournal = viewModel::deleteItemJournal,
                                            onSaveJournalEntry = viewModel::saveJournalEntry,
                                            onOpenInLibrary = { item ->
                                                pendingBookPageItemId = item.id
                                                viewModel.openLibrarySource(item.sourceType)
                                            },
                                            contentTopInset = AppTopBarDefaults.contentInset,
                                            onScrolledChanged = { scrolled -> journalScrolled = scrolled },
                                            modifier = Modifier.fillMaxSize(),
                                            finishedLists = listsViewModel?.let { rememberJournalFinishedLists(it, uiState) }.orEmpty(),
                                            listCover = rememberJournalListCover(viewModel),
                                            marks = rememberJournalMarks(),
                                            onOpenBookmarks = bookmarks?.let {
                                                {
                                                    it.state.home()
                                                    viewModel.onTopLevelSelected(TopLevelDestination.Bookmarks)
                                                }
                                            },
                                            readingGoalMinutes = readingGoal,
                                            onReadingGoalChange = onReadingGoalChange,
                                        )
                                    }
                                }
                            }

                            TopLevelDestination.Settings -> SettingsRoute(
                                uiState = uiState,
                                viewModel = viewModel,
                                page = settingsPage,
                                onPageChanged = { page ->
                                    if (page == SettingsPage.Tags && settingsPage != page) tagsSettingsSource = uiState.selectedSource
                                    settingsPage = page
                                },
                                tagsPage = tagsViewModel?.let {
                                    rememberSettingsTagsPage(tagSorting, tagsSettingsSource) { source -> tagsSettingsSource = source }
                                },
                                kavitaReadingDirectionLibraries = kavitaReadingDirectionLibraries,
                                stumpReadingDirectionLibraries = stumpReadingDirectionLibraries,
                                kavitaReaderModeLibraries = kavitaReaderModeLibraries,
                                stumpReaderModeLibraries = stumpReaderModeLibraries,
                                updateState = updateState,
                                updateActions = updateActions,
                                onScrolledChanged = { scrolled -> settingsScrolled = scrolled },
                                contentTopInset = AppTopBarDefaults.contentInset,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
                Column(modifier = Modifier.align(Alignment.TopCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                    CompositionLocalProvider(LocalDrawerButtonDot provides (waitingUpdateVersion != null)) {
                        // The bar changes with the screen under it, on the screen's change.
                        AppBarSwitch(
                            targetState = uiState.topLevel,
                            contentAlignment = Alignment.TopCenter,
                            label = "topLevelTopBar",
                        ) { topLevel ->
                            when (topLevel) {
                                // Home draws its own header (the board's: title, layout button, menu badge).
                                TopLevelDestination.Home -> Unit

                                TopLevelDestination.Library -> AppBarSwitch(
                                    targetState = activeLibraryShelfBrowser,
                                    contentKey = { browser -> browser?.kind },
                                    contentAlignment = Alignment.TopCenter,
                                    label = "libraryTopBar",
                                ) { shelfBrowser ->
                                    if (shelfBrowser != null) {
                                        LibraryShelfBrowserTopBar(
                                            searchQuery = activeLibraryShelfSearchQuery,
                                            onSearchQueryChanged = { query -> activeLibraryShelfSearchQuery = query },
                                            onBack = { activeLibraryShelfBrowserKind = null },
                                            scrolled = libraryShelfBrowserViewState.scrolled,
                                            actions = if (currentAppWindowWidth() == AppWindowWidth.Compact) {
                                                {
                                                    LibraryShelfBrowserOptionsButton(
                                                        shelves = uiState.libraryShelvesState,
                                                        kind = shelfBrowser.kind,
                                                        viewState = libraryShelfBrowserViewState,
                                                        gridCellSizeDp = uiState.libraryGridCellSizeDp,
                                                        onGridCellSizeDpChanged = viewModel::onLibraryGridCellSizeChanged,
                                                        iconOnly = true,
                                                    )
                                                }
                                            } else {
                                                null
                                            },
                                        )
                                    } else {
                                        val sourceSyncTimes = rememberSourceSyncTimes()
                                        LibraryTopBar(
                                            syncStatus = librarySyncStatus(
                                                source = uiState.selectedSource,
                                                syncTimes = sourceSyncTimes,
                                                pending = uiState.pendingRemoteSyncSummary,
                                                offline = uiState.selectedSourceConnectivity == SourceConnectivityState.Offline,
                                                syncing = uiState.libraryRefreshTopBarState().isRefreshing,
                                            ),
                                            selectedSource = uiState.selectedSource,
                                            sourceConnectivity = uiState.selectedSourceConnectivity,
                                            searchQuery = uiState.selectedLibrarySearchQuery,
                                            contextTitle = uiState.selectedLibraryContextTitle,
                                            downloadSelectionState = LibraryDownloadSelectionTopBarState(
                                                isSelectionMode = isLibraryDownloadSelectionMode,
                                                selectedCount = selectedDownloadItemIdSet.size,
                                                selectableCount = effectiveSelectableDownloadItemIds.size,
                                            ),
                                            refreshState = uiState.libraryRefreshTopBarState(),
                                            onSourceConnectivityClick = viewModel::retrySelectedSourceConnection,
                                            onDrawerClick = openDrawer,
                                            onSearchQueryChanged = viewModel::onLibrarySearchQueryChanged,
                                            onSearchFieldClick = { librarySearchPanel.open(uiState.selectedLibrarySearchQuery) },
                                            onSearchFieldBounds = { bounds -> librarySearchPanel.anchor = bounds },
                                            onRefreshClick = viewModel::refreshSelectedRemoteLibrary,
                                            downloadsButtonState = viewModel.downloadsSnapshot.buttonState,
                                            onDownloadsClick = viewModel::showDownloadsSheet,
                                            onDownloadSelectionModeChanged = ::updateLibraryDownloadSelectionMode,
                                            onSelectAllDownloadItems = ::selectAllLibraryDownloadItems,
                                            onDownloadSelectedItems = ::downloadSelectedLibraryItems,
                                            onMarkSelectedRead = ::markSelectedLibraryItemsRead,
                                            addingToList = (listMode as? ListLibraryMode.AddBooks)?.listName,
                                            onDoneAdding = ::doneAddingBooks,
                                            onAddSelectedToList = listsViewModel?.let {
                                                {
                                                    val selectedItems = effectiveSelectableDownloadItems
                                                        .filter { item -> item.id in selectedDownloadItemIdSet }
                                                    if (selectedItems.isNotEmpty()) {
                                                        addToListFromBookPage = false
                                                        addToListItems = selectedItems
                                                        updateLibraryDownloadSelectionMode(false)
                                                    }
                                                }
                                            },
                                            onImportLocalFileClick = onImportLocalFileClick,
                                            // The phone's bottom bar has no Lists tab: Lists open from Library's "•••".
                                            onOpenListsClick = if (sourceNavigationUsesRail()) {
                                                null
                                            } else {
                                                { viewModel.onTopLevelSelected(TopLevelDestination.Lists) }
                                            },
                                            onLeaveSeries = viewModel::onBackPressed,
                                            showSelectionTip = librarySelectionTip.shouldShow,
                                            // Until the screen reports, the saved scroll position says.
                                            scrolled = libraryScrolled[uiState.libraryBrowseContextKey]
                                                ?: viewModel.libraryScrollPositionFor(uiState.libraryBrowseContextKey).let { position ->
                                                    position.index > 0 || position.offset > 0
                                                },
                                        )
                                    }
                                }

                                TopLevelDestination.Lists -> if (listsViewModel != null) {
                                    ListsTopBar(
                                        state = listsState,
                                        listsViewModel = listsViewModel,
                                        onDrawerClick = openDrawer,
                                        catalog = uiState.items,
                                    )
                                }

                                TopLevelDestination.Bookmarks -> if (bookmarks != null) {
                                    BookmarksTopBar(bookmarks, uiState, onOpenBook = viewModel::onItemSelected, onDrawerClick = openDrawer)
                                }

                                TopLevelDestination.MyWords -> if (myWords != null) {
                                    MyWordsTopBar(myWords, uiState, onOpenBook = viewModel::onItemSelected, onDrawerClick = openDrawer)
                                }

                                TopLevelDestination.Journal -> if (classicJournal) {
                                    KatanaOlderJournalLook {
                                        JournalTopBar(
                                            onDrawerClick = openDrawer,
                                            scrolled = journalScrolled,
                                            onBack = { classicJournal = false },
                                        )
                                    }
                                }

                                TopLevelDestination.Notes -> Unit

                                TopLevelDestination.Settings -> SettingsTopBar(
                                    title = if (settingsUsesSidePane) null else settingsPage?.title,
                                    onDrawerClick = openDrawer,
                                    onBack = if (settingsPage != null && !settingsUsesSidePane) {
                                        { settingsPage = settingsPage?.parent }
                                    } else {
                                        null
                                    },
                                    scrolled = settingsScrolled,
                                )
                            }
                        }
                    }
                    if (deskBar != null) {
                        KatanaDeskSyncBar(
                            activity = deskBar,
                            modifier = Modifier.onSizeChanged { size -> deskBarHeight = with(density) { size.height.toDp() } },
                        )
                    }
                }
                if (uiState.topLevel == TopLevelDestination.Library && activeLibraryShelfBrowser == null) {
                    LibrarySearchPanelHost(
                        controller = librarySearchPanel,
                        uiState = uiState,
                        coverImageUrlProvider = viewModel::coverImageUrlFor,
                        onSearchQueryChanged = viewModel::onLibrarySearchQueryChanged,
                        onFiltersChanged = { filters -> viewModel.onLibraryFiltersChanged(filters, persist = listMode == null) },
                        onOpenItem = viewModel::onItemSelected,
                    )
                }
                if (listsViewModel != null) {
                    KeepListBooksDownloaded(listsViewModel, uiState, onQueue = viewModel::onKeepDownloaded)
                }
                val saving = filtersToSave
                if (saving != null && listsViewModel != null) {
                    SaveFiltersAsListDialog(
                        filters = saving,
                        uiState = uiState,
                        listsViewModel = listsViewModel,
                        onOpenList = openListOnLists,
                        onDismiss = { filtersToSave = null },
                        onCreated = if (listMode is ListLibraryMode.NewSmart) {
                            { listId -> endListLibraryMode(listsState, viewModel, openListId = listId) }
                        } else {
                            null
                        },
                    )
                }
                val addToList = addToListItems
                if (addToList != null && listsViewModel != null) {
                    AddToListHost(
                        items = addToList,
                        libraryItems = uiState.items,
                        grimmoryConnected = uiState.grimmoryConnection.hasStoredSession,
                        kavitaConnected = uiState.kavitaConnection.hasStoredSession,
                        listsViewModel = listsViewModel,
                        onDismiss = { addToListItems = null },
                        onBack = if (addToListFromBookPage) {
                            { addToListItems = null }
                        } else {
                            null
                        },
                    )
                }
                if (viewModel.isDownloadsSheetVisible) {
                    val keptBooks = rememberKeptBooksForSheet(viewModel)
                    DownloadsSheet(
                        snapshot = viewModel.downloadsSnapshot,
                        itemResolver = { itemId ->
                            uiState.items.firstOrNull { item -> item.id == itemId }
                        },
                        coverImageUrlProvider = viewModel::coverImageUrlFor,
                        onCoverVisible = viewModel::ensureCoverCached,
                        onDismiss = viewModel::hideDownloadsSheet,
                        onCancel = viewModel::cancelDownload,
                        onRemove = viewModel::removeDownload,
                        onRetry = viewModel::retryDownload,
                        onClearCompleted = viewModel::clearCompletedDownloads,
                        onReadEntry = viewModel::openDownloadedEntry,
                        onOpenBookPage = { itemId, source ->
                            pendingBookPageItemId = itemId
                            viewModel.hideDownloadsSheet()
                            viewModel.openLibrarySource(source)
                        },
                        keptBooks = keptBooks.snapshot,
                        keptBookActions = keptBooks.actions,
                    )
                }
            }
        }
    }
    }
}

@Composable
private fun SettingsRoute(
    uiState: AppUiState,
    viewModel: AppViewModel,
    page: SettingsPage?,
    onPageChanged: (SettingsPage?) -> Unit,
    kavitaReadingDirectionLibraries: List<ReadingDirectionLibraryUiState>,
    stumpReadingDirectionLibraries: List<ReadingDirectionLibraryUiState>,
    kavitaReaderModeLibraries: List<ReaderModeLibraryUiState>,
    stumpReaderModeLibraries: List<ReaderModeLibraryUiState>,
    updateState: AppUpdateState,
    updateActions: AppUpdateActions,
    onScrolledChanged: (Boolean) -> Unit,
    contentTopInset: Dp = 0.dp,
    modifier: Modifier = Modifier,
    tagsPage: SettingsTagsPage? = null,
) {
    val context = LocalContext.current
    val versionName = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
    }
    val sources = rememberSourceSettingsEntries(
        uiState = uiState,
        viewModel = viewModel,
        onSignOut = LocalAppSettingsTools.current?.let { tools -> tools::signOut },
        kavitaReadingDirectionLibraries = kavitaReadingDirectionLibraries,
        stumpReadingDirectionLibraries = stumpReadingDirectionLibraries,
        kavitaReaderModeLibraries = kavitaReaderModeLibraries,
        stumpReaderModeLibraries = stumpReaderModeLibraries,
    )
    AppBackground(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.background,
    ) {
        SettingsScreen(
            page = page,
            onPageChanged = onPageChanged,
            themeMode = uiState.themeMode,
            onThemeModeSelected = viewModel::onThemeModeSelected,
            sources = sources,
            sourceOrder = uiState.sourceOrder,
            onSourceOrderChanged = viewModel::reorderSources,
            libraryFilterPanelsBySource = SourceType.entries.associateWith { sourceType ->
                resolveLibraryFilterPanels(
                    sourceType = sourceType,
                    preferredPanels = uiState.libraryFilterPanelsBySource[sourceType],
                )
            },
            onLibraryFilterPanelsChanged = viewModel::onLibraryFilterPanelsChanged,
            syncSettings = uiState.pendingRemoteSyncSummary.toSyncSettingsUiState(),
            onRetrySync = viewModel::retryPendingRemoteSync,
            onKeepUploadsOnDevice = viewModel::keepGoneUploadsOnDevice,
            onLibraryDirectionSelected = viewModel::onLibraryDirectionSelected,
            onLibraryReaderModeSelected = viewModel::onLibraryReaderModeSelected,
            versionName = versionName,
            contentTopInset = contentTopInset,
            updateState = updateState,
            updateActions = updateActions,
            onScrolledChanged = onScrolledChanged,
            tagsPage = tagsPage,
            tools = rememberSettingsTools(uiState, viewModel),
        )
    }
}

private fun AppPendingRemoteSyncSummary.toSyncSettingsUiState(): SyncSettingsUiState = SyncSettingsUiState(
    pendingCount = totalCount,
    queuedCount = queuedCount,
    failedCount = failedCount,
    waitingSinceLabel = groups.flatMap { it.items }.mapNotNull { it.updatedAtEpochMillis }.minOrNull()?.let { shortDayLabel(it) },
    lastAttemptLabel = groups.mapNotNull { it.lastAttempt?.attemptedAtEpochMillis }.maxOrNull()?.let { formatSettingsMoment(it) },
    sourceGroups = groups.map { group ->
        SyncSettingsSourceGroup(
            sourceLabel = group.sourceType.displayName(),
            stateLabel = group.syncStatusLabel(),
            queuedCount = group.queuedCount,
            failedCount = group.failedCount,
            lastAttemptLabel = group.lastAttempt?.attemptedAtEpochMillis?.let { attemptedAt ->
                "Last attempt: ${attemptedAt.toSettingsDateTimeLabel()}"
            },
            lastError = group.lastAttempt?.errorMessage,
            items = group.items.map { item ->
                SyncSettingsItemRow(
                    title = item.itemTitle,
                    subtitle = item.itemSubtitle,
                    artifactLabel = item.artifact.settingsLabel(),
                    stateLabel = item.state.settingsLabel(),
                    updatedAtLabel = item.updatedAtEpochMillis?.let { updatedAt -> "since ${shortDayLabel(updatedAt)}" },
                )
            },
        )
    },
    goneItems = goneItems
        .sortedWith(compareBy({ item -> item.itemTitle.lowercase() }, { item -> item.artifact.ordinal }))
        .map { item ->
            SyncSettingsGoneItem(
                bookKey = item.itemId,
                title = item.itemTitle,
                sourceLabel = item.sourceType.displayName(),
                artifactLabel = item.artifact.settingsLabel(),
            )
        },
)

private fun AppPendingRemoteSyncSourceGroup.syncStatusLabel(): String = when {
    failedCount > 0 -> "Needs retry"
    connectivityState == SourceConnectivityState.Offline -> "Offline"
    connectivityState == SourceConnectivityState.Checking -> "Checking"
    connectivityState == SourceConnectivityState.Online -> "Online"
    else -> "Queued"
}

private fun RemoteSyncArtifact.settingsLabel(): String = when (this) {
    RemoteSyncArtifact.PROGRESS -> "Progress"
    RemoteSyncArtifact.JOURNAL_ENTRY -> "Journal entry"
    RemoteSyncArtifact.READING_SESSION -> "Reading session"
}

private fun AppPendingRemoteSyncItemState.settingsLabel(): String = when (this) {
    AppPendingRemoteSyncItemState.QUEUED -> "Queued"
    AppPendingRemoteSyncItemState.FAILED -> "Failed"
}

private fun Long.toSettingsDateTimeLabel(): String =
    DateFormat.getDateInstance(DateFormat.SHORT).format(Date(this)) + ", " + DeviceClock.format(this)

/** The older journal (Every sitting) and its top bar in Katana's look: Home's colour, dark or light as the app is. */
@Composable
private fun KatanaOlderJournalLook(home: AppHomeViewModel = hiltViewModel(), content: @Composable () -> Unit) {
    val colour by home.preferences.colour.collectAsStateWithLifecycle()
    val dark = MaterialTheme.colorScheme.background.luminance() < OLDER_JOURNAL_DARK
    KatanaOlderJournalTheme(colour = colour, dark = dark, content = content)
}

private const val OLDER_JOURNAL_DARK = 0.5f
