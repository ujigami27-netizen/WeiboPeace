package com.mibo.app.screen

import android.Manifest
import android.content.Context
import android.content.pm.ActivityInfo
import android.view.WindowManager
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect as AndroidRect
import android.media.AudioManager
import android.os.Build
import java.io.File
import org.json.JSONObject
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.view.View
import android.widget.Toast
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp as colorLerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.mibo.app.ui.findActivity
import com.mibo.app.ui.isDarkTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme
import coil3.BitmapImage
import coil3.compose.AsyncImage
import coil3.decode.DataSource
import coil3.imageLoader
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.maxBitmapSize
import coil3.size.Size
import com.mibo.app.App
import com.mibo.app.data.Api
import com.mibo.app.data.Pic
import com.mibo.app.data.ProbeLog
import com.mibo.app.data.ProfileWebFallbackException
import com.mibo.app.data.VideoQuality
import com.mibo.app.data.WEIBO_PROFILE_EDIT_URL
import com.mibo.app.ui.MiboIcons
import com.mibo.app.ui.MiboPredictiveBackHandler
import com.mibo.app.ui.ImageExitLandedProgress
import com.mibo.app.ui.ImageOrigins
import com.mibo.app.ui.LocalImageOrigins
import com.mibo.app.ui.LocalBackdrop
import com.mibo.app.ui.LocalRouteTransition
import com.mibo.app.ui.LongImageAspect
import com.mibo.app.ui.NavState
import com.mibo.app.ui.Route
import com.mibo.app.ui.blurEffectsEnabled
import com.mibo.app.ui.isWeiboLiveLink
import com.mibo.app.ui.layerBackdropIf
import com.mibo.app.ui.openExternalUrl
import com.mibo.app.ui.resolveWeiboLink
import com.mibo.app.ui.ThumbBounds
import com.mibo.app.ui.unwrapWeiboLink
import com.mibo.app.ui.components.AvatarCropDialog
import com.mibo.app.ui.components.MiboRefreshSpinner
import com.mibo.app.ui.components.ConfirmDialog
import com.mibo.app.ui.components.SaveHud
import com.mibo.app.ui.components.SaveImageItem
import com.mibo.app.ui.components.SaveImagesMenu
import com.mibo.app.ui.components.downloadMediaToFile
import com.mibo.app.ui.components.extractIntentFallbackUrl
import com.mibo.app.ui.components.liveMediaCacheFile
import com.mibo.app.ui.components.originalSize
import com.mibo.app.ui.components.rememberImageSaveState
import com.mibo.app.ui.hyperGlassMaterial
import com.mibo.app.ui.SystemGlassBackground
import com.mibo.app.ui.coolBarGlassPanel
import com.mibo.app.ui.LocalLiquidBackdrop
import com.mibo.app.ui.liquidGlassActive
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.ListPopupDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassMaterials
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Lock
import top.yukonga.miuix.kmp.icon.extended.Recent
import top.yukonga.miuix.kmp.overlay.OverlayCascadingListPopup
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.LocalDismissState
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.icon.extended.Download
import top.yukonga.miuix.kmp.icon.extended.Edit
import top.yukonga.miuix.kmp.icon.extended.Pause
import top.yukonga.miuix.kmp.icon.extended.Play
import androidx.compose.ui.graphics.shadow.Shadow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import com.kyant.backdrop.backdrops.layerBackdrop as kyantLayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop as rememberKyantLayerBackdrop

private const val MaxZoom = 5f
private const val DoubleTapZoom = 2.5f

// A flick down a long strip carries on after the finger is lifted; below this speed it is just a
// slow drag and stops where it is.
private const val FlingMinVelocity = 350f

// Pinching below the resting size is allowed so the picture does not feel walled in, but only by
// this much and only at this fraction of the pinch's pace; letting go springs it back.
private const val MinZoom = 0.5f
private const val ReboundResistance = 0.5f

// Ceiling on a long strip's decoded pixels, so that a very long one cannot exhaust the heap.
private const val MaxDecodePixels = 12_000_000

// Below this the picture counts as unzoomed, so float residue from pinching never blocks a swipe.
private const val ZoomEpsilon = 0.01f

// Double tap and toggle zoom animation duration.
private const val ZoomMillis = 220

// 看图页与视频播放页控件统一使用与视频页相同的 36dp 高度与 MediaIconButton 材质体系。
private val MediaControlHeight = 36.dp

/**
 * The ramp the viewer's chrome sits on. A photo can be white right up to the status bar, and the
 * chips alone cannot darken the strip behind them, so the top of the picture gets the same
 * treatment as the reference viewer's gradient app bar: black at the screen edge, still present
 * under the bar, and gone by the time the fade band below the controls ends.
 */
private val ChromeScrim = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.55f),
    0.62f to Color.Black.copy(alpha = 0.32f),
    1f to Color.Transparent,
)

/** How far the scrim keeps fading below the controls before it reaches transparent. */
private val ScrimTail = 34.dp

/**
 * Viewer system bars.
 *
 * The gallery keeps the status bar up while the controls are up and drops it together with them, so
 * "hide the chrome" is one gesture that hides everything. Entering the viewer no longer hides the
 * bar behind the feed's back, which is what made the bar slide in on the way out.
 */
@Composable
private fun ViewerSystemBars(visible: Boolean) {
    val context = LocalContext.current
    val darkTheme = isDarkTheme()
    val window = remember(context) { context.findActivity()?.window }
    val controller = remember(window) {
        window?.let { WindowCompat.getInsetsController(it, it.decorView) }
    }
    LaunchedEffect(controller, visible) {
        controller ?: return@LaunchedEffect
        // The scrim is black whatever the photo does, so the bar's glyphs stay light instead of
        // following the picture's top edge.
        controller.isAppearanceLightStatusBars = false
        if (visible) {
            controller.show(WindowInsetsCompat.Type.statusBars())
        } else {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.statusBars())
        }
    }
    DisposableEffect(controller, darkTheme) {
        onDispose {
            // Hand the bar back exactly as the activity's edge-to-edge style would have it.
            controller?.let {
                it.isAppearanceLightStatusBars = !darkTheme
                it.show(WindowInsetsCompat.Type.statusBars())
            }
        }
    }
}

/**
 * 与视频页 [MediaIconButton] 共用同一套材质的胶囊控件，用于图片页与视频页的胶囊按钮及提示。
 * 材质：有 backdrop 且模糊开启时用与底栏同一套 OS4 柔光玻璃（glassPanel + 薄玻璃 +
 * 边缘柔光描边，浓度跟随「顶栏与底栏透明度」），否则退回半透明填充；
 * 按压缩放与提亮两种材质下都保留，亮色模式下填充材质另有一层柔和投影。
 * [fixedLight] 时恒浅色柔光：不随主题取色，玻璃下另垫恒定白洗、字形恒深色，
 * 底图是纯黑时也保持浅色磨砂观感（看图页顶栏用）。
 */
@Composable
private fun MediaMaterialPill(
    modifier: Modifier = Modifier,
    height: Dp = MediaControlHeight,
    horizontalPadding: Dp = 14.dp,
    onClick: (() -> Unit)? = null,
    fixedLight: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    val isDark = if (fixedLight) false else scheme.background.luminance() < 0.5f
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressProgress by animateFloatAsState(
        targetValue = if (onClick != null && pressed) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "mediaMaterialPillPress",
    )
    // 按压缩放与提亮幅度取原 COUI 默认值的近似：缩到 0.96、填充与内容各提亮一档。
    val scale = 1f - (1f - 0.96f) * pressProgress
    val baseFill = if (isDark) Color.Black else Color.White
    val fillColor = colorLerp(baseFill, Color.White, 0.12f * pressProgress)
        .copy(alpha = if (fixedLight) 0.78f else 0.42f)
    // 固定浅色时字形恒深色：常规提亮是往白色方向走的，浅底上会把字形冲淡，故跳过。
    val contentColor = if (fixedLight) {
        Color(0xFF1A1A1A)
    } else {
        colorLerp(
            scheme.onBackground,
            Color.White,
            0.2f * pressProgress,
        )
    }
    val currentOnClick by rememberUpdatedState(onClick)
    val pillShape = RoundedCornerShape(50)
    val clickableModifier = remember(onClick != null, interactionSource) {
        if (onClick != null) {
            Modifier.clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = { currentOnClick?.invoke() },
            )
        } else {
            Modifier
        }
    }

    val backdrop = LocalBackdrop.current
    val glassActive = blurEffectsEnabled() && backdrop != null
    val materialModifier = if (blurEffectsEnabled() && backdrop != null) {
        // 液态开走折射面板（按压/折射率同步），高透由下方 SystemGlassBackground 层承担，
        // 两套都关保持原 Miuix 玻璃参数不变。
        val glass = if (liquidGlassActive(LocalLiquidBackdrop.current)) {
            Modifier.coolBarGlassPanel(backdrop, isDark, 50.dp, pressProgress = pressProgress)
        } else Modifier.glassPanel(
            backdrop = backdrop,
            shape = GlassShape(50.dp),
            style = GlassDefaults.Style,
            alpha = 1f,
            material = GlassMaterials.puredThinGlass(isDark),
            stroke = GlassEdgeStrokes.forTheme(isDark),
            shadow = null,
            shading = false,
        )
        // 薄玻璃的明度来自被模糊的底图，垫纯黑时整颗钮会沉成黑色；固定浅色先在玻璃下
        // 垫一层恒定白洗，玻璃只负责磨砂质感，观感不再随底图明暗变。
        if (fixedLight) {
            Modifier.clip(pillShape).background(Color.White.copy(alpha = 0.5f)).then(glass)
        } else {
            glass
        }
    } else {
        Modifier.clip(pillShape).background(fillColor)
    }

    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Box(
            modifier = modifier
                .height(height)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .then(
                    if (!isDark && !glassActive) {
                        Modifier.dropShadow(
                            shape = pillShape,
                            shadow = Shadow(radius = 12.dp, color = Color.Black, alpha = 0.18f),
                        )
                    } else {
                        Modifier
                    },
                )
                .then(clickableModifier),
            contentAlignment = Alignment.Center,
        ) {
            SystemGlassBackground(
                cornerRadius = 50.dp,
                isDark = isDark,
                label = "media_pill",
                fallback = materialModifier,
                modifier = Modifier.matchParentSize(),
            )
            Box(
                modifier = Modifier
                    .height(height)
                    .padding(horizontal = horizontalPadding),
                contentAlignment = Alignment.Center,
                content = content,
            )
        }
    }
}

/**
 * 正方形图标按钮：原 COUI HighlightedIconButton 的替代，与 [MediaMaterialPill] 共用材质，
 * 边长即胶囊高度、内容居中。
 */
@Composable
private fun MediaIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = MediaControlHeight,
    fixedLight: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    MediaMaterialPill(
        modifier = modifier.size(size),
        height = size,
        horizontalPadding = 0.dp,
        onClick = onClick,
        fixedLight = fixedLight,
        content = content,
    )
}

/**
 * 媒体分辨率徽标：视频播放页与看图页共用同一组件与样式（全圆角、白 14% 底、白字
 * 11sp Medium），显示实际分辨率（如 1920×1080），视频页的文案另带帧率。
 */
