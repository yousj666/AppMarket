// Yousj Market 自研液态玻璃底栏。
//
// 玻璃实现是我们自己的（ui/component/liquidglass）：脚手架把内容录进
// YousjGlassBackdrop，底栏把录好的内容按相对位移重画、挂系统原生模糊
// （Android 12+ 框架 RenderEffect，多遍高斯硬件加速；不可用时回退自研 AGSL
// 5×5 高斯模糊或 Skia BlurEffect），再过一道自研折射着色器（背景在药丸边缘
// 处弯曲、像透过水滴，叠在模糊之上才是液态玻璃），再叠纵向渐变底色。
// 原来 AppMarket 那套 miuix blur（drawBackdrop / vibrancy / lens / BloomStroke /
// rememberDeviceTilt）已全部不用。
//
// 保留的动画辅助（不是玻璃）：DampedDragAnimation（指示器阻尼拖拽）、
// InteractiveHighlight（按压光斑）。指示器按压缩放以前只在 Native 模式下提供，
// 现在三档模式统一提供。

package top.app.market.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.launch
import top.app.market.ui.component.animation.DampedDragAnimation
import top.app.market.ui.component.animation.InteractiveHighlight
import top.app.market.ui.component.liquidglass.InnerShadow
import top.app.market.ui.component.liquidglass.YousjGlassBackdrop
import top.app.market.ui.component.liquidglass.YousjLiquidGlassMode
import top.app.market.ui.component.liquidglass.innerShadow
import top.app.market.ui.component.liquidglass.rememberYousjLiquidGlassMode
import top.app.market.ui.component.liquidglass.yousjSampledGlass
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

val LocalFloatingBottomBarTabScale = staticCompositionLocalOf { { 1f } }

/**
 * 液态玻璃的可见性底线。白底白字内容上，4dp 模糊 + 0.4 白底肉眼约等于透明——
 * 之前底栏“根本没有液态玻璃”就是这组数值的直接后果。数值改动受
 * FloatingBottomBarGlassTest 回归保护（模糊半径、底色与回退透明度都有下限）。
 */
val LiquidGlassBlurRadius = 24.dp
/** 药丸底栏圆角半径 = 栏高 64.dp 的一半；折射着色器按它算圆角矩形 SDF。 */
val LiquidGlassPillCornerRadius = 32.dp
val LiquidGlassTintAlphaTop = 0.62f
val LiquidGlassTintAlphaBottom = 0.48f
val LiquidGlassFallbackAlphaLight = 0.62f
val LiquidGlassFallbackAlphaDark = 0.68f

