package top.app.market.data.platform

import io.ktor.client.HttpClient

/**
 * Desktop 不走手机代理：分流只在 Android 生效，两个都返回默认 CIO 客户端，行为不变。
 */
fun createProxiedHttpClient(): HttpClient = createHttpClient()

fun createDirectHttpClient(): HttpClient = createHttpClient()
