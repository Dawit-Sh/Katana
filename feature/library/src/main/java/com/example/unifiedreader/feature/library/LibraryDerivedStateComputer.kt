package com.example.unifiedreader.feature.library

import com.example.unifiedreader.core.model.FormatType
import com.example.unifiedreader.core.model.LibraryFilterFacets
import com.example.unifiedreader.core.model.LibraryFilterState
import com.example.unifiedreader.core.model.LibraryReadingStatus
import com.example.unifiedreader.core.model.LibrarySortMode
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.model.buildContextualLibraryFilterFacets
import com.example.unifiedreader.core.model.isKavitaSeriesContainer
import com.example.unifiedreader.core.model.isStumpSeriesContainer
import com.example.unifiedreader.core.model.kavitaSeriesContainerId
import com.example.unifiedreader.core.model.stumpSeriesContainerId
import java.util.Base64
import javax.inject.Inject

class LibraryDerivedStateComputer @Inject constructor() {
    private var cachedSourceIndexKey: SourceIndexCacheKey? = null
    private var cachedSourceIndex: LibrarySourceIndex? = null
    private val derivedStateCache =
        object : LinkedHashMap<LibraryDerivedStateCacheKey, LibraryDerivedState>(DERIVED_STATE_CACHE_LIMIT, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<LibraryDerivedStateCacheKey, LibraryDerivedState>,
            ): Boolean = size > DERIVED_STATE_CACHE_LIMIT
        }

    // Filter facets are the most expensive part of a recompute (~10 filtered passes over the source
    // items). They depend on the item set + filters + local availability + read status, but NOT on
    // raw reading progress, so a progress-only change (read a page) can reuse them instead of
    // rescanning the whole catalog. Cached separately from [derivedStateCache], which keys on raw
    // progress and therefore misses whenever progress changes.
    private val filterFacetsCache =
        object : LinkedHashMap<LibraryFilterFacetsCacheKey, LibraryFilterFacets>(FACETS_CACHE_LIMIT, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<LibraryFilterFacetsCacheKey, LibraryFilterFacets>,
            ): Boolean = size > FACETS_CACHE_LIMIT
        }

    // The last full compute, so a new one hands on its unchanged parts as the same objects.
    @Volatile
    private var lastComputed: LibraryDerivedState? = null

    fun compute(
        input: LibraryDerivedStateInput,
    ): LibraryDerivedState {
        val computeStart = LibraryPerfLog.startNanos()
        val sourceIndex = LibraryPerfLog.section("derived.sourceIndex") { sourceIndexFor(input) }
        val cacheKey = LibraryDerivedStateCacheKey(
            sourceIndexKey = cachedSourceIndexKey ?: SourceIndexCacheKey(input.libraries, input.items),
            selectedSource = input.selectedSource,
            selectedKavitaSeriesKey = input.selectedKavitaSeriesKey,
            selectedStumpSeriesKey = input.selectedStumpSeriesKey,
            orderedItemScope = input.orderedItemScope,
            selectedLibraryFilters = input.selectedLibraryFilters,
            selectedLibrarySearchQuery = input.selectedLibrarySearchQuery,
            selectedLibrarySortMode = input.selectedLibrarySortMode,
            progressByItemId = input.progressByItemId,
            ratingByItemId = input.ratingByItemId,
            downloadedRemoteItemIds = input.downloadedRemoteItemIds,
            locallyAvailableRemoteItemIds = input.locallyAvailableRemoteItemIds,
            downloadingRemoteItemIds = input.downloadingRemoteItemIds,
            pagedGridActive = input.pagedGridActive,
        )
        derivedStateCache[cacheKey]?.let { cached ->
            LibraryPerfLog.logSince(
                "derived.compute HIT [${input.selectedSource} sort=${input.selectedLibrarySortMode} paged=${input.pagedGridActive}]",
                computeStart,
            )
            return cached
        }

        val sourceItems = sourceIndex.sourceItems(input)
        val displayProgressByItemId = buildDisplayProgressByItemId(
            input = input,
            sourceIndex = sourceIndex,
        )
        val readingStatusByItemId = buildReadingStatusByItemId(
            input = input,
            sourceIndex = sourceIndex,
            sourceItems = sourceItems,
            progressByItemId = displayProgressByItemId,
        )
        val pageCountByItemId = LibraryPerfLog.section("derived.pageCounts") {
            buildPageCountByItemId(input, sourceIndex, sourceItems, displayProgressByItemId)
        }
        val displayRatingByItemId = buildDisplayRatingByItemId(
            input = input,
            sourceIndex = sourceIndex,
            progressByItemId = displayProgressByItemId,
        )
        val activeDownloadingItemIds = buildActiveDownloadingItemIds(
            downloadingItemIds = input.downloadingRemoteItemIds,
            sourceIndex = sourceIndex,
        )
        val downloadActionSourceItems = (sourceItems + sourceIndex.rawSourceItems(input.selectedSource))
            .distinctBy(ReadableItem::id)
        val remoteDownloadActionAvailability =
            LibraryPerfLog.section("derived.downloadAvailability[roots=${downloadActionSourceItems.size}]") {
                buildRemoteDownloadActionAvailability(
                    sourceItems = downloadActionSourceItems,
                    downloadedItemIds = input.downloadedRemoteItemIds,
                    activeDownloadingItemIds = activeDownloadingItemIds,
                    actionItemsProvider = sourceIndex::resolveDownloadActionItems,
                )
            }
        val visibleItems = if (input.pagedGridActive) {
            // Room paging serves (and sorts) the grid, so the in-memory last-read/date-added sort is
            // redundant. Leave the source set unsorted — same membership (paging implies no
            // filters/search) — and skip the per-progress-update re-sort + last-read map build.
            sourceItems
        } else {
            LibraryPerfLog.section("derived.visibleItems.sort[${input.selectedLibrarySortMode}]") {
                buildVisibleLibraryItems(
                    sourceItems = sourceItems,
                    filterState = input.selectedLibraryFilters,
                    searchQuery = input.selectedLibrarySearchQuery,
                    sortMode = input.selectedLibrarySortMode,
                    downloadedRemoteItemIds = input.locallyAvailableRemoteItemIds,
                    lastReadAtEpochMillisByItemId = lastReadAtEpochMillisByItemId(
                        input = input,
                        sourceIndex = sourceIndex,
                        progressByItemId = displayProgressByItemId,
                    ),
                    readingStatusByItemId = readingStatusByItemId,
                    pageCountByItemId = pageCountByItemId,
                    forceSeriesIssueOrder = input.isSeriesBrowseActive,
                    preserveInputOrder = input.orderedItemScope != null,
                )
            }
        }
        val selectedLibraryFilterFacets = LibraryPerfLog.section("derived.facets") {
            cachedFilterFacets(
                input = input,
                sourceItems = sourceItems,
                readingStatusByItemId = readingStatusByItemId,
                pageCountByItemId = pageCountByItemId,
            )
        }
        // What came out the same as last time is handed on as last time's object (see [sameAs]).
        val last = lastComputed
        return LibraryDerivedState(
            sourceItems = sourceItems.sameAs(last?.sourceItems),
            selectedLibraryFilterFacets = selectedLibraryFilterFacets.sameAs(last?.selectedLibraryFilterFacets),
            selectedSourceLibraryTitlesById = sourceIndex.selectedSourceLibraryTitlesById(input.selectedSource)
                .sameAs(last?.selectedSourceLibraryTitlesById),
            displayProgressByItemId = displayProgressByItemId.sameAs(last?.displayProgressByItemId),
            displayRatingByItemId = displayRatingByItemId.sameAs(last?.displayRatingByItemId),
            pageCountByItemId = pageCountByItemId.sameAs(last?.pageCountByItemId),
            remoteDownloadActionAvailability = remoteDownloadActionAvailability.sameAs(last?.remoteDownloadActionAvailability),
            visibleItems = visibleItems.sameAs(last?.visibleItems),
            libraryBrowseContextKey = buildLibraryBrowseContextKey(input),
        ).also { derivedState ->
            lastComputed = derivedState
            derivedStateCache[cacheKey] = derivedState
            LibraryPerfLog.logSince(
                "derived.compute MISS [${input.selectedSource} sort=${input.selectedLibrarySortMode} paged=${input.pagedGridActive}]",
                computeStart,
            )
        }
    }

    fun computeQuick(
        input: LibraryDerivedStateInput,
    ): LibraryDerivedState {
        val sourceIndex = sourceIndexFor(input)
        val sourceItems = sourceIndex.sourceItems(input)
        val displayProgressByItemId = buildDisplayProgressByItemId(
            input = input,
            sourceIndex = sourceIndex,
        )
        val readingStatusByItemId = buildReadingStatusByItemId(
            input = input,
            sourceIndex = sourceIndex,
            sourceItems = sourceItems,
            progressByItemId = displayProgressByItemId,
        )
        val pageCountByItemId = buildPageCountByItemId(input, sourceIndex, sourceItems, displayProgressByItemId)
        return LibraryDerivedState(
            sourceItems = sourceItems,
            selectedLibraryFilterFacets = cachedFilterFacets(
                input = input,
                sourceItems = sourceItems,
                readingStatusByItemId = readingStatusByItemId,
                pageCountByItemId = pageCountByItemId,
            ),
            selectedSourceLibraryTitlesById = sourceIndex.selectedSourceLibraryTitlesById(input.selectedSource),
            displayProgressByItemId = displayProgressByItemId,
            pageCountByItemId = pageCountByItemId,
            displayRatingByItemId = buildDisplayRatingByItemId(
                input = input,
                sourceIndex = sourceIndex,
                progressByItemId = displayProgressByItemId,
            ),
            remoteDownloadActionAvailability = RemoteDownloadActionAvailability(),
            hasAllBadges = false,
            visibleItems = if (input.pagedGridActive) {
                sourceItems
            } else {
                buildVisibleLibraryItems(
                    sourceItems = sourceItems,
                    filterState = input.selectedLibraryFilters,
                    searchQuery = input.selectedLibrarySearchQuery,
                    sortMode = input.selectedLibrarySortMode,
                    downloadedRemoteItemIds = input.locallyAvailableRemoteItemIds,
                    lastReadAtEpochMillisByItemId = lastReadAtEpochMillisByItemId(
                        input = input,
                        sourceIndex = sourceIndex,
                        progressByItemId = displayProgressByItemId,
                    ),
                    readingStatusByItemId = readingStatusByItemId,
                    pageCountByItemId = pageCountByItemId,
                    forceSeriesIssueOrder = input.isSeriesBrowseActive,
                    preserveInputOrder = input.orderedItemScope != null,
                )
            },
            libraryBrowseContextKey = buildLibraryBrowseContextKey(input),
        )
    }

    private fun sourceIndexFor(
        input: LibraryDerivedStateInput,
    ): LibrarySourceIndex {
        val key = SourceIndexCacheKey(
            libraries = input.libraries,
            items = input.items,
        )
        val cachedKey = cachedSourceIndexKey
        val cachedIndex = cachedSourceIndex
        if (cachedKey == key && cachedIndex != null) {
            return cachedIndex
        }
        return LibrarySourceIndex.build(
            libraries = input.libraries,
            items = input.items,
        ).also { index ->
            cachedSourceIndexKey = key
            cachedSourceIndex = index
        }
    }

    private fun cachedFilterFacets(
        input: LibraryDerivedStateInput,
        sourceItems: List<ReadableItem>,
        readingStatusByItemId: Map<String, LibraryReadingStatus>,
        pageCountByItemId: Map<String, Int>,
    ): LibraryFilterFacets {
        val key = LibraryFilterFacetsCacheKey(
            sourceIndexKey = cachedSourceIndexKey ?: SourceIndexCacheKey(input.libraries, input.items),
            selectedSource = input.selectedSource,
            selectedKavitaSeriesKey = input.selectedKavitaSeriesKey,
            selectedStumpSeriesKey = input.selectedStumpSeriesKey,
            orderedItemScope = input.orderedItemScope,
            selectedLibraryFilters = input.selectedLibraryFilters,
            locallyAvailableRemoteItemIds = input.locallyAvailableRemoteItemIds,
            readingStatusByItemId = readingStatusByItemId,
            pageCountByItemId = pageCountByItemId,
        )
        filterFacetsCache[key]?.let { return it }
        return buildContextualLibraryFilterFacets(
            items = sourceItems,
            filters = input.selectedLibraryFilters,
            downloadedRemoteItemIds = input.locallyAvailableRemoteItemIds,
            readingStatusProvider = { item -> readingStatusByItemId[item.id] },
            pageCountProvider = { item -> pageCountByItemId[item.id] },
        ).also { facets -> filterFacetsCache[key] = facets }
    }

    private fun buildDisplayProgressByItemId(
        input: LibraryDerivedStateInput,
        sourceIndex: LibrarySourceIndex,
    ): Map<String, ItemProgressSummary> {
        if (input.isSeriesBrowseActive) return input.progressByItemId
        val rootSeriesProgressByItemId = when (input.selectedSource) {
            SourceType.KAVITA -> buildCompletedRootSeriesProgressByItemId(
                issuesBySeriesKey = sourceIndex.issueGroupsFor(SourceType.KAVITA),
                progressByItemId = input.progressByItemId,
                seriesContainerId = ::kavitaSeriesContainerId,
            )

            SourceType.STUMP -> buildCompletedRootSeriesProgressByItemId(
                issuesBySeriesKey = sourceIndex.issueGroupsFor(SourceType.STUMP),
                progressByItemId = input.progressByItemId,
                seriesContainerId = ::stumpSeriesContainerId,
            )

            SourceType.GRIMMORY,
            SourceType.LOCAL,
            SourceType.KATANA_DESK -> emptyMap()
        }
        if (rootSeriesProgressByItemId.isEmpty()) return input.progressByItemId
        return input.progressByItemId + rootSeriesProgressByItemId
    }

    private fun buildActiveDownloadingItemIds(
        downloadingItemIds: Set<String>,
        sourceIndex: LibrarySourceIndex,
    ): Set<String> = buildSet {
        addAll(downloadingItemIds)
        downloadingItemIds.forEach { downloadingItemId ->
            val downloadingItem = sourceIndex.itemById(downloadingItemId) ?: return@forEach
            addAll(sourceIndex.trackedRemoteDownloadItemIds(downloadingItem))
        }
    }
}

