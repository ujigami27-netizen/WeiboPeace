package com.mibo.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop as kyantLayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop as rememberKyantLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.mibo.app.App
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

/**
 * 液态玻璃（Kyant0 AndroidLiquidGlass，io.github.kyant0:backdrop，Apache-2.0）：
 * 与 Miuix backdrop 并行录制同一份页面内容，顶栏大胶囊、底栏、详情顶栏采样它做
 * vibrancy + blur + lens 折射。开关默认关，与「高透」互斥（开一个自动关另一个）；
 * 开关关或本通道未提供（未录制的页面）时回退现行 Miuix 玻璃。
 * 只在开关开时录制，关时零开销。
 */
val LocalLiquidBackdrop = compositionLocalOf<LayerBackdrop?> { null }

/** 液态玻璃是否生效：开关开且当前页面提供了 Kyant backdrop。 */
fun liquidGlassActive(backdrop: LayerBackdrop?): Boolean =
    App.settings.liquidGlass && backdrop != null

/**
 * 脚手架页（草稿 / 账号 / 发布 / 网页 / 登录 / 安全验证）的玻璃采样宿主：
 * 这类页顶栏占 Scaffold 槽位、内容不滚到栏下，没有可录的内容层给顶栏采样，
 * 此前液态开着也只能落实色。宿主在 Scaffold 背后垫一块全屏页面底色并行录制
 * Miuix 与 Kyant 两路 backdrop，再把两路 provide 给整页——顶栏与玻璃圆钮
 * 采样页面底色做折射（与详情等页顶栏压在纯底色上时同观感），
 * 内容本身不进录制层，WebView 不被录进图层、不会白屏。
 * 液态关时 Kyant 一路不录制；高透仍走组件内系统玻璃，不受影响。
 */
@Composable
fun PageGlassBackdropHost(content: @Composable () -> Unit) {
    val backdrop = rememberLayerBackdrop()
    val liquidBackdrop = rememberKyantLayerBackdrop()
    val liquidGlass = App.settings.liquidGlass
    val blur = blurEffectsEnabled()
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdropIf(blur, backdrop)
                .then(if (liquidGlass) Modifier.kyantLayerBackdrop(liquidBackdrop) else Modifier)
                .background(pageContainerColor()),
        )
        CompositionLocalProvider(
            LocalBackdrop provides if (blur) backdrop else null,
            LocalLiquidBackdrop provides if (liquidGlass) liquidBackdrop else null,
        ) {
            content()
        }
    }
}

/**
 * 液态玻璃面（强质感档，用户 2026-12-13 定）：vibrancy + blur 2dp（几乎不雾，
 * 背景轮廓透出来被折射弯曲）+ lens 折射带 20dp/折射量 40dp + depthEffect
 * （中心也有径向折射，水滴感）。色散静态关（官方只在按压/拖动时开，常开会
 * 一直有红蓝边）。表面染色 alpha 直接取「顶栏底栏透明度」滑杆的
 * barGlassAlpha（与 Miuix 玻璃、高透同一语义：透明度滑杆越大越透，
 * alpha = 1 − 透明度，默认透明度约 82% 时 alpha 约 0.176），滑杆实时调
 * 玻璃浓度。此前再乘
 * 0.18 封顶，滑杆全程染色只变 0–0.18，肉眼看不出、等于没生效。定义感
 * 靠三件套：Highlight 角度渐隐边缘光 alpha 拉满、外阴影
 * Shadow（半径 24dp、黑 12%）、内阴影 InnerShadow（半径 8dp）——纯白背景上
 * 折射本就弱，靠边缘光+内/外阴影立体。须挂在纯背景元素上（与
 * coolBarGlassPanel 同规矩），内容在上层另画。
 *
 * [pressProgress] 为按压进度 0~1（底栏/展开钮传入，其余调用点默认 0）：
 * 按下时折射量 40dp→52dp、色散打开，松开随弹簧回落——iOS 液态玻璃的
 * 标志性按压动作（玻璃胀起、折射与色散增强）。
 *
 * 折射率滑杆（设置「液态玻璃折射率」，0.5–2.0 倍，默认 1.0=现行定版）：
 * 折射量整体乘倍率（静态 20–80dp、按压 26–104dp），折射带宽按倍率平方根
 * 小幅跟随（约 14–28dp）——带宽若同倍率放大，2 倍时 40dp 带宽会盖满整条
 * 胶囊、边缘弯曲反而糊掉；平方根跟随保住边缘锐度。只影响液态玻璃模式。
 */
fun Modifier.liquidGlassPanel(
    backdrop: LayerBackdrop,
    cornerRadius: Dp,
    isDark: Boolean,
    pressProgress: Float = 0f,
): Modifier {
    // 染色浓度与透明度滑杆同语义（barGlassAlpha 已钳 0–1）；顶/底栏、展开
    // 圆钮等所有液态面板共用本函数，一并同步。指示胶囊是强调色衬底、非
    // 玻璃面，与另两套主题一致保持固定浓度。
    val tintAlpha = App.settings.barGlassAlpha
    val tint = if (isDark) Color.Black else Color.White
    val press = pressProgress.coerceIn(0f, 1f)
    // 现标定：滑杆 100% = 上一标定 60% 强度（最初定版 30%），实际折射倍率 = 滑杆值 × 0.3。
    val refraction = App.settings.liquidGlassRefraction.coerceIn(0.5f, 2f) * 0.3f
    return drawBackdrop(
        backdrop = backdrop,
        shape = { RoundedCornerShape(cornerRadius) },
        effects = {
            vibrancy()
            blur(2.dp.toPx())
            lens(
                refractionHeight = (20f * kotlin.math.sqrt(refraction)).dp.toPx(),
                refractionAmount = ((40f + 12f * press) * refraction).dp.toPx(),
                depthEffect = true,
                chromaticAberration = press > 0.05f,
            )
        },
        highlight = { Highlight.Default.copy(alpha = 1f) },
        shadow = { Shadow(radius = 24.dp, color = Color.Black.copy(alpha = 0.12f)) },
        innerShadow = { InnerShadow(radius = 8.dp) },
        onDrawSurface = {
            drawRect(tint.copy(alpha = tintAlpha))
        },
    )
}
