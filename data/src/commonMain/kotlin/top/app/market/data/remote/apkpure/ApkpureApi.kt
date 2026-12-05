package top.app.market.data.remote.apkpure

import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import top.app.market.domain.exception.MarketException
import top.app.market.domain.model.download.DownloadMeta
import top.app.market.domain.model.download.DownloadPart
import top.app.market.domain.model.installed.InstalledPackage
import top.app.market.domain.model.market.AppDetail
import top.app.market.domain.model.market.AppScreenshot
import top.app.market.domain.model.market.AppSource
import top.app.market.domain.model.market.MarketAppInfo
import top.app.market.domain.model.market.ScreenshotOrientation
import top.app.market.domain.model.market.SearchPage

private const val SearchUrl = "https://apkpure.net/api/v1/search_suggestion_new"
private const val TapiBase = "https://tapi.pureapk.com/v3"
private const val BrowserAgent =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/146.0.0.0 Safari/537.36"
private const val AppAgent =
    "Dalvik/2.1.0 (Linux; U; Android 13; Pixel 5 Build/TQ3A.230901.001); APKPure/3.20.34 (Aegon)"
private const val UpdateParallelism = 4

/**
 * APKPure：搜索 + 详情 + 版本 + 下载，全部走无需登录的公开端点。
 *
 * 实测（2026-12-05 沙箱）：
 * - 搜索 `GET apkpure.net/api/v1/search_suggestion_new?key={q}&limit=20&type=net`
 *   返回 200，JSON 数组，含标题/包名/图标/开发者/版本/大小/`isInterveneUrl`（推广
 *   标记）；无包名的条目是纯文本联想词，直接丢弃。没有分页，page > 0 返回空页。
 *   注意：`apkpure.com/search` 网页会被 Cloudflare 挑战页拦截，不要用网页解析。
 * - 详情/版本 `GET tapi.pureapk.com/v3/get_app_detail?hl=en&package_name={pkg}` 与
 *   `get_app_his_version?package_name={pkg}&hl=en`，需带 `Ual-Access-Businessid:
 *   projecta` 与 `Ual-Access-ProjectA: {"device_info":{"os_ver":"34"}}` 请求头，
 *   否则回 400；`retcode=0` 时 `version_list`/`app_detail.asset` 给出直链
 *   （data.winudf.com）。`tapi.pureapk.com/v3/search` 不存在（400/404），不要猜。
 * - 缺口：同一最新版本常只有 XAPK 包（微信 8.0.80 只有 XAPK），本应用安装器不
 *   支持 XAPK 解包，这类应用在搜索结果里标 `downloadBlockReason`、下载时抛错。
 */
internal class ApkpureApi(
    private val client: HttpClient,
) {
    /** 联想接口没有分页；limit=20，实际常回 7 条左右。 */
    suspend fun search(keyword: String, page: Int): SearchPage {
        val query = keyword.trim()
        if (query.isEmpty() || page > 0) return SearchPage(emptyList(), hasMore = false)
        val response = client.get("$SearchUrl?key=${query.encodeURLParameter()}&limit=20&type=net") {
            header(HttpHeaders.UserAgent, BrowserAgent)
            header(HttpHeaders.Accept, "application/json, text/javascript, */*; q=0.01")
            header("X-Requested-With", "XMLHttpRequest")
            header(HttpHeaders.Referrer, "https://apkpure.net/")
        }
        if (!response.status.isSuccess()) throw MarketException("APKPure 搜索失败：HTTP ${response.status.value}")
        return SearchPage(items = parseApkpureSearch(response.bodyAsText()), hasMore = false)
    }

    suspend fun appDetail(packageName: String): AppDetail {
        val detail = lookup(packageName) ?: throw MarketException("APKPure 未收录该应用：$packageName")
        val info = detail.info
        return AppDetail(
            app = info,
            brief = detail.brief,
            introduction = detail.description.ifBlank { detail.brief },
            changeLog = detail.changeLog,
            category = info.category,
            ageClassification = "",
            downloadCount = info.downloadCount,
            registrationNum = "",
            updateTime = detail.updateTimeMillis,
            privacyUrl = "",
            screenshots = detail.screenshots.map {
                AppScreenshot(url = it, orientation = ScreenshotOrientation.PORTRAIT)
            },
            commentCount = detail.commentCount,
            comments = emptyList(),
            sameDeveloperApps = emptyList(),
        )
    }

    /**
     * 取最新版本的 APK 变体直链；同一版本多个变体时优先 arm64-v8a，再取通用包。
     * 最新版本只有 XAPK 时抛错（搜索结果里已提前标 downloadBlockReason）。
     */
    suspend fun downloadMeta(app: MarketAppInfo): DownloadMeta {
        val versions = hisVersions(app.packageName)
        val latest = versions.firstOrNull()?.info?.versionName
            ?: throw MarketException("APKPure 未收录该应用：${app.packageName}")
        val sameVersion = versions.filter { it.info.versionName == latest }
        val apkVariants = sameVersion.filter { it.assetType == "APK" }
        val apk = apkVariants.firstOrNull { "arm64-v8a" in it.nativeCode }
            ?: apkVariants.firstOrNull { it.nativeCode.any { code -> code == "universal" || code == "unlimited" } }
            ?: apkVariants.firstOrNull()
            ?: throw MarketException("APKPure 仅提供 XAPK 安装包，暂不支持安装")
        val info = apk.info
        return DownloadMeta(
            appId = info.appId,
            packageName = info.packageName,
            displayName = info.displayName,
            versionName = info.versionName,
            versionCode = info.versionCode,
            url = apk.downloadUrl,
            size = apk.size,
            parts = listOf(
                DownloadPart("", "base", apk.downloadUrl, apk.size, apk.sha1),
            ),
            icon = info.icon,
            changeLog = apk.whatsNew,
            source = AppSource.APKPURE,
        )
    }

    /** 逐个查询已装应用；APKPure 不提供签名信息，不做签名比对。 */
    suspend fun checkUpdates(installed: List<InstalledPackage>): List<MarketAppInfo> {
        val candidates = installed.filter { it.versionCode > 0 && it.packageName.isNotBlank() }
        val permits = Semaphore(UpdateParallelism)
        return coroutineScope {
            candidates.map { local ->
                async {
                    val remote = runCatching { permits.withPermit { lookup(local.packageName) } }.getOrNull()
                    remote?.info?.takeIf { it.versionCode > local.versionCode }
                }
            }.awaitAll().filterNotNull()
        }
    }

    private suspend fun lookup(packageName: String): ApkpureDetail? {
        val response = client.get("$TapiBase/get_app_detail?hl=en&package_name=${packageName.encodeURLParameter()}") {
            tapiHeaders()
        }
        if (!response.status.isSuccess()) throw MarketException("APKPure 详情失败：HTTP ${response.status.value}")
        return parseApkpureDetail(response.bodyAsText())
    }

    private suspend fun hisVersions(packageName: String): List<ApkpureVersion> {
        val response = client.get("$TapiBase/get_app_his_version?package_name=${packageName.encodeURLParameter()}&hl=en") {
            tapiHeaders()
        }
        if (!response.status.isSuccess()) throw MarketException("APKPure 版本失败：HTTP ${response.status.value}")
        return parseApkpureVersions(response.bodyAsText())
    }

    private fun HttpRequestBuilder.tapiHeaders() {
        header(HttpHeaders.UserAgent, AppAgent)
        header("Ual-Access-Businessid", "projecta")
        header("Ual-Access-ProjectA", """{"device_info":{"os_ver":"34"}}""")
    }
}