private fun LibrarySourceIndex.sourceItems(
    input: LibraryDerivedStateInput,
): List<ReadableItem> {
    input.orderedItemScope?.let { scope ->
        return scope.itemIds
            .mapNotNull(::itemById)
            .filter { item -> item.sourceType == input.selectedSource }
            .distinctBy(ReadableItem::id)
    }
    return sourceItems(
        selectedSource = input.selectedSource,
        selectedKavitaSeriesKey = input.selectedKavitaSeriesKey,
        selectedStumpSeriesKey = input.selectedStumpSeriesKey,
    )
}

private fun buildDisplayRatingByItemId(
    input: LibraryDerivedStateInput,
    sourceIndex: LibrarySourceIndex,
    progressByItemId: Map<String, ItemProgressSummary>,
): Map<String, LibraryRatingBadgeState> = buildMap {
    input.ratingByItemId.forEach { (itemId, rating) ->
        if (progressByItemId[itemId]?.isComplete == true) {
            put(itemId, itemRatingBadgeState(rating))
        }
    }
    if (input.isSeriesBrowseActive) return@buildMap
    when (input.selectedSource) {
        SourceType.KAVITA -> putSeriesAverageRatings(
            issuesBySeriesKey = sourceIndex.issueGroupsFor(SourceType.KAVITA),
            ratingByItemId = input.ratingByItemId,
            seriesContainerId = ::kavitaSeriesContainerId,
        )

        SourceType.STUMP -> putSeriesAverageRatings(
            issuesBySeriesKey = sourceIndex.issueGroupsFor(SourceType.STUMP),
            ratingByItemId = input.ratingByItemId,
            seriesContainerId = ::stumpSeriesContainerId,
        )

        SourceType.GRIMMORY,
        SourceType.LOCAL,
        SourceType.KATANA_DESK -> Unit
    }
}

