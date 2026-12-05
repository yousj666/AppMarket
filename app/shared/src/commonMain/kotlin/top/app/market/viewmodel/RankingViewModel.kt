package top.app.market.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import top.app.market.domain.model.download.DownloadState
import top.app.market.domain.model.market.AppSource
import top.app.market.domain.model.market.GameRanking
import top.app.market.domain.model.market.MarketAppInfo
import top.app.market.domain.model.market.isDownloadBlocked
import top.app.market.domain.model.market.isReservation
import top.app.market.domain.repository.DownloadRepository
import top.app.market.domain.repository.MarketSourceRepository
import top.app.market.domain.repository.PackageRepository
import top.app.market.platform.UiPlatform
import top.app.market.ui.model.AppActionKind
import top.app.market.ui.model.SearchResultItem
import top.app.market.ui.model.resolveActionKind
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 排行榜：聚合各来源的游戏榜。热门榜 / 新品榜两档。
 * 只有 TapTap 真正区分热门与新品；小米 / 华为 / OPPO 没有对应接口，
 * 两档返回各自的默认榜单（不报错、不造数据），来源失败时该组单独显示“暂无榜单”。
 */
@Immutable
data class RankingSection(
    val source: AppSource,
    val items: List<SearchResultItem>,
    /** 该来源本次拉取失败（网络/接口不支持），列表为空时界面显示“暂无榜单”。 */
    val failed: Boolean,
)

@Immutable
data class RankingUiState(
    val loading: Boolean = false,
    val sections: List<RankingSection> = emptyList(),
)

class RankingViewModel(
    private val sources: MarketSourceRepository,
    private val packages: PackageRepository,
    private val downloads: DownloadRepository,
    private val uiPlatform: UiPlatform,
) : ViewModel() {

    val rankingSources: List<AppSource> =
        listOf(AppSource.XIAOMI, AppSource.HUAWEI, AppSource.TAPTAP, AppSource.OPPO)

    private val _ranking = MutableStateFlow(GameRanking.HOT)
    val ranking: StateFlow<GameRanking> = _ranking.asStateFlow()

    private val _uiState = MutableStateFlow(RankingUiState(loading = true))
    val uiState: StateFlow<RankingUiState> = _uiState.asStateFlow()

    val downloadStates: StateFlow<Map<String, DownloadState>> = downloads.states

    private var loadedRanking: GameRanking? = null
    private var loadJob: kotlinx.coroutines.Job? = null
    private val pendingDownloads = mutableSetOf<String>()

    init {
        viewModelScope.launch {
            packages.changes.collect { change ->
                _uiState.update { state ->
                    state.copy(
                        sections = state.sections.map { section ->
                            section.copy(
                                items = section.items.map { item ->
                                    if (item.app.packageName != change.packageName) item
                                    else {
                                        val code = change.installedVersionCode ?: 0L
                                        val app = item.app.copy(
                                            installedVersionCode = code,
                                            installedVersionName = change.installedVersionName,
                                        )
                                        item.copy(app = app, actionKind = actionKind(app, code))
                                    }
                                },
                            )
                        },
                    )
                }
            }
        }
    }

    fun selectRanking(value: GameRanking) {
        if (_ranking.value == value && loadedRanking == value) return
        _ranking.update { value }
        load()
    }

    fun refresh() = load()

    fun ensureLoaded() {
        if (loadedRanking == _ranking.value && _uiState.value.sections.isNotEmpty()) return
        load()
    }

    private fun load() {
        loadJob?.cancel()
        val ranking = _ranking.value
        _uiState.update { it.copy(loading = true) }
        loadJob = viewModelScope.launch {
            val sections = rankingSources.map { source ->
                async {
                    runCatching {
                        sources.categoryApps(
                            source = source,
                            category = top.app.market.domain.model.market.AppCategory.GAMES,
                            ranking = ranking,
                        ).items
                    }.fold(
                        onSuccess = { apps -> RankingSection(source, resolveItems(apps), failed = false) },
                        onFailure = { RankingSection(source, emptyList(), failed = true) },
                    )
                }
            }.awaitAll()
            if (_ranking.value != ranking) return@launch
            loadedRanking = ranking
            _uiState.value = RankingUiState(loading = false, sections = sections)
        }
    }

    private suspend fun resolveItems(apps: List<MarketAppInfo>): List<SearchResultItem> {
        if (apps.isEmpty()) return emptyList()
        val installed = runCatching {
            packages.installedVersionCodes(apps.map { it.packageName })
        }.getOrDefault(emptyMap())
        return apps.map { app ->
            val code = installed[app.packageName] ?: 0L
            val resolved = app.copy(installedVersionCode = code)
            SearchResultItem(resolved, actionKind(resolved, code))
        }
    }

    private fun actionKind(app: MarketAppInfo, installedVersionCode: Long): AppActionKind =
        if (app.isReservation()) AppActionKind.RESERVE
        else if (installedVersionCode > 0L && app.isDownloadBlocked()) AppActionKind.OPEN
        else resolveActionKind(installedVersionCode, app.versionCode)

    fun onAction(item: SearchResultItem) {
        when (item.actionKind) {
            AppActionKind.RESERVE -> Unit
            AppActionKind.OPEN -> {
                val app = item.app
                val opened = if (app.source.capabilities.prefersOpenLinkLaunch) {
                    packages.openLink(app.openLink) || packages.openApp(app.packageName)
                } else {
                    packages.openApp(app.packageName) || packages.openLink(app.openLink)
                }
                if (!opened) uiPlatform.showToast(app.displayName)
            }
            else -> download(item.app, item.actionKind == AppActionKind.UPDATE)
        }
    }

    fun download(app: MarketAppInfo, update: Boolean = false) {
        if (app.isDownloadBlocked()) return
        if (!pendingDownloads.add(app.packageName)) return
        viewModelScope.launch {
            try {
                runCatchingCancellable {
                    if (update) sources.downloadUpdateMeta(app.source, app)
                    else sources.downloadMeta(app.source, app)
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
}
