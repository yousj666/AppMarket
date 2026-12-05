package top.app.market.ui.component

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * 液态玻璃可见性的数值回归：只防数值被人改回“看不见”的旧值（4dp 模糊 + 0.4 白底），
 * 不证明像素——桌面测试没有 Compose 渲染管线，像素证明只能真机肉眼确认。
 */
class FloatingBottomBarGlassTest {

    @Test
    fun glassBlurRadiusIsLargeEnoughToSee() {
        assertTrue(LiquidGlassBlurRadius.value >= 16f)
    }

    @Test
    fun glassTintIsTranslucentButNeverNearTransparent() {
        assertTrue(LiquidGlassTintAlphaTop in 0.5f..0.8f)
        assertTrue(LiquidGlassTintAlphaBottom in 0.4f..0.8f)
        assertTrue(LiquidGlassTintAlphaTop >= LiquidGlassTintAlphaBottom)
    }

    @Test
    fun glassFallbackIsTranslucentButNeverNearTransparent() {
        assertTrue(LiquidGlassFallbackAlphaLight in 0.5f..0.75f)
        assertTrue(LiquidGlassFallbackAlphaDark in 0.5f..0.8f)
    }
}