private fun buildReadingStatusByItemId(
    input: LibraryDerivedStateInput,
    sourceIndex: LibrarySourceIndex,
    sourceItems: List<ReadableItem>,
    progressByItemId: Map<String, ItemProgressSummary>,
): Map<String, LibraryReadingStatus> = sourceItems.associate { item ->
    item.id to item.libraryReadingStatus(
        input = input,
        sourceIndex = sourceIndex,
        progressByItemId = progressByItemId,
    )
}

private fun ReadableItem.libraryReadingStatus(
    input: LibraryDerivedStateInput,
    sourceIndex: LibrarySourceIndex,
    progressByItemId: Map<String, ItemProgressSummary>,
): LibraryReadingStatus {
    if (!input.isSeriesBrowseActive) {
        val seriesIssueProgress = when {
            isKavitaSeriesContainer() -> remoteId?.let { seriesKey ->
                sourceIndex.issueGroupsFor(SourceType.KAVITA)[seriesKey]
            }

            isStumpSeriesContainer() -> remoteId?.let { seriesKey ->
                sourceIndex.issueGroupsFor(SourceType.STUMP)[seriesKey]
            }

            else -> null
        }?.map { issue -> progressByItemId[issue.id] }
        if (!seriesIssueProgress.isNullOrEmpty()) {
            return when {
                seriesIssueProgress.all { progress -> progress?.isComplete == true } -> LibraryReadingStatus.FINISHED
                seriesIssueProgress.any { progress -> progress?.hasStarted == true || progress?.isComplete == true } ->
                    LibraryReadingStatus.IN_PROGRESS

                else -> LibraryReadingStatus.NOT_STARTED
            }
        }
    }
    val progress = progressByItemId[id]
    return when {
        progress?.isComplete == true -> LibraryReadingStatus.FINISHED
        progress?.hasStarted == true -> LibraryReadingStatus.IN_PROGRESS
        else -> LibraryReadingStatus.NOT_STARTED
    }
}

