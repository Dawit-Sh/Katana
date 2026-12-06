package com.example.unifiedreader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import com.example.unifiedreader.ui.theme.AppMotion
import com.example.unifiedreader.core.model.SourceType
import kotlinx.coroutines.delay
import androidx.lifecycle.repeatOnLifecycle
import android.content.ComponentCallbacks2
import android.content.ContentResolver
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.example.unifiedreader.feature.annotations.LocalNoteKinds
import com.example.unifiedreader.feature.annotations.LocalNoteSheetFonts
import com.example.unifiedreader.feature.home.KatanaNoteSheetFonts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.unifiedreader.feature.library.LibraryViewMode
import com.example.unifiedreader.feature.library.LocalLibraryCoverGeneration
import com.example.unifiedreader.feature.library.VisibleResolvedLibraryCover
import com.example.unifiedreader.feature.library.rememberLibraryCoverColors
import com.example.unifiedreader.feature.reader.core.ReaderDownloadAgain
import com.example.unifiedreader.feature.reader.core.ReaderHost
import com.example.unifiedreader.feature.reader.core.ReaderNavigationActions
import com.example.unifiedreader.feature.updates.AppUpdateActions
import com.example.unifiedreader.feature.updates.AppUpdateController
import com.example.unifiedreader.feature.updates.AppUpdateHost
import com.example.unifiedreader.feature.updates.AppUpdateState
import com.example.unifiedreader.feature.updates.rememberAppUpdateActions
import com.example.unifiedreader.ui.components.AppBackground
import com.example.unifiedreader.ui.components.AppScreenBack
import com.example.unifiedreader.ui.components.AppScreenHost
import com.example.unifiedreader.ui.components.LocalAppToastState
import com.example.unifiedreader.ui.theme.AppCoverAccentTheme
import com.example.unifiedreader.ui.theme.ApplyLaunchSplashTheme
import com.example.unifiedreader.ui.theme.UnifiedReaderTheme
import com.example.unifiedreader.ui.theme.applyAndroidThemeMode
import com.example.unifiedreader.feature.translation.LocalTranslationService
import com.example.unifiedreader.feature.dictionary.LocalDictionary
import com.example.unifiedreader.feature.dictionary.LocalOpenDictionarySettings
import com.example.unifiedreader.feature.settings.LocalReaderComfortPreferences
import com.example.unifiedreader.feature.settings.LocalReadingGoalStore
import kotlinx.coroutines.flow.MutableStateFlow

@Composable
fun UnifiedReaderRoute(
    // Settings' look for new books, Storage, backup, Sign out, and the Downloads sheet's "On this device".
    settingsTools: AppSettingsToolsViewModel = hiltViewModel(),
    // Every book's marks, for the Bookmarks screen.
    bookmarks: AppBookmarksViewModel = hiltViewModel(),
    // The saved words, for My words.
    myWords: AppMyWordsViewModel = hiltViewModel(),
    // The readers' shared settings, for Settings › Reading; the daily goal for the side menu and the Journal too.
    readerDisplay: AppReaderDisplayViewModel = hiltViewModel(),
    // The offline dictionary, for the readers' Dictionary card and Settings › Reading.
    dictionary: AppDictionaryViewModel = hiltViewModel(),
    // Folders and Find books on this device, for the library's "•••" and the start screen.
    localBooks: AppLocalBooksViewModel = hiltViewModel(),
) {
    val viewModel: AppViewModel = hiltViewModel()
    val updates: AppUpdatesViewModel = hiltViewModel()
    val lists: AppListsViewModel = hiltViewModel()
    val tags: AppLibraryTagsViewModel = hiltViewModel()
    val translation: AppTranslationViewModel = hiltViewModel()
    val context = LocalContext.current
    val localBookActions = rememberLocalBookActions(localBooks = localBooks, viewModel = viewModel)
    val localFileImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            importDocumentIntoApp(
                contentResolver = context.contentResolver,
                viewModel = viewModel,
                uri = uri,
            )
        }
    }

    CompositionLocalProvider(
        LocalTranslationService provides translation.service,
        LocalDictionary provides dictionary.dictionary,
        // The Dictionary card's Open Settings: leaves the book for Settings, where Reading has the download.
        LocalOpenDictionarySettings provides {
            if (viewModel.uiState.activeReader != null) viewModel.onBackPressed()
            viewModel.onTopLevelSelected(TopLevelDestination.Settings)
        },
        LocalAppSettingsTools provides settingsTools,
        LocalLocalBookActions provides localBookActions,
        LocalReaderComfortPreferences provides readerDisplay.preferences.comfort,
        LocalReadingGoalStore provides readerDisplay.preferences.readingGoal,
    ) {
        UnifiedReaderAppContent(
            viewModel = viewModel,
            onImportLocalFileClick = {
                localFileImportLauncher.launch(
                    arrayOf("*/*"),
                )
            },
            updateController = updates.controller,
            listsViewModel = lists,
            tagsViewModel = tags,
            bookmarks = bookmarks.screen,
            myWords = myWords.screen,
        )
    }
}

