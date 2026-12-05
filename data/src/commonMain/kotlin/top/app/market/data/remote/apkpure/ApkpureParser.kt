package top.app.market.data.remote.apkpure

import kotlin.time.Instant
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
private val InstallTotalPattern = Regex("""^<?([\d.]+)\s*([KMB])?\+?$""")

internal class ApkpureDetail(
    val info: MarketAppInfo,
    val brief: String,
    val description: String,
    val changeLog: String,
    val updateTimeMillis: Long,
    val screenshots: List<String>,
    val commentCount: Long,
)

internal class ApkpureVersion(
    val info: MarketAppInfo,
    val downloadUrl: String,
    val size: Long,
    val sha1: String,
    val assetType: String,
    val whatsNew: String,
    /** 变体架构，如 ["arm64-v8a"]；通用包为 ["universal"]。 */
    val nativeCode: List<String>,
)

/**
 * 搜索联想接口返回的数组；只有带 packageName 的是应用，其余是纯文本联想词。
 * APKPure 评分是 10 分制，这里折半到与其他来源一致的 5 分制。
 */
internal fun parseApkpureSearch(body: String): List<MarketAppInfo> {
    val root = runCatching { json.parseToJsonElement(body) as? JsonArray }.getOrNull()
        ?: throw MarketException("APKPure 搜索解析失败")
    val seen = HashSet<String>()
    return root.filterIsInstance<JsonObject>().mapNotNull { obj ->
        val pkg = obj.text("packageName").ifBlank { return@mapNotNull null }
        val fileId = obj.text("fileId")
        MarketAppInfo(
            appId = pkg.hashCode().toLong(),
            packageName = pkg,
            displayName = obj.text("title").ifBlank { pkg },
            publisherName = obj.text("developer"),
            versionName = obj.text("version"),
            versionCode = obj.long("versionCode"),
            icon = obj.text("icon"),
            apkSize = obj.long("fileSize"),
            ratingScore = obj.text("score").toDoubleOrNull()?.div(2.0)?.coerceIn(0.0, 5.0) ?: 0.0,
            openLink = obj.text("fullUrl").ifBlank { "https://apkpure.net${obj.text("url")}" },
            source = AppSource.APKPURE,
            category = obj.array("tags").orEmpty()
                .filterIsInstance<JsonObject>().firstOrNull()?.text("name").orEmpty(),
            downloadCount = parseInstallTotal(obj.text("installTotal")),
            // fileId "b/XAPK/..." 表示该版本只有 XAPK 安装包，本应用安装器装不了
            downloadBlockReason = if (fileId.startsWith("b/XAPK/")) "APKPure 仅提供 XAPK 安装包，暂不支持安装" else "",
        )
    }.filter { seen.add(it.packageName.lowercase()) }
}

/** `get_app_detail`：retcode 非 0 或无 app_detail 表示未收录。 */
internal fun parseApkpureDetail(body: String): ApkpureDetail? {
    val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        ?: throw MarketException("APKPure 详情解析失败")
    if (root.text("retcode") != "0") return null
    val data = root.child("app_detail") ?: return null
    val pkg = data.text("package_name").ifBlank { return null }
    val asset = data.child("asset")
    val info = MarketAppInfo(
        appId = data.text("app_id").toLongOrNull() ?: pkg.hashCode().toLong(),
        packageName = pkg,
        displayName = data.text("title").ifBlank { pkg },
        publisherName = data.text("developer"),
        versionName = data.text("version_name"),
        versionCode = data.text("version_code").toLongOrNull() ?: 0L,
        icon = data.text("icon_url"),
        apkSize = asset?.text("size")?.toLongOrNull() ?: 0L,
        ratingScore = data.double("comment_score")?.div(2.0)?.coerceIn(0.0, 5.0) ?: 0.0,
        // 详情接口不给应用页 URL；包名搜索页一定能解析到该应用，用它作外链。
        openLink = "https://apkpure.net/search?q=$pkg",
        source = AppSource.APKPURE,
        category = data.text("category_name"),
        downloadCount = data.long("download_count"),
        downloadBlockReason = if (asset?.text("type") == "XAPK") "APKPure 仅提供 XAPK 安装包，暂不支持安装" else "",
    )
    return ApkpureDetail(
        info = info,
        brief = data.text("description_short"),
        description = data.text("description"),
        changeLog = data.text("whatsnew").trim(),
        updateTimeMillis = parseIsoTime(data.text("update_date")),
        screenshots = data.array("screenshots").orEmpty()
            .filterIsInstance<JsonObject>()
            .mapNotNull { it.child("original")?.text("url")?.takeIf { url -> url.isNotBlank() } },
        commentCount = data.long("comment_total"),
    )
}

