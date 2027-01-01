package `in`.suneha.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import `in`.suneha.app.BuildConfig
import `in`.suneha.app.data.CacheStats
import `in`.suneha.app.data.NoticeRepository
import `in`.suneha.app.data.model.AppUpdateInfo
import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.data.model.OfficialSource
import `in`.suneha.app.data.model.isRemoteAlphaUpdateNewer
import `in`.suneha.app.data.store.ReminderTarget
import `in`.suneha.app.data.store.SettingsStore
import `in`.suneha.app.data.store.ThemeMode
import `in`.suneha.app.data.store.UserPreferences
import `in`.suneha.app.notifications.DeadlineReminderWorker
import `in`.suneha.app.notifications.FcmTopicManager
import `in`.suneha.app.notifications.NotificationHelper
import `in`.suneha.app.ui.theme.isFutureOrToday
import `in`.suneha.app.update.AlphaApkUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.Locale

data class AlphaUpdateUiState(
    val isChecking: Boolean = false,
    val availableUpdate: AppUpdateInfo? = null,
    val isUpToDate: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Float? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val readyApkPath: String? = null,
    val errorMessage: String? = null,
)

data class SunehaUiState(
    val notices: List<NoticeItem> = emptyList(),
    val savedNotices: List<NoticeItem> = emptyList(),
    val searchResults: List<NoticeItem> = emptyList(),
    val activeServerQuery: String = "",
    val sources: List<OfficialSource> = emptyList(),
    val selectedFilter: String = "all",
    val selectedPortal: String? = null,
    val searchQuery: String = "",
    val isSearchOpen: Boolean = false,
    val isArchiveOpen: Boolean = false,
    val toastMessage: String? = null,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val totalNotices: Int = 0,
    val loadMoreError: String? = null,
    val isSearching: Boolean = false,
    val isLoadingMoreSearch: Boolean = false,
    val searchHasMore: Boolean = false,
    val searchTotal: Int = 0,
    val searchError: String? = null,
    val errorMessage: String? = null,
    val cachedPdfIds: Set<String> = emptySet(),
    val cacheStats: CacheStats = CacheStats(0, 0L),
    val activePdfLoadingId: String? = null,
    val loadedDetailNotice: NoticeItem? = null,
    val detailLoadingId: String? = null,
    val detailError: String? = null,
    val tagFilterEventId: Int = 0,
    val alphaUpdate: AlphaUpdateUiState = AlphaUpdateUiState(),
)

class SunehaViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle,
) : AndroidViewModel(application) {
    private val repository = NoticeRepository(application)
    private val settingsStore = SettingsStore(application)
    private val savedMutex = Mutex()

    private var feedOffset: Int = 0
    private var globalHasMore: Boolean = false
    private var globalTotalNotices: Int = 0
    private val portalOffsets = mutableMapOf<String, Int>()
    private val portalHasMore = mutableMapOf<String, Boolean>()
    private val portalTotals = mutableMapOf<String, Int>()
    private var feedGeneration: Int = 0
    private var loadMoreJob: Job? = null
    private var portalFetchJob: Job? = null

    private var searchOffset: Int = 0
    private var searchGeneration: Int = 0
    private var searchJob: Job? = null
    private var loadMoreSearchJob: Job? = null
    private var detailFetchJob: Job? = null
    private var toastJob: Job? = null
    private var updateCheckJob: Job? = null
    private var updateDownloadJob: Job? = null

    private val _preferencesLoaded = MutableStateFlow(false)
    val preferencesLoaded: StateFlow<Boolean> = _preferencesLoaded.asStateFlow()

    val preferences: StateFlow<UserPreferences> = settingsStore.preferences
        .onEach { _preferencesLoaded.value = true }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = UserPreferences(),
        )

    private val initialFilter: String = savedStateHandle[KEY_SELECTED_FILTER] ?: "all"
    private val initialPortal: String? = normalizePortalKey(savedStateHandle[KEY_SELECTED_PORTAL])
    private val initialQuery: String = savedStateHandle[KEY_SEARCH_QUERY] ?: ""
    private val initialSearchOpen: Boolean =
        savedStateHandle[KEY_IS_SEARCH_OPEN] ?: initialQuery.isNotBlank()
    private val initialArchiveOpen: Boolean = savedStateHandle[KEY_IS_ARCHIVE_OPEN] ?: false

    private val _uiState = MutableStateFlow(
        SunehaUiState(
            selectedFilter = initialFilter,
            selectedPortal = initialPortal,
            searchQuery = initialQuery,
            isSearchOpen = initialSearchOpen,
            isArchiveOpen = initialArchiveOpen,
        ),
    )
    val uiState: StateFlow<SunehaUiState> = _uiState.asStateFlow()

    init {
        loadInitial()
        observeLiveInboxArrivals()
        initAlphaUpdater()
    }

    private fun initAlphaUpdater() {
        if (!BuildConfig.ALPHA_UPDATER_ENABLED) return
        viewModelScope.launch {
            AlphaApkUpdater.pruneStaleApks(
                context = getApplication(),
                installedVersionCode = BuildConfig.VERSION_CODE,
                installedCommitSha = BuildConfig.GIT_COMMIT_SHA,
            )
            checkForAlphaUpdate(manual = false)
        }
    }

    private fun resolveSubscriptionFilter(
        prefs: UserPreferences,
        sources: List<OfficialSource>,
        selectedPortal: String?,
    ): SubscriptionSiteFilter {
        val known = prefs.knownAlertSites +
            sources.map { it.siteKey } +
            UserPreferences.DEFAULT_KNOWN_SITES
        return computeSubscribedSiteFilter(
            knownSites = known,
            mutedSites = prefs.mutedAlertSites,
            selectedPortal = selectedPortal,
        )
    }

    private fun observeLiveInboxArrivals() {
        viewModelScope.launch {
            settingsStore.preferences
                .map { it.pendingInboxIds - it.readNoticeIds }
                .distinctUntilChanged()
                .collect { activePending ->
                    if (activePending.isEmpty()) return@collect
                    val state = _uiState.value
                    if (state.isLoading || state.isRefreshing) return@collect
                    val loadedIds = state.notices.asSequence().map { it.id }.toSet()
                    if ((activePending - loadedIds).isNotEmpty()) {
                        refresh(showRefreshIndicator = false)
                    }
                }
        }
    }

    private fun loadInitial() {
        viewModelScope.launch {
            val initialPrefs = settingsStore.preferences.first()
            initialPrefs.reminderTargets.values
                .filter { initialPrefs.isSiteSubscribed(it.siteKey) }
                .forEach { target ->
                    DeadlineReminderWorker.scheduleForNotice(getApplication(), target, replace = false)
                }

            val cached = repository.loadCachedNotices()
            val savedFromDisk = repository.loadSavedNotices()
            val cachedSources = repository.loadCachedSources()
            settingsStore.recordKnownSites(
                cachedSources.map { it.siteKey } + cached.map { it.siteKey },
            )
            if (cached.isNotEmpty() && initialPrefs.inboxBaselineEpochMillis <= 0L) {
                settingsStore.ensureInboxBaselineInitialized(cached, fromServer = false)
            }

            val subFilter = resolveSubscriptionFilter(
                prefs = initialPrefs,
                sources = cachedSources,
                selectedPortal = _uiState.value.selectedPortal,
            )
            if (subFilter.activePortal != _uiState.value.selectedPortal) {
                savedStateHandle[KEY_SELECTED_PORTAL] = subFilter.activePortal
            }
            val visibleCached = if (subFilter.noneSubscribed) {
                emptyList()
            } else {
                filterBySubscribedWebsites(cached, initialPrefs.mutedAlertSites)
            }

            val bookmarkedIds = initialPrefs.bookmarkedIds
            val mergedSaved = mergeAndBackfillSaved(
                existingSaved = savedFromDisk,
                candidates = cached,
                bookmarkedIds = bookmarkedIds,
            )
            if (mergedSaved != savedFromDisk) {
                repository.saveSavedNotices(mergedSaved)
            }

            val stats = repository.getCacheStats()
            val cachedIds = repository.getCachedPdfIds((cached + mergedSaved).distinctBy { it.id })

            _uiState.update {
                it.copy(
                    notices = visibleCached,
                    savedNotices = mergedSaved,
                    sources = cachedSources,
                    selectedPortal = subFilter.activePortal,
                    cachedPdfIds = cachedIds,
                    cacheStats = stats,
                    isLoading = !subFilter.noneSubscribed && visibleCached.isEmpty(),
                )
            }

            // Re-run restored search query after process death.
            if (initialQuery.isNotBlank() && initialFilter != "saved" && !subFilter.noneSubscribed) {
                scheduleServerSearch(initialQuery, immediate = true)
            }

            refresh(showRefreshIndicator = false)
        }
    }

    fun refresh(showRefreshIndicator: Boolean = true) {
        loadMoreJob?.cancel()
        loadMoreJob = null
        portalFetchJob?.cancel()
        portalFetchJob = null
        feedGeneration++
        val generation = feedGeneration

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRefreshing = showRefreshIndicator,
                    isLoadingMore = false,
                    loadMoreError = null,
                    errorMessage = null,
                )
            }
            try {
                val prefsBefore = settingsStore.preferences.first()
                val initialBaseFilter = resolveSubscriptionFilter(
                    prefs = prefsBefore,
                    sources = _uiState.value.sources,
                    selectedPortal = null,
                )

                if (initialBaseFilter.noneSubscribed) {
                    val freshSources = runCatching { repository.refreshSources() }.getOrNull()
                    if (generation != feedGeneration) return@launch
                    val sources = freshSources ?: _uiState.value.sources
                    val addedNewSites = settingsStore.recordKnownSites(sources.map { it.siteKey })
                    if (addedNewSites) {
                        syncFcmSubscriptions()
                    }
                    val latestPrefs = settingsStore.preferences.first()
                    val recheckedFilter = resolveSubscriptionFilter(
                        prefs = latestPrefs,
                        sources = sources,
                        selectedPortal = null,
                    )
                    if (recheckedFilter.noneSubscribed) {
                        feedOffset = 0
                        globalHasMore = false
                        globalTotalNotices = 0
                        portalOffsets.clear()
                        portalHasMore.clear()
                        portalTotals.clear()
                        savedStateHandle[KEY_SELECTED_PORTAL] = null
                        repository.clearFeedCache()
                        val stats = repository.getCacheStats()
                        _uiState.update {
                            it.copy(
                                notices = emptyList(),
                                searchResults = emptyList(),
                                sources = sources,
                                selectedPortal = null,
                                hasMore = false,
                                totalNotices = 0,
                                searchHasMore = false,
                                searchTotal = 0,
                                cacheStats = stats,
                                isLoading = false,
                                isRefreshing = false,
                                loadMoreError = null,
                                errorMessage = null,
                            )
                        }
                        return@launch
                    }
                }

                val currentPrefs = settingsStore.preferences.first()
                val baseFilter = resolveSubscriptionFilter(
                    prefs = currentPrefs,
                    sources = _uiState.value.sources,
                    selectedPortal = null,
                )

                val (fetchedSources, initialPage) = coroutineScope {
                    val sourcesJob = async { runCatching { repository.refreshSources() }.getOrNull() }
                    val pageJob = async {
                        repository.refreshNoticesPage(
                            limit = NoticeRepository.PAGE_SIZE,
                            site = baseFilter.apiSiteParam,
                        )
                    }
                    sourcesJob.await() to pageJob.await()
                }
                if (generation != feedGeneration) return@launch

                val sources = fetchedSources ?: _uiState.value.sources
                val addedNewSites = settingsStore.recordKnownSites(
                    sources.map { it.siteKey } + initialPage.items.map { it.siteKey },
                )
                if (addedNewSites) {
                    syncFcmSubscriptions()
                }

                val latestPrefs = settingsStore.preferences.first()
                val updatedBaseFilter = resolveSubscriptionFilter(
                    prefs = latestPrefs,
                    sources = sources,
                    selectedPortal = null,
                )
                val page = if (addedNewSites &&
                    !updatedBaseFilter.noneSubscribed &&
                    updatedBaseFilter.apiSiteParam != baseFilter.apiSiteParam
                ) {
                    repository.refreshNoticesPage(
                        limit = NoticeRepository.PAGE_SIZE,
                        site = updatedBaseFilter.apiSiteParam,
                    )
                } else {
                    initialPage
                }
                if (generation != feedGeneration) return@launch

                val globalItems = filterBySubscribedWebsites(
                    notices = page.items.distinctBy { it.id },
                    mutedSites = latestPrefs.mutedAlertSites,
                )
                feedOffset = page.pagination.offset + page.items.distinctBy { it.id }.size
                globalHasMore = page.pagination.hasMore && globalItems.isNotEmpty()
                globalTotalNotices = page.pagination.total
                portalOffsets.clear()
                portalHasMore.clear()
                portalTotals.clear()

                val rawSelectedPortal = _uiState.value.selectedPortal
                val activePortal = rawSelectedPortal?.takeIf { latestPrefs.isSiteSubscribed(it) }
                if (activePortal != rawSelectedPortal) {
                    savedStateHandle[KEY_SELECTED_PORTAL] = activePortal
                }

                var items = globalItems
                var effectiveHasMore = globalHasMore
                var effectiveTotal = globalTotalNotices

                if (activePortal != null) {
                    if (activePortal == updatedBaseFilter.apiSiteParam) {
                        portalOffsets[activePortal] = feedOffset
                        portalHasMore[activePortal] = globalHasMore
                        portalTotals[activePortal] = globalTotalNotices
                    } else {
                        val portalPage = runCatching {
                            repository.fetchNoticesPage(
                                limit = NoticeRepository.PAGE_SIZE,
                                offset = 0,
                                site = activePortal,
                            )
                        }.getOrNull()
                        if (generation != feedGeneration) return@launch
                        if (portalPage != null) {
                            val portalItems = filterBySubscribedWebsites(
                                notices = portalPage.items.distinctBy { it.id },
                                mutedSites = latestPrefs.mutedAlertSites,
                            )
                            portalOffsets[activePortal] =
                                portalPage.pagination.offset + portalPage.items.distinctBy { it.id }.size
                            val pHasMore = portalPage.pagination.hasMore && portalItems.isNotEmpty()
                            portalHasMore[activePortal] = pHasMore
                            portalTotals[activePortal] = portalPage.pagination.total
                            items = sortNoticesChronologically((globalItems + portalItems).distinctBy { it.id })
                            effectiveHasMore = pHasMore
                            effectiveTotal = portalPage.pagination.total
                        }
                    }
                }

                settingsStore.ensureInboxBaselineInitialized(items, fromServer = true)
                settingsStore.markSeenNoticeIds(items.map { it.id }.toSet())

                val changedReminders = settingsStore.syncReminderTargets(items)
                changedReminders
                    .filter { latestPrefs.isSiteSubscribed(it.siteKey) }
                    .forEach { target ->
                        DeadlineReminderWorker.scheduleForNotice(getApplication(), target)
                    }

                val bookmarkedIds = latestPrefs.bookmarkedIds
                val updatedSaved = syncSavedSnapshots(items, bookmarkedIds)
                val cachedIds = repository.getCachedPdfIds(
                    (items + updatedSaved + _uiState.value.searchResults).distinctBy { it.id },
                )
                val stats = repository.getCacheStats()

                _uiState.update {
                    it.copy(
                        notices = items,
                        savedNotices = updatedSaved,
                        sources = sources,
                        selectedPortal = activePortal,
                        hasMore = effectiveHasMore,
                        totalNotices = effectiveTotal,
                        cachedPdfIds = cachedIds,
                        cacheStats = stats,
                        isLoading = false,
                        isRefreshing = false,
                        loadMoreError = null,
                        errorMessage = null,
                    )
                }

                // Backfill snapshots for older bookmarks created before snapshot persistence.
                hydrateMissingBookmarkSnapshots(bookmarkedIds, updatedSaved)

                val currentQuery = _uiState.value.searchQuery.trim()
                if (currentQuery.isNotEmpty() && _uiState.value.selectedFilter != "saved") {
                    scheduleServerSearch(currentQuery, immediate = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (err: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = err.message ?: "Unable to reach JKettilah server",
                    )
                }
            }
        }
    }

    fun loadMoreNotices() {
        val state = _uiState.value
        val isSearchMode = state.selectedFilter != "saved" && state.searchQuery.trim().isNotEmpty()
        if (isSearchMode) {
            loadMoreSearchResults()
            return
        }
        if (state.selectedFilter == "saved" || state.isLoading || state.isRefreshing ||
            state.isLoadingMore || !state.hasMore
        ) {
            return
        }

        val currentPrefs = preferences.value
        val subFilter = resolveSubscriptionFilter(
            prefs = currentPrefs,
            sources = state.sources,
            selectedPortal = state.selectedPortal,
        )
        if (subFilter.noneSubscribed) return

        val generation = feedGeneration
        val activePortal = subFilter.activePortal
        val offsetToFetch = if (activePortal == null) {
            feedOffset
        } else {
            portalOffsets[activePortal]
                ?: state.notices.count { it.siteKey.equals(activePortal, ignoreCase = true) }
        }
        _uiState.update { it.copy(isLoadingMore = true, loadMoreError = null) }

        loadMoreJob = viewModelScope.launch {
            try {
                val page = repository.fetchNoticesPage(
                    limit = NoticeRepository.PAGE_SIZE,
                    offset = offsetToFetch,
                    site = subFilter.apiSiteParam,
                )
                if (generation != feedGeneration || _uiState.value.selectedPortal != activePortal) {
                    _uiState.update { it.copy(isLoadingMore = false) }
                    return@launch
                }

                val latestPrefs = settingsStore.preferences.first()
                val rawFetched = page.items.distinctBy { it.id }
                val fetched = filterBySubscribedWebsites(rawFetched, latestPrefs.mutedAlertSites)
                val nextOffset = page.pagination.offset + rawFetched.size
                val nextHasMore = page.pagination.hasMore && rawFetched.isNotEmpty()
                if (activePortal == null) {
                    feedOffset = nextOffset
                    globalHasMore = nextHasMore
                    globalTotalNotices = page.pagination.total
                } else {
                    portalOffsets[activePortal] = nextOffset
                    portalHasMore[activePortal] = nextHasMore
                    portalTotals[activePortal] = page.pagination.total
                }
                val merged = sortNoticesChronologically(
                    filterBySubscribedWebsites(
                        (_uiState.value.notices + fetched).distinctBy { it.id },
                        latestPrefs.mutedAlertSites,
                    ),
                )
                val bookmarkedIds = latestPrefs.bookmarkedIds
                val updatedSaved = syncSavedSnapshots(fetched, bookmarkedIds)
                val newCachedPdfIds = repository.getCachedPdfIds(fetched)

                _uiState.update {
                    it.copy(
                        notices = merged,
                        savedNotices = updatedSaved,
                        hasMore = nextHasMore,
                        totalNotices = page.pagination.total,
                        cachedPdfIds = it.cachedPdfIds + newCachedPdfIds,
                        isLoadingMore = false,
                        loadMoreError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (err: Exception) {
                if (generation == feedGeneration) {
                    _uiState.update {
                        it.copy(
                            isLoadingMore = false,
                            loadMoreError = err.message ?: "Couldn't load more notices",
                        )
                    }
                }
            }
        }
    }

    private fun loadMoreSearchResults() {
        val state = _uiState.value
        val query = state.activeServerQuery.trim()
        if (query.isEmpty() || !query.equals(state.searchQuery.trim(), ignoreCase = true) ||
            state.isSearching || state.isLoadingMoreSearch || !state.searchHasMore
        ) {
            return
        }

        val currentPrefs = preferences.value
        val subFilter = resolveSubscriptionFilter(
            prefs = currentPrefs,
            sources = state.sources,
            selectedPortal = state.selectedPortal,
        )
        if (subFilter.noneSubscribed) return

        val generation = searchGeneration
        val offsetToFetch = searchOffset
        _uiState.update { it.copy(isLoadingMoreSearch = true) }

        loadMoreSearchJob = viewModelScope.launch {
            try {
                val page = repository.fetchNoticesPage(
                    limit = NoticeRepository.PAGE_SIZE,
                    offset = offsetToFetch,
                    site = subFilter.apiSiteParam,
                    query = query,
                )
                if (generation != searchGeneration) return@launch

                val latestPrefs = settingsStore.preferences.first()
                val rawFetched = page.items.distinctBy { it.id }
                val fetched = filterBySubscribedWebsites(rawFetched, latestPrefs.mutedAlertSites)
                searchOffset = page.pagination.offset + rawFetched.size
                val merged = filterBySubscribedWebsites(
                    (_uiState.value.searchResults + fetched).distinctBy { it.id },
                    latestPrefs.mutedAlertSites,
                )
                val bookmarkedIds = latestPrefs.bookmarkedIds
                val updatedSaved = syncSavedSnapshots(fetched, bookmarkedIds)
                val newCachedPdfIds = repository.getCachedPdfIds(fetched)

                _uiState.update {
                    it.copy(
                        searchResults = merged,
                        savedNotices = updatedSaved,
                        searchHasMore = page.pagination.hasMore && rawFetched.isNotEmpty(),
                        searchTotal = page.pagination.total,
                        cachedPdfIds = it.cachedPdfIds + newCachedPdfIds,
                        isLoadingMoreSearch = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (generation == searchGeneration) {
                    _uiState.update { it.copy(isLoadingMoreSearch = false) }
                }
            }
        }
    }

    private fun scheduleServerSearch(rawQuery: String, immediate: Boolean = false) {
        searchJob?.cancel()
        loadMoreSearchJob?.cancel()
        loadMoreSearchJob = null
        searchGeneration++

        val trimmed = rawQuery.trim()
        val currentPrefs = preferences.value
        val subFilter = resolveSubscriptionFilter(
            prefs = currentPrefs,
            sources = _uiState.value.sources,
            selectedPortal = _uiState.value.selectedPortal,
        )

        if (trimmed.isEmpty() || _uiState.value.selectedFilter == "saved" || subFilter.noneSubscribed) {
            searchOffset = 0
            _uiState.update {
                it.copy(
                    searchResults = emptyList(),
                    activeServerQuery = "",
                    isSearching = false,
                    isLoadingMoreSearch = false,
                    searchHasMore = false,
                    searchTotal = 0,
                    searchError = null,
                )
            }
            return
        }

        val generation = searchGeneration
        searchJob = viewModelScope.launch {
            if (!immediate) {
                delay(SEARCH_DEBOUNCE_MS)
            }
            if (generation != searchGeneration) return@launch

            val latestPrefsBeforeFetch = settingsStore.preferences.first()
            val fetchFilter = resolveSubscriptionFilter(
                prefs = latestPrefsBeforeFetch,
                sources = _uiState.value.sources,
                selectedPortal = _uiState.value.selectedPortal,
            )
            if (fetchFilter.noneSubscribed) return@launch

            _uiState.update {
                it.copy(
                    isSearching = true,
                    isLoadingMoreSearch = false,
                    searchError = null,
                )
            }

            try {
                val page = repository.fetchNoticesPage(
                    limit = NoticeRepository.PAGE_SIZE,
                    offset = 0,
                    site = fetchFilter.apiSiteParam,
                    query = trimmed,
                )
                if (generation != searchGeneration) return@launch

                val latestPrefs = settingsStore.preferences.first()
                val rawItems = page.items.distinctBy { it.id }
                val items = filterBySubscribedWebsites(rawItems, latestPrefs.mutedAlertSites)
                searchOffset = page.pagination.offset + rawItems.size
                val bookmarkedIds = latestPrefs.bookmarkedIds
                val updatedSaved = syncSavedSnapshots(items, bookmarkedIds)
                val newCachedPdfIds = repository.getCachedPdfIds(items)

                _uiState.update {
                    it.copy(
                        searchResults = items,
                        savedNotices = updatedSaved,
                        activeServerQuery = trimmed,
                        searchHasMore = page.pagination.hasMore && rawItems.isNotEmpty(),
                        searchTotal = page.pagination.total,
                        cachedPdfIds = it.cachedPdfIds + newCachedPdfIds,
                        isSearching = false,
                        isLoadingMoreSearch = false,
                        searchError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (err: Exception) {
                if (generation == searchGeneration) {
                    _uiState.update {
                        it.copy(
                            searchResults = emptyList(),
                            activeServerQuery = "",
                            searchHasMore = false,
                            searchTotal = 0,
                            isSearching = false,
                            isLoadingMoreSearch = false,
                            searchError = err.message ?: "Offline search",
                        )
                    }
                }
            }
        }
    }

    fun selectPortal(siteKey: String?) {
        val currentPrefs = preferences.value
        val normalized = normalizePortalKey(siteKey)?.takeIf { currentPrefs.isSiteSubscribed(it) }
        if (_uiState.value.selectedPortal == normalized) return
        loadMoreJob?.cancel()
        loadMoreJob = null
        portalFetchJob?.cancel()
        portalFetchJob = null

        savedStateHandle[KEY_SELECTED_PORTAL] = normalized
        _uiState.update { state ->
            val nextHasMore = if (normalized == null) {
                globalHasMore
            } else {
                portalHasMore[normalized] ?: true
            }
            val nextTotal = if (normalized == null) {
                globalTotalNotices
            } else {
                portalTotals[normalized]
                    ?: state.notices.count { it.siteKey.equals(normalized, ignoreCase = true) }
            }
            state.copy(
                selectedPortal = normalized,
                isLoadingMore = false,
                loadMoreError = null,
                hasMore = nextHasMore,
                totalNotices = nextTotal,
            )
        }

        if (normalized != null && normalized !in portalOffsets) {
            val generation = feedGeneration
            portalFetchJob = viewModelScope.launch {
                val page = runCatching {
                    repository.fetchNoticesPage(
                        limit = NoticeRepository.PAGE_SIZE,
                        offset = 0,
                        site = normalized,
                    )
                }.getOrNull() ?: return@launch
                if (generation != feedGeneration) return@launch

                val latestPrefs = settingsStore.preferences.first()
                if (!latestPrefs.isSiteSubscribed(normalized)) return@launch

                val rawFetched = page.items.distinctBy { it.id }
                val fetched = filterBySubscribedWebsites(rawFetched, latestPrefs.mutedAlertSites)
                portalOffsets[normalized] = page.pagination.offset + rawFetched.size
                val pHasMore = page.pagination.hasMore && fetched.isNotEmpty()
                portalHasMore[normalized] = pHasMore
                portalTotals[normalized] = page.pagination.total

                val merged = sortNoticesChronologically(
                    filterBySubscribedWebsites(
                        (_uiState.value.notices + fetched).distinctBy { it.id },
                        latestPrefs.mutedAlertSites,
                    ),
                )
                val bookmarkedIds = latestPrefs.bookmarkedIds
                val updatedSaved = syncSavedSnapshots(fetched, bookmarkedIds)
                val newCachedPdfIds = repository.getCachedPdfIds(fetched)

                _uiState.update { current ->
                    current.copy(
                        notices = merged,
                        savedNotices = updatedSaved,
                        cachedPdfIds = current.cachedPdfIds + newCachedPdfIds,
                        hasMore = if (current.selectedPortal == normalized) pHasMore else current.hasMore,
                        totalNotices = if (current.selectedPortal == normalized) {
                            page.pagination.total
                        } else {
                            current.totalNotices
                        },
                    )
                }
            }
        }

        if (_uiState.value.searchQuery.trim().isNotEmpty()) {
            scheduleServerSearch(_uiState.value.searchQuery, immediate = true)
        }
    }

    fun openArchive(initialFilter: String? = null) {
        val prevFilter = _uiState.value.selectedFilter
        savedStateHandle[KEY_IS_ARCHIVE_OPEN] = true
        if (initialFilter != null) {
            savedStateHandle[KEY_SELECTED_FILTER] = initialFilter
        }
        _uiState.update {
            it.copy(
                isArchiveOpen = true,
                selectedFilter = initialFilter ?: it.selectedFilter,
            )
        }
        if (initialFilter != null) {
            val query = _uiState.value.searchQuery.trim()
            if (initialFilter == "saved") {
                searchJob?.cancel()
                loadMoreSearchJob?.cancel()
                _uiState.update {
                    it.copy(isSearching = false, isLoadingMoreSearch = false, searchError = null)
                }
            } else if (prevFilter == "saved" && query.isNotEmpty()) {
                scheduleServerSearch(query, immediate = true)
            }
        }
    }

    fun closeArchive() {
        savedStateHandle[KEY_IS_ARCHIVE_OPEN] = false
        val resetFilter = if (_uiState.value.selectedFilter == "open") "all" else _uiState.value.selectedFilter
        savedStateHandle[KEY_SELECTED_FILTER] = resetFilter
        _uiState.update {
            it.copy(
                isArchiveOpen = false,
                selectedFilter = resetFilter,
            )
        }
    }

    fun markNoticeRead(noticeId: String) {
        NotificationHelper.cancelNoticeNotification(getApplication(), noticeId)
        viewModelScope.launch {
            settingsStore.markNoticeRead(noticeId)
        }
    }

    fun markAllNoticesRead() {
        val state = _uiState.value
        val currentPrefs = preferences.value
        val ids = (
            state.notices.map { it.id } +
                state.savedNotices.map { it.id } +
                currentPrefs.pendingInboxIds
            ).toSet()
        val latestDiscovered = maxDiscoveredAtEpochMillis(state.notices)
        NotificationHelper.cancelAllNoticeNotifications(getApplication())
        viewModelScope.launch {
            settingsStore.markAllNoticesRead(
                ids = ids,
                latestDiscoveredEpochMillis = latestDiscovered,
            )
        }
        showFloatingToast("Notifications cleared")
    }

    fun showFloatingToast(message: String) {
        toastJob?.cancel()
        _uiState.update { it.copy(toastMessage = message) }
        toastJob = viewModelScope.launch {
            delay(1900L)
            _uiState.update { it.copy(toastMessage = null) }
        }
    }

    fun selectFilter(filterId: String) {
        savedStateHandle[KEY_SELECTED_FILTER] = filterId
        val prevFilter = _uiState.value.selectedFilter
        _uiState.update { it.copy(selectedFilter = filterId) }

        val query = _uiState.value.searchQuery.trim()
        if (filterId == "saved") {
            searchJob?.cancel()
            loadMoreSearchJob?.cancel()
            _uiState.update {
                it.copy(isSearching = false, isLoadingMoreSearch = false, searchError = null)
            }
        } else if (prevFilter == "saved" && query.isNotEmpty()) {
            scheduleServerSearch(query, immediate = true)
        }
    }

    fun toggleSearch() {
        val nextOpen = !_uiState.value.isSearchOpen
        val nextQuery = if (nextOpen) _uiState.value.searchQuery else ""
        savedStateHandle[KEY_IS_SEARCH_OPEN] = nextOpen
        savedStateHandle[KEY_SEARCH_QUERY] = nextQuery
        _uiState.update { it.copy(isSearchOpen = nextOpen, searchQuery = nextQuery) }
        if (!nextOpen) {
            scheduleServerSearch("", immediate = true)
        }
    }

    fun updateSearchQuery(query: String) {
        savedStateHandle[KEY_SEARCH_QUERY] = query
        _uiState.update { it.copy(searchQuery = query) }
        scheduleServerSearch(query, immediate = false)
    }

    fun applyTagFilter(tag: String) {
        val cleanTag = tag.trim()
        if (cleanTag.isEmpty()) return
        savedStateHandle[KEY_SELECTED_FILTER] = "all"
        savedStateHandle[KEY_IS_SEARCH_OPEN] = true
        savedStateHandle[KEY_SEARCH_QUERY] = cleanTag
        _uiState.update {
            it.copy(
                selectedFilter = "all",
                isSearchOpen = true,
                searchQuery = cleanTag,
                tagFilterEventId = it.tagFilterEventId + 1,
            )
        }
        scheduleServerSearch(cleanTag, immediate = true)
    }

    fun toggleBookmark(noticeId: String) {
        val candidate = findNotice(noticeId)
        viewModelScope.launch {
            savedMutex.withLock {
                val currentPrefs = settingsStore.preferences.first()
                val isCurrentlyBookmarked = noticeId in currentPrefs.bookmarkedIds
                settingsStore.toggleBookmark(noticeId)

                val notice = candidate ?: findNotice(noticeId)
                val currentSaved = _uiState.value.savedNotices
                val updated = if (isCurrentlyBookmarked) {
                    currentSaved.filterNot { it.id == noticeId }
                } else {
                    if (notice != null) {
                        sortNoticesChronologically((listOf(notice) + currentSaved).distinctBy { it.id })
                    } else {
                        currentSaved
                    }
                }
                repository.saveSavedNotices(updated)
                _uiState.update { it.copy(savedNotices = updated) }

                if (!isCurrentlyBookmarked &&
                    notice != null &&
                    noticeId !in currentPrefs.remindedIds &&
                    (isFutureOrToday(notice.applyEndDate) || isFutureOrToday(notice.eventDate))
                ) {
                    val target = ReminderTarget.fromNotice(notice)
                    settingsStore.upsertReminderTarget(target)
                    DeadlineReminderWorker.scheduleForNotice(getApplication(), target)
                }
            }
        }
    }

    fun toggleDeadlineReminder(notice: NoticeItem) {
        val currentlyReminded = notice.id in preferences.value.remindedIds
        viewModelScope.launch {
            if (currentlyReminded) {
                settingsStore.removeReminderTarget(notice.id)
                DeadlineReminderWorker.cancelForNotice(getApplication(), notice.id)
            } else {
                val target = ReminderTarget.fromNotice(notice)
                settingsStore.upsertReminderTarget(target)
                DeadlineReminderWorker.scheduleForNotice(getApplication(), target)
            }
        }
    }

    fun setUserName(name: String) {
        viewModelScope.launch { settingsStore.setUserName(name) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsStore.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setDynamicColor(enabled) }
    }

    fun setAmoledBlack(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setAmoledBlack(enabled) }
    }

    private suspend fun syncFcmSubscriptions() {
        val updated = settingsStore.preferences.first()
        FcmTopicManager.syncSubscriptions(
            context = getApplication(),
            notificationsEnabled = updated.notificationsEnabled,
            enabledCategories = FcmTopicManager.ALL_CATEGORIES.toSet(),
            knownSites = updated.knownAlertSites,
            mutedSites = updated.mutedAlertSites,
        )
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setNotificationsEnabled(enabled)
            syncFcmSubscriptions()
        }
    }

    fun completeOnboarding(
        notificationsEnabled: Boolean,
        userName: String = "",
        mutedSites: Set<String>? = null,
    ) {
        viewModelScope.launch {
            val prevMuted = settingsStore.preferences.first().mutedAlertSites
            settingsStore.completeOnboarding(
                notificationsEnabled = notificationsEnabled,
                userName = userName,
                mutedSites = mutedSites,
            )
            val updatedPrefs = settingsStore.preferences.first()
            val newlyMuted = updatedPrefs.mutedAlertSites - prevMuted
            newlyMuted.forEach { site ->
                NotificationHelper.cancelPortalNotifications(getApplication(), site)
            }
            if (updatedPrefs.mutedAlertSites != prevMuted) {
                _uiState.update { state ->
                    val filteredNotices = filterBySubscribedWebsites(
                        state.notices,
                        updatedPrefs.mutedAlertSites,
                    )
                    val filteredSearch = filterBySubscribedWebsites(
                        state.searchResults,
                        updatedPrefs.mutedAlertSites,
                    )
                    val nextPortal = state.selectedPortal?.takeIf { updatedPrefs.isSiteSubscribed(it) }
                    if (nextPortal != state.selectedPortal) {
                        savedStateHandle[KEY_SELECTED_PORTAL] = nextPortal
                    }
                    state.copy(
                        notices = filteredNotices,
                        searchResults = filteredSearch,
                        selectedPortal = nextPortal,
                        totalNotices = filteredNotices.size,
                    )
                }
            }
            syncFcmSubscriptions()
            refresh(showRefreshIndicator = false)
        }
    }

    fun toggleAlertSite(siteKey: String) {
        val cleanKey = normalizeSiteKey(siteKey)
        if (cleanKey.isEmpty()) return
        viewModelScope.launch {
            settingsStore.toggleAlertSite(cleanKey)
            val updatedPrefs = settingsStore.preferences.first()
            if (!updatedPrefs.isSiteSubscribed(cleanKey)) {
                NotificationHelper.cancelPortalNotifications(getApplication(), cleanKey)
                _uiState.update { state ->
                    val filteredNotices = filterBySubscribedWebsites(
                        state.notices,
                        updatedPrefs.mutedAlertSites,
                    )
                    val filteredSearch = filterBySubscribedWebsites(
                        state.searchResults,
                        updatedPrefs.mutedAlertSites,
                    )
                    val nextPortal = state.selectedPortal?.takeIf { updatedPrefs.isSiteSubscribed(it) }
                    if (nextPortal != state.selectedPortal) {
                        savedStateHandle[KEY_SELECTED_PORTAL] = nextPortal
                    }
                    val subFilter = resolveSubscriptionFilter(
                        prefs = updatedPrefs,
                        sources = state.sources,
                        selectedPortal = nextPortal,
                    )
                    state.copy(
                        notices = if (subFilter.noneSubscribed) emptyList() else filteredNotices,
                        searchResults = if (subFilter.noneSubscribed) emptyList() else filteredSearch,
                        selectedPortal = nextPortal,
                        hasMore = if (subFilter.noneSubscribed) false else state.hasMore,
                        totalNotices = if (subFilter.noneSubscribed) 0 else filteredNotices.size,
                        loadedDetailNotice = state.loadedDetailNotice?.takeIf {
                            updatedPrefs.isSiteSubscribed(it.siteKey)
                        },
                    )
                }
            }
            syncFcmSubscriptions()
            refresh(showRefreshIndicator = false)
        }
    }

    fun findNotice(id: String): NoticeItem? {
        val state = _uiState.value
        val currentPrefs = preferences.value
        val candidate = state.loadedDetailNotice?.takeIf { it.id == id }
            ?: state.notices.firstOrNull { it.id == id }
            ?: state.searchResults.firstOrNull { it.id == id }
            ?: state.savedNotices.firstOrNull { it.id == id }
        return candidate?.takeIf { currentPrefs.isSiteSubscribed(it.siteKey) }
    }

    fun refreshNoticeDetailQuietly(id: String) {
        viewModelScope.launch {
            runCatching {
                val item = repository.fetchNoticeDetail(id)
                val latestPrefs = settingsStore.preferences.first()
                if (!latestPrefs.isSiteSubscribed(item.siteKey)) return@launch
                if (item.isRemoved) {
                    repository.deleteCachedPdf(item.id)
                }
                val updatedSaved = syncSavedSnapshots(listOf(item), latestPrefs.bookmarkedIds)
                val isStillCached = !item.isRemoved &&
                    repository.getCachedPdfFile(item.id, item.pdfSha256) != null
                val stats = repository.getCacheStats()
                _uiState.update { state ->
                    val updatedFeed = if (item.isRemoved) {
                        state.notices.filterNot { it.id == item.id }
                    } else {
                        state.notices.map { if (it.id == item.id) item else it }
                    }
                    state.copy(
                        notices = updatedFeed,
                        loadedDetailNotice = item,
                        savedNotices = updatedSaved,
                        cachedPdfIds = if (isStillCached) {
                            state.cachedPdfIds + item.id
                        } else {
                            state.cachedPdfIds - item.id
                        },
                        cacheStats = stats,
                    )
                }
            }
        }
    }

    fun ensureNoticeLoaded(id: String) {
        NotificationHelper.cancelNoticeNotification(getApplication(), id)
        viewModelScope.launch {
            settingsStore.markSeenNoticeIds(setOf(id))
            settingsStore.markNoticeRead(id)
        }
        if (findNotice(id) != null) {
            _uiState.update { it.copy(detailLoadingId = null, detailError = null) }
            refreshNoticeDetailQuietly(id)
            return
        }
        if (_uiState.value.detailLoadingId == id) return
        detailFetchJob?.cancel()
        _uiState.update { it.copy(detailLoadingId = id, detailError = null) }
        detailFetchJob = viewModelScope.launch {
            try {
                val item = repository.fetchNoticeDetail(id)
                val latestPrefs = settingsStore.preferences.first()
                if (!latestPrefs.isSiteSubscribed(item.siteKey)) {
                    _uiState.update {
                        it.copy(
                            detailLoadingId = null,
                            detailError = "This website is unsubscribed in Settings",
                        )
                    }
                    return@launch
                }
                if (item.isRemoved) {
                    repository.deleteCachedPdf(item.id)
                }
                val bookmarkedIds = latestPrefs.bookmarkedIds
                val updatedSaved = syncSavedSnapshots(listOf(item), bookmarkedIds)
                val isCached = !item.isRemoved &&
                    repository.getCachedPdfFile(item.id, item.pdfSha256) != null
                val stats = repository.getCacheStats()
                _uiState.update {
                    it.copy(
                        loadedDetailNotice = item,
                        savedNotices = updatedSaved,
                        cachedPdfIds = if (isCached) it.cachedPdfIds + item.id else it.cachedPdfIds - item.id,
                        cacheStats = stats,
                        detailLoadingId = null,
                        detailError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (err: Exception) {
                _uiState.update {
                    it.copy(
                        detailLoadingId = null,
                        detailError = err.message ?: "Notice unavailable offline",
                    )
                }
            }
        }
    }

    fun clearDetailError() {
        detailFetchJob?.cancel()
        _uiState.update { it.copy(detailLoadingId = null, detailError = null) }
    }

    fun getCachedPdfFile(noticeId: String): File? = repository.getCachedPdfFile(noticeId)

    fun downloadAndOpenPdf(
        notice: NoticeItem,
        onReady: (File) -> Unit,
        onError: (String) -> Unit,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(activePdfLoadingId = notice.id) }
            val protectedIds = preferences.value.bookmarkedIds
            runCatching {
                val resolved = repository.getOrDownloadPdf(notice, protectedIds = protectedIds)
                val stats = repository.getCacheStats()
                val allKnown = (
                    _uiState.value.notices +
                        _uiState.value.savedNotices +
                        _uiState.value.searchResults +
                        listOfNotNull(_uiState.value.loadedDetailNotice, notice)
                    ).distinctBy { it.id }
                val updatedCachedIds = repository.getCachedPdfIds(allKnown)
                _uiState.update {
                    it.copy(
                        activePdfLoadingId = null,
                        cachedPdfIds = updatedCachedIds,
                        cacheStats = stats,
                    )
                }
                resolved.file
            }.onSuccess(onReady).onFailure { err ->
                val stats = repository.getCacheStats()
                _uiState.update {
                    it.copy(
                        activePdfLoadingId = null,
                        cachedPdfIds = if (notice.isRemoved) it.cachedPdfIds - notice.id else it.cachedPdfIds,
                        cacheStats = stats,
                    )
                }
                onError(err.message ?: "PDF download failed")
            }
        }
    }

    fun clearPdfCache() {
        viewModelScope.launch {
            repository.clearPdfCache()
            val stats = repository.getCacheStats()
            _uiState.update { it.copy(cachedPdfIds = emptySet(), cacheStats = stats) }
        }
    }

    fun checkForAlphaUpdate(manual: Boolean = true) {
        if (!BuildConfig.ALPHA_UPDATER_ENABLED) return
        if (_uiState.value.alphaUpdate.isDownloading) return
        updateCheckJob?.cancel()
        updateCheckJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    alphaUpdate = it.alphaUpdate.copy(
                        isChecking = true,
                        errorMessage = null,
                    ),
                )
            }
            try {
                val remote = repository.fetchAppUpdate()
                val isNewer = isRemoteAlphaUpdateNewer(
                    remote = remote,
                    installedVersionCode = BuildConfig.VERSION_CODE,
                    installedCommitSha = BuildConfig.GIT_COMMIT_SHA,
                )
                val cachedApk = if (isNewer) {
                    AlphaApkUpdater.getVerifiedCachedApk(getApplication(), remote)
                } else {
                    null
                }
                _uiState.update { state ->
                    state.copy(
                        alphaUpdate = state.alphaUpdate.copy(
                            isChecking = false,
                            availableUpdate = if (isNewer) remote else null,
                            isUpToDate = !isNewer,
                            readyApkPath = cachedApk?.absolutePath,
                            totalBytes = if (isNewer) remote.apkSizeBytes else 0L,
                            errorMessage = null,
                        ),
                    )
                }
                if (manual) {
                    showFloatingToast(
                        if (isNewer) {
                            "Update v${remote.versionName} available"
                        } else {
                            "You're on the latest alpha build"
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (err: Exception) {
                _uiState.update { state ->
                    state.copy(
                        alphaUpdate = state.alphaUpdate.copy(
                            isChecking = false,
                            errorMessage = if (manual) {
                                err.message ?: "Couldn't check for updates"
                            } else {
                                null
                            },
                        ),
                    )
                }
                if (manual) {
                    showFloatingToast("Couldn't reach update server")
                }
            }
        }
    }

    fun downloadAlphaUpdate(onReadyToInstall: (File) -> Unit) {
        if (!BuildConfig.ALPHA_UPDATER_ENABLED) return
        val currentAlpha = _uiState.value.alphaUpdate
        val update = currentAlpha.availableUpdate ?: return
        if (currentAlpha.isDownloading) return

        updateDownloadJob?.cancel()
        updateDownloadJob = viewModelScope.launch {
            val preCached = AlphaApkUpdater.getVerifiedCachedApk(getApplication(), update)
            if (preCached != null) {
                _uiState.update { state ->
                    state.copy(
                        alphaUpdate = state.alphaUpdate.copy(
                            isDownloading = false,
                            readyApkPath = preCached.absolutePath,
                            errorMessage = null,
                        ),
                    )
                }
                onReadyToInstall(preCached)
                return@launch
            }

            val destination = AlphaApkUpdater.targetApkFile(getApplication(), update)
            _uiState.update { state ->
                state.copy(
                    alphaUpdate = state.alphaUpdate.copy(
                        isDownloading = true,
                        downloadProgress = 0f,
                        downloadedBytes = 0L,
                        totalBytes = update.apkSizeBytes,
                        readyApkPath = null,
                        errorMessage = null,
                    ),
                )
            }

            try {
                val file = repository.downloadUpdateApk(
                    update = update,
                    destination = destination,
                    onProgress = { downloaded, total ->
                        val effectiveTotal = if (total > 0L) total else update.apkSizeBytes
                        val fraction = if (effectiveTotal > 0L) {
                            (downloaded.toFloat() / effectiveTotal.toFloat()).coerceIn(0f, 1f)
                        } else {
                            null
                        }
                        _uiState.update { state ->
                            state.copy(
                                alphaUpdate = state.alphaUpdate.copy(
                                    downloadedBytes = downloaded,
                                    totalBytes = effectiveTotal,
                                    downloadProgress = fraction,
                                ),
                            )
                        }
                    },
                )
                _uiState.update { state ->
                    state.copy(
                        alphaUpdate = state.alphaUpdate.copy(
                            isDownloading = false,
                            downloadProgress = 1f,
                            downloadedBytes = file.length(),
                            totalBytes = file.length(),
                            readyApkPath = file.absolutePath,
                            errorMessage = null,
                        ),
                    )
                }
                onReadyToInstall(file)
            } catch (e: CancellationException) {
                _uiState.update { state ->
                    state.copy(
                        alphaUpdate = state.alphaUpdate.copy(
                            isDownloading = false,
                            downloadProgress = null,
                        ),
                    )
                }
                throw e
            } catch (err: Exception) {
                _uiState.update { state ->
                    state.copy(
                        alphaUpdate = state.alphaUpdate.copy(
                            isDownloading = false,
                            downloadProgress = null,
                            readyApkPath = null,
                            errorMessage = err.message ?: "APK download failed",
                        ),
                    )
                }
                showFloatingToast("Update download failed")
            }
        }
    }

    private suspend fun syncSavedSnapshots(
        freshItems: List<NoticeItem>,
        bookmarkedIds: Set<String>,
    ): List<NoticeItem> = savedMutex.withLock {
        val current = _uiState.value.savedNotices
        if (bookmarkedIds.isEmpty()) {
            if (current.isNotEmpty()) {
                repository.saveSavedNotices(emptyList())
            }
            return@withLock emptyList()
        }
        val updated = mergeAndBackfillSaved(
            existingSaved = current,
            candidates = freshItems,
            bookmarkedIds = bookmarkedIds,
        )
        if (updated != current) {
            repository.saveSavedNotices(updated)
        }
        updated
    }

    private fun hydrateMissingBookmarkSnapshots(
        bookmarkedIds: Set<String>,
        currentSaved: List<NoticeItem>,
    ) {
        val existingIds = currentSaved.map { it.id }.toSet()
        val missingIds = (bookmarkedIds - existingIds).take(MAX_BOOKMARK_BACKFILL)
        if (missingIds.isEmpty()) return

        viewModelScope.launch {
            val fetched = missingIds.mapNotNull { id ->
                try {
                    repository.fetchNoticeDetail(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
            if (fetched.isNotEmpty()) {
                val latestIds = settingsStore.preferences.first().bookmarkedIds
                val updated = syncSavedSnapshots(fetched, latestIds)
                val newCachedPdfIds = repository.getCachedPdfIds(fetched)
                _uiState.update {
                    it.copy(
                        savedNotices = updated,
                        cachedPdfIds = it.cachedPdfIds + newCachedPdfIds,
                    )
                }
            }
        }
    }

    private fun mergeAndBackfillSaved(
        existingSaved: List<NoticeItem>,
        candidates: List<NoticeItem>,
        bookmarkedIds: Set<String>,
    ): List<NoticeItem> {
        val freshById = candidates.filter { it.id in bookmarkedIds }.associateBy { it.id }
        val byId = LinkedHashMap<String, NoticeItem>()

        existingSaved.forEach { item ->
            if (item.id in bookmarkedIds) {
                byId[item.id] = freshById[item.id] ?: item
            }
        }
        freshById.forEach { (id, item) ->
            if (id !in byId) {
                byId[id] = item
            }
        }
        return sortNoticesChronologically(byId.values.toList())
    }

    private fun sortNoticesChronologically(items: List<NoticeItem>): List<NoticeItem> =
        items.sortedWith(
            compareByDescending<NoticeItem> { it.issuedDate ?: it.discoveredAt.take(10) }
                .thenByDescending { it.discoveredAt },
        )

    companion object {
        private const val KEY_SELECTED_FILTER = "selected_filter"
        private const val KEY_SELECTED_PORTAL = "selected_portal"
        private const val KEY_SEARCH_QUERY = "search_query"
        private const val KEY_IS_SEARCH_OPEN = "is_search_open"
        private const val KEY_IS_ARCHIVE_OPEN = "is_archive_open"
        private const val SEARCH_DEBOUNCE_MS = 300L
        private const val MAX_BOOKMARK_BACKFILL = 20

        private fun normalizePortalKey(siteKey: String?): String? =
            siteKey?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() && it != "all" }
    }
}
