package com.mibo.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import androidx.compose.ui.graphics.luminance
import com.mibo.app.data.Membership
import com.mibo.app.ui.hdrGlassEdge
import com.mibo.app.App
import com.mibo.app.ui.LocalBackdrop
import com.mibo.app.ui.SystemGlassBackground
import com.mibo.app.ui.blurEffectsEnabled
import com.mibo.app.ui.coolBarGlassPanel
import com.mibo.app.ui.LocalLiquidBackdrop
import com.mibo.app.ui.liquidGlassActive
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import com.mibo.app.data.VerifiedKind
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun Avatar(
    url: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    verifiedKind: VerifiedKind = VerifiedKind.None,
) {
    val scheme = MiuixTheme.colorScheme
    Box(modifier = modifier.size(size)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(scheme.surfaceContainerHigh),
        ) {
            if (!url.isNullOrBlank()) {
                // 同一个人的头像在不同接口里地址形态会变（列表与详情是两个接口，
                // CDN 域名 / 尺寸 / 裁剪形式不同），地址一变 AsyncImage 就清空
                // painter 重拉：详情页种子换成详情数据那一刻，头像会空一帧再
                // 回来。下面常驻一层「上次成功加载的地址」：它从首帧就以种子
                // 地址入场并保持 Success，地址切换时新图在上面重拉的那一帧由
                // 它顶着，新图到位后它再跟到新地址（此时已被新图盖住，跟换的
                // 空帧看不见）。显示的始终是已解码的那张，不空帧。
                var settledUrl by remember { mutableStateOf(url) }
                val under = settledUrl
                if (!under.isNullOrBlank()) {
                    AsyncImage(
                        model = under,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onSuccess = { settledUrl = url },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        if (verifiedKind != VerifiedKind.None) {
            val badgeSize = (size.value * 0.36f).coerceIn(10f, 20f).dp
            VerifiedBadge(
                kind = verifiedKind,
                size = badgeSize,
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
    }
}

private val VerifiedGoldBg = Color(0xFFFFA000)
private val VerifiedBlueBg = Color(0xFF2B90FF)

/** 微博蓝V / 金V 圆形认证角标：外圈留一圈浅色描边与头像隔开，内绘白色居中 V 字。 */
@Composable
fun VerifiedBadge(
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    kind: VerifiedKind = VerifiedKind.Gold,
) {
    if (kind == VerifiedKind.None) return
    val scheme = MiuixTheme.colorScheme
    val fill = if (kind == VerifiedKind.Blue) VerifiedBlueBg else VerifiedGoldBg
    val ringColor = scheme.surfaceContainer
    Canvas(modifier = modifier.size(size)) {
        val radius = this.size.minDimension / 2f
        drawCircle(color = ringColor, radius = radius)
        val strokeRing = (this.size.minDimension * 0.08f).coerceAtLeast(1.dp.toPx())
        drawCircle(color = fill, radius = (radius - strokeRing).coerceAtLeast(1f))
        val w = this.size.width
        val h = this.size.height
        val vPath = Path().apply {
            moveTo(w * 0.31f, h * 0.34f)
            lineTo(w * 0.50f, h * 0.70f)
            lineTo(w * 0.69f, h * 0.34f)
        }
        drawPath(
            path = vPath,
            color = Color.White,
            style = Stroke(
                width = (this.size.minDimension * 0.145f).coerceAtLeast(1.3.dp.toPx()),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}

internal val CompactBadgeHeight = 14.dp
internal val RegularBadgeHeight = 16.dp

/** VIP / 关注标记 / 粉丝兜底徽标共用的圆角形状（原 COUI SquircleShape，Miuix 无 Shape 对应物，用圆角矩形近似）。 */
@Composable
internal fun badgeShape(compact: Boolean): Shape {
    val radius = if (compact) 4.dp else 5.dp
    return remember(radius) { RoundedCornerShape(radius) }
}

private data class MemberBadgeStyle(
    val background: Color,
    val content: Color,
    val tag: String,
    val prefix: String,
)

/** 微博会员标识：VIP / SVIP / VVIP，并附上实际等级数字（如 SVIP10、VVIP2、VIP3）。 */
@Composable
fun MemberBadge(
    membership: Membership,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    rank: Int = 0,
    height: Dp = if (compact) CompactBadgeHeight else RegularBadgeHeight,
) {
    val style = when (membership) {
        Membership.None -> return
        Membership.Vip -> MemberBadgeStyle(MemberVipRed, Color.White, "vip_badge_vip", "VIP")
        Membership.Svip -> MemberBadgeStyle(MemberSvipRed, Color.White, "vip_badge_svip", "SVIP")
        Membership.Vvip -> MemberBadgeStyle(MemberVvipBg, MemberVvipGold, "vip_badge_vvip", "VVIP")
    }
    val text = if (rank > 0) "${style.prefix}$rank" else style.prefix
    val shape = badgeShape(compact)
    Box(
        modifier = modifier
            .height(height)
            .clip(shape)
            .background(style.background)
            .padding(horizontal = if (compact) 4.dp else 5.dp)
            .testTag(style.tag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = if (compact) 8.sp else 9.sp,
            lineHeight = if (compact) 8.sp else 9.sp,
            fontWeight = FontWeight.Bold,
            color = style.content,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** 微博会员的品牌红；超级会员用更深的一档，VVIP 用黑金，三档并排一眼分开。 */
private val MemberVipRed = Color(0xFFE6162D)
private val MemberSvipRed = Color(0xFFC4000B)
private val MemberVvipBg = Color(0xFF231F20)
private val MemberVvipGold = Color(0xFFF5D17A)

/**
 * 复用 ColorOS 下拉刷新（`FullPagePullToRefresh`）的转圈进度条样式：
 * 无底环、270° 单段圆弧、两端圆角半球帽（[StrokeCap.Round]），按 1000ms 线性旋转一周。
 */
@Composable
fun MiboRefreshSpinner(
    modifier: Modifier = Modifier,
    color: Color = MiuixTheme.colorScheme.primary,
    size: Dp = 26.dp,
    strokeWidth: Dp = Dp.Unspecified,
) {
    val transition = rememberInfiniteTransition(label = "mibo_refresh_spinner")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "mibo_refresh_spinner_angle",
    )
    Canvas(modifier = modifier.size(size)) {
        val widthPx = if (strokeWidth != Dp.Unspecified) {
            strokeWidth.toPx()
        } else {
            this.size.minDimension / 10f
        }
        drawArc(
            color = color,
            startAngle = -90f + rotation,
            sweepAngle = 270f,
            useCenter = false,
            topLeft = Offset(widthPx / 2f, widthPx / 2f),
            size = ComposeSize(this.size.width - widthPx, this.size.height - widthPx),
            style = Stroke(width = widthPx, cap = StrokeCap.Round),
        )
    }
}

@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
        MiboRefreshSpinner()
    }
}

@Composable
fun EmptyState(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val scheme = MiuixTheme.colorScheme
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 56.dp, horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(44.dp), tint = scheme.onSurfaceSecondary)
            Spacer(Modifier.height(12.dp))
        }
        Text(
            text = text,
            color = scheme.onSurfaceSecondary,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun ErrorState(
    message: String,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = message,
            color = scheme.onSurfaceSecondary,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        TextButton(text = "重试", onClick = onRetry)
    }
}

/**
 * 分组小标题，直接用 Miuix [SmallTitle]。
 *
 * 它贴着下面那张卡片走，不站在两张卡片中间：在 8dp 项间距的列表里默认上留白 16dp、下留白 0dp，
 * 与上一组卡片的视觉距离是 24dp，与自己这一组只有 8dp。页面最顶上第一个分组传 `topPadding = 4.dp`，
 * 紧跟在页头卡片后面的传 `8.dp`。
 */
@Composable
fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 16.dp,
    topPadding: Dp = 16.dp,
    bottomPadding: Dp = 0.dp,
) {
    SmallTitle(
        text = text,
        modifier = modifier,
        insideMargin = PaddingValues(
            start = horizontalPadding,
            top = topPadding,
            end = horizontalPadding,
            bottom = bottomPadding,
        ),
    )
}

@Composable
fun ActionIcon(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MiuixTheme.colorScheme.onSurfaceSecondary,
    /** 只读流里按钮留着给人看计数，但不响应点击。 */
    enabled: Boolean = true,
    contentDescription: String? = null,
) {
    val color = if (enabled) tint else tint.copy(alpha = 0.38f)
    val shape = remember { RoundedCornerShape(8.dp) }
    Row(
        modifier = modifier
            .clip(shape)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
    ) {
        Icon(icon, contentDescription ?: text.ifBlank { null }, Modifier.size(17.dp), tint = color)
        if (text.isNotBlank()) {
            Text(text, fontSize = 12.sp, color = color)
        }
    }
}

/**
 * 顶栏文字按钮：高度与 [BackIconButton] 的正圆一致（40dp）。
 *
 * 原 COUI 版复用 SearchBarActionButton 的胶囊形状与焦散外光，底色取 HighlightedIconButton
 * 圆形材质的中心取样色；Miuix 无这两个组件，改为同底色的实色胶囊（底色见 [toolbarMaterialFill]），
 * 焦散与按下动效不再保留。
 */
@Composable
fun TopBarTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val scheme = MiuixTheme.colorScheme
    val backdrop = LocalBackdrop.current
    val isDark = scheme.background.luminance() < 0.5f
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressProgress by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 400f),
        label = "topBarTextPressProgress",
    )
    val glassActive = blurEffectsEnabled() && backdrop != null
    Box(
        modifier = modifier
            .height(40.dp)
            .graphicsLayer {
                val scale = 1f + 0.06f * pressProgress
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(50))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        SystemGlassBackground(
            cornerRadius = 20.dp,
            isDark = isDark,
            label = "top_bar_text_capsule",
            fallback = if (liquidGlassActive(LocalLiquidBackdrop.current) && backdrop != null) {
                Modifier.coolBarGlassPanel(backdrop, isDark, 20.dp, pressProgress = pressProgress)
            } else {
                Modifier.background(toolbarMaterialFill(), RoundedCornerShape(50))
            },
            modifier = Modifier.matchParentSize(),
        )
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = if (enabled) scheme.onBackground else scheme.onBackground.copy(alpha = 0.38f),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

/** 顶栏材质底色：和返回键的圆形底同一份取色（原 COUI 材质取样色以 Miuix 的 surfaceContainerHigh 近似）。 */
@Composable
private fun toolbarMaterialFill(): Color = MiuixTheme.colorScheme.surfaceContainerHigh

/**
 * 玻璃圆钮：与主页底栏圆钮同一套材质——系统玻璃开走系统玻璃，液态玻璃开走
 * 折射面板（折射率滑杆、按压胀大同步），高透开走 Miuix 玻璃，都关回实色盘。
 * 详情页返回/刷新用它，与顶底栏同步。
 */
@Composable
fun GlassCircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    glassLabel: String,
    onClick: () -> Unit,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier,
) {
    GlassCircleButton(glassLabel, onClick, size, modifier) {
        Icon(icon, contentDescription, Modifier.size(24.dp), tint = MiuixTheme.colorScheme.onSurface)
    }
}

@Composable
fun GlassCircleButton(
    glassLabel: String,
    onClick: () -> Unit,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    val backdrop = LocalBackdrop.current
    val isDark = scheme.background.luminance() < 0.5f
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressProgress by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 400f),
        label = "glassCirclePressProgress",
    )
    // 只在液态开时走折射面板（高透由 SystemGlassBackground 层承担）；
    // 两套都关保持原实色盘，不变成 Miuix 玻璃。
    val background = if (liquidGlassActive(LocalLiquidBackdrop.current) && backdrop != null) {
        Modifier.coolBarGlassPanel(backdrop, isDark, size / 2, pressProgress = pressProgress)
    } else {
        Modifier.background(
            scheme.surfaceContainer.copy(alpha = App.settings.barGlassAlpha),
            CircleShape,
        )
    }
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                val scale = 1f + 0.12f * pressProgress
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        SystemGlassBackground(
            cornerRadius = size / 2,
            isDark = isDark,
            label = glassLabel,
            fallback = background,
            modifier = Modifier.matchParentSize(),
        )
        content()
    }
}

@Composable
fun BackIconButton(glassLabel: String? = null, onClick: () -> Unit) {
    // 液态或高透任一开时全 app 返回键走玻璃圆钮同步；都关时保持原实色盘
    // （Miuix 玻璃小圆盘真机发黑，见下方注释，不回退到它）。
    if (glassLabel != null || liquidGlassActive(LocalLiquidBackdrop.current) ||
        App.settings.systemGlassExperimental
    ) {
        GlassCircleIconButton(MiuixIcons.Back, "返回", glassLabel ?: "back_circle", onClick)
        return
    }
    // 不用柔光玻璃：40dp 小圆盘在真机上会渲成近黑实心盘，图标又随主题走深色，
    // 压在浅色内容上发黑发闷（2026-12-10 用户截图点名）。改走确定性的浅磨砂盘：
    // 与文字钮同一份底色（surfaceContainerHigh）降到 75% 不透明 + 细描边，
    // 图标用 onSurface；深色模式下底色与图标都由主题推导，同样成立。
    val scheme = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(toolbarMaterialFill().copy(alpha = 0.75f))
            .border(1.dp, scheme.outline.copy(alpha = 0.35f), CircleShape)
            .hdrGlassEdge(20.dp, scheme.background.luminance() < 0.5f)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(MiuixIcons.Back, "返回", Modifier.size(24.dp), tint = scheme.onSurface)
    }
}

fun fmtCount(value: Int): String {
    if (value <= 0) return "0"
    if (value < 10000) return value.toString()
    val wan = value / 10000.0
    return if (wan >= 100) "${wan.toInt()}万" else String.format("%.1f万", wan)
}

/** Miuix PullToRefresh 的 refreshTexts 顺序：下拉 / 松开 / 刷新中 / 完成。 */
val FullPageRefreshTexts: List<String> = listOf(
    "下拉刷新",
    "松开刷新",
    "刷新中…",
    "刷新完成",
)

/** How long the success hint stays up before the page rebounds; COUI's 800ms default drags. */
const val FullPageRefreshHoldMillis = 200L

@Composable
fun navBottomPadding(): Dp =
    androidx.compose.foundation.layout.WindowInsets.navigationBars
        .asPaddingValues()
        .calculateBottomPadding()
