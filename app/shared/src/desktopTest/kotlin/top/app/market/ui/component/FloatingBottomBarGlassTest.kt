package top.app.market.ui.component

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail
import androidx.compose.ui.unit.dp
import top.app.market.ui.component.liquidglass.YOUSJ_GLASS_REFRACT_AGSL
import top.app.market.ui.component.liquidglass.YOUSJ_GLASS_REFRACT_BRIGHTNESS
import top.app.market.ui.component.liquidglass.YOUSJ_GLASS_REFRACT_SATURATION
import top.app.market.ui.component.liquidglass.YOUSJ_GLASS_REFRACT_STRENGTH
import top.app.market.ui.component.liquidglass.YOUSJ_GLASS_RIM_WIDTH

/**
 * 液态玻璃可见性的数值回归：只防数值被人改回“看不见”的旧值（4dp 模糊 + 0.4 白底），
 * 不证明像素——桌面测试没有 Compose 渲染管线，像素证明只能真机肉眼确认。
 *
 * 另加一条源码扫描：底栏玻璃路径（自研 liquidglass 包 + 接线文件）里不准再出现
 * AppMarket 原来那套 miuix blur 的 import。miuix 主题/组件库本身可以继续用，
 * 只是 blur 那套 API 不准用。BgEffect 背景动效不在此列（它不是底栏玻璃）。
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

    @Test
    fun glassRefractionShaderIsPresentAndSelfWritten() {
        // 折射层是液态感的来源（只模糊是毛玻璃）：AGSL 必须声明折射所需的 uniform，
        // 且不得出现 AppMarket 已删的 Lens.kt 等旧实现的名字（只能是我们自己写的）。
        val refract = YOUSJ_GLASS_REFRACT_AGSL
        for (uniform in listOf(
            "uniform shader content",
            "uniform float2 resolution",
            "uniform float cornerRadius",
            "uniform float rimWidth",
            "uniform float refractStrength",
            "uniform float saturation",
            "uniform float brightness",
        )) {
            assertTrue(refract.contains(uniform), "折射 AGSL 缺少：$uniform")
        }
        assertTrue(!refract.contains("Lens"), "折射 AGSL 不得引用已删的 Lens 实现")
        // 包络必须是 circleMap（边缘最大、往内按圆弧衰减），不是正弦
        // （正弦边缘处为 0、中部最大，会把背景弯成中间鼓包）。
        assertTrue(
            refract.contains("1.0 - sqrt(1.0 - (1.0 - t)"),
            "折射包络应为 circleMap 曲线：1 - sqrt(1 - (1-t)^2)",
        )
        assertTrue(!refract.contains("sin(t"), "折射包络不得再用正弦")
        assertTrue(YOUSJ_GLASS_REFRACT_SATURATION == 1.5f)
        assertTrue(YOUSJ_GLASS_REFRACT_BRIGHTNESS in 1.0f..1.1f)
        // 药丸圆角半径必须是栏高的一半，否则 SDF 弯不出贴合的透镜边缘。
        assertTrue(LiquidGlassPillCornerRadius.value == 32f)
    }

    @Test
    fun glassRefractionStrengthMatchesOriginal() {
        // AppMarket 原版底栏 lens(refractionHeight = 24dp, refractionAmount = 24dp)：
        // 折射带 24dp、边缘最大位移 24dp；之前 rimWidth 20dp、强度 4dp 时肉眼
        // 几乎看不出来，液态玻璃还是没有原版好。
        assertTrue(YOUSJ_GLASS_RIM_WIDTH == 24.dp)
        assertTrue(YOUSJ_GLASS_REFRACT_STRENGTH == 24.dp)
    }

    @Test
    fun glassPathHasNoMiuixBlurImport() {
        val root = findRepoRoot()
        val files = mutableListOf<File>()
        files += listOf(
            "app/shared/src/commonMain/kotlin/top/app/market/ui/component/FloatingBottomBar.kt",
            "app/shared/src/commonMain/kotlin/top/app/market/ui/component/MarketScaffold.kt",
            "app/shared/src/commonMain/kotlin/top/app/market/ui/navigation/MainScreen.kt",
            "app/shared/src/commonMain/kotlin/top/app/market/ui/screen/AboutScreen.kt",
            "app/shared/src/commonMain/kotlin/top/app/market/ui/component/animation/InteractiveHighlight.kt",
        ).map { File(root, it) }
        for (dir in listOf(
            "app/shared/src/commonMain/kotlin/top/app/market/ui/component/liquidglass",
            "app/shared/src/androidMain/kotlin/top/app/market/ui/component/liquidglass",
            "app/shared/src/desktopMain/kotlin/top/app/market/ui/component/liquidglass",
        )) {
            val packageDir = File(root, dir)
            assertTrue(packageDir.isDirectory, "自研玻璃包目录不存在：$dir")
            files += packageDir.listFiles { file -> file.extension == "kt" }.orEmpty()
        }
        val offenders = files
            .filter { it.exists() }
            .filter { it.readText().contains("top.yukonga.miuix.kmp.blur") }
            .map { it.relativeTo(root).path }
        assertTrue(
            offenders.isEmpty(),
            "底栏玻璃路径仍引用 miuix blur（应全部换成自研 liquidglass）：$offenders",
        )
    }

    @Test
    fun oldGlassFilesAreGone() {
        val root = findRepoRoot()
        val gone = listOf(
            "app/shared/src/commonMain/kotlin/top/app/market/ui/component/blur/BlurExt.kt",
            "app/shared/src/commonMain/kotlin/top/app/market/ui/component/blur/ColorBlendToken.kt",
            "app/shared/src/commonMain/kotlin/top/app/market/ui/component/liquid/CombinedBackdrop.kt",
            "app/shared/src/commonMain/kotlin/top/app/market/ui/component/liquid/Lens.kt",
            "app/shared/src/commonMain/kotlin/top/app/market/ui/component/liquid/Vibrancy.kt",
            "app/shared/src/commonMain/kotlin/top/app/market/ui/component/liquid/LiquidGlassMode.kt",
        )
        for (path in gone) {
            assertTrue(!File(root, path).exists(), "旧玻璃文件应已删除：$path")
        }
    }

    /** 从测试工作目录向上找到含 settings.gradle.kts 的仓库根目录；找不到就失败，不静默放过。 */
    private fun findRepoRoot(): File {
        var dir = File(System.getProperty("user.dir")).canonicalFile
        while (true) {
            if (File(dir, "settings.gradle.kts").exists()) return dir
            dir = dir.parentFile ?: fail(
                "找不到仓库根目录（settings.gradle.kts），当前工作目录=${System.getProperty("user.dir")}",
            )
        }
    }
}
