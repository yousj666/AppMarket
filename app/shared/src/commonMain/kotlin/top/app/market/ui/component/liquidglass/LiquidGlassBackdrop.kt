// Yousj Market 自研液态玻璃：背景捕获端。
//
// 原理（不依赖任何第三方模糊库）：脚手架把可滚动内容画进一个离屏 GraphicsLayer，
// 底栏/顶栏在自己的绘制里把这层内容按相对位移重画一遍，再叠加模糊 RenderEffect。
// 内容上下滑动时，离屏层每帧都随内容重录，所以栏下划过的内容实时更新、实时磨糊。
//
// 替代的是 AppMarket 原来的 miuix blur 那套（layerBackdrop / textureBlur /
// drawBackdrop）：那套也是“内容录进纹理、栏上采样”，思路相同，但实现（着色器、
// 混合、折射）全部是我们自己写的，见同包的 LiquidGlassShader / SampledGlass。

package top.app.market.ui.component.liquidglass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/**
 * 一块可采样背景的持有者：一个脚手架（或一个页面）建一个实例，内容端挂
 * [captureModifier]，栏端用 [SampledGlass] 的修饰符采样它。
 *
 * [captureEnabled] 为 false 时不录制（模糊关掉时不白白多画一遍内容）。
 */
@Stable
class YousjGlassBackdrop internal constructor(
    internal val contentLayer: GraphicsLayer,
    val captureEnabled: Boolean,
) {
    internal var contentCoordinates: LayoutCoordinates? by mutableStateOf(null)

    /** 内容是否已至少录制过一帧；采样端在它为 false 时画半透明回退，绝不留透明条。 */
    internal var hasCapture: Boolean by mutableStateOf(false)
        private set

    /**
     * 挂在可滚动内容容器上的修饰符：把容器每帧的绘制同时录进 [contentLayer]，
     * 再正常画到屏幕上。录制成本就是内容多画一遍（和原来 miuix 的 layerBackdrop
     * 同款代价），只在 [captureEnabled] 时生效。
     */
    fun captureModifier(): Modifier {
        if (!captureEnabled) return Modifier
        return Modifier
            .onGloballyPositioned { contentCoordinates = it }
            .drawWithContent {
                // drawContent() 在 record 里重放一次：官方 GraphicsLayer 捕获写法。
                // 内层 DrawScope 里必须用显式接收者调它，隐式接收者会被 record 的
                // DrawScope 挡住（编译器要求写明是外层 ContentDrawScope 的那次调用）。
                val contentDrawScope = this
                contentLayer.record(IntSize(size.width.roundToInt(), size.height.roundToInt())) {
                    contentDrawScope.drawContent()
                }
                if (!hasCapture) hasCapture = true
                drawContent()
            }
    }

    /**
     * 采样端自身原点在被捕获内容坐标系里的位置（px）。采样端绘制时把内容层
     * 按这个位移的反方向平移，栏下就正好对上它盖住的那块内容。
     */
    internal fun offsetFor(samplerCoordinates: LayoutCoordinates?): Offset {
        val content = contentCoordinates ?: return Offset.Zero
        val sampler = samplerCoordinates ?: return Offset.Zero
        if (!content.isAttached || !sampler.isAttached) return Offset.Zero
        return content.localPositionOf(sampler, Offset.Zero)
    }
}

/** 建一个 [YousjGlassBackdrop]；[enabled] 关时内容端不录制，栏端走不透明回退。 */
@Composable
fun rememberYousjGlassBackdrop(enabled: Boolean = true): YousjGlassBackdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer, enabled) { YousjGlassBackdrop(layer, enabled) }
}
