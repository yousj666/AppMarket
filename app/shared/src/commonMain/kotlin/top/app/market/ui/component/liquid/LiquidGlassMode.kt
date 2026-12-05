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
 *
 * 逐分支审计（真机不可见的根因见下）：
 * - Native：drawBackdrop 实时模糊 + 折射 + 高光。之前模糊半径只有 4dp、底色是 0.4 白，
 *   白底白字内容上约等于透明；现模糊 24dp、底色改成 0.62→0.48 纵向渐变，并叠加与着色器
 *   无关的全周描边（顶部高光）与 16dp 阴影。即使着色器管线在 HyperOS 上静默失效
 *   （模糊/折射/高光全没画出来），底色渐变 + 描边 + 阴影仍在，底栏绝不透明。
 * - Custom（无着色器）：纯 Compose 半透明底 + 内阴影。之前 0.82 近不透明、像一条实色
 *   底栏；现浅色 0.62 / 深色 0.68，配全周描边与内阴影，仍能透出底下内容的轮廓。
 * - Opaque（用户关模糊）：不透明底，有意如此；不透明本身就不会“看不见”。
 * 另见 FloatingBottomBar：三种模式共用的描边与阴影不经过着色器，是最后的可见性兜底。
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
