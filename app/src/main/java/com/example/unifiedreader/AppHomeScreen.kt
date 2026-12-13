package com.example.unifiedreader

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.example.unifiedreader.feature.home.DEFAULT_PHONE_NAME
import com.example.unifiedreader.feature.home.HomeActions
import com.example.unifiedreader.feature.home.HomeBookRef
import com.example.unifiedreader.feature.home.HomeColour
import com.example.unifiedreader.feature.home.HomeCover
import com.example.unifiedreader.feature.home.HomeDashboard
import com.example.unifiedreader.feature.home.HomeKept
import com.example.unifiedreader.feature.home.HomeLayout
import com.example.unifiedreader.feature.home.HomePhoneCatalog
import com.example.unifiedreader.feature.home.HomePreferences
import com.example.unifiedreader.feature.home.HomeScreen
import com.example.unifiedreader.feature.home.HomeSource
import com.example.unifiedreader.feature.home.HomeUiModel
import com.example.unifiedreader.feature.home.HomeWord
import com.example.unifiedreader.feature.home.HomeWordBook
import com.example.unifiedreader.feature.home.HomeWordState
import com.example.unifiedreader.feature.home.KatanaTab
import com.example.unifiedreader.feature.home.KatanaTabBar
import com.example.unifiedreader.feature.home.LocalHomeDashboard
import com.example.unifiedreader.feature.home.homeInitial
import com.example.unifiedreader.feature.library.VisibleResolvedLibraryCover
import com.example.unifiedreader.feature.settings.ThemeMode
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
    /** The pairing with Katana Desk: the desk's name for the header's badge, this phone's id in the desk's devices. */
    val connection: KatanaDeskConnection,
) : ViewModel() {
    val preferences = HomePreferences(context)

    /** The header's sun / moon, which remembers the light and the dark theme he last had. */
    val themeToggle = KatanaThemeToggle(context)

    /** This phone's name as he set it, else its model ("Galaxy A15"), for the devices sheet. */
    val deviceModel: String = runCatching { Settings.Global.getString(context.contentResolver, DEVICE_NAME) }.getOrNull()
        ?.takeIf(String::isNotBlank) ?: Build.MODEL.orEmpty()

    /**
     * This phone's name as it gave it to the desk when pairing ("samsung SM-A155F"), so a book the desk says was read
     * last there reads "this phone". Made the way KatanaDesk.kt's deviceName() makes it.
     */
    val deskDeviceName: String = listOf(Build.MANUFACTURER, Build.MODEL)
        .filter { !it.isNullOrBlank() }
        .distinctBy(String::lowercase)
        .joinToString(" ")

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
    val parts = rememberHomeParts(uiState, viewModel, sessions, readingGoal, onReadingGoalChange, myWords, onOpenTopLevel, onOpenBookPage, onOpenMenu, home)
    HomeScreen(
        model = parts.model,
        actions = parts.actions,
        modifier = modifier,
        dark = parts.dark,
        showBottomBar = showBottomBar,
        cover = parts.cover,
    )
}

/** What Home, Notes and the Journal share: Home's figures and words, its taps, and a book's cover. */
internal class HomeParts(
    val model: HomeUiModel,
    val actions: HomeActions,
    val cover: HomeCover,
    val itemsById: Map<String, ReadableItem>,
    val dark: Boolean,
)

/**
 * A screen of the app's own (Library, Words) with the board's tab bar under it, [current] active; Home's colour, the
 * theme's light or dark. With no [onTab] (the tablet's rail), just the screen.
 */
@Composable
internal fun KatanaTabbedScreen(
    current: KatanaTab,
    onTab: ((KatanaTab) -> Unit)?,
    modifier: Modifier = Modifier,
    home: AppHomeViewModel = hiltViewModel(),
    content: @Composable () -> Unit,
) {
    if (onTab == null) return Box(modifier) { content() }
    val colour by home.preferences.colour.collectAsStateWithLifecycle()
    val dark = MaterialTheme.colorScheme.background.luminance() < HALF
    Column(modifier) {
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        KatanaTabBar(current, colour, dark, onTab)
    }
}

