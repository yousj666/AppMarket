package top.app.market.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import top.app.market.data.platform.debugLog
import top.app.market.data.remote.googleplay.GooglePlayApi
import top.app.market.domain.exception.MarketException
import top.app.market.domain.model.download.DownloadMeta
import top.app.market.domain.model.market.AppDetail
import top.app.market.domain.model.market.MarketAppInfo
import top.app.market.domain.model.market.SearchPage
import top.app.market.domain.repository.GooglePlayRepository
import top.app.market.domain.repository.InstalledPackagesRepository

/**
 * Google Play 仓库：搜索失败时上抛（由搜索页按源隔离、点名失败来源并给重试），
 * 不再静默降级为空——否则搜索页分不清“Play 没结果”还是“Play 挂了”，
 * 用户搜境外应用（只有 Play / APKPure 有）时只会看到一片空白。
 * 搜索加 8 秒超时：国内直连 Play 会挂到共享客户端的 60 秒超时，一个慢源
 * 就会把整屏搜索拖住；8 秒不到就按失败记，其他源继续出结果。
 * 更新检查仍降级为空（更新页有自己的失败处理，不在这里抛错）。
 * 详情与下载是用户明确点下的操作，失败继续上抛、由 UI 提示。
 */
internal class GooglePlayRepositoryImpl(
    private val api: GooglePlayApi,
    private val installedPackages: InstalledPackagesRepository,
) : GooglePlayRepository {
    override suspend fun search(keyword: String, page: Int): SearchPage = withContext(Dispatchers.Default) {
        try {
            withTimeout(PLAY_SEARCH_TIMEOUT_MS) { api.search(keyword, page) }
        } catch (e: TimeoutCancellationException) {
            debugLog("GooglePlay") { "search timed out after ${PLAY_SEARCH_TIMEOUT_MS}ms" }
            throw MarketException("Google Play 搜索超时")
        }
    }

    override suspend fun appDetail(packageName: String): AppDetail = withContext(Dispatchers.Default) {
        api.appDetail(packageName)
    }

    override suspend fun downloadMeta(app: MarketAppInfo): DownloadMeta = withContext(Dispatchers.Default) {
        api.downloadMeta(app)
    }

    override suspend fun checkUpdates(): List<MarketAppInfo> = withContext(Dispatchers.Default) {
        runCatching { api.checkUpdates(installedPackages.installed()) }
            .onFailure { debugLog("GooglePlay") { "checkUpdates failed, degrading to empty: $it" } }
            .getOrDefault(emptyList())
    }

    companion object {
        /** Play 搜索单次超时：超过即按失败记，不等共享客户端的 60 秒超时拖住整屏。 */
        private const val PLAY_SEARCH_TIMEOUT_MS = 8_000L
    }
}
