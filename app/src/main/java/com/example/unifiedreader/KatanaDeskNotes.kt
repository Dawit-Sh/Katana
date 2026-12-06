package com.example.unifiedreader

import android.content.Context
import android.util.Log
import com.example.unifiedreader.core.common.ApplicationScope
import com.example.unifiedreader.core.model.runSuspendCatching
import com.example.unifiedreader.feature.annotations.HighlightSyncStore
import com.example.unifiedreader.feature.home.DeskJournal
import com.example.unifiedreader.feature.home.DeskNote
import com.example.unifiedreader.feature.home.DeskNotes
import com.example.unifiedreader.feature.home.KatanaNotesParser
import com.example.unifiedreader.feature.home.NotePeek
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What a card change sends: only the fields that are set ([clearReview] sends `reviewAt: null`). */
data class DeskNoteChange(
    val kind: String? = null,
    val tags: List<String>? = null,
    val note: String? = null,
    val reviewAt: Long? = null,
    val clearReview: Boolean = false,
    val reviewOut: Boolean? = null,
) {
    fun json(): String = buildJsonObject {
        kind?.let { put("kind", it) }
        tags?.let { put("tags", JsonArray(it.map(::JsonPrimitive))) }
        note?.let { put("note", it) }
        if (clearReview) put("reviewAt", JsonNull) else reviewAt?.let { put("reviewAt", it) }
        reviewOut?.let { put("reviewOut", it) }
    }.toString()
}

/**
 * His cards and the Journal from the paired Katana Desk (`/katana-sync/v1/notes`, `/journal`, only when its hello
 * lists "notes" / "journal"), through the same pass and address failover as its library. The cards are kept on the
 * phone and asked again only for what changed since the last answer; the journal is asked when the Journal shows and
 * kept per period for when the desk can't be reached. Nothing is written to the desk except a card he changes here.
 */