@Composable
private fun ResolutionBadge(text: String) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
fun ImageViewerScreen(
    nav: NavState,
    pics: List<Pic>,
    index: Int,
    editableAvatar: Boolean = false,
) {
    var avatarOverride by remember { mutableStateOf<String?>(null) }
    val effectivePics = remember(pics, avatarOverride) {
        val override = avatarOverride
        if (editableAvatar && !override.isNullOrBlank() && pics.isNotEmpty()) {
            listOf(pics[0].copy(thumb = override, large = override)) + pics.drop(1)
        } else {
            pics
        }
    }
    val urls = effectivePics.map { it.large }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val transition = LocalRouteTransition.current
    val origins = LocalImageOrigins.current
    val density = LocalDensity.current.density
    val frame = remember { ViewerFrame() }
    // 退场幽灵快照：分页器每帧录进此层，pop 后条目移除、Root 只绘制此层播缩回。
    val exitSnapshot = rememberGraphicsLayer()
    remember(effectivePics) {
        effectivePics.forEach { pic ->
            if (pic.width > 0 && pic.height > 0 && pic.large !in frame.aspects) {
                frame.aspects[pic.large] = pic.width.toFloat() / pic.height
            }
        }
        true
    }
    // 这条曲线只在宿主自己驱动进场时才有；没有它（比如直接渲染）就当作已经落定。
    val progress: () -> Float = remember(transition) { transition?.progress ?: { 1f } }
    val transitionOffset: () -> Offset = remember(transition) { transition?.offset ?: { Offset.Zero } }

    var chrome by remember { mutableStateOf(true) }
    // 解码固定按原图规格（全尺寸解码、长图切片），不再提供画质切换；
    // 加载地址默认走最高画质档，与解码规格无关（见 ZoomableImage 的 targetUrl）。
    val original = true
    var menu by remember { mutableStateOf(false) }
    var avatarMoreOpen by remember { mutableStateOf(false) }
    var pendingCropUri by remember { mutableStateOf<Uri?>(null) }
    var uploadingAvatar by remember { mutableStateOf(false) }
    var avatarFallbackMessage by remember { mutableStateOf<String?>(null) }
    val avatarPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) pendingCropUri = uri
    }
    var menuPress by remember { mutableStateOf<Offset?>(null) }
    // 保存原图 / 一键保存原图与信息流共用同一套队列，HUD 和权限也一起管。
    val saver = rememberImageSaveState()

    val start = index.coerceIn(0, (urls.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(initialPage = start) { urls.size }
    val current = urls.getOrNull(pagerState.currentPage).orEmpty()

    val currentPic = effectivePics.getOrNull(pagerState.currentPage)
    val viewerOwner = remember { Any() }

    // 记下正在看的是哪一张：被它盖住的那枚缩略图角标要等这一页撤走再淡回来，别的缩略图不动。
    val transitionExiting = transition?.exiting?.invoke() == true
    SideEffect {
        val host = frame.host
        val live = if (host != null && !frame.zoomed) {
            origins.boundsOf(current, host, density)?.also { frame.thumbs[current] = it }
        } else {
            null
        }
        val thumb = live ?: current.takeIf { !frame.zoomed }?.let { frame.thumbs[it] }
        val aspect = frame.aspects[current] ?: thumb?.aspect
        val w = frame.boxSize.width.toFloat()
        val h = frame.boxSize.height.toFloat()
        val effectiveAspect = aspect ?: thumb?.rect?.let { if (it.height > 0f) it.width / it.height else null }
        val rest = if (w > 0f && h > 0f && effectiveAspect != null) restSize(w, h, effectiveAspect) else null
        val hasThumb = thumb != null && rest != null
        transition?.onHasReturnTarget?.invoke(hasThumb)
        transition?.onExitGhost?.invoke(
            current.takeIf { it.isNotEmpty() },
            if (hasThumb) thumb?.rect else null,
            // 静止画面矩形：普通图居中 Fit、长图顶对齐（restPosition 的落点），
            // 幽灵起始帧按此画，不再 Crop 铺满全屏先跳一下。
            rest?.let {
                val left = (w - it.width) / 2f
                val top = if (it.height > h + 0.5f) 0f else (h - it.height) / 2f
                Rect(left, top, left + it.width, top + it.height)
            },
            thumb?.cornerRadius ?: 0f,
            rest != null && h > 0f && rest.height > h + 0.5f,
        )
        origins.beginViewing(viewerOwner, if (transitionExiting && !hasThumb) null else current)
    }
    DisposableEffect(viewerOwner) { onDispose { origins.endViewing(viewerOwner) } }
    // 查看器期间窗口回 SDR 色彩模式，免得 HDR 把图片压暗发灰（见 App.mediaViewerCount）。
    DisposableEffect(Unit) {
        App.onMediaViewerOpened()
        onDispose { App.onMediaViewerClosed() }
    }

    ViewerSystemBars(visible = chrome)

    // 长按菜单打开时，优先拦截返回键以收起菜单
    BackHandler(enabled = menu) {
        menu = false
    }

    // 菜单未展开时，受设置中「预测性返回手势」开关控制：
    // 开启时跟手随侧滑进度实时缩放退出，关闭时按普通返回抬手退出。
    if (!menu) {
        MiboPredictiveBackHandler(nav)
    }

    val backdrop = rememberLayerBackdrop()
    val liquidBackdrop = rememberKyantLayerBackdrop()
    val liquidGlass = App.settings.liquidGlass

    Box(
        Modifier
            .fillMaxSize()
            .onPlaced { frame.host = it }
            .onSizeChanged { frame.boxSize = it },
    ) {
        // 下面那一页要一直看得见，黑色底随进度变化：画面是从缩略图长出来的，
        // 退场时也能透出背后的原页面。
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    // 退场按重映射后的绘制进度走：落位线处黑底恰好归零，
                    // 不在条目移除那一帧留下 0.04 的整屏亮度台阶。
                    val bgAlpha = if (transitionExiting) exitVisualProgress(progress()) else progress()
                    if (bgAlpha > 0f) drawRect(Color.Black, alpha = bgAlpha)
                },
        )

        HorizontalPager(
            state = pagerState,
            pageSpacing = 16.dp,
            beyondViewportPageCount = 1,
            userScrollEnabled = urls.size > 1 && !transitionExiting,
            modifier = Modifier
                .fillMaxSize()
                .layerBackdropIf(blurEffectsEnabled(), backdrop)
                .then(if (liquidGlass) Modifier.kyantLayerBackdrop(liquidBackdrop) else Modifier)
                .drawWithContent {
                    exitSnapshot.record(
                        density = this,
                        layoutDirection = layoutDirection,
                        size = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                    ) {
                        this@drawWithContent.drawContent()
                    }
                    drawLayer(exitSnapshot)
                },
        ) { page ->
            // Only the visible page decodes at full resolution; preloading neighbours that way
            // would hold several full-size bitmaps at once.
            var pageAnchor by remember { mutableStateOf(Offset.Zero) }
            Box(
                Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { pageAnchor = it.positionInWindow() },
            ) {
                val pagePic = effectivePics[page]
                ZoomableImage(
                    url = urls[page],
                    live = if (pagePic.isVideo) "" else pagePic.live,
                    videoUrl = if (pagePic.isVideo) pagePic.videoUrl else "",
                    videoOid = if (pagePic.isVideo) pagePic.videoOid else "",
                    videoAltUrl = if (pagePic.isVideo) pagePic.videoAltUrl else "",
                    thumbModel = origins.modelOf(urls[page]),
                    thumbCacheKey = origins.cacheKeyOf(urls[page]),
                    original = original,
                    preserveUrl = pagePic.preserveUrl,
                    isCurrent = pagerState.currentPage == page,
                    isSettledElsewhere = pagerState.settledPage != page,
                    isPagerScrolling = { abs(pagerState.currentPageOffsetFraction) > 0.01f },
                    progress = progress,
                    transitionOffset = transitionOffset,
                    origins = origins,
                    frame = frame,
                    chromeVisible = chrome,
                    onTap = { chrome = !chrome },
                    onExit = { nav.pop() },
                    onLongPress = { local ->
                        if (!pagePic.isVideo && !saver.saving) {
                            menuPress = pageAnchor + local
                            menu = true
                            chrome = true
                        }
                    },
                    onFeedback = saver::flash,
                    onFallbackVideoRoute = {
                        nav.push(
                            Route.Video(
                                pagePic.videoUrl,
                                pagePic.videoTitle,
                                isWeiboLiveLink(pagePic.videoUrl),
                                pagePic.videoAltUrl,
                                pagePic.videoOid,
                            ),
                        )
                    },
                )
            }
        }

        if (chrome) {
            CompositionLocalProvider(
                LocalBackdrop provides if (blurEffectsEnabled()) backdrop else null,
                LocalLiquidBackdrop provides if (liquidGlass) liquidBackdrop else null,
            ) {
                // The bar is up now, so its inset is real; the cutout still has to be unioned in
                // for landscape and for devices that report them separately.
                val topInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout)
                // 顶栏只在进场后半段出现、退场开头就消失，不会跟着画面一起缩小。
                // 底下的实况标记也走这条曲线，否则返回时它会留到动画结束才不见。
                val chromeFade: () -> Float = {
                    ((progress() - ChromeFadeStart) / (1f - ChromeFadeStart)).coerceIn(0f, 1f)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = chromeFade() }
                        .align(Alignment.TopCenter)
                        // Drawn before the insets and the bar's own padding, so the ramp starts at
                        // the very top of the screen and runs [ScrimTail] past the controls.
                        .background(ChromeScrim)
                        .windowInsetsPadding(topInsets)
                        .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = ScrimTail),
                ) {
                    // 页码不用胶囊底衬，只留一行白字居中（用户 2026-12-01 定）；顶栏不再放
                    // 返回键与下载键：退出走返回手势/单击/拖拽，保存走长按菜单。
                    Box(Modifier.align(Alignment.Center)) {
                        Text(
                            "${pagerState.currentPage + 1} / ${urls.size}",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }

                    if (currentPic?.isVideo != true) {
                        Row(
                            modifier = Modifier.align(Alignment.CenterEnd),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (editableAvatar) {
                                val menuScheme = MiuixTheme.colorScheme
                                Box {
                                    MediaIconButton(
                                        size = MediaControlHeight,
                                        fixedLight = true,
                                        onClick = { avatarMoreOpen = true },
                                    ) {
                                        val dotColor = LocalContentColor.current
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                            modifier = Modifier
                                                .semantics { contentDescription = "更多" }
                                                .testTag("image_viewer_more"),
                                        ) {
                                            repeat(3) {
                                                Box(
                                                    Modifier
                                                        .size(3.5.dp)
                                                        .clip(CircleShape)
                                                        .background(dotColor),
                                                )
                                            }
                                        }
                                    }
                                    OverlayCascadingListPopup(
                                        show = avatarMoreOpen,
                                        entries = listOf(
                                            DropdownEntry(
                                                items = listOf(
                                                    DropdownItem(
                                                        text = "编辑头像",
                                                        icon = { iconModifier ->
                                                            Box(iconModifier, contentAlignment = Alignment.Center) {
                                                                Icon(
                                                                    imageVector = MiuixIcons.Edit,
                                                                    contentDescription = "编辑",
                                                                    modifier = Modifier.size(18.dp),
                                                                    tint = menuScheme.onSurfaceContainer,
                                                                )
                                                            }
                                                        },
                                                        onClick = {
                                                            avatarMoreOpen = false
                                                            avatarPicker.launch(
                                                                PickVisualMediaRequest(
                                                                    ActivityResultContracts.PickVisualMedia.ImageOnly,
                                                                ),
                                                            )
                                                        },
                                                    ),
                                                    DropdownItem(
                                                        text = "保存原图",
                                                        icon = { iconModifier ->
                                                            Box(iconModifier, contentAlignment = Alignment.Center) {
                                                                Icon(
                                                                    imageVector = MiuixIcons.Download,
                                                                    contentDescription = null,
                                                                    modifier = Modifier.size(18.dp),
                                                                    tint = menuScheme.onSurfaceContainer,
                                                                )
                                                            }
                                                        },
                                                        onClick = {
                                                            avatarMoreOpen = false
                                                            saver.saveOne(
                                                                SaveImageItem(
                                                                    url = current,
                                                                    liveUrl = currentPic?.live.orEmpty(),
                                                                    preserveUrl = currentPic?.preserveUrl == true,
                                                                ),
                                                            )
                                                        },
                                                    ),
                                                ),
                                            ),
                                        ),
                                        popupPositionProvider = ListPopupDefaults.DropdownPositionProvider,
                                        onDismissRequest = { avatarMoreOpen = false },
                                    )
                                }
                            }
                        }
                    }
                }

                // 分辨率徽标：与视频播放页同款组件（ResolutionBadge），居中挂在顶栏下方，
                // 与视频页「按钮行 + 下方居中徽标行」的版式对齐。数值优先用实际解码尺寸：
                // 接口声明的 large 宽高只是标称值，与实际文件可以不一致（4K 图标称
                // 1706×960、/large/ 文件实为 3840×2160）；还没解码出来时先用声明值，
                // 两者都没有（如链接凑图）时不显示。混排视频项点开走视频播放页，自有徽标。
                val badgePic = currentPic
                val badgeDecoded = frame.decoded[current]
                if (badgePic != null && !badgePic.isVideo &&
                    (badgeDecoded != null || (badgePic.width > 0 && badgePic.height > 0))
                ) {
                    Box(
                        Modifier
                            .align(Alignment.TopCenter)
                            .graphicsLayer { alpha = chromeFade() }
                            .windowInsetsPadding(topInsets)
                            .padding(top = 10.dp + MediaControlHeight + 4.dp),
                    ) {
                        ResolutionBadge(
                            badgeDecoded?.let { "${it.width}×${it.height}" }
                                ?: "${badgePic.width}×${badgePic.height}",
                        )
                    }
                }

                // 实况标记（左下角）与声音开关（右下角）：与顶部控件共用同一套 MediaIconButton 胶囊材质。
                if (currentPic?.isLive == true) {
                    val liveSound = App.settings.livePhotoSound
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .graphicsLayer { alpha = chromeFade() }
                            .navigationBarsPadding()
                            .padding(start = 12.dp, bottom = 12.dp),
                    ) {
                        LivePill()
                    }
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .graphicsLayer { alpha = chromeFade() }
                            .navigationBarsPadding()
                            .padding(end = 12.dp, bottom = 12.dp),
                    ) {
                        MediaIconButton(
                            size = MediaControlHeight,
                            modifier = Modifier.testTag("live_photo_sound_toggle"),
                            onClick = {
                                val next = !liveSound
                                App.settings.applyLivePhotoSound(next)
                                saver.flash(if (next) "已开启实况声音" else "已静音实况")
                            },
                        ) {
                            Icon(
                                imageVector = if (liveSound) MiboIcons.VolumeOn else MiboIcons.VolumeOff,
                                contentDescription = if (liveSound) "实况静音" else "开启实况声音",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }

        val saveItems = remember(effectivePics) {
            effectivePics.filterNot { it.isVideo }.map {
                SaveImageItem(url = it.large, liveUrl = it.live, preserveUrl = it.preserveUrl)
            }
        }
        val saveIndex = effectivePics.take(pagerState.currentPage).count { !it.isVideo }

        // 长按呼出的就是那个窗口下拉菜单，按手指位置弹在看图页之上。
        SaveImagesMenu(
            items = if (menu) saveItems else null,
            index = saveIndex,
            press = menuPress,
            onDismiss = { menu = false },
            state = saver,
        )

        // 看图页自身的保存 / 切原图 / 静音提示浮字。
        SaveHud(saver)

        pendingCropUri?.let { cropUri ->
            AvatarCropDialog(
                sourceUri = cropUri,
                uploading = uploadingAvatar,
                onDismiss = { if (!uploadingAvatar) pendingCropUri = null },
                onConfirm = { bytes, cropWidth ->
                    if (!uploadingAvatar) {
                        uploadingAvatar = true
                        scope.launch {
                            runCatching {
                                App.repo.updateAvatar(bytes = bytes, cropWidth = cropWidth)
                            }.onSuccess { updated ->
                                pendingCropUri = null
                                if (updated.avatar.isNotBlank()) avatarOverride = updated.avatar
                                App.toast("头像已更新")
                            }.onFailure { err ->
                                if (err is ProfileWebFallbackException) {
                                    pendingCropUri = null
                                    avatarFallbackMessage = err.message
                                } else {
                                    App.toast(err.message ?: "更换头像失败")
                                }
                            }
                            uploadingAvatar = false
                        }
                    }
                },
            )
        }

        avatarFallbackMessage?.let { msg ->
            ConfirmDialog(
                title = "未能直接上传头像",
                message = "$msg。是否打开微博网页版编辑资料？",
                confirmText = "打开网页版",
                onDismiss = { avatarFallbackMessage = null },
                onConfirm = {
                    avatarFallbackMessage = null
                    nav.pop()
                    nav.push(Route.Web(WEIBO_PROFILE_EDIT_URL, "编辑资料"))
                },
            )
        }
    }
}