internal fun MutableMap<String, LibraryRatingBadgeState>.putSeriesAverageRatings(
    issuesBySeriesKey: Map<String, List<ReadableItem>>,
    ratingByItemId: Map<String, Int>,
    seriesContainerId: (String) -> String,
) {
    issuesBySeriesKey.forEach { (seriesKey, issues) ->
        val ratings = issues.mapNotNull { issue -> ratingByItemId[issue.id] }
        seriesAverageRatingBadgeState(ratings)?.let { badgeState ->
            put(seriesContainerId(seriesKey), badgeState)
        }
    }
}

internal fun buildCompletedRootSeriesProgressByItemId(
    issuesBySeriesKey: Map<String, List<ReadableItem>>,
    progressByItemId: Map<String, ItemProgressSummary>,
    seriesContainerId: (String) -> String,
): Map<String, ItemProgressSummary> = issuesBySeriesKey.mapNotNull { (seriesKey, issues) ->
    if (issues.isEmpty()) return@mapNotNull null
    val issueProgress = issues.map { issue -> progressByItemId[issue.id] }
    if (!issueProgress.all { progress -> progress?.isComplete == true }) return@mapNotNull null
    val lastReadAtEpochMillis = issueProgress.maxOf { progress -> progress?.lastReadAtEpochMillis ?: 0L }
    seriesContainerId(seriesKey) to ItemProgressSummary(
        label = "Finished",
        fraction = 1f,
        lastReadAtEpochMillis = lastReadAtEpochMillis,
        isFinished = true,
    )
}.toMap()

