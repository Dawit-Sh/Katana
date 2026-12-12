package com.example.unifiedreader

import android.content.Context
import android.util.Log
import com.example.unifiedreader.core.common.ApplicationScope
import com.example.unifiedreader.feature.home.HomeDashboard
import com.example.unifiedreader.feature.home.HomeDashboardParser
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

/** The desk's answer to a dashboard request: its body, or null for "not changed since [etag]". */
data class KatanaDeskDashboardAnswer(val body: String?, val etag: String?)

/** Where Home's figures stand: from which desk, how old, and whether the desk is being asked right now. */
sealed interface DeskDashboardState {
    /** No desk paired. */
    data object NotPaired : DeskDashboardState

    /** Paired with a desk that serves no dashboard (an older Katana Desk). */
    data object OlderDesk : DeskDashboardState

    /** Paired, nothing kept yet; [checking] while the first answer is on its way, [failed] when the last ask got none. */
    data class Waiting(val checking: Boolean, val failed: Boolean) : DeskDashboardState

    /** The figures: [fresh] when the desk's last answer came in (or confirmed them), else kept from [savedAt]. */
    data class Ready(val dashboard: HomeDashboard, val savedAt: Long, val fresh: Boolean, val checking: Boolean) : DeskDashboardState
}

/**
 * Home's figures from the paired Katana Desk (`GET /katana-sync/v1/dashboard`, only when its hello lists "dashboard"),
 * through the same pass and the same home / Tailscale address failover as its library. The last answer is kept on the
 * phone (with its ETag, so an unchanged answer costs a bodiless 304), shown with its age while the desk can't be
 * reached. Asked again when Home opens, when Katana comes back on screen, and whenever the desk's live changes say
 * something moved.
 */
