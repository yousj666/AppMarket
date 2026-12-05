package top.app.market.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.app.market.data.remote.apkpure.ApkpureApi
import top.app.market.domain.model.download.DownloadMeta
import top.app.market.domain.model.market.AppDetail
import top.app.market.domain.model.market.MarketAppInfo
import top.app.market.domain.model.market.SearchPage
import top.app.market.domain.repository.ApkpureRepository
import top.app.market.domain.repository.InstalledPackagesRepository
import top.app.market.domain.repository.UpdatePreferencesRepository

internal class ApkpureRepositoryImpl(
    private val api: ApkpureApi,
    private val installedPackages: InstalledPackagesRepository,
    private val updatePreferences: UpdatePreferencesRepository,
) : ApkpureRepository {
    override suspend fun search(keyword: String, page: Int): SearchPage = withContext(Dispatchers.Default) {
        val result = api.search(keyword, page)
        val filtered = if (updatePreferences.currentRemoveSearchAds()) {
            result.items.filterNot(MarketAppInfo::isAd)
        } else {
            result.items
        }
        result.copy(items = filtered.distinctBy { it.packageName.lowercase() })
    }

    override suspend fun appDetail(packageName: String): AppDetail = withContext(Dispatchers.Default) {
        api.appDetail(packageName)
    }

    override suspend fun downloadMeta(app: MarketAppInfo): DownloadMeta = withContext(Dispatchers.Default) {
        api.downloadMeta(app)
    }

    override suspend fun checkUpdates(): List<MarketAppInfo> = withContext(Dispatchers.Default) {
        api.checkUpdates(installedPackages.installed())
    }
}
