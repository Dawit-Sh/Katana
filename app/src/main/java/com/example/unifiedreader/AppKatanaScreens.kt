package com.example.unifiedreader

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.model.remoteItemId
import com.example.unifiedreader.core.model.runSuspendCatching
import com.example.unifiedreader.feature.annotations.AnnotationJumps
import com.example.unifiedreader.feature.annotations.NoteKind
import com.example.unifiedreader.feature.annotations.NoteKinds
import com.example.unifiedreader.feature.annotations.ReaderAnnotationStore
import com.example.unifiedreader.feature.annotations.ReaderHighlight
import com.example.unifiedreader.feature.annotations.SavedWord
import com.example.unifiedreader.feature.annotations.meaningLine
import com.example.unifiedreader.feature.home.DeskJournal
import com.example.unifiedreader.feature.home.DeskNote
import com.example.unifiedreader.feature.home.ExportFile
import com.example.unifiedreader.feature.home.JournalActions
import com.example.unifiedreader.feature.home.JournalExport
import com.example.unifiedreader.feature.home.JournalExports
import com.example.unifiedreader.feature.home.JournalPeriod
import com.example.unifiedreader.feature.home.JournalUiModel
import com.example.unifiedreader.feature.home.JournalWordIn
import com.example.unifiedreader.feature.home.KatanaTab
import com.example.unifiedreader.feature.home.LocalJournal
import com.example.unifiedreader.feature.home.NoteCard
import com.example.unifiedreader.feature.home.NotePeek
import com.example.unifiedreader.feature.home.NotesActions
import com.example.unifiedreader.feature.home.NotesBook
import com.example.unifiedreader.feature.home.NotesExport
import com.example.unifiedreader.feature.home.NotesExports
import com.example.unifiedreader.feature.home.NotesOpenAt
import com.example.unifiedreader.feature.home.NotesScreen
import com.example.unifiedreader.feature.home.NotesUiModel
import com.example.unifiedreader.feature.home.reviewAgainAt
import com.example.unifiedreader.feature.home.unionNotes
import com.example.unifiedreader.journal.JournalReadingSession
import com.example.unifiedreader.ui.components.AppToastIcon
import com.example.unifiedreader.ui.components.AppToastMessage
import com.example.unifiedreader.ui.components.LocalAppToastState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import com.example.unifiedreader.feature.home.JournalScreen as KatanaJournalScreen

/**
 * Notes and the Journal's own state: the phone's cards and words, Katana Desk's cards and journal when the paired desk
 * serves them, and the kinds kept on this phone for when it isn't paired. A card he changes here changes where it
 * lives: the phone's own card through the store (its sync takes the change to the desk), a desk-only card on the desk.
 */
