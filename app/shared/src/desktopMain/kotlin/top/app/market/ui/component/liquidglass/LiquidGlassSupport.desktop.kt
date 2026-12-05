package top.app.market.ui.component.liquidglass

import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.SolidColor

/**
 * Desktop：一律走纯 Compose 回退（Skia BlurEffect）。不赌 Skiko 对 AGSL 的口径，
 * 玻璃效果由 SampledGlass 的 ComposeBlur 分支提供。
 */
actual fun isLiquidGlassShaderSupported(): Boolean = false

/**
 * Desktop 没有系统原生模糊（android.graphics.RenderEffect 是 Android 框架 API），
 * 一律 false，走纯 Compose 回退（Skia BlurEffect）。
 */
actual fun isNativeBlurSupported(): Boolean = false

/** Desktop 没有系统原生模糊；调用方被 isNativeBlurSupported() 挡住，永不使用。 */
actual fun createNativeBlurEffect(radiusPx: Float): RenderEffect? = null

/**
 * Desktop 没有运行时着色器；调用方被 isLiquidGlassShaderSupported() 挡住，
 * 这个类永不被构造——空实现只是为了让 expect/actual 对得上。
 */
actual class YousjRuntimeShader actual constructor(shaderSource: String) {
    actual fun setFloatUniform(name: String, value: Float) = Unit

    actual fun setFloatUniform(name: String, value1: Float, value2: Float) = Unit

    actual fun setColorUniform(name: String, color: Color) = Unit

    actual fun asBrush(): Brush = SolidColor(Color.Transparent)

    actual fun asRenderEffect(uniformName: String): RenderEffect = BlurEffect(0f, 0f)
}
