package top.app.market.data.beta

import top.app.market.data.platform.debugLog
import top.app.market.data.remote.parseBetaRelease
import top.app.market.domain.model.beta.BetaRelease
import top.app.market.domain.model.download.DownloadMeta
import top.app.market.domain.model.market.AppSource
import top.app.market.domain.repository.BetaUpdateChecker
import top.app.market.domain.repository.DownloadRepository
import top.app.market.domain.repository.PackageRepository
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/**
 * Beta channel checker. Fetches the manifest from the in-app channel only.
 * Any failure (network, timeout, malformed JSON) returns null silently — never throws.
 * Beta builds are downloaded through the normal download manager and installed
 * through the normal install pipeline; GitHub Releases is not involved.
 */
internal class BetaUpdateCheckerImpl(
    private val client: HttpClient,
    private val packages: PackageRepository,
    private val downloads: DownloadRepository,
    private val scope: CoroutineScope,
) : BetaUpdateChecker {

    override suspend fun checkLatest(): BetaRelease? {
        val text = withTimeoutOrNull(FETCH_TIMEOUT) {
            runCatching {
                val response = client.get(BETA_MANIFEST_URL)
                if (!response.status.isSuccess()) return@runCatching null
                response.bodyAsText()
            }.getOrNull()
        } ?: return null
        return runCatching {
            // beta.json 同样用 org.json 手动解析：和 version.json 一样的 R8 坑，
            // kotlinx.serialization 的生成序列化器在 release 包上会被剥掉。
            val data = parseBetaRelease(text)
            val release = BetaRelease(
                versionCode = data.versionCode,
                versionName = data.versionName,
                downloadUrl = data.downloadUrl,
                changelog = data.changelog,
                size = data.size,
            )
            if (release.versionCode <= 0L || release.downloadUrl.isBlank()) null else release
        }.getOrElse {
            debugLog("BetaUpdateChecker") { "malformed beta manifest: $it" }
            null
        }
    }

    override suspend fun currentVersionCode(): Long =
        runCatching { packages.freshInstalledVersionCode(packages.selfPackageName) }.getOrNull() ?: 0L

    override fun download(release: BetaRelease) {
        scope.launch {
            runCatching {
                downloads.start(
                    DownloadMeta(
                        appId = 0L,
                        packageName = packages.selfPackageName,
                        displayName = "Yousj Market",
                        versionName = release.versionName,
                        versionCode = release.versionCode,
                        url = release.downloadUrl,
                        size = release.size,
                        changeLog = release.changelog,
                        source = AppSource.XIAOMI,
                    ),
                )
            }.onFailure {
                debugLog("BetaUpdateChecker") { "beta download failed to start: $it" }
            }
        }
    }

    companion object {
        const val BETA_MANIFEST_URL = "https://yousj.cc/yousj-market/beta.json"
        val FETCH_TIMEOUT = 15.seconds
    }
}
