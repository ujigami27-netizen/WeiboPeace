package com.mibo.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.mibo.app.App
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

internal fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return ctx as? Activity
}

/**
 * The light page surface. The light scheme pairs a white card with this grey page; leaving the
 * page white made every card invisible and the app look like one flat sheet.
 */
private val LightPage = Color(0xFFF0F1F2)

/** 系统 Monet 色板的主色（基于当前壁纸生成，API 31+ 的 system_accent1 资源；本应用 minSdk 33 恒可用）。 */
fun systemMonetArgb(context: Context, dark: Boolean): Int {
    val resId = if (dark) {
        android.R.color.system_accent1_200
    } else {
        android.R.color.system_accent1_600
    }
    return context.resources.getColor(resId, context.theme)
}

/**
 * 莫奈（Material You 动态取色）全部 scheme 风格的主色。
 * 系统只暴露经典 Tonal Spot 一套色板，其余风格按 material-color-utilities 各 scheme
 * 的主色板参数（色相旋转/彩度）在 HSL 空间近似复刻，种子色取 system_accent1_500。
 * 0 经典2021 TonalSpot / 1 表现2025 Expressive / 2 鲜艳 Vibrant / 3 保真 Fidelity /
 * 4 内容 Content / 5 中性 Neutral / 6 单色 Monochrome / 7 彩虹 Rainbow / 8 果盘 FruitSalad
 */
fun monetStyleArgb(context: Context, style: Int, dark: Boolean): Int {
    if (style == 0) return systemMonetArgb(context, dark)
    val seed = context.resources.getColor(android.R.color.system_accent1_500, context.theme)
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(seed, hsv)
    // hueShift 度, saturation 目标饱和度（-1 = 保持种子）, lightValue, darkValue
    val (hueShift, sat, lightV, darkV) = when (style) {
        1 -> floatArrayOf(15f, 0.72f, 0.78f, 0.95f)   // Expressive: 主彩度48+色相旋转
        2 -> floatArrayOf(0f, 1.00f, 0.82f, 1.00f)    // Vibrant: 主彩度拉满
        3 -> floatArrayOf(0f, -1f, 0.72f, 0.92f)      // Fidelity: 保持种子彩度
        4 -> floatArrayOf(0f, -1f, 0.66f, 0.88f)      // Content: 同保真、明度更稳
        5 -> floatArrayOf(0f, 0.18f, 0.62f, 0.85f)    // Neutral: 主彩度12
        6 -> floatArrayOf(0f, 0.00f, 0.45f, 0.90f)    // Monochrome: 无彩度
        7 -> floatArrayOf(0f, 0.80f, 0.80f, 0.98f)    // Rainbow: 主彩度48、高饱和
        else -> floatArrayOf(-50f, 0.75f, 0.80f, 0.96f) // FruitSalad: 主色相-50
    }
    hsv[0] = (hsv[0] + hueShift + 360f) % 360f
    if (sat >= 0f) hsv[1] = sat
    hsv[2] = if (dark) darkV else lightV
    return android.graphics.Color.HSVToColor(hsv)
}

/**
 * 在保留中性页面与卡片底色的前提下，仅把强调色家族替换成莫奈取色得到的颜色。
 *
 * 直接走 Monet 种子色会把中性灰一起染偏，且高饱和颜色会被 MD3 压暗；这里只替换
 * primary / containerTheme / focus 等强调色槽位，保证取色与页面中性灰都准确。
 */
internal fun Colors.withAccent(
    accentArgb: Int,
    dark: Boolean,
): Colors {
    if (accentArgb == 0) return this
    val raw = Color(accentArgb or 0xFF000000.toInt())
    val primaryColor = if (dark && raw.luminance() < 0.10f) lerp(raw, Color.White, 0.25f) else raw
    val onPrimaryColor = if (primaryColor.luminance() > 0.55f) Color(0xE6000000) else Color.White
    val container = if (dark) lerp(primaryColor, Color.White, 0.22f) else primaryColor
    return copy(
        primary = primaryColor,
        onPrimary = onPrimaryColor,
        primaryVariant = primaryColor,
        onPrimaryVariant = lerp(primaryColor, Color.White, if (dark) 0.55f else 0.68f),
        disabledPrimary = primaryColor.copy(alpha = 0.30f),
        disabledOnPrimary = if (dark) Color(0xFF404040) else onPrimaryColor,
        disabledPrimaryButton = primaryColor.copy(alpha = 0.30f),
        disabledOnPrimaryButton = onPrimaryColor.copy(alpha = if (dark) 0.16f else 0.54f),
        disabledPrimarySlider = primaryColor.copy(alpha = 0.30f),
        primaryContainer = container,
        onPrimaryContainer = onPrimaryColor,
        tertiaryContainer = primaryColor.copy(alpha = if (dark) 0.25f else 0.15f),
        onTertiaryContainer = primaryColor,
        tertiaryContainerVariant = primaryColor.copy(alpha = if (dark) 0.25f else 0.15f),
        sliderKeyPointForeground = lerp(primaryColor, Color.White, if (dark) 0.30f else 0.43f),
    )
}

@Composable
fun isDarkTheme(): Boolean = when (App.settings.darkMode) {
    1 -> false
    2 -> true
    else -> isSystemInDarkTheme()
}

@Composable
fun MiboTheme(content: @Composable () -> Unit) {
    val mode = App.settings.darkMode
    // 强调色：莫奈全部风格（见 monetStyleArgb），默认 0 经典 2021。
    val accentMode = App.settings.accentMode
    val context = LocalContext.current
    val lightAccent = monetStyleArgb(context, accentMode, dark = false)
    val darkAccent = monetStyleArgb(context, accentMode, dark = true)
    val controller = remember(mode, accentMode, lightAccent, darkAccent) {
        ThemeController(
            colorSchemeMode = when (mode) {
                1 -> ColorSchemeMode.Light
                2 -> ColorSchemeMode.Dark
                else -> ColorSchemeMode.System
            },
            lightColors = lightColorScheme(background = LightPage)
                .withAccent(lightAccent, dark = false),
            darkColors = darkColorScheme()
                .withAccent(darkAccent, dark = true),
        )
    }
    val base = LocalDensity.current
    val scale = App.settings.fontScale
    val density = remember(base, scale) { Density(base.density, base.fontScale * scale) }

    MiuixTheme(controller = controller) {
        CompositionLocalProvider(LocalDensity provides density) {
            content()
        }
    }
}
