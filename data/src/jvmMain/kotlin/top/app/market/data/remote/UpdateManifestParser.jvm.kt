package top.app.market.data.remote

import org.json.JSONObject

/**
 * 自更新清单的手动解析（org.json）。jvmMain 实际实现，Android 与 Desktop 共用：
 * Android 编译时 org.json 来自平台 android.jar，Desktop 编译时来自 org.json:json
 * 依赖（见 data/build.gradle.kts 的 desktopMain）。两端 API 一致，不用各写一份。
 */
internal actual fun parseYousjVersion(text: String): YousjVersionData {
    val obj = JSONObject(text)
    return YousjVersionData(
        versionName = obj.optString("versionName", null),
        versionCode = if (obj.has("versionCode")) obj.optLong("versionCode") else null,
        apkUrl = obj.optString("apkUrl", null),
        releaseNotes = obj.optString("releaseNotes", null),
        htmlUrl = obj.optString("htmlUrl", null),
    )
}

internal actual fun parseGitHubRelease(text: String): GitHubReleaseData {
    val obj = JSONObject(text)
    val assets = mutableListOf<GitHubAssetData>()
    val arr = obj.optJSONArray("assets")
    if (arr != null) {
        for (i in 0 until arr.length()) {
            val asset = arr.optJSONObject(i) ?: continue
            assets += GitHubAssetData(
                name = asset.optString("name", null),
                browserDownloadUrl = asset.optString("browser_download_url", null),
            )
        }
    }
    return GitHubReleaseData(
        tagName = obj.optString("tag_name", null),
        body = obj.optString("body", null),
        htmlUrl = obj.optString("html_url", null),
        assets = assets,
    )
}

internal actual fun parseBetaRelease(text: String): BetaReleaseData {
    val obj = JSONObject(text)
    return BetaReleaseData(
        versionCode = obj.optLong("versionCode"),
        versionName = obj.optString("versionName", ""),
        downloadUrl = obj.optString("downloadUrl", ""),
        changelog = obj.optString("changelog", ""),
        size = obj.optLong("size"),
    )
}
