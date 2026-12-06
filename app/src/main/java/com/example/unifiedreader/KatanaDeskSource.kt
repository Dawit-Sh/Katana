package com.example.unifiedreader

import android.content.Context
import com.example.unifiedreader.core.common.ApplicationScope
import com.example.unifiedreader.core.model.AppReadableFormats
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.model.runSuspendCatching
import com.example.unifiedreader.core.network.PartialDownloadFile
import com.example.unifiedreader.data.grimmory.GrimmoryApi
import com.example.unifiedreader.data.grimmory.KtorGrimmoryApi
import com.example.unifiedreader.feature.library.covers.KATANA_DESK_COVER_DIRECTORY_NAME
import com.example.unifiedreader.feature.library.covers.RemoteCoverCacheResolver
import com.example.unifiedreader.feature.library.covers.RemoteCoverStorageDirectory
import com.example.unifiedreader.feature.reader.core.ServerAnswer
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.timeout
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.head
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import io.ktor.http.encodeURLPathPart
import io.ktor.http.isSuccess
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * The desk's whole library as a source, through the pairing ([KatanaDeskConnection]): its address, the pass it gave
 * this device ([accessToken]), and its Tailscale address as the backup, so the library answers at home and away.
 * [username] is the desk's id.
 */
data class KatanaDeskStoredSession(
    override val displayName: String,
    override val baseUrl: String,
    override val backupBaseUrl: String? = null,
    override val activeBaseUrl: String? = null,
    override val username: String,
    val accessToken: String,
) : AddressedSession<KatanaDeskStoredSession> {
    override val sourceType = SourceType.KATANA_DESK

    override fun withActiveBaseUrl(activeBaseUrl: String) = copy(activeBaseUrl = activeBaseUrl)
}

/** What the paired desk's hello said of it: what it serves and where it answers; and which address answered last. */
data class KatanaDeskReach(
    val deskId: String = "",
    val features: Set<String> = emptySet(),
    val homeAddresses: List<String> = emptyList(),
    val tailscaleAddresses: List<String> = emptyList(),
    val activeBaseUrl: String? = null,
)

/**
 * The Katana Desk source's session, made from the pairing and the desk's last hello. There is one only while a desk
 * is paired and says it serves its library (protocol 2, `features` has "library"); an older desk keeps only the books
 * brought here. Saving a session keeps the address that answered; [clear] forgets what the hello said, so the source
 * goes until the next hello (the pairing itself belongs to the desk's own row in Settings).
 */
@Singleton
class KatanaDeskSessionStore @Inject constructor(
    @param:ApplicationContext context: Context,
    private val connection: KatanaDeskConnection,
    @ApplicationScope scope: CoroutineScope,
) : SourceSessionStore<KatanaDeskStoredSession> {
    private val prefs = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val reachState = MutableStateFlow(readReach())

    val reach: StateFlow<KatanaDeskReach> = reachState

    override val sessionFlow: StateFlow<KatanaDeskStoredSession?> =
        combine(connection.paired, reachState, ::katanaDeskLibrarySession)
            .stateIn(scope, SharingStarted.Eagerly, katanaDeskLibrarySession(connection.paired.value, reachState.value))

    /** The session as it stands this moment (the flow follows a beat later). */
    fun currentSession(): KatanaDeskStoredSession? = katanaDeskLibrarySession(connection.paired.value, reachState.value)

    /** Keeps what the paired desk's hello said; the address that answered stays while it is still one of the desk's. */
    internal fun saveHello(hello: KatanaDeskHello) {
        val current = reachState.value
        val next = KatanaDeskReach(
            deskId = hello.deskId,
            features = hello.features,
            homeAddresses = hello.homeAddresses,
            tailscaleAddresses = hello.tailscaleAddresses,
            activeBaseUrl = current.activeBaseUrl.takeIf { current.deskId == hello.deskId },
        )
        if (next != current) write(next)
    }

    override suspend fun save(session: KatanaDeskStoredSession) {
        val current = reachState.value
        if (current.activeBaseUrl != session.activeBaseUrl) write(current.copy(activeBaseUrl = session.activeBaseUrl))
    }

    override suspend fun clear() {
        write(KatanaDeskReach())
    }

    private fun write(reach: KatanaDeskReach) {
        prefs.edit()
            .putString(KEY_DESK, reach.deskId)
            .putString(KEY_FEATURES, reach.features.joinToString(LIST_SEPARATOR))
            .putString(KEY_HOME, reach.homeAddresses.joinToString(LIST_SEPARATOR))
            .putString(KEY_TAILSCALE, reach.tailscaleAddresses.joinToString(LIST_SEPARATOR))
            .putString(KEY_ACTIVE, reach.activeBaseUrl)
            .apply()
        reachState.value = reach
    }

    private fun readReach(): KatanaDeskReach = KatanaDeskReach(
        deskId = prefs.getString(KEY_DESK, null).orEmpty(),
        features = prefs.getString(KEY_FEATURES, null).listed().toSet(),
        homeAddresses = prefs.getString(KEY_HOME, null).listed(),
        tailscaleAddresses = prefs.getString(KEY_TAILSCALE, null).listed(),
        activeBaseUrl = prefs.getString(KEY_ACTIVE, null)?.takeIf(String::isNotBlank),
    )

    private fun String?.listed(): List<String> = orEmpty().split(LIST_SEPARATOR).map(String::trim).filter(String::isNotEmpty)

    private companion object {
        const val PREFERENCES = "katana_desk_library"
        const val KEY_DESK = "desk"
        const val KEY_FEATURES = "features"
        const val KEY_HOME = "home"
        const val KEY_TAILSCALE = "tailscale"
        const val KEY_ACTIVE = "active"
        const val LIST_SEPARATOR = ","
    }
}