/** 看图页停住时顶栏左下角那颗「实况」胶囊，也是退场那枚标记的起点。 */
@Composable
private fun LivePill() {
    MediaMaterialPill {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = painterResource(com.mibo.app.R.drawable.ic_live_photo),
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = LocalContentColor.current,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "实况",
                color = LocalContentColor.current,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

/** 看图页打开时顺手下的静图和实况视频，与保存链路共用同一缓存路径，清缓存时一起删。 */
private fun mediaCacheFile(context: Context, url: String, ext: String): File =
    liveMediaCacheFile(context, url, ext)

private suspend fun cacheMedia(context: Context, url: String, dest: File): File? =
    downloadMediaToFile(url, dest)

private suspend fun cacheImageFile(context: Context, url: String): File? = withContext(Dispatchers.IO) {
    if (!url.startsWith("http://") && !url.startsWith("https://")) {
        return@withContext File(url).takeIf { it.exists() && it.length() > 0L }
    }
    val dest = mediaCacheFile(context, url, "img")
    if (dest.length() > 0L) return@withContext dest
    val fromDiskCache = runCatching {
        context.imageLoader.diskCache?.openSnapshot(url)?.use { snapshot ->
            val src = snapshot.data.toFile()
            if (src.length() > 0L) {
                val tmp = File(dest.parentFile, dest.name + ".part")
                src.copyTo(tmp, overwrite = true)
                if (!tmp.renameTo(dest)) tmp.copyTo(dest, overwrite = true).also { tmp.delete() }
                dest
            } else null
        }
    }.getOrNull()
    if (fromDiskCache != null) return@withContext fromDiskCache
    cacheMedia(context, url, dest)
}

@Composable
private fun ZoomableImage(
    url: String,
    live: String,
    videoUrl: String = "",
    videoOid: String = "",
    videoAltUrl: String = "",
    thumbModel: String?,
    thumbCacheKey: MemoryCache.Key?,
    original: Boolean,
    preserveUrl: Boolean,
    isCurrent: Boolean,
    isSettledElsewhere: Boolean,
    isPagerScrolling: () -> Boolean,
    progress: () -> Float,
    transitionOffset: () -> Offset,
    origins: ImageOrigins,
    frame: ViewerFrame,
    chromeVisible: Boolean,
    onTap: () -> Unit,
    onExit: () -> Unit,
    onLongPress: (Offset) -> Unit,
    onFeedback: (String) -> Unit = {},
    onFallbackVideoRoute: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var box by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    // Whether the picture has been put at its resting position yet; until the box and the shape are
    // both known there is nothing to place it against.
    var placed by remember(url) { mutableStateOf(false) }
    // The animation running after the fingers leave: a flick's carry-on, or a rebound from a pinch
    // that went under the resting size.
    val glide = remember { mutableStateOf<Job?>(null) }
    val remote = url.startsWith("http://") || url.startsWith("https://")
    // 默认看最高画质档（large），加载失败回退原始地址。
    // 宿主固定传 original=true 只管解码规格，URL 选择不要按 original 分流（上一版踩过这个坑）。
    var urlStage by remember(url) { mutableIntStateOf(0) }
    val targetUrl = when {
        preserveUrl -> url
        urlStage == 0 -> originalSize(url)
        else -> url
    }
    var loaded by remember(url) { mutableStateOf(false) }
    // 保留上一张已解码的 Painter 与缓存键，切原图或重解码时垫在下面，不出现空白闪烁。
    var settledPainter by remember(url) { mutableStateOf<Painter?>(null) }
    var lastCacheKey by remember(url) { mutableStateOf<MemoryCache.Key?>(null) }
    // 首帧同步从 Coil 内存缓存取缩略图 Bitmap，避免 AsyncImage 等布局测量导致 1~2 帧白/黑闪。
    val syncThumbPainter = remember(url, thumbCacheKey, context) {
        thumbCacheKey?.let { key ->
            val image = context.imageLoader.memoryCache?.get(key)?.image
            if (image is BitmapImage) BitmapPainter(image.bitmap.asImageBitmap()) else null
        }
    }
    var localImageFile by remember(url, targetUrl) {
        val pre = if (!remote) File(targetUrl).takeIf { it.exists() && it.length() > 0L }
        else mediaCacheFile(context, targetUrl, "img").takeIf { it.length() > 0L }
        mutableStateOf<File?>(pre)
    }
    // 开启自动播放时停稳后自动播一次并收起；播完或关闭开关时仅在手指长按时播，放大后手势归缩放层。
    val playback = remember(live) { LivePhotoPlaybackState() }
    val liveAutoPlay = App.settings.livePhotoAutoPlay
    val liveSound = App.settings.livePhotoSound
    val lifecycleOwner = LocalLifecycleOwner.current
    val transition = LocalRouteTransition.current
    // 第一帧出来之前不盖静图：PlayerView 默认是黑底，地址播不出来时整页会变成黑屏。
    var liveReady by remember(live) { mutableStateOf(false) }
    var liveFailed by remember(live) { mutableStateOf(false) }
    // 打开这一页就把静图和实况视频一起下进缓存；播的时候优先用本地文件。
    var liveFile by remember(live) { mutableStateOf<File?>(null) }
    LaunchedEffect(url, targetUrl, live, isCurrent) {
        if (!isCurrent) return@LaunchedEffect
        launch {
            localImageFile = cacheImageFile(context, targetUrl)
        }
        if (live.isNotBlank()) {
            liveFile = cacheMedia(context, live, mediaCacheFile(context, live, "mov"))
        }
    }
    val canLivePlay = liveFile != null &&
        !liveFailed &&
        isCurrent &&
        scale <= 1f + ZoomEpsilon &&
        transition?.exiting?.invoke() != true
    val playing = canLivePlay && playback.isPlaying
    val livePlayer = remember(liveFile) {
        val file = liveFile
        if (file == null) {
            null
        } else {
            ExoPlayer.Builder(context).build().apply {
                // 不主动抢占系统音频焦点，避免滑过实况图时打断后台音乐；仅按开关控制音量。
                volume = if (App.settings.livePhotoSound) 1f else 0f
                repeatMode = Player.REPEAT_MODE_OFF
                playWhenReady = false
                setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() {
                        liveReady = true
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_ENDED) {
                            playback.onPlaybackEnded()
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        liveFailed = true
                        playback.onInterrupted()
                        Log.e("MiboLive", "${error.errorCodeName} ${file.name}", error)
                    }
                })
                prepare()
            }
        }
    }
    LaunchedEffect(livePlayer, liveSound) {
        livePlayer?.volume = if (liveSound) 1f else 0f
    }
    DisposableEffect(livePlayer) {
        onDispose { livePlayer?.release() }
    }
    DisposableEffect(lifecycleOwner, playback) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                playback.onInterrupted()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(isCurrent) {
        if (!isCurrent) {
            playback.onLeftPage()
        }
    }
    LaunchedEffect(canLivePlay) {
        if (!canLivePlay) {
            playback.onInterrupted()
        }
    }

    // 混排图集里的视频条目：点击直接在当前看图页播放，不跳转新页面；
    // 播放按钮与视频 TextureView 同在视觉变换层内，退场时跟着预览图一起缩放归位。
    val hasInlineVideo = videoUrl.isNotBlank()
    var inlineVideoActive by remember(url, videoUrl) { mutableStateOf(false) }
    var inlineIsLive by remember(url, videoUrl) { mutableStateOf(hasInlineVideo && isWeiboLiveLink(videoUrl)) }
    var inlineResolved by remember(url, videoUrl) {
        mutableStateOf<ResolvedVideo?>(
            if (hasInlineVideo && !inlineIsLive && isDirectVideoStream(videoUrl)) {
                ResolvedVideo.DirectStream(
                    videoUrl,
                    referer = defaultRefererFor(videoUrl),
                    isLive = false,
                    altUrl = videoAltUrl.takeIf { it.isNotBlank() && it != videoUrl },
                )
            } else {
                null
            },
        )
    }
    var inlineVideoPlaying by remember(url, videoUrl) { mutableStateOf(false) }
    var inlineVideoBuffering by remember(url, videoUrl) { mutableStateOf(false) }
    var inlineVideoReady by remember(url, videoUrl) { mutableStateOf(false) }
    var inlineVideoMuted by remember(url, videoUrl) { mutableStateOf(false) }
    var inlineVideoDurationMs by remember(url, videoUrl) { mutableLongStateOf(0L) }
    var inlineVideoPosMs by remember(url, videoUrl) { mutableLongStateOf(0L) }
    var inlineScrubbing by remember(url, videoUrl) { mutableStateOf(false) }
    var inlineScrubMs by remember(url, videoUrl) { mutableLongStateOf(0L) }
    val activeInlineStream = (inlineResolved as? ResolvedVideo.DirectStream)?.url.orEmpty()
    var currentInlineStreamUrl by remember(url, activeInlineStream) { mutableStateOf(activeInlineStream) }
    // 时间线数据隔几小时后点开，签名地址已过期（CDN 回 403）：与全屏播放页同一套自愈，
    // 报错后按 oid 去 playinfo 换新地址续播，只试一次，真删了的视频照常报错。
    var inlineExpiredRefreshTried by remember(url, videoUrl) { mutableStateOf(false) }

    LaunchedEffect(hasInlineVideo, inlineVideoActive, videoUrl) {
        if (!hasInlineVideo || !inlineVideoActive || inlineResolved != null) return@LaunchedEffect
        val resolved = resolvePlayableVideo(videoUrl, context.cacheDir, isLiveHint = inlineIsLive)
        when (resolved) {
            is ResolvedVideo.DirectStream -> {
                inlineIsLive = inlineIsLive || resolved.isLive
                inlineResolved = resolved
            }
            is ResolvedVideo.WebPage -> {
                inlineVideoActive = false
                onFallbackVideoRoute()
            }
            is ResolvedVideo.Unavailable -> {
                inlineVideoActive = false
                onFeedback(resolved.message)
            }
        }
    }

    val inlineFallbackUrl = (inlineResolved as? ResolvedVideo.DirectStream)?.fallbackUrl
    val inlineReferer = (inlineResolved as? ResolvedVideo.DirectStream)?.referer
    val inlinePlayer = remember(hasInlineVideo, inlineVideoActive, currentInlineStreamUrl, inlineReferer) {
        if (!hasInlineVideo || !inlineVideoActive || currentInlineStreamUrl.isBlank()) {
            null
        } else {
            val effectiveReferer = inlineReferer?.takeIf { it.isNotBlank() } ?: defaultRefererFor(currentInlineStreamUrl)
            val httpFactory = DefaultHttpDataSource.Factory().apply {
                setUserAgent(Api.WEB_UA)
                setAllowCrossProtocolRedirects(true)
                if (!effectiveReferer.isNullOrBlank()) {
                    setDefaultRequestProperties(mapOf("Referer" to effectiveReferer))
                }
            }
            ExoPlayer.Builder(context)
                .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, httpFactory)))
                .build()
                .apply {
                    volume = if (inlineVideoMuted) 0f else 1f
                    repeatMode = Player.REPEAT_MODE_OFF
                    playWhenReady = true
                    setMediaItem(MediaItem.fromUri(currentInlineStreamUrl))
                    prepare()
                }
        }
    }
    LaunchedEffect(inlinePlayer, inlineVideoMuted) {
        inlinePlayer?.volume = if (inlineVideoMuted) 0f else 1f
    }
    DisposableEffect(inlinePlayer, inlineFallbackUrl) {
        val player = inlinePlayer ?: return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                inlineVideoReady = true
            }

            override fun onIsPlayingChanged(playingNow: Boolean) {
                inlineVideoPlaying = playingNow
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                inlineVideoBuffering = playbackState == Player.STATE_BUFFERING
                inlineVideoPlaying = player.isPlaying
                inlineVideoDurationMs = player.duration.coerceAtLeast(0L)
                if (player.isCurrentMediaItemLive) inlineIsLive = true
                if (playbackState == Player.STATE_ENDED) {
                    if (!player.isCurrentMediaItemLive) onFeedback("播放结束")
                    player.pause()
                    player.seekTo(0L)
                    inlineVideoPlaying = false
                    inlineVideoPosMs = 0L
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val fallback = inlineFallbackUrl?.takeIf { it.isNotBlank() && it != currentInlineStreamUrl }
                if (fallback != null) {
                    currentInlineStreamUrl = fallback
                    return
                }
                // 签名过期自愈：备用档也失效后，按 oid 换一条新鲜地址再播（只试一次）。
                if (!inlineIsLive &&
                    error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS &&
                    !inlineExpiredRefreshTried && videoOid.isNotBlank()
                ) {
                    inlineExpiredRefreshTried = true
                    inlineVideoBuffering = true
                    scope.launch {
                        val fresh = withTimeoutOrNull(8000) {
                            withContext(Dispatchers.IO) {
                                resolveWeiboVideoByFid(videoOid, context.cacheDir)
                            }
                        } as? ResolvedVideo.DirectStream
                        if (fresh != null && fresh.url.isNotBlank() && fresh.url != currentInlineStreamUrl) {
                            inlineResolved = fresh
                            currentInlineStreamUrl = fresh.url
                        } else {
                            inlineVideoActive = false
                            inlineVideoReady = false
                            inlineVideoPlaying = false
                            inlineVideoBuffering = false
                            onFeedback("视频播放失败（${error.errorCodeName}）")
                        }
                    }
                    return
                }
                inlineVideoActive = false
                inlineVideoReady = false
                inlineVideoPlaying = false
                inlineVideoBuffering = false
                onFeedback("视频播放失败（${error.errorCodeName}）")
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(inlinePlayer, inlineVideoActive) {
        val player = inlinePlayer ?: return@LaunchedEffect
        while (inlineVideoActive) {
            inlineVideoPlaying = player.isPlaying
            inlineVideoBuffering = player.playbackState == Player.STATE_BUFFERING
            inlineVideoDurationMs = player.duration.coerceAtLeast(0L)
            if (player.isCurrentMediaItemLive) inlineIsLive = true
            if (!inlineScrubbing) {
                inlineVideoPosMs = player.currentPosition.coerceAtLeast(0L)
            }
            delay(200)
        }
    }
    LaunchedEffect(isCurrent, inlinePlayer) {
        if (!isCurrent && inlinePlayer != null) {
            inlinePlayer.pause()
            inlineVideoPlaying = false
        }
    }
    DisposableEffect(lifecycleOwner, inlinePlayer) {
        val player = inlinePlayer ?: return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                player.pause()
                inlineVideoPlaying = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val exitingNow = transition?.exiting?.invoke() == true
    LaunchedEffect(exitingNow, inlinePlayer) {
        if (exitingNow && inlinePlayer != null && inlinePlayer.isPlaying) {
            inlinePlayer.pause()
            inlineVideoPlaying = false
        }
    }
    fun handleVideoPageTap() {
        val player = inlinePlayer
        when {
            !inlineVideoActive -> inlineVideoActive = true
            player == null -> onTap()
            inlineIsLive -> onTap()
            player.isPlaying -> {
                player.pause()
                inlineVideoPlaying = false
            }
            else -> {
                if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
                player.play()
                inlineVideoPlaying = true
            }
        }
    }
    LaunchedEffect(
        live,
        liveAutoPlay,
        livePlayer,
        liveFailed,
        isCurrent,
        isSettledElsewhere,
        playback.autoPlayedForVisit,
    ) {
        if (live.isBlank() ||
            !liveAutoPlay ||
            livePlayer == null ||
            liveFailed ||
            !isCurrent ||
            isSettledElsewhere ||
            playback.autoPlayedForVisit
        ) {
            return@LaunchedEffect
        }
        snapshotFlow {
            progress() >= 0.98f &&
                !isPagerScrolling() &&
                transition?.exiting?.invoke() != true &&
                scale <= 1f + ZoomEpsilon
        }.first { it }
        playback.tryAutoPlay(enabled = true)
    }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var edgeHit by remember(url) { mutableIntStateOf(0) }
    LaunchedEffect(livePlayer, playing, playback.holdSession) {
        val player = livePlayer ?: return@LaunchedEffect
        if (playing) {
            if (playback.holding) {
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
            }
            player.seekTo(0)
            player.play()
        } else {
            // 停在松手或播完这一帧上淡回静图。先跳回开头再淡出，第一帧会在过渡里闪一下。
            player.pause()
            delay(LiveFadeMillis.toLong())
            if (!playing) player.seekTo(0)
        }
    }
    // 整图自己的不透明度，让它盖着缩略图淡进来，而不是硬切一下。
    var reveal by remember(url) { mutableFloatStateOf(if (syncThumbPainter != null) 0f else 1f) }
    var skipNextFade by remember(url) { mutableStateOf(false) }

    val effectiveAspect = frame.aspects[url] ?: origins.aspectOf(url)
    // A long strip is decoded at the screen's width rather than fitted to it, so zooming in shows
    // detail instead of a stretched handful of pixels.
    val screenWidthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
    val decodeSize = effectiveAspect?.takeIf { it < LongImageAspect }?.let { aspect ->
        val width = screenWidthPx.coerceAtLeast(1)
        val height = (width / aspect).toInt().coerceAtLeast(1)
        coil3.size.Size(width, minOf(height, (MaxDecodePixels / width).coerceAtLeast(1)))
    }

    val model: Any = remember(url, targetUrl, original, context, decodeSize) {
        ImageRequest.Builder(context)
            .data(targetUrl.takeIf { remote } ?: targetUrl)
            .apply {
                (lastCacheKey ?: thumbCacheKey)?.let { placeholderMemoryCacheKey(it) }
                if (original) {
                    size(coil3.size.Size.ORIGINAL)
                    maxBitmapSize(coil3.size.Size(8192, 8192))
                } else if (decodeSize != null) {
                    size(decodeSize)
                    maxBitmapSize(coil3.size.Size(decodeSize.width, 8192))
                }
            }
            .build()
    }

    // The picture as laid out at rest; a picture whose shape is not known yet fills the box.
    fun shown(): ComposeSize {
        val aspect = effectiveAspect ?: return ComposeSize(box.width.toFloat(), box.height.toFloat())
        return restSize(box.width.toFloat(), box.height.toFloat(), aspect)
    }

    // How far the picture may be dragged from centre: what overhangs the box, or nothing. A long
    // strip overhangs the box above and below, which is what lets it scroll.
    fun limit(at: Float): Offset {
        val size = shown()
        return Offset(
            max(0f, (size.width * at - box.width) / 2f),
            max(0f, (size.height * at - box.height) / 2f),
        )
    }

    fun clamp(value: Offset, at: Float): Offset {
        val max = limit(at)
        return Offset(value.x.coerceIn(-max.x, max.x), value.y.coerceIn(-max.y, max.y))
    }

    // A long picture rests showing its top edge, so it is read from the start; every other picture
    // rests centred, with nothing to scroll.
    fun restPosition(): Offset = Offset(0f, limit(1f).y)

    // Zooming by [by] about [focus] keeps the point under it where it is.
    fun zoomedOffset(from: Offset, by: Float, focus: Offset): Offset {
        val centre = Offset(box.width / 2f, box.height / 2f)
        return from * by + (focus - centre) * (1f - by)
    }

    fun toggleZoom(focus: Offset) {
        val startScale = scale
        val startOffset = offset
        val targetScale = if (startScale > 1f + ZoomEpsilon) 1f else DoubleTapZoom
        // Coming back to rest keeps a long strip where it was scrolled to instead of jumping to
        // its top; for everything else there is only the centre to return to.
        val targetOffset = if (targetScale == 1f) {
            clamp(startOffset, 1f)
        } else {
            clamp(zoomedOffset(startOffset, targetScale / startScale, focus), targetScale)
        }
        scope.launch {
            animate(0f, 1f, animationSpec = tween(ZoomMillis)) { t, _ ->
                scale = lerp(startScale, targetScale, t)
                offset = Offset(lerp(startOffset.x, targetOffset.x, t), lerp(startOffset.y, targetOffset.y, t))
            }
        }
    }

    // A flick runs on after the finger, the way a scroll view's does; a slow drag stops where it is
    // let go.
    fun flingBy(velocity: Float) {
        val max = limit(scale).y
        if (max <= 0f || abs(velocity) < FlingMinVelocity) return
        if ((offset.y <= -max + 0.5f && velocity < 0f) || (offset.y >= max - 0.5f && velocity > 0f)) return
        glide.value?.cancel()
        glide.value = scope.launch {
            AnimationState(initialValue = offset.y, initialVelocity = velocity)
                .animateDecay(exponentialDecay(frictionMultiplier = 1.2f)) {
                    offset = Offset(offset.x, value.coerceIn(-max, max))
                    when {
                        value <= -max -> {
                            if (edgeHit != -1) {
                                edgeHit = -1
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            cancelAnimation()
                        }
                        value >= max -> {
                            if (edgeHit != 1) {
                                edgeHit = 1
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            cancelAnimation()
                        }
                        value > -max + 2f && value < max - 2f -> edgeHit = 0
                    }
                }
        }
    }

    // Pinched under the resting size, the picture goes straight back to it once the fingers leave:
    // a spring, but a critically damped one, so it never overshoots and comes back a second time.
    fun rebound() {
        val from = scale
        if (from >= 1f - ZoomEpsilon) return
        glide.value?.cancel()
        glide.value = scope.launch {
            val settleBack = spring<Float>(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMedium,
            )
            animate(from, 1f, animationSpec = settleBack) { value, _ ->
                scale = value
                offset = clamp(offset, value)
            }
        }
    }

    // The picture is put at its resting position as soon as its shape and the box are both known,
    // and pushed back inside the box whenever the shape the decoder reports refines the one the
    // address carried.
    LaunchedEffect(isCurrent, box, effectiveAspect) {
        if (box == IntSize.Zero || effectiveAspect == null) return@LaunchedEffect
        if (isCurrent && !placed) {
            offset = restPosition()
            placed = true
        } else if (placed) {
            offset = clamp(offset, scale)
        }
    }

    // Swiping to another picture puts this one back at rest. The page being swiped to is current
    // before it is settled too, so it is left alone until it is the one being left behind.
    LaunchedEffect(isCurrent, isSettledElsewhere) {
        if (isSettledElsewhere && !isCurrent) {
            glide.value?.cancel()
            scale = 1f
            offset = Offset.Zero
            placed = false
        }
    }

    // 只有屏幕上的这一页说了算：放大之后不再把画面映射回缩略图。
    LaunchedEffect(isCurrent) {
        if (isCurrent) snapshotFlow { scale > 1f + ZoomEpsilon }.collect { frame.zoomed = it }
    }
    LaunchedEffect(loaded, skipNextFade) {
        if (!loaded) return@LaunchedEffect
        if (skipNextFade || reveal >= 1f) {
            reveal = 1f
        } else {
            animate(0f, 1f, animationSpec = tween(LoadFadeMillis)) { value, _ -> reveal = value }
        }
    }

    Box(Modifier.fillMaxSize()) {
        // 视觉层独立做进场与退场变换；手势层留在原位不跟着移动。
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val exitingNow = transition?.exiting?.invoke() == true
                    val rawProgress = progress()
                    // 退场绘制走重映射进度：落位线处画面已到终点，移除帧不跳（见 exitVisualProgress）。
                    val p = if (exitingNow) exitVisualProgress(rawProgress) else rawProgress
                    if (!isCurrent) {
                        if (p < 1f) {
                            alpha = 0f
                        } else {
                            settle()
                        }
                        return@graphicsLayer
                    }
                    val off = transitionOffset()
                    if (p >= 1f && off == Offset.Zero) {
                        settle()
                    } else {
                        if (p >= 1f) {
                            settle()
                        } else {
                            val host = frame.host
                            val liveThumb = if (host != null && !frame.zoomed) {
                                origins.boundsOf(url, host, density.density)?.also { frame.thumbs[url] = it }
                            } else {
                                null
                            }
                            val thumb = liveThumb ?: url.takeIf { !frame.zoomed }?.let { frame.thumbs[it] }
                            val rest = shown()
                            val restPos = if (box != IntSize.Zero && effectiveAspect != null) restPosition() else Offset.Zero
                            val baseOffset = if (isCurrent && !placed && effectiveAspect != null) restPos else offset
                            val needsScroll = exitingNow &&
                                box != IntSize.Zero &&
                                rest.height > box.height + 0.5f &&
                                (baseOffset - restPos).getDistance() > LongImageScrollEpsilon
                            openFrame(
                                progress = p,
                                thumb = thumb,
                                aspect = frame.aspects[url] ?: origins.aspectOf(url) ?: thumb?.aspect,
                                needsScroll = needsScroll,
                                exiting = exitingNow,
                            )
                        }
                        translationX += off.x
                        translationY += off.y
                    }
                },
        ) {
            val rest = shown()
            val restPos = if (box != IntSize.Zero && effectiveAspect != null) restPosition() else Offset.Zero
            val baseOffset = if (isCurrent && !placed && effectiveAspect != null) restPos else offset
            Box(
                Modifier
                    .fillMaxSize()
                    .onSizeChanged { box = it }
                    .graphicsLayer {
                        val isLong = rest.height > box.height + 0.5f
                        val displayOffset = when {
                            isCurrent && progress() < 1f && transition?.exiting?.invoke() == true -> {
                                // 与外层同一条重映射进度：长图滚动收尾与窗口收缩在落位线处同时到终点。
                                val exitP = exitVisualProgress(progress())
                                val host = frame.host
                                val hasTargetThumb = !frame.zoomed && (
                                    (host != null && origins.boundsOf(url, host, density.density) != null) ||
                                        frame.thumbs[url] != null
                                    )
                                val needsScroll = box != IntSize.Zero &&
                                    isLong &&
                                    (baseOffset - restPos).getDistance() > LongImageScrollEpsilon
                                if (hasTargetThumb && needsScroll) {
                                    val tScroll = longImageScrollFactor(1f - exitP, needsScroll = true)
                                    Offset(
                                        lerp(baseOffset.x, restPos.x, tScroll),
                                        lerp(baseOffset.y, restPos.y, tScroll),
                                    )
                                } else {
                                    baseOffset
                                }
                            }
                            else -> baseOffset
                        }
                        scaleX = scale
                        scaleY = scale
                        translationX = displayOffset.x
                        translationY = displayOffset.y
                    },
            ) {
                // The picture rests at the size it shows at. A long strip is taller than this box and
                // overhangs it, which is what the gesture layer below scrolls; every other picture
                // rests fitted inside the box.
                val resting = if (rest.height > box.height + 0.5f) {
                    Modifier.requiredSize(
                        with(density) { rest.width.toDp() },
                        with(density) { rest.height.toDp() },
                    )
                } else {
                    Modifier.fillMaxSize()
                }
                Box(Modifier.align(Alignment.Center).then(resting)) {
                    // 信息流里那张图先顶上：优先同步画出内存缓存里的缩略图，首帧零空白；
                    // 整图到了再盖上去，切原图时也用 settledPainter 垫底，不出现闪烁。
                    val thumbScale = if (rest.height > box.height + 0.5f) ContentScale.FillWidth else ContentScale.Fit
                    val thumbAlign = if (rest.height > box.height + 0.5f) Alignment.TopCenter else Alignment.Center
                    if (!loaded || reveal < 1f) {
                        if (syncThumbPainter != null) {
                            Image(
                                painter = syncThumbPainter,
                                contentDescription = null,
                                contentScale = thumbScale,
                                alignment = thumbAlign,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else if (thumbModel != null) {
                            AsyncImage(
                                model = thumbModel,
                                contentDescription = null,
                                contentScale = thumbScale,
                                alignment = thumbAlign,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    settledPainter?.let { prev ->
                        Image(
                            painter = prev,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    AsyncImage(
                        model = model,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = reveal },
                        onSuccess = { state ->
                            if (!loaded && (state.result.dataSource == DataSource.MEMORY_CACHE ||
                                    state.result.dataSource == DataSource.MEMORY)) {
                                skipNextFade = true
                            }
                            settledPainter = state.painter
                            lastCacheKey = state.result.memoryCacheKey
                            loaded = true
                            val picture = state.painter.intrinsicSize
                            if (picture.width > 0f && picture.height > 0f) {
                                if (url !in frame.aspects) {
                                    frame.aspects[url] = picture.width / picture.height
                                }
                                // 实测解码尺寸记进 frame：接口声明的 large 宽高是标称值，
                                // 与实际文件可以不一致（4K 图标称 1706×960、/large/ 文件实为 3840×2160）。
                                val decodedSize = IntSize(picture.width.toInt(), picture.height.toInt())
                                if (frame.decoded[url] != decodedSize) {
                                    frame.decoded[url] = decodedSize
                                }
                            }
                        },
                        onError = {
                            if (!preserveUrl && urlStage < 1) urlStage++
                        },
                    )
                    val file = localImageFile
                    if (file != null && box != IntSize.Zero) {
                        TiledLongImageOverlay(
                            file = file,
                            original = original,
                            screenWidthPx = screenWidthPx,
                            box = box,
                            scale = scale,
                            offset = offset,
                            rest = rest,
                            onAspect = { aspect ->
                                if (url !in frame.aspects) frame.aspects[url] = aspect
                            },
                        )
                    }
                }
            }

            if (livePlayer != null) {
                val liveAlpha by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = if (playing && liveReady) 1f else 0f,
                    animationSpec = tween(LiveFadeMillis),
                    label = "live",
                )
                FittedVideoTextureOverlay(
                    player = livePlayer,
                    alpha = liveAlpha,
                    rest = shown(),
                    box = box,
                    scale = scale,
                    offset = offset,
                )
            }

            if (inlinePlayer != null) {
                val videoAlpha by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = if (inlineVideoActive && inlineVideoReady) 1f else 0f,
                    animationSpec = tween(LiveFadeMillis),
                    label = "inlineVideo",
                )
                FittedVideoTextureOverlay(
                    player = inlinePlayer,
                    alpha = videoAlpha,
                    rest = shown(),
                    box = box,
                    scale = scale,
                    offset = offset,
                )
            }

            if (hasInlineVideo) {
                val showSpinner = inlineVideoActive && (!inlineVideoReady || inlineVideoBuffering)
                val showPlayBadge = !showSpinner && !inlineVideoPlaying
                if (showSpinner || showPlayBadge) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (showSpinner) {
                            MiboRefreshSpinner(size = 24.dp, strokeWidth = 2.5.dp, color = Color.White)
                        } else {
                            Icon(
                                imageVector = MiuixIcons.Play,
                                contentDescription = "播放视频",
                                modifier = Modifier.size(34.dp),
                                tint = Color.White,
                            )
                        }
                    }
                }
            }
        }

        // 常态由顶栏那枚「实况」标记表达，这里只报下载和失败这两种临时状态。
        val liveStatus = if (live.isBlank()) {
            ""
        } else {
            when {
                liveFailed -> "实况播放失败"
                liveFile == null -> "实况下载中"
                else -> ""
            }
        }
        if (liveStatus.isNotEmpty() && chromeVisible) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp)
                    .height(MediaControlHeight),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = liveStatus,
                    color = Color.White,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.45f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }

        // Gestures sit on an untransformed full-screen layer so screen-space drag and fling velocity stay exact.
        // 退场即摘手势层：条目落位移除前全屏手势层仍在命中路径上，
        // 返回后第一下点按/滑动会被它整段吞掉，下层列表收不到。
        val viewerExiting = transition?.exiting?.invoke() == true
        LaunchedEffect(viewerExiting) {
            if (viewerExiting) ProbeLog.appendText("viewer_exit", "gestures-detached")
        }
        Box(
            Modifier
                .fillMaxSize()
                .then(if (viewerExiting) Modifier else Modifier.pointerInput(live, hasInlineVideo, inlineVideoActive, inlineIsLive, inlinePlayer) {
                    if (live.isBlank()) {
                        detectTapGestures(
                            onTap = {
                                // 静图单击 = 返回（与返回键/✕ 同一个 pop）。detectTapGestures
                                // 在设有 onDoubleTap 时会等双击窗口过去才报单击，双击缩放
                                // 不会误触返回；视频页单击仍是播放/暂停，走 handleVideoPageTap。
                                if (hasInlineVideo) handleVideoPageTap() else onExit()
                            },
                            onDoubleTap = {
                                if (!hasInlineVideo) {
                                    toggleZoom(it)
                                }
                            },
                            onLongPress = { onLongPress(it) },
                        )
                    } else {
                        detectLivePress(
                            // 实况图单击同样是返回：detectLivePress 自己等双击窗口
                            // 再分发单击/双击，与静图口径一致。
                            onTap = { onExit() },
                            onDoubleTap = { toggleZoom(it) },
                            onPlay = { playback.onLongPressStart() },
                            onStop = { playback.onLongPressEnd() },
                        )
                    }
                })
                .then(if (viewerExiting) Modifier else Modifier.pointerInput(Unit) {
                    var mode = GestureMode.UNDECIDED
                    // 竖拖返回的累计位移与触发阈值：只记账、不驱动画面（不跟手）。
                    var dragExitDy = 0f
                    val dragExitThresholdPx = 40.dp.toPx()
                    detectZoomAndPan(
                        onStart = {
                            mode = GestureMode.UNDECIDED
                            dragExitDy = 0f
                            glide.value?.cancel()
                            // 手指已经在滑了，这次按住不算实况。
                            playback.onLongPressEnd()
                        },
                        onRelease = { velocity, taken ->
                            if (mode == GestureMode.DRAG_EXIT) {
                                // 竖拖只负责触发：过阈值就走与返回键/✕ 同一个 pop，
                                // 退场动画自己走完；不过阈值什么都不发生。
                                if (abs(dragExitDy) > dragExitThresholdPx) onExit()
                            } else if (scale < 1f - ZoomEpsilon) {
                                rebound()
                            } else if (taken) {
                                flingBy(velocity.y)
                            }
                        },
                    ) { focus, pan, direction, zoom, pointers ->
                        if (mode == GestureMode.UNDECIDED) {
                            if (transition?.exiting?.invoke() == true) {
                                mode = GestureMode.PAGER
                                return@detectZoomAndPan false
                            }
                            playback.onInterrupted()
                            if (pointers >= 2 || scale > 1f + ZoomEpsilon) {
                                mode = GestureMode.ZOOM_PAN
                            } else {
                                val moved = clamp(zoomedOffset(offset, 1f, focus) + pan, scale)
                                val longStripScrolls = abs(direction.y) > abs(direction.x) && moved.y != offset.y
                                if (longStripScrolls) {
                                    mode = GestureMode.ZOOM_PAN
                                } else if (abs(direction.y) > abs(direction.x) && !isPagerScrolling()) {
                                    // 未缩放、图本身又滚不动的竖拖：只记账不跟手（画面纹丝
                                    // 不动），松手过阈值才触发返回（见 onRelease）。长图能滚
                                    // 的方向仍归滚动，滚到边缘再往外拖才落到这里。
                                    mode = GestureMode.DRAG_EXIT
                                    dragExitDy = direction.y - pan.y
                                } else {
                                    // 水平拖动不接管，留给分页器翻页。
                                    mode = GestureMode.PAGER
                                    return@detectZoomAndPan false
                                }
                            }
                        }

                        when (mode) {
                            GestureMode.PAGER -> false
                            GestureMode.DRAG_EXIT -> {
                                // 只累计位移供松手判定，绝不写 scale/offset——不跟手。
                                dragExitDy += pan.y
                                true
                            }
                            GestureMode.ZOOM_PAN -> {
                                val current = scale
                                val target = (current * zoom).coerceIn(MinZoom, MaxZoom)
                                // Shrinking past the resting size only creeps along, so the picture can go
                                // under the screen's width but feels held; letting go springs it back.
                                val next = if (target < current && current <= 1f) {
                                    current + (target - current) * ReboundResistance
                                } else {
                                    target
                                }
                                val moved = clamp(zoomedOffset(offset, next / current, focus) + pan, next)
                                val maxY = limit(next).y
                                if (maxY > 0f) {
                                    when {
                                        moved.y >= maxY - 0.5f && pan.y > 0f -> {
                                            if (edgeHit != 1) {
                                                edgeHit = 1
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                        moved.y <= -maxY + 0.5f && pan.y < 0f -> {
                                            if (edgeHit != -1) {
                                                edgeHit = -1
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                        moved.y > -maxY + 2f && moved.y < maxY - 2f -> edgeHit = 0
                                    }
                                }
                                // A one-finger drag belongs to the picture only where it can actually
                                // travel — up and down a long strip, or around a zoomed one. Across a
                                // picture with nothing to show there, the swipe is the pager's.
                                if (pointers == 1) {
                                    val across = abs(pan.x) >= abs(pan.y)
                                    val travels = if (across) moved.x != offset.x else moved.y != offset.y
                                    if (!travels) return@detectZoomAndPan false
                                }
                                scale = next
                                offset = moved
                                true
                            }
                            GestureMode.UNDECIDED -> false
                        }
                    }
                }),
        )

        if (hasInlineVideo && inlineVideoActive && inlinePlayer != null && chromeVisible) {
            val effectiveDur = inlineVideoDurationMs.coerceAtLeast(1L)
            val displayPos = if (inlineScrubbing) inlineScrubMs else inlineVideoPosMs
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MediaIconButton(
                    size = MediaControlHeight,
                    onClick = { inlineVideoMuted = !inlineVideoMuted },
                ) {
                    Icon(
                        imageVector = if (inlineVideoMuted) MiboIcons.VolumeOff else MiboIcons.VolumeOn,
                        contentDescription = if (inlineVideoMuted) "取消静音" else "静音",
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (!inlineIsLive) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = formatVideoTime(displayPos),
                        color = Color.White,
                        fontSize = 12.sp,
                    )
                    // 原 COUI IntentSlider 的播放状态/锥光装饰在 Miuix Slider 没有对应，拖动求进度行为不变。
                    Slider(
                        value = displayPos.coerceIn(0L, effectiveDur).toFloat(),
                        onValueChange = { next ->
                            inlineScrubbing = true
                            inlineScrubMs = next.roundToLong()
                        },
                        onValueChangeFinished = {
                            inlinePlayer.seekTo(inlineScrubMs)
                            inlineVideoPosMs = inlineScrubMs
                            inlineScrubbing = false
                        },
                        valueRange = 0f..effectiveDur.toFloat(),
                        enabled = inlineVideoDurationMs > 0L,
                        modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                    )
                    Text(
                        text = formatVideoTime(inlineVideoDurationMs),
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}

/**
 * 实况与混排内联视频共用的 TextureView 浮层：跟随视觉层一起缩放与拖拽，自身不抢触摸，
 * 按静态封面尺寸居中裁切并随退场缩放动画一起缩回原缩略图。
 */
@Composable
private fun BoxScope.FittedVideoTextureOverlay(
    player: ExoPlayer,
    alpha: Float,
    rest: ComposeSize,
    box: IntSize,
    scale: Float,
    offset: Offset,
) {
    val density = LocalDensity.current
    val fitted = if (rest.width > 0f && rest.height > 0f && box != IntSize.Zero) {
        Modifier
            .requiredSize(
                with(density) { rest.width.toDp() },
                with(density) { rest.height.toDp() },
            )
            .align(Alignment.Center)
            .graphicsLayer {
                this.alpha = alpha
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            }
            .clipToBounds()
    } else {
        Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }
    }
    AndroidView(
        factory = { ctx ->
            playerView(ctx, player, controls = false).apply {
                resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            }
        },
        modifier = fitted,
        update = { view ->
            view.player = player
            val format = player.videoFormat
            if (format != null && format.height > 0) {
                val turned = format.rotationDegrees % 180 != 0
                view.findViewById<androidx.media3.ui.AspectRatioFrameLayout>(
                    androidx.media3.ui.R.id.exo_content_frame,
                )?.setAspectRatio(
                    if (turned) format.height.toFloat() / format.width
                    else format.width.toFloat() / format.height,
                )
            }
        },
    )
}

private const val RegionTilePx = 2048
private const val MaxCachedRegionTiles = 16

private data class TileKey(val col: Int, val row: Int, val sampleSize: Int)

/**
 * 超过 GPU 单张纹理上限（4096px）的超长图 / 超大图分块渲染层：
 * 用 [BitmapRegionDecoder] 只把当前可视区域附近的 2048px 切片按原图或屏幕宽度解码出来，
 * 既不会受 Coil 默认 4096 上限压缩变糊，也不会爆硬件加速纹理尺寸或内存。
 */
@Composable
private fun TiledLongImageOverlay(
    file: File,
    original: Boolean,
    screenWidthPx: Int,
    box: IntSize,
    scale: Float,
    offset: Offset,
    rest: ComposeSize,
    onAspect: (Float) -> Unit,
) {
    var bounds by remember(file) { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(file) {
        val measured = withContext(Dispatchers.IO) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, opts)
                if (opts.outWidth > 0 && opts.outHeight > 0) opts.outWidth to opts.outHeight else null
            }.getOrNull()
        }
        bounds = measured
        if (measured != null) {
            onAspect(measured.first.toFloat() / measured.second.toFloat())
        }
    }

    val (imgW, imgH) = bounds ?: return
    val isLong = imgW.toFloat() / imgH < LongImageAspect
    val needsTiling = (imgH > 4096 || imgW > 4096) && (original || isLong)
    if (!needsTiling) return

    val sampleSize = remember(imgW, original, screenWidthPx) {
        if (original) {
            1
        } else {
            var s = 1
            val targetW = screenWidthPx.coerceAtLeast(1)
            while (imgW / (s * 2) >= targetW) s *= 2
            s
        }
    }

    val decoderHolder = remember(file) { arrayOfNulls<BitmapRegionDecoder>(1) }
    var decoderReady by remember(file) { mutableStateOf(false) }
    val decoderMutex = remember(file) { Mutex() }
    val tiles = remember(file, sampleSize) { mutableStateMapOf<TileKey, androidx.compose.ui.graphics.ImageBitmap>() }
    val lruOrder = remember(file, sampleSize) { ArrayList<TileKey>() }

    DisposableEffect(file) {
        onDispose {
            decoderHolder[0]?.recycle()
            decoderHolder[0] = null
        }
    }

    LaunchedEffect(file) {
        val dec = withContext(Dispatchers.IO) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    file.inputStream().use { BitmapRegionDecoder.newInstance(it) }
                } else {
                    @Suppress("DEPRECATION")
                    file.inputStream().use { BitmapRegionDecoder.newInstance(it, false) }
                }
            }.getOrNull()
        }
        decoderHolder[0] = dec
        decoderReady = dec != null
    }

    if (!decoderReady || rest.width <= 0f || rest.height <= 0f) return

    val cols = (imgW + RegionTilePx - 1) / RegionTilePx
    val rows = (imgH + RegionTilePx - 1) / RegionTilePx
    val visLeft = (0f - box.width / 2f - offset.x) / scale + rest.width / 2f
    val visRight = (box.width - box.width / 2f - offset.x) / scale + rest.width / 2f
    val visTop = (0f - box.height / 2f - offset.y) / scale + rest.height / 2f
    val visBottom = (box.height - box.height / 2f - offset.y) / scale + rest.height / 2f

    val srcLeft = (visLeft / rest.width * imgW).toInt().coerceIn(0, imgW)
    val srcRight = (visRight / rest.width * imgW).toInt().coerceIn(0, imgW)
    val srcTop = (visTop / rest.height * imgH).toInt().coerceIn(0, imgH)
    val srcBottom = (visBottom / rest.height * imgH).toInt().coerceIn(0, imgH)

    val minCol = (srcLeft / RegionTilePx - 1).coerceIn(0, cols - 1)
    val maxCol = (srcRight / RegionTilePx + 1).coerceIn(0, cols - 1)
    val minRow = (srcTop / RegionTilePx - 1).coerceIn(0, rows - 1)
    val maxRow = (srcBottom / RegionTilePx + 1).coerceIn(0, rows - 1)

    val needed = remember(minCol, maxCol, minRow, maxRow, sampleSize) {
        buildList {
            for (r in minRow..maxRow) {
                for (c in minCol..maxCol) {
                    add(TileKey(c, r, sampleSize))
                }
            }
        }
    }

    LaunchedEffect(decoderReady, needed, sampleSize) {
        val decoder = decoderHolder[0] ?: return@LaunchedEffect
        for (key in needed) {
            if (key in tiles) {
                lruOrder.remove(key)
                lruOrder.add(key)
                continue
            }
            val decoded = withContext(Dispatchers.IO) {
                decoderMutex.withLock {
                    if (decoder.isRecycled) return@withLock null
                    runCatching {
                        val sx0 = key.col * RegionTilePx
                        val sy0 = key.row * RegionTilePx
                        val sx1 = minOf(imgW, sx0 + RegionTilePx)
                        val sy1 = minOf(imgH, sy0 + RegionTilePx)
                        val opts = BitmapFactory.Options().apply {
                            inSampleSize = key.sampleSize
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        }
                        decoder.decodeRegion(AndroidRect(sx0, sy0, sx1, sy1), opts)?.asImageBitmap()
                    }.getOrNull()
                }
            }
            if (decoded != null) {
                tiles[key] = decoded
                lruOrder.remove(key)
                lruOrder.add(key)
                while (lruOrder.size > MaxCachedRegionTiles) {
                    val oldest = lruOrder.removeAt(0)
                    if (oldest !in needed) tiles.remove(oldest)
                }
            }
        }
    }

    Canvas(Modifier.fillMaxSize()) {
        val fitted = fitSize(size.width, size.height, imgW.toFloat() / imgH.toFloat())
        val left0 = (size.width - fitted.width) / 2f
        val top0 = (size.height - fitted.height) / 2f
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val bmp = tiles[TileKey(c, r, sampleSize)] ?: continue
                val sx0 = c * RegionTilePx
                val sy0 = r * RegionTilePx
                val sx1 = minOf(imgW, sx0 + RegionTilePx)
                val sy1 = minOf(imgH, sy0 + RegionTilePx)
                val dx0 = (left0 + sx0.toFloat() / imgW * fitted.width).roundToInt()
                val dy0 = (top0 + sy0.toFloat() / imgH * fitted.height).roundToInt()
                val dx1 = (left0 + sx1.toFloat() / imgW * fitted.width).roundToInt()
                val dy1 = (top0 + sy1.toFloat() / imgH * fitted.height).roundToInt()
                drawImage(
                    image = bmp,
                    dstOffset = IntOffset(dx0, dy0),
                    dstSize = IntSize((dx1 - dx0).coerceAtLeast(1), (dy1 - dy0).coerceAtLeast(1)),
                )
            }
        }
    }
}

/**
 * Pinch and drag detection that only consumes what it uses. [onGesture] gets the centroid, the pan,
 * the zoom factor and the number of fingers down, and returns whether it took the movement; when it
 * did not, the pointer events stay free for a parent such as the pager. [onStart] runs as the
 * fingers land; [onRelease] once they are all up, with the speed the last one left at and whether
 * the gesture took anything at all.
 */
/**
 * 单张实况图在看图页当次访问中的播放状态机：
 * - 开启自动播放时，页面停稳后触发一次播放，播完自动收起且不再循环；
 * - 播完（或被打断）后留在当前页只能靠长按重新触发；
 * - 划离当前页后重置访问标记，再次划回可重新自动播放一次。
 */
@Stable
internal class LivePhotoPlaybackState {
    var holding by mutableStateOf(false)
        private set
    var autoPlaying by mutableStateOf(false)
        private set
    var autoPlayedForVisit by mutableStateOf(false)
        private set
    var holdSession by mutableIntStateOf(0)
        private set

    val isPlaying: Boolean
        get() = holding || autoPlaying

    fun tryAutoPlay(enabled: Boolean): Boolean {
        if (!enabled || autoPlayedForVisit || holding) return false
        autoPlayedForVisit = true
        autoPlaying = true
        return true
    }

    fun onPlaybackEnded() {
        autoPlaying = false
    }

    fun onLongPressStart() {
        autoPlaying = false
        autoPlayedForVisit = true
        holding = true
        holdSession++
    }

    fun onLongPressEnd() {
        holding = false
    }

    fun onInterrupted() {
        holding = false
        autoPlaying = false
    }

    fun onLeftPage() {
        holding = false
        autoPlaying = false
        autoPlayedForVisit = false
    }
}

/** 按住这么久、期间手指没滑开，才算要播实况。短于左右滑的判断，长于一次点按。 */
private const val LiveHoldMillis = 280L

/** 实况盖上静图、以及松手回到静图，两边用同一段淡入淡出。 */
private const val LiveFadeMillis = 600

/**
 * 实况图的点按：点一下切换顶栏，连点两下放大。按住 [LiveHoldMillis] 且手指没离开、
 * 也没滑过触摸阈值，才回调 [onPlay]；一松手或一开始滑就 [onStop]。
 */
private suspend fun PointerInputScope.detectLivePress(
    onTap: () -> Unit,
    onDoubleTap: (Offset) -> Unit,
    onPlay: () -> Unit,
    onStop: () -> Unit,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val slop = viewConfiguration.touchSlop
        var moved = false
        var released = false
        val held = withTimeoutOrNull(LiveHoldMillis) {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id }
                if (change == null || !change.pressed) {
                    released = true
                    break
                }
                if ((change.position - down.position).getDistance() > slop) {
                    moved = true
                    break
                }
            }
        }
        if (released && !moved) {
            // 很快抬起来的是点击。两次落在双击间隔里，交给放大。
            val second = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) {
                val next = awaitFirstDown(requireUnconsumed = false)
                next.position
            }
            if (second != null) onDoubleTap(second) else onTap()
            return@awaitEachGesture
        }
        if (held != null) return@awaitEachGesture
        onPlay()
        try {
            while (true) {
                val event = awaitPointerEvent()
                if (event.changes.none { it.pressed }) break
            }
        } finally {
            onStop()
        }
    }
}

