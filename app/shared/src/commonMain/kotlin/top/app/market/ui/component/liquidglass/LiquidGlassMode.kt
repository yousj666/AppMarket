// Yousj Market 自研液态玻璃：渲染来源。
//
// 原来 liquid/LiquidGlassMode.kt 的三档语义原样保留，只是来源换成我们自己的实现：
// Native（miuix 着色器管线）→ Native（系统框架 RenderEffect，我们自己调系统 API），
// Custom（半透明回退）→ ComposeBlur（采样层 + Skia BlurEffect，真模糊，不是纯色），
// Opaque 不变。自研 AGSL Shader 档保留在原生不可用时回退。

package top.app.market.ui.component.liquidglass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import top.app.market.ui.theme.LocalEnableBlur

/** 底栏 / 顶栏玻璃的渲染来源。 */
enum class YousjLiquidGlassMode {
    /** 系统原生模糊：Android 12+ 框架 RenderEffect，多遍高斯、硬件加速（首选）。 */
    Native,

    /** 自研 AGSL 5×5 高斯模糊（Android 13+ 且着色器可用；原生不可用时回退）。 */
    Shader,

    /** 纯 Compose 回退：采样层 + Skia BlurEffect（Desktop / 无着色器）。 */
    ComposeBlur,

    /** 不用玻璃：用户在设置里关了模糊时用不透明底。 */
    Opaque,
}

/** 按设备能力与用户开关决定玻璃来源：原生 → AGSL → ComposeBlur → 不透明。 */
@Composable
fun rememberYousjLiquidGlassMode(blurEnabled: Boolean): YousjLiquidGlassMode {
    val nativeSupported = remember { isNativeBlurSupported() }
    val shaderSupported = remember { isLiquidGlassShaderSupported() }
    return when {
        !blurEnabled -> YousjLiquidGlassMode.Opaque
        nativeSupported -> YousjLiquidGlassMode.Native
        shaderSupported -> YousjLiquidGlassMode.Shader
        else -> YousjLiquidGlassMode.ComposeBlur
    }
}

/** 全局模糊开关（设置 → ThemeSettingsViewModel → LocalEnableBlur）。 */
@Composable
fun rememberYousjBlurEnabled(): Boolean = LocalEnableBlur.current
