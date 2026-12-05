package top.app.market.data.install.network

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.cookies.AcceptAllCookiesStorage
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.http.Url
import java.net.Proxy
import java.net.ProxySelector

/**
 * 安装包下载客户端：按下载地址的 host 分流（用户亲订：只有国外源走代理，
 * 国内源直连，不然国内加载太慢）。
 *
 * - 国外 host（Google Play、GitHub Release、APKPure 及其 CDN）→ 系统代理客户端
 * - 国内 host（小米、华为、OPPO、vivo、酷安、TapTap、应用宝等）→ 直连客户端
 *
 * 两个客户端除代理外配置完全相同（Android 平台 TLS 的 OkHttp 引擎）。
 */
internal class InstallHttpClient {
    private val proxyClient: HttpClient = HttpClient(OkHttp) {
        installDownloadHttp()
        engine {
            config {
                proxySelector(ProxySelector.getDefault())
            }
        }
    }

    private val directClient: HttpClient = HttpClient(OkHttp) {
        installDownloadHttp()
        engine {
            config {
                proxy(Proxy.NO_PROXY)
            }
        }
    }

    /** 兼容旧调用：默认直连。 */
    val client: HttpClient get() = directClient

    /** 按下载地址的 host 选客户端：国外 host 走系统代理，国内 host 直连。 */
    fun clientFor(url: String): HttpClient =
        if (isForeignDownloadHost(url)) proxyClient else directClient

    private fun HttpClientConfig<*>.installDownloadHttp() {
        expectSuccess = false
        install(HttpCookies) {
            storage = AcceptAllCookiesStorage()
        }
        install(HttpTimeout) {
            requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
            connectTimeoutMillis = 20_000L
            socketTimeoutMillis = 60_000L
        }
        install(HttpRequestRetry) {
            retryOnExceptionOrServerErrors(maxRetries = 3)
            exponentialDelay(base = 2.0, maxDelayMs = 8_000)
        }
    }

    companion object {
        /** 国外下载 host 后缀：命中即走代理；其余一律直连。 */
        private val FOREIGN_HOST_SUFFIXES = listOf(
            "google.com",
            "googleapis.com",
            "googleusercontent.com",
            "github.com",
            "githubusercontent.com",
            "github.io",
            "apkpure.net",
            "apkpure.com",
            "pureapk.com",
            "winudf.com",
            "gh-proxy.com",
        )

        internal fun isForeignDownloadHost(url: String): Boolean {
            val host = runCatching { Url(url).host }.getOrNull()?.lowercase() ?: return false
            return FOREIGN_HOST_SUFFIXES.any { suffix -> host == suffix || host.endsWith(".$suffix") }
        }
    }
}