@HiltViewModel
class AppNotesViewModel @Inject constructor(
    @ApplicationContext context: Context,
    val desk: KatanaDeskNotesRepository,
    private val store: ReaderAnnotationStore,
    private val connection: KatanaDeskConnection,
    private val jumps: AnnotationJumps,
) : ViewModel() {
    private val prefs = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val localKindsState = MutableStateFlow(readKinds())

    val highlights: StateFlow<List<ReaderHighlight>> =
        store.allHighlights.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MILLIS), emptyList())
    val words: StateFlow<List<SavedWord>> =
        store.allWords.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MILLIS), emptyList())
    val serves: StateFlow<Set<String>> =
        desk.serves.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MILLIS), emptySet())
    val links: StateFlow<Map<String, String>> = connection.links
    val paired = connection.paired

    /** His kinds on this phone (used while it isn't paired with a desk that serves notes). */
    val localKinds: StateFlow<List<NoteKind>> = localKindsState.asStateFlow()

    init {
        desk.start()
        desk.refresh()
    }

    fun refresh() = desk.refresh()

    /** Saves [kind], [tags] and [note] on [card]; false when it couldn't. */
    suspend fun saveCard(card: NoteCard, kind: String, tags: List<String>, note: String): Boolean = runSuspendCatching {
        val localId = card.localId
        when {
            localId != null -> store.updateNoteMeta(localId, kind = kind, tags = tags, note = note) != null
            card.deskUuid != null -> desk.change(card.deskUuid!!, DeskNoteChange(kind = kind, tags = tags, note = note)) != null
            else -> false
        }
    }.onFailure { Log.w(LOG_TAG, "A card change didn't save.", it) }.getOrDefault(false)

    /** Review: kept comes back in a month; let go leaves Review (the card stays in Notes). */
    suspend fun review(card: NoteCard, keep: Boolean, now: Long): Boolean = runSuspendCatching {
        val reviewAt = if (keep) reviewAgainAt(now) else card.reviewAt
        val localId = card.localId
        when {
            localId != null -> store.setReview(localId, reviewAt, reviewOut = !keep) != null
            card.deskUuid != null -> desk.change(
                card.deskUuid!!,
                if (keep) DeskNoteChange(reviewAt = reviewAt, reviewOut = false) else DeskNoteChange(reviewOut = true),
            ) != null
            else -> false
        }
    }.onFailure { Log.w(LOG_TAG, "A review answer didn't save.", it) }.getOrDefault(false)

    suspend fun peek(card: NoteCard): NotePeek? {
        val uuid = card.deskUuid ?: return null
        return if (NOTES_FEATURE in serves.value) desk.peek(uuid) else null
    }

    /** Opens [item] at [locatorJson] (the reader takes the place when it opens the book). */
    fun jumpTo(item: ReadableItem, locatorJson: String?) {
        locatorJson?.takeIf(String::isNotBlank)?.let { jumps.request(item.id, it) }
    }

    fun saveKinds(kinds: List<NoteKind>) {
        localKindsState.value = kinds
        val json = JSONArray(kinds.map { JSONObject().put("id", it.id).put("name", it.name).put("color", it.color) })
        prefs.edit().putString(KEY_KINDS, json.toString()).apply()
    }

    private fun readKinds(): List<NoteKind> = runCatching {
        val text = prefs.getString(KEY_KINDS, null) ?: return NoteKinds.Defaults
        val array = JSONArray(text)
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            NoteKind(o.getString("id"), o.getString("name"), o.getString("color"))
        }.takeIf { list -> list.any { it.id == NoteKinds.PLAIN } } ?: NoteKinds.Defaults
    }.getOrDefault(NoteKinds.Defaults)

    private companion object {
        const val LOG_TAG = "KatanaNotesScreen"
        const val PREFERENCES = "katana_note_kinds"
        const val KEY_KINDS = "kinds"
        const val STOP_MILLIS = 5_000L
    }
}

/** His note kinds: Katana Desk's when the paired desk keeps them, else the ones kept on this phone. */
@Composable
internal fun rememberNoteKinds(notes: AppNotesViewModel = hiltViewModel()): List<NoteKind> {
    val deskNotes by notes.desk.notes.collectAsStateWithLifecycle()
    val serves by notes.serves.collectAsStateWithLifecycle()
    val paired by notes.paired.collectAsStateWithLifecycle()
    val localKinds by notes.localKinds.collectAsStateWithLifecycle()
    return deskNotes?.kinds?.takeIf { paired != null && NOTES_FEATURE in serves && it.isNotEmpty() } ?: localKinds
}

/** The cards of Notes and the Journal: the phone's own and the desk's, one per card, worked out off the main thread. */
private class NotesFeed(val cards: List<NoteCard>, val kinds: List<NoteKind>, val kindsFromDesk: Boolean)

@Composable
private fun rememberNotesFeed(notes: AppNotesViewModel, itemsById: Map<String, ReadableItem>): NotesFeed {
    val local by notes.highlights.collectAsStateWithLifecycle()
    val deskNotes by notes.desk.notes.collectAsStateWithLifecycle()
    val serves by notes.serves.collectAsStateWithLifecycle()
    val links by notes.links.collectAsStateWithLifecycle()
    val paired by notes.paired.collectAsStateWithLifecycle()
    val localKinds by notes.localKinds.collectAsStateWithLifecycle()
    val fromDesk = paired != null && NOTES_FEATURE in serves
    val desk: List<DeskNote> = if (paired != null) deskNotes?.notes.orEmpty() else emptyList()
    val kinds = deskNotes?.kinds?.takeIf { fromDesk && it.isNotEmpty() } ?: localKinds
    val cards by produceState(emptyList<NoteCard>(), local, desk, links, itemsById) {
        value = withContext(Dispatchers.Default) {
            val byDeskBook = HashMap<String, String>()
            links.forEach { (itemId, deskBook) -> byDeskBook.putIfAbsent(deskBook, itemId) }
            unionNotes(
                local = local,
                desk = desk,
                deskBookOf = { itemId ->
                    links[itemId] ?: itemsById[itemId]?.takeIf { it.sourceType == SourceType.KATANA_DESK }?.remoteId
                },
                itemOf = { deskBook ->
                    byDeskBook[deskBook] ?: SourceType.KATANA_DESK.remoteItemId(deskBook).takeIf(itemsById::containsKey)
                },
            )
        }
    }
    return NotesFeed(cards, kinds, kindsFromDesk = fromDesk && !deskNotes?.kinds.isNullOrEmpty())
}