@Singleton
class KatanaDeskDashboardRepository @Inject constructor(
    @param:ApplicationContext context: Context,
    @param:ApplicationScope private val scope: CoroutineScope,
    private val httpClient: HttpClient,
    private val connection: KatanaDeskConnection,
    private val sessionStore: KatanaDeskSessionStore,
    private val librarySync: KatanaDeskLibrarySync,
) {
    private val folder = File(context.filesDir, CACHE_FOLDER)
    private val prefs = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val started = AtomicBoolean(false)
    private val asks = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val kept = MutableStateFlow<Kept?>(null)
    private val checking = MutableStateFlow(false)
    private val reachable = MutableStateFlow<Boolean?>(null)
    private val stateFlow = MutableStateFlow<DeskDashboardState>(DeskDashboardState.NotPaired)

    val state: StateFlow<DeskDashboardState> = stateFlow.asStateFlow()

    @OptIn(FlowPreview::class)
    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            val fromDisk = withContext(Dispatchers.IO) { readKept() }
            if (kept.value == null) kept.value = fromDisk
            combine(connection.paired, sessionStore.reach, kept, checking, reachable) { paired, reach, kept, checking, reachable ->
                stateFor(paired, reach, kept, checking, reachable)
            }.collect { stateFlow.value = it }
        }
        scope.launch {
            asks.collect { runCatchingFetch() }
        }
        scope.launch {
            // A new desk, or the desk's hello now listing "dashboard": ask at once. Live changes come in bursts.
            merge(
                sessionStore.reach.map { it.deskId to (DASHBOARD_FEATURE in it.features) }.distinctUntilChanged().map { },
                librarySync.changesSeen.debounce(CHANGES_SETTLE_MILLIS),
                librarySync.onScreen.filter { it }.map { },
            ).collect { refresh() }
        }
    }

    /** Asks the desk for Home's figures now (one ask at a time; asks while one runs make one more after it). */
    fun refresh() {
        if (connection.paired.value != null) asks.tryEmit(Unit)
    }

    private suspend fun runCatchingFetch() {
        try {
            fetch()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            Log.w(LOG_TAG, "Katana Desk's Home figures didn't come.", failure)
        }
    }

    private suspend fun fetch() = mutex.withLock {
        val session = sessionStore.currentSession() ?: return@withLock
        if (DASHBOARD_FEATURE !in sessionStore.reach.value.features) return@withLock
        val mine = kept.value?.takeIf { it.deskId == session.username }
        checking.value = true
        try {
            val answer = withContext(Dispatchers.IO) {
                runWithStoredSessionAddressFailover(sessionStore = sessionStore, session = session, createApi = ::apiFor) { api, active ->
                    val first = api.dashboard(active.accessToken, mine?.etag)
                    // A 304 with nothing kept here to stand for it: ask once more for the whole answer.
                    if (first.body == null && mine == null) api.dashboard(active.accessToken, null) else first
                }
            }
            val now = System.currentTimeMillis()
            val next = if (answer.body == null && mine != null) {
                mine.copy(savedAt = now)
            } else {
                val body = answer.body ?: error("Katana Desk sent no Home figures.")
                Kept(session.username, HomeDashboardParser.parse(body), body, answer.etag, now)
            }
            withContext(Dispatchers.IO) { writeKept(next, bodyChanged = answer.body != null) }
            kept.value = next
            reachable.value = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            reachable.value = false
            throw failure
        } finally {
            checking.value = false
        }
    }

    private fun stateFor(paired: KatanaDeskPaired?, reach: KatanaDeskReach, kept: Kept?, checking: Boolean, reachable: Boolean?): DeskDashboardState {
        if (paired == null || paired.token.isBlank()) return DeskDashboardState.NotPaired
        val mine = kept?.takeIf { paired.deskId.isEmpty() || it.deskId == paired.deskId }
        // The hello not in yet (a fresh pairing, a first start): what's kept shows, or a wait. A desk older than 0.5.0
        // says no features at all.
        val serves = DASHBOARD_FEATURE in reach.features
        val helloIn = reach.deskId.isNotEmpty() && (paired.deskId.isEmpty() || reach.deskId == paired.deskId)
        if (!serves && helloIn) return DeskDashboardState.OlderDesk
        if (mine == null) return DeskDashboardState.Waiting(checking, failed = reachable == false)
        return DeskDashboardState.Ready(mine.dashboard, mine.savedAt, fresh = reachable == true, checking = checking)
    }

    private fun readKept(): Kept? = runCatching {
        val deskId = prefs.getString(KEY_DESK, null) ?: return null
        val file = File(folder, CACHE_FILE)
        if (!file.isFile) return null
        val body = file.readText()
        Kept(deskId, HomeDashboardParser.parse(body), body, prefs.getString(KEY_ETAG, null), prefs.getLong(KEY_SAVED, 0L))
    }.getOrNull()

    private fun writeKept(next: Kept, bodyChanged: Boolean) {
        if (bodyChanged) {
            folder.mkdirs()
            val temp = File(folder, "$CACHE_FILE.part")
            temp.writeText(next.body)
            if (!temp.renameTo(File(folder, CACHE_FILE))) File(folder, CACHE_FILE).writeText(next.body)
        }
        prefs.edit().putString(KEY_DESK, next.deskId).putString(KEY_ETAG, next.etag).putLong(KEY_SAVED, next.savedAt).apply()
    }

    private fun apiFor(baseUrl: String) = KatanaDeskApi(httpClient, baseUrl)

    private data class Kept(val deskId: String, val dashboard: HomeDashboard, val body: String, val etag: String?, val savedAt: Long)

    private companion object {
        const val LOG_TAG = "KatanaHome"
        const val PREFERENCES = "katana_home_dashboard"
        const val KEY_DESK = "desk"
        const val KEY_ETAG = "etag"
        const val KEY_SAVED = "saved"
        const val CACHE_FOLDER = "katana_home"
        const val CACHE_FILE = "dashboard.json"
        const val CHANGES_SETTLE_MILLIS = 1_500L
    }
}

internal const val KATANA_DESK_DASHBOARD_PATH = "/katana-sync/v1/dashboard"
internal const val DASHBOARD_FEATURE = "dashboard"
