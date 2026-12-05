package top.app.market.data.remote

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * 自更新清单的手动解析（org.json）回归：
 * v2.5.1 的检查更新在 release 包上必败——R8 混淆剥掉了 kotlinx.serialization
 * 生成的序列化器（类名混淆成 jf6，toast 报“Serializer for class 'jf6' is not
 * found”）。改成 org.json JSONObject 手动解析后，解析不再依赖任何生成序列化器；
 * 这组测试用服务器上正在跑的那份 version.json 原文（v2.5.2，versionCode 291）
 * 加 GitHub / beta 的同形样本守住解析。
 *
 * 桌面测试跑的是 jvmMain 的同一份 actual 实现（org.json:json）；Android 端用
 * 平台自带的 org.json，API 完全一致。
 */
class AppUpdateManifestParserTest {

    @Test
    fun parsesLiveYousjVersionJson() {
        // 服务器上正在跑的那份 version.json 原文（2026-12-06 自 https://yousj.cc/market/version.json）。
        val parsed = parseYousjVersion(
            """{"apkUrl":"https://github.com/yousj666/yousj-market/releases/download/v2.5.2/YousjMarket-v2.5.2.291.apk","htmlUrl":"https://github.com/yousj666/yousj-market/releases/tag/v2.5.2","releaseNotes":"“打开”按钮不再打开官网，先按包名启动已安装应用；液态玻璃加自研折射层，背景在栏边缘弯曲、像透过水滴。","versionCode":291,"versionName":"2.5.2"}""",
        )
        assertEquals("2.5.2", parsed.versionName)
        assertEquals(291L, parsed.versionCode)
        assertEquals(
            "https://github.com/yousj666/yousj-market/releases/download/v2.5.2/YousjMarket-v2.5.2.291.apk",
            parsed.apkUrl,
        )
        assertEquals("https://github.com/yousj666/yousj-market/releases/tag/v2.5.2", parsed.htmlUrl)
        assertTrue(parsed.releaseNotes.orEmpty().contains("打开"))
    }

    @Test
    fun parsesGitHubReleaseJson() {
        val parsed = parseGitHubRelease(
            """
            {
              "tag_name": "v2.5.2",
              "body": "notes",
              "html_url": "https://github.com/yousj666/yousj-market/releases/tag/v2.5.2",
              "assets": [
                {"name": "YousjMarket-v2.5.2.291.apk", "browser_download_url": "https://github.com/yousj666/yousj-market/releases/download/v2.5.2/YousjMarket-v2.5.2.291.apk"},
                {"name": "YousjMarket-v2.5.2.291.apk.sha256", "browser_download_url": "https://example.invalid/x.sha256"}
              ]
            }
            """.trimIndent(),
        )
        assertEquals("v2.5.2", parsed.tagName)
        assertEquals("https://github.com/yousj666/yousj-market/releases/tag/v2.5.2", parsed.htmlUrl)
        assertEquals(2, parsed.assets.size)
        assertEquals("YousjMarket-v2.5.2.291.apk", parsed.assets[0].name)
        assertTrue(parsed.assets[0].browserDownloadUrl.orEmpty().endsWith(".apk"))
    }

    @Test
    fun parsesBetaManifestJson() {
        val parsed = parseBetaRelease(
            """{"versionCode":292,"versionName":"2.5.3-beta","downloadUrl":"https://example.invalid/beta.apk","changelog":"beta","size":3895000}""",
        )
        assertEquals(292L, parsed.versionCode)
        assertEquals("2.5.3-beta", parsed.versionName)
        assertEquals("https://example.invalid/beta.apk", parsed.downloadUrl)
        assertEquals(3895000L, parsed.size)
    }

    @Test
    fun missingOptionalFieldsDoNotThrow() {
        val parsed = parseYousjVersion("""{"versionName":"2.5.3"}""")
        assertEquals("2.5.3", parsed.versionName)
        assertNull(parsed.versionCode)
        assertNull(parsed.apkUrl)
        val github = parseGitHubRelease("""{"tag_name":"v2.5.3"}""")
        assertEquals("v2.5.3", github.tagName)
        assertTrue(github.assets.isEmpty())
    }

    @Test
    fun malformedJsonThrows() {
        try {
            parseYousjVersion("not json")
            fail("非法 JSON 应抛错，由调用方按更新源失败处理")
        } catch (_: Exception) {
            // 预期：抛错，不是静默吞掉。
        }
    }
}
