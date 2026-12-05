package top.app.market.data.remote.googleplay

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import top.app.market.domain.exception.MarketException
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

internal data class GooglePlayConfig(
    val dispenserUrl: String = "https://auroraoss.com/api/auth",
    val language: String = "zh-CN",
    /** Play fdfe 请求之间的最小间隔：发放器是公共共享服务，最怕突发并发。 */
    val minRequestIntervalMs: Long = 1_200L,
    /** 同关键词搜索结果缓存有效期。 */
    val searchCacheTtl: kotlin.time.Duration = 5.minutes,
    /** fdfe 单次调用的最大尝试次数（含首次）。 */
    val maxAttempts: Int = 4,
    /** 指数退避基数；第 n 次重试约 base * 2^n（另加抖动）。 */
    val baseBackoffMs: Long = 1_500L,
    val maxBackoffMs: Long = 30_000L,
    /** 同一会话连续失败这么多次后，下次取会话强制换发放器账号。 */
    val maxSessionFailures: Int = 3,
)

/** Retry-After（秒）优先，否则指数退避 + 抖动，总等待不超过 [maxMs]。 */
internal fun retryDelayMillis(retryAfter: String?, attempt: Int, baseMs: Long, maxMs: Long): Long {
    val fromHeader = retryAfter?.trim()?.toLongOrNull()?.takeIf { it >= 0 }?.let { it * 1_000L }
    if (fromHeader != null) return minOf(fromHeader, maxMs) + Random.nextLong(0L, 500L)
    val backoff = baseMs * (1L shl attempt.coerceIn(0, 10))
    return minOf(backoff + Random.nextLong(0L, 500L), maxMs)
}

internal class GooglePlaySession(
    val authToken: String,
    val gsfId: String,
    val dfeCookie: String,
    val deviceConfigToken: String,
    val checkInConsistencyToken: String,
)

/**
 * 向令牌发放服务换取匿名会话，内存缓存；令牌失效时由调用方强制刷新。
 * 发放器是公共共享服务：429 同样退避重试；同一会话连续失败多次后自动换号，
 * 避免一个被限流的共享账号拖死后续所有请求。
 */
internal class GooglePlaySessionProvider(
    private val client: HttpClient,
    private val config: GooglePlayConfig,
) {
    private val mutex = Mutex()
    private var cached: GooglePlaySession? = null
    private var cachedAt = Clock.System.now()
    private var consecutiveFailures = 0

    suspend fun get(forceRefresh: Boolean = false): GooglePlaySession = mutex.withLock {
        val current = cached
        val stale = consecutiveFailures >= config.maxSessionFailures
        if (!forceRefresh && !stale && current != null && Clock.System.now() - cachedAt < SessionTtl) return current
        fetch().also {
            cached = it
            cachedAt = Clock.System.now()
            consecutiveFailures = 0
        }
    }

    /** 一次 Play 请求成功：失败计数清零，会话继续用。 */
    suspend fun noteSuccess() = mutex.withLock { consecutiveFailures = 0 }

    /** 一次 Play 请求失败（401/429/传输错误）：计数，满阈值后下次自动换号。 */
    suspend fun noteFailure() = mutex.withLock { consecutiveFailures++ }

    /** 丢弃当前会话，下次取会话时重新向发放器换号。 */
    suspend fun invalidate() = mutex.withLock {
        cached = null
        consecutiveFailures = 0
    }

    private suspend fun fetch(): GooglePlaySession {
        val body = buildJsonObject {
            GooglePlayDevice.properties.forEach { (key, value) -> put(key, value) }
        }.toString()
        var attempt = 0
        while (true) {
            val response = client.post(config.dispenserUrl) {
                header(HttpHeaders.UserAgent, DispenserUserAgent)
                header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                setBody(body)
            }
            val text = response.bodyAsText()
            if (response.status == HttpStatusCode.TooManyRequests && attempt < DispenserMaxAttempts - 1) {
                delay(
                    retryDelayMillis(
                        response.headers[HttpHeaders.RetryAfter],
                        attempt,
                        config.baseBackoffMs,
                        config.maxBackoffMs,
                    ),
                )
                attempt++
                continue
            }
            if (!response.status.isSuccess()) {
                throw MarketException("Google Play 令牌发放服务不可用（HTTP ${response.status.value}）")
            }
            val json = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
                ?: throw MarketException("Google Play 令牌发放服务返回了无法解析的内容")
            val token = json.string("authToken")
            val gsfId = json.string("gsfId")
            if (token.isBlank() || gsfId.isBlank()) {
                throw MarketException("Google Play 令牌发放服务未签发会话")
            }
            return GooglePlaySession(
                authToken = token,
                gsfId = gsfId,
                dfeCookie = json.string("dfeCookie"),
                deviceConfigToken = json.string("deviceConfigToken"),
                checkInConsistencyToken = json.string("deviceCheckInConsistencyToken"),
            )
        }
    }

    private fun JsonObject.string(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private companion object {
        val SessionTtl = 6.hours
        const val DispenserUserAgent = "com.aurora.store-4.8.4-76"
        const val DispenserMaxAttempts = 3
    }
}
