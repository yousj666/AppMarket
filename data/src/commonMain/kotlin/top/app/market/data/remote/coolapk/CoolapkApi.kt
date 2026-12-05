package top.app.market.data.remote.coolapk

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

private const val ApiBase = "https://api.coolapk.com"
private const val UserAgent =
    "Dalvik/2.1.0 (Linux; U; Android 9; MI 8 SE MIUI/9.5.9) (#Build; Xiaomi; MI 8 SE; PKQ1.181121.001; 9) +CoolMarket/12.4.2-2208241-universal"
private const val UpdateParallelism = 4

/**
 * 酷安 v6 接口（非官方公开 API，逆向自官方客户端；算法见 [CoolapkToken]）。
 *
 * 实测（2026-12-05 沙箱）：
 * - 搜索 `GET /v6/search?type=apk&searchValue={q}&page={1-based}&showAnonymous=-1`
 *   返回 200，data 为扁平应用实体数组；无结果时 data 为 `[]`。
 *   注意 type 必须是 `apk`：`type=app` 只返回话题/数码/动态卡片，没有应用。
 * - 详情 `GET /v6/apk/detail?id={package}` 返回 200，含 apkfile 直链、
 *   评分、下载量、截图、更新日志。
 * - 每次请求重新生成 V2 token（bcrypt，见 [CoolapkBcrypt]），设备码随机生成。
 * - 服务端用 567 挑战页拦截 token/版本不匹配的请求：V2 token 必须配
 *   12.4.2 / 2208241 客户端头；V3 token 需从官方 APK 提取 libauth blob，
 *   未采用。
 */
internal class CoolapkApi(
    private val client: HttpClient,
) {
    /** 仓库层页码 0 起；酷安接口页码 1 起。 */
    suspend fun search(keyword: String, page: Int): SearchPage {
        val query = keyword.trim()
        if (query.isEmpty()) return SearchPage(emptyList(), hasMore = false)
        val (deviceCode, token) = CoolapkToken.generate()
        val response = client.get(
            "$ApiBase/v6/search?type=apk&searchValue=${query.encodeURLParameter()}" +
                "&page=${page + 1}&showAnonymous=-1",
        ) { coolapkHeaders(deviceCode, token) }
        if (!response.status.isSuccess()) throw MarketException("酷安搜索失败：HTTP ${response.status.value}")
        val items = parseCoolapkSearch(response.bodyAsText())
        return SearchPage(items = items, hasMore = items.isNotEmpty())
    }

    suspend fun appDetail(packageName: String): AppDetail {
        val detail = lookup(packageName) ?: throw MarketException("酷安未收录该应用：$packageName")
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
            privacyUrl = detail.privacyUrl,
            screenshots = detail.screenshots.map {
                AppScreenshot(url = it, orientation = ScreenshotOrientation.PORTRAIT)
            },
            commentCount = 0L,
            comments = emptyList(),
            sameDeveloperApps = emptyList(),
        )
    }

    suspend fun downloadMeta(app: MarketAppInfo): DownloadMeta {
        val detail = lookup(app.packageName) ?: throw MarketException("酷安未收录该应用：${app.packageName}")
        if (detail.downloadUrl.isBlank()) throw MarketException("酷安暂不提供该应用的下载")
        val info = detail.info
        return DownloadMeta(
            appId = info.appId,
            packageName = info.packageName,
            displayName = info.displayName,
            versionName = info.versionName,
            versionCode = info.versionCode,
            url = detail.downloadUrl,
            size = info.apkSize,
            parts = listOf(
                DownloadPart("", "base", detail.downloadUrl, info.apkSize, detail.apkMd5),
            ),
            icon = info.icon,
            changeLog = info.changeLog,
            source = AppSource.COOLAPK,
        )
    }

    /** 逐个查询已装应用；酷安只给签名 MD5，与本机 SHA-256 对不上，不做签名比对。 */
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

    private suspend fun lookup(packageName: String): CoolapkDetail? {
        val (deviceCode, token) = CoolapkToken.generate()
        val response = client.get("$ApiBase/v6/apk/detail?id=${packageName.encodeURLParameter()}") {
            coolapkHeaders(deviceCode, token)
        }
        if (!response.status.isSuccess()) throw MarketException("酷安详情失败：HTTP ${response.status.value}")
        return parseCoolapkDetail(packageName, response.bodyAsText())
    }

    private fun HttpRequestBuilder.coolapkHeaders(
        deviceCode: String,
        token: String,
    ) {
        header(HttpHeaders.UserAgent, UserAgent)
        header("X-Sdk-Int", "30")
        header("X-Sdk-Locale", "zh-CN")
        header("X-App-Mode", "universal")
        header("X-App-Channel", "coolapk")
        header("X-App-Id", "com.coolapk.market")
        header("X-App-Device", deviceCode)
        header("X-App-Version", CoolapkToken.ClientVersion)
        header("X-App-Code", CoolapkToken.ClientCode.toString())
        header("X-Api-Version", "12")
        header("X-Api-Supported", CoolapkToken.ClientCode.toString())
        header("X-Dark-Mode", "0")
        header("X-Requested-With", "XMLHttpRequest")
        header("X-App-Token", token)
    }
}
