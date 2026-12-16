package com.mibo.app.screen

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.kyant.backdrop.backdrops.layerBackdrop as kyantLayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop as rememberKyantLayerBackdrop
import com.mibo.app.App
import com.mibo.app.peace.PeacePolicy
import com.mibo.app.data.Comment
import com.mibo.app.data.CommentBadge
import com.mibo.app.data.CommentSort
import com.mibo.app.data.HistoryItem
import com.mibo.app.data.Membership
import com.mibo.app.data.Pic
import com.mibo.app.data.Status
import com.mibo.app.data.StatusMemory
import com.mibo.app.data.User
import com.mibo.app.data.VerifiedKind
import com.mibo.app.data.buildRepostInitialText
import com.mibo.app.data.formatWeiboTime
import com.mibo.app.data.stripHtml
import com.mibo.app.ui.AppBarSurface
import com.mibo.app.ui.LocalBackdrop
import com.mibo.app.ui.LocalImageOrigins
import com.mibo.app.ui.LocalLiquidBackdrop
import com.mibo.app.ui.LocalRouteSettled
import com.mibo.app.ui.MiboIcons
import com.mibo.app.ui.NavState
import com.mibo.app.ui.PinnedBarDensity
import com.mibo.app.ui.Route
import com.mibo.app.ui.SystemGlassBackground
import com.mibo.app.ui.TopBarBounds
import com.mibo.app.ui.blurEffectsEnabled
import com.mibo.app.ui.components.Avatar
import com.mibo.app.ui.components.BackIconButton
import com.mibo.app.ui.components.ComposerBottomSheet
import com.mibo.app.ui.components.ConfirmDialog
import com.mibo.app.ui.components.ErrorState
import com.mibo.app.ui.components.GlassCircleIconButton
import com.mibo.app.ui.components.LoadingState
import com.mibo.app.ui.components.LongImageBadge
import com.mibo.app.ui.components.MemberBadge
import com.mibo.app.ui.components.StatusCard
import com.mibo.app.ui.components.WeiboText
import com.mibo.app.ui.components.fmtCount
import com.mibo.app.ui.components.navBottomPadding
import com.mibo.app.ui.coolBarGlassPanel
import com.mibo.app.ui.extractResolvablePhotoLinksFromHtml
import com.mibo.app.ui.imageOrigin
import com.mibo.app.ui.isLongImageAspect
import com.mibo.app.ui.layerBackdropIf
import com.mibo.app.ui.listScrollAlpha
import com.mibo.app.ui.observePress
import com.mibo.app.ui.pageContainerColor
import com.mibo.app.ui.pinnedHeight
import com.mibo.app.ui.reportTopBarBottom
import java.net.URLEncoder
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.FloatingToolbar
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.ListPopupDefaults
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBarDefaults
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Copy
import top.yukonga.miuix.kmp.icon.extended.Delete
import top.yukonga.miuix.kmp.icon.extended.Edit
import top.yukonga.miuix.kmp.icon.extended.Forward
import top.yukonga.miuix.kmp.icon.extended.More
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.icon.extended.Reply
import top.yukonga.miuix.kmp.icon.extended.Report
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.LocalDismissState
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun DetailScreen(nav: NavState, id: String, mid: String, readOnly: Boolean = false) {
    val scope = rememberCoroutineScope()
    val routeSettled = LocalRouteSettled.current
    // 列表里点进来的那条先顶上：正文、图片、互动数都已经有了，先画出来，接口回来再换。
    var status by remember(id) { mutableStateOf(StatusMemory.find(id)) }
    var detailError by remember(id) { mutableStateOf<String?>(null) }
    val comments = remember(id) { mutableStateListOf<Comment>() }
    var maxId by remember(id) { mutableStateOf<String?>(null) }
    var maxIdType by remember(id) { mutableStateOf(0) }
    var sort by remember(id) { mutableStateOf(CommentSort.Hot) }
    var nextCommentPage by remember(id) { mutableStateOf(1) }
    var loadingComments by remember(id) { mutableStateOf(false) }
    var commentsEnd by remember(id) { mutableStateOf(false) }
    var commentError by remember(id) { mutableStateOf<String?>(null) }
    var switchingSort by remember(id) { mutableStateOf(false) }
    var showSwitchProgress by remember(id) { mutableStateOf(false) }
    var repostDialog by remember { mutableStateOf(false) }
    // 从评论菜单进来的转发：带上这条评论，composer 预填成引用它。
    var repostComment by remember { mutableStateOf<Comment?>(null) }
    var commentDialog by remember { mutableStateOf(false) }
    var activeCommentDetail by remember(id) { mutableStateOf<Comment?>(null) }
    // 互动区 tab：转发 / 评论，默认评论（不改现有习惯），赞只展示计数（无赞列表接口）。
    var sectionTab by remember(id) { mutableStateOf(DetailSectionTab.Comments) }
    val reposts = remember(id) { mutableStateListOf<Status>() }
    var nextRepostPage by remember(id) { mutableStateOf(1) }
    var loadingReposts by remember(id) { mutableStateOf(false) }
    var repostsEnd by remember(id) { mutableStateOf(false) }
    var repostError by remember(id) { mutableStateOf<String?>(null) }
    var repostsLoaded by remember(id) { mutableStateOf(false) }
    var initialCommentsTriggered by remember(id) { mutableStateOf(false) }
    // 评论首屏预取：进详情立刻与正文并行发请求（不等滑入动画落定），结果先攥在
    // Deferred 里，落定后 loadComments 直接 await 套用——网络耗时与进场动画重叠，
    // 列表插入仍在落定后，不与弹簧抢主线程。
    var prefetchedComments by remember(id) {
        mutableStateOf<Deferred<Result<com.mibo.app.data.CommentPage>>?>(null)
    }
    val listState = rememberLazyListState()
    // The bar floats over this list too, so the quoted post inside the card below has to be able to
    // read where the bar ends when a page returns into it.
    val topBarBounds = remember { TopBarBounds() }
    val backdrop = rememberLayerBackdrop()
    val liquidBackdrop = rememberKyantLayerBackdrop()
    val liquidGlass = App.settings.liquidGlass

    // A link may carry a Base62 mblogid or numeric id; once loaded, prefer the canonical numeric id and mid.
    fun effectiveId(): String = status?.id?.takeIf { it.isNotBlank() } ?: id
    fun effectiveMid(): String = status?.mid?.takeIf { it.isNotBlank() } ?: mid

    /** 顶层评论删除成功后的本地收尾：从评论列表摘除，微博评论数同步减一。 */
    fun removeTopComment(deleted: Comment) {
        val at = comments.indexOfFirst { it.id == deleted.id }
        if (at < 0) return
        comments.removeAt(at)
        status?.let { s -> status = s.copy(comments = (s.comments - 1).coerceAtLeast(0)) }
    }

    suspend fun loadComments(reset: Boolean, force: Boolean = false) {
        if (loadingComments) return
        if (!reset && switchingSort) return
        loadingComments = true
        commentError = null
        val requestedSort = sort
        try {
            // 首屏优先吃进场时并行预取的结果（仅热门首屏、非强制刷新）；预取失败
            // 不吞错，直接抛给下面的统一错误态，与现拉一致。
            val prefetched = if (reset && !force && requestedSort == CommentSort.Hot) {
                prefetchedComments.also { prefetchedComments = null }
            } else {
                null
            }
            val page = if (prefetched != null) {
                prefetched.await().getOrThrow()
            } else {
                App.repo.comments(
                    id = effectiveId(),
                    mid = effectiveMid(),
                    sort = requestedSort,
                    maxId = if (reset) null else maxId,
                    maxIdType = if (reset) 0 else maxIdType,
                    page = if (reset) 1 else nextCommentPage,
                    force = force,
                )
            }
            // Another order took over while this page was on the wire; its rows are not ours.
            if (sort != requestedSort) return
            if (reset) comments.clear()
            val known = comments.mapTo(HashSet()) { it.id }
            page.items.forEach { if (known.add(it.id)) comments.add(it) }
            maxId = page.maxId
            maxIdType = page.maxIdType
            nextCommentPage = page.nextPage
            if (page.items.isEmpty() ||
                (sort == CommentSort.Time && page.nextPage == 0)
            ) {
                commentsEnd = true
            }
        } catch (t: Throwable) {
            commentError = t.message ?: "评论加载失败"
        } finally {
            loadingComments = false
        }
    }

    suspend fun loadReposts(reset: Boolean) {
        if (loadingReposts) return
        loadingReposts = true
        repostError = null
        try {
            val page = App.repo.reposts(
                id = effectiveId(),
                mid = effectiveMid(),
                page = if (reset) 1 else nextRepostPage,
            )
            if (reset) reposts.clear()
            val known = reposts.mapTo(HashSet()) { it.id }
            page.items.forEach { if (known.add(it.id)) reposts.add(it) }
            nextRepostPage = page.nextPage
            repostsEnd = page.nextPage == 0
            repostsLoaded = true
        } catch (t: Throwable) {
            repostError = t.message ?: "转发加载失败"
        } finally {
            loadingReposts = false
        }
    }

    fun switchSort(next: CommentSort) {
        if (sort == next) return
        // 排序已变，进场预取的热门首屏作废，免得之后被误吃。
        prefetchedComments?.cancel()
        prefetchedComments = null
        val previous = sort
        val previousMaxId = maxId
        val previousMaxIdType = maxIdType
        val previousPage = nextCommentPage
        val previousEnd = commentsEnd
        sort = next
        switchingSort = true
        maxId = null
        maxIdType = 0
        nextCommentPage = 1
        commentsEnd = false
        commentError = null
        scope.launch {
            while (loadingComments) delay(30)
            try {
                loadComments(true, force = true)
            } finally {
                switchingSort = false
            }
            val failure = commentError
            if (failure != null && sort == next) {
                sort = previous
                maxId = previousMaxId
                maxIdType = previousMaxIdType
                nextCommentPage = previousPage
                commentsEnd = previousEnd
                commentError = null
                App.toast(failure)
            }
        }
    }

    LaunchedEffect(switchingSort) {
        if (!switchingSort) {
            showSwitchProgress = false
        } else {
            delay(180)
            showSwitchProgress = true
        }
    }

    LaunchedEffect(id) {
        detailError = null
        val seeded = status
        // 评论首屏与正文并行预取：种子在手（列表点入）或 id 本身是数字 id 时
        // 目标 id 已确定，不必等正文接口回来、更不必等滑入落定才发请求。
        // Base62 短链无种子时 id 还不是规范数字 id，保持旧路（正文回来再拉）。
        if (prefetchedComments == null && (seeded != null || id.all { it.isDigit() })) {
            val targetId = seeded?.id?.takeIf { it.isNotBlank() } ?: id
            val targetMid = seeded?.mid?.takeIf { it.isNotBlank() } ?: mid
            prefetchedComments = scope.async {
                try {
                    Result.success(
                        App.repo.comments(
                            id = targetId,
                            mid = targetMid,
                            sort = CommentSort.Hot,
                            maxId = null,
                            maxIdType = 0,
                            page = 1,
                            force = false,
                        )
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Result.failure(t)
                }
            }
        }
        try {
            status = App.repo.detail(id, force = false)
        } catch (t: Throwable) {
            detailError = t.message ?: "正文加载失败"
        }
        status?.let { s ->
            App.store.addHistory(
                HistoryItem(
                    s.id,
                    s.mid,
                    s.plainText.take(120),
                    s.user?.name.orEmpty(),
                    System.currentTimeMillis(),
                    s.textHtml.take(1000),
                )
            )
        }
        // 若动画已落定且此前没种子数据，等正文拿完后补拉评论。
        if (seeded == null && routeSettled && !initialCommentsTriggered) {
            initialCommentsTriggered = true
            loadComments(true, force = false)
        }
    }

    // 等页面滑入动画落定后再拉取评论，避免网络返回/列表插入与进场弹簧抢占主线程。
    LaunchedEffect(id, routeSettled) {
        if (!routeSettled || initialCommentsTriggered) return@LaunchedEffect
        val hasId = status != null || id.isNotBlank()
        if (!hasId) return@LaunchedEffect
        initialCommentsTriggered = true
        loadComments(true, force = false)
    }

    LaunchedEffect(id, mid) {
        App.detailRefreshEvents.collect { targetId ->
            if (targetId == id || (mid.isNotBlank() && targetId == mid)) {
                runCatching { App.repo.detail(id, force = true) }.getOrNull()?.let { status = it }
            }
        }
    }

    val likeVersion = App.repo.likeVersion
    LaunchedEffect(id, likeVersion) {
        val current = status ?: return@LaunchedEffect
        val event = App.repo.statusLikeEvents[current.id] ?: return@LaunchedEffect
        if (current.liked != event.liked || current.attitudes != event.attitudes) {
            status = current.copy(liked = event.liked, attitudes = event.attitudes)
        }
    }

    LaunchedEffect(listState, comments.size, routeSettled) {
        if (!routeSettled) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { last ->
                // 提前约 6 条触发下一页（列表头有正文/tab 两项，size+2 约等于
                // 末条已可见才拉，必然等一轮网络）；短列表不提前到首屏就连环拉。
                val triggerAt = minOf(comments.size + 2, maxOf(comments.size - 4, 8))
                if (!switchingSort && last >= triggerAt &&
                    comments.isNotEmpty() && !commentsEnd
                ) {
                    loadComments(false, force = false)
                }
            }
    }

    LaunchedEffect(listState, reposts.size, sectionTab, routeSettled) {
        if (!routeSettled) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { last ->
                val triggerAt = minOf(reposts.size + 2, maxOf(reposts.size - 4, 8))
                if (sectionTab == DetailSectionTab.Reposts &&
                    last >= triggerAt && reposts.isNotEmpty() && !repostsEnd
                ) {
                    loadReposts(false)
                }
            }
    }

    val scheme = MiuixTheme.colorScheme
    val topBarHeight = pinnedHeight(TopAppBarDefaults.SmallTopAppBarCenterHeight)
    val bottomBarHeight = pinnedHeight(DetailToolbarHeight) + navBottomPadding() + 8.dp
    val commentsAlpha by animateFloatAsState(
        targetValue = if (showSwitchProgress) 0.62f else 1f,
        animationSpec = tween(durationMillis = 160),
        label = "commentsAlpha",
    )

    Box(Modifier.fillMaxSize().background(pageContainerColor())) {
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdropIf(blurEffectsEnabled(), backdrop)
                .then(if (liquidGlass) Modifier.kyantLayerBackdrop(liquidBackdrop) else Modifier)
                .background(pageContainerColor())
        ) {
            CompositionLocalProvider(LocalBackdrop provides if (blurEffectsEnabled()) backdrop else null) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().scrollEndHaptic(),
                    contentPadding = PaddingValues(
                        start = 0.dp,
                        top = topBarHeight + 8.dp,
                        end = 0.dp,
                        bottom = bottomBarHeight + 16.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    when {
                        status != null -> item(key = "status") {
                            StatusCard(
                                status = status!!,
                                onOpen = {},
                                onDeleted = { nav.pop() },
                                onUser = { nav.push(Route.Profile(it.id)) },
                                onImage = { pics, i -> nav.push(Route.Images(pics, i)) },
                                onVideo = { nav.push(Route.Video(it.url, it.title, it.isLive, it.altUrl, it.oid)) },
                                onLike = { anchor ->
                                    val s = status ?: return@StatusCard
                                    scope.launch {
                                        App.toggleStatusLike(s, anchor)?.let { status = it }
                                    }
                                },
                                showActions = false,
                                actionsEnabled = !readOnly,
                                onOpenQuoted = { quoted ->
                                    nav.push(Route.Detail(quoted.id, quoted.mid, readOnly))
                                },
                                foldLongText = false,
                            )
                        }

                        detailError != null -> item {
                            ErrorState(detailError!!) {
                                scope.launch {
                                    detailError = null
                                    status = runCatching { App.repo.detail(id, force = true) }.getOrNull()
                                }
                            }
                        }

                        else -> item { LoadingState() }
                    }

                    // 转场滑入期间先只渲染正文头部，等动画落定后再挂载编辑记录、Tab 与评论流，
                    // 避免首帧同时测量大量评论卡片与排序胶囊导致滑入“顿一下”。
                    if (routeSettled) {
                        if ((status?.editCount ?: 0) > 0) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("detail_edit_history")
                                        .clickable { nav.push(Route.EditHistory(effectiveMid())) }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        MiuixIcons.Edit,
                                        null,
                                        Modifier.size(16.dp),
                                        tint = scheme.primary,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "已编辑 ${status!!.editCount} 次",
                                        fontSize = 13.sp,
                                        color = scheme.onSurface,
                                    )
                                    Text(
                                        " · 查看编辑记录",
                                        fontSize = 13.sp,
                                        color = scheme.primary,
                                    )
                                }
                            }
                        }

                        item {
                            Box(Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            start = 16.dp,
                                            end = 16.dp,
                                            top = 6.dp,
                                            bottom = 2.dp,
                                        ),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    DetailSectionTabLabel(
                                        text = "转发 ${fmtCount(status?.reposts ?: 0)}",
                                        selected = sectionTab == DetailSectionTab.Reposts,
                                        onClick = {
                                            sectionTab = DetailSectionTab.Reposts
                                            if (!repostsLoaded && !loadingReposts) {
                                                scope.launch { loadReposts(true) }
                                            }
                                        },
                                    )
                                    Spacer(Modifier.width(18.dp))
                                    DetailSectionTabLabel(
                                        text = "评论 ${fmtCount(status?.comments ?: 0)}",
                                        selected = sectionTab == DetailSectionTab.Comments,
                                        onClick = { sectionTab = DetailSectionTab.Comments },
                                    )
                                    Spacer(Modifier.weight(1f))
                                    if (sectionTab == DetailSectionTab.Comments) {
                                        SortSwitch(
                                            selected = sort,
                                            onSelect = ::switchSort,
                                        )
                                        Spacer(Modifier.width(12.dp))
                                    }
                                    Text(
                                        text = "赞 ${fmtCount(status?.attitudes ?: 0)}",
                                        fontSize = 13.sp,
                                        color = scheme.onSurfaceSecondary,
                                    )
                                }
                                SortProgressLine(
                                    visible = showSwitchProgress,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .offset(y = 2.dp)
                                        .padding(horizontal = 16.dp)
                                        .fillMaxWidth()
                                        .height(2.dp),
                                )
                            }
                        }

                        if (sectionTab == DetailSectionTab.Comments) {
                            itemsIndexed(comments, key = { index, comment -> "${comment.id}#$index" }) { index, comment ->
                                Column {
                                    CommentCard(
                                        comment = comment,
                                        statusId = id,
                                        mid = effectiveMid(),
                                        modifier = Modifier.graphicsLayer { alpha = commentsAlpha },
                                        likeTag = Modifier.testTag("comment_like_$index"),
                                        replyTag = Modifier.testTag("comment_reply_$index"),
                                        readOnly = readOnly,
                                        onOpenDetail = { activeCommentDetail = comment },
                                        onImage = { pics, idx -> nav.push(Route.Images(pics, idx)) },
                                        onRepost = { repostComment = it },
                                        onReport = { nav.push(Route.Web(commentReportUrl(effectiveMid(), it.id), "投诉")) },
                                        onUser = { nav.push(Route.Profile(it.id)) },
                                        onLike = {
                                            val at = comments.indexOfFirst { it.id == comment.id }
                                            if (at < 0) return@CommentCard
                                            val current = comments[at]
                                            if (App.repo.isCommentLikeInFlight(current.id)) return@CommentCard
                                            scope.launch {
                                                if (App.repo.isCommentLikeInFlight(current.id)) return@launch
                                                val now = comments.indexOfFirst { it.id == current.id }
                                                if (now < 0) return@launch
                                                comments[now] = current.copy(
                                                    liked = !current.liked,
                                                    likes = (current.likes + if (current.liked) -1 else 1).coerceAtLeast(0),
                                                )
                                                runCatching { App.repo.likeComment(current.id, current.liked) }
                                                    .onFailure {
                                                        val back = comments.indexOfFirst { it.id == current.id }
                                                        if (back >= 0) comments[back] = current
                                                        App.toast(it.message ?: "操作失败")
                                                    }
                                            }
                                        },
                                        onDeleted = { removeTopComment(it) },
                                    )
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        color = scheme.dividerLine.copy(alpha = 0.6f),
                                        thickness = 0.6.dp,
                                    )
                                }
                            }

                            item {
                                when {
                                    switchingSort -> Unit
                                    loadingComments -> LoadingState()
                                    commentError != null -> ErrorState(commentError!!) {
                                        scope.launch { loadComments(true, force = true) }
                                    }
                                    commentsEnd -> Text(
                                        "没有更多评论",
                                        fontSize = 12.sp,
                                        color = scheme.onSurfaceSecondary,
                                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    )
                                }
                            }
                        } else {
                            itemsIndexed(reposts, key = { index, repost -> "repost:${repost.id}#$index" }) { index, repost ->
                                Column {
                                    StatusCard(
                                        status = repost,
                                        onOpen = { nav.push(Route.Detail(repost.id, repost.mid, readOnly)) },
                                        onUser = { nav.push(Route.Profile(it.id)) },
                                        onImage = { pics, i -> nav.push(Route.Images(pics, i)) },
                                        onVideo = { nav.push(Route.Video(it.url, it.title, it.isLive, it.altUrl, it.oid)) },
                                        onLike = { anchor ->
                                            scope.launch {
                                                App.toggleStatusLike(repost, anchor)?.let { updated ->
                                                    val at = reposts.indexOfFirst { it.id == updated.id }
                                                    if (at >= 0) reposts[at] = updated
                                                }
                                            }
                                        },
                                        compact = true,
                                        actionsEnabled = !readOnly,
                                        onRepost = { nav.push(Route.Detail(repost.id, repost.mid, readOnly)) },
                                        onComment = { nav.push(Route.Detail(repost.id, repost.mid, readOnly)) },
                                        onOpenQuoted = { quoted ->
                                            nav.push(Route.Detail(quoted.id, quoted.mid, readOnly))
                                        },
                                    )
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        color = scheme.dividerLine.copy(alpha = 0.6f),
                                        thickness = 0.6.dp,
                                    )
                                }
                            }
                            item {
                                when {
                                    loadingReposts -> LoadingState()
                                    repostError != null -> ErrorState(repostError!!) {
                                        scope.launch { loadReposts(true) }
                                    }
                                    repostsLoaded && reposts.isEmpty() -> Text(
                                        "还没有转发",
                                        fontSize = 12.sp,
                                        color = scheme.onSurfaceSecondary,
                                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    )
                                    repostsEnd && reposts.isNotEmpty() -> Text(
                                        "没有更多转发",
                                        fontSize = 12.sp,
                                        color = scheme.onSurfaceSecondary,
                                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        CompositionLocalProvider(
            LocalBackdrop provides if (blurEffectsEnabled()) backdrop else null,
            LocalLiquidBackdrop provides if (liquidGlass) liquidBackdrop else null,
        ) {
            PinnedBarDensity {
                val density = LocalDensity.current
                AppBarSurface(
                    modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                    containerColor = pageContainerColor(),
                    scrollFraction = { listScrollAlpha(listState, density) },
                    systemGlassLabel = "detail_top_bar",
                    materialStatusBarOnly = true,
                    liquidFullBar = true,
                    statusBarScrim = true,
                ) {
                    SmallTopAppBar(
                        title = "微博正文",
                        modifier = Modifier.reportTopBarBottom(topBarBounds),
                        color = Color.Transparent,
                        navigationIcon = { BackIconButton(onClick = { nav.pop() }, glassLabel = "detail_back_circle") },
                        actions = {
                            GlassCircleIconButton(
                                icon = MiuixIcons.Refresh,
                                contentDescription = "刷新",
                                glassLabel = "detail_refresh_circle",
                                onClick = {
                                    scope.launch {
                                        status = runCatching { App.repo.detail(id, force = true) }.getOrNull()
                                        loadComments(true, force = true)
                                    }
                                },
                            )
                        },
                    )
                }
            }
            PinnedBarDensity {
                val current = status
                val currentFavorited = current?.let { App.repo.isFavorited(it) } == true
                DetailFloatingToolbar(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = navBottomPadding() + 8.dp),
                ) {
                    if (PeacePolicy.isWritable()) {
                        DetailFloatingToolbarItem(
                            icon = MiboIcons.Repost,
                            count = fmtCount(current?.reposts ?: 0),
                            contentDescription = "转发",
                            onClick = { repostDialog = true },
                            modifier = Modifier.testTag("detail_repost"),
                            enabled = !readOnly,
                        )
                        DetailFloatingToolbarItem(
                            icon = MiboIcons.Comment,
                            count = fmtCount(current?.comments ?: 0),
                            contentDescription = "评论",
                            onClick = { commentDialog = true },
                            modifier = Modifier.testTag("detail_comment"),
                            enabled = !readOnly,
                        )
                    }
                    DetailFloatingToolbarItem(
                        icon = if (currentFavorited) MiboIcons.StarFill else MiboIcons.Star,
                        count = "",
                        contentDescription = if (currentFavorited) "已收藏" else "收藏",
                        onClick = {
                            val s = status ?: return@DetailFloatingToolbarItem
                            val next = App.repo.toggleLocalFavorite(s)
                            status = s
                            App.toast(if (next) "已收藏" else "已取消收藏")
                        },
                        modifier = Modifier.testTag("detail_favorite"),
                        active = currentFavorited,
                        enabled = current != null,
                    )
                    var detailLikeAnchor by remember { mutableStateOf(Rect.Zero) }
                    DetailFloatingToolbarItem(
                        icon = if (current?.liked == true) MiboIcons.HeartFill else MiboIcons.Heart,
                        count = fmtCount(current?.attitudes ?: 0),
                        contentDescription = if (current?.liked == true) "已赞" else "赞",
                        onClick = {
                            val s = status ?: return@DetailFloatingToolbarItem
                            scope.launch {
                                App.toggleStatusLike(s, detailLikeAnchor)?.let { status = it }
                            }
                        },
                        modifier = Modifier.testTag("detail_like")
                            .onGloballyPositioned { coordinates ->
                                val pos = coordinates.positionInWindow()
                                detailLikeAnchor = Rect(pos.x, pos.y, pos.x + coordinates.size.width.toFloat(), pos.y + coordinates.size.height.toFloat())
                            },
                        active = current?.liked == true,
                        enabled = !readOnly,
                    )
                }
            }
        }

        CommentDetailOverlay(
            root = activeCommentDetail,
            statusId = effectiveId(),
            mid = effectiveMid(),
            readOnly = readOnly,
            onImage = { pics, idx -> nav.push(Route.Images(pics, idx)) },
            onRepost = { repostComment = it },
            onReport = { nav.push(Route.Web(commentReportUrl(effectiveMid(), it.id), "投诉")) },
            onUser = { nav.push(Route.Profile(it.id)) },
            onSyncComment = { updated ->
                val idx = comments.indexOfFirst { it.id == updated.id }
                if (idx >= 0) comments[idx] = updated
                if (activeCommentDetail?.id == updated.id) activeCommentDetail = updated
            },
            onDeleteComment = { removeTopComment(it) },
            onClose = { activeCommentDetail = null },
        )
    }

    if (repostDialog || repostComment != null || commentDialog) {
        CompositionLocalProvider(LocalBackdrop provides if (blurEffectsEnabled()) backdrop else null) {
            if (repostDialog || repostComment != null) {
                val quoting = repostComment
                val initialRepostText = buildRepostInitialText(status, quoting)
                ComposerBottomSheet(
                    title = "转发",
                    hint = "说点什么",
                    submitText = "转发",
                    allowEmpty = true,
                    draftKey = if (quoting != null) "repost:$id:${quoting.id}" else "repost:$id",
                    initialText = initialRepostText,
                    initialCursor = if (initialRepostText.isNotEmpty()) 0 else null,
                    maxLength = maxOf(500, initialRepostText.length + 200),
                    showVisibility = true,
                    maxImages = 1,
                    onDismiss = {
                        repostDialog = false
                        repostComment = null
                    },
                    onSubmit = { text, images, visibility ->
                        try {
                            val picIds = images.map { App.repo.uploadImage(it) }
                            App.repo.repost(
                                id = id,
                                mid = effectiveMid(),
                                text = text,
                                visible = visibility.code,
                                picIds = picIds,
                                listId = visibility.listId,
                            )
                            App.toast("已转发")
                            true
                        } catch (e: CancellationException) {
                            throw e
                        } catch (t: Throwable) {
                            App.toast(t.message ?: "转发失败")
                            false
                        }
                    },
                )
            }
            if (commentDialog) {
                ComposerBottomSheet(
                    title = "评论",
                    hint = "写评论",
                    submitText = "发布",
                    draftKey = "comment:$id",
                    maxImages = 1,
                    onDismiss = { commentDialog = false },
                    onSubmit = { text, images, _ ->
                        try {
                            val picIds = images.map { App.repo.uploadImage(it) }
                            App.repo.comment(id, effectiveMid(), text, picIds)
                            App.toast("评论成功")
                            loadComments(true, force = true)
                            true
                        } catch (e: CancellationException) {
                            throw e
                        } catch (t: Throwable) {
                            App.toast(t.message ?: "评论失败")
                            false
                        }
                    },
                )
            }
        }
    }
}