@Singleton
class KatanaDeskNotesRepository @Inject constructor(
    @param:ApplicationContext context: Context,
    @param:ApplicationScope private val scope: CoroutineScope,
    private val httpClient: HttpClient,
    private val connection: KatanaDeskConnection,
    private val sessionStore: KatanaDeskSessionStore,
    private val librarySync: KatanaDeskLibrarySync,
    private val highlightStore: HighlightSyncStore,
) {
    private val folder = File(context.filesDir, CACHE_FOLDER)
    private val prefs = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val started = AtomicBoolean(false)
    private val asks = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val notesState = MutableStateFlow<DeskNotes?>(null)
    private val journalState = MutableStateFlow<Map<String, DeskJournal>>(emptyMap())
    private val checkingState = MutableStateFlow(false)

    /** The paired desk's cards (null: not paired, no notes on this desk, or none kept yet). */
    val notes: StateFlow<DeskNotes?> = notesState.asStateFlow()

    /** The last journal per period ("week", "month", "year"). */
    val journals: StateFlow<Map<String, DeskJournal>> = journalState.asStateFlow()

    val checking: StateFlow<Boolean> = checkingState.asStateFlow()

    val servesNotes: Boolean get() = connection.paired.value != null && NOTES_FEATURE in sessionStore.reach.value.features

    val servesJournal: Boolean get() = connection.paired.value != null && JOURNAL_FEATURE in sessionStore.reach.value.features

    /** Which of "notes" and "journal" the paired desk serves, as that changes (none while the phone isn't paired). */
    val serves: Flow<Set<String>> = combine(connection.paired, sessionStore.reach) { paired, reach ->
        if (paired == null) emptySet() else reach.features.intersect(setOf(NOTES_FEATURE, JOURNAL_FEATURE))
    }.distinctUntilChanged()

    @OptIn(FlowPreview::class)
    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            val kept = withContext(Dispatchers.IO) { readKept() }
            if (notesState.value == null) notesState.value = kept
        }
        scope.launch { asks.collect { runCatchingFetch() } }
        scope.launch {
            merge(
                sessionStore.reach.map { it.deskId to (NOTES_FEATURE in it.features) }.distinctUntilChanged().map { },
                connection.paired.map { it?.deskId }.distinctUntilChanged().map { },
                librarySync.changesSeen.debounce(CHANGES_SETTLE_MILLIS),
                librarySync.onScreen.filter { it }.map { },
            ).collect { refresh() }
        }
    }

    /** Asks the desk for the cards changed since the last answer (one ask at a time). */
    fun refresh() {
        if (connection.paired.value != null) asks.tryEmit(Unit)
    }

    private suspend fun runCatchingFetch() {
        try {
            fetchNotes()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            Log.w(LOG_TAG, "Katana Desk's notes didn't come.", failure)
        }
    }

    private suspend fun fetchNotes() = mutex.withLock {
        val session = sessionStore.currentSession() ?: return@withLock
        if (NOTES_FEATURE !in sessionStore.reach.value.features) return@withLock
        val desk = connection.paired.value?.deskId.orEmpty()
        val mine = notesState.value?.takeIf { prefs.getString(KEY_DESK, null) == desk }
        checkingState.value = true
        try {
            val body = withContext(Dispatchers.IO) {
                runWithStoredSessionAddressFailover(sessionStore = sessionStore, session = session, createApi = ::apiFor) { api, active ->
                    api.notes(active.accessToken, mine?.at ?: 0L)
                }
            }
            val answer = KatanaNotesParser.notes(body)
            val next = mine?.then(answer) ?: answer
            withContext(Dispatchers.IO) { writeKept(desk, next) }
            notesState.value = next
            // A note with no passage made here never comes back in a book's list: its removal on the desk comes here.
            if (answer.gone.isNotEmpty()) highlightStore.notesRemovedOnServer(answer.gone)
        } finally {
            checkingState.value = false
        }
    }

    /** Changes [uuid] on the desk and lays the card it answers with over the kept ones; null when it didn't go. */
    suspend fun change(uuid: String, change: DeskNoteChange): DeskNote? {
        val session = sessionStore.currentSession() ?: return null
        if (NOTES_FEATURE !in sessionStore.reach.value.features) return null
        val body = withContext(Dispatchers.IO) {
            runWithStoredSessionAddressFailover(sessionStore = sessionStore, session = session, createApi = ::apiFor) { api, active ->
                api.changeNote(active.accessToken, uuid, change.json())
            }
        }
        val card = KatanaNotesParser.note(body) ?: return null
        mutex.withLock {
            val now = notesState.value ?: DeskNotes()
            val next = now.copy(notes = now.notes.map { if (it.uuid == card.uuid) card else it }.let { list -> if (list.any { it.uuid == card.uuid }) list else list + card })
            notesState.value = next
            withContext(Dispatchers.IO) { writeKept(connection.paired.value?.deskId.orEmpty(), next) }
        }
        return card
    }

    /** The passage of [uuid] in its paragraph, from the desk; null when the desk can't show it. */
    suspend fun peek(uuid: String): NotePeek? {
        val session = sessionStore.currentSession() ?: return null
        if (NOTES_FEATURE !in sessionStore.reach.value.features) return null
        return runSuspendCatching {
            val body = withContext(Dispatchers.IO) {
                runWithStoredSessionAddressFailover(sessionStore = sessionStore, session = session, createApi = ::apiFor) { api, active ->
                    api.peek(active.accessToken, uuid)
                }
            }
            KatanaNotesParser.peek(body)
        }.onFailure { Log.w(LOG_TAG, "Katana Desk's passage didn't come.", it) }.getOrNull()
    }

    /** Asks the desk for the Journal of [period] (28 days and its Books table); the last one stays when it can't. */
    suspend fun refreshJournal(period: String): DeskJournal? {
        val session = sessionStore.currentSession() ?: return null
        if (JOURNAL_FEATURE !in sessionStore.reach.value.features) return null
        return runSuspendCatching {
            val body = withContext(Dispatchers.IO) {
                runWithStoredSessionAddressFailover(sessionStore = sessionStore, session = session, createApi = ::apiFor) { api, active ->
                    api.journal(active.accessToken, JOURNAL_DAYS_ASKED, period)
                }
            }
            KatanaNotesParser.journal(body).also { journal -> journalState.value = journalState.value + (period to journal) }
        }.onFailure { Log.w(LOG_TAG, "Katana Desk's journal didn't come.", it) }.getOrNull()
    }

    private fun readKept(): DeskNotes? = runCatching {
        if (prefs.getString(KEY_DESK, null) != connection.paired.value?.deskId.orEmpty()) return null
        val file = File(folder, CACHE_FILE)
        if (!file.isFile) return null
        KatanaNotesParser.notes(file.readText())
    }.getOrNull()

    private fun writeKept(desk: String, notes: DeskNotes) {
        folder.mkdirs()
        val temp = File(folder, "$CACHE_FILE.part")
        temp.writeText(notesJson(notes))
        if (!temp.renameTo(File(folder, CACHE_FILE))) File(folder, CACHE_FILE).writeText(notesJson(notes))
        prefs.edit().putString(KEY_DESK, desk).apply()
    }

    private fun apiFor(baseUrl: String) = KatanaDeskApi(httpClient, baseUrl)

    private companion object {
        const val LOG_TAG = "KatanaNotes"
        const val PREFERENCES = "katana_notes"
        const val KEY_DESK = "desk"
        const val CACHE_FOLDER = "katana_notes"
        const val CACHE_FILE = "notes.json"
        const val CHANGES_SETTLE_MILLIS = 1_500L
        const val JOURNAL_DAYS_ASKED = 28
    }
}

/** [notes] in the desk's own shape, so the kept copy reads back through the same parser. */
internal fun notesJson(notes: DeskNotes): String = buildJsonObject {
    put("at", notes.at)
    put("notes", JsonArray(notes.notes.map { n ->
        buildJsonObject {
            put("id", n.id)
            put("uuid", n.uuid)
            put("bookId", n.bookId)
            put("bookTitle", n.bookTitle)
            put("bookAuthor", n.bookAuthor)
            put("kind", n.kind)
            put("tags", JsonArray(n.tags.map(::JsonPrimitive)))
            put("text", n.text)
            put("note", n.note)
            put("chapter", n.chapter)
            put("page", n.page)
            n.fraction?.let { put("fraction", it) }
            put("cfi", n.cfi)
            put("createdAt", n.createdAt)
            put("updatedAt", n.updatedAt)
            n.reviewAt?.let { put("reviewAt", it) }
            put("reviewOut", n.reviewOut)
        }
    }))
    put("gone", JsonArray(emptyList()))
    put("kinds", JsonArray(notes.kinds.map { k -> JsonObject(mapOf("id" to JsonPrimitive(k.id), "name" to JsonPrimitive(k.name), "color" to JsonPrimitive(k.color))) }))
}.toString()

internal const val KATANA_DESK_NOTES_PATH = "/katana-sync/v1/notes"
internal const val KATANA_DESK_JOURNAL_PATH = "/katana-sync/v1/journal"
internal const val NOTES_FEATURE = "notes"
internal const val JOURNAL_FEATURE = "journal"
