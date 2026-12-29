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

data class SunehaUiState(
    val notices: List<NoticeItem> = emptyList(),
    val savedNotices: List<NoticeItem> = emptyList(),
    val searchResults: List<NoticeItem> = emptyList(),
    val activeServerQuery: String = "",
    val sources: List<OfficialSource> = emptyList(),
    val selectedFilter: String = "all",
    val searchQuery: String = "",
    val isSearchOpen: Boolean = false,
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
    private var feedGeneration: Int = 0
    private var loadMoreJob: Job? = null

    private var searchOffset: Int = 0
    private var searchGeneration: Int = 0
    private var searchJob: Job? = null
    private var loadMoreSearchJob: Job? = null
    private var detailFetchJob: Job? = null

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
    private val initialQuery: String = savedStateHandle[KEY_SEARCH_QUERY] ?: ""
    private val initialSearchOpen: Boolean =
        savedStateHandle[KEY_IS_SEARCH_OPEN] ?: initialQuery.isNotBlank()

    private val _uiState = MutableStateFlow(
        SunehaUiState(
            selectedFilter = initialFilter,
            searchQuery = initialQuery,
            isSearchOpen = initialSearchOpen,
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
            val savedFromDisk = repository.loadSavedNotices()
            val cachedSources = repository.loadCachedSources()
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

                val items = page.items.distinctBy { it.id }
                feedOffset = page.pagination.offset + items.size

                val sources = runCatching { repository.refreshSources() }
                    .getOrDefault(_uiState.value.sources)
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
                        hasMore = page.pagination.hasMore && items.isNotEmpty(),
                        totalNotices = page.pagination.total,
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
        val offsetToFetch = feedOffset
        _uiState.update { it.copy(isLoadingMore = true, loadMoreError = null) }

        loadMoreJob = viewModelScope.launch {
            try {
                val page = repository.fetchNoticesPage(
                    limit = NoticeRepository.PAGE_SIZE,
                    offset = offsetToFetch,
                )
                if (generation != feedGeneration) return@launch

                val fetched = page.items.distinctBy { it.id }
                feedOffset = page.pagination.offset + fetched.size
                val merged = (_uiState.value.notices + fetched).distinctBy { it.id }
                val bookmarkedIds = settingsStore.preferences.first().bookmarkedIds
                val updatedSaved = syncSavedSnapshots(fetched, bookmarkedIds)
                val newCachedPdfIds = repository.getCachedPdfIds(fetched)

                _uiState.update {
                    it.copy(
                        notices = merged,
                        savedNotices = updatedSaved,
                        hasMore = page.pagination.hasMore && fetched.isNotEmpty(),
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
        _uiState.update { it.copy(isLoadingMoreSearch = true) }

        loadMoreSearchJob = viewModelScope.launch {
            try {
                val page = repository.fetchNoticesPage(
                    limit = NoticeRepository.PAGE_SIZE,
                    offset = offsetToFetch,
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

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsStore.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setDynamicColor(enabled) }
    }

    fun setAmoledBlack(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setAmoledBlack(enabled) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setNotificationsEnabled(enabled)
            val updated = settingsStore.preferences.first()
            FcmTopicManager.syncSubscriptions(
                context = getApplication(),
                notificationsEnabled = updated.notificationsEnabled,
                enabledCategories = updated.enabledAlertCategories,
            )
        }
    }

    fun completeOnboarding(notificationsEnabled: Boolean) {
        viewModelScope.launch {
            settingsStore.completeOnboarding(notificationsEnabled)
            val updated = settingsStore.preferences.first()
            FcmTopicManager.syncSubscriptions(
                context = getApplication(),
                notificationsEnabled = updated.notificationsEnabled,
                enabledCategories = updated.enabledAlertCategories,
            )
        }
    }

    fun toggleAlertCategory(category: String) {
        viewModelScope.launch {
            settingsStore.toggleAlertCategory(category)
            val updated = settingsStore.preferences.first()
            FcmTopicManager.updateCategorySubscription(
                context = getApplication(),
                category = category,
                shouldSubscribe = updated.notificationsEnabled && category in updated.enabledAlertCategories,
            )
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
        private const val KEY_SEARCH_QUERY = "search_query"
        private const val KEY_IS_SEARCH_OPEN = "is_search_open"
        private const val SEARCH_DEBOUNCE_MS = 300L
        private const val MAX_BOOKMARK_BACKFILL = 20
    }
}