@Composable
fun UnifiedReaderAppContent(
    viewModel: AppViewModel,
    onImportLocalFileClick: () -> Unit,
    updateController: AppUpdateController? = null,
    listsViewModel: AppListsViewModel? = null,
    tagsViewModel: AppLibraryTagsViewModel? = null,
    bookmarks: AppBookmarksScreen? = null,
    myWords: AppMyWordsScreen? = null,
) {
    val uiState = viewModel.uiState
    val updateStateFlow = remember(updateController) {
        updateController?.state ?: MutableStateFlow(AppUpdateState())
    }
    val updateState by updateStateFlow.collectAsStateWithLifecycle()
    val updateActions = updateController?.let { controller -> rememberAppUpdateActions(controller) }
        ?: remember { AppUpdateActions() }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var libraryViewMode by rememberSaveable { mutableStateOf(LibraryViewMode.Grid) }

    DisposableEffect(context, viewModel) {
        val applicationContext = context.applicationContext
        val callbacks = object : ComponentCallbacks2 {
            override fun onConfigurationChanged(newConfig: Configuration) = Unit

            override fun onLowMemory() {
                viewModel.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
            }

            override fun onTrimMemory(level: Int) {
                viewModel.onTrimMemory(level)
            }
        }
        applicationContext.registerComponentCallbacks(callbacks)
        onDispose {
            applicationContext.unregisterComponentCallbacks(callbacks)
        }
    }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onAppResumed()
            } else if (event == Lifecycle.Event.ON_STOP) {
                viewModel.onAppStopped()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    UnifiedReaderTheme(themeMode = uiState.themeMode) {
        DisposableEffect(uiState.themeMode) {
            applyAndroidThemeMode(uiState.themeMode)
            onDispose { }
        }
        ApplyLaunchSplashTheme(uiState.themeMode)
        // The start flow: the first launch, "Add a server", Connect on an empty library.
        var sourceStartRequest by rememberSourceStartRequest(uiState)
        val isReaderMode = uiState.activeReader != null && uiState.selectedItem != null
        // Leaving the reader is handled by the screen host below, with the predictive gesture.
        BackHandler(
            enabled = uiState.selectedKavitaSeriesKey != null ||
                uiState.selectedStumpSeriesKey != null,
            onBack = viewModel::onBackPressed,
        )
        // One toast state for the app: the shell, a book and every sheet show it where they are.
        // His note kinds for the readers' note chips: Katana Desk's when it keeps them, else the phone's own.
        // The readers' note sheet in the board's Geist, like the card edit sheet in Notes.
        CompositionLocalProvider(
            LocalAppToastState provides viewModel.toasts,
            LocalNoteKinds provides rememberNoteKinds(),
            LocalNoteSheetFonts provides KatanaNoteSheetFonts,
        ) {
            AppBackground(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background,
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    val rootScreen = if (isReaderMode) {
                        AppRootScreen.Reader(itemId = uiState.selectedItem!!.id)
                    } else {
                        AppRootScreen.Shell
                    }
                    AppScreenHost(
                        screen = rootScreen,
                        // The reader that is closing keeps drawing its book while it fades.
                        frame = uiState.selectedItem,
                        back = if (isReaderMode) AppScreenBack(AppRootScreen.Shell, viewModel::onBackPressed) else null,
                        // One reader slot: the next book in a series replaces the open one in place.
                        contentKey = { screen -> screen is AppRootScreen.Reader },
                        modifier = Modifier.fillMaxSize(),
                    ) { screen, readerItem ->
                        if (screen is AppRootScreen.Reader && readerItem != null) {
                            // The reader's accent (slider fills, selected states) is the book's cover colour.
                            AppCoverAccentTheme(rememberLibraryCoverColors(readerItem, viewModel::coverImageUrlFor)) {
                                ProvideQuoteCover(readerItem, viewModel::coverImageUrlFor) {
                                    ReaderHost(
                                        item = readerItem,
                                        factories = viewModel.readerFactories,
                                        onBack = viewModel::onBackPressed,
                                        readerWorkCoordinator = viewModel.readerWorkCoordinator,
                                        navigationActions = ReaderNavigationActions(
                                            onRequestNextInSeries = viewModel::onReaderNextRequested,
                                            onRequestCompletion = viewModel::onReaderCompletionRequested,
                                            currentOpenMode = uiState.selectedReaderOpenMode,
                                        ),
                                        cover = { coverItem, modifier ->
                                            VisibleResolvedLibraryCover(
                                                item = coverItem,
                                                coverImageUrlProvider = viewModel::coverImageUrlFor,
                                                onCoverVisible = viewModel::ensureCoverCached,
                                                modifier = modifier,
                                            )
                                        },
                                        downloadAgain = ReaderDownloadAgain(
                                            isDownloaded = { book -> book.id in uiState.downloadedRemoteItemIds },
                                            start = viewModel::onDownloadAgain,
                                        ),
                                    )
                                }
                            }
                        } else {
                            // Remote covers are asked for again after a reset or a catalog sync.
                            val coverGeneration by viewModel.coverResetGeneration.collectAsStateWithLifecycle()
                            CompositionLocalProvider(LocalLibraryCoverGeneration provides coverGeneration) {
                                UnifiedReaderScaffold(
                                    uiState = uiState,
                                    libraryViewMode = libraryViewMode,
                                    onLibraryViewModeChanged = { libraryViewMode = it },
                                    onImportLocalFileClick = onImportLocalFileClick,
                                    viewModel = viewModel,
                                    updateState = updateState,
                                    updateActions = updateActions,
                                    onStartSource = { request -> sourceStartRequest = request },
                                    listsViewModel = listsViewModel,
                                    tagsViewModel = tagsViewModel,
                                    bookmarks = bookmarks,
                                    myWords = myWords,
                                )
                            }
                        }
                    }
                    // Adding a server comes over the screen like a peer screen (fading in as it grows from
                    // 0.98) and leaves the same way backwards; the last request keeps drawing while it goes.
                    val startRequest = sourceStartRequest?.takeIf { !isReaderMode }
                    val shownStartRequest = remember { mutableStateOf(startRequest) }
                    if (startRequest != null) shownStartRequest.value = startRequest
                    AnimatedVisibility(
                        visible = startRequest != null,
                        enter = fadeIn(AppMotion.pageFadeIn()) +
                            scaleIn(AppMotion.pageMove(), initialScale = AppMotion.pageInitialScale),
                        exit = fadeOut(AppMotion.pageFadeAway()) +
                            scaleOut(AppMotion.pageMove(), targetScale = AppMotion.pageInitialScale),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        shownStartRequest.value?.let { request ->
                            SourceStartHost(
                                request = request,
                                uiState = uiState,
                                viewModel = viewModel,
                                onImportLocalFileClick = onImportLocalFileClick,
                                onFinished = { sourceStartRequest = null },
                            )
                        }
                    }
                    ProgressSyncNoticeToast(
                        notice = uiState.progressSyncNotice,
                        viewModel = viewModel,
                    )
                    KatanaDeskHost()
                    ReaderFinishedHost(
                        uiState = uiState,
                        viewModel = viewModel,
                        listsViewModel = listsViewModel,
                    )
                    ProgressOfferHost(
                        prompt = uiState.progressOfferPrompt,
                        store = viewModel.readerSessionStore,
                        onAnswer = viewModel::answerProgressOffer,
                        onDismiss = viewModel::dismissProgressOffer,
                    )
                    MarkRemovalHoldHost()
                    KeepReaderListContext(uiState = uiState, viewModel = viewModel)
                    val isLibraryVisible = !isReaderMode &&
                        uiState.topLevel == TopLevelDestination.Library &&
                        !viewModel.isDownloadsSheetVisible &&
                        uiState.readerCompletionState == null
                    LibraryAutoRefresh(
                        isLibraryVisible = isLibraryVisible,
                        selectedSource = uiState.selectedSource,
                        isSourceConnected = uiState.remoteConnection(uiState.selectedSource)?.hasStoredSession == true,
                        onLibraryShown = viewModel::onLibraryShown,
                    )
                    if (updateController != null) {
                        AppUpdateHost(
                            controller = updateController,
                            state = updateState,
                            actions = updateActions,
                            isReaderOpen = isReaderMode,
                            isLibraryVisible = isLibraryVisible,
                        )
                    }
                }
            }
        }
    }
}