/**
 * The library's session for [paired] by what its hello said ([reach]); null while no desk is paired, the hello was
 * another desk's, or the desk doesn't serve its library. The desk's first Tailscale address (on the port the pairing
 * uses) is the backup to the address it was paired at.
 */
internal fun katanaDeskLibrarySession(paired: KatanaDeskPaired?, reach: KatanaDeskReach): KatanaDeskStoredSession? {
    if (paired == null || paired.token.isBlank()) return null
    if (paired.deskId.isNotEmpty() && reach.deskId != paired.deskId) return null
    if (KATANA_DESK_LIBRARY_FEATURE !in reach.features) return null
    val port = paired.address.normalizedDeskAddress().substringAfterLast(':').toIntOrNull() ?: KATANA_DESK_PORT
    val tailscale = reach.tailscaleAddresses.firstOrNull { ipv4Of(it) != null }
        ?: reach.tailscaleAddresses.firstOrNull()?.let { host -> if (host.contains(':') && !host.startsWith("[")) "[$host]" else host }
    val backup = tailscale?.let { host -> deskBaseUrl("$host:$port") }?.takeIf { it != paired.baseUrl }
    return KatanaDeskStoredSession(
        displayName = paired.name.ifBlank { KATANA_DESK_NAME },
        baseUrl = paired.baseUrl,
        backupBaseUrl = backup,
        activeBaseUrl = reach.activeBaseUrl?.takeIf { it == paired.baseUrl || it == backup },
        username = paired.deskId,
        accessToken = paired.token,
    )
}

