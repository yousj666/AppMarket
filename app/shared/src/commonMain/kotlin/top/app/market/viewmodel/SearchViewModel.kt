package top.app.market.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import top.app.market.domain.model.download.DownloadState
import top.app.market.domain.model.market.AppSource
import top.app.market.domain.model.market.MarketAppInfo
import top.app.market.domain.model.market.SearchPage
import top.app.market.domain.model.market.isDownloadBlocked
import top.app.market.domain.model.market.isReservation
import top.app.market.domain.repository.DownloadRepository
import top.app.market.domain.repository.MarketSourceRepository
import top.app.market.domain.repository.PackageRepository
import top.app.market.domain.repository.SearchHistoryRepository
import top.app.market.domain.repository.UpdatePreferencesRepository
import top.app.market.platform.UiPlatform
import top.app.market.ui.model.AppActionKind
import top.app.market.ui.model.SearchResultItem
import top.app.market.ui.model.SearchRow
import top.app.market.ui.model.apps
import top.app.market.ui.model.resolveActionKind
import top.app.market.ui.model.toSearchRowsByRelevance
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 每个来源独立翻页，各自的结尾位置可能不同。 */
@Immutable
data class SourcePaging(val page: Int = 0, val hasMore: Boolean = false)

@Immutable
data class SearchUiState(
    val keyword: String = "",
    val loading: Boolean = false,
    val errorMessage: String = "",
    val showNoResults: Boolean = false,
    val results: List<SearchRow> = emptyList(),
    val history: List<String> = emptyList(),
    val selectedHistory: String? = null,
    /** Keyword the current [results] belong to (may differ from the live input [keyword]). */
    val activeKeyword: String = "",
    val paging: Map<AppSource, SourcePaging> = emptyMap(),
    val loadingMore: Boolean = false,
    /** Bumps on every completed search; used to invalidate an in-flight page load and reset scroll. */
    val searchEpoch: Int = 0,
    val sources: Set<AppSource> = AppSource.DefaultSearchSources,
    /** 本次搜索失败的来源（超时/连不上/报错）：搜索页点名显示 + 给重试，不静默丢掉。 */
    val failedSources: Set<AppSource> = emptySet(),
) {
    val hasMore: Boolean get() = paging.values.any { it.hasMore }
}

/** Cap pages fetched per load-more trigger so an all-duplicate tail can't spin indefinitely. */
private const val MAX_PAGES_PER_LOAD = 5

/** 单源搜索超时：超过即按该源失败记，其他源继续出结果；整屏加载最多被拖住约 10 秒。 */
private const val SOURCE_TIMEOUT_MS = 10_000L