@Composable
fun RowScope.FloatingBottomBarItem(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scale = LocalFloatingBottomBarTabScale.current
    Column(
        modifier = modifier
            .semantics(mergeDescendants = true) {
                this.selected = selected
                role = Role.Tab
                onClick {
                    onClick()
                    true
                }
            }
            .onKeyEvent { event ->
                val activationKey = event.key == Key.Enter ||
                        event.key == Key.NumPadEnter ||
                        event.key == Key.Spacebar
                if (activationKey) {
                    if (event.type == KeyEventType.KeyUp) onClick()
                    true
                } else {
                    false
                }
            }
            .focusable()
            .fillMaxHeight()
            .weight(1f)
            .graphicsLayer {
                val value = scale()
                scaleX = value
                scaleY = value
            },
        verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

@Composable
fun FloatingBottomBar(
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    backdrop: YousjGlassBackdrop,
    tabsCount: Int,
    modifier: Modifier = Modifier,
    isBlurEnabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    // 分頁數變動時整體重建：DampedDragAnimation.modifier 的 pointerInput(Unit) 不會隨新實例重啟，
    // 否則手勢仍沿用舊的 valueRange / tabsCount，指示器與寬度計算全部錯位。
    key(tabsCount) {
        FloatingBottomBarImpl(
            selectedIndex = selectedIndex.coerceIn(0, (tabsCount - 1).coerceAtLeast(0)),
            onSelected = onSelected,
            backdrop = backdrop,
            tabsCount = tabsCount,
            modifier = modifier,
            isBlurEnabled = isBlurEnabled,
            content = content,
        )
    }
}

@Composable
private fun FloatingBottomBarImpl(
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    backdrop: YousjGlassBackdrop,
    tabsCount: Int,
    modifier: Modifier,
    isBlurEnabled: Boolean,
    content: @Composable RowScope.() -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val pillShape = remember { CircleShape }
    val accentColor = MiuixTheme.colorScheme.primary
    val tabContentColor = MiuixTheme.colorScheme.onSurface
    val surfaceContainer = MiuixTheme.colorScheme.surfaceContainer
    val containerColor = if (isBlurEnabled) surfaceContainer.copy(alpha = 0.4f) else surfaceContainer
    // 着色器无关的底色与描边：采样玻璃上叠的纵向渐变（不再是 0.4 纯白），
    // 再叠加下面那条全周描边。即使模糊管线在某台设备上静默失效
    // （采样/着色器全没画出来），底色渐变 + 描边 + 阴影仍在，底栏仍以半透明
    // 磨砂丸 + 顶部高光 + 阴影的形态被看见，绝不退回透明或近透明。
    val glassBaseColor = if (isDark) Color.Black else Color.White
    val glassTint = Brush.verticalGradient(
        listOf(
            glassBaseColor.copy(alpha = LiquidGlassTintAlphaTop),
            glassBaseColor.copy(alpha = LiquidGlassTintAlphaBottom),
        ),
    )
    val glassEdgeBrush = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (isDark) 0.4f else 0.85f),
            Color.White.copy(alpha = if (isDark) 0.1f else 0.18f),
            Color.White.copy(alpha = if (isDark) 0.22f else 0.4f),
        ),
    )
    // 自研液态玻璃：Native 档走系统原生模糊（Android 12+ 框架 RenderEffect），
    // 不可用时回退自研 AGSL / Skia 模糊，用户关模糊走不透明底。
    val glassMode = rememberYousjLiquidGlassMode(isBlurEnabled)
    val glassFallbackColor =
        if (isDark) Color.Black.copy(alpha = LiquidGlassFallbackAlphaDark)
        else Color.White.copy(alpha = LiquidGlassFallbackAlphaLight)
    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val animationScope = rememberCoroutineScope()
    var tabWidthPx by remember { mutableFloatStateOf(0f) }
    var totalWidthPx by remember { mutableFloatStateOf(0f) }
    val offsetAnimation = remember { Animatable(0f) }
    val rubberBandPx = with(density) { 4.dp.toPx() }
    val panelOffset by remember(rubberBandPx) {
        derivedStateOf {
            if (totalWidthPx == 0f) 0f else {
                val fraction = (offsetAnimation.value / totalWidthPx).fastCoerceIn(-1f, 1f)
                rubberBandPx * fraction.sign * EaseOut.transform(abs(fraction))
            }
        }
    }
    var currentIndex by remember { mutableIntStateOf(selectedIndex) }
    val onSelectedUpdated by rememberUpdatedState(onSelected)

    fun indexAt(positionX: Float): Int {
        if (tabWidthPx == 0f) return currentIndex
        val horizontalPaddingPx = with(density) { 4.dp.toPx() }
        val logicalX = if (isLtr) positionX else totalWidthPx - positionX
        return ((logicalX - horizontalPaddingPx) / tabWidthPx)
            .toInt()
            .coerceIn(0, tabsCount - 1)
    }

    val dampedDragAnimation = remember(animationScope, tabsCount, density, isLtr) {
        DampedDragAnimation(
            animationScope = animationScope,
            initialValue = selectedIndex.toFloat(),
            valueRange = 0f..(tabsCount - 1).toFloat(),
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = 78f / 56f,
            canDrag = { position -> position.x in 0f..totalWidthPx },
            onDragStarted = { position ->
                updateValue(indexAt(position.x).toFloat())
            },
            onDragStopped = {
                val targetIndex = targetValue.roundToInt().coerceIn(0, tabsCount - 1)
                if (currentIndex != targetIndex) {
                    currentIndex = targetIndex
                    onSelectedUpdated(targetIndex)
                }
                updateValue(targetIndex.toFloat())
                animationScope.launch { offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f)) }
            },
            onDragCancelled = {
                updateValue(currentIndex.toFloat())
                animationScope.launch { offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f)) }
            },
            onDrag = { _, dragAmount ->
                if (tabWidthPx > 0f && dragAmount.x != 0f) {
                    updateValue(
                        (targetValue + dragAmount.x / tabWidthPx * if (isLtr) 1f else -1f)
                            .fastCoerceIn(0f, (tabsCount - 1).toFloat()),
                    )
                    animationScope.launch { offsetAnimation.snapTo(offsetAnimation.value + dragAmount.x) }
                }
            },
        )
    }

    LaunchedEffect(selectedIndex) {
        if (currentIndex != selectedIndex) {
            currentIndex = selectedIndex
            dampedDragAnimation.animateToValue(selectedIndex.toFloat())
        }
    }

    val interactiveHighlight = remember(animationScope, isLtr, dampedDragAnimation) {
        InteractiveHighlight(
            animationScope = animationScope,
            position = { size, _ ->
                Offset(
                    x = if (isLtr) {
                        (dampedDragAnimation.value + 0.5f) * tabWidthPx + panelOffset
                    } else {
                        size.width - (dampedDragAnimation.value + 0.5f) * tabWidthPx + panelOffset
                    },
                    y = size.height / 2f,
                )
            },
        )
    }

    Box(modifier = modifier.width(IntrinsicSize.Min), contentAlignment = Alignment.CenterStart) {
        Row(
            modifier = Modifier
                .selectableGroup()
                .onSizeChanged { size ->
                    totalWidthPx = size.width.toFloat()
                    tabWidthPx = ((totalWidthPx - with(density) { 8.dp.toPx() }) / tabsCount).coerceAtLeast(0f)
                }
                .graphicsLayer { translationX = panelOffset }
                .dropShadow(
                    shape = pillShape,
                    shadow = Shadow(
                        radius = 16.dp,
                        color = Color.Black,
                        alpha = if (isDark) 0.35f else 0.18f,
                    ),
                )
                // 自研液态玻璃：采样栏下内容实时模糊 + 折射 + 纵向渐变底色。Opaque 档走不透明底。
                .yousjSampledGlass(
                    backdrop = backdrop,
                    shape = pillShape,
                    blurRadius = LiquidGlassBlurRadius,
                    tint = glassTint,
                    fallback = if (glassMode == YousjLiquidGlassMode.Opaque) {
                        containerColor
                    } else {
                        glassFallbackColor
                    },
                    mode = glassMode,
                    cornerRadius = LiquidGlassPillCornerRadius,
                )
                // 玻璃档叠一层内阴影提质感；不透明档不用。
                .then(
                    if (glassMode != YousjLiquidGlassMode.Opaque) {
                        Modifier.innerShadow(shape = pillShape) {
                            InnerShadow(
                                radius = 12.dp,
                                color = Color.Black.copy(alpha = 0.08f),
                                alpha = 1f,
                            )
                        }
                    } else {
                        Modifier
                    },
                )
                // 与着色器无关的全周描边（顶部高光最亮）：三种模式共用，模糊管线
                // 静默失效时这条边仍在，底栏不会只剩一团看不清的淡影。
                .border(1.dp, glassEdgeBrush, pillShape)
                .then(
                    if (glassMode != YousjLiquidGlassMode.Opaque) {
                        interactiveHighlight.modifier.then(interactiveHighlight.gestureModifier)
                    } else {
                        Modifier
                    },
                )
                .then(dampedDragAnimation.modifier)
                .height(64.dp)
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 按压缩放以前只在系统原生管线的隐藏内容层里提供，现在三档模式统一提供。
            CompositionLocalProvider(
                LocalFloatingBottomBarTabScale provides {
                    lerp(1f, 1.2f, dampedDragAnimation.pressProgress)
                },
                LocalContentColor provides tabContentColor,
            ) {
                content()
            }
        }

        if (tabWidthPx > 0f) {
            val tabWidth = with(density) { tabWidthPx.toDp() }
            Box(
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .graphicsLayer {
                        val progressOffset = dampedDragAnimation.value * tabWidthPx
                        translationX = if (isLtr) progressOffset + panelOffset else -progressOffset + panelOffset
                    }
                    .clip(pillShape)
                    .background(
                        if (glassMode == YousjLiquidGlassMode.Opaque) {
                            accentColor.copy(alpha = 0.15f)
                        } else {
                            Color.Black.copy(alpha = 0.08f)
                        },
                        pillShape,
                    )
                    .height(56.dp)
                    .width(tabWidth),
                contentAlignment = Alignment.CenterStart,
            ) {
                CompositionLocalProvider(LocalContentColor provides accentColor) {
                    Row(
                        modifier = Modifier
                            .clearAndSetSemantics {}
                            .wrapContentWidth(align = Alignment.Start, unbounded = true)
                            .requiredWidth(with(density) { (totalWidthPx - 8.dp.toPx()).toDp() })
                            .height(56.dp)
                            .graphicsLayer {
                                val progressOffset = dampedDragAnimation.value * tabWidthPx
                                translationX = if (isLtr) -progressOffset else progressOffset
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        content = content,
                    )
                }
            }
        }
    }
}