internal val LibraryDerivedStateInput.isSeriesBrowseActive: Boolean
    get() = when (selectedSource) {
        SourceType.KAVITA -> selectedKavitaSeriesKey != null
        SourceType.STUMP -> selectedStumpSeriesKey != null
        SourceType.GRIMMORY,
        SourceType.LOCAL,
        SourceType.KATANA_DESK -> false
    }

private fun buildLibraryBrowseContextKey(
    input: LibraryDerivedStateInput,
): String = when (input.selectedSource) {
    SourceType.KAVITA -> input.selectedKavitaSeriesKey?.let { seriesKey ->
        "kavita:series:${seriesKey.keyComponent()}:${libraryBrowseStateKeySuffix(input)}"
    } ?: input.orderedItemScope?.let { scope ->
        "kavita:ordered:${scope.key.keyComponent()}:${libraryBrowseStateKeySuffix(input)}"
    } ?: "kavita:root:${libraryBrowseStateKeySuffix(input)}"

    SourceType.STUMP -> input.selectedStumpSeriesKey?.let { seriesKey ->
        "stump:series:${seriesKey.keyComponent()}:${libraryBrowseStateKeySuffix(input)}"
    } ?: "stump:root:${libraryBrowseStateKeySuffix(input)}"

    SourceType.GRIMMORY -> "grimmory:root:${libraryBrowseStateKeySuffix(input)}"
    SourceType.LOCAL -> "local:root:${libraryBrowseStateKeySuffix(input)}"
    SourceType.KATANA_DESK -> "katana_desk:root:${libraryBrowseStateKeySuffix(input)}"
}