/** `get_app_his_version`：按 version_name 分组，顺序即服务端的新旧顺序。 */
internal fun parseApkpureVersions(body: String): List<ApkpureVersion> {
    val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        ?: throw MarketException("APKPure 版本解析失败")
    if (root.text("retcode") != "0") throw MarketException("APKPure 版本查询失败")
    val list = root["version_list"] as? JsonArray ?: return emptyList()
    return list.filterIsInstance<JsonObject>().mapNotNull { obj ->
        val pkg = obj.text("package_name").ifBlank { return@mapNotNull null }
        val asset = obj.child("asset") ?: return@mapNotNull null
        val url = asset.text("url").ifBlank { return@mapNotNull null }
        val info = MarketAppInfo(
            appId = obj.text("app_id").toLongOrNull() ?: pkg.hashCode().toLong(),
            packageName = pkg,
            displayName = obj.text("title").ifBlank { pkg },
            publisherName = obj.text("developer"),
            versionName = obj.text("version_name"),
            versionCode = obj.text("version_code").toLongOrNull() ?: 0L,
            icon = obj.text("icon_url"),
            apkSize = asset.text("size").toLongOrNull() ?: 0L,
            ratingScore = obj.double("comment_score")?.div(2.0)?.coerceIn(0.0, 5.0) ?: 0.0,
            changeLog = obj.text("whatsnew").trim(),
            source = AppSource.APKPURE,
            category = obj.text("category_name"),
            downloadCount = obj.long("download_count"),
        )
        ApkpureVersion(
            info = info,
            downloadUrl = url,
            size = asset.text("size").toLongOrNull() ?: 0L,
            sha1 = asset.text("sha1").lowercase(),
            assetType = asset.text("type"),
            whatsNew = obj.text("whatsnew").trim(),
            nativeCode = obj.array("native_code").orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
        )
    }
}

/** "4M+" / "100M+" / "<1K" / "3K+" 转下载量；解析失败返回 0。 */
internal fun parseInstallTotal(raw: String): Long {
    val match = InstallTotalPattern.find(raw.trim()) ?: return 0L
    val value = match.groupValues[1].toDoubleOrNull() ?: return 0L
    val multiplier = when (match.groupValues[2]) {
        "K" -> 1_000L
        "M" -> 1_000_000L
        "B" -> 1_000_000_000L
        else -> 1L
    }
    return (value * multiplier).toLong()
}

internal fun parseIsoTime(raw: String): Long =
    runCatching { Instant.parse(raw).toEpochMilliseconds() }.getOrDefault(0L)

private fun JsonObject.text(key: String): String = when (val v = this[key]) {
    is JsonPrimitive -> v.contentOrNull.orEmpty()
    else -> ""
}

private fun JsonObject.long(key: String): Long = when (val v = this[key]) {
    is JsonPrimitive -> v.contentOrNull?.toLongOrNull() ?: 0L
    else -> 0L
}

private fun JsonObject.double(key: String): Double? = when (val v = this[key]) {
    is JsonPrimitive -> v.contentOrNull?.toDoubleOrNull()
    else -> null
}

private fun JsonObject.child(key: String): JsonObject? = this[key] as? JsonObject

private fun JsonObject.array(key: String): JsonArray? = this[key] as? JsonArray
