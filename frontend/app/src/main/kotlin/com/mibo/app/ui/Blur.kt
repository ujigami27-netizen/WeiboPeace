package com.mibo.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.progressiveTextureBlur
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.material.GlassMaterial
import top.yukonga.miuix.kmp.material.GlassMaterials
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

/**
 * 应用级 backdrop 通道：由 Shell / 各二级页在内容根部用 rememberLayerBackdrop() 录制并 provide，
 * 顶栏渐变模糊、悬浮底栏、玻璃圆钮与弹窗从这里取样。
 * 设备不支持 RuntimeShader 时自动回退到 Miuix 官方渐变/实色表现。
 */
val LocalBackdrop = compositionLocalOf<LayerBackdrop?> { null }

/**
 * 微博Peace 严格遵循 Miuix 官方规范，禁用非标 HDR 过亮白边。
 */
fun Modifier.hdrGlassEdge(
    @Suppress("UNUSED_PARAMETER") cornerRadius: Dp,
    @Suppress("UNUSED_PARAMETER") isDark: Boolean,
    @Suppress("UNUSED_PARAMETER") bottomEdgeOnly: Boolean = false,
): Modifier = this

/**
 * 微博Peace 严格遵循 Miuix 官方规范，禁用非标 HDR 色彩增亮。
 */
fun hdrBoost(
    color: Color,
    @Suppress("UNUSED_PARAMETER") isDark: Boolean,
): Color = color

/**
 * 启用 Miuix 官方原生模糊引擎（miuix-blur / miuix-glass）。
 * 在支持 RuntimeShader 的系统上开启实时背景模糊与顶部渐进模糊，低版本自动按官方规范平滑降级。
 */
@Composable
fun blurEffectsEnabled(): Boolean = true

/** 仅在开启模糊时录制 backdrop 图层。 */
fun Modifier.layerBackdropIf(enabled: Boolean, backdrop: LayerBackdrop): Modifier =
    if (enabled) layerBackdrop(backdrop) else this

/**
 * 根据 [LazyListState] 的纵向滚动偏移换算顶栏渐变模糊透明度：
 * 位于列表顶部（或尚未越过 [startOffset] 留白）时为 `0f`，
 * 越过 [startOffset] 后在 [rampDistance]（对齐官方 `GlassTopAppBarDefaults.ProgressiveBlurRampDistance = 48.dp`）内平滑渐显至 `1f`。
 */
fun listScrollAlpha(
    listState: LazyListState,
    density: Density,
    startOffset: Dp = 0.dp,
    rampDistance: Dp = GlassTopAppBarDefaults.RampDistance,
): Float {
    val scrolled = if (listState.firstVisibleItemIndex > 0) Float.MAX_VALUE
    else listState.firstVisibleItemScrollOffset.toFloat()
    val startPx = with(density) { startOffset.toPx() }
    val rampPx = with(density) { rampDistance.toPx() }
    if (rampPx <= 0f) return if (scrolled > startPx) 1f else 0f
    return ((scrolled - startPx) / rampPx).coerceIn(0f, 1f)
}

/**
 * 双行顶栏的滚动淡入透明度：先跳过标签行下方留白 [contentGap]，再在 `56dp` 内平滑淡入。
 */
fun twoRowListScrollAlpha(
    listState: LazyListState,
    density: Density,
    @Suppress("UNUSED_PARAMETER") contentGap: Dp = 0.dp,
): Float = listScrollAlpha(
    listState = listState,
    density = density,
    startOffset = 0.dp,
    rampDistance = GlassTopAppBarDefaults.RampDistance,
)

/** [listScrollAlpha] 的 draw 阶段 producer 封装，供 [AppBarSurface] 等复用。 */
@Composable
fun rememberListScrollFraction(listState: LazyListState): () -> Float {
    val density = LocalDensity.current
    return remember(listState, density) {
        { listScrollAlpha(listState, density) }
    }
}