private fun libraryBrowseStateKeySuffix(
    input: LibraryDerivedStateInput,
): String = buildString {
    append("query=")
    append(input.selectedLibrarySearchQuery.keyComponent())
    append("|sort=")
    append(input.selectedLibrarySortMode.name)
    append("|filters=")
    append(input.selectedLibraryFilters.keyFragment())
}

private fun LibraryFilterState.keyFragment(): String = buildString {
    append("formats=")
    append(formats.map(FormatType::name).sorted().joinToString(","))
    append(";libraries=")
    append(libraries.sortedWith(String.CASE_INSENSITIVE_ORDER).joinToString(",") { value -> value.keyComponent() })
    append(";locations=")
    append(fileLocations.map { location -> location.name }.sorted().joinToString(","))
    append(";reading_statuses=")
    append(readingStatuses.map { status -> status.name }.sorted().joinToString(","))
    pages?.let { range ->
        append(";pages=${range.min ?: ""}-${range.max ?: ""}")
        if (range.includeUnknown) append("+unknown")
    }
    append(";authors=")
    append(authors.sortedWith(String.CASE_INSENSITIVE_ORDER).joinToString(",") { value -> value.keyComponent() })
    append(";series=")
    append(series.sortedWith(String.CASE_INSENSITIVE_ORDER).joinToString(",") { value -> value.keyComponent() })
    append(";publishers=")
    append(publishers.sortedWith(String.CASE_INSENSITIVE_ORDER).joinToString(",") { value -> value.keyComponent() })
    append(";genres=")
    append(genres.sortedWith(String.CASE_INSENSITIVE_ORDER).joinToString(",") { value -> value.keyComponent() })
    append(";tags=")
    append(tags.sortedWith(String.CASE_INSENSITIVE_ORDER).joinToString(",") { value -> value.keyComponent() })
    append(";languages=")
    append(languages.sortedWith(String.CASE_INSENSITIVE_ORDER).joinToString(",") { value -> value.keyComponent() })
    append(";places=")
    append(places.sortedWith(String.CASE_INSENSITIVE_ORDER).joinToString(",") { value -> value.keyComponent() })
    append(";times=")
    append(times.sortedWith(String.CASE_INSENSITIVE_ORDER).joinToString(",") { value -> value.keyComponent() })
    append(";moods=")
    append(moods.sortedWith(String.CASE_INSENSITIVE_ORDER).joinToString(",") { value -> value.keyComponent() })
}