/** The two screens at the root: the app shell (library, journal, settings) or a book. */
private sealed interface AppRootScreen {
    data object Shell : AppRootScreen

    data class Reader(val itemId: String) : AppRootScreen
}

/** A failed progress sync becomes an error toast with Retry; the state's notice is then cleared. */
@Composable
private fun ProgressSyncNoticeToast(
    notice: AppProgressSyncNotice?,
    viewModel: AppViewModel,
) {
    if (notice == null) return
    LaunchedEffect(notice.id) {
        viewModel.toasts.show(AppToasts.syncFailure(notice, onRetry = viewModel::retryPendingRemoteSync))
        viewModel.dismissProgressSyncNotice(notice.id)
    }
}

internal fun importDocumentIntoApp(
    contentResolver: ContentResolver,
    viewModel: AppViewModel,
    uri: Uri,
) {
    runCatching {
        contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )
    }
    viewModel.onDocumentImported(uri)
}

/**
 * Each time the library shows while the app is in front (the app opening or coming back, another
 * source, a reader or sheet closed), after it settles: the view model refreshes it if it is due.
 */
@Composable
private fun LibraryAutoRefresh(
    isLibraryVisible: Boolean,
    selectedSource: SourceType,
    isSourceConnected: Boolean,
    onLibraryShown: () -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, isLibraryVisible, selectedSource, isSourceConnected) {
        if (!isLibraryVisible || !isSourceConnected) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // After the library has presented, so the refresh never competes with cold start.
            delay(LIBRARY_AUTO_REFRESH_SETTLE_MILLIS)
            onLibraryShown()
        }
    }
}

private const val LIBRARY_AUTO_REFRESH_SETTLE_MILLIS = 2_000L