/** The desk's protocol-2 requests (its whole library, live changes, covers); [grimmory] is its Grimmory-shaped API. */
internal class KatanaDeskApi(
    private val http: HttpClient,
    baseUrl: String,
) {
    private val base = baseUrl.trimEnd('/')

    val grimmory: GrimmoryApi = KtorGrimmoryApi(httpClient = http, baseUrl = base)

    /** The desk's hello at this address; null for an answer that isn't Katana Desk's. */
    suspend fun hello(): KatanaDeskHello? {
        val response = http.get("$base$KATANA_DESK_HELLO_PATH")
        return if (response.status.isSuccess()) parseKatanaDeskHello(response.bodyAsText()) else null
    }

    /** A page of the library: changed after [since] (0: all of it), from the book after [after]. */
    suspend fun library(token: String, since: Long, after: Long, limit: Int = KATANA_DESK_LIBRARY_PAGE_SIZE): KatanaDeskLibraryPage {
        val response = http.get("$base/katana-sync/v1/library") {
            bearerAuth(token)
            parameter("since", since)
            parameter("after", after)
            parameter("limit", limit)
        }
        return parseKatanaDeskLibraryPage(response.answer("list its library"))
    }

    /** Waits up to [waitMillis] for a place or the library to change after [since]. */
    suspend fun changes(token: String, since: Long, waitMillis: Long): KatanaDeskChanges {
        val response = http.get("$base/katana-sync/v1/changes") {
            bearerAuth(token)
            parameter("since", since)
            parameter("wait", waitMillis)
            // The desk holds the answer for the whole wait: the client's own silence limit has to outlast it.
            timeout {
                requestTimeoutMillis = waitMillis + CHANGES_SLACK_MILLIS
                socketTimeoutMillis = waitMillis + CHANGES_SLACK_MILLIS
            }
        }
        return parseKatanaDeskChanges(response.answer("say what changed"))
    }

    /** The cover of [bookId], [width] pixels wide (the desk makes it 64 to 600). */
    suspend fun cover(token: String, bookId: String, width: Int = KATANA_DESK_COVER_WIDTH): ByteArray {
        val response = http.get("$base$KATANA_DESK_COVER_PATH_PREFIX$bookId/cover") {
            bearerAuth(token)
            parameter("w", width)
        }
        response.answerStatus("send the cover")
        return response.body<ByteArray>()
    }

    /** The length and version (ETag) of [bookId]'s file, for reading it by range. */
    suspend fun contentInfo(token: String, bookId: String): KatanaDeskContentInfo {
        val response = http.head("$base$KATANA_DESK_CONTENT_PATH_PREFIX$bookId/content") {
            bearerAuth(token)
            header(KATANA_DESK_STREAM_HEADER, "1")
            // The file's own length, not a compressed answer's.
            header(HttpHeaders.AcceptEncoding, "identity")
        }
        response.answerStatus("say how big the book is")
        val length = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
            ?: error("Katana Desk didn't say how big the book is.")
        return KatanaDeskContentInfo(length = length, version = response.headers[HttpHeaders.ETag])
    }

    /** Bytes [from] to [toInclusive] of [bookId]'s file: all of them, or an IOException when fewer came. */
    suspend fun contentRange(token: String, bookId: String, from: Long, toInclusive: Long): ByteArray {
        val response = http.get("$base$KATANA_DESK_CONTENT_PATH_PREFIX$bookId/content") {
            bearerAuth(token)
            header(KATANA_DESK_STREAM_HEADER, "1")
            header(HttpHeaders.Range, "bytes=$from-$toInclusive")
            // The bytes as they are in the file: a compressed part would come back another size.
            header(HttpHeaders.AcceptEncoding, "identity")
        }
        response.answerStatus("send part of the book")
        val range = response.headers[HttpHeaders.ContentRange]
        // A whole file instead of the part (no range support) would be the wrong bytes at the wrong place.
        if (response.status.value != HTTP_PARTIAL_CONTENT || range == null || !range.startsWith("bytes $from-")) {
            error("Katana Desk didn't send part of the book (${response.status.value}).")
        }
        val bytes = response.body<ByteArray>()
        if (bytes.size.toLong() != toInclusive - from + 1) {
            throw java.io.IOException("Katana Desk sent ${bytes.size} bytes of ${toInclusive - from + 1}.")
        }
        return bytes
    }

    /** What [bookId]'s pages are, for a book read a page at a time (a comic, a DjVu book). */
    suspend fun pages(token: String, bookId: String): KatanaDeskPages {
        val response = http.get("$base$KATANA_DESK_PAGES_PATH_PREFIX$bookId/pages") {
            bearerAuth(token)
            header(KATANA_DESK_STREAM_HEADER, "1")
            // The desk opens the archive to count its pages: a big one takes a few seconds.
            timeout { socketTimeoutMillis = PAGES_WAIT_MILLIS }
        }
        return parseKatanaDeskPages(response.answer("list the book's pages"))
    }

    /**
     * Page [pageIndex] (from 0) of [bookId]: a comic's page as it is in the archive, a DjVu page drawn [width] wide.
     * The whole image, or an IOException when fewer bytes came than the desk said.
     */
    suspend fun page(token: String, bookId: String, pageIndex: Int, width: Int? = null): ByteArray {
        val response = http.get("$base$KATANA_DESK_PAGES_PATH_PREFIX$bookId/pages/$pageIndex") {
            bearerAuth(token)
            header(KATANA_DESK_STREAM_HEADER, "1")
            if (width != null) parameter("w", width)
            timeout { socketTimeoutMillis = PAGES_WAIT_MILLIS }
        }
        response.answerStatus("send the page")
        val bytes = response.body<ByteArray>()
        val expected = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
        if (expected != null && bytes.size.toLong() != expected) {
            throw java.io.IOException("Katana Desk sent ${bytes.size} bytes of the page's $expected.")
        }
        return bytes
    }

    /**
     * Home's figures (the dashboard). With the [etag] of the answer kept on the phone, the desk answers 304 with no
     * body when nothing changed: then [KatanaDeskDashboardAnswer.body] is null and the kept answer still holds.
     */
    suspend fun dashboard(token: String, etag: String?): KatanaDeskDashboardAnswer {
        val response = http.get("$base$KATANA_DESK_DASHBOARD_PATH") {
            bearerAuth(token)
            if (etag != null) header(HttpHeaders.IfNoneMatch, etag)
        }
        if (response.status.value == HTTP_NOT_MODIFIED) return KatanaDeskDashboardAnswer(body = null, etag = etag)
        val body = response.answer("send its Home figures")
        return KatanaDeskDashboardAnswer(body = body, etag = response.headers[HttpHeaders.ETag])
    }

    /** His cards changed since [since] (ms; 0 = all), the ones removed, and his kinds (`GET /katana-sync/v1/notes`). */
    suspend fun notes(token: String, since: Long): String =
        http.get("$base$KATANA_DESK_NOTES_PATH") {
            bearerAuth(token)
            parameter("since", since)
        }.answer("send your notes")

    /** Changes one card on the desk (`PUT /katana-sync/v1/notes/{uuid}`, only the fields in [json]); the card as saved. */
    suspend fun changeNote(token: String, uuid: String, json: String): String =
        http.put("$base$KATANA_DESK_NOTES_PATH/${uuid.encodeURLPathPart()}") {
            bearerAuth(token)
            setBody(TextContent(json, ContentType.Application.Json))
        }.answer("save the note")

    /** The passage of a card in its paragraph, cut where he hasn't read yet (`GET /katana-sync/v1/notes/{uuid}/peek`). */
    suspend fun peek(token: String, uuid: String): String =
        http.get("$base$KATANA_DESK_NOTES_PATH/${uuid.encodeURLPathPart()}/peek") { bearerAuth(token) }.answer("show the passage")

    /** The Journal's last [days] days and its Books table for [period] (`GET /katana-sync/v1/journal`). */
    suspend fun journal(token: String, days: Int, period: String): String =
        http.get("$base$KATANA_DESK_JOURNAL_PATH") {
            bearerAuth(token)
            parameter("days", days)
            parameter("period", period)
        }.answer("send the journal")

    private suspend fun HttpResponse.answer(what: String): String {
        answerStatus(what)
        return bodyAsText()
    }

    private suspend fun HttpResponse.answerStatus(what: String) {
        if (status.value == HTTP_UNAUTHORIZED) throw KatanaDeskRefused("Katana Desk forgot this device. Pair it again.")
        // An answer, not a lost connection (IOException would be): the desk stays online and no other address is tried.
        // The desk says why in its own words ("Drive D: isn't connected…"), and the reader shows them.
        if (!status.isSuccess()) {
            val words = runSuspendCatching { org.json.JSONObject(bodyAsText()).optString("message") }.getOrNull()?.trim().orEmpty()
            throw ServerAnswer(words.ifEmpty { "Katana Desk couldn't $what (${status.value})." })
        }
    }

    private companion object {
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_PARTIAL_CONTENT = 206
        const val HTTP_NOT_MODIFIED = 304
        const val CHANGES_SLACK_MILLIS = 15_000L
        const val PAGES_WAIT_MILLIS = 60_000L
    }
}

