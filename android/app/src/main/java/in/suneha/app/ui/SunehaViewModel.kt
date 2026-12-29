package `in`.suneha.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import `in`.suneha.app.data.CacheStats
import `in`.suneha.app.data.NoticeRepository
import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.data.model.OfficialSource
import `in`.suneha.app.data.store.SettingsStore
import `in`.suneha.app.data.store.ThemeMode
import `in`.suneha.app.data.store.UserPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class SunehaUiState(
    val notices: List<NoticeItem> = emptyList(),
    val sources: List<OfficialSource> = emptyList(),
    val selectedFilter: String = "all",
    val searchQuery: String = "",
    val isSearchOpen: Boolean = false,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val cachedPdfIds: Set<String> = emptySet(),
    val cacheStats: CacheStats = CacheStats(0, 0L),
    val activePdfLoadingId: String? = null,
)

class SunehaViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = NoticeRepository(application)
    private val settingsStore = SettingsStore(application)

    val preferences: StateFlow<UserPreferences> = settingsStore.preferences.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = UserPreferences(),
    )

    private val _uiState = MutableStateFlow(SunehaUiState())
    val uiState: StateFlow<SunehaUiState> = _uiState.asStateFlow()

    init {
        loadInitial()
    }

    private fun loadInitial() {
        viewModelScope.launch {
            val cached = repository.loadCachedNotices()
            val cachedSources = repository.loadCachedSources()
            val stats = repository.getCacheStats()
            val cachedIds = cached.filter { repository.getCachedPdfFile(it.id) != null }
                .map { it.id }
                .toSet()

            _uiState.update {
                it.copy(
                    notices = cached,
                    sources = cachedSources,
                    cachedPdfIds = cachedIds,
                    cacheStats = stats,
                    isLoading = cached.isEmpty(),
                )
            }
            refresh(showRefreshIndicator = false)
        }
    }

    fun refresh(showRefreshIndicator: Boolean = true) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRefreshing = showRefreshIndicator,
                    errorMessage = null,
                )
            }
            runCatching {
                val items = repository.refreshNotices()
                val sources = runCatching { repository.refreshSources() }
                    .getOrDefault(_uiState.value.sources)
                settingsStore.markSeenNoticeIds(items.map { it.id }.toSet())
                val cachedIds = items.filter { repository.getCachedPdfFile(it.id) != null }
                    .map { it.id }
                    .toSet()
                val stats = repository.getCacheStats()
                _uiState.update {
                    it.copy(
                        notices = items,
                        sources = sources,
                        cachedPdfIds = cachedIds,
                        cacheStats = stats,
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = null,
                    )
                }
            }.onFailure { err ->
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

    fun selectFilter(filterId: String) {
        _uiState.update { it.copy(selectedFilter = filterId) }
    }

    fun toggleSearch() {
        _uiState.update {
            val next = !it.isSearchOpen
            it.copy(isSearchOpen = next, searchQuery = if (next) it.searchQuery else "")
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun toggleBookmark(noticeId: String) {
        viewModelScope.launch { settingsStore.toggleBookmark(noticeId) }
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
        viewModelScope.launch { settingsStore.setNotificationsEnabled(enabled) }
    }

    fun toggleAlertCategory(category: String) {
        viewModelScope.launch { settingsStore.toggleAlertCategory(category) }
    }

    fun findNotice(id: String): NoticeItem? = _uiState.value.notices.firstOrNull { it.id == id }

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
}
