package com.mibo.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 严格遵循 Miuix 官方页面底色规范：
 * 浅色为 #F7F7F7（承载 #FFFFFF 卡片），深色为 #000000 纯黑（承载 #242424 卡片）。
 */
@Composable
fun pageContainerColor(): Color = MiuixTheme.colorScheme.background