internal val FlatCommentInset = 4.dp

private fun commentReportUrl(mid: String, cid: String): String {
    val target = URLEncoder.encode("/detail/$mid", "UTF-8")
    return "https://service.account.weibo.com/reportspam" +
        "?rid=$cid&from=10106&type=2&url=$target&bottomnav=1&wvr=5"
}

private const val PreviewReplies = 1

@Composable
internal fun CommentInlinePics(
    comment: Comment,
    height: Dp,
    onImage: (List<Pic>, Int) -> Unit,
    topGap: Dp = 6.dp,
) {
    val resolvableLinks = remember(comment.id, comment.textHtml, comment.pics) {
        if (comment.pics.isEmpty()) extractResolvablePhotoLinksFromHtml(comment.textHtml) else emptyList()
    }
    var resolvedPics by remember(comment.id, resolvableLinks) {
        mutableStateOf(
            if (resolvableLinks.isEmpty()) emptyList()
            else App.repo.cachedInlineImageLinks(resolvableLinks).orEmpty(),
        )
    }
    LaunchedEffect(comment.id, resolvableLinks) {
        if (resolvableLinks.isNotEmpty() && resolvedPics.isEmpty()) {
            resolvedPics = App.repo.resolveInlineImageLinks(resolvableLinks)
        }
    }
    val effectivePics = if (comment.pics.isNotEmpty()) comment.pics else resolvedPics
    if (effectivePics.isNotEmpty()) {
        Spacer(Modifier.height(topGap))
        CommentThumbnails(effectivePics, height, onImage)
    }
}

