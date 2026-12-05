package top.app.market.data.remote

/**
 * 自更新清单的手动解析（org.json JSONObject，不用 kotlinx.serialization）。
 *
 * 背景：v2.5.1 的应用内“检查更新”在 release 包上必败，toast 报
 * “Serializer for class 'jf6' is not found”——release 开了 R8 混淆，proguard
 * 里没有序列化 keep 规则，YousjVersionDto / GitHubReleaseDto / BetaRelease
 * 的生成序列化器被剥离、类名混淆成 jf6 之类，decodeFromString 直接抛错。
 * org.json.JSONObject 是平台/库类的方法调用（无生成代码、无反射查找），
 * R8 剥不掉它，解析不再依赖序列化器。
 *
 * 平台实现见 UpdateManifestParser.jvm.kt（jvmMain，Android 与 Desktop 共用）：
 * Android 用平台自带的 org.json，Desktop 用 org.json:json 依赖。
 */

/** yousj.cc/market/version.json 的内容。 */
internal data class YousjVersionData(
    val versionName: String?,
    val versionCode: Long?,
    val apkUrl: String?,
    val releaseNotes: String?,
    val htmlUrl: String?,
)

/** GitHub releases/latest 的内容（只取自更新用到的字段）。 */
internal data class GitHubReleaseData(
    val tagName: String?,
    val body: String?,
    val htmlUrl: String?,
    val assets: List<GitHubAssetData>,
)

internal data class GitHubAssetData(
    val name: String?,
    val browserDownloadUrl: String?,
)

/** yousj.cc/yousj-market/beta.json 的内容。 */
internal data class BetaReleaseData(
    val versionCode: Long,
    val versionName: String,
    val downloadUrl: String,
    val changelog: String,
    val size: Long,
)

/** 手动解析 yousj.cc/market/version.json；非法 JSON 抛错（由调用方按失败处理）。 */
internal expect fun parseYousjVersion(text: String): YousjVersionData

/** 手动解析 GitHub releases/latest；非法 JSON 抛错。 */
internal expect fun parseGitHubRelease(text: String): GitHubReleaseData

/** 手动解析 beta.json；非法 JSON 抛错。 */
internal expect fun parseBetaRelease(text: String): BetaReleaseData
