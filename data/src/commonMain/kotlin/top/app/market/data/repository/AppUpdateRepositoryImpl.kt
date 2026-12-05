package top.app.market.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import top.app.market.data.platform.debugLog
import top.app.market.domain.model.update.AppReleaseInfo
import top.app.market.domain.repository.AppUpdateRepository

@Serializable
private data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String? = null,
    val body: String? = null,
    @SerialName("html_url") val htmlUrl: String? = null,
    val assets: List<GitHubAssetDto>? = null,
)

@Serializable
private data class GitHubAssetDto(
    val name: String? = null,
    @SerialName("browser_download_url") val browserDownloadUrl: String? = null,
)

/** yousj.cc 直达更新源的文件格式（部署在网站根目录 /market/version.json）。 */
@Serializable
private data class YousjVersionDto(
    val versionName: String? = null,
    val versionCode: Long? = null,
    val apkUrl: String? = null,
    val releaseNotes: String? = null,
    val htmlUrl: String? = null,
)

class AppUpdateRepositoryImpl(
    /** 直连客户端（国内源）：yousj.cc 的 version.json 走它，国内可达。 */
    private val directClient: HttpClient,
    /** 代理客户端（国外源）：GitHub API 走它，读用户手机上已开的系统代理。 */
    private val proxyClient: HttpClient,
    private val json: Json,
) : AppUpdateRepository {

    /**
     * 查本应用（Yousj Market）的新版本。返回 null 只代表“没有更新”，不代表
     * “检查失败”：网络/服务端异常直接抛给调用方（AppUpdateViewModel 在手动
     * 检查时以 CheckFailed 事件上报），不能再像以前那样一律吞成 null——否则
     * 断网时手动检查也会谎报“已是最新版本”。
     *
     * 顺序：先查 yousj.cc/version.json（直连，国内可达），失败重试一次；
     * 再回退 GitHub releases/latest（走代理）。两个源都失败才抛错，错误里
     * 写明各自的实际原因，不只说“检查网络”。
     */
    override suspend fun checkForUpdate(currentVersionName: String): AppReleaseInfo? = withContext(Dispatchers.IO) {
        val cleanLocalVersion = currentVersionName.trimStart('v', 'V')

        // 主源：yousj.cc。一次失败再重试一次（瞬断不该直接判死刑）。
        // 注意：withTimeout 的超时是 TimeoutCancellationException，要按失败走重试；
        // 而父协程取消是普通 CancellationException，必须原样抛出、不能吞掉。
        var yousjFailure: Throwable? = null
        var yousjRelease: AppReleaseInfo? = null
        var attempt = 0
        while (true) {
            try {
                yousjRelease = fetchYousjRelease(cleanLocalVersion)
                yousjFailure = null
                break
            } catch (e: CancellationException) {
                if (e !is TimeoutCancellationException) throw e
                yousjFailure = e
            } catch (e: Exception) {
                yousjFailure = e
            }
            if (++attempt > 1) break
            debugLog("AppUpdate") { "yousj.cc update source failed, retry once: $yousjFailure" }
            delay(YOUSJ_RETRY_DELAY_MS)
        }
        // yousj.cc 正常返回且明确“没有新版”时直接回 null，不必再去问 GitHub。
        if (yousjRelease != null || yousjFailure == null) return@withContext yousjRelease

        // 回退：GitHub API（走代理）。
        try {
            fetchGitHubRelease(cleanLocalVersion)
        } catch (e: CancellationException) {
            throw e
        } catch (githubError: Exception) {
            throw IllegalStateException(
                "检查更新失败：yousj.cc（${shortReason(yousjFailure)}），" +
                    "GitHub（${shortReason(githubError)}），请检查网络或稍后重试",
            )
        }
    }

    /** 查 yousj.cc/version.json；版本不新时返回 null（有效回答，不是失败）。 */
    private suspend fun fetchYousjRelease(cleanLocalVersion: String): AppReleaseInfo? {
        val bodyText = withTimeout(YOUSJ_TIMEOUT_MS) {
            val response = directClient.get(YOUSJ_VERSION_URL) {
                header("User-Agent", "YousjMarket-App")
            }
            if (!response.status.isSuccess()) {
                throw IllegalStateException("HTTP ${response.status.value}")
            }
            response.bodyAsText()
        }
        val dto = json.decodeFromString<YousjVersionDto>(bodyText)
        val remoteVersion = dto.versionName.orEmpty().trimStart('v', 'V')
        if (remoteVersion.isBlank() || !isNewerVersion(remoteVersion, cleanLocalVersion)) {
            return null
        }
        val apkUrl = dto.apkUrl.orEmpty()
        if (apkUrl.isBlank()) throw IllegalStateException("version.json 缺少 apkUrl")
        return AppReleaseInfo(
            versionName = remoteVersion,
            releaseNotes = dto.releaseNotes.orEmpty(),
            downloadUrl = apkUrl,
            mirrorDownloadUrl = mirrorOf(apkUrl),
            htmlUrl = dto.htmlUrl.orEmpty().ifBlank {
                "https://github.com/yousj666/yousj-market/releases/tag/v$remoteVersion"
            },
        )
    }

    /** 查 GitHub releases/latest；仓库还没有任何 Release 时回 404，算“没有更新”。 */
    private suspend fun fetchGitHubRelease(cleanLocalVersion: String): AppReleaseInfo? {
        val response = proxyClient.get(GITHUB_API_URL) {
            header("Accept", "application/vnd.github+json")
            header("User-Agent", "YousjMarket-App")
        }
        if (!response.status.isSuccess()) {
            if (response.status.value == 404) return null
            throw IllegalStateException("GitHub releases request failed: HTTP ${response.status.value}")
        }
        val bodyText = response.bodyAsText()
        val releaseDto = json.decodeFromString<GitHubReleaseDto>(bodyText)

        val tagName = releaseDto.tagName.orEmpty()
        val cleanRemoteVersion = tagName.trimStart('v', 'V')

        if (cleanRemoteVersion.isBlank() || !isNewerVersion(cleanRemoteVersion, cleanLocalVersion)) {
            return null
        }

        val htmlUrl = releaseDto.htmlUrl.orEmpty()
        var apkUrl = htmlUrl
        val assets = releaseDto.assets.orEmpty()
            .filter { asset ->
                val name = asset.name.orEmpty()
                name.endsWith(".apk", ignoreCase = true) &&
                    !asset.browserDownloadUrl.isNullOrBlank()
            }
        // CI 每个 Release 只传一个 APK；仍按优先级挑，避免以后多产物时
        // 拿到 debug 包或非 release 包：-release.apk 优先，其次第一个 APK。
        val apkAsset = assets.firstOrNull { asset ->
            asset.name.orEmpty().endsWith("-release.apk", ignoreCase = true)
        } ?: assets.firstOrNull { asset ->
            !asset.name.orEmpty().contains("debug", ignoreCase = true)
        } ?: assets.firstOrNull()
        apkAsset?.browserDownloadUrl?.let { apkUrl = it }

        return AppReleaseInfo(
            versionName = cleanRemoteVersion,
            releaseNotes = releaseDto.body.orEmpty(),
            downloadUrl = apkUrl,
            mirrorDownloadUrl = mirrorOf(apkUrl),
            htmlUrl = htmlUrl,
        )
    }

    /** 给报错用的短原因：异常信息去技术前缀、截断，避免 toast 里贴一整段堆栈味文字。 */
    private fun shortReason(error: Throwable?): String {
        val raw = error?.message.orEmpty().trim()
        if (raw.isBlank()) return error?.let { it::class.simpleName ?: "未知错误" } ?: "未知错误"
        val cleaned = raw
            .replace(Regex("^(java|kotlin|io\\.ktor)[\\w.$]*Exception:?\\s*"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return cleaned.take(60).ifBlank { "连接失败" }
    }

    private fun mirrorOf(apkUrl: String): String =
        if (apkUrl.startsWith("http://") || apkUrl.startsWith("https://")) {
            "$MIRROR_PREFIX$apkUrl"
        } else {
            apkUrl
        }

    companion object {
        // 主更新源：部署在 yousj.cc 网站根目录 /market/version.json（北京机），
        // 国内直达，不走 GitHub API。内容：versionName、versionCode、apkUrl、
        // releaseNotes、htmlUrl；每次发版后更新这个文件。
        private const val YOUSJ_VERSION_URL = "https://yousj.cc/market/version.json"
        private const val YOUSJ_TIMEOUT_MS = 10_000L
        private const val YOUSJ_RETRY_DELAY_MS = 500L

        // 自更新必须查本仓库的 Release，不能再查上游 HSSkyBoy/AppMarket——
        // 否则会把上游版当成新版推给 Yousj Market 用户（仓库 remote 与 CI 发版
        // 都在 yousj666/yousj-market）。
        private const val GITHUB_API_URL = "https://api.github.com/repos/yousj666/yousj-market/releases/latest"
        private const val MIRROR_PREFIX = "https://gh-proxy.com/"

        internal fun isNewerVersion(remote: String, local: String): Boolean {
            val remoteParts = remote.trimStart('v', 'V').split(".").mapNotNull { part ->
                part.takeWhile { it.isDigit() }.toIntOrNull()
            }
            val localParts = local.trimStart('v', 'V').split(".").mapNotNull { part ->
                part.takeWhile { it.isDigit() }.toIntOrNull()
            }
            val maxLength = maxOf(remoteParts.size, localParts.size)
            for (i in 0 until maxLength) {
                val r = remoteParts.getOrElse(i) { 0 }
                val l = localParts.getOrElse(i) { 0 }
                if (r > l) return true
                if (r < l) return false
            }
            return false
        }
    }
}