/**
 * Notes (the bottom bar's Notes): every card, the phone's and the desk's, by book, all or by kind; a card's passage in
 * its paragraph; Review; the exports to a folder he picks. Works unpaired with the phone's own cards.
 */
@Composable
internal fun NotesRoute(
    parts: HomeParts,
    viewModel: AppViewModel,
    openAt: NotesOpenAt?,
    showBottomBar: Boolean,
    modifier: Modifier = Modifier,
    notes: AppNotesViewModel = hiltViewModel(),
) {
    LaunchedEffect(notes) { notes.refresh() }
    val feed = rememberNotesFeed(notes, parts.itemsById)
    val toasts = LocalAppToastState.current
    val scope = rememberCoroutineScope()
    val export = rememberExportFolder()
    val failed = { text: String -> toasts?.show(AppToastMessage(text = text, icon = AppToastIcon.Error)) }
    val actions = object : NotesActions {
        override suspend fun peek(card: NoteCard): NotePeek? = notes.peek(card)

        override fun openInBook(card: NoteCard) {
            val item = card.itemId?.let(parts.itemsById::get)
            if (item == null) {
                failed(katanaDeskBookNotHere(card.itemId, "That book isn't on this device's list yet. It comes with the next sync."))
                return
            }
            notes.jumpTo(item, card.locatorJson)
            viewModel.onItemSelected(item)
        }

        override fun saveCard(card: NoteCard, kind: String, tags: List<String>, note: String) {
            scope.launch {
                if (!notes.saveCard(card, kind, tags, note)) failed("That change didn't save. Katana Desk may be out of reach.")
            }
        }

        override fun review(card: NoteCard, keep: Boolean) {
            scope.launch {
                if (!notes.review(card, keep, System.currentTimeMillis())) failed("That answer didn't save. Katana Desk may be out of reach.")
            }
        }

        override fun export(choice: NotesExport, book: NotesBook?, cards: List<NoteCard>) {
            val files = when (choice) {
                NotesExport.ThisBook -> book?.let { listOf(NotesExports.book(it, cards.filter { c -> c.bookKey == it.key }, feed.kinds)) }.orEmpty()
                NotesExport.EveryBook -> NotesExports.everyBook(cards, feed.kinds)
                NotesExport.ByKind -> NotesExports.byKind(cards, feed.kinds)
                NotesExport.Spreadsheet -> listOf(NotesExports.csv(cards, feed.kinds))
            }
            export(files)
        }

        override fun saveKinds(kinds: List<NoteKind>) = notes.saveKinds(kinds)

        override fun tab(tab: KatanaTab) = parts.actions.openTab(tab)
    }
    NotesScreen(
        model = NotesUiModel(
            cards = feed.cards,
            kinds = feed.kinds,
            kindsFromDesk = feed.kindsFromDesk,
            colour = parts.model.colour,
            nowEpochMillis = parts.model.nowEpochMillis,
        ),
        actions = actions,
        modifier = modifier,
        dark = parts.dark,
        showBottomBar = showBottomBar,
        cover = parts.cover,
        openAt = openAt,
    )
}

/**
 * The Journal (the bottom bar's Journal): the desk's days, stats and books when the paired desk serves them, else the
 * phone's own reading in the same shape; every card and word of a day from the same cards as Notes.
 */