@Composable
internal fun rememberHomeParts(
    uiState: AppUiState,
    viewModel: AppViewModel,
    sessions: List<JournalReadingSession>,
    readingGoal: Int,
    onReadingGoalChange: ((Int) -> Unit)?,
    myWords: AppMyWordsScreen?,
    onOpenTopLevel: (TopLevelDestination) -> Unit,
    onOpenBookPage: (ReadableItem) -> Unit,
    onOpenMenu: (() -> Unit)?,
    home: AppHomeViewModel = hiltViewModel(),
): HomeParts {
    LaunchedEffect(home) { home.refresh() }
    val desk by home.dashboard.state.collectAsStateWithLifecycle()
    val layout by home.preferences.layout.collectAsStateWithLifecycle()
    val colour by home.preferences.colour.collectAsStateWithLifecycle()
    val paired by home.connection.paired.collectAsStateWithLifecycle()
    val phoneId = remember(paired) { if (paired != null) home.connection.deviceId else "" }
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
    val progress = uiState.progressByItemId
    val local by produceState<HomeDashboard?>(
        null, needsLocal, sessions, readingGoal, now / LOCAL_REFRESH_MILLIS, words.size, itemsById, progress,
    ) {
        value = if (!needsLocal || sessions.none { it.durationMillis > 0L }) {
            null
        } else {
            withContext(Dispatchers.Default) {
                LocalHomeDashboard.from(
                    sessions = sessions,
                    goalMinutes = readingGoal,
                    nowEpochMillis = System.currentTimeMillis(),
                    zone = ZoneId.systemDefault(),
                    catalog = HomePhoneCatalog(
                        authorOf = { id -> itemsById[id]?.bookMetadata?.primaryAuthor().orEmpty() },
                        progressOf = { id -> progress[id]?.fraction?.toDouble() },
                        // Until the catalog has loaded, no book is known to be gone.
                        has = { id -> itemsById.isEmpty() || id in itemsById },
                    ),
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
        // The phone's own goal, the one its Journal and Settings show and Home's goal menu sets, paired or not.
        goalMinutes = readingGoal,
        wordBooks = wordBooks,
        nowEpochMillis = now,
        deviceModel = home.deviceModel,
        phoneName = home.deskDeviceName.ifBlank { DEFAULT_PHONE_NAME },
        phoneId = phoneId,
        // The signed-in Grimmory user's initial, else the paired desk's; none known shows the menu mark.
        initial = homeInitial(uiState.grimmoryConnection.username.takeIf { uiState.grimmoryConnection.hasStoredSession }, paired?.name),
    )
    val dark = MaterialTheme.colorScheme.background.luminance() < HALF
    val toasts = LocalAppToastState.current
    val notHere: (String?) -> Unit = { itemId ->
        toasts?.show(AppToastMessage(text = bookNotHereText(itemId, source), icon = AppToastIcon.Error))
    }
    val actions = object : HomeActions {
        override fun openBook(book: HomeBookRef) {
            val item = resolve(book)
            if (item == null) showInLibrary(book) else viewModel.onItemSelected(item)
        }

        override fun downloadBook(book: HomeBookRef) {
            val item = resolve(book)
            if (item == null) notHere(book.bookId) else viewModel.onDownloadRemoteItem(item)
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
                notHere(book.bookId)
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

        override fun openNotes() = onOpenTopLevel(TopLevelDestination.Notes)

        override fun openHome() = onOpenTopLevel(TopLevelDestination.Home)

        override fun toggleTheme() = viewModel.onThemeModeSelected(home.themeToggle.next(uiState.themeMode, dark))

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
                notHere(word.itemId)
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
    return HomeParts(model, actions, cover, itemsById, dark)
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
private const val DEVICE_NAME = "device_name"

/**
 * The sun / moon in the header: to the light theme he last had (Paper the first time) and back to the dark one he last
 * had (Graphite the first time). The themes he picks in Settings stay as they are; this only swaps light and dark.
 */
class KatanaThemeToggle(context: Context) {
    private val prefs = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun next(current: ThemeMode, showingDark: Boolean): ThemeMode {
        if (!current.followsDevice) prefs.edit().putString(if (current.isDark) KEY_DARK else KEY_LIGHT, current.storageValue).apply()
        return if (showingDark) {
            ThemeMode.fromStorageValue(prefs.getString(KEY_LIGHT, null)).takeIf { !it.isDark && !it.followsDevice && prefs.contains(KEY_LIGHT) } ?: ThemeMode.Paper
        } else {
            ThemeMode.fromStorageValue(prefs.getString(KEY_DARK, null)).takeIf { it.isDark && prefs.contains(KEY_DARK) } ?: ThemeMode.Graphite
        }
    }

    private companion object {
        const val PREFERENCES = "katana_theme_toggle"
        const val KEY_LIGHT = "light"
        const val KEY_DARK = "dark"
    }
}

/**
 * What Home and Notes say of a book that isn't here: with a desk paired it comes with the next sync; a phone on its own
 * ([HomeSource.Phone]) has no sync to wait for, so the book is gone from its library.
 */
internal fun bookNotHereText(itemId: String?, source: HomeSource): String = katanaDeskBookNotHere(
    itemId,
    if (source is HomeSource.Phone) {
        "That book isn't in this device's library anymore."
    } else {
        "That book isn't on this device's list yet. It comes with the next sync."
    },
)
