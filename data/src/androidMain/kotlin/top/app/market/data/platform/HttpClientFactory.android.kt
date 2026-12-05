package top.app.market.data.platform

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.net.Proxy
import java.net.ProxySelector

/**
 * 代理分流（用户亲订：只有国外源走代理，国内源直连，不然国内加载太慢）。
 * Android 统一用平台 TLS 的 OkHttp 引擎。
 *
 * - 国外源（Google Play、GitHub、APKPure）→ [createProxiedHttpClient]
 * - 国内源（小米、华为、OPPO、vivo、酷安、TapTap、应用宝等）→ [createDirectHttpClient]
 */

/**
 * 国外源：读系统代理设置（ProxySelector.getDefault()，即用户手机上已开的代理）。
 * OkHttp 走 HTTP 代理时目标 host 由代理侧解析，不在本地自己解析直连。
 */
fun createProxiedHttpClient(): HttpClient = HttpClient(OkHttp) {
    installSharedHttp()
    engine {
        config {
            proxySelector(ProxySelector.getDefault())
        }
    }
}

/** 国内源：强制直连，不走任何代理。 */
fun createDirectHttpClient(): HttpClient = HttpClient(OkHttp) {
    installSharedHttp()
    engine {
        config {
            proxy(Proxy.NO_PROXY)
        }
    }
}