@Composable
internal fun KatanaJournalRoute(
    parts: HomeParts,
    sessions: List<JournalReadingSession>,
    meanings: Map<String, String>,
    onOpenNotes: (kind: String?) -> Unit,
    onOlderJournal: () -> Unit,
    showBottomBar: Boolean,
    modifier: Modifier = Modifier,
    notes: AppNotesViewModel = hiltViewModel(),
) {
    val feed = rememberNotesFeed(notes, parts.itemsById)
    val serves by notes.serves.collectAsStateWithLifecycle()
    val journals by notes.desk.journals.collectAsStateWithLifecycle()
    val words by notes.words.collectAsStateWithLifecycle()
    var period by rememberSaveable { mutableStateOf(JournalPeriod.Week) }
    val fromDesk = JOURNAL_FEATURE in serves
    val asking by produceState(false, fromDesk, period) {
        if (!fromDesk) return@produceState
        value = true
        notes.desk.refreshJournal(period.wire)
        value = false
    }
    val now = parts.model.nowEpochMillis
    val local by produceState<DeskJournal?>(null, fromDesk, sessions, feed.cards, words, meanings, period, now / LOCAL_JOURNAL_MILLIS) {
        if (fromDesk) {
            value = null
            return@produceState
        }
        value = withContext(Dispatchers.Default) {
            LocalJournal.from(
                sessions = sessions,
                cards = feed.cards,
                words = words.map { JournalWordIn(it.word, meaningLine(it, meanings).orEmpty(), it.book.itemId, it.createdAtEpochMillis) },
                period = period,
                nowEpochMillis = System.currentTimeMillis(),
                zone = ZoneId.systemDefault(),
            )
        }
    }
    val journal = if (fromDesk) journals[period.wire] else local
    val export = rememberExportFolder()
    val setPeriod: (JournalPeriod) -> Unit = { period = it }
    val actions = object : JournalActions {
        override fun period(period: JournalPeriod) = setPeriod(period)

        override fun export(choice: JournalExport) {
            val j = journal ?: run {
                export(emptyList())
                return
            }
            val files = when (choice) {
                JournalExport.Days -> JournalExports.days(j, feed.cards, feed.kinds)
                JournalExport.ReadingLog -> listOf(JournalExports.readingLog(j, feed.cards))
                JournalExport.Notes -> NotesExports.everyBook(feed.cards, feed.kinds)
                JournalExport.Everything -> listOf(JournalExports.everything(j, feed.cards, feed.kinds, parts.model.goalMinutes))
            }
            export(files)
        }

        override fun openNotes(kind: String?) = onOpenNotes(kind)

        override fun tab(tab: KatanaTab) = parts.actions.openTab(tab)
    }
    KatanaJournalScreen(
        model = JournalUiModel(
            home = parts.model,
            journal = journal,
            period = period,
            cards = feed.cards,
            kinds = feed.kinds,
            loading = fromDesk && asking && journal == null,
        ),
        actions = actions,
        homeActions = parts.actions,
        modifier = modifier,
        dark = parts.dark,
        showBottomBar = showBottomBar,
        cover = parts.cover,
        onOlderJournal = onOlderJournal,
    )
}

/**
 * The exports' "Saves to a folder you pick on the phone": the system folder picker, then one file per export in it,
 * and a toast that says how many were saved.
 */
@Composable
private fun rememberExportFolder(): (List<ExportFile>) -> Unit {
    val context = LocalContext.current
    val toasts = LocalAppToastState.current
    val scope = rememberCoroutineScope()
    val waiting = remember { mutableStateOf<List<ExportFile>>(emptyList()) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        val files = waiting.value
        waiting.value = emptyList()
        if (tree == null || files.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = withContext(Dispatchers.IO) { writeExports(context, tree, files) }
            val message = when {
                saved == files.size -> AppToastMessage(text = if (saved == 1) "Saved ${files.first().name}" else "Saved $saved files")
                saved == 0 -> AppToastMessage(text = "Couldn't save to that folder. Try another one.", icon = AppToastIcon.Error)
                else -> AppToastMessage(text = "Saved $saved of ${files.size} files", icon = AppToastIcon.Error)
            }
            toasts?.show(message)
        }
    }
    return remember(picker, toasts) {
        { files ->
            if (files.isEmpty()) {
                toasts?.show(AppToastMessage(text = "Nothing to export yet"))
            } else {
                waiting.value = files
                picker.launch(null)
            }
        }
    }
}

private fun writeExports(context: Context, tree: Uri, files: List<ExportFile>): Int {
    val resolver = context.contentResolver
    val folder = runCatching { DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)) }.getOrNull() ?: return 0
    return files.count { file ->
        runCatching {
            val uri = DocumentsContract.createDocument(resolver, folder, file.mime, file.name) ?: return@runCatching false
            resolver.openOutputStream(uri)?.use { it.write(file.text.toByteArray(Charsets.UTF_8)) } != null
        }.onFailure { Log.w("KatanaExport", "An export file didn't save.", it) }.getOrDefault(false)
    }
}

private const val LOCAL_JOURNAL_MILLIS = 600_000L