interface KatanaDeskCoverDataSource : RemoteCoverDataSource {
    override val usesRemoteDisplayFallback: Boolean
        get() = false
}

/** The desk's covers, fetched with its pass (a bearer GET, not a link with a token) and kept as files. */
internal class KatanaDeskCoverRepository(
    httpClient: HttpClient,
    sessionStore: KatanaDeskSessionStore,
    coverCacheResolver: RemoteCoverCacheResolver,
) : SourceCoverRepository<KatanaDeskStoredSession, KatanaDeskApi>(
    sourceType = SourceType.KATANA_DESK,
    storage = RemoteCoverStorageDirectory(storageDirectoryName = KATANA_DESK_COVER_DIRECTORY_NAME),
    credentialStore = sessionStore,
    createApi = { baseUrl -> KatanaDeskApi(httpClient, baseUrl) },
    coverCacheResolver = coverCacheResolver,
),
    KatanaDeskCoverDataSource {
    // The cover's path carries its version (coverV), so a cover set anew on the PC is a new file here.
    override fun ReadableItem.coverCacheFileName(): String = remoteCacheFileName(extension = "cover", fileKey = null)

    override fun ReadableItem.legacyCoverCacheFileNames(session: KatanaDeskStoredSession?): List<String> = emptyList()

    override suspend fun downloadCover(api: KatanaDeskApi, session: KatanaDeskStoredSession, item: ReadableItem): ByteArray =
        api.cover(token = session.accessToken, bookId = item.remoteId ?: error("Unable to resolve the Katana Desk book id."))
}

