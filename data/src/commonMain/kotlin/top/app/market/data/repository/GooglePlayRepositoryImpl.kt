package top.app.market.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.app.market.data.platform.debugLog
import top.app.market.data.remote.googleplay.GooglePlayApi
import top.app.market.domain.model.download.DownloadMeta
import top.app.market.domain.model.market.AppDetail
import top.app.market.domain.model.market.MarketAppInfo
import top.app.market.domain.model.market.SearchPage
import top.app.market.domain.repository.GooglePlayRepository
import top.app.market.domain.repository.InstalledPackagesRepository

/**
 * Google Play 仓库：搜索与更新检查失败时降级为空结果，绝不拖垮整次多源搜索
 * （搜索页已按源隔离失败、任一源成功即出结果；单选 Play 源时也只显示无结果，
 * 而不在 UI 抛错）。详情与下载是用户明确点下的操作，失败继续上抛、由 UI 提示。
 */
internal class GooglePlayRepositoryImpl(
    private val api: GooglePlayApi,
    private val installedPackages: InstalledPackagesRepository,
) : GooglePlayRepository {
    override suspend fun search(keyword: String, page: Int): SearchPage = withContext(Dispatchers.Default) {
        runCatching { api.search(keyword, page) }
            .onFailure { debugLog("GooglePlay") { "search failed, degrading to empty: $it" } }
            .getOrDefault(SearchPage(emptyList(), hasMore = false))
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
}