private enum class GestureMode {
    UNDECIDED,
    ZOOM_PAN,
    PAGER,

    /** 未缩放竖拖：只累计位移，松手过阈值触发返回，过程不跟手。 */
    DRAG_EXIT,
}

private suspend fun PointerInputScope.detectZoomAndPan(
    onStart: () -> Unit = {},
    onRelease: (velocity: Velocity, taken: Boolean) -> Unit = { _, _ -> },
    onGesture: (focus: Offset, pan: Offset, direction: Offset, zoom: Float, pointers: Int) -> Boolean,
) {
    awaitEachGesture {
        var zoom = 1f
        var pan = Offset.Zero
        var pastTouchSlop = false
        var taken = false
        val tracker = VelocityTracker()
        val touchSlop = viewConfiguration.touchSlop
        val down = awaitFirstDown(requireUnconsumed = false)
        var trackedId = down.id
        tracker.addPointerInputChange(down)
        onStart()
        do {
            val event = awaitPointerEvent()
            val tracked = event.changes.firstOrNull { it.id == trackedId } ?: event.changes.firstOrNull()
            if (tracked != null) {
                if (tracked.id != trackedId) {
                    tracker.resetTracking()
                    trackedId = tracked.id
                }
                tracker.addPointerInputChange(tracked)
            }
            val canceled = event.changes.fastAny { it.isConsumed }
            if (!canceled) {
                val zoomChange = event.calculateZoom()
                val panChange = event.calculatePan()
                var direction = panChange
                if (!pastTouchSlop) {
                    zoom *= zoomChange
                    pan += panChange
                    val zoomMotion = abs(1f - zoom) * event.calculateCentroidSize(useCurrent = false)
                    if (zoomMotion > touchSlop || pan.getDistance() > touchSlop) {
                        pastTouchSlop = true
                        direction = pan
                    }
                }
                if (pastTouchSlop && (zoomChange != 1f || panChange != Offset.Zero)) {
                    val pointers = event.changes.count { it.pressed }
                    val focus = event.calculateCentroid(useCurrent = false)
                    if (onGesture(focus, panChange, direction, zoomChange, pointers)) {
                        taken = true
                        event.changes.fastForEach { change: PointerInputChange ->
                            if (change.positionChanged()) change.consume()
                        }
                    }
                }
            }
        } while (!canceled && event.changes.fastAny { it.pressed })
        onRelease(tracker.calculateVelocity(), taken)
    }
}