@Composable
internal fun CommentThumbnails(
    pics: List<Pic>,
    height: Dp,
    onImage: (List<Pic>, Int) -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    val origins = LocalImageOrigins.current
    val single = pics.size == 1
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        pics.take(4).forEachIndexed { index, pic ->
            val declaredAspect = if (pic.width > 0 && pic.height > 0) {
                pic.width.toFloat() / pic.height
            } else {
                null
            }
            var measuredAspect by remember(pic.large) { mutableStateOf<Float?>(null) }
            val aspect = declaredAspect ?: measuredAspect
            val isLong = !pic.isVideo && isLongImageAspect(aspect)
            val width = if (single) {
                (height * (aspect ?: 1.4f)).coerceIn(72.dp, 200.dp)
            } else {
                height
            }
            val shown = pic.thumb.ifBlank { pic.large }
            Box(
                modifier = Modifier
                    .size(width, height)
                    .imageOrigin(pic.large, 8.dp, aspect = aspect, model = shown)
                    .clip(RoundedCornerShape(8.dp))
                    .background(scheme.surfaceContainerHigh)
                    .testTag("comment_pic_$index")
                    .clickable { onImage(pics, index) },
            ) {
                AsyncImage(
                    model = shown,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = if (isLong) Alignment.TopCenter else Alignment.Center,
                    onSuccess = { state ->
                        origins.putCacheKey(pic.large, state.result.memoryCacheKey)
                        if (declaredAspect == null) {
                            val s = state.painter.intrinsicSize
                            if (s.width > 0f && s.height > 0f) measuredAspect = s.width / s.height
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                if (isLong) {
                    LongImageBadge(pic.large, Modifier.align(Alignment.BottomEnd).padding(4.dp))
                }
            }
        }
    }
}

@Composable
internal fun CommentBadges(
    badges: List<CommentBadge>,
    height: Dp,
    fanTier: String = "",
) {
    if (badges.isEmpty() && fanTier.isNotBlank()) {
        Spacer(Modifier.width(4.dp))
        val (bg, fg) = when {
            fanTier.contains("钻") -> Color(0xFFEEE6FF) to Color(0xFF6B3FD9)
            fanTier.contains("金") -> Color(0xFFFFF1D6) to Color(0xFFB45309)
            fanTier.contains("挚爱") || fanTier.contains("真爱") -> Color(0xFFFFE6EE) to Color(0xFFC2185B)
            else -> Color(0xFFE0F0FF) to Color(0xFF1D6FD8)
        }
        Box(
            modifier = Modifier
                .height(height)
                .clip(com.mibo.app.ui.components.badgeShape(compact = true))
                .background(bg)
                .padding(horizontal = 4.dp)
                .testTag("comment_badge"),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = fanTier,
                fontSize = 8.sp,
                lineHeight = 8.sp,
                fontWeight = FontWeight.SemiBold,
                color = fg,
                maxLines = 1,
                softWrap = false,
            )
        }
        return
    }
    badges.forEach { badge ->
        Spacer(Modifier.width(3.dp))
        var ratio by remember(badge.pic) { mutableFloatStateOf(2.62f) }
        AsyncImage(
            model = badge.pic,
            contentDescription = "粉丝标识",
            contentScale = ContentScale.Fit,
            onSuccess = { state ->
                val size = state.painter.intrinsicSize
                if (size.width > 0f && size.height > 0f) {
                    ratio = (size.width / size.height).coerceIn(0.8f, 5.0f)
                }
            },
            modifier = Modifier
                .width(height * ratio)
                .height(height)
                .testTag("comment_badge"),
        )
    }
}

internal fun shouldShowCommentMemberBadge(
    membership: Membership,
    badges: List<CommentBadge>,
): Boolean {
    if (membership == Membership.None) return false
    if (badges.any { !it.pic.contains("member_0_") }) return false
    return true
}

@Composable
internal fun CommentHeaderBadges(
    comment: Comment,
    height: Dp,
) {
    CommentBadges(comment.badges, height, fanTier = comment.fanTier)
    val user = comment.user
    val membership = user?.membership ?: Membership.None
    if (shouldShowCommentMemberBadge(membership, comment.badges)) {
        Spacer(Modifier.width(4.dp))
        MemberBadge(membership, compact = true, rank = user?.mbrank ?: 0, height = height)
    }
}

private data class CommentMenuEntry(
    val label: String,
    val icon: ImageVector,
    val enabled: Boolean,
    val action: () -> Unit,
)

@Composable
internal fun CommentMoreButton(
    comment: Comment,
    readOnly: Boolean,
    compact: Boolean = false,
    onRepost: () -> Unit,
    onReport: () -> Unit,
    onReply: () -> Unit,
    onDeleted: () -> Unit = {},
) {
    val scheme = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var expanded by remember(comment.id) { mutableStateOf(false) }
    val mine = !App.repo.guest &&
        !comment.user?.id.isNullOrBlank() &&
        comment.user?.id == App.repo.session?.uid
    var confirmDelete by remember(comment.id) { mutableStateOf(false) }
    var deleting by remember(comment.id) { mutableStateOf(false) }

    fun copyText() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(
            ClipData.newPlainText("comment", stripHtml(comment.textHtml)),
        )
        App.toast("已复制")
    }

    val entries = buildList {
        add(CommentMenuEntry("复制", MiuixIcons.Copy, true, ::copyText))
        if (PeacePolicy.isWritable()) {
            add(CommentMenuEntry("转发", MiuixIcons.Forward, !readOnly, onRepost))
        }
        add(CommentMenuEntry("回复", MiuixIcons.Reply, !readOnly, onReply))
        if (mine) {
            add(CommentMenuEntry("删除", MiuixIcons.Delete, true) {
                if (!deleting) confirmDelete = true
            })
        }
    }
    val buttonSize = if (compact) 18.dp else 20.dp
    val iconSize = if (compact) 16.dp else 18.dp

    Box {
        Box(
            modifier = Modifier
                .size(buttonSize)
                .squircleClip(6.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { expanded = true }
                .semantics { contentDescription = "更多" }
                .testTag(if (compact) "reply_more_${comment.id}" else "comment_more_${comment.id}"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = MiuixIcons.More,
                contentDescription = null,
                tint = scheme.onSurfaceSecondary,
                modifier = Modifier.size(iconSize),
            )
        }
        OverlayListPopup(
            show = expanded,
            popupPositionProvider = ListPopupDefaults.DropdownPositionProvider,
            onDismissRequest = { expanded = false },
        ) {
            val dismiss = LocalDismissState.current
            ListPopupColumn {
                entries.forEachIndexed { index, entry ->
                    DropdownImpl(
                        item = DropdownItem(
                            text = entry.label,
                            enabled = entry.enabled,
                            icon = { iconModifier ->
                                Box(iconModifier, contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = entry.icon,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = scheme.onSurfaceContainer,
                                    )
                                }
                            },
                        ),
                        optionSize = entries.size,
                        isSelected = false,
                        index = index,
                        onSelectedIndexChange = {
                            dismiss?.invoke()
                            expanded = false
                            if (entry.enabled) entry.action()
                        },
                    )
                }
            }
        }
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = "删除评论",
            message = "删除后不可恢复，确定删除这条评论吗？",
            confirmText = "删除",
            onDismiss = { confirmDelete = false },
            onConfirm = {
                confirmDelete = false
                if (deleting) return@ConfirmDialog
                deleting = true
                scope.launch {
                    runCatching { App.repo.deleteComment(comment.id) }
                        .onSuccess {
                            App.toast("已删除")
                            onDeleted()
                        }
                        .onFailure {
                            App.toast(it.message ?: "删除失败")
                        }
                    deleting = false
                }
            },
        )
    }
}

