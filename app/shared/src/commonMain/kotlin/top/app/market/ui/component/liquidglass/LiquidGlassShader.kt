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

/**
 * 自研液态玻璃折射 AGSL（从零写，不抄 AppMarket 已删的 Lens.kt）。
 *
 * 原理：只靠模糊的底栏看起来是毛玻璃，不像液态玻璃——AppMarket 原版的液态感
 * 来自边缘折射/透镜：背景在栏边缘处弯曲、像透过水滴。本着色器在模糊层之上再加
 * 一道折射：按圆角矩形 SDF 算出每像素到栏边缘的距离与外法线，在边缘附近一圈
 * rim 带内把采样点沿法线向内弯（circleMap 包络：位移在边缘处最大、往内按圆弧
 * 衰减，像真水滴边缘），栏边的内容就像被透镜放大弯曲；同时整层做饱和度/亮度
 * 提亮，对齐原版观感。
 *
 * uniform 说明：
 * - content：输入层（已模糊的采样内容）；
 * - resolution：栏的像素尺寸；
 * - cornerRadius：栏圆角半径（px），药丸底栏 32dp、矩形顶栏 0；
 * - rimWidth：折射带宽度（px），只在边缘往内 rimWidth 的带内弯曲；
 * - refractStrength：边缘处的最大弯曲偏移（px），circleMap 包络在边缘取到；
 * - saturation / brightness：整层饱和度、亮度（对齐 AppMarket 原版观感）。
 */
internal const val YOUSJ_GLASS_REFRACT_AGSL = """
    uniform shader content;
    uniform float2 resolution;
    uniform float cornerRadius;
    uniform float rimWidth;
    uniform float refractStrength;
    uniform float saturation;
    uniform float brightness;

    float sdRoundBox(float2 p, float2 b, float r) {
        float2 q = abs(p) - b;
        return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
    }

    half4 main(float2 coord) {
        float2 center = resolution * 0.5;
        float2 p = coord - center;
        float2 b = resolution * 0.5 - float2(cornerRadius);
        float sd = sdRoundBox(p, b, cornerRadius);
        // rim 带：t = -sd / rimWidth，边缘处为 0、往内 rimWidth 处为 1；带外不弯曲。
        float t = clamp(-sd / rimWidth, 0.0, 1.0);
        // circleMap 包络 env = 1 - sqrt(1 - (1-t)^2)：t=0（边缘）时为 1、t=1
        // （带内边界）时为 0——位移在边缘处最大、往内按圆弧衰减，像真水滴边缘。
        // 不是正弦：正弦在边缘处为 0、中部最大，会把背景弯成中间鼓包。
        float env = 1.0 - sqrt(1.0 - (1.0 - t) * (1.0 - t));
        float d = env * refractStrength;
        // SDF 外法线：内矩形外是 normalize(max(q, 0))，内矩形内沿最近的轴。
        float2 q = abs(p) - b;
        float2 n;
        if (q.x > 0.0 || q.y > 0.0) {
            n = normalize(max(q, float2(0.0)));
        } else {
            n = (q.x > q.y) ? float2(sign(p.x), 0.0) : float2(0.0, sign(p.y));
        }
        // 向内弯曲采样：边缘附近的像素取到更靠里的内容，背景像被透镜放大。
        float2 tap = coord - n * d;
        tap = clamp(tap, float2(0.5), resolution - float2(0.5));
        half4 color = content.eval(tap);
        float luma = dot(color.rgb, half3(0.299, 0.587, 0.114));
        color.rgb = mix(half3(luma), color.rgb, saturation);
        color.rgb *= brightness;
        // 透镜边缘一点微光，提亮弯曲带（跟折射包络走，边缘最亮）。
        color.rgb += half3(1.0) * (env * env * 0.05);
        return color;
    }
"""

/** 折射档的饱和度/亮度（对齐 AppMarket 原版观感；回归测试守住合理范围）。 */
internal const val YOUSJ_GLASS_REFRACT_SATURATION = 1.5f
internal const val YOUSJ_GLASS_REFRACT_BRIGHTNESS = 1.04f

/** 给折射层挂我们的 AGSL 折射效果；uniform 在每帧绘制前由调用方更新。 */
internal fun createRefractionEffect(shader: YousjRuntimeShader): RenderEffect =
    shader.asRenderEffect("content")

/** 每帧绘制前更新折射着色器 uniform：栏尺寸 + 圆角 + 折射带 + 强度 + 色调。 */
internal fun updateRefractionUniforms(
    shader: YousjRuntimeShader,
    widthPx: Float,
    heightPx: Float,
    cornerRadiusPx: Float,
    rimWidthPx: Float,
    strengthPx: Float,
    saturation: Float = YOUSJ_GLASS_REFRACT_SATURATION,
    brightness: Float = YOUSJ_GLASS_REFRACT_BRIGHTNESS,
) {
    shader.setFloatUniform("resolution", widthPx, heightPx)
    shader.setFloatUniform("cornerRadius", cornerRadiusPx)
    shader.setFloatUniform("rimWidth", rimWidthPx)
    shader.setFloatUniform("refractStrength", strengthPx)
    shader.setFloatUniform("saturation", saturation)
    shader.setFloatUniform("brightness", brightness)
}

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