/** 顶栏进场只在最后这一段出现，退场开头就消失，不跟着画面一起缩。 */
private const val ChromeFadeStart = 0.6f

/** 整图淡入、缩略图淡出用掉的时长，两边都不会硬切。 */
private const val LoadFadeMillis = 200

private const val LongImageScrollEpsilon = 8f
private const val LongImageScrollEnd = 0.72f
private const val LongImageShrinkStart = 0.18f

/**
 * 退场绘制进度：把落位线（[ImageExitLandedProgress]）以上的原始进度重映射为完整的 1→0。
 * 条目在原始进度 0.04 时就被移除（解锁优先，见 Nav 的落位 watcher），若按原始进度绘制，
 * 移除前最后一帧的窗口还差 4% 跨度、圆角还差 4%、黑底还剩 0.04，全部要在移除那一帧
 * 一步归零——就是落位顿感的来源。重映射后弹簧走到落位线时画面已严格等于缩略图终点
 * （窗口、圆角、黑底全对齐），移除帧无任何属性突变；代价只是全程速度均匀放大 1/0.96，
 * 无感。解锁时点仍按原始进度判定，不受影响。仅退场用，进场仍走原始进度。
 */
private fun exitVisualProgress(raw: Float): Float =
    ((raw - ImageExitLandedProgress) / (1f - ImageExitLandedProgress)).coerceIn(0f, 1f)

/**
 * 退场圆角接入行程：静止态是方角（settle 不裁剪），等比圆角在退场第一帧不能直接跳到
 * 满值，故在 shrink 的前这一段内平滑接入，之后全程按窗口/缩略图宽度比等比走。
 */
private const val ExitRadiusBlendSpan = 0.25f

/**
 * 长图退场（[exitProgress] 0→1）滚动阶段进度：平滑滚动到缩略图对应的中心裁切位置，
 * 与外层动画曲线保持一致不额外叠加缓动，避免在起始段跑得过快。
 */
internal fun longImageScrollFactor(exitProgress: Float, needsScroll: Boolean): Float {
    if (!needsScroll) return 1f
    return (exitProgress / LongImageScrollEnd).coerceIn(0f, 1f)
}

/**
 * 长图退场（[exitProgress] 0→1）缩放阶段进度：滚动到位前后平滑接力缩小，无视口拉伸。
 */
internal fun longImageShrinkFactor(exitProgress: Float, needsScroll: Boolean): Float {
    if (!needsScroll) return exitProgress.coerceIn(0f, 1f)
    return ((exitProgress - LongImageShrinkStart) / (1f - LongImageShrinkStart)).coerceIn(0f, 1f)
}

/** 一页图画自己的进场要用到、又不属于任何一页的东西。 */
@Stable
private class ViewerFrame {
    var host: LayoutCoordinates? = null

    /** 屏幕上这张图是否已经放大。 */
    var zoomed by mutableStateOf(false)

    /** 看图页根布局的尺寸：判定退场有没有可回的缩略图时按它算静止尺寸。 */
    var boxSize by mutableStateOf(IntSize.Zero)

    /** 每张图自己的宽高比，等它解码出来才知道。 */
    val aspects = mutableStateMapOf<String, Float>()

    /** 每张图实际解码出的像素尺寸：角标以它为准，接口声明的宽高只是标称值（可与实际文件不符）。 */
    val decoded = mutableStateMapOf<String, IntSize>()

    /** 每张缩略图最后一次出现的位置，页面不再组合时（比如滚走了）退场还要用它。 */
    val thumbs = HashMap<String, ThumbBounds>()
}

private fun GraphicsLayerScope.settle() {
    alpha = 1f
    scaleX = 1f
    scaleY = 1f
    translationX = 0f
    translationY = 0f
    shape = RectangleShape
    clip = false
}

/**
 * 把整层从缩略图摆到整屏。普通图缩略图居中裁切，长图缩略图从顶部对齐裁切，
 * 所以退场滚回顶部即可直接与长图顶部缩略图无缝重合；进场时从顶部缩略图直接展开。
 * 没有缩略图或还不知道图片本身的比例时，只淡入并轻微放大，绝不从错误的位置长出来。
 */
private fun GraphicsLayerScope.openFrame(
    progress: Float,
    thumb: ThumbBounds?,
    aspect: Float?,
    needsScroll: Boolean = false,
    exiting: Boolean = false,
) {
    if (size.width <= 0f || size.height <= 0f) {
        settle()
        return
    }
    val source = thumb?.rect
    val rest = (aspect ?: source?.let { it.width / it.height })
        ?.let { restSize(size.width, size.height, it) }
    if (source == null || rest == null) {
        settle()
        alpha = progress
        scaleX = lerp(0.92f, 1f, progress)
        scaleY = scaleX
        return
    }
    val shrink = longImageShrinkFactor(1f - progress, needsScroll = needsScroll)
    val trans = Offset(
        lerp(0f, source.center.x - size.width / 2f, shrink),
        lerp(0f, source.center.y - size.height / 2f, shrink),
    )
    applyThumbReturnFrame(
        source = source,
        cornerRadius = thumb.cornerRadius,
        rest = rest,
        startScale = 1f,
        trans = trans,
        shrink = shrink,
        exiting = exiting,
    )
}