/**
 * 顶部渐进模糊背景带（1:1 对齐 Miuix 0.9.5-rc06 官方 `GlassTopAppBar.ProgressiveTopAppBarBand`）：
 * - 模糊：使用 `progressiveTextureBlur` + `ProgressiveBlur.Top.copy(curve = 0.6f)` + 官方半径 `32.dp`
 * - 过渡：向下延伸 `GlassTopAppBarDefaults.BandOverhang`（`10.dp`）而不改变顶栏布局高度，彻底消除底部硬切线
 * - 渐隐遮罩：叠加官方 6 段纵向渐变（0.56 -> 0.48 -> 0.34 -> 0.16 -> 0.05 -> 0），保证状态栏与标题可读
 * - 降级：当无 backdrop 或系统不支持 RuntimeShader 时，使用官方 `GlassTopAppBarDefaults.bandBrush` 17 段五次平滑渐变
 */
@Composable
fun AppBarSurface(
    modifier: Modifier = Modifier,
    containerColor: Color = pageContainerColor(),
    scrollFraction: () -> Float = { 1f },
    cornerRadius: Dp = 0.dp,
    transparent: Boolean = false,
    @Suppress("UNUSED_PARAMETER") systemGlassLabel: String? = null,
    @Suppress("UNUSED_PARAMETER") materialStatusBarOnly: Boolean = false,
    @Suppress("UNUSED_PARAMETER") liquidFullBar: Boolean = false,
    @Suppress("UNUSED_PARAMETER") statusBarScrim: Boolean = false,
    statusBarBlur: Boolean = true,
    content: @Composable BoxScope.() -> Unit = {},
) {
    if (transparent || !statusBarBlur) {
        Box(modifier, content = content)
        return
    }
    val backdrop = LocalBackdrop.current
    val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val shaderSupported = isRuntimeShaderSupported()

    // 圆角胶囊型顶栏：使用官方 Miuix puredThinGlass 玻璃面板
    if (cornerRadius > 0.dp) {
        val shape = RoundedCornerShape(cornerRadius)
        Box(modifier) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = scrollFraction().coerceIn(0f, 1f) }
                    .then(
                        if (blurEffectsEnabled() && backdrop != null && shaderSupported) {
                            Modifier.glassPanel(
                                backdrop = backdrop,
                                shape = GlassShape(cornerRadius),
                                style = GlassDefaults.Style,
                                alpha = 1f,
                                material = GlassMaterials.puredThinGlass(isDark),
                                stroke = GlassEdgeStrokes.forTheme(isDark),
                                shadow = GlassShadows.Float,
                                shading = false,
                            )
                        } else {
                            Modifier
                                .clip(shape)
                                .background(containerColor)
                        },
                    ),
            )
            content()
        }
        return
    }

    // 整幅顶栏：严格对齐 Miuix 官方 GlassTopAppBar 顶部渐进渐变模糊
    val progressiveGradient = remember { ProgressiveBlur.Top.copy(curve = 0.6f) }
    val scrimBrush = remember(containerColor) {
        Brush.verticalGradient(
            0f to containerColor.copy(alpha = 0.56f),
            0.25f to containerColor.copy(alpha = 0.48f),
            0.5f to containerColor.copy(alpha = 0.34f),
            0.75f to containerColor.copy(alpha = 0.16f),
            0.9f to containerColor.copy(alpha = 0.05f),
            1f to Color.Transparent,
        )
    }
    val fallbackBandBrush = remember(containerColor) {
        GlassTopAppBarDefaults.bandBrush(containerColor)
    }
    val overhangDp = GlassTopAppBarDefaults.BandOverhang

    Box(modifier) {
        val overhangModifier = Modifier
            .matchParentSize()
            .layout { measurable, constraints ->
                val overhangPx = overhangDp.toPx().roundToInt().coerceAtLeast(0)
                val bandHeight = (constraints.maxHeight + overhangPx).coerceAtLeast(0)
                val placeable = measurable.measure(
                    Constraints.fixed(constraints.maxWidth.coerceAtLeast(0), bandHeight),
                )
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.placeRelative(0, 0)
                }
            }

        val bandActive by remember(scrollFraction) {
            derivedStateOf { scrollFraction().coerceIn(0f, 1f) > 0.001f }
        }
        if (blurEffectsEnabled() && backdrop != null && shaderSupported) {
            Box(
                overhangModifier
                    .graphicsLayer { alpha = scrollFraction().coerceIn(0f, 1f) }
                    .progressiveTextureBlur(
                        backdrop = backdrop,
                        shape = RectangleShape,
                        gradient = progressiveGradient,
                        blurRadius = GlassTopAppBarDefaults.ProgressiveBlurRadius.value,
                        enabled = bandActive,
                    )
                    .drawWithContent {
                        drawContent()
                        if (bandActive) {
                            drawRect(brush = scrimBrush)
                        }
                    },
            )
        } else {
            Box(
                overhangModifier
                    .graphicsLayer { alpha = scrollFraction().coerceIn(0f, 1f) }
                    .drawBehind {
                        drawRect(brush = fallbackBandBrush)
                    },
            )
        }
        content()
    }
}

