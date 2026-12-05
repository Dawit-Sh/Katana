package com.example.unifiedreader

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.model.primaryAuthor
import com.example.unifiedreader.core.model.remoteItemId
import com.example.unifiedreader.feature.annotations.SavedWord
import com.example.unifiedreader.feature.annotations.WordState
import com.example.unifiedreader.feature.annotations.meaningLine
import com.example.unifiedreader.feature.annotations.wordState
import com.example.unifiedreader.feature.home.CoverStandIn
import com.example.unifiedreader.feature.home.HomeActions
import com.example.unifiedreader.feature.home.HomeBookRef
import com.example.unifiedreader.feature.home.HomeColour
import com.example.unifiedreader.feature.home.HomeCover
import com.example.unifiedreader.feature.home.HomeDashboard
import com.example.unifiedreader.feature.home.HomeKept
import com.example.unifiedreader.feature.home.HomeLayout
import com.example.unifiedreader.feature.home.HomePreferences
import com.example.unifiedreader.feature.home.HomeScreen
import com.example.unifiedreader.feature.home.HomeSource
import com.example.unifiedreader.feature.home.HomeUiModel
import com.example.unifiedreader.feature.home.HomeWord
import com.example.unifiedreader.feature.home.HomeWordBook
import com.example.unifiedreader.feature.home.HomeWordState
import com.example.unifiedreader.feature.home.LocalHomeDashboard
import com.example.unifiedreader.feature.library.VisibleResolvedLibraryCover
import com.example.unifiedreader.journal.JournalReadingSession
import com.example.unifiedreader.ui.components.AppToastIcon
import com.example.unifiedreader.ui.components.AppToastMessage
import com.example.unifiedreader.ui.components.LocalAppToastState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Home's own state: the desk's figures, the layout and colour kept on this phone, and the pairing sheet. */
@HiltViewModel
class AppHomeViewModel @Inject constructor(
    @ApplicationContext context: Context,
    val dashboard: KatanaDeskDashboardRepository,
    private val deskSheet: KatanaDeskSheetState,
) : ViewModel() {
    val preferences = HomePreferences(context)

    init {
        dashboard.start()
    }

    fun refresh() = dashboard.refresh()

    fun pair() = deskSheet.show()
}

/**
 * Home, the first screen: the desk's figures when paired (kept on the phone, with their age when the desk can't be
 * reached), else the phone's own reading from its journal, else the pair card; the saved words for the word web;
 * every tap through the app's own opening, library, journal and words.
 */
