// Yousj Market 自研液态玻璃：顶栏 / 渐进条的接线。
//
// 替代 blur/BlurExt.kt 的 BlurredBar / defaultBlurEffect / progressiveBarBlur /
// progressiveBottomBarBlur：同一块 [YousjGlassBackdrop]，顶栏是整块采样玻璃，
// 渐进条是纵向渐隐的采样玻璃。模糊关掉时顶栏回不透明底色，渐进条回渐变底色，
// 不留透明条。

package top.app.market.ui.component.liquidglass

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 顶栏磨砂条：原来 defaultBlurEffect 的 25f px 模糊，改成等效 20dp 的自研采样玻璃。 */
@Composable
fun YousjBlurredBar(
    backdrop: YousjGlassBackdrop,
    blurActive: Boolean,
    content: @Composable () -> Unit,
) {
    val surface = MiuixTheme.colorScheme.surface
    val mode = rememberYousjLiquidGlassMode(blurActive)
    Box(
        modifier = Modifier.yousjSampledGlass(
            backdrop = backdrop,
            shape = RectangleShape,
            blurRadius = 20.dp,
            tint = SolidColor(surface.copy(alpha = 0.8f)),
            fallback = surface,
            mode = mode,
        ),
    ) {
        content()
    }
}

/**
 * 渐进式磨砂条：原来 progressiveBarBlur / progressiveBottomBarBlur 的替代——
 * 采样玻璃纵向渐隐（Top = 顶部磨糊向下淡出，Bottom = 反之），模糊关掉时
 * 调用方仍用原来的渐变底色分支，不走这里。
 */
@Composable
fun Modifier.yousjProgressiveGlass(
    backdrop: YousjGlassBackdrop,
    fade: GlassFade,
): Modifier {
    val surface = MiuixTheme.colorScheme.surface
    val mode = rememberYousjLiquidGlassMode(blurEnabled = true)
    return this.yousjSampledGlass(
        backdrop = backdrop,
        shape = RectangleShape,
        blurRadius = 12.dp,
        tint = SolidColor(surface.copy(alpha = 0.3f)),
        fallback = surface.copy(alpha = 0.3f),
        mode = mode,
        fade = fade,
    )
}
