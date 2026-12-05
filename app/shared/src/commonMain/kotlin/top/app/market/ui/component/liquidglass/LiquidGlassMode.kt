// Yousj Market 自研液态玻璃：渲染来源。
//
// 原来 liquid/LiquidGlassMode.kt 的三档语义原样保留，只是来源换成我们自己的实现：
// Native（miuix 着色器管线）→ Shader（自研 AGSL），Custom（半透明回退）→
// ComposeBlur（采样层 + Skia BlurEffect，真模糊，不是纯色），Opaque 不变。

package top.app.market.ui.component.liquidglass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import top.app.market.ui.theme.LocalEnableBlur

/** 底栏 / 顶栏玻璃的渲染来源。 */
enum class YousjLiquidGlassMode {
    /** 自研 AGSL 5×5 高斯模糊（Android 13+ 且着色器可用）。 */
    Shader,

    /** 纯 Compose 回退：采样层 + Skia BlurEffect（Desktop / 无着色器）。 */
    ComposeBlur,

    /** 不用玻璃：用户在设置里关了模糊时用不透明底。 */
    Opaque,
}

/** 按设备能力与用户开关决定玻璃来源。 */
@Composable
fun rememberYousjLiquidGlassMode(blurEnabled: Boolean): YousjLiquidGlassMode {
    val shaderSupported = remember { isLiquidGlassShaderSupported() }
    return when {
        !blurEnabled -> YousjLiquidGlassMode.Opaque
        shaderSupported -> YousjLiquidGlassMode.Shader
        else -> YousjLiquidGlassMode.ComposeBlur
    }
}

/** 全局模糊开关（设置 → ThemeSettingsViewModel → LocalEnableBlur）。 */
@Composable
fun rememberYousjBlurEnabled(): Boolean = LocalEnableBlur.current