@Composable
private fun CommentCard(
    comment: Comment,
    statusId: String,
    mid: String,
    modifier: Modifier = Modifier,
    likeTag: Modifier = Modifier,
    replyTag: Modifier = Modifier,
    readOnly: Boolean = false,
    onOpenDetail: () -> Unit = {},
    onImage: (List<Pic>, Int) -> Unit,
    onRepost: (Comment) -> Unit,
    onReport: (Comment) -> Unit,
    onUser: (User) -> Unit = {},
    onLike: () -> Unit,
    onDeleted: (Comment) -> Unit = {},
) {
    val scheme = MiuixTheme.colorScheme
    val nestedTone = scheme.surfaceContainer
    val scope = rememberCoroutineScope()
    val replies = remember(comment.id) {
        mutableStateListOf<Comment>().apply { addAll(comment.replies) }
    }
    val rootPicFileNames = rememberRootPicFileNames(comment)
    var replyTotal by remember(comment.id) {
        mutableStateOf(maxOf(comment.replyCount, comment.replies.size))
    }
    var expanded by remember(comment.id) { mutableStateOf(false) }
    var loadingReplies by remember(comment.id) { mutableStateOf(false) }
    var cursor by remember(comment.id) { mutableStateOf<String?>(null) }
    var cursorType by remember(comment.id) { mutableStateOf(0) }
    var repliesDone by remember(comment.id) { mutableStateOf(false) }
    var replyTarget by remember(comment.id) { mutableStateOf<Comment?>(null) }

    fun loadMoreReplies() {
        if (loadingReplies || repliesDone) return
        loadingReplies = true
        scope.launch {
            runCatching { App.repo.commentReplies(comment.id, cursor, cursorType) }
                .onSuccess { page ->
                    val before = replies.size
                    val known = replies.mapTo(HashSet()) { it.id }
                    page.items.forEach { if (known.add(it.id)) replies.add(it) }
                    cursor = page.maxId
                    cursorType = page.maxIdType
                    if (page.items.isEmpty() || replies.size == before ||
                        page.maxId.isBlank() || page.maxId == "0"
                    ) {
                        repliesDone = true
                    }
                    if (page.nextPage > 0) replyTotal = maxOf(replyTotal, page.nextPage)
                }
                .onFailure { App.toast(it.message ?: "回复加载失败") }
            loadingReplies = false
        }
    }

    fun showNewReply(reply: Comment) {
        expanded = true
        replyTotal += 1
        val at = replies.indexOfFirst { it.id == reply.id }
        if (at >= 0) replies[at] = reply else replies.add(0, reply)
    }

    fun deleteReply(reply: Comment) {
        val at = replies.indexOfFirst { it.id == reply.id }
        if (at >= 0) replies.removeAt(at)
        replyTotal = (replyTotal - 1).coerceAtLeast(0)
    }

    fun likeReply(reply: Comment) {
        val at = replies.indexOfFirst { it.id == reply.id }
        if (at < 0) return
        val current = replies[at]
        if (App.repo.isCommentLikeInFlight(current.id)) return
        scope.launch {
            if (App.repo.isCommentLikeInFlight(current.id)) return@launch
            val now = replies.indexOfFirst { it.id == current.id }
            if (now < 0) return@launch
            replies[now] = current.copy(
                liked = !current.liked,
                likes = (current.likes + if (current.liked) -1 else 1).coerceAtLeast(0),
            )
            runCatching { App.repo.likeComment(current.id, current.liked) }
                .onFailure {
                    val back = replies.indexOfFirst { it.id == current.id }
                    if (back >= 0) replies[back] = current
                    App.toast(it.message ?: "操作失败")
                }
        }
    }

    val actions: @Composable () -> Unit = {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = buildString {
                    append(formatWeiboTime(comment.createdAt))
                    if (comment.location.isNotBlank()) append(" · ").append(comment.location)
                },
                fontSize = 11.sp,
                color = scheme.onSurfaceSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            CommentActionButtons(
                likes = comment.likes,
                liked = comment.liked,
                enabled = !readOnly,
                compact = false,
                replyModifier = replyTag,
                likeModifier = likeTag,
                onReply = { replyTarget = comment },
                onLike = onLike,
            )
        }
    }

    val body: @Composable () -> Unit = {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onOpenDetail,
                )
                .padding(
                    horizontal = 16.dp,
                    vertical = 12.dp,
                )
        ) {
            Avatar(
                url = comment.user?.avatar,
                size = 34.dp,
                verifiedKind = comment.user?.verifiedKind ?: VerifiedKind.None,
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { comment.user?.let(onUser) },
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            comment.user?.name.orEmpty(),
                            fontSize = 15.sp,
                            color = scheme.onSurfaceSecondary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { comment.user?.let(onUser) },
                        )
                        CommentHeaderBadges(comment, 14.dp)
                    }
                    CommentMoreButton(
                        comment = comment,
                        readOnly = readOnly,
                        onRepost = { onRepost(comment) },
                        onReport = { onReport(comment) },
                        onReply = { replyTarget = comment },
                        onDeleted = { onDeleted(comment) },
                    )
                }
                Spacer(Modifier.height(3.dp))
                CommentBodyText(
                    comment = comment,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                )
                CommentInlinePics(comment, 96.dp, onImage)
                comment.reply?.let { reply ->
                    Spacer(Modifier.height(6.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(nestedTone)
                            .padding(8.dp),
                    ) {
                        Text(
                            "@${reply.user?.name.orEmpty()}：",
                            fontSize = 12.sp,
                            color = scheme.primary,
                            modifier = Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { reply.user?.let(onUser) },
                        )
                        CommentBodyText(
                            comment = reply,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                        )
                        CommentInlinePics(reply, 72.dp, onImage)
                    }
                }
                Spacer(Modifier.height(4.dp))
                actions()
                val total = maxOf(replyTotal, replies.size)
                if (total > 0) {
                    Spacer(Modifier.height(6.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(nestedTone)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    ) {
                        val visible = if (expanded) replies else replies.take(PreviewReplies)
                        visible.forEach { reply ->
                            ReplyRow(
                                reply = stripInheritedThreadPics(reply, rootPicFileNames),
                                onLike = { likeReply(reply) },
                                onReply = { replyTarget = reply },
                                enabled = !readOnly,
                                showActions = expanded,
                                onImage = onImage,
                                onRepost = onRepost,
                                onReport = onReport,
                                onUser = onUser,
                                onDeleted = ::deleteReply,
                            )
                        }
                        when {
                            loadingReplies -> Text(
                                "加载中…",
                                fontSize = 12.sp,
                                color = scheme.onSurfaceSecondary,
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                            expanded && !repliesDone && replies.size < total -> Text(
                                "展开更多回复",
                                fontSize = 12.sp,
                                color = scheme.primary,
                                modifier = Modifier
                                    .clickable { loadMoreReplies() }
                                    .padding(vertical = 4.dp),
                            )
                            expanded -> Text(
                                "收起",
                                fontSize = 12.sp,
                                color = scheme.onSurfaceSecondary,
                                modifier = Modifier
                                    .clickable { expanded = false }
                                    .padding(vertical = 4.dp),
                            )
                            total > visible.size -> Text(
                                "共 $total 条回复",
                                fontSize = 12.sp,
                                color = scheme.primary,
                                modifier = Modifier
                                    .testTag("comment_replies")
                                    .clickable(onClick = onOpenDetail)
                                    .padding(vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
    body()

    replyTarget?.takeIf { PeacePolicy.isWritable() }?.let { target ->
        ComposerBottomSheet(
            title = "回复 @${target.user?.name.orEmpty()}",
            hint = "写回复",
            submitText = "回复",
            draftKey = "reply:${target.id}",
            maxImages = 1,
            onDismiss = { replyTarget = null },
            onSubmit = { text, images, _ ->
                try {
                    val picIds = images.map { App.repo.uploadImage(it) }
                    val created = App.repo.replyComment(statusId, mid, target.id, text, picIds)
                    App.toast("回复成功")
                    showNewReply(created)
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    App.toast(t.message ?: "回复失败")
                    false
                }
            },
        )
    }
}

private val CommentTrailingFullTextLinkRegex = Regex(
    "<a\\b[^>]*>[\\s\\u200B\\uFEFF]*全文[\\s\\u200B\\uFEFF]*</a>[\\s\\u200B\\uFEFF]*$",
    RegexOption.IGNORE_CASE,
)

private fun stripCommentTrailingFullTextLink(html: String): String {
    if (!CommentTrailingFullTextLinkRegex.containsMatchIn(html)) return html
    return html.replace(CommentTrailingFullTextLinkRegex, "")
        .trimEnd { it == ' ' || it == '\u200B' || it == '\uFEFF' || it == '\n' }
        .removeSuffix("...")
        .removeSuffix("…")
}

@Composable
internal fun CommentBodyText(
    comment: Comment,
    fontSize: TextUnit,
    lineHeight: TextUnit,
) {
    var fullHtml by remember(comment.id) { mutableStateOf<String?>(null) }
    var loading by remember(comment.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val pending = comment.longTextPending && fullHtml == null && comment.fullTextAnchorId.isNotBlank()
    if (!pending) {
        WeiboText(
            html = fullHtml ?: comment.textHtml,
            fontSize = fontSize,
            lineHeight = lineHeight,
        )
        return
    }
    fun loadFullText() {
        if (loading) return
        loading = true
        scope.launch {
            val fetched = App.repo.fetchCommentFullText(comment.fullTextAnchorId)
            loading = false
            if (fetched != null) {
                fullHtml = fetched
            } else {
                App.toast("全文加载失败，请重试")
            }
        }
    }
    WeiboText(
        html = stripCommentTrailingFullTextLink(comment.textHtml),
        fontSize = fontSize,
        lineHeight = lineHeight,
        expandLabel = if (loading) "加载中…" else "全文",
        onExpand = if (loading) null else ({ loadFullText() }),
    )
}

@Composable
internal fun ReplyRow(
    reply: Comment,
    onLike: () -> Unit,
    onReply: () -> Unit,
    enabled: Boolean = true,
    showActions: Boolean = true,
    compact: Boolean = true,
    onImage: (List<Pic>, Int) -> Unit = { _, _ -> },
    onRepost: (Comment) -> Unit = {},
    onReport: (Comment) -> Unit = {},
    onUser: (User) -> Unit = {},
    onDeleted: (Comment) -> Unit = {},
) {
    val scheme = MiuixTheme.colorScheme
    val avatarSize = if (compact) 22.dp else 36.dp
    val avatarGap = if (compact) 8.dp else 10.dp
    val nameSize = if (compact) 14.sp else 15.sp
    val nameWeight = if (compact) FontWeight.Medium else FontWeight.SemiBold
    val badgeSize = if (compact) 13.dp else 14.dp
    val bodyGap = if (compact) 2.dp else 4.dp
    val bodySize = if (compact) 13.sp else 15.sp
    val bodyLineHeight = if (compact) 18.sp else 21.sp
    val thumbGap = if (compact) 4.dp else 6.dp
    val thumbSize = if (compact) 64.dp else 96.dp
    val bottomGap = if (compact) 2.dp else 6.dp
    Row(if (compact) Modifier.padding(vertical = 3.dp) else Modifier) {
        Avatar(
            url = reply.user?.avatar,
            size = avatarSize,
            verifiedKind = reply.user?.verifiedKind ?: VerifiedKind.None,
            modifier = Modifier.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { reply.user?.let(onUser) },
        )
        Spacer(Modifier.width(avatarGap))
        Column(Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        reply.user?.name.orEmpty(),
                        fontSize = nameSize,
                        color = scheme.onSurfaceSecondary,
                        fontWeight = nameWeight,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { reply.user?.let(onUser) },
                    )
                    CommentHeaderBadges(reply, badgeSize)
                }
                if (showActions) {
                    CommentMoreButton(
                        comment = reply,
                        readOnly = !enabled,
                        compact = compact,
                        onRepost = { onRepost(reply) },
                        onReport = { onReport(reply) },
                        onReply = onReply,
                        onDeleted = { onDeleted(reply) },
                    )
                }
            }
            Spacer(Modifier.height(bodyGap))
            CommentBodyText(
                comment = reply,
                fontSize = bodySize,
                lineHeight = bodyLineHeight,
            )
            CommentInlinePics(reply, thumbSize, onImage, topGap = thumbGap)
            Spacer(Modifier.height(bottomGap))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = buildString {
                        append(formatWeiboTime(reply.createdAt))
                        if (reply.location.isNotBlank()) append(" · ").append(reply.location)
                    },
                    fontSize = 11.sp,
                    color = scheme.onSurfaceSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (showActions) {
                    CommentActionButtons(
                        likes = reply.likes,
                        liked = reply.liked,
                        enabled = enabled,
                        compact = compact,
                        replyModifier = Modifier.testTag("reply_reply"),
                        likeModifier = Modifier.testTag("reply_like"),
                        onReply = onReply,
                        onLike = onLike,
                    )
                }
            }
        }
    }
}

@Composable
internal fun CommentActionButtons(
    likes: Int,
    liked: Boolean,
    enabled: Boolean,
    compact: Boolean = false,
    replyModifier: Modifier = Modifier,
    likeModifier: Modifier = Modifier,
    onReply: () -> Unit,
    onLike: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    val cornerRadius = if (compact) 10.dp else 11.dp
    val iconSize = if (compact) 12.dp else 14.dp
    val fontSize = if (compact) 11.sp else 12.sp
    val iconGap = if (compact) 3.dp else 4.dp
    val verticalPad = if (compact) 2.dp else 4.dp
    val likeTint = if (liked) scheme.primary else scheme.onSurfaceSecondary

    Box(
        modifier = replyModifier
            .clip(RoundedCornerShape(cornerRadius))
            .then(
                if (enabled) Modifier.clickable(onClick = onReply)
                else Modifier.alpha(0.38f),
            )
            .padding(horizontal = 4.dp, vertical = verticalPad),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = MiboIcons.Comment,
            contentDescription = "回复",
            modifier = Modifier.size(iconSize),
            tint = scheme.onSurfaceSecondary,
        )
    }
    Spacer(Modifier.width(if (compact) 4.dp else 6.dp))
    Row(
        modifier = likeModifier
            .clip(RoundedCornerShape(cornerRadius))
            .then(
                if (enabled) Modifier.clickable(onClick = onLike)
                else Modifier.alpha(0.38f),
            )
            .padding(horizontal = 4.dp, vertical = verticalPad),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (liked) MiboIcons.HeartFill else MiboIcons.Heart,
            contentDescription = if (liked) "取消点赞" else "点赞",
            modifier = Modifier.size(iconSize),
            tint = likeTint,
        )
        if (likes > 0) {
            Spacer(Modifier.width(iconGap))
            Text(
                text = fmtCount(likes),
                fontSize = fontSize,
                fontWeight = FontWeight.Medium,
                color = likeTint,
            )
        }
    }
}

private val SortEntries = listOf("热度" to CommentSort.Hot, "时间" to CommentSort.Time)
private val SortSpring = spring<Float>(dampingRatio = 0.82f, stiffness = 420f)
private val SortPressSpring = spring<Float>(dampingRatio = 1f, stiffness = 438.65f)

@Composable
private fun SortSwitch(
    selected: CommentSort,
    onSelect: (CommentSort) -> Unit,
    modifier: Modifier = Modifier,
) {
    CompactSortSwitch(
        entries = SortEntries,
        selected = selected,
        onSelect = onSelect,
        testTagOf = { if (it == CommentSort.Hot) "comment_sort_hot" else "comment_sort_time" },
        modifier = modifier,
    )
}

@Composable
internal fun <T> CompactSortSwitch(
    entries: List<Pair<String, T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    testTagOf: ((T) -> String)? = null,
) {
    if (entries.isEmpty()) return
    val scheme = MiuixTheme.colorScheme
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val labelStyle = remember { TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium) }
    val labelSize = remember(entries, measurer, labelStyle) {
        val sizes = entries.map { measurer.measure(it.first, labelStyle).size }
        sizes.maxOf { it.width } to sizes.maxOf { it.height }
    }
    val segmentWidth = with(density) { labelSize.first.toDp() } + 20.dp
    val segmentHeight = with(density) { labelSize.second.toDp() } + 8.dp
    val segmentWidthPx = with(density) { segmentWidth.toPx() }
    val selectedIndex = entries.indexOfFirst { it.second == selected }.coerceAtLeast(0)
    val indicator = remember { Animatable(selectedIndex.toFloat()) }
    var dragValue by remember { mutableStateOf<Float?>(null) }
    val scope = rememberCoroutineScope()
    val interactions = remember(entries.size) { List(entries.size) { MutableInteractionSource() } }
    val pressed = interactions.map { it.collectIsPressedAsState() }
    val dark = scheme.background.luminance() < 0.5f

    LaunchedEffect(selectedIndex) {
        if (dragValue == null) indicator.animateTo(selectedIndex.toFloat(), SortSpring)
    }

    val value = dragValue ?: indicator.value

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(scheme.onSurface.copy(alpha = if (dark) 0.16f else 0.11f))
            .selectableGroup()
            .padding(2.dp)
            .pointerInput(entries, segmentWidthPx, selectedIndex) {
                detectHorizontalDragGestures(
                    onDragStart = { dragValue = indicator.value },
                    onHorizontalDrag = { change, delta ->
                        change.consume()
                        dragValue = ((dragValue ?: indicator.value) + delta / segmentWidthPx)
                            .coerceIn(0f, (entries.size - 1).toFloat())
                    },
                    onDragEnd = {
                        val start = dragValue ?: indicator.value
                        val target = start.roundToInt().coerceIn(0, entries.size - 1)
                        scope.launch {
                            indicator.snapTo(start)
                            dragValue = null
                            if (target != selectedIndex) onSelect(entries[target].second)
                            else indicator.animateTo(target.toFloat(), SortSpring)
                        }
                    },
                    onDragCancel = {
                        val start = dragValue ?: indicator.value
                        scope.launch {
                            indicator.snapTo(start)
                            dragValue = null
                            indicator.animateTo(selectedIndex.toFloat(), SortSpring)
                        }
                    },
                )
            },
    ) {
        Box(
            Modifier
                .offset(x = segmentWidth * value)
                .width(segmentWidth)
                .height(segmentHeight)
                .clip(RoundedCornerShape(7.dp))
                .background(if (dark) scheme.surfaceContainerHigh else scheme.surfaceContainer),
        )
        Row(Modifier.height(segmentHeight)) {
            entries.forEachIndexed { index, (label, entrySort) ->
                val proximity = (1f - abs(value - index)).coerceIn(0f, 1f)
                val labelScale by animateFloatAsState(
                    targetValue = if (pressed[index].value) 0.94f else 1f,
                    animationSpec = SortPressSpring,
                    label = "sortLabelScale",
                )
                Box(
                    modifier = Modifier
                        .width(segmentWidth)
                        .fillMaxHeight()
                        .graphicsLayer {
                            scaleX = labelScale
                            scaleY = labelScale
                        }
                        .selectable(
                            selected = selected == entrySort,
                            interactionSource = interactions[index],
                            indication = null,
                            role = Role.RadioButton,
                            onClick = { onSelect(entrySort) },
                        )
                        .let { mod ->
                            val tag = testTagOf?.invoke(entrySort)
                            if (tag != null) mod.testTag(tag) else mod
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = if (proximity > 0.5f) FontWeight.Medium else FontWeight.Normal,
                        color = lerp(scheme.onSurfaceSecondary, scheme.onSurface, proximity),
                    )
                }
            }
        }
    }
}

