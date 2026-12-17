package com.mibo.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mibo.app.data.FollowTag
import com.mibo.app.ui.isDarkTheme
import top.yukonga.miuix.kmp.basic.Text

private class BadgeColors(val background: Color, val content: Color)

/** 关注标记的三档配色：特别橙、悄悄紫、本地青。按深浅色主题分别提供高对比实色容器，避免深色模式下刺眼。 */
private fun FollowTag.badgeColors(dark: Boolean): BadgeColors = if (dark) {
    when (this) {
        FollowTag.Special -> BadgeColors(Color(0xFF3E2610), Color(0xFFFFB76B))
        FollowTag.Secret -> BadgeColors(Color(0xFF2D1E4A), Color(0xFFCBB2FF))
        FollowTag.Local -> BadgeColors(Color(0xFF123632), Color(0xFF6FE3D5))
    }
} else {
    when (this) {
        FollowTag.Special -> BadgeColors(Color(0xFFFFE9D2), Color(0xFF9A3D00))
        FollowTag.Secret -> BadgeColors(Color(0xFFEFE6FF), Color(0xFF5B21B6))
        FollowTag.Local -> BadgeColors(Color(0xFFD9F2EC), Color(0xFF0B5F58))
    }
}

/**
 * 关注标记的小徽标（特别关注 / 悄悄关注 / 本地关注）：与 [MemberBadge] 共用高度与连续曲率圆角。
 */
@Composable
fun FollowTagBadge(
    tag: FollowTag,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    height: Dp = if (compact) CompactBadgeHeight else RegularBadgeHeight,
) {
    val colors = tag.badgeColors(isDarkTheme())
    val shape = badgeShape(compact)
    Box(
        modifier = modifier
            .height(height)
            .clip(shape)
            .background(colors.background)
            .padding(horizontal = if (compact) 4.dp else 5.dp)
            .testTag("follow_badge_${tag.key}"),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            tag.label,
            fontSize = if (compact) 8.sp else 9.sp,
            lineHeight = if (compact) 8.sp else 9.sp,
            fontWeight = FontWeight.Medium,
            color = colors.content,
            maxLines = 1,
            softWrap = false,
        )
    }
}

