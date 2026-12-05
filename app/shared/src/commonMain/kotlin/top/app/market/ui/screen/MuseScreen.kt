package top.app.market.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.koin.compose.koinInject
import top.app.market.platform.UiPlatform
import top.app.market.ui.component.AppButton
import top.app.market.ui.component.PlayTabScaffold
import top.app.market.ui.component.SectionTitle
import top.app.market.ui.navigation.LocalNavigator
import top.app.market.ui.theme.PlayTheme
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Muse 入口。
 *
 * 接法：系统浏览器打开 Muse 网页对话（https://muse.ai），不用应用内 WebView。
 * 这样选是因为：① 项目里没有任何 WebView 依赖与平台抽象，新接 WebView 要加依赖、
 * expect/actual 与 Cookie 管理，改动大且沙箱里无法验证；② 应用内 WebView 的 Cookie
 * 与系统浏览器是隔离的，用户在里面要重新登录 Muse，而系统浏览器里用户已经登录过；
 * ③ 打开外链是项目已有模式（AboutScreen / AppDetailScreen 都用 LocalUriHandler）。
 * Muse 没有公开的预填对话链接，所以快捷提问不编造带参 URL，而是把问题复制到剪贴板
 * 再打开 muse.ai，用户粘贴发送即可；也没有自造假聊天界面冒充 Muse。
 */
private const val MuseChatUrl = "https://muse.ai"

private const val FindAppPrompt =
    "帮我在应用商店里找一个好用的应用：先问我想要什么类型的应用，再推荐几个，并告诉我每个应用的优点。"

private const val InstallAppPrompt =
    "我想在手机上装一个应用：请先问我要装哪个应用，再一步步告诉我怎么在应用商店里找到并安装它。"

@Composable
fun MuseScreen(bottomPadding: Dp = 0.dp) {
    val uriHandler = LocalUriHandler.current
    val clipboardManager = LocalClipboardManager.current
    val uiPlatform = koinInject<UiPlatform>()
    // 只在导航栈里有上一级时才显示返回键：作为底栏标签页嵌入时不显示。
    // LocalNavigator.current 是 @Composable 调用，必须直接写在组合体里，不能包进 runCatching/remember；
    // runCatching 只包 backStackSize() 这种普通方法调用。
    val navigator = LocalNavigator.current
    val canGoBack = runCatching { navigator.backStackSize() }.getOrDefault(0) > 1

    // 作为独立路由被 push 打开时不在 MainPage 的 PlayTheme 内，自己包一层（幂等）。
    PlayTheme {
        PlayTabScaffold(
            title = "Muse",
            onBack = if (canGoBack) {
                { navigator.pop() }
            } else {
                null
            },
        ) { topPadding, _, _ ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = topPadding + 12.dp, bottom = bottomPadding + 12.dp),
            ) {
                Text(
                    text = "在这里问 Muse 找应用、装应用",
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Muse 是你的 AI 助手。点下面打开 Muse 对话，登录后就能直接问它。",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 14.sp,
                )
                Spacer(Modifier.height(16.dp))
                AppButton(
                    text = "打开 Muse 对话",
                    onClick = { uriHandler.openUri(MuseChatUrl) },
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 100.dp,
                    minHeight = 44.dp,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                )
                SectionTitle(text = "快捷提问")
                MusePromptCard(
                    title = "帮我找个应用",
                    summary = "让 Muse 按你的需求推荐应用",
                    prompt = FindAppPrompt,
                    onOpenWithPrompt = { prompt ->
                        clipboardManager.setText(AnnotatedString(prompt))
                        uiPlatform.showToast("已复制问题，打开 Muse 后粘贴发送")
                        uriHandler.openUri(MuseChatUrl)
                    },
                )
                Spacer(Modifier.height(12.dp))
                MusePromptCard(
                    title = "帮我装应用",
                    summary = "让 Muse 一步步教你找到并安装应用",
                    prompt = InstallAppPrompt,
                    onOpenWithPrompt = { prompt ->
                        clipboardManager.setText(AnnotatedString(prompt))
                        uiPlatform.showToast("已复制问题，打开 Muse 后粘贴发送")
                        uriHandler.openUri(MuseChatUrl)
                    },
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "首次打开需用 Meta 账号登录 Muse。Muse 没有公开的预填对话链接，快捷提问会先把问题复制到剪贴板，打开后粘贴发送即可。",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
private fun MusePromptCard(
    title: String,
    summary: String,
    prompt: String,
    onOpenWithPrompt: (String) -> Unit,
) {
    // Play 风格：白底 + 细描边圆角，不用 Miuix 卡片。
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MiuixTheme.colorScheme.surface)
            .border(1.dp, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(16.dp))
            .padding(16.dp),
    ) {
        Text(
            text = title,
            color = MiuixTheme.colorScheme.onSurface,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = summary,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(12.dp))
        AppButton(
            text = "复制问题并打开 Muse",
            onClick = { onOpenWithPrompt(prompt) },
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 100.dp,
            minHeight = 40.dp,
            colors = ButtonDefaults.buttonColorsPrimary(),
        )
    }
}