private fun String.keyComponent(): String = Base64.getUrlEncoder()
    .withoutPadding()
    .encodeToString(toByteArray(Charsets.UTF_8))

private fun lastReadAtEpochMillisByItemId(
    input: LibraryDerivedStateInput,
    sourceIndex: LibrarySourceIndex,
    progressByItemId: Map<String, ItemProgressSummary>,
): Map<String, Long> {
    if (input.selectedLibrarySortMode != LibrarySortMode.LAST_READ || progressByItemId.isEmpty()) {
        return emptyMap()
    }
    val itemLastReadAt = progressByItemId.mapValues { (_, progress) -> progress.lastReadAtEpochMillis }
    if (input.isSeriesBrowseActive) {
        return itemLastReadAt
    }
    val rootSeriesLastReadAt = when (input.selectedSource) {
        SourceType.KAVITA -> buildRootSeriesLastReadAtEpochMillisByItemId(
            issuesBySeriesKey = sourceIndex.issueGroupsFor(SourceType.KAVITA),
            progressByItemId = progressByItemId,
            seriesContainerId = ::kavitaSeriesContainerId,
        )

        SourceType.STUMP -> buildRootSeriesLastReadAtEpochMillisByItemId(
            issuesBySeriesKey = sourceIndex.issueGroupsFor(SourceType.STUMP),
            progressByItemId = progressByItemId,
            seriesContainerId = ::stumpSeriesContainerId,
        )

        SourceType.GRIMMORY,
        SourceType.LOCAL,
        SourceType.KATANA_DESK -> emptyMap()
    }
    return itemLastReadAt + rootSeriesLastReadAt
}

private fun buildRootSeriesLastReadAtEpochMillisByItemId(
    issuesBySeriesKey: Map<String, List<ReadableItem>>,
    progressByItemId: Map<String, ItemProgressSummary>,
    seriesContainerId: (String) -> String,
): Map<String, Long> = issuesBySeriesKey.mapNotNull { (seriesKey, issues) ->
    val lastReadAtEpochMillis = issues.maxOfOrNull { issue ->
        progressByItemId[issue.id]?.lastReadAtEpochMillis ?: Long.MIN_VALUE
    } ?: Long.MIN_VALUE
    lastReadAtEpochMillis
        .takeIf { it > 0L }
        ?.let { seriesContainerId(seriesKey) to it }
}.toMap()

private data class SourceIndexCacheKey(
    val libraries: IdentityBox<List<*>>,
    val items: IdentityBox<List<*>>,
) {
    constructor(
        libraries: List<*>,
        items: List<*>,
    ) : this(
        libraries = IdentityBox(libraries),
        items = IdentityBox(items),
    )
}

// Keyed by everything the filter facets actually depend on: the item set (source index + series /
// ordered scope), the current filters, local availability, and read status — but NOT
// raw reading progress. Small collections are compared by content so a rebuilt-but-equal map does
// not evict the cache.
private data class LibraryFilterFacetsCacheKey(
    val sourceIndexKey: SourceIndexCacheKey,
    val selectedSource: SourceType,
    val selectedKavitaSeriesKey: String?,
    val selectedStumpSeriesKey: String?,
    val orderedItemScope: LibraryOrderedItemScope?,
    val selectedLibraryFilters: LibraryFilterState,
    val locallyAvailableRemoteItemIds: Set<*>,
    val readingStatusByItemId: Map<*, *>,
    val pageCountByItemId: Map<*, *>,
)

