package top.app.market.ui.component.liquid

import androidx.compose.runtime.Composable
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported

/**
 * 底部液态玻璃栏的渲染来源。
 *
 * Android 16 / HyperOS 没有向应用公开“液态玻璃”开关，能拿到的最接近系统原生的信号
 * 是运行时着色器（AGSL RuntimeShader）是否可用：Android 13+ 与 HyperOS 的 GPU 模糊
 * 管线走这条路，Miuix 的 layerBackdrop / drawBackdrop 就是基于它实现的系统级模糊。
 * 所以检测逻辑是：着色器可用 → 用系统原生模糊管线；不可用 → 自研纯 Compose 回退。
 */
enum class LiquidGlassMode {
    /** 系统原生：Miuix 运行时着色器模糊管线（GPU 实时模糊 + 折射 + 高光）。 */
    Native,

    /** 自研回退：无着色器支持时，用半透明底 + 顶部高光 + 内阴影模拟玻璃质感。 */
    Custom,

    /** 不用玻璃：用户在设置里关了底栏模糊时用不透明底。 */
    Opaque,
}

/**
 * 按设备能力决定底栏玻璃来源。调用方在 [Native] 时走现有的 drawBackdrop 液态玻璃
 * 链路，在 [Custom] 时走纯 Compose 的半透明回退，在 [Opaque] 时用不透明底。
 */
@Composable
fun rememberLiquidGlassMode(blurEnabled: Boolean): LiquidGlassMode {
    val shaderSupported = isRuntimeShaderSupported()
    return when {
        !blurEnabled -> LiquidGlassMode.Opaque
        shaderSupported -> LiquidGlassMode.Native
        else -> LiquidGlassMode.Custom
    }
}
