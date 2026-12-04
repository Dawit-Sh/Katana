package com.example.unifiedreader

import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.model.runSuspendCatching
import com.example.unifiedreader.feature.settings.RemoteSourceConnectionUiState
import com.example.unifiedreader.feature.settings.ServerConnectionAction
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope

/** What a sync of the desk's library needs: which desk (its address and id). */
data class KatanaDeskSyncRequest(
    override val baseUrl: String,
    override val username: String,
) : SourceSyncRequest

/**
 * The Katana Desk source's connection: there is no sign-in form (pairing in Settings' Katana Desk row is the sign-in),
 * only the library's refresh, which looks at what changed on the desk ([KatanaDeskLibrarySync]); Settings' Sync now
 * reads the whole library again.
 */
class AppKatanaDeskRemoteSourceController @Inject constructor(
    private val sessionStore: KatanaDeskSessionStore,
    private val librarySync: KatanaDeskLibrarySync,
    remoteCoverController: RemoteCoverController,
    sourceSyncTimes: SourceSyncTimeStore,
) : RemoteSourceConnectionController<KatanaDeskSyncRequest, KatanaDeskStoredSession>(
    source = SourceType.KATANA_DESK,
    sessionFlow = sessionStore.sessionFlow,
    remoteCoverController = remoteCoverController,
    sourceSyncTimes = sourceSyncTimes,
    libraryLists = null,
) {
    /** Looks at the desk's library: what changed ([inPlace], the library's refresh), else all of it. */
    fun refresh(
        stateProvider: AppUiStateProvider,
        updateState: AppUiStateUpdater,
        scope: CoroutineScope,
        inPlace: Boolean = false,
    ) {
        val action = if (inPlace) ServerConnectionAction.FastSync else ServerConnectionAction.Sync
        sync(action, stayInPlace = inPlace, stateProvider, updateState, scope)
    }

    override fun missingSessionMessage(action: ServerConnectionAction): String =
        "Pair with Katana Desk on your PC to see its books."

    override fun prepareConnect(connection: RemoteSourceConnectionUiState) = prepareRefresh(connection)

    override fun prepareRefresh(
        connection: RemoteSourceConnectionUiState,
    ): SourceSyncPreparation<KatanaDeskSyncRequest, KatanaDeskStoredSession> {
        val session = sessionStore.currentSession() ?: return SourceSyncPreparation.MissingSession
        return SourceSyncPreparation.Ready(
            request = KatanaDeskSyncRequest(baseUrl = session.baseUrl, username = session.username),
            activeConnection = connection.withStoredSession(session),
            fallbackSession = session,
            successConnectionMessage = "Katana Desk library synced.",
            failurePrefix = "Unable to sync Katana Desk",
        )
    }

    override fun refreshedConnectionState(connection: RemoteSourceConnectionUiState) =
        connection.copy(hasStoredSession = sessionStore.sessionFlow.value != null)

    override suspend fun executeConnect(
        preparation: SourceSyncPreparation.Ready<KatanaDeskSyncRequest, KatanaDeskStoredSession>,
    ): SourceConnectExecutionResult = when (
        val result = execute(preparation, ServerConnectionAction.FastSync, clearCoverState = {}, onProgress = {})
    ) {
        is SourceSyncExecutionResult.Success -> SourceConnectExecutionResult.Success(
            libraryCount = result.libraryCount,
            connection = result.connection,
        )
        is SourceSyncExecutionResult.Failure -> SourceConnectExecutionResult.Failure(result.message, result.connection)
    }

    override suspend fun executeSync(
        preparation: SourceSyncPreparation.Ready<KatanaDeskSyncRequest, KatanaDeskStoredSession>,
        action: ServerConnectionAction,
        clearCoverState: suspend () -> Unit,
        onProgress: (SourceSyncProgress) -> Unit,
    ): SourceSyncExecutionResult = execute(preparation, action, clearCoverState, onProgress)

    private suspend fun execute(
        preparation: SourceSyncPreparation.Ready<KatanaDeskSyncRequest, KatanaDeskStoredSession>,
        action: ServerConnectionAction,
        clearCoverState: suspend () -> Unit,
        onProgress: (SourceSyncProgress) -> Unit,
    ): SourceSyncExecutionResult = runSuspendCatching {
        val result = librarySync.sync(full = action == ServerConnectionAction.Sync, onProgress = onProgress)
        if (result.hasCatalogChanges) clearCoverState()
        SourceSyncExecutionResult.Success(
            libraryCount = result.libraryCount,
            itemCount = result.total,
            supportedFormatCounts = result.entries.groupingBy { entry -> entry.item.format }.eachCount(),
            hasCatalogChanges = result.hasCatalogChanges,
            connection = preparation.activeConnection.copy(
                hasStoredSession = true,
                isConnecting = false,
                syncProgressFraction = null,
                syncProgressLabel = null,
                message = preparation.successConnectionMessage,
                isError = false,
            ),
        )
    }.getOrElse { throwable ->
        val message = "${preparation.failurePrefix}: ${throwable.userFacingMessage()}"
        SourceSyncExecutionResult.Failure(
            message = message,
            connection = preparation.activeConnection.copy(
                isConnecting = false,
                syncProgressFraction = null,
                syncProgressLabel = null,
                message = message,
                isError = true,
            ),
        )
    }

    override val syncStartProgress = SourceSyncProgress("Asking Katana Desk for its library.", null)
}