interface KatanaDeskContentDataSource : com.example.unifiedreader.feature.downloads.RemoteItemDownloadDataSource

/**
 * The desk's books kept here, whole, through the download queue, and opened from there (a book opened before it is
 * kept is fetched first, as Grimmory's are). The download goes on from its bytes after a break (Range). Stage B
 * streams instead: [ReadableAccessResolver] is where a desk book would open as a stream.
 */
class KatanaDeskContentRepository(
    context: Context,
    private val httpClient: HttpClient,
    private val sessionStore: KatanaDeskSessionStore,
    private val cacheInvalidationDispatcher: DownloadedRemoteComicCacheInvalidationDispatcher,
) : RemoteDocumentDownloadRepository<KatanaDeskStoredSession>(
    context = context,
    sourceType = SourceType.KATANA_DESK,
    storageDirectoryName = "katana-desk-documents",
    supportedFormats = AppReadableFormats,
    sessionStore = sessionStore,
    missingSessionMessage = "Pair with Katana Desk on your PC before opening its books.",
),
    KatanaDeskContentDataSource {
    override suspend fun download(
        session: KatanaDeskStoredSession,
        item: ReadableItem,
        remoteItemId: String,
        target: PartialDownloadFile,
    ) {
        runWithStoredSessionAddressFailover(
            sessionStore = sessionStore,
            session = session,
            createApi = { baseUrl -> KatanaDeskApi(httpClient, baseUrl) },
        ) { api, activeSession ->
            api.grimmory.downloadBookContentResumably(
                accessToken = activeSession.accessToken,
                bookId = remoteItemId,
                bookType = item.remoteFileType ?: item.format.name,
                target = target,
            )
        }
    }

    // The file's size is part of its name: a book whose file changed on the PC is fetched again.
    override fun cacheFileName(
        item: ReadableItem,
        extension: String,
    ): String = item.remoteCacheFileName(
        extension = extension,
        coverUrl = null,
        fileKey = listOfNotNull(item.remoteFileType, item.remoteFileSizeKb?.toString()).joinToString("-"),
    )

    override fun onStoredDocumentChanged(
        item: ReadableItem,
    ) {
        cacheInvalidationDispatcher.invalidate(item.id)
    }
}

/** Online when the desk answers its library at one of its addresses with this device's pass. */
class KatanaDeskRemoteSourceHealthCheck(
    private val httpClient: HttpClient,
    private val sessionStore: KatanaDeskSessionStore,
) : RemoteSourceHealthCheck {
    override val sourceType: SourceType = SourceType.KATANA_DESK

    override suspend fun check(): RemoteSourceHealthCheckResult {
        val session = sessionStore.sessionFlow.value ?: return RemoteSourceHealthCheckResult.NotConfigured
        runWithStoredSessionAddressFailover(
            sessionStore = sessionStore,
            session = session,
            createApi = { baseUrl -> KatanaDeskApi(httpClient, baseUrl) },
        ) { api, activeSession ->
            // The whole library would be a big answer: what changed from now on (nothing, or a book) shows the pass works.
            api.library(token = activeSession.accessToken, since = System.currentTimeMillis(), after = 0L, limit = 1)
        }
        return RemoteSourceHealthCheckResult.Online
    }
}

/** What a desk serves when it serves its whole library (hello's `features`). */
internal const val KATANA_DESK_LIBRARY_FEATURE = "library"

/** Books per library page: the most the desk gives. */
internal const val KATANA_DESK_LIBRARY_PAGE_SIZE = 2000

/** The cover width asked of the desk: its largest, sharp on a tablet's grid; the cache makes the smaller sizes. */
private const val KATANA_DESK_COVER_WIDTH = 600