class SearchViewModel(
    private val sources: MarketSourceRepository,
    private val historyStore: SearchHistoryRepository,
    private val updatePrefs: UpdatePreferencesRepository,
    private val packages: PackageRepository,
    private val downloads: DownloadRepository,
    private val uiPlatform: UiPlatform,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    val downloadStates: StateFlow<Map<String, DownloadState>> = downloads.states
    private val pendingDownloads = mutableSetOf<String>()
    private var searchJob: Job? = null

    init {
        viewModelScope.launch { reloadHistory() }
        viewModelScope.launch {
            updatePrefs.searchSources.collect { sources ->
                val changed = _uiState.value.sources != sources
                _uiState.update { it.copy(sources = sources) }
                // 源变了旧结果就不作数，按当前关键词重搜
                if (changed) rerunActiveSearch()
            }
        }
        viewModelScope.launch {
            packages.changes.collect { change ->
                _uiState.update { state ->
                    state.copy(
                        results = state.results.map { row ->
                            if (row !is SearchRow.App) row
                            else {
                                val item = row.item
                                if (item.app.packageName != change.packageName) row
                                else {
                                    val installedVersionCode = change.installedVersionCode ?: 0L
                                    val app = item.app.copy(
                                        installedVersionCode = installedVersionCode,
                                        installedVersionName = change.installedVersionName,
                                    )
                                    SearchRow.App(
                                        item.copy(
                                            app = app,
                                            actionKind = searchActionKind(app, installedVersionCode),
                                        )
                                    )
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    fun setKeyword(value: String) {
        // Clearing the field drops results (history reappears) and resets pagination so infinite-scroll
        // won't refetch the old query; the in-flight search is cancelled so its late result can't repopulate.
        if (value.isBlank()) {
            searchJob?.cancel()
            searchJob = null
            _uiState.update {
                it.copy(
                    keyword = value,
                    loading = false,
                    results = emptyList(),
                    showNoResults = false,
                    errorMessage = "",
                    activeKeyword = "",
                    paging = emptyMap(),
                    loadingMore = false,
                )
            }
        } else {
            _uiState.update { it.copy(keyword = value) }
        }
    }

    fun clearSearch() {
        // Cancel the in-flight search and drop loading; else the spinner stays up and the late result
        // repopulates the just-cancelled search.
        searchJob?.cancel()
        searchJob = null
        _uiState.update {
            it.copy(
                keyword = "",
                loading = false,
                results = emptyList(),
                showNoResults = false,
                errorMessage = "",
                selectedHistory = null,
                activeKeyword = "",
                paging = emptyMap(),
                loadingMore = false,
            )
        }
    }

    fun selectHistory(keyword: String?) = _uiState.update { it.copy(selectedHistory = keyword) }

    fun searchWith(keyword: String) {
        _uiState.update { it.copy(keyword = keyword) }
        runSearch()
    }

    fun runSearch() {
        val keyword = _uiState.value.keyword.trim()
        if (keyword.isBlank()) return
        // 上次搜索还卡着（某源没回包）时也允许重搜：executeSearch 会取消旧任务，
        // 否则用户只能干等转圈、搜索按钮按了没反应。
        executeSearch(keyword, recordHistory = true, keepResults = keyword == _uiState.value.activeKeyword)
    }

    private fun rerunActiveSearch() {
        val keyword = _uiState.value.activeKeyword
        if (keyword.isBlank()) return
        executeSearch(keyword, recordHistory = false, keepResults = false)
    }

    /**
     * 流式搜索：各来源并行查，回来一个上一个，不等最慢的源。
     * 以前是等全部来源到齐才一次刷新——Play 带 1200ms 节流 + 会话换取 + 失败退避，
     * 一个慢源就把整屏结果拖住，看起来就是“搜索好慢”；而且默认只查 3 个源，
     * 像 Muse 这种境外应用常常只剩 APKPure 一家回结果，看起来就是“只出来那一个”。
     * 现在：精选目录条目（Muse）即刻占位，命中缓存/快的源先出结果，慢源后到补上。
     */
    private fun executeSearch(keyword: String, recordHistory: Boolean, keepResults: Boolean) {
        searchJob?.cancel()
        val epoch = _uiState.value.searchEpoch + 1
        _uiState.update {
            it.copy(
                loading = true,
                loadingMore = false,
                errorMessage = "",
                failedSources = emptySet(),
                showNoResults = false,
                results = if (keepResults) it.results else emptyList(),
                activeKeyword = keyword,
                paging = if (keepResults) it.paging else emptyMap(),
                searchEpoch = epoch,
            )
        }
        if (recordHistory) {
            // 历史写入独立于 searchJob：清空搜索会取消 searchJob，不应连带丢掉刚搜过的词
            viewModelScope.launch {
                historyStore.add(keyword)
                reloadHistory()
            }
        }
        searchJob = viewModelScope.launch {
            val sources = _uiState.value.sources
            // 精选目录条目先行占位：不等网络先出结果，实时结果到了再由 mergeApps 替换值、位置不动。
            if (!keepResults) {
                val curated = curatedAppsFor(keyword)
                if (curated.isNotEmpty()) {
                    val items = toItems(curated, emptyList())
                    if (items.isNotEmpty() && _uiState.value.searchEpoch == epoch) {
                        _uiState.update { it.copy(results = items.toSearchRowsByRelevance(keyword)) }
                    }
                }
            }
            // 各源并行查、经 Channel 逐个回包；单源故障不挡其他源的结果。
            val channel = Channel<Pair<AppSource, Result<SearchPage>>>(capacity = sources.size)
            sources.forEach { source ->
                launch {
                    // 单源 10 秒超时：超时按该源失败记，绝不能拖住整屏加载。
                    // 注意不能用 withTimeout 直接包——它抛 CancellationException 会被
                    // runCatchingCancellable 放行、跳过 channel.send，收包循环会永远等下去。
                    val result = try {
                        val page = withTimeoutOrNull(SOURCE_TIMEOUT_MS) { searchSource(source, keyword, 0) }
                        if (page != null) Result.success(page)
                        else Result.failure(IllegalStateException("搜索超时"))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Result.failure(e)
                    }
                    channel.send(source to result)
                }
            }
            var remaining = sources.size
            val failures = mutableSetOf<AppSource>()
            val fetchedPaging = mutableMapOf<AppSource, SourcePaging>()
            repeat(sources.size) {
                val (source, result) = channel.receive()
                // 新搜索已接管：丢弃旧回包。
                if (_uiState.value.searchEpoch != epoch) return@launch
                result
                    .onSuccess { page ->
                        fetchedPaging[source] = SourcePaging(0, page.hasMore)
                        val before = _uiState.value
                        val mergedApps = mergeApps(before.results.apps(), page.items)
                        val resolved = toItems(mergedApps, before.results.filterIsInstance<SearchRow.App>().map { it.item })
                        _uiState.update { state ->
                            if (state.searchEpoch != epoch) state
                            else state.copy(
                                results = resolved.toSearchRowsByRelevance(keyword),
                                paging = state.paging + fetchedPaging,
                            )
                        }
                    }
                    .onFailure { error ->
                        failures += source
                        fetchedPaging[source] = SourcePaging(0, false)
                    }
                remaining--
                if (remaining == 0) {
                    _uiState.update { state ->
                        if (state.searchEpoch != epoch) state
                        else state.copy(
                            loading = false,
                            paging = state.paging + fetchedPaging,
                            showNoResults = state.results.apps().isEmpty(),
                            failedSources = failures,
                            // 失败源由 failedSources 在搜索页点名显示，不再把原始异常
                            // 文本（常是英文技术信息）直接贴给用户看。
                            errorMessage = "",
                        )
                    }
                }
            }
            channel.close()
        }
    }

    /**
     * Appends the next page(s), skipping all-duplicate pages so each trigger makes progress. Aborts if a
     * newer search supersedes this one (tracked by [SearchUiState.activeKeyword] + [SearchUiState.searchEpoch]).
     */
    fun loadMore() {
        val snapshot = _uiState.value
        if (snapshot.loading || snapshot.loadingMore || !snapshot.hasMore || snapshot.activeKeyword.isBlank()) return
        val baseKeyword = snapshot.activeKeyword
        val baseEpoch = snapshot.searchEpoch
        _uiState.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            fun superseded() = _uiState.value.let { it.activeKeyword != baseKeyword || it.searchEpoch != baseEpoch }
            var paging = snapshot.paging
            var addedAny = false
            var failed = false
            var attempts = 0
            while (!addedAny && attempts < MAX_PAGES_PER_LOAD && paging.values.any { it.hasMore } && !superseded()) {
                attempts++
                val nextPages = paging.filterValues { it.hasMore }.mapValues { (_, state) -> state.page + 1 }
                val fetched = fetchPages(baseKeyword, nextPages)
                if (fetched.values.none { it.isSuccess }) {
                    failed = true; break
                }
                // 失败的源保留原页码，下次触发重试
                paging = paging + pagingOf(fetched, nextPages)
                val incoming = orderedApps(fetched)
                // Dedup + commit under the staleness guard: a superseded search flips it, so its page is dropped.
                val before = _uiState.value
                if (before.activeKeyword != baseKeyword || before.searchEpoch != baseEpoch) break
                val mergedApps = mergeApps(before.results.apps(), incoming)
                addedAny = mergedApps.size > before.results.apps().size
                val resolved = toItems(mergedApps, before.results.filterIsInstance<SearchRow.App>().map { it.item })
                val committedPaging = paging
                _uiState.update { state ->
                    if (state.activeKeyword != baseKeyword || state.searchEpoch != baseEpoch) state
                    else state.copy(results = resolved.toSearchRowsByRelevance(baseKeyword), paging = committedPaging)
                }
            }
            // Stop the spinner; keep hasMore on a transient failure (retry), else end pagination when no new items.
            _uiState.update { state ->
                when {
                    state.activeKeyword != baseKeyword || state.searchEpoch != baseEpoch -> state
                    addedAny || failed -> state.copy(loadingMore = false)
                    else -> state.copy(
                        loadingMore = false,
                        paging = state.paging.mapValues { (_, value) -> value.copy(hasMore = false) },
                    )
                }
            }
        }
    }

    /** 各源并发取指定页，单源异常收进 Result 交调用方判定。 */
    private suspend fun fetchPages(keyword: String, pages: Map<AppSource, Int>): Map<AppSource, Result<SearchPage>> =
        coroutineScope {
            pages.map { (source, page) ->
                source to async { runCatchingCancellable { searchSource(source, keyword, page) } }
            }.associate { (source, deferred) -> source to deferred.await() }
        }

    private suspend fun searchSource(source: AppSource, keyword: String, page: Int): SearchPage = when (source) {
        else -> sources.search(source, keyword, page)
    }

    /** 小米在前，让合并结果保持主源的相关性排序。 */
    private fun orderedApps(fetched: Map<AppSource, Result<SearchPage>>): List<MarketAppInfo> =
        AppSource.entries.flatMap { fetched[it]?.getOrNull()?.items.orEmpty() }

    private fun pagingOf(
        fetched: Map<AppSource, Result<SearchPage>>,
        pages: Map<AppSource, Int>,
    ): Map<AppSource, SourcePaging> = fetched.mapNotNull { (source, result) ->
        val page = result.getOrNull() ?: return@mapNotNull null
        source to SourcePaging(pages[source] ?: 0, page.hasMore)
    }.toMap()

    /** 同包名保留高版本；位置由先入者定，避免翻页补进来的条目把列表重排。广告条目（isAd）在此统一过滤，任何来源的推广都进不了搜索结果。 */
    private fun mergeApps(existing: List<MarketAppInfo>, incoming: List<MarketAppInfo>): List<MarketAppInfo> {
        val byPackage = LinkedHashMap<String, MarketAppInfo>(existing.size + incoming.size)
        existing.filterNot(MarketAppInfo::isAd).forEach { byPackage[it.packageName] = it }
        incoming.filterNot(MarketAppInfo::isAd).forEach { app ->
            val current = byPackage[app.packageName]
            if (current == null || app.versionCode > current.versionCode) byPackage[app.packageName] = app
        }
        return byPackage.values.toList()
    }

    /** Resolves each app's install/update/open action off-main (cached PackageManager lookup). */
    private suspend fun toItems(
        apps: List<MarketAppInfo>,
        existing: List<SearchResultItem>,
    ): List<SearchResultItem> {
        if (apps.isEmpty()) return emptyList()
        val known = existing.associateBy { it.app.packageName }
        // 只对新增或被替换的条目重查安装状态，翻页不整表重算
        val changed = apps.filter { known[it.packageName]?.app != it }
        if (changed.isEmpty()) return apps.mapNotNull { known[it.packageName] }
        val installed = packages.installedVersionCodes(changed.map { it.packageName })
        val resolved = changed.associate { app ->
            val cachedVersionCode = installed[app.packageName] ?: 0L
            // A stale package-list cache can make a system app that was just upgraded look older
            // than the store result. Verify only would-be updates with a direct PackageManager
            // lookup before exposing the update action.
            val installedVersionCode = if (cachedVersionCode in 1 until app.versionCode) {
                packages.freshInstalledVersionCode(app.packageName) ?: cachedVersionCode
            } else {
                cachedVersionCode
            }
            val resolvedApp = app.copy(installedVersionCode = installedVersionCode)
            app.packageName to SearchResultItem(
                resolvedApp,
                searchActionKind(resolvedApp, installedVersionCode),
            )
        }
        return apps.mapNotNull { resolved[it.packageName] ?: known[it.packageName] }
    }

    private fun searchActionKind(app: MarketAppInfo, installedVersionCode: Long): AppActionKind =
        if (app.isReservation()) AppActionKind.RESERVE
        else if (installedVersionCode > 0L && app.isDownloadBlocked()) AppActionKind.OPEN
        else resolveActionKind(installedVersionCode, app.versionCode)

    fun removeHistory(keyword: String) {
        _uiState.update { it.copy(selectedHistory = null) }
        viewModelScope.launch {
            historyStore.remove(keyword)
            reloadHistory()
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            historyStore.clear()
            reloadHistory()
        }
    }

    fun onAction(item: SearchResultItem) {
        if (item.actionKind == AppActionKind.RESERVE) return
        if (item.actionKind == AppActionKind.OPEN) {
            // OPPO/三星/华为的 openLink 只是商店深链回退，不是已安装应用的启动目标
            val opened = if (item.app.source.capabilities.prefersOpenLinkLaunch) {
                packages.openLink(item.app.openLink) || packages.openApp(item.app.packageName)
            } else {
                packages.openApp(item.app.packageName) || packages.openLink(item.app.openLink)
            }
            if (!opened) {
                uiPlatform.showToast(item.app.displayName)
            }
            return
        }
        download(item.app, item.actionKind == AppActionKind.UPDATE)
    }

    fun download(app: MarketAppInfo, update: Boolean = false) {
        startDownload(app, update)
    }

    private fun startDownload(app: MarketAppInfo, update: Boolean) {
        if (app.isDownloadBlocked()) return
        if (!pendingDownloads.add(app.packageName)) return
        viewModelScope.launch {
            try {
                runCatchingCancellable {
                    if (update) {
                        sources.downloadUpdateMeta(app.source, app)
                    } else {
                        sources.downloadMeta(app.source, app, _uiState.value.keyword)
                    }
                }
                    .onSuccess { downloads.start(it) }
                    .onFailure { uiPlatform.showToast(it.message ?: "Download failed") }
            } finally {
                pendingDownloads.remove(app.packageName)
            }
        }
    }

    fun installDownloaded(packageName: String) = downloads.install(packageName)
    fun cancelDownload(packageName: String) = downloads.cancel(packageName)
    fun clearDownload(packageName: String) = downloads.clear(packageName)

    private suspend fun reloadHistory() {
        val history = historyStore.load()
        _uiState.update { it.copy(history = history) }
    }
}
