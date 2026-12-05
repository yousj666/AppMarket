package top.app.market.ui.component.liquidglass

import android.graphics.RenderEffect as AndroidRenderEffectImpl
import android.graphics.RuntimeShader as AndroidRuntimeShader
import android.os.Build
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.toArgb

/**
 * Android：AGSL RuntimeShader 要 API 33+。先卡 SDK，再构造探针——个别 ROM 即使
 * 版本号够也可能没有可用的着色器编译器，探针抛错就当不支持，走 Compose 回退。
 *
 * 注意：这个 Compose 版本里已经没有 androidx.compose.ui.graphics.RuntimeShader
 *（连同 RenderEffect.createRuntimeShaderEffect 一起被移除了），所以这里直接用
 * 平台 android.graphics.RuntimeShader + AndroidRenderEffect 包一层，不经过
 * 任何第三方库。
 */
private val shaderSupported: Boolean by lazy {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        false
    } else {
        runCatching {
            // 只探针构造，不编译（编译发生在第一次真正使用时）。
            AndroidRuntimeShader("half4 main(float2 coord) { return half4(0.0); }")
            true
        }.getOrDefault(false)
    }
}

actual fun isLiquidGlassShaderSupported(): Boolean = shaderSupported

/**
 * 系统原生模糊：Android 12+（API 31+）框架 RenderEffect.createBlurEffect，
 * 多遍高斯、硬件加速——AppMarket 原版磨糊质感的来源。只探针一次，构造失败
 * 也按不支持处理，调用方回退 AGSL / ComposeBlur。
 *
 * 注意：这里是直接调系统 android.graphics.RenderEffect，不是 miuix blur 封装；
 * TileMode 用全限定名，文件里已 import 的 androidx.compose.ui.graphics.Shader
 * 不能和 android.graphics.Shader 混名。
 */
private val nativeBlurSupported: Boolean by lazy {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        false
    } else {
        runCatching {
            AndroidRenderEffectImpl.createBlurEffect(
                1f, 1f, android.graphics.Shader.TileMode.MIRROR,
            )
            true
        }.getOrDefault(false)
    }
}

actual fun isNativeBlurSupported(): Boolean = nativeBlurSupported

actual fun createNativeBlurEffect(radiusPx: Float): RenderEffect? =
    if (!nativeBlurSupported) null
    else runCatching {
        AndroidRenderEffectImpl.createBlurEffect(
            radiusPx, radiusPx, android.graphics.Shader.TileMode.MIRROR,
        ).asComposeRenderEffect()
    }.getOrNull()

/** Android 端：平台 android.graphics.RuntimeShader（API 33+）+ Compose 包裝。 */
actual class YousjRuntimeShader actual constructor(shaderSource: String) {
    private val shader = AndroidRuntimeShader(shaderSource)

    actual fun setFloatUniform(name: String, value: Float) {
        shader.setFloatUniform(name, value)
    }

    actual fun setFloatUniform(name: String, value1: Float, value2: Float) {
        shader.setFloatUniform(name, value1, value2)
    }

    actual fun setColorUniform(name: String, color: Color) {
        shader.setColorUniform(name, color.toArgb())
    }

    actual fun asBrush(): Brush = object : ShaderBrush() {
        override fun createShader(size: Size): Shader = shader
    }

    actual fun asRenderEffect(uniformName: String): RenderEffect =
        AndroidRenderEffectImpl.createRuntimeShaderEffect(shader, uniformName)
            .asComposeRenderEffect()
}