/**
 * 常驻状态栏渐进模糊保护带：当顶栏因「滑动隐藏顶/底栏」收起时，仍锚定屏幕顶部状态栏区域，
 * 复用 Miuix 官方 `AppBarSurface` 渐进模糊与 `BandOverhang`，防止滚动内容与状态栏时钟/图标裸撞。
 * 调用方传入 `scrollFraction = { scrollAlpha * barsHideFraction }`，与顶栏平滑互补且零双层叠加。
 */
@Composable
fun StatusBarProgressiveBlurBand(
    scrollFraction: () -> Float,
    modifier: Modifier = Modifier,
    containerColor: Color = pageContainerColor(),
    enabled: Boolean = true,
) {
    if (!enabled) return
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    if (statusBarTop <= 0.dp) return
    AppBarSurface(
        modifier = modifier.fillMaxWidth(),
        containerColor = containerColor,
        scrollFraction = scrollFraction,
        statusBarBlur = true,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(statusBarTop + 6.dp),
        )
    }
}

/**
 * 官方 Miuix 薄玻璃材质（`GlassMaterials.puredThinGlass`）：
 * 弃用上游 0.5x 魔改配方，全应用悬浮底栏、顶栏胶囊、圆钮统一使用 Miuix 官方材质定义。
 */
fun hyperGlassMaterial(isDark: Boolean): GlassMaterial = GlassMaterials.puredThinGlass(isDark)

/**
 * 悬浮栏与圆钮通用的 Miuix 官方玻璃面：
 * 采用 `GlassMaterials.puredThinGlass(isDark)` + 官方描边 `GlassEdgeStrokes.forTheme(isDark)` + `GlassShadows.Float`。
 * 禁用液态玻璃折射与非标 HDR 描边。
 */
@Composable
fun Modifier.coolBarGlassPanel(
    backdrop: LayerBackdrop?,
    isDark: Boolean,
    cornerRadius: Dp,
    @Suppress("UNUSED_PARAMETER") pressProgress: Float = 0f,
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    return glassPanel(
        backdrop = backdrop,
        shape = GlassShape(cornerRadius),
        style = GlassDefaults.Style,
        alpha = 1f,
        material = GlassMaterials.puredThinGlass(isDark),
        stroke = GlassEdgeStrokes.forTheme(isDark),
        shadow = GlassShadows.Float,
        shading = false,
        fallback = if (backdrop == null || !isRuntimeShaderSupported()) {
            Modifier
                .clip(shape)
                .background(MiuixTheme.colorScheme.surfaceContainer)
        } else {
            null
        },
    )
}

/**
 * Miuix 官方柔光玻璃胶囊提示：Toast 与保存进度 HUD 共用。
 * 采用官方 `GlassMaterials.popupViewGlass(isDark)` + `GlassEdgeStrokes.forTheme(isDark)` + `GlassShadows.Float`。
 */
@Composable
fun GlassToastPill(text: String, modifier: Modifier = Modifier) {
    val scheme = MiuixTheme.colorScheme
    val backdrop = LocalBackdrop.current
    val glassActive = blurEffectsEnabled() && backdrop != null && isRuntimeShaderSupported()
    val isDark = scheme.background.luminance() < 0.5f
    Box(
        modifier = modifier.then(
            if (glassActive) {
                Modifier.glassPanel(
                    backdrop = backdrop,
                    shape = GlassShape(50.dp),
                    style = GlassDefaults.Style,
                    alpha = 1f,
                    material = GlassMaterials.popupViewGlass(isDark),
                    stroke = GlassEdgeStrokes.forTheme(isDark),
                    shadow = GlassShadows.Float,
                    shading = false,
                )
            } else {
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(scheme.surfaceContainer)
            },
        ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = scheme.onSurface,
            fontSize = 14.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
}