private fun GraphicsLayerScope.applyThumbReturnFrame(
    source: Rect,
    cornerRadius: Float,
    rest: ComposeSize,
    startScale: Float,
    trans: Offset,
    shrink: Float,
    exiting: Boolean = false,
) {
    val cover = max(source.width / rest.width, source.height / rest.height)
    val curScale = lerp(startScale, cover, shrink).coerceAtLeast(0.001f)
    val destW = lerp(size.width * startScale, source.width, shrink)
    val destH = lerp(size.height * startScale, source.height, shrink)
    val radius = if (exiting) {
        // 退场圆角：半径随窗口宽度与缩略图宽度的比值等比缩放——飞行帧的相对圆度
        // 全程与缩略图一致，落位（shrink=1）时恰好是缩略图圆角真值，不在收尾集中出现。
        // 开头一段是接入行程：静止态为方角，半径从 0 平滑接入等比轨迹（见 ExitRadiusBlendSpan）。
        val widthRatio = if (source.width > 0f) destW / source.width else 1f
        val blend = (shrink / ExitRadiusBlendSpan).coerceIn(0f, 1f)
        cornerRadius * widthRatio * blend / curScale
    } else {
        lerp(0f, cornerRadius, shrink) / curScale
    }
    alpha = 1f
    if (rest.height > size.height + 0.5f) {
        val destLeft = size.width / 2f + trans.x - destW / 2f
        val destTop = size.height / 2f + trans.y - destH / 2f
        val winW = destW / curScale
        val winH = destH / curScale
        val winLeft = (size.width - winW) / 2f
        transformOrigin = TransformOrigin(0f, 0f)
        scaleX = curScale
        scaleY = curScale
        translationX = destLeft - curScale * winLeft
        translationY = destTop
        shape = TopWindow(winLeft, winW, winH, radius)
    } else {
        transformOrigin = TransformOrigin.Center
        scaleX = curScale
        scaleY = curScale
        translationX = trans.x
        translationY = trans.y
        // 退场时窗口不得超出图片自身的范围：窗口尺寸是整屏→格子的插值，图片尺寸是
        // rest→格子的插值，非驱动维上窗口长期比图片大一截，窗口的圆角悬在图片之外、
        // 咬不到图片的角——圆度只在最后一段行程才突然出现（落位顿感的主因）。
        // 把窗口收进图片范围后，四角从第一帧起就咬合，圆角才谈得上全程等比。
        // 落位（shrink=1）时两组值严格相等，终点不变。进场维持原窗口。
        val winW = if (exiting) min(destW, rest.width * curScale) else destW
        val winH = if (exiting) min(destH, rest.height * curScale) else destH
        shape = CenteredWindow(
            width = winW / curScale,
            height = winH / curScale,
            radius = radius,
        )
    }
    clip = true
}

private class TopWindow(
    private val left: Float,
    private val width: Float,
    private val height: Float,
    private val radius: Float,
) : Shape {
    override fun createOutline(
        size: ComposeSize,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline = Outline.Rounded(
        RoundRect(left, 0f, left + width, height, CornerRadius(radius)),
    )
}

private class CenteredWindow(
    private val width: Float,
    private val height: Float,
    private val radius: Float,
) : Shape {
    override fun createOutline(
        size: ComposeSize,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val left = (size.width - width) / 2f
        val top = (size.height - height) / 2f
        return Outline.Rounded(RoundRect(left, top, left + width, top + height, CornerRadius(radius)))
    }
}

/** 一张比例为 [aspect]（宽比高）的图放在盒子里、完整放得下时的尺寸。 */
private fun fitSize(boxWidth: Float, boxHeight: Float, aspect: Float): ComposeSize =
    if (aspect > boxWidth / boxHeight) {
        ComposeSize(boxWidth, boxWidth / aspect)
    } else {
        ComposeSize(boxHeight * aspect, boxHeight)
    }

private fun restSize(boxWidth: Float, boxHeight: Float, aspect: Float): ComposeSize =
    if (aspect < LongImageAspect) ComposeSize(boxWidth, boxWidth / aspect) else fitSize(boxWidth, boxHeight, aspect)

/**
 * 两种播放器：[controls] 为真是普通视频，底下带进度条和播放控件；
 * 为假是实况，只有画面。
 *
 * 实况不能只在建好之后再关掉：播放器一切到可播，PlayerView 会自己把控件叫出来再淡掉，
 * 就是按住时闪的那一下。所以无控件的那套默认就藏住，并且不再自动弹出。
 */
private fun playerView(context: Context, player: ExoPlayer, controls: Boolean): PlayerView =
    (if (controls) {
        PlayerView(context)
    } else {
        // 代码里建出来的是 SurfaceView，不吃父层透明度，淡入淡出会变成整块闪现。
        // 实况走布局里指定的 TextureView，透明度才能一帧帧变。
        android.view.LayoutInflater.from(context)
            .inflate(com.mibo.app.R.layout.live_player_view, null) as PlayerView
    }).apply {
        if (!controls) {
            useController = false
            controllerAutoShow = false
            setControllerShowTimeoutMs(0)
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            hideController()
            setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
            setEnableComposeSurfaceSyncWorkaround(true)
        }
        this.player = player
        if (controls) {
            useController = true
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
        } else {
            hideController()
            player.addListener(object : androidx.media3.common.Player.Listener {
                override fun onEvents(
                    player: androidx.media3.common.Player,
                    events: androidx.media3.common.Player.Events,
                ) {
                    hideController()
                }
            })
        }
    }

private val VideoTopBarButtonHeight = MediaControlHeight


private val Speeds = listOf(1f, 1.25f, 1.5f, 2f, 3f)

internal fun formatVideoTime(ms: Long): String {
    val totalSec = ms.coerceAtLeast(0L) / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

internal fun calculateHorizontalScrubTargetMs(
    startPosMs: Long,
    durationMs: Long,
    draggedPx: Float,
    containerWidthPx: Float,
): Long {
    if (durationMs <= 0L || containerWidthPx <= 0f) return startPosMs.coerceAtLeast(0L)
    val spanMs = minOf(durationMs, 90_000L)
    val deltaMs = (draggedPx / containerWidthPx * spanMs).roundToLong()
    return (startPosMs + deltaMs).coerceIn(0L, durationMs)
}

private fun speedLabel(value: Float): String = when (value) {
    1f -> "1.0×"
    1.25f -> "1.25×"
    1.5f -> "1.5×"
    2f -> "2.0×"
    else -> "3.0×"
}

/** 播放页扁平图标按钮：无玻璃底、白色图标，与参考播放样式一致。 */
@Composable
private fun PlayerIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // 与看图页圆钮同一套玻璃材质（液态/高透跟随），不再是裸图标。
    MediaMaterialPill(
        modifier = modifier.size(40.dp),
        height = 40.dp,
        horizontalPadding = 0.dp,
        onClick = onClick,
    ) {
        content()
    }
}

/** 播放页底部动作项：图标在上、标签在下（标签自带当前值，如「倍速 1.0×」「画质 原画」）。 */
@Composable
private fun PlayerActionItem(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.height(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            icon()
        }
        Spacer(Modifier.height(3.dp))
        Text(label, color = Color.White, fontSize = 11.sp, maxLines = 1)
    }
}

/** 参考样式的细线进度条：白色已播段 + 圆点滑块；点按直接定位，横拖走 onScrub、松手 onScrubEnd。 */
@Composable
private fun PlayerSeekBar(
    positionMs: Long,
    durationMs: Long,
    onScrub: (Long) -> Unit,
    onScrubEnd: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var widthPx by remember { mutableStateOf(0f) }
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val baseFraction = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val fraction = dragFraction ?: baseFraction
    fun fractionToMs(f: Float): Long =
        (f.coerceIn(0f, 1f) * durationMs.toFloat()).toLong().coerceIn(0L, durationMs)
    Box(
        modifier = modifier
            .height(24.dp)
            .onSizeChanged { widthPx = it.width.toFloat() }
            .pointerInput(durationMs) {
                detectTapGestures { offset ->
                    if (durationMs > 0L && size.width > 0) {
                        onScrubEnd(fractionToMs(offset.x / size.width))
                    }
                }
            }
            .pointerInput(durationMs) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        if (durationMs > 0L && size.width > 0) {
                            val f = (offset.x / size.width).coerceIn(0f, 1f)
                            dragFraction = f
                            onScrub(fractionToMs(f))
                        }
                    },
                    onHorizontalDrag = { change, _ ->
                        if (durationMs > 0L && size.width > 0) {
                            val f = (change.position.x / size.width).coerceIn(0f, 1f)
                            dragFraction = f
                            onScrub(fractionToMs(f))
                        }
                    },
                    onDragEnd = {
                        dragFraction?.let { onScrubEnd(fractionToMs(it)) }
                        dragFraction = null
                    },
                    onDragCancel = {
                        dragFraction = null
                    },
                )
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .align(Alignment.Center)
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.28f)),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .height(3.dp)
                .align(Alignment.CenterStart)
                .clip(RoundedCornerShape(50))
                .background(Color.White),
        )
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset {
                    IntOffset(
                        (widthPx * fraction - 6.dp.toPx()).roundToInt().coerceAtLeast(0),
                        0,
                    )
                }
                .size(12.dp)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

