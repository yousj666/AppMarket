// Yousj Market 自研液态玻璃：采样绘制端。
//
// 一个栏（药丸底栏、顶栏、磨砂卡片）要显示玻璃，就在自己身上挂这个修饰符：
// 它把 [YousjGlassBackdrop] 里录好的内容层按相对位移重画到自己名下，挂上模糊
// RenderEffect（Native 档是系统框架 RenderEffect.createBlurEffect，Shader 档是
// 自研 AGSL，ComposeBlur 档是 Skia BlurEffect），再叠一层纵向渐变底色，最后画
// 自己的内容（图标/文字）。内容滑动时 backdrop 每帧重录，栏下划过的内容肉眼可见
// 是磨糊的。

package top.app.market.ui.component.liquidglass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/** 渐进式玻璃的淡出方向：Top = 顶部磨糊、向下淡出；Bottom = 反之。 */
enum class GlassFade {
    Top,
    Bottom,
}

private fun GlassFade.maskBrush(): Brush = when (this) {
    GlassFade.Top -> Brush.verticalGradient(
        0f to Color.White,
        1f to Color.Transparent,
    )

    GlassFade.Bottom -> Brush.verticalGradient(
        0f to Color.Transparent,
        1f to Color.White,
    )
}

private fun DrawScope.outlinePath(shape: Shape): Path {
    val outline = shape.createOutline(size, layoutDirection, this)
    return Path().apply {
        when (outline) {
            is Outline.Rectangle -> addRect(outline.rect)
            is Outline.Rounded -> addRoundRect(outline.roundRect)
            is Outline.Generic -> addPath(outline.path)
        }
    }
}

/**
 * 在当前布局上画一层自研液态玻璃。
 *
 * @param backdrop 内容捕获端（[rememberYousjGlassBackdrop] 建的实例）。
 * @param shape 玻璃外形（底栏是药丸，顶栏/卡片是圆角矩形或矩形）。
 * @param blurRadius 模糊半径（等效 dp，底栏 24dp，顶栏 24dp，渐进条 12dp）。
 * @param tint 模糊层上叠的底色（底栏是 0.62→0.48 纵向渐变，顶栏是单色半透明）。
 * @param fallback 尚无捕获或 [YousjLiquidGlassMode.Opaque] 时的底色：
 *   必须是半透明以上的不透明/半透明色，绝不能是透明——底栏不能留透明条。
 * @param mode 渲染来源（见 [YousjLiquidGlassMode]）。
 * @param fade 非空时玻璃沿纵向渐隐（顶栏折叠遮罩 / 底部过渡带用）。
 */
@Composable
fun Modifier.yousjSampledGlass(
    backdrop: YousjGlassBackdrop,
    shape: Shape,
    blurRadius: Dp,
    tint: Brush,
    fallback: Color,
    mode: YousjLiquidGlassMode,
    fade: GlassFade? = null,
): Modifier {
    val sampleLayer: GraphicsLayer = rememberGraphicsLayer()
    val shader: YousjRuntimeShader? = remember(mode) {
        if (mode == YousjLiquidGlassMode.Shader) YousjRuntimeShader(YOUSJ_GLASS_BLUR_AGSL) else null
    }
    val blurRadiusPx = with(LocalDensity.current) { blurRadius.toPx() }
    val renderEffect = remember(mode, shader, blurRadiusPx) {
        when (mode) {
            // 系统原生：框架 RenderEffect 多遍高斯；万一本次构造失败，回退 Skia 模糊，
            // 绝不在 Native 档里静默画成不透明。
            YousjLiquidGlassMode.Native ->
                createNativeBlurEffect(blurRadiusPx) ?: liquidGlassFallbackBlurEffect(blurRadiusPx)
            YousjLiquidGlassMode.Shader -> shader?.let { createLiquidGlassShaderEffect(it) }
            YousjLiquidGlassMode.ComposeBlur -> liquidGlassFallbackBlurEffect(blurRadiusPx)
            YousjLiquidGlassMode.Opaque -> null
        }
    }
    var samplerCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }

    return this
        .onGloballyPositioned { samplerCoordinates = it }
        .drawWithContent {
            val canSample = mode != YousjLiquidGlassMode.Opaque && backdrop.hasCapture
            if (canSample) {
                // 采样层只录当前栏盖住的那块内容：整层平移 -offset 后录进栏大小的层，
                // 再对这层挂模糊——模糊只算栏这么大一块，不用全屏算，省 GPU。
                val offset = backdrop.offsetFor(samplerCoordinates)
                sampleLayer.renderEffect = renderEffect
                if (shader != null) {
                    updateLiquidGlassShaderUniforms(shader, size.width, size.height, blurRadiusPx)
                }
                sampleLayer.record(IntSize(size.width.roundToInt(), size.height.roundToInt())) {
                    translate(-offset.x, -offset.y) { drawLayer(backdrop.contentLayer) }
                }
                if (fade != null) {
                    // 渐隐要在离屏层里做：先把玻璃画进层，再用 DstIn 按渐变抠掉下半，
                    // 否则 DstIn 会把栏底下已经画好的内容一起抠穿。
                    drawContext.canvas.saveLayer(Rect(Offset.Zero, size), Paint())
                    clipPath(outlinePath(shape)) {
                        drawLayer(sampleLayer)
                        drawRect(tint)
                        drawRect(brush = fade.maskBrush(), blendMode = BlendMode.DstIn)
                    }
                    drawContext.canvas.restore()
                } else {
                    clipPath(outlinePath(shape)) {
                        drawLayer(sampleLayer)
                        drawRect(tint)
                    }
                }
            } else {
                // 第一帧尚无捕获、或用户关了模糊：画半透明/不透明回退，绝不留透明条。
                clipPath(outlinePath(shape)) {
                    drawRect(fallback)
                }
            }
            drawContent()
        }
}
