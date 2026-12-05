package top.app.market.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Google Play 风格浅色：白底、近黑文字、Play 绿（#01875F）主色。
 *
 * 实现方式：不改全局主题配置，只在 Play 风格的页面外再包一层 [MiuixTheme]，
 * 把当前浅色配色按角色覆盖成 Play 配色。深色主题保持用户原来的样子不动
 * （按当前 surface 亮度判断，不猜系统深色状态）。
 * 嵌套调用是幂等的：已经是 Play 配色时再包一层结果不变。
 */
val PlayGreen = Color(0xFF01875F)
val PlayGreenDark = Color(0xFF016B4C)
val PlayBlack = Color(0xFF202124)
val PlayGray = Color(0xFF5F6368)

/** Play 搜索框 / 浅灰填充面的颜色。 */
val PlayFieldGray = Color(0xFFF1F3F4)

/** Play 的细分割线颜色。 */
val PlayDividerColor = Color(0xFFE8EAED)

@Composable
fun PlayTheme(content: @Composable () -> Unit) {
    val current = MiuixTheme.colorScheme
    val playColors = remember(current) {
        current.copy(
            primary = PlayGreen,
            onPrimary = Color.White,
            primaryVariant = PlayGreenDark,
            onPrimaryVariant = Color.White,
            background = Color.White,
            onBackground = PlayBlack,
            onBackgroundVariant = PlayGray,
            surface = Color.White,
            onSurface = PlayBlack,
            surfaceVariant = PlayFieldGray,
            onSurfaceSecondary = PlayBlack,
            onSurfaceVariantSummary = PlayGray,
            onSurfaceVariantActions = PlayGray,
            surfaceContainer = Color.White,
            onSurfaceContainer = PlayBlack,
            surfaceContainerHigh = PlayFieldGray,
            onSurfaceContainerHigh = PlayGray,
            surfaceContainerHighest = PlayFieldGray,
            onSurfaceContainerHighest = PlayBlack,
            secondaryVariant = PlayFieldGray,
            onSecondaryVariant = PlayBlack,
            tertiaryContainer = PlayFieldGray,
            onTertiaryContainer = PlayGreen,
            outline = PlayDividerColor,
            dividerLine = PlayDividerColor,
        )
    }
    // 只有浅色才覆盖成 Play 白底黑字；深色保持原样。
    if (current.surface.luminance() < 0.5f) {
        content()
    } else {
        MiuixTheme(colors = playColors) {
            content()
        }
    }
}

/**
 * Muse 标签的聊天气泡图标：Miuix 扩展图标里没有可核实的聊天图标，
 * 这里自己画一个（描边气泡 + 三个点），避免引用不存在的图标名导致 CI 编译失败。
 * 渲染时 Icon 的 tint 会整体覆盖描边/填充色，所以选中态变绿、未选中变灰都正常。
 */
val MuseChatIcon: ImageVector = ImageVector.Builder(
    name = "MuseChat",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(
        name = "bubble",
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        moveTo(7.5f, 4f)
        horizontalLineTo(16.5f)
        quadTo(20f, 4f, 20f, 7.5f)
        verticalLineTo(13f)
        quadTo(20f, 16.5f, 16.5f, 16.5f)
        horizontalLineTo(10f)
        lineTo(5f, 20.5f)
        verticalLineTo(7.5f)
        quadTo(5f, 4f, 7.5f, 4f)
        close()
    }
    path(
        name = "dots",
        fill = SolidColor(Color.Black),
    ) {
        // 三个圆点：圆心 (9.3, 10.2) / (12.5, 10.2) / (15.7, 10.2)，半径 1.25
        moveTo(10.55f, 10.2f)
        arcTo(1.25f, 1.25f, 0f, false, true, -2.5f, 0f)
        arcTo(1.25f, 1.25f, 0f, false, true, 2.5f, 0f)
        close()
        moveTo(13.75f, 10.2f)
        arcTo(1.25f, 1.25f, 0f, false, true, -2.5f, 0f)
        arcTo(1.25f, 1.25f, 0f, false, true, 2.5f, 0f)
        close()
        moveTo(16.95f, 10.2f)
        arcTo(1.25f, 1.25f, 0f, false, true, -2.5f, 0f)
        arcTo(1.25f, 1.25f, 0f, false, true, 2.5f, 0f)
        close()
    }
}.build()
