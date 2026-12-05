package top.app.market.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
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

class AppUpdateRepositoryImpl(
    private val client: HttpClient,
    private val json: Json,
) : AppUpdateRepository {

    /**
     * 查本应用（Yousj Market）的新版本。返回 null 只代表“没有更新”，不代表
     * “检查失败”：网络/服务端异常直接抛给调用方（AppUpdateViewModel 在手动
     * 检查时以 CheckFailed 事件上报），不能再像以前那样一律吞成 null——否则
     * 断网时手动检查也会谎报“已是最新版本”。
     */
    override suspend fun checkForUpdate(currentVersionName: String): AppReleaseInfo? = withContext(Dispatchers.IO) {
        val response = client.get(GITHUB_API_URL) {
            header("Accept", "application/vnd.github+json")
            header("User-Agent", "YousjMarket-App")
        }
        if (!response.status.isSuccess()) {
            // 仓库还没有任何 Release 时 GitHub 回 404，这才算“没有更新”。
            if (response.status.value == 404) return@withContext null
            throw IllegalStateException("GitHub releases request failed: HTTP ${response.status.value}")
        }
        val bodyText = response.bodyAsText()
        val releaseDto = json.decodeFromString<GitHubReleaseDto>(bodyText)

        val tagName = releaseDto.tagName.orEmpty()
        val cleanRemoteVersion = tagName.trimStart('v', 'V')
        val cleanLocalVersion = currentVersionName.trimStart('v', 'V')

        if (cleanRemoteVersion.isBlank() || !isNewerVersion(cleanRemoteVersion, cleanLocalVersion)) {
            return@withContext null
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

        val mirrorDownloadUrl = if (apkUrl.startsWith("http://") || apkUrl.startsWith("https://")) {
            "$MIRROR_PREFIX$apkUrl"
        } else {
            apkUrl
        }

        AppReleaseInfo(
            versionName = cleanRemoteVersion,
            releaseNotes = releaseDto.body.orEmpty(),
            downloadUrl = apkUrl,
            mirrorDownloadUrl = mirrorDownloadUrl,
            htmlUrl = htmlUrl,
        )
    }

    companion object {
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
