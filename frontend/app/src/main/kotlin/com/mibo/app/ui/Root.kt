package com.mibo.app.ui

import android.os.Build
import android.view.RoundedCorner
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.kyant.backdrop.backdrops.layerBackdrop as kyantLayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop as rememberKyantLayerBackdrop
import com.mibo.app.App
import com.mibo.app.peace.PeaceNetworkInterceptor
import com.mibo.app.peace.PeacePolicy
import com.mibo.app.data.Pic
import com.mibo.app.data.StatusMemory
import com.mibo.app.data.normalizeWeiboMediaUrl
import com.mibo.app.data.superTopicId
import com.mibo.app.screen.AboutScreen
import com.mibo.app.screen.AccountRelatedScreen
import com.mibo.app.screen.AccountsScreen
import com.mibo.app.screen.BarPositionScreen
import com.mibo.app.screen.BlockedAuthorsScreen
import com.mibo.app.screen.CaptchaHost
import com.mibo.app.screen.ChatScreen
import com.mibo.app.screen.ContainerScreen
import com.mibo.app.screen.DetailScreen
import com.mibo.app.screen.DraftsScreen
import com.mibo.app.screen.EditHistoryScreen
import com.mibo.app.screen.FavoritesScreen
import com.mibo.app.screen.HistoryScreen
import com.mibo.app.screen.ImageViewerScreen
import com.mibo.app.screen.KeywordBlockScreen
import com.mibo.app.screen.LoginScreen
import com.mibo.app.screen.MyLikesScreen
import com.mibo.app.screen.NearbyScreen
import com.mibo.app.screen.NotificationsScreen
import com.mibo.app.screen.NotifySettingsScreen
import com.mibo.app.screen.ProfileScreen
import com.mibo.app.screen.ProfileSearchScreen
import com.mibo.app.screen.PublishScreen
import com.mibo.app.screen.RelationsScreen
import com.mibo.app.screen.SettingsGroupScreen
import com.mibo.app.screen.SettingsScreen
import com.mibo.app.screen.SmsLoginScreen
import com.mibo.app.screen.SuperTopicScreen
import com.mibo.app.screen.TopicFeedScreen
import com.mibo.app.screen.TopicScreen
import com.mibo.app.screen.VideoScreen
import com.mibo.app.screen.VisitorMintHost
import com.mibo.app.screen.VoteScreen
import com.mibo.app.screen.WebScreen
import com.mibo.app.ui.components.CommentComposerHost
import com.mibo.app.ui.components.ConfirmDialog
import com.mibo.app.ui.components.EditStatusComposerHost
import com.mibo.app.ui.components.ImageSaver
import com.mibo.app.ui.components.LocalImageSaver
import com.mibo.app.ui.components.RepostComposerHost
import com.mibo.app.ui.components.SaveHud
import com.mibo.app.ui.components.SaveImageItem
import com.mibo.app.ui.components.SaveImagesMenu
import com.mibo.app.ui.components.UpdateDialog
import com.mibo.app.ui.components.rememberImageSaveState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.squircle.addSquircleRect
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.MiuixPopupUtils.Companion.MiuixPopupHost

/**
 * How far a back gesture must pull before the page is committed to leaving. A release
 * from there returns for good: the page is most of the way out, so springing it back
 * open reads as a bug.
 */
private const val LandedProgress = 0.2f

/** Width at which the next page is read beside the list instead of over it. */
private const val WideLayoutMinWidthDp = 600

/**
 * The list's share of a wide window. Weights are relative: 0.72 against the pane's 1 leaves the
 * list about 42% — roughly 250dp on a 600dp window, 350dp on a phone in landscape.
 */
private const val ListPaneWeight = 0.72f
private const val DetailPaneWeight = 1f

/**
 * 链接指向的正是当前详情页这一条时为 true：不要再压一层相同详情，改走刷新补拉。
 * 路由里的 id 可能是 Base62 mid、链接里可能是数字 id（反之亦然），除路由字段外
 * 再按 [StatusMemory] 里登记过的那条核对 id / mid 两种形态。
 */
