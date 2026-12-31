package `in`.suneha.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import `in`.suneha.app.data.CacheStats
import `in`.suneha.app.data.NoticeRepository
import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.data.model.OfficialSource
import `in`.suneha.app.data.store.ReminderTarget
import `in`.suneha.app.data.store.SettingsStore
import `in`.suneha.app.data.store.ThemeMode
import `in`.suneha.app.data.store.UserPreferences
import `in`.suneha.app.notifications.DeadlineReminderWorker
import `in`.suneha.app.notifications.FcmTopicManager
import `in`.suneha.app.ui.theme.isFutureOrToday
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.Locale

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
    }

    private fun loadInitial() {
        viewModelScope.launch {
            val initialPrefs = settingsStore.preferences.first()
            initialPrefs.reminderTargets.values.forEach { target ->
                DeadlineReminderWorker.scheduleForNotice(getApplication(), target, replace = false)
            }

            val cached = repository.loadCachedNotices()
            if (cached.isNotEmpty()) {
                settingsStore.seedReadNoticeIdsIfNeeded(cached.map { it.id }.toSet())
            }
            val savedFromDisk = repository.loadSavedNotices()
            val cachedSources = repository.loadCachedSources()
            settingsStore.recordKnownSites(
                cachedSources.map { it.siteKey } + cached.map { it.siteKey },
            )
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
                    notices = cached,
                    savedNotices = mergedSaved,
                    sources = cachedSources,
                    cachedPdfIds = cachedIds,
                    cacheStats = stats,
                    isLoading = cached.isEmpty(),
                )
            }

            // Re-run restored search query after process death.
            if (initialQuery.isNotBlank() && initialFilter != "saved") {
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
                val page = repository.refreshNoticesPage(limit = NoticeRepository.PAGE_SIZE)
                if (generation != feedGeneration) return@launch

                val globalItems = page.items.distinctBy { it.id }
                feedOffset = page.pagination.offset + globalItems.size
                globalHasMore = page.pagination.hasMore && globalItems.isNotEmpty()
                globalTotalNotices = page.pagination.total
                portalOffsets.clear()
                portalHasMore.clear()
                portalTotals.clear()

                val activePortal = _uiState.value.selectedPortal
                var items = globalItems
                var effectiveHasMore = globalHasMore
                var effectiveTotal = globalTotalNotices

                if (activePortal != null) {
                    val portalPage = runCatching {
                        repository.fetchNoticesPage(
                            limit = NoticeRepository.PAGE_SIZE,
                            offset = 0,
                            site = activePortal,
                        )
                    }.getOrNull()
                    if (generation != feedGeneration) return@launch
                    if (portalPage != null) {
                        val portalItems = portalPage.items.distinctBy { it.id }
                        portalOffsets[activePortal] = portalPage.pagination.offset + portalItems.size
                        val pHasMore = portalPage.pagination.hasMore && portalItems.isNotEmpty()
                        portalHasMore[activePortal] = pHasMore
                        portalTotals[activePortal] = portalPage.pagination.total
                        items = sortNoticesChronologically((globalItems + portalItems).distinctBy { it.id })
                        effectiveHasMore = pHasMore
                        effectiveTotal = portalPage.pagination.total
                    }
                }

                val sources = runCatching { repository.refreshSources() }
                    .getOrDefault(_uiState.value.sources)
                val addedNewSites = settingsStore.recordKnownSites(
                    sources.map { it.siteKey } + items.map { it.siteKey },
                )
                if (addedNewSites) {
                    syncFcmSubscriptions()
                }
                if (items.isNotEmpty()) {
                    settingsStore.seedReadNoticeIdsIfNeeded(items.map { it.id }.toSet())
                }
                settingsStore.markSeenNoticeIds(items.map { it.id }.toSet())

                val changedReminders = settingsStore.syncReminderTargets(items)
                changedReminders.forEach { target ->
                    DeadlineReminderWorker.scheduleForNotice(getApplication(), target)
                }

                val bookmarkedIds = settingsStore.preferences.first().bookmarkedIds
                val updatedSaved = syncSavedSnapshots(items, bookmarkedIds)
                val cachedIds = repository.getCachedPdfIds((items + updatedSaved + _uiState.value.searchResults).distinctBy { it.id })
                val stats = repository.getCacheStats()

                _uiState.update {
                    it.copy(
                        notices = items,
                        savedNotices = updatedSaved,
                        sources = sources,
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
                        errorMessage = err.message ?: "Unable to reach Suneha API",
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

        val generation = feedGeneration
        val activePortal = state.selectedPortal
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
                    site = activePortal,
                )
                if (generation != feedGeneration || _uiState.value.selectedPortal != activePortal) {
                    _uiState.update { it.copy(isLoadingMore = false) }
                    return@launch
                }

                val fetched = page.items.distinctBy { it.id }
                val nextOffset = page.pagination.offset + fetched.size
                val nextHasMore = page.pagination.hasMore && fetched.isNotEmpty()
                if (activePortal == null) {
                    feedOffset = nextOffset
                    globalHasMore = nextHasMore
                    globalTotalNotices = page.pagination.total
                } else {
                    portalOffsets[activePortal] = nextOffset
                    portalHasMore[activePortal] = nextHasMore
                    portalTotals[activePortal] = page.pagination.total
                }
                val merged = sortNoticesChronologically((_uiState.value.notices + fetched).distinctBy { it.id })
                val bookmarkedIds = settingsStore.preferences.first().bookmarkedIds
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

        val generation = searchGeneration
        val offsetToFetch = searchOffset
        val activePortal = state.selectedPortal
        _uiState.update { it.copy(isLoadingMoreSearch = true) }

        loadMoreSearchJob = viewModelScope.launch {
            try {
                val page = repository.fetchNoticesPage(
                    limit = NoticeRepository.PAGE_SIZE,
                    offset = offsetToFetch,
                    site = activePortal,
                    query = query,
                )
                if (generation != searchGeneration) return@launch

                val fetched = page.items.distinctBy { it.id }
                searchOffset = page.pagination.offset + fetched.size
                val merged = (_uiState.value.searchResults + fetched).distinctBy { it.id }
                val bookmarkedIds = settingsStore.preferences.first().bookmarkedIds
                val updatedSaved = syncSavedSnapshots(fetched, bookmarkedIds)
                val newCachedPdfIds = repository.getCachedPdfIds(fetched)

                _uiState.update {
                    it.copy(
                        searchResults = merged,
                        savedNotices = updatedSaved,
                        searchHasMore = page.pagination.hasMore && fetched.isNotEmpty(),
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
        if (trimmed.isEmpty() || _uiState.value.selectedFilter == "saved") {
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
                    site = _uiState.value.selectedPortal,
                    query = trimmed,
                )
                if (generation != searchGeneration) return@launch

                val items = page.items.distinctBy { it.id }
                searchOffset = page.pagination.offset + items.size
                val bookmarkedIds = settingsStore.preferences.first().bookmarkedIds
                val updatedSaved = syncSavedSnapshots(items, bookmarkedIds)
                val newCachedPdfIds = repository.getCachedPdfIds(items)

                _uiState.update {
                    it.copy(
                        searchResults = items,
                        savedNotices = updatedSaved,
                        activeServerQuery = trimmed,
                        searchHasMore = page.pagination.hasMore && items.isNotEmpty(),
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
        val normalized = normalizePortalKey(siteKey)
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

                val fetched = page.items.distinctBy { it.id }
                portalOffsets[normalized] = page.pagination.offset + fetched.size
                val pHasMore = page.pagination.hasMore && fetched.isNotEmpty()
                portalHasMore[normalized] = pHasMore
                portalTotals[normalized] = page.pagination.total

                val merged = sortNoticesChronologically((_uiState.value.notices + fetched).distinctBy { it.id })
                val bookmarkedIds = settingsStore.preferences.first().bookmarkedIds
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
        viewModelScope.launch {
            settingsStore.markNoticeRead(noticeId)
        }
    }

    fun markAllNoticesRead() {
        val ids = (_uiState.value.notices + _uiState.value.savedNotices)
            .map { it.id }
            .toSet()
        viewModelScope.launch {
            settingsStore.markAllNoticesRead(ids)
        }
        showFloatingToast("All notices marked read")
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
            settingsStore.completeOnboarding(
                notificationsEnabled = notificationsEnabled,
                userName = userName,
                mutedSites = mutedSites,
            )
            syncFcmSubscriptions()
        }
    }

    fun toggleAlertSite(siteKey: String) {
        viewModelScope.launch {
            settingsStore.toggleAlertSite(siteKey)
            syncFcmSubscriptions()
        }
    }

    fun findNotice(id: String): NoticeItem? {
        val state = _uiState.value
        return state.notices.firstOrNull { it.id == id }
            ?: state.searchResults.firstOrNull { it.id == id }
            ?: state.savedNotices.firstOrNull { it.id == id }
            ?: state.loadedDetailNotice?.takeIf { it.id == id }
    }

    fun ensureNoticeLoaded(id: String) {
        viewModelScope.launch {
            settingsStore.markSeenNoticeIds(setOf(id))
            settingsStore.markNoticeRead(id)
        }
        if (findNotice(id) != null) {
            _uiState.update { it.copy(detailLoadingId = null, detailError = null) }
            return
        }
        if (_uiState.value.detailLoadingId == id) return
        detailFetchJob?.cancel()
        _uiState.update { it.copy(detailLoadingId = id, detailError = null) }
        detailFetchJob = viewModelScope.launch {
            try {
                val item = repository.fetchNoticeDetail(id)
                val bookmarkedIds = settingsStore.preferences.first().bookmarkedIds
                val updatedSaved = syncSavedSnapshots(listOf(item), bookmarkedIds)
                val pdfCached = if (repository.getCachedPdfFile(item.id) != null) setOf(item.id) else emptySet()
                _uiState.update {
                    it.copy(
                        loadedDetailNotice = item,
                        savedNotices = updatedSaved,
                        cachedPdfIds = it.cachedPdfIds + pdfCached,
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
            runCatching {
                val file = repository.getOrDownloadPdf(notice)
                val stats = repository.getCacheStats()
                _uiState.update {
                    it.copy(
                        activePdfLoadingId = null,
                        cachedPdfIds = it.cachedPdfIds + notice.id,
                        cacheStats = stats,
                    )
                }
                file
            }.onSuccess(onReady).onFailure { err ->
                _uiState.update { it.copy(activePdfLoadingId = null) }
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
