package top.app.market.data.remote.coolapk

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import top.app.market.domain.exception.MarketException
import top.app.market.domain.model.market.AppSource
import top.app.market.domain.model.market.MarketAppInfo

private val json = Json { ignoreUnknownKeys = true }
private val SizePattern = Regex("""^([\d.]+)\s*([KMGT])B?$""")

internal class CoolapkDetail(
    val info: MarketAppInfo,
    val coolapkId: Long,
    val brief: String,
    val description: String,
    val changeLog: String,
    val updateTimeMillis: Long,
    val screenshots: List<String>,
    val privacyUrl: String,
    /** 直接下载地址（apkfile / officialfile / realfile / thirdfile 依次回退），空串表示暂不提供下载。 */
    val downloadUrl: String,
    val apkMd5: String,
)

/** `GET /v6/search?type=apk` 返回扁平的应用实体数组。 */
internal fun parseCoolapkSearch(body: String): List<MarketAppInfo> {
    val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        ?: throw MarketException("酷安搜索解析失败")
    val data = root["data"] as? JsonArray ?: return emptyList()
    val seen = HashSet<String>()
    return data.filterIsInstance<JsonObject>()
        .mapNotNull(::coolapkApp)
        .filter { seen.add(it.packageName.lowercase()) }
}

/** `GET /v6/apk/detail` 返回单个应用对象；未收录时 data 为 null。 */
internal fun parseCoolapkDetail(packageName: String, body: String): CoolapkDetail? {
    val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        ?: throw MarketException("酷安详情解析失败")
    val data = root["data"] as? JsonObject ?: return null
    val info = coolapkApp(data) ?: return null
    val downloadUrl = listOf("apkfile", "officialfile", "realfile", "thirdfile")
        .firstNotNullOfOrNull { key -> data.text(key).takeIf { it.isNotBlank() } }
        .orEmpty()
    return CoolapkDetail(
        info = info,
        coolapkId = data.long("id"),
        brief = data.text("subtitle").ifBlank { data.text("apkDescription").lineSequence().firstOrNull().orEmpty() },
        description = data.text("apkDescription").ifBlank { data.text("introduce") },
        changeLog = data.text("changelog").trim(),
        updateTimeMillis = data.long("lastupdate") * 1000L,
        screenshots = data.list("screenList").orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            .filter { it.isNotBlank() },
        privacyUrl = data.text("privacy_url"),
        downloadUrl = downloadUrl,
        apkMd5 = data.text("apkmd5").lowercase(),
    )
}

private fun coolapkApp(obj: JsonObject): MarketAppInfo? {
    val pkg = obj.text("apkname").ifBlank { obj.text("packageName") }.ifBlank { return null }
    val sizeBytes = obj.long("apklength")
        .takeIf { it > 0L }
        ?: parseSize(obj.text("apksize"))
    return MarketAppInfo(
        appId = obj.long("id"),
        packageName = pkg,
        displayName = obj.text("title").ifBlank { pkg },
        publisherName = obj.text("developername"),
        versionName = obj.text("apkversionname").ifBlank { obj.text("version") },
        versionCode = obj.long("apkversioncode"),
        icon = httpsOf(obj.text("logo")),
        apkSize = sizeBytes,
        ratingScore = (obj.text("adminscore").toDoubleOrNull()
            ?: obj.text("score").toDoubleOrNull()
            ?: 0.0).coerceIn(0.0, 5.0),
        changeLog = obj.text("changelog").trim(),
        openLink = "https://www.coolapk.com/apk/$pkg",
        source = AppSource.COOLAPK,
        category = obj.text("catName"),
        downloadCount = obj.long("downnum"),
        // isbiz=1 是搜索结果里的付费推广位（实测：腾讯视频/爱奇艺置顶于优酷之前）；
        // iscps=1 为 CPS 联盟推广。两者都按推广标记处理。
        isAd = obj.text("isbiz") == "1" || obj.text("iscps") == "1",
        downloadBlockReason = "",
    )
}

/** "273.1M" / "39.8M" / "1.2G" 之类的展示尺寸转字节；解析失败返回 0。 */
internal fun parseSize(raw: String): Long {
    val match = SizePattern.find(raw.trim()) ?: return 0L
    val value = match.groupValues[1].toDoubleOrNull() ?: return 0L
    val multiplier = when (match.groupValues[2]) {
        "K" -> 1024L
        "M" -> 1024L * 1024L
        "G" -> 1024L * 1024L * 1024L
        else -> 1L
    }
    return (value * multiplier).toLong()
}

private fun httpsOf(url: String): String =
    if (url.startsWith("http://")) "https://" + url.substring(7) else url

private fun JsonObject.text(key: String): String = when (val v = this[key]) {
    is JsonPrimitive -> v.contentOrNull.orEmpty()
    else -> ""
}

private fun JsonObject.long(key: String): Long = text(key).toLongOrNull() ?: 0L

private fun JsonObject.list(key: String): JsonArray? = this[key] as? JsonArray