private fun isCurrentDetail(route: Route.Detail, statusId: String): Boolean {
    if (route.id == statusId || (route.mid.isNotBlank() && route.mid == statusId)) return true
    val status = StatusMemory.find(route.id)
        ?: route.mid.takeIf { it.isNotBlank() }?.let { StatusMemory.find(it) }
    return status != null && (status.id == statusId || status.mid == statusId)
}

@Composable
fun MiboRoot(nav: NavState) {
    val scope = rememberCoroutineScope()
    SideEffect { nav.attach(scope) }

    // A wide window reads the next page beside the list instead of over it. The host owns the
    // window measurements, so it tells the navigator once per configuration change.
    val wide = LocalConfiguration.current.screenWidthDp >= WideLayoutMinWidthDp
    SideEffect { nav.wide = wide }

    // The pane belongs to the tab it was opened from: switching tabs closes it, so the left list
    // and the right page never show two different sections.
    var lastMainTab by remember { mutableIntStateOf(nav.mainTab) }
    LaunchedEffect(nav.mainTab) {
        if (nav.mainTab != lastMainTab) {
            lastMainTab = nav.mainTab
            nav.dismissPane()
        }
    }

    // 启动时顺手续一次网页登录态。
    LaunchedEffect(Unit) { App.repo.refreshSessionIfStale() }

    // 启动时静默查一次更新：自动检查更新与启动检测更新都打开时，每次启动应用自动发请求。
    LaunchedEffect(Unit) {
        if (!App.settings.autoCheckUpdate || !App.settings.checkUpdateOnStartup) return@LaunchedEffect
        App.checkUpdate(manual = false)
    }

    // The search field keeps focus after its result opens a page, and the IME's candidate bar
    // then floats over whatever is on top. Drop focus on every navigation.
    val focusManager = LocalFocusManager.current
    LaunchedEffect(nav.navigationVersion) { focusManager.clearFocus(force = true) }

    MiboPredictiveBackHandler(nav)

    val context = LocalContext.current
    val linkHandler = remember(nav, scope, context) {
        { raw: String ->
            val current = nav.stack.lastOrNull()?.route
            val readOnly = (current is Route.Detail && current.readOnly) || App.repo.guest
            fun openWebPage(rawTarget: String) {
                val target = unwrapShopRedirect(rawTarget)
                if (isExternalShopLink(target) && openShopApp(context, target)) {
                    // 已定向递给电商 App，不再往下走。
                } else if (!App.settings.inAppBrowser && isExternalWebLink(target)) {
                    openExternalUrl(context, target)
                } else {
                    nav.push(Route.Web(target, "网页"))
                }
            }
            fun openImageViewer(imageUrl: String) {
                val normalized = normalizeWeiboMediaUrl(imageUrl)
                nav.push(Route.Images(listOf(Pic(thumb = normalized, large = normalized)), 0))
            }
            fun dispatchResolved(url: String, allowShortLink: Boolean) {
                val voteId = weiboVoteId(url)
                val statusId = weiboStatusId(url)
                val uid = weiboUserId(url)
                val mention = weiboMentionName(url)
                val topicId = superTopicId(url)
                val topicQuery = weiboTopicQuery(url)
                when {
                    topicId != null -> nav.push(
                        Route.SuperTopic(
                            topicId,
                            resolveWeiboLink(url) ?: "https://m.weibo.cn/p/index?containerid=$topicId",
                        ),
                    )
                    topicQuery != null -> nav.push(Route.TopicFeed(topicQuery))
                    voteId != null -> nav.push(
                        if (readOnly) {
                            Route.Web("https://vote.weibo.com/h5/index/index?vote_id=$voteId", "投票")
                        } else Route.Vote(voteId),
                    )
                    isImageLink(url) -> openImageViewer(url)
                    isWeiboPhotoPageLink(url) -> scope.launch {
                        val resolvedTarget = resolveWeiboLink(url) ?: url
                        val pics = App.repo.resolveWeiboPhotoPics(resolvedTarget)
                        if (pics.isNotEmpty()) {
                            nav.push(Route.Images(pics, 0))
                        } else {
                            openWebPage(resolvedTarget)
                        }
                    }
                    isWeiboLiveLink(url) -> nav.push(Route.Video(resolveWeiboLink(url) ?: url, "直播", isLive = true))
                    isVideoLink(url) -> nav.push(Route.Video(resolveWeiboLink(url) ?: url, "视频"))
                    isWeiboWboxLink(url) ->
                        App.toast("微博小程序（wbox）依赖官方客户端内核，第三方客户端暂不支持打开")
                    url.contains("containerid=231601_", ignoreCase = true) ->
                        App.toast("该微博卡片详情暂不支持在第三方客户端打开，可直接查看上方卡片图")
                    statusId != null -> if (current is Route.Detail && isCurrentDetail(current, statusId)) {
                        App.requestDetailRefresh(current.id)
                    } else {
                        nav.push(Route.Detail(statusId, "", readOnly))
                    }
                    uid != null -> nav.push(Route.Profile(uid))
                    // @ 只有昵称，得先换成 uid；换不到才退回内置 WebView。
                    mention != null -> scope.launch {
                        val target = runCatching { App.repo.uidForName(mention) }.getOrNull()
                        if (target != null) {
                            nav.push(Route.Profile(target))
                        } else {
                            resolveWeiboLink(raw)?.let { nav.push(Route.Web(it, mention)) }
                        }
                    }
                    isShopResolveLink(url) -> scope.launch {
                        val start = linkcardShopGoodsUrl(url) ?: url
                        val resolved = App.repo.resolveShortUrl(start)
                        openWebPage(unwrapWeiboLink(resolved))
                    }
                    allowShortLink && isWeiboShortLink(url) -> scope.launch {
                        val rawResolved = App.repo.resolveShortUrl(url)
                        val resolved = unwrapWeiboLink(rawResolved)
                        dispatchResolved(resolved, allowShortLink = false)
                    }
                    else -> resolveWeiboLink(url)?.let(::openWebPage)
                }
            }
            dispatchResolved(unwrapWeiboLink(raw), allowShortLink = true)
            Unit
        }
    }

    LaunchedEffect(App.deepLinkVersion) {
        val deepLink = App.consumeDeepLink() ?: return@LaunchedEffect
        val unwrapped = unwrapWeiboBrowserUrl(deepLink) ?: deepLink
        if (!isWeiboHomeLink(unwrapped)) {
            linkHandler(unwrapped)
        }
    }

    var saveTargets by remember { mutableStateOf<List<SaveImageItem>?>(null) }
    var saveIndex by remember { mutableIntStateOf(0) }
    var savePress by remember { mutableStateOf<Offset?>(null) }
    val saveState = rememberImageSaveState()
    val imageSaver = remember {
        ImageSaver { items, index, precise ->
            saveTargets = items
            saveIndex = index
            savePress = precise
        }
    }
    val rootBackdrop = rememberLayerBackdrop()
    val liquidBackdrop = rememberKyantLayerBackdrop()
    val liquidGlass = App.settings.liquidGlass
    val blur = blurEffectsEnabled()
    val imageOrigins = remember { ImageOrigins() }
    CompositionLocalProvider(
        LocalLinkHandler provides linkHandler,
        LocalImageSaver provides imageSaver,
        LocalImageOrigins provides imageOrigins,
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0),
            popupHost = {
                CompositionLocalProvider(
                    LocalBackdrop provides if (blur) rootBackdrop else null,
                    LocalLiquidBackdrop provides if (liquidGlass) liquidBackdrop else null,
                ) {
                    MiuixPopupHost()
                }
            },
        ) {
            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    .semantics { testTagsAsResourceId = true }
            ) {
                val widthPx = constraints.maxWidth.toFloat()
                val windowWidth = maxWidth
                val screenCorner = rememberScreenCornerRadius()
                Box(
                    Modifier
                        .fillMaxSize()
                        .layerBackdropIf(blur, rootBackdrop)
                        .then(if (liquidGlass) Modifier.kyantLayerBackdrop(liquidBackdrop) else Modifier)
                ) {
                    val cornerShape = remember(screenCorner) { SquircleClipShape(screenCorner) }
                    val pageSurface = pageContainerColor()
                    Box(Modifier.fillMaxSize().background(pageSurface))
                    val paneEntry = nav.paneEntry
                    val listPaneWidth = windowWidth * (ListPaneWeight / (ListPaneWeight + DetailPaneWeight))
                    val detailPaneWidth = windowWidth - listPaneWidth
                    nav.stack.forEachIndexed { index, entry ->
                        key(entry.id) {
                            val inPane = paneEntry != null
                            val isPane = entry === paneEntry
                            val lastIndex = when {
                                !inPane -> nav.stack.lastIndex
                                isPane -> 1
                                else -> 0
                            }
                            Box(
                                Modifier
                                    .then(
                                        when {
                                            !inPane -> Modifier.fillMaxSize()
                                            index == 0 -> Modifier
                                                .align(Alignment.CenterStart)
                                                .width(listPaneWidth)
                                                .fillMaxHeight()
                                            else -> Modifier
                                                .align(Alignment.CenterEnd)
                                                .width(detailPaneWidth)
                                                .fillMaxHeight()
                                        }
                                    )
                                    .zIndex(if (index == nav.stack.lastIndex) 2f else 1f)
                            ) {
                                RouteLayer(
                                    entry = entry,
                                    index = if (inPane) (if (isPane) 1 else 0) else index,
                                    lastIndex = lastIndex,
                                    widthPx = widthPx,
                                    screenCorner = screenCorner,
                                    nav = nav,
                                )
                            }
                        }
                    }
                    // 图片退场幽灵：只绘制原图、无 pointerInput，不参与命中。
                    // 不用 GraphicsLayer 快照：快照层随查看器条目销毁而失效，真机画不出来。
                    // 几何复刻查看器原退场变换（MediaScreens openFrame）：起始帧是静止
                    // 画面矩形（Fit 留黑边），不是 Crop 铺满全屏——#478 先全屏再变小
                    // 就是起始帧对不齐。窗口整屏→缩略图插值并收进图片范围，图片按
                    // cover 缩放，圆角等比接入，落位与缩略图严格重合。
                    nav.exitGhost?.let { ghost ->
                        BoxWithConstraints(
                            Modifier
                                .fillMaxSize()
                                .zIndex(2.5f)
                                .drawBehind {
                                    val raw = ghost.progress.value
                                    val p = ((raw - ImageExitLandedProgress) /
                                        (1f - ImageExitLandedProgress)).coerceIn(0f, 1f)
                                    if (p > 0f) drawRect(Color.Black, alpha = p)
                                },
                        ) {
                            val ghostDensity = LocalDensity.current
                            val screenW = with(ghostDensity) { maxWidth.roundToPx() }.toFloat()
                            val screenH = with(ghostDensity) { maxHeight.roundToPx() }.toFloat()
                            // [winL, winT, winW, winH, imgL, imgT, imgW, imgH, radiusPx, alpha]
                            fun ghostFrame(raw: Float): FloatArray {
                                val p = ((raw - ImageExitLandedProgress) /
                                    (1f - ImageExitLandedProgress)).coerceIn(0f, 1f)
                                val shrink = 1f - p
                                fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
                                val rest = ghost.rest ?: Rect(0f, 0f, screenW, screenH)
                                val thumb = ghost.thumb
                                if (thumb == null) {
                                    val sc = 0.92f + 0.08f * p
                                    val imgW = rest.width * sc
                                    val imgH = rest.height * sc
                                    val imgL = rest.center.x - imgW / 2f
                                    val imgT = rest.center.y - imgH / 2f
                                    return floatArrayOf(imgL, imgT, imgW, imgH, imgL, imgT, imgW, imgH, 0f, p)
                                }
                                val cover = maxOf(thumb.width / rest.width, thumb.height / rest.height)
                                val curScale = lerp(1f, cover, shrink).coerceAtLeast(0.001f)
                                val imgW = rest.width * curScale
                                val imgH = rest.height * curScale
                                val destW = lerp(screenW, thumb.width, shrink)
                                val destH = lerp(screenH, thumb.height, shrink)
                                val winW = minOf(destW, imgW)
                                val winH = minOf(destH, imgH)
                                val imgL: Float
                                val imgT: Float
                                val winL: Float
                                val winT: Float
                                if (ghost.alignTop) {
                                    // 长图顶对齐裁切：图片顶与窗口顶全程贴合，落位露顶部。
                                    winL = lerp(rest.left, thumb.left, shrink)
                                    winT = lerp(0f, thumb.top, shrink)
                                    imgL = winL + (winW - imgW) / 2f
                                    imgT = winT
                                } else {
                                    val cx = lerp(rest.center.x, thumb.center.x, shrink)
                                    val cy = lerp(rest.center.y, thumb.center.y, shrink)
                                    imgL = cx - imgW / 2f
                                    imgT = cy - imgH / 2f
                                    winL = cx - winW / 2f
                                    winT = cy - winH / 2f
                                }
                                val widthRatio = if (thumb.width > 0f) destW / thumb.width else 1f
                                val blend = (shrink / 0.25f).coerceIn(0f, 1f)
                                val radiusPx = ghost.cornerRadius * widthRatio * blend
                                return floatArrayOf(
                                    winL, winT, winW, winH, imgL, imgT, imgW, imgH, radiusPx, 1f,
                                )
                            }
                            Box(
                                Modifier
                                    .layout { measurable, _ ->
                                        val f = ghostFrame(ghost.progress.value)
                                        val winW = f[2].toInt().coerceAtLeast(1)
                                        val winH = f[3].toInt().coerceAtLeast(1)
                                        val placeable = measurable.measure(
                                            Constraints.fixed(winW, winH),
                                        )
                                        layout(winW, winH) { placeable.place(0, 0) }
                                    }
                                    .graphicsLayer {
                                        val f = ghostFrame(ghost.progress.value)
                                        translationX = f[0]
                                        translationY = f[1]
                                        alpha = f[9]
                                        clip = f[8] > 0f
                                        shape = RoundedCornerShape((f[8] / density).dp)
                                    },
                            ) {
                                AsyncImage(
                                    model = ghost.imageUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    alignment = if (ghost.alignTop) {
                                        Alignment.TopCenter
                                    } else {
                                        Alignment.Center
                                    },
                                    modifier = Modifier.layout { measurable, _ ->
                                        val f = ghostFrame(ghost.progress.value)
                                        val imgW = f[6].toInt().coerceAtLeast(1)
                                        val imgH = f[7].toInt().coerceAtLeast(1)
                                        val placeable = measurable.measure(
                                            Constraints.fixed(imgW, imgH),
                                        )
                                        layout(
                                            f[2].toInt().coerceAtLeast(1),
                                            f[3].toInt().coerceAtLeast(1),
                                        ) {
                                            placeable.place(
                                                (f[4] - f[0]).toInt(),
                                                (f[5] - f[1]).toInt(),
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }
                    if (paneEntry != null) {
                        Box(
                            Modifier
                                .align(Alignment.CenterStart)
                                .offset(x = listPaneWidth)
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(MiuixTheme.colorScheme.dividerLine)
                                .zIndex(2.5f)
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .zIndex(3f)
                            .drawBehind {
                                if (nav.stack.all { it.progress.value >= 1f }) return@drawBehind
                                val cut = when (val outline = cornerShape.createOutline(size, layoutDirection, this)) {
                                    is Outline.Generic -> outline.path
                                    is Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
                                    else -> return@drawBehind
                                }
                                clipPath(cut, ClipOp.Difference) { drawRect(pageSurface) }
                            },
                    )
                }

                Box(Modifier.fillMaxSize().zIndex(10f)) { SaveHud(saveState) }

                Box(
                    Modifier
                        .fillMaxSize()
                        .zIndex(20f)
                ) {
                    CompositionLocalProvider(
                        LocalBackdrop provides if (blur) rootBackdrop else null,
                        LocalLiquidBackdrop provides if (liquidGlass) liquidBackdrop else null,
                    ) {
                        AppToastHost()
                        GlassMenuHost()
                        LikeConfirmHost()
                        FavConfirmHost()
                        RepostComposerHost()
                        CommentComposerHost()
                        EditStatusComposerHost()
                        SaveImagesMenu(
                            items = saveTargets,
                            index = saveIndex,
                            press = savePress,
                            onDismiss = { saveTargets = null },
                            state = saveState,
                        )
                    }
                }

                UpdatePrompt()
                CaptchaHost()
                VisitorMintHost()
            }
        }
    }
}

@Composable
private fun UpdatePrompt() {
    val info = App.pendingUpdate ?: return
    UpdateDialog(
        info = info,
        onDismiss = { App.dismissUpdate() },
    )
}

@Composable
fun MiboPredictiveBackHandler(nav: NavState) {
    val atMainRootOffHome = nav.stack.size == 1 &&
        nav.stack.lastOrNull()?.route is Route.Main && nav.mainTab != 0
    if (atMainRootOffHome) {
        BackHandler { nav.setTab(0) }
        return
    }
    val hasPage = nav.stack.size > 1
    if (nav.paneEntry != null) {
        BackHandler(enabled = hasPage) {
            if (nav.stack.lastOrNull()?.exiting != true) nav.pop()
        }
        return
    }
    if (!App.settings.predictiveBack) {
        BackHandler(enabled = hasPage) {
            if (nav.stack.lastOrNull()?.exiting != true) nav.pop()
        }
        return
    }
    val previewScope = rememberCoroutineScope()
    PredictiveBackHandler(enabled = hasPage) { events ->
        val entry = nav.stack.lastOrNull()
        if (entry == null || nav.stack.size <= 1) {
            events.collect { }
            return@PredictiveBackHandler
        }
        if (entry.exiting) {
            events.collect { }
            return@PredictiveBackHandler
        }

        if (entry.growsFromImage) {
            val token = ++entry.previewGeneration
            entry.previewReturnJob?.cancelAndJoin()
            entry.previewReturnJob = null
            entry.progress.stop()
            val startProgress = entry.progress.value
            entry.previewing = true
            try {
                events.collect { event ->
                    val shrunk = (startProgress * (1f - event.progress.coerceIn(0f, 1f) * 0.5f))
                        .coerceAtLeast(0.45f)
                    entry.progress.snapTo(shrunk)
                }
                if (entry.previewGeneration == token && !entry.exiting && nav.stack.lastOrNull() === entry) {
                    nav.pop()
                }
            } catch (cancelled: CancellationException) {
                if (entry.previewGeneration == token && !entry.exiting && nav.stack.lastOrNull() === entry) {
                    previewScope.restoreRoutePreview(entry, token, 0f)
                }
                throw cancelled
            }
            return@PredictiveBackHandler
        }

        var progressVelocity = 0f
        var lastProgress = 1f
        var moved = false
        val token = ++entry.previewGeneration
        entry.previewReturnJob?.cancelAndJoin()
        entry.previewReturnJob = null
        entry.progress.stop()
        entry.offset.stop()
        val startProgress = entry.progress.value
        lastProgress = startProgress
        var prevProgressValue = startProgress
        var prevProgressTime = -1L
        entry.previewing = true
        try {
            events.collect { event ->
                val value = startProgress * (1f - event.progress.coerceIn(0f, 1f))
                if (value < startProgress - 0.02f) moved = true
                lastProgress = value
                val eventTime = event.frameTimeMillis
                if (prevProgressTime >= 0L && eventTime - prevProgressTime in 1L..100L) {
                    val instant = (value - prevProgressValue) / (eventTime - prevProgressTime) * 1000f
                    progressVelocity = (0.6f * instant + 0.4f * progressVelocity).coerceIn(-10f, 10f)
                }
                prevProgressValue = value
                prevProgressTime = eventTime
                entry.progress.snapTo(value)
            }
            if (entry.previewGeneration == token && !entry.exiting && nav.stack.lastOrNull() === entry) {
                if (lastProgress <= 0.001f && moved) {
                    nav.completePredictivePop(entry)
                } else {
                    nav.pop(initialProgressVelocity = progressVelocity)
                }
            }
        } catch (cancelled: CancellationException) {
            if (entry.previewGeneration == token && !entry.exiting && nav.stack.lastOrNull() === entry) {
                if (lastProgress <= LandedProgress && moved) {
                    if (lastProgress <= 0.001f) {
                        nav.completePredictivePop(entry)
                    } else {
                        nav.pop(initialProgressVelocity = progressVelocity)
                    }
                    return@PredictiveBackHandler
                }
                previewScope.restoreRoutePreview(entry, token, progressVelocity)
            }
            throw cancelled
        }
    }
}

@Composable
private fun RouteLayer(
    entry: NavEntry,
    index: Int,
    lastIndex: Int,
    widthPx: Float,
    screenCorner: Dp,
    nav: NavState,
) {
    val progress: () -> Float = { entry.progress.value }
    val isTop = index == lastIndex
    val belowTop = index == lastIndex - 1
    val top = nav.stack.lastOrNull()
    val topProgress: () -> Float = { top?.progress?.value ?: 1f }
    val slide = top != null && !top.growsFromImage
    val density = LocalDensity.current
    val slidingEdgeShape = remember { RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp) }
    val slidingShadowPx = remember(density) { with(density) { 12.dp.toPx() } }

    val layer = Modifier
        .fillMaxSize()
        .zIndex(if (isTop) 2f else 1f)
        .then(
            // 全屏 tap 拦截只在顶层页驻留/入场时挂：它位于 graphicsLayer 之外，
            // 命中区不随页面位移，退场时若还挂着，页面明明已滑出、落位后起手
            // 的第一次滑动仍会被这一层整段绑定吞掉。退场即摘掉，命中按页面
            // 实际位置落到下层列表（落位线提前移除见 Nav.SlideExitLandedProgress）。
            if (isTop && !entry.exiting) {
                Modifier.pointerInput(Unit) { detectTapGestures { } }
            } else {
                Modifier
            }
        )
        .graphicsLayer {
            if (slide) {
                val p = progress().coerceIn(0f, 1f)
                val cover = topProgress().coerceIn(0f, 1f)
                val isMoving = p < 1f || cover < 1f

                compositingStrategy = if (isMoving) {
                    CompositingStrategy.Offscreen
                } else {
                    CompositingStrategy.Auto
                }

                translationX = when {
                    isTop -> (1f - p) * widthPx
                    belowTop -> -cover * widthPx / RouteParallaxDivisor
                    else -> 0f
                }

                if (isTop && p < 1f) {
                    shape = slidingEdgeShape
                    clip = true
                    shadowElevation = slidingShadowPx
                } else {
                    clip = false
                    shadowElevation = 0f
                }
            }
        }
        .then(
            if (belowTop && slide) {
                Modifier.drawWithContent {
                    drawContent()
                    val alpha = 0.1f * topProgress().coerceIn(0f, 1f)
                    if (alpha > 0.001f) {
                        drawRect(Color.Black, alpha = alpha)
                    }
                }
            } else {
                Modifier
            }
        )

    val transition = remember(entry, top, belowTop) {
        RouteTransition(
            progress = progress,
            exiting = { entry.exiting || entry.previewing },
            offset = { entry.offset.value },
            onHasReturnTarget = { entry.hasReturnTarget = it },
            onExitGhost = { url, thumb, rest, corner, alignTop ->
                entry.exitImageUrl = url
                entry.exitThumb = thumb
                entry.exitRest = rest
                entry.exitCornerRadius = corner
                entry.exitAlignTop = alignTop
            },
        )
    }

    CompositionLocalProvider(
        LocalRouteTransition provides transition,
        LocalCurrentNavEntry provides entry,
        LocalRouteSettled provides entry.hasSettled,
    ) {
        Box(layer) { RouteContent(entry.route, nav) }
    }
}

@Composable
private fun RouteContent(route: Route, nav: NavState) {
    when (route) {
        Route.Main -> MainShell(nav)
        is Route.Login -> LoginScreen(nav, route.addAccount, route.fresh, route.relogin)
        is Route.SmsLogin -> SmsLoginScreen(nav, route.addAccount, route.relogin)
        is Route.Detail -> DetailScreen(nav, route.id, route.mid, route.readOnly || App.repo.guest)
        is Route.EditHistory -> EditHistoryScreen(nav, route.mid)
        is Route.Profile -> ProfileScreen(nav, route.uid)
        is Route.ProfileSearch -> ProfileSearchScreen(nav, route.uid)
        is Route.Relations -> RelationsScreen(nav, route.uid, route.kind)
        is Route.Publish -> if (PeacePolicy.isWritable()) PublishScreen(nav, route.draft) else androidx.compose.runtime.LaunchedEffect(Unit) { PeacePolicy.recordBlocked("访问发布页"); nav.pop() }
        is Route.Chat -> ChatScreen(nav, route.uid, route.name, route.gid)
        is Route.Notifications -> NotificationsScreen(nav, route.initialTab)
        is Route.Web -> if (PeaceNetworkInterceptor.isBlockedWebUrl(route.url)) {
            androidx.compose.runtime.LaunchedEffect(route.url) {
                PeacePolicy.recordBlocked("网页举报/输出页 [${route.url}]")
                App.toast("微博Peace 只读模式已拦截举报页")
                nav.pop()
            }
        } else {
            WebScreen(nav, route.url, route.title)
        }
        is Route.Container -> if (route.cid == "230267") {
            FavoritesScreen(nav)
        } else {
            ContainerScreen(nav, route.cid, route.title)
        }
        is Route.SuperTopic -> SuperTopicScreen(nav, route.containerId, route.fallbackUrl)
        Route.Drafts -> if (PeacePolicy.isWritable()) DraftsScreen(nav) else androidx.compose.runtime.LaunchedEffect(Unit) { PeacePolicy.recordBlocked("访问草稿箱"); nav.pop() }
        Route.History -> HistoryScreen(nav)
        Route.Accounts -> AccountsScreen(nav)
        Route.Favorites -> FavoritesScreen(nav)
        Route.MyLikes -> MyLikesScreen(nav)
        Route.Settings -> SettingsScreen(nav)
        is Route.SettingsDetail -> SettingsGroupScreen(nav, route.group)
        Route.BarPosition -> BarPositionScreen(nav)
        Route.AccountRelated -> AccountRelatedScreen(nav)
        Route.NotifySettings -> NotifySettingsScreen(nav)
        Route.BlockedAuthors -> BlockedAuthorsScreen(nav)
        Route.KeywordBlock -> KeywordBlockScreen(nav)
        Route.About -> AboutScreen(nav)
        Route.Nearby -> NearbyScreen(nav)
        is Route.Topic -> TopicScreen(nav, route.name)
        is Route.TopicFeed -> TopicFeedScreen(nav, route.topic)
        is Route.Images -> ImageViewerScreen(nav, route.pics, route.index, route.editableAvatar)
        is Route.Video -> VideoScreen(nav, route.url, route.title, route.isLive, route.altUrl, route.oid)
        is Route.Vote -> VoteScreen(nav, route.voteId)
    }
}

private class SquircleClipShape(
    private val radius: Dp,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val path = Path()
        path.addSquircleRect(
            width = size.width,
            height = size.height,
            cornerRadius = with(density) { radius.toPx() },
        )
        return Outline.Generic(path)
    }
}

@Composable
private fun rememberScreenCornerRadius(): Dp {
    val context = LocalContext.current
    val density = LocalDensity.current
    return remember(context, density) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val radius = context.display
                    ?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)
                    ?.radius ?: 0
                with(density) { radius.toDp() }
            }.getOrDefault(0.dp)
        } else {
            0.dp
        }
    }
}

@Composable
private fun AppToastHost() {
    val event = App.toastEvent ?: return
    var show by remember(event.id) { mutableStateOf(true) }
    LaunchedEffect(event.id) {
        delay(1900)
        show = false
    }
    if (!show) return
    Box(
        Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(bottom = 96.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        GlassToastPill(event.message)
    }
}