@Composable
internal fun HomeRoute(
    uiState: AppUiState,
    viewModel: AppViewModel,
    sessions: List<JournalReadingSession>,
    readingGoal: Int,
    onReadingGoalChange: ((Int) -> Unit)?,
    myWords: AppMyWordsScreen?,
    onOpenTopLevel: (TopLevelDestination) -> Unit,
    onOpenBookPage: (ReadableItem) -> Unit,
    onOpenMenu: (() -> Unit)?,
    showBottomBar: Boolean,
    modifier: Modifier = Modifier,
    home: AppHomeViewModel = hiltViewModel(),
) {
    LaunchedEffect(home) { home.refresh() }
    val desk by home.dashboard.state.collectAsStateWithLifecycle()
    val layout by home.preferences.layout.collectAsStateWithLifecycle()
    val colour by home.preferences.colour.collectAsStateWithLifecycle()
    val words = myWords?.words?.collectAsStateWithLifecycle()?.value.orEmpty()
    val meanings = myWords?.meanings?.collectAsStateWithLifecycle()?.value.orEmpty()
    // The clock for "2 h ago" and the greeting, a tick a minute.
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(MINUTE_MILLIS)
            value = System.currentTimeMillis()
        }
    }
    val itemsById = remember(uiState.items) { uiState.items.associateBy(ReadableItem::id) }
    val resolve: (HomeBookRef) -> ReadableItem? = remember(itemsById) {
        { ref -> itemsById[ref.bookId] ?: itemsById[SourceType.KATANA_DESK.remoteItemId(ref.bookId)] }
    }
    // The phone's own figures, for a phone with no desk (or a desk with no Home figures), off the main thread.
    val needsLocal = desk is DeskDashboardState.NotPaired || desk is DeskDashboardState.OlderDesk
    val local by produceState<HomeDashboard?>(null, needsLocal, sessions, readingGoal, now / LOCAL_REFRESH_MILLIS, words.size) {
        value = if (!needsLocal || sessions.none { it.durationMillis > 0L }) {
            null
        } else {
            withContext(Dispatchers.Default) {
                LocalHomeDashboard.from(
                    sessions = sessions,
                    goalMinutes = readingGoal,
                    nowEpochMillis = System.currentTimeMillis(),
                    zone = ZoneId.systemDefault(),
                    authorOf = { id -> itemsById[id]?.bookMetadata?.primaryAuthor().orEmpty() },
                    kept = HomeKept(words = words.size.toLong()),
                )
            }
        }
    }
    val (dashboard, source) = when (val state = desk) {
        DeskDashboardState.NotPaired -> local to HomeSource.Phone
        DeskDashboardState.OlderDesk -> local to HomeSource.OlderDesk
        is DeskDashboardState.Waiting -> null to if (state.failed && !state.checking) HomeSource.Unreachable else HomeSource.Loading
        is DeskDashboardState.Ready -> state.dashboard to if (state.fresh) HomeSource.Desk else HomeSource.Cached(state.savedAt, state.checking)
    }
    val wordBooks = remember(words, meanings, uiState.progressByItemId) { homeWordBooks(words, meanings) { id -> uiState.progressByItemId[id]?.fraction?.toDouble() ?: 0.0 } }
    val model = HomeUiModel(
        dashboard = dashboard,
        source = source,
        layout = layout,
        colour = colour,
        goalMinutes = dashboard?.goal?.minutes?.takeIf { source is HomeSource.Desk || source is HomeSource.Cached } ?: readingGoal,
        wordBooks = wordBooks,
        nowEpochMillis = now,
    )
    val toasts = LocalAppToastState.current
    val notHere: () -> Unit = { toasts?.show(AppToastMessage(text = "That book isn't on this phone's list yet. It comes with the next sync.", icon = AppToastIcon.Error)) }
    val actions = object : HomeActions {
        override fun openBook(book: HomeBookRef) {
            val item = resolve(book)
            if (item == null) showInLibrary(book) else viewModel.onItemSelected(item)
        }

        override fun downloadBook(book: HomeBookRef) {
            val item = resolve(book)
            if (item == null) notHere() else viewModel.onDownloadRemoteItem(item)
        }

        override fun canDownload(book: HomeBookRef): Boolean {
            val item = resolve(book) ?: return false
            return item.sourceType != SourceType.LOCAL && item.id !in uiState.downloadedRemoteItemIds && item.id !in uiState.locallyAvailableRemoteItemIds
        }

        override fun showInLibrary(book: HomeBookRef) {
            val item = resolve(book)
            if (item != null) {
                onOpenBookPage(item)
            } else {
                notHere()
                openLibrary()
            }
        }

        override fun openLibrary() {
            if (source is HomeSource.Desk || source is HomeSource.Cached) viewModel.openLibrarySource(SourceType.KATANA_DESK) else onOpenTopLevel(TopLevelDestination.Library)
        }

        override fun openLists() = onOpenTopLevel(TopLevelDestination.Lists)

        override fun openWords() {
            myWords?.state?.home()
            onOpenTopLevel(TopLevelDestination.MyWords)
        }

        override fun openSettings() = onOpenTopLevel(TopLevelDestination.Settings)

        override fun openJournal() = onOpenTopLevel(TopLevelDestination.Journal)

        override fun openMenu() {
            onOpenMenu?.invoke()
        }

        override fun pair() = home.pair()

        override fun retry() = home.refresh()

        override fun setLayout(layout: HomeLayout) = home.preferences.setLayout(layout)

        override fun setColour(colour: HomeColour) = home.preferences.setColour(colour)

        override fun setGoal(minutes: Int) {
            onReadingGoalChange?.invoke(minutes)
        }

        override fun openWordInBook(word: HomeWord) {
            val item = itemsById[word.itemId]
            if (item == null) {
                notHere()
                return
            }
            word.locatorJson?.takeIf(String::isNotEmpty)?.let { locator -> myWords?.openAt(item.id, locator) }
            viewModel.onItemSelected(item)
        }

        override fun reviewWord(word: HomeWord, known: Boolean) {
            myWords?.reviewWord(word.id, known)
        }
    }
    val cover: HomeCover = remember(resolve) {
        { book, coverModifier ->
            val item = resolve(book)
            if (item == null) {
                CoverStandIn(book, coverModifier)
            } else {
                VisibleResolvedLibraryCover(
                    item = item,
                    coverImageUrlProvider = viewModel::coverImageUrlFor,
                    onCoverVisible = viewModel::ensureCoverCached,
                    modifier = coverModifier,
                    emptyCoverContent = { CoverStandIn(book, Modifier.fillMaxSize()) },
                )
            }
        }
    }
    HomeScreen(
        model = model,
        actions = actions,
        modifier = modifier,
        dark = MaterialTheme.colorScheme.background.luminance() < HALF,
        showBottomBar = showBottomBar,
        cover = cover,
    )
}

/**
 * The saved words as the word web's books: each book's words in reading order (where they were met), the book with
 * the newest word first. Only the word and its meaning go on: never the sentence it was met in.
 */
internal fun homeWordBooks(words: List<SavedWord>, meanings: Map<String, String>, fractionOf: (String) -> Double): List<HomeWordBook> =
    words.groupBy { it.book.itemId }
        .map { (itemId, list) ->
            val ordered = list.sortedWith(compareBy<SavedWord, Double?>(nullsLast()) { it.place?.progression }.thenBy(SavedWord::createdAtEpochMillis))
            val book = HomeWordBook(
                bookId = itemId,
                title = list.first().book.title,
                words = ordered.map { word ->
                    HomeWord(
                        id = word.id,
                        word = word.word,
                        meaning = meaningLine(word, meanings),
                        chapter = word.place?.chapterTitle,
                        state = when (wordState(word)) {
                            WordState.New -> HomeWordState.New
                            WordState.Learning -> HomeWordState.Learning
                            WordState.Learned -> HomeWordState.Learned
                        },
                        itemId = itemId,
                        locatorJson = word.place?.locatorJson,
                    )
                },
                fraction = fractionOf(itemId),
            )
            book to list.maxOf(SavedWord::createdAtEpochMillis)
        }
        .sortedByDescending { (_, newest) -> newest }
        .map { (book, _) -> book }

private const val MINUTE_MILLIS = 60_000L
private const val LOCAL_REFRESH_MILLIS = 600_000L
private const val HALF = 0.5f