@Composable
fun VideoScreen(nav: NavState, url: String, title: String, isLive: Boolean = false, altUrl: String = "", oid: String = "") {
    // SDR 视频同理：查看期间窗口回 SDR 色彩模式（见 App.mediaViewerCount）。
    DisposableEffect(Unit) {
        App.onMediaViewerOpened()
        onDispose { App.onMediaViewerClosed() }
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val liveRequested = remember(url, isLive) { isLive || isWeiboLiveLink(url) }
    // 调用方没带 oid 时从地址的 fid 参数里捞：没有 oid 就没法在签名过期后换新地址。
    val effectiveOid = remember(url, oid) {
        oid.ifBlank {
            Regex("""[?&]fid=([^&]+)""").find(url)?.groupValues?.get(1)
                ?.let { Uri.decode(it) }.orEmpty()
        }
    }
    val browserFallbackUrl = remember(url) {
        val unwrapped = unwrapWeiboLink(url)
        resolveWeiboLink(unwrapped) ?: unwrapped
    }
    // 时间线数据里的 stream_url_hd 最高只到 720p（个别还是 480p 冒充 hd），真正的档位阶梯
    // （1080P/2K/4K）只在 playinfo 接口的 urls 表里：带 oid 且画质偏好为原画时先去升档，
    // 失败/超时再回落时间线直链。无水印偏好不升档（它要的就是源文件直链那一档）。
    val wantUpgrade = remember(url, effectiveOid, liveRequested) {
        effectiveOid.startsWith("1034:") && !liveRequested && isDirectVideoStream(url) &&
            runCatching { App.settings.videoQuality }.getOrDefault(VideoQuality.Original) == VideoQuality.Original
    }
    var resolved by remember(url, liveRequested) {
        mutableStateOf<ResolvedVideo?>(
            if (!wantUpgrade && !liveRequested && isDirectVideoStream(url)) {
                ResolvedVideo.DirectStream(
                    url,
                    referer = defaultRefererFor(url),
                    isLive = false,
                    altUrl = altUrl.takeIf { it.isNotBlank() && it != url },
                )
            } else null,
        )
    }
    var expiredRefreshTried by remember(url, effectiveOid) { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var pendingDownloadAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var hud by remember { mutableStateOf("") }
    var hudTick by remember { mutableIntStateOf(0) }

    fun flash(text: String) {
        hud = text
        hudTick++
    }

    LaunchedEffect(hudTick, downloading) {
        if (hud.isNotEmpty() && !downloading) {
            delay(1400)
            hud = ""
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val action = pendingDownloadAction
        pendingDownloadAction = null
        if (granted) action?.invoke() else flash("没有存储权限")
    }

    fun runWithStoragePermission(action: () -> Unit) {
        val needsLegacyGrant = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) != PackageManager.PERMISSION_GRANTED
        if (needsLegacyGrant) {
            pendingDownloadAction = action
            permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            action()
        }
    }

    fun startVideoDownload(videoUrl: String, referer: String?) {
        if (downloading) return
        if (videoUrl.isBlank()) {
            flash("未检测到可下载的视频流，请先点击播放后再试")
            return
        }
        runWithStoragePermission {
            scope.launch {
                downloading = true
                val result = downloadVideoToGallery(context, videoUrl, referer) { statusText ->
                    hud = statusText
                }
                downloading = false
                result.onSuccess { flash("已保存视频到相册") }
                    .onFailure {
                        Log.e("MiboVideo", "download failed url=$videoUrl", it)
                        flash(it.message ?: "视频下载失败")
                    }
            }
        }
    }

    LaunchedEffect(url, liveRequested) {
        if (resolved == null) {
            resolved = if (wantUpgrade) {
                val upgraded = withTimeoutOrNull(4000) {
                    withContext(Dispatchers.IO) { resolveWeiboVideoByFid(effectiveOid, context.cacheDir) }
                } as? ResolvedVideo.DirectStream
                if (upgraded != null) {
                    val mergedAlt = upgraded.altUrl?.takeIf { it.isNotBlank() && it != upgraded.url }
                        ?: altUrl.takeIf { it.isNotBlank() && it != upgraded.url }
                    ProbeLog.append(
                        "video_upgrade",
                        JSONObject()
                            .put("oid", effectiveOid)
                            .put("from", url)
                            .put("to", upgraded.url),
                    )
                    upgraded.copy(altUrl = mergedAlt)
                } else {
                    ResolvedVideo.DirectStream(
                        url,
                        referer = defaultRefererFor(url),
                        isLive = false,
                        altUrl = altUrl.takeIf { it.isNotBlank() && it != url },
                    )
                }
            } else {
                resolvePlayableVideo(url, context.cacheDir, isLiveHint = liveRequested)
            }
        }
    }

    when (val current = resolved) {
        null -> {
            MiboPredictiveBackHandler(nav)
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    MiboRefreshSpinner()
                    Spacer(Modifier.height(12.dp))
                    Text(
                        if (liveRequested) "正在连接直播间…" else "正在解析视频…",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 13.sp,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MediaIconButton(onClick = { nav.pop() }, size = VideoTopBarButtonHeight) {
                        Icon(MiuixIcons.Close, "关闭", Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        title.ifBlank { if (liveRequested) "直播" else "视频" },
                        color = Color.White,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                }
            }
        }

        is ResolvedVideo.Unavailable -> {
            MiboPredictiveBackHandler(nav)
            val externalTarget = current.webUrl?.takeIf {
                it.startsWith("http://", true) || it.startsWith("https://", true)
            } ?: browserFallbackUrl.takeIf {
                it.startsWith("http://", true) || it.startsWith("https://", true)
            }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = current.message,
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center,
                    )
                    if (externalTarget != null) {
                        Spacer(Modifier.height(14.dp))
                        MediaMaterialPill(onClick = { openExternalUrl(context, externalTarget) }) {
                            Text("用浏览器打开", color = Color.White, fontSize = 13.sp)
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MediaIconButton(onClick = { nav.pop() }, size = VideoTopBarButtonHeight) {
                        Icon(MiuixIcons.Close, "关闭", Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        current.title?.takeIf { it.isNotBlank() } ?: title.ifBlank { "直播" },
                        color = Color.White,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                }
            }
        }

        is ResolvedVideo.DirectStream -> {
            val effectiveTitle = current.title?.takeIf { it.isNotBlank() }
                ?: title.ifBlank { if (current.isLive || liveRequested) "直播" else "" }
            // 画质双档探针：每次打开视频都落一行（alt 为空 = 这条视频没凑出第二档），供核对映射。
            LaunchedEffect(current.url, current.altUrl) {
                ProbeLog.append(
                    "video_quality",
                    JSONObject()
                        .put("pref", runCatching { App.settings.videoQuality.key }.getOrDefault(""))
                        .put("route", url)
                        .put("url", current.url)
                        .put("alt", current.altUrl.orEmpty()),
                )
            }
            DirectVideoPlayer(
                nav = nav,
                streamUrl = current.url,
                fallbackStreamUrl = current.fallbackUrl,
                referer = current.referer,
                title = effectiveTitle,
                isLive = current.isLive,
                hud = hud,
                flash = ::flash,
                onDownload = { u -> startVideoDownload(u, current.referer) },
                altStreamUrl = current.altUrl,
                videoKey = effectiveOid,
                onStreamExpired = {
                    if (expiredRefreshTried || effectiveOid.isBlank()) {
                        false
                    } else {
                        expiredRefreshTried = true
                        scope.launch {
                            val fresh = withTimeoutOrNull(8000) {
                                withContext(Dispatchers.IO) { resolveWeiboVideoByFid(effectiveOid, context.cacheDir) }
                            } as? ResolvedVideo.DirectStream
                            if (fresh != null && fresh.url.isNotBlank() && fresh.url != current.url) {
                                resolved = fresh
                            } else {
                                flash("视频播放失败（ERROR_CODE_IO_BAD_HTTP_STATUS）")
                            }
                        }
                        true
                    }
                },
            )
        }

        is ResolvedVideo.WebPage -> {
            WebVideoPlayer(
                nav = nav,
                pageUrl = current.url,
                title = current.title?.takeIf { it.isNotBlank() }
                    ?: title.ifBlank { if (current.isLive || liveRequested) "直播" else "视频" },
                hud = hud,
                flash = ::flash,
                onDownload = { detectedUrl -> startVideoDownload(detectedUrl, current.url) },
            )
        }
    }
}

@Composable
private fun DirectVideoPlayer(
    nav: NavState,
    streamUrl: String,
    fallbackStreamUrl: String?,
    referer: String?,
    title: String,
    isLive: Boolean,
    hud: String,
    flash: (String) -> Unit,
    onDownload: (String) -> Unit,
    altStreamUrl: String? = null,
    videoKey: String = "",
    onStreamExpired: () -> Boolean = { false },
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val activity = remember(context) { context.findActivity() }
    val audio = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    var activeStreamUrl by remember(streamUrl) { mutableStateOf(streamUrl) }
    // 画质双档：altUrlState 是另一档的地址，切换时与 activeStreamUrl 对调；quality 是当前档。
    var altUrlState by remember(streamUrl) { mutableStateOf(altStreamUrl) }
    var quality by remember {
        mutableStateOf(runCatching { App.settings.videoQuality }.getOrDefault(VideoQuality.Original))
    }
    var qualityMenu by remember { mutableStateOf(false) }
    // 切档后新播放器从原位置续播，并保持切换前的播放/暂停状态。
    var resumePositionMs by remember { mutableLongStateOf(0L) }
    var resumePlaying by remember { mutableStateOf(true) }
    // 小窗被 X 关掉时托管播放器已被释放：回前台时靠它让 remember 重新向托管要一个新实例，
    // 别攥着已释放的旧实例（ON_START 观察者在下面的生命周期块里 +1）。
    var reviveTick by remember { mutableIntStateOf(0) }
    // 播放位置记忆的键：优先视频 oid（不随签名刷新/画质档变化），无 oid 时用去 query 的
    // 首个流地址。remember 无键只取首帧的值，页内换档/刷新地址不换键。
    val positionKey = remember {
        videoKey.ifBlank { streamUrl.substringBefore('?') }
    }
    val player = remember(activeStreamUrl, referer, isLive, reviveTick) {
        if (!isLive) {
            // 点播走应用级托管：进出小窗时页面整棵重组，播放器本体与播放位置由托管保住。
            // 但切回时视频页会重新解析地址（升档/签名刷新），新地址与托管里存的不一致，
            // obtain 会判定换源重建播放器；托管里还留着播放器只可能是小窗回来（正常退出
            // 已释放），把它的位置与播放状态播种给新实例，续播不断档。
            val sessionPlayer = PipVideoSession.player
            // 位置优先级：画质切换 > 小窗托管播种 > 上次退出记住的位置（>3 秒且距结尾 >5 秒才续）。
            val rememberedMs = if (resumePositionMs > 0L || sessionPlayer != null) {
                0L
            } else {
                runCatching { App.store.videoPosition(positionKey) }.getOrNull()
                    ?.let { (pos, dur) ->
                        if (pos > 3_000L && (dur <= 0L || dur - pos > 5_000L)) pos else 0L
                    } ?: 0L
            }
            val startPositionMs = if (resumePositionMs > 0L) {
                resumePositionMs
            } else {
                sessionPlayer?.currentPosition?.coerceAtLeast(0L) ?: rememberedMs
            }
            val startPlaying = if (resumePositionMs > 0L) {
                resumePlaying
            } else {
                sessionPlayer?.let { it.isPlaying || it.playWhenReady } ?: resumePlaying
            }
            PipVideoSession.obtain(context, activeStreamUrl, referer, startPositionMs, startPlaying)
        } else {
            val effectiveReferer = referer?.takeIf { it.isNotBlank() } ?: defaultRefererFor(activeStreamUrl)
            val httpFactory = DefaultHttpDataSource.Factory().apply {
                setUserAgent(Api.WEB_UA)
                setAllowCrossProtocolRedirects(true)
                if (!effectiveReferer.isNullOrBlank()) {
                    setDefaultRequestProperties(mapOf("Referer" to effectiveReferer))
                }
            }
            val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
            ExoPlayer.Builder(context)
                .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
                .build()
                .apply {
                    addListener(
                        object : Player.Listener {
                            override fun onPlayerError(error: PlaybackException) {
                                Log.e("MiboVideo", "ExoPlayer error for $activeStreamUrl: ${error.errorCodeName}", error)
                                val fallback = fallbackStreamUrl?.takeIf { it.isNotBlank() && it != activeStreamUrl }
                                if (fallback != null) {
                                    activeStreamUrl = fallback
                                    return
                                }
                                if (!isLive && error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS && onStreamExpired()) return
                                flash(if (isLive) "直播加载失败（${error.errorCodeName}）" else "视频播放失败（${error.errorCodeName}）")
                            }
                        },
                    )
                    setMediaItem(MediaItem.fromUri(activeStreamUrl))
                    prepare()
                    if (resumePositionMs > 0L) seekTo(resumePositionMs)
                    playWhenReady = resumePlaying
                }
        }
    }
    // 本页 PlayerView 的引用：页面销毁时先把托管播放器从它身上摘下来，再谈去留。
    var boundPlayerView by remember { mutableStateOf<PlayerView?>(null) }

    var controlsVisible by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var playerIsLive by remember(activeStreamUrl) { mutableStateOf(false) }
    val liveMode = isLive || playerIsLive
    val currentLiveMode by rememberUpdatedState(liveMode)
    var durationMs by remember { mutableLongStateOf(0L) }
    // 实际播放流的分辨率与帧率，显示在顶部徽标（如 1920×1080 · 30fps），便于核对档位是否真清晰。
    var videoWidth by remember { mutableIntStateOf(0) }
    var videoHeight by remember { mutableIntStateOf(0) }
    var videoFps by remember { mutableFloatStateOf(0f) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var bufferedPositionMs by remember { mutableLongStateOf(0L) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableLongStateOf(0L) }
    var speed by remember { mutableFloatStateOf(1f) }
    var speedMenu by remember { mutableStateOf(false) }
    var longPressSpeedActive by remember { mutableStateOf(false) }
    var longPressSpeedLocked by remember { mutableStateOf(false) }
    var endedExitPending by remember { mutableStateOf(false) }
    val effectivePlaybackSpeed = if (liveMode) {
        1f
    } else if (longPressSpeedActive || longPressSpeedLocked) {
        3f
    } else {
        speed
    }

    LaunchedEffect(player, effectivePlaybackSpeed) {
        player.setPlaybackSpeed(effectivePlaybackSpeed)
    }

    LaunchedEffect(player, liveMode) {
        if (liveMode) {
            speedMenu = false
            longPressSpeedActive = false
            longPressSpeedLocked = false
            isScrubbing = false
            if (!player.isPlaying && player.playbackState != Player.STATE_ENDED) {
                player.playWhenReady = true
                player.play()
            }
        }
    }

    LaunchedEffect(endedExitPending) {
        if (endedExitPending) {
            flash("播放结束")
            delay(1200)
            nav.pop()
        }
    }

    fun syncPlayerState() {
        isPlaying = player.isPlaying
        isBuffering = player.playbackState == Player.STATE_BUFFERING
        if (player.isCurrentMediaItemLive) {
            playerIsLive = true
        }
        durationMs = player.duration.coerceAtLeast(0L)
        videoWidth = player.videoSize.width
        videoHeight = player.videoSize.height
        videoFps = player.videoFormat?.frameRate?.takeIf { it > 0f } ?: 0f
        bufferedPositionMs = player.bufferedPosition.coerceAtLeast(0L)
        if (!isScrubbing) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
        }
    }

    // 记播放位置：>3 秒且距结尾 >5 秒才记；播完/拖回开头则清记录，下次从头播。直播不记。
    fun persistPosition() {
        if (isLive || currentLiveMode) return
        runCatching {
            val pos = player.currentPosition.coerceAtLeast(0L)
            val dur = player.duration.coerceAtLeast(0L)
            when {
                player.playbackState == Player.STATE_ENDED -> App.store.clearVideoPosition(positionKey)
                dur > 0L && dur - pos <= 5_000L -> App.store.clearVideoPosition(positionKey)
                pos > 3_000L -> App.store.saveVideoPosition(positionKey, pos, dur)
                else -> App.store.clearVideoPosition(positionKey)
            }
        }
    }

    fun switchQuality(target: VideoQuality) {
        val targetUrl = altUrlState ?: return
        if (target == quality) return
        resumePositionMs = player.currentPosition
        resumePlaying = player.isPlaying || player.playWhenReady
        altUrlState = activeStreamUrl
        activeStreamUrl = targetUrl
        quality = target
        App.settings.applyVideoQuality(target)
        flash("画质已固定为${target.label}")
    }

    fun togglePlayPause() {
        if (currentLiveMode) return
        if (player.isPlaying) {
            player.pause()
            flash("已暂停")
        } else {
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(0L)
            }
            player.play()
            flash("继续播放")
        }
        syncPlayerState()
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                syncPlayerState()
                if (playbackState == Player.STATE_ENDED && !currentLiveMode) {
                    // 播完清位置记录，重进从头播。
                    runCatching { App.store.clearVideoPosition(positionKey) }
                    endedExitPending = true
                } else if (playbackState != Player.STATE_ENDED) {
                    endedExitPending = false
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                videoWidth = videoSize.width
                videoHeight = videoSize.height
            }
        }
        player.addListener(listener)
        // 点播的错误监听原先挂在 Builder 上；播放器改由托管建之后挪到这里，逻辑不变：
        // 有备用地址先切备用地址，都不行才提示（直播仍走 Builder 上那个）。
        val pipErrorListener = if (isLive) {
            null
        } else {
            object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    Log.e("MiboVideo", "ExoPlayer error for $activeStreamUrl: ${error.errorCodeName}", error)
                    val fallback = fallbackStreamUrl?.takeIf { it.isNotBlank() && it != activeStreamUrl }
                    if (fallback != null) {
                        activeStreamUrl = fallback
                        return
                    }
                    if (error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS && onStreamExpired()) return
                    flash("视频播放失败（${error.errorCodeName}）")
                }
            }
        }
        if (pipErrorListener != null) player.addListener(pipErrorListener)
        syncPlayerState()
        onDispose {
            player.removeListener(listener)
            if (pipErrorListener != null) player.removeListener(pipErrorListener)
            if (isLive) {
                player.release()
            } else {
                // 正常退出播放页（非进小窗、且仍是托管的当前实例）先记位置再释放，
                // 重进同一视频续播；切画质换实例时托管已指向新实例，不在这里记。
                if (!PipVideoSession.inPip && !PipVideoSession.enteringPip &&
                    PipVideoSession.player === player
                ) {
                    persistPosition()
                }
                // 点播不随页面释放：先把托管播放器从本页视图上摘下来，再让托管决定去留
                // （进小窗时留给小窗视图接着播，正常退出视频页时由托管停播释放）。
                val view = boundPlayerView
                if (view != null && view.player === player) {
                    view.player = null
                    PipVideoSession.detachAnchor(view)
                }
                PipVideoSession.onViewerDisposed(player)
            }
        }
    }

    // 切到后台（回桌面 / 切应用 / 锁屏）就暂停：不在前台不出声；回前台保持暂停，
    // 由用户手动继续。与看图页内嵌播放器同一套口径（ON_PAUSE）。
    // 例外是画中画：进小窗的窗口期和在小窗里都不暂停，小窗就是要接着播。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    val keepForPip = !isLive &&
                        (PipVideoSession.enteringPip || PipVideoSession.inPip ||
                            activity?.isInPictureInPictureMode == true)
                    if (!keepForPip && (player.isPlaying || player.playWhenReady)) {
                        player.pause()
                    }
                    // 切后台顺手记位置，进程被杀/小窗被关后重进也能续上。
                    if (!keepForPip) persistPosition()
                }
                Lifecycle.Event.ON_START -> {
                    // 小窗被 X 关掉时托管已把播放器释放：回前台重新要一个，别攥着死实例。
                    if (!isLive && PipVideoSession.player !== player) {
                        reviveTick++
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 小窗期间画面被小窗的 PlayerView 接管（同一播放器只能绑一块 Surface）；
    // 展开回全屏时本页视图的 player 属性没变、update 不会回绑，手动摘下再绑回，
    // 让 Surface 重新接上。界面树保活后这一步是回全屏唯一需要的动作。
    LaunchedEffect(PipVideoSession.inPip) {
        if (!PipVideoSession.inPip && !isLive && PipVideoSession.player === player) {
            boundPlayerView?.let { view ->
                if (view.player === player) {
                    view.player = null
                    view.player = player
                }
            }
        }
    }

    LaunchedEffect(player, controlsVisible, isScrubbing) {
        if (!controlsVisible) return@LaunchedEffect
        while (true) {
            syncPlayerState()
            delay(250)
        }
    }

    // 播放中每 5 秒落一次位置：小窗被 X 关、进程被杀等没走正常退出路径时，
    // 重进也能续到最近位置（最多丢 5 秒）。
    LaunchedEffect(player) {
        while (true) {
            delay(5_000)
            if (player.isPlaying) persistPosition()
        }
    }

    LaunchedEffect(controlsVisible, isPlaying, speedMenu, qualityMenu, isScrubbing) {
        if (controlsVisible && isPlaying && !speedMenu && !qualityMenu && !isScrubbing) {
            delay(5000)
            controlsVisible = false
        }
    }

    // 播放时屏幕常亮：播放中置 FLAG_KEEP_SCREEN_ON，暂停/结束即清，离开播放页也清。
    LaunchedEffect(activity, isPlaying) {
        val window = activity?.window ?: return@LaunchedEffect
        if (isPlaying) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    DisposableEffect(activity) {
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    fun windowBrightness(): Float {
        val attr = activity?.window?.attributes?.screenBrightness ?: -1f
        if (attr in 0.01f..1f) return attr
        return runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
        }.getOrDefault(0.5f)
    }

    fun applyBrightness(value: Float) {
        val window = activity?.window ?: return
        val params = window.attributes
        params.screenBrightness = value
        window.attributes = params
    }

    // 横屏按钮：按当前方向取反；离开播放页时恢复不锁定，避免把方向锁带出播放器。
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    fun toggleOrientation() {
        val act = activity ?: return
        act.requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
    }

    DisposableEffect(activity) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // 全屏（横屏）时系统状态栏跟控件一起显隐：进度条/顶栏在，状态栏就在；
    // 控件自动隐藏，状态栏跟着隐藏，画面真正全屏。竖屏不干预，状态栏常驻。
    ViewerSystemBars(visible = !isLandscape || controlsVisible)

    MiboPredictiveBackHandler(nav)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    controllerAutoShow = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    this.player = player
                    // 点播把这块视图登记为小窗的源区域锚点（进窗动画从这里长出去）。
                    if (!isLive) PipVideoSession.attachAnchor(this)
                }.also { boundPlayerView = it }
            },
            // 切画质会换一个新的 ExoPlayer 实例：必须把 PlayerView 重新绑到新 player，
            // 否则 view 还连着已释放的旧 player —— 画面停在最后一帧，只有新 player 的声音在放。
            update = { view ->
                if (view.player !== player) {
                    view.player = player
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (isBuffering) {
            MiboRefreshSpinner(
                modifier = Modifier.align(Alignment.Center),
                size = 30.dp,
            )
        }

        // 手势层铺在底部与顶部控件下面：竖屏单点暂停/继续播放，全屏单点只显隐控件、双击才暂停/继续，
        // 左右拖动联动底部进度条快进/快退，左半上下划调亮度、右半上下划调音量，长按临时 3× 倍速并支持下滑锁定。
        // 直播模式下单点仅切换控件显隐，禁用倍速、进度拖动与暂停。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(liveMode) {
                    if (currentLiveMode) return@pointerInput
                    var startPos = 0L
                    var dur = 0L
                    var draggedX = 0f
                    var active = false
                    detectHorizontalDragGestures(
                        onDragStart = {
                            if (currentLiveMode || longPressSpeedActive) {
                                active = false
                                return@detectHorizontalDragGestures
                            }
                            if (speedMenu) speedMenu = false
                            dur = player.duration.takeIf { it > 0L } ?: 0L
                            active = dur > 0L
                            if (active) {
                                startPos = player.currentPosition.coerceIn(0L, dur)
                                draggedX = 0f
                                isScrubbing = true
                                scrubPositionMs = startPos
                                controlsVisible = true
                            }
                        },
                        onHorizontalDrag = { change, dx ->
                            if (!active || currentLiveMode || longPressSpeedActive) return@detectHorizontalDragGestures
                            change.consume()
                            draggedX += dx
                            val target = calculateHorizontalScrubTargetMs(
                                startPosMs = startPos,
                                durationMs = dur,
                                draggedPx = draggedX,
                                containerWidthPx = size.width.toFloat(),
                            )
                            scrubPositionMs = target
                            flash("${formatVideoTime(target)} / ${formatVideoTime(dur)}")
                        },
                        onDragEnd = {
                            if (!active) return@detectHorizontalDragGestures
                            player.seekTo(scrubPositionMs)
                            positionMs = scrubPositionMs
                            isScrubbing = false
                            active = false
                        },
                        onDragCancel = {
                            if (!active) return@detectHorizontalDragGestures
                            isScrubbing = false
                            active = false
                        },
                    )
                }
                .pointerInput(Unit) {
                    var left = true
                    var startBrightness = 0.5f
                    var startVolume = 0
                    var maxVolume = 1
                    var dragged = 0f
                    var verticalActive = false
                    detectVerticalDragGestures(
                        onDragStart = { position ->
                            if (longPressSpeedActive) {
                                verticalActive = false
                                return@detectVerticalDragGestures
                            }
                            verticalActive = true
                            left = position.x < size.width / 2f
                            dragged = 0f
                            if (left) {
                                startBrightness = windowBrightness()
                            } else {
                                startVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                                maxVolume = audio
                                    .getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                    .coerceAtLeast(1)
                            }
                        },
                        onVerticalDrag = { change, dy ->
                            if (!verticalActive || longPressSpeedActive) return@detectVerticalDragGestures
                            change.consume()
                            dragged += dy
                            val ratio = -dragged / size.height
                            if (left) {
                                val value = (startBrightness + ratio).coerceIn(0.02f, 1f)
                                applyBrightness(value)
                                flash("亮度 ${(value * 100).roundToInt()}%")
                            } else {
                                val value = (startVolume + ratio * maxVolume)
                                    .roundToInt()
                                    .coerceIn(0, maxVolume)
                                audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0)
                                flash("音量 ${value * 100 / maxVolume}%")
                            }
                        },
                        onDragEnd = { verticalActive = false },
                        onDragCancel = { verticalActive = false },
                    )
                }
                .pointerInput(liveMode, isLandscape) {
                    detectTapGestures(
                        onTap = {
                            when {
                                speedMenu -> speedMenu = false
                                qualityMenu -> qualityMenu = false
                                currentLiveMode -> controlsVisible = !controlsVisible
                                // 全屏单击只显隐控制条：想收起进度条/顶栏时不会误暂停。
                                isLandscape -> controlsVisible = !controlsVisible
                                else -> {
                                    controlsVisible = true
                                    togglePlayPause()
                                }
                            }
                        },
                        // 全屏暂停/继续改走双击（竖屏不设双击，单击立即响应不等待）。
                        onDoubleTap = if (isLandscape) {
                            {
                                if (!currentLiveMode) {
                                    controlsVisible = true
                                    togglePlayPause()
                                }
                            }
                        } else {
                            null
                        },
                        onLongPress = { /* 长按 3× 倍速与锁定解锁由下方 awaitEachGesture 接管 */ },
                    )
                }
                .pointerInput(liveMode) {
                    if (currentLiveMode) return@pointerInput
                    val lockDragThresholdPx = with(this) { 48.dp.toPx() }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (currentLiveMode) return@awaitEachGesture
                        var lastPos = down.position
                        val movedOrLifted = withTimeoutOrNull(
                            viewConfiguration.longPressTimeoutMillis
                        ) {
                            var early = false
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null || !change.pressed) {
                                    early = true
                                    break
                                }
                                lastPos = change.position
                                if ((change.position - down.position).getDistance() >
                                    viewConfiguration.touchSlop
                                ) {
                                    early = true
                                    break
                                }
                            }
                            early
                        } ?: false
                        if (movedOrLifted) return@awaitEachGesture

                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (longPressSpeedLocked) {
                            longPressSpeedLocked = false
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.changes.none { it.pressed }) break
                            }
                            return@awaitEachGesture
                        }

                        longPressSpeedActive = true
                        val anchorY = lastPos.y
                        while (true) {
                            val event = awaitPointerEvent()
                            val tracked = event.changes.firstOrNull { it.id == down.id }
                            if (tracked != null && tracked.pressed && !longPressSpeedLocked) {
                                if (tracked.position.y - anchorY >= lockDragThresholdPx) {
                                    longPressSpeedLocked = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            }
                            if (event.changes.none { it.pressed }) break
                        }
                        longPressSpeedActive = false
                    }
                },
        )

        AnimatedVisibility(
            visible = controlsVisible || speedMenu || qualityMenu,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent),
                        ),
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {}
                    .statusBarsPadding()
                    .padding(8.dp),
            ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlayerIconButton(onClick = { nav.pop() }) {
                    Icon(MiuixIcons.Back, "返回", Modifier.size(22.dp), tint = Color.White)
                }
                if (liveMode) {
                    val liveShape = RoundedCornerShape(50)
                    Spacer(Modifier.width(8.dp))
                    Row(
                        modifier = Modifier
                            .clip(liveShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFFF3B30)),
                        )
                        Text("直播", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                }
                if (liveMode) {
                    Spacer(Modifier.width(10.dp))
                    Text(
                        title,
                        color = Color.White,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                    PlayerIconButton(onClick = { onDownload(activeStreamUrl) }) {
                        Icon(MiuixIcons.Download, "下载视频", Modifier.size(20.dp), tint = Color.White)
                    }
                    Spacer(Modifier.width(2.dp))
                }
                PlayerIconButton(onClick = { toggleOrientation() }) {
                    Icon(
                        MiboIcons.Fullscreen,
                        if (isLandscape) "切回竖屏" else "横屏",
                        Modifier.size(20.dp),
                        tint = Color.White,
                    )
                }
            }
            if (!liveMode) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    // 顶部徽标显示实际分辨率 + 帧率（如 1920×1080 · 30fps），不带档位名；
                    // 分辨率还没出来时短暂显示档位名。底部「画质 原画」保持不变。
                    ResolutionBadge(
                        if (videoWidth > 0 && videoHeight > 0) {
                            if (videoFps > 0f) {
                                "${videoWidth}×${videoHeight} · ${Math.round(videoFps)}fps"
                            } else {
                                "${videoWidth}×${videoHeight}"
                            }
                        } else {
                            quality.label
                        },
                    )
                }
            }
            }
        }

        AnimatedVisibility(
            visible = !liveMode && (controlsVisible || speedMenu || qualityMenu),
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)),
                        ),
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {}
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                val displayPos = if (isScrubbing) scrubPositionMs else positionMs
                if (title.isNotBlank()) {
                    Text(
                        title,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatVideoTime(displayPos),
                        color = Color.White,
                        fontSize = 12.sp,
                        modifier = Modifier.widthIn(min = 40.dp),
                    )
                    PlayerSeekBar(
                        positionMs = displayPos,
                        durationMs = durationMs,
                        onScrub = { ms ->
                            isScrubbing = true
                            scrubPositionMs = ms
                        },
                        onScrubEnd = { ms ->
                            player.seekTo(ms)
                            positionMs = ms
                            isScrubbing = false
                        },
                        modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                    )
                    Text(
                        text = "-" + formatVideoTime((durationMs - displayPos).coerceAtLeast(0L)),
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.sp,
                        modifier = Modifier.widthIn(min = 40.dp),
                        textAlign = TextAlign.End,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        PlayerActionItem(
                            label = "倍速 ${speedLabel(effectivePlaybackSpeed)}",
                            onClick = { speedMenu = !speedMenu },
                        ) {
                            Icon(MiuixIcons.Recent, "倍速", Modifier.size(22.dp), tint = Color.White)
                        }
                        OverlayListPopup(
                            show = speedMenu,
                            popupPositionProvider = ListPopupDefaults.DropdownPositionProvider,
                            onDismissRequest = { speedMenu = false },
                        ) {
                            val dismiss = LocalDismissState.current
                            ListPopupColumn {
                                Speeds.forEachIndexed { index, value ->
                                    DropdownImpl(
                                        item = DropdownItem(text = speedLabel(value)),
                                        optionSize = Speeds.size,
                                        isSelected = !longPressSpeedLocked && speed == value,
                                        index = index,
                                        onSelectedIndexChange = {
                                            speed = value
                                            longPressSpeedLocked = false
                                            flash("${speedLabel(value)} 倍速")
                                            dismiss?.invoke()
                                        },
                                    )
                                }
                            }
                        }
                    }
                    PlayerActionItem(
                        label = if (isPlaying) "暂停" else "播放",
                        onClick = ::togglePlayPause,
                    ) {
                        Icon(
                            if (isPlaying) MiuixIcons.Pause else MiuixIcons.Play,
                            if (isPlaying) "暂停" else "播放",
                            Modifier.size(22.dp),
                            tint = Color.White,
                        )
                    }
                    Box {
                        PlayerActionItem(
                            label = "画质 ${quality.label}",
                            onClick = {
                                if (altUrlState != null) {
                                    qualityMenu = !qualityMenu
                                } else {
                                    flash("当前视频只有一档画质")
                                }
                            },
                        ) {
                            Box(
                                modifier = Modifier
                                    .border(1.5.dp, Color.White, RoundedCornerShape(4.dp))
                                    .padding(horizontal = 3.dp, vertical = 1.dp),
                            ) {
                                Text("HQ", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        OverlayListPopup(
                            show = qualityMenu,
                            popupPositionProvider = ListPopupDefaults.DropdownPositionProvider,
                            onDismissRequest = { qualityMenu = false },
                        ) {
                            val dismiss = LocalDismissState.current
                            ListPopupColumn {
                                VideoQuality.entries.forEachIndexed { index, q ->
                                    DropdownImpl(
                                        item = DropdownItem(text = q.label),
                                        optionSize = VideoQuality.entries.size,
                                        isSelected = quality == q,
                                        index = index,
                                        onSelectedIndexChange = {
                                            switchQuality(q)
                                            dismiss?.invoke()
                                        },
                                    )
                                }
                            }
                        }
                    }
                    PlayerActionItem(
                        label = "小窗",
                        onClick = {
                            if (!PipVideoSession.enterPip()) {
                                Toast.makeText(
                                    context,
                                    "小窗不可用，请检查系统的画中画权限",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                    ) {
                        Icon(
                            MiboIcons.PictureInPicture,
                            "小窗",
                            Modifier.size(22.dp),
                            tint = Color.White,
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = !liveMode && (longPressSpeedActive || longPressSpeedLocked),
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 58.dp),
        ) {
            MediaMaterialPill(
                onClick = if (longPressSpeedLocked) {
                    { longPressSpeedLocked = false }
                } else {
                    null
                },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (longPressSpeedLocked) {
                        Icon(
                            imageVector = MiuixIcons.Lock,
                            contentDescription = "已锁定倍速",
                            tint = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        text = if (longPressSpeedLocked) {
                            "3.0× 已锁定 · 长按解锁"
                        } else {
                            "3.0× 快进中 · 下滑锁定"
                        },
                        color = if (longPressSpeedLocked) MiuixTheme.colorScheme.primary else LocalContentColor.current,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }

        if (hud.isNotEmpty()) {
            Text(
                text = hud,
                color = Color.White,
                fontSize = 15.sp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

private const val VideoSnifferJs = """
(function() {
  if (window.__miboSnifferInstalled) return;
  window.__miboSnifferInstalled = true;
  function report(u) {
    if (u && typeof u === 'string' && !u.startsWith('blob:')) {
      try { MiboVideoSniffer.onMediaUrl(u); } catch (e) {}
    }
  }
  function scanVideos() {
    var vids = document.querySelectorAll('video, source');
    for (var i = 0; i < vids.length; i++) {
      report(vids[i].currentSrc || vids[i].src || vids[i].getAttribute('src'));
    }
  }
  var origFetch = window.fetch;
  if (origFetch) {
    window.fetch = function(input) {
      try { report(typeof input === 'string' ? input : input.url); } catch (e) {}
      return origFetch.apply(this, arguments);
    };
  }
  var origOpen = XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open = function(method, url) {
    try { report(url); } catch (e) {}
    return origOpen.apply(this, arguments);
  };
  scanVideos();
  setInterval(scanVideos, 1500);
})();
"""

@android.annotation.SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
private fun WebVideoPlayer(
    nav: NavState,
    pageUrl: String,
    title: String,
    hud: String,
    flash: (String) -> Unit,
    onDownload: (String) -> Unit,
) {
    var sniffedMp4 by remember(pageUrl) { mutableStateOf<String?>(null) }
    var sniffedM3u8 by remember(pageUrl) { mutableStateOf<String?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var pageTitle by remember(pageUrl) { mutableStateOf(title) }
    var customView by remember { mutableStateOf<View?>(null) }
    var customCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

    fun recordMedia(candidate: String) {
        if (!isSniffableMediaUrl(candidate)) return
        if (isM3u8Stream(candidate)) {
            if (sniffedM3u8 == null) sniffedM3u8 = candidate
        } else {
            sniffedMp4 = candidate
        }
    }

    BackHandler(enabled = customView != null || canGoBack) {
        when {
            customView != null -> customCallback?.onCustomViewHidden()
            canGoBack -> webView?.goBack()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF141414))
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MediaIconButton(onClick = { nav.pop() }, size = VideoTopBarButtonHeight) {
                    Icon(MiuixIcons.Close, "关闭", Modifier.size(18.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    pageTitle,
                    color = Color.White,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 10.dp),
                )
                MediaIconButton(
                    size = VideoTopBarButtonHeight,
                    onClick = {
                        val direct = sniffedMp4 ?: sniffedM3u8
                        if (direct != null) {
                            onDownload(direct)
                        } else {
                            val view = webView
                            if (view == null) {
                                flash("未检测到可下载的视频流")
                            } else {
                                view.evaluateJavascript(
                                    "(() => { const v = document.querySelector('video'); return v ? (v.currentSrc || v.src || '') : ''; })()",
                                ) { raw ->
                                    val cleaned = raw.trim('"').replace("\\/", "/")
                                    if (cleaned.startsWith("http://", true) || cleaned.startsWith("https://", true)) {
                                        onDownload(cleaned)
                                    } else {
                                        flash("未检测到可下载的视频流，请先点击播放后再试")
                                    }
                                }
                            }
                        }
                    },
                ) {
                    Icon(MiuixIcons.Download, "下载视频", Modifier.size(18.dp))
                }
            }

            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        val wv = this
                        CookieManager.getInstance().apply {
                            setAcceptCookie(true)
                            setAcceptThirdPartyCookies(wv, true)
                        }
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        settings.userAgentString = Api.WEB_UA
                        addJavascriptInterface(
                            object {
                                @JavascriptInterface
                                fun onMediaUrl(url: String) {
                                    post { recordMedia(url) }
                                }
                            },
                            "MiboVideoSniffer",
                        )
                        webChromeClient = object : WebChromeClient() {
                            override fun onReceivedTitle(view: WebView?, t: String?) {
                                if (!t.isNullOrBlank()) pageTitle = t
                            }

                            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                                if (customView != null) {
                                    callback?.onCustomViewHidden()
                                    return
                                }
                                customView = view
                                customCallback = callback
                            }

                            override fun onHideCustomView() {
                                customView = null
                                customCallback = null
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                request: WebResourceRequest,
                            ): Boolean {
                                val target = request.url?.toString().orEmpty()
                                val host = request.url?.host?.lowercase().orEmpty()
                                if (host == "app.iqiyi.com" || host == "d.iqiyi.com" || host == "mbdapp.iqiyi.com") {
                                    return true
                                }
                                if (target.startsWith("http://", true) || target.startsWith("https://", true)) {
                                    return false
                                }
                                val resolvedPrivate = resolveWeiboLink(target)
                                if (resolvedPrivate != null && resolvedPrivate != view.url) {
                                    view.loadUrl(resolvedPrivate)
                                } else {
                                    extractIntentFallbackUrl(target)?.let { view.loadUrl(it) }
                                }
                                return true
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): WebResourceResponse? {
                                val reqUrl = request?.url?.toString().orEmpty()
                                if (isSniffableMediaUrl(reqUrl)) {
                                    post { recordMedia(reqUrl) }
                                }
                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                canGoBack = view.canGoBack()
                                view.evaluateJavascript(VideoSnifferJs, null)
                            }
                        }
                        loadUrl(pageUrl)
                        webView = this
                    }
                },
                modifier = Modifier.fillMaxSize().weight(1f),
                onRelease = { view ->
                    view.stopLoading()
                    view.destroy()
                },
            )
        }

        customView?.let { fsView ->
            AndroidView(
                factory = { fsView },
                modifier = Modifier.fillMaxSize().background(Color.Black),
            )
        }

        if (hud.isNotEmpty()) {
            Text(
                text = hud,
                color = Color.White,
                fontSize = 15.sp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}