@Composable
private fun SortProgressLine(visible: Boolean, modifier: Modifier = Modifier) {
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 160),
        label = "sortProgressAlpha",
    )
    if (alpha <= 0.01f) return
    val transition = rememberInfiniteTransition(label = "sortProgress")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sortProgressPhase",
    )
    val scheme = MiuixTheme.colorScheme
    val trackAlpha = if (scheme.background.luminance() < 0.5f) 0.10f else 0.045f
    Canvas(modifier.graphicsLayer { this.alpha = alpha }) {
        val radius = CornerRadius(size.height / 2f)
        drawRoundRect(
            color = scheme.onSurface.copy(alpha = trackAlpha),
            cornerRadius = radius,
        )
        val bar = size.width * 0.32f
        drawRoundRect(
            color = scheme.primary.copy(alpha = 0.48f),
            topLeft = Offset((size.width + bar) * phase - bar, 0f),
            size = Size(bar, size.height),
            cornerRadius = radius,
        )
    }
}

private val DetailToolbarHeight = 56.dp
private val DetailToolbarItemHeight = 48.dp
private val DetailToolbarItemMinWidth = 56.dp

@Composable
private fun DetailFloatingToolbar(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    val backdrop = LocalBackdrop.current
    val blur = blurEffectsEnabled()
    val glassActive = blur && backdrop != null
    val isDark = scheme.background.luminance() < 0.5f
    var pressed by remember { mutableStateOf(false) }
    val pressProgress by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 400f),
        label = "detailToolbarPressProgress",
    )
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .observePress { pressed = it }
                .graphicsLayer {
                    val scale = 1f + 0.04f * pressProgress
                    scaleX = scale
                    scaleY = scale
                },
        ) {
            SystemGlassBackground(
                cornerRadius = DetailToolbarHeight / 2,
                isDark = isDark,
                label = "detail_bottom_capsule",
                fallback = if (glassActive && backdrop != null) {
                    Modifier.coolBarGlassPanel(
                        backdrop, isDark, DetailToolbarHeight / 2,
                        pressProgress = pressProgress,
                    )
                } else {
                    Modifier.background(
                        scheme.surfaceContainer.copy(alpha = App.settings.barGlassAlpha),
                        RoundedCornerShape(DetailToolbarHeight / 2),
                    )
                },
                modifier = Modifier.matchParentSize(),
            )
            FloatingToolbar(
                color = Color.Transparent,
                cornerRadius = DetailToolbarHeight / 2,
                outSidePadding = PaddingValues(0.dp),
                shadowElevation = 0.dp,
            ) {
                Row(
                    modifier = Modifier
                        .height(DetailToolbarHeight)
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = content,
                )
            }
        }
    }
}

@Composable
private fun DetailFloatingToolbarItem(
    icon: ImageVector,
    count: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
) {
    val scheme = MiuixTheme.colorScheme
    val tint = when {
        !enabled -> scheme.onSurfaceVariantActions
        active -> scheme.primary
        else -> scheme.onSurfaceContainer
    }
    Row(
        modifier = modifier
            .height(DetailToolbarItemHeight)
            .widthIn(min = DetailToolbarItemMinWidth)
            .then(
                if (enabled) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                }
            )
            .semantics { this.contentDescription = contentDescription }
            .padding(horizontal = if (count.isNotEmpty()) 8.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = tint,
        )
        if (count.isNotEmpty()) {
            Text(
                text = count,
                color = tint,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private enum class DetailSectionTab { Reposts, Comments }

@Composable
private fun DetailSectionTabLabel(text: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MiuixTheme.colorScheme
    Column(
        modifier = Modifier.clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) scheme.onSurface else scheme.onSurfaceSecondary,
        )
        Spacer(Modifier.height(3.dp))
        Box(
            Modifier
                .width(22.dp)
                .height(2.5.dp)
                .background(
                    if (selected) scheme.primary else Color.Transparent,
                    RoundedCornerShape(50),
                ),
        )
    }
}
