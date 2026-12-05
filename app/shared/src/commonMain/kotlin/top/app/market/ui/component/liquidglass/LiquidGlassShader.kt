// Yousj Market 自研液态玻璃：模糊着色器（Android AGSL）与回退。
//
// 模糊分三档，都是我们自己的实现（不依赖 miuix blur）：
// - Native（Android 12+，首选）：框架 android.graphics.RenderEffect.createBlurEffect，
//   多遍高斯、硬件加速——AppMarket 原版磨糊质感的来源，我们自己写调用系统 API
//   的代码，不抄回 AppMarket 原来那套 miuix blur 封装。
// - Shader（Android 13+，RuntimeShader 可用）：下面这段 AGSL 是从零写的 5×5 高斯
//   模糊（横纵各 5 抽头、二项式权重 1/4/6/4/1），抽头间距由 blurRadius 控制，
//   边缘抽头钳制在层内，模糊后再把饱和度拉高 1.4 倍（提鲜，替代原来 vibrancy）。
//   只在原生模糊不可用时用（API < 31 的设备基本没有，33+ 都有原生）。
// - ComposeBlur（Desktop / 无着色器）：纯 Compose 的 Skia BlurEffect，同样作用在
//   采样层上，再叠渐变底色——看起来是磨砂玻璃，不是生硬白条。
//
// 注意：androidx.compose.ui.graphics.RuntimeShader 在这个 Compose 版本里只有
// Android 端才有，common 代码里不存在；所以着色器对象包了一层我们自己的
// expect/actual（YousjRuntimeShader），Android 端包 androidx 的 RuntimeShader，
// Desktop 端是空实现（且 isLiquidGlassShaderSupported() 恒 false，永不构造）。

package top.app.market.ui.component.liquidglass

import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.TileMode

/**
 * 本机是否能跑我们自己的 AGSL 模糊着色器。
 * Android：RuntimeShader 要 API 33+，且构造探针不能抛错；Desktop：一律 false，
 * 走纯 Compose 回退（Skiko 的着色器口径与 AGSL 不完全一致，不赌它）。
 */
expect fun isLiquidGlassShaderSupported(): Boolean

/**
 * 系统原生模糊是否可用：Android 12+（API 31+）的 android.graphics.RenderEffect。
 * 框架级多遍高斯、硬件加速。Desktop：一律 false。
 */
expect fun isNativeBlurSupported(): Boolean

/**
 * 系统原生模糊效果（Android 12+）：框架 RenderEffect.createBlurEffect 的直接调用，
 * 我们自己写的系统 API 调用（不是 miuix blur 封装）。返回 null 表示本次构造失败，
 * 调用方回退 ComposeBlur。
 */
expect fun createNativeBlurEffect(radiusPx: Float): RenderEffect?

/** 平台运行时着色器：我们自研 AGSL 的载体（见上）。 */
expect class YousjRuntimeShader(shaderSource: String) {
    fun setFloatUniform(name: String, value: Float)
    fun setFloatUniform(name: String, value1: Float, value2: Float)
    fun setColorUniform(name: String, color: Color)
    fun asBrush(): Brush
    fun asRenderEffect(uniformName: String): RenderEffect
}

/**
 * 自研 5×5 高斯模糊 AGSL。uniform 说明：
 * - content：采样层自身（RenderEffect 的输入就是这一层）；
 * - resolution：采样层的像素尺寸，抽头钳制用；
 * - blurRadius：模糊半径（px），抽头间距 = blurRadius / 2，最大偏移 = blurRadius。
 */
internal const val YOUSJ_GLASS_BLUR_AGSL = """
    uniform shader content;
    uniform float2 resolution;
    uniform float blurRadius;

    half4 main(float2 coord) {
        float step = blurRadius * 0.5;
        half4 sum = half4(0.0);
        for (int i = -2; i <= 2; i++) {
            float wx = i == 0 ? 6.0 : (i == 1 || i == -1 ? 4.0 : 1.0);
            for (int j = -2; j <= 2; j++) {
                float wy = j == 0 ? 6.0 : (j == 1 || j == -1 ? 4.0 : 1.0);
                float2 tap = coord + float2(float(i), float(j)) * step;
                tap = clamp(tap, float2(0.5), resolution - float2(0.5));
                sum += content.eval(tap) * (wx * wy);
            }
        }
        half4 color = sum / 256.0;
        float luma = dot(color.rgb, half3(0.299, 0.587, 0.114));
        color.rgb = mix(half3(luma), color.rgb, 1.4);
        return color;
    }
"""

/** 给采样层挂我们的 AGSL 模糊效果；uniform 在每帧绘制前由调用方更新。 */
internal fun createLiquidGlassShaderEffect(shader: YousjRuntimeShader): RenderEffect =
    shader.asRenderEffect("content")

/** 每帧绘制前更新着色器 uniform：采样层尺寸 + 模糊半径。 */
internal fun updateLiquidGlassShaderUniforms(
    shader: YousjRuntimeShader,
    widthPx: Float,
    heightPx: Float,
    blurRadiusPx: Float,
) {
    shader.setFloatUniform("resolution", widthPx, heightPx)
    shader.setFloatUniform("blurRadius", blurRadiusPx)
}

/** 无着色器时的纯 Compose 模糊：Skia BlurEffect，边缘 Decal 防黑边。 */
internal fun liquidGlassFallbackBlurEffect(blurRadiusPx: Float): RenderEffect =
    BlurEffect(blurRadiusPx, blurRadiusPx, TileMode.Decal)
