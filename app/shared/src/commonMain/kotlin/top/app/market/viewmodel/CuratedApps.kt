package top.app.market.viewmodel

import top.app.market.domain.model.market.AppSource
import top.app.market.domain.model.market.MarketAppInfo

/**
 * 内置“精选应用”目录条目。
 *
 * Muse 不再是底栏专属入口，而是商店目录里的一个应用：搜索含 "muse"（大小写不敏感）
 * 时在 [SearchViewModel] 的合并处注入本条目，点它进正常的应用详情页，点安装走现有
 * 的正常下载→安装链路，不另起一套安装逻辑。
 *
 * 条目数据是真实上架条目，2026-12-05 沙箱实测核对（APKPure 搜索接口
 * `apkpure.net/api/v1/search_suggestion_new?key=Muse` 首条即是它；tapi
 * `get_app_detail` / `get_app_his_version` 均 retcode=0，最新版为 APK 而非 XAPK）：
 * "Muse from Meta"，包名 com.facebook.aura，开发者 Meta Platforms, Inc.。
 * 图标与外链均用 APKPure 返回的真实 URL。
 *
 * 只固定包名与来源，不固定下载地址：安装时 [SearchViewModel.download] /
 * [AppDetailViewModel.install] 经 APKPure `downloadMeta` 实时取最新版直链
 * （data.winudf.com，带时效签名），所以这里的版本号即使滞后也不会装到旧版；
 * 实时搜索成功时 [SearchViewModel] 的合并逻辑会用更高版本替换本条目的值、位置不动。
 * 若 APKPure 下架该应用，详情/下载会按现有链路正常报错，不会静默装错东西。
 */
internal fun curatedAppsFor(keyword: String): List<MarketAppInfo> {
    if (!keyword.contains("muse", ignoreCase = true)) return emptyList()
    return listOf(museApp)
}

/** 实测快照（2026-12-05）：19.0.0.18.147 / 1062401822，69,280,294 字节，APK。 */
private val museApp = MarketAppInfo(
    // 与 ApkpureParser 的 appId 口径一致（包名 hashCode），详情/下载只认包名。
    appId = "com.facebook.aura".hashCode().toLong(),
    packageName = "com.facebook.aura",
    displayName = "Muse from Meta",
    publisherName = "Meta Platforms, Inc.",
    versionName = "19.0.0.18.147",
    versionCode = 1062401822L,
    icon = "https://image-eo.winudf.com/v2/image1/Y29tLmZhY2Vib29rLmF1cmFfaWNvbl8xNzg5OTUzNDA4XzA1Ng/icon.png?w=100&fakeurl=1",
    apkSize = 69280294L,
    ratingScore = 5.0,
    openLink = "https://apkpure.net/muse-from-meta/com.facebook.aura",
    source = AppSource.APKPURE,
    category = "Productivity",
    downloadCount = 10000L,
)