private data class LibraryDerivedStateCacheKey(
    val sourceIndexKey: SourceIndexCacheKey,
    val selectedSource: SourceType,
    val selectedKavitaSeriesKey: String?,
    val selectedStumpSeriesKey: String?,
    val orderedItemScope: LibraryOrderedItemScope?,
    val selectedLibraryFilters: LibraryFilterState,
    val selectedLibrarySearchQuery: String,
    val selectedLibrarySortMode: com.example.unifiedreader.core.model.LibrarySortMode,
    val progressByItemId: IdentityBox<Map<*, *>>,
    val ratingByItemId: Map<*, *>,
    val downloadedRemoteItemIds: IdentityBox<Set<*>>,
    val locallyAvailableRemoteItemIds: IdentityBox<Set<*>>,
    val downloadingRemoteItemIds: IdentityBox<Set<*>>,
    // Redundant with the keyed inputs that determine it in production, but part of the key so a
    // paged/non-paged compute can never collide (it changes `visibleItems`).
    val pagedGridActive: Boolean,
) {
    constructor(
        sourceIndexKey: SourceIndexCacheKey,
        selectedSource: SourceType,
        selectedKavitaSeriesKey: String?,
        selectedStumpSeriesKey: String?,
        orderedItemScope: LibraryOrderedItemScope?,
        selectedLibraryFilters: LibraryFilterState,
        selectedLibrarySearchQuery: String,
        selectedLibrarySortMode: com.example.unifiedreader.core.model.LibrarySortMode,
        progressByItemId: Map<*, *>,
        ratingByItemId: Map<*, *>,
        downloadedRemoteItemIds: Set<*>,
        locallyAvailableRemoteItemIds: Set<*>,
        downloadingRemoteItemIds: Set<*>,
        pagedGridActive: Boolean,
    ) : this(
        sourceIndexKey = sourceIndexKey,
        selectedSource = selectedSource,
        selectedKavitaSeriesKey = selectedKavitaSeriesKey,
        selectedStumpSeriesKey = selectedStumpSeriesKey,
        orderedItemScope = orderedItemScope,
        selectedLibraryFilters = selectedLibraryFilters,
        selectedLibrarySearchQuery = selectedLibrarySearchQuery,
        selectedLibrarySortMode = selectedLibrarySortMode,
        progressByItemId = IdentityBox(progressByItemId),
        ratingByItemId = ratingByItemId,
        downloadedRemoteItemIds = IdentityBox(downloadedRemoteItemIds),
        locallyAvailableRemoteItemIds = IdentityBox(locallyAvailableRemoteItemIds),
        downloadingRemoteItemIds = IdentityBox(downloadingRemoteItemIds),
        pagedGridActive = pagedGridActive,
    )
}

private class IdentityBox<T : Any?>(
    private val value: T,
) {
    override fun equals(
        other: Any?,
    ): Boolean = other is IdentityBox<*> && value === other.value

    override fun hashCode(): Int = System.identityHashCode(value)
}

/**
 * [previous] when it holds the same as this, else this. The screen checks whether each of these changed
 * on every update, on the main thread, and two equal copies of a 25,000-book set or map are told apart
 * only by comparing every entry: each key typed into a search rebuilt the download sets and page counts
 * (the words don't change them) and those checks walked them all, several times a key. The same object
 * is told apart at once; the one full comparison is made here, off the main thread.
 */
private fun <T : Any> T.sameAs(previous: T?): T = if (previous != null && previous == this) previous else this

private const val DERIVED_STATE_CACHE_LIMIT = 24
private const val FACETS_CACHE_LIMIT = 24
