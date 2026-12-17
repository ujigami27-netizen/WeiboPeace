package com.mibo.app.screen

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.graphics.graphicsLayer
import top.yukonga.miuix.kmp.glass.GlassMotion
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mibo.app.App
import com.mibo.app.peace.PeacePolicy
import com.mibo.app.ui.extractDirectImageUrlsFromHtml
import com.mibo.app.ui.extractResolvablePhotoLinksFromHtml
import com.mibo.app.data.Comment
import com.mibo.app.data.Pic
import com.mibo.app.data.ProbeLog
import com.mibo.app.data.User
import com.mibo.app.data.VerifiedKind
import com.mibo.app.data.formatWeiboTime
import com.mibo.app.data.parseWeiboTimeMillis
import com.mibo.app.ui.AppBarSurface
import com.mibo.app.ui.LocalBackdrop
import com.mibo.app.ui.ExpandEasing
import com.mibo.app.ui.PinnedBarDensity
import com.mibo.app.ui.blurEffectsEnabled
import com.mibo.app.ui.components.Avatar
import com.mibo.app.ui.components.ComposerBottomSheet
import com.mibo.app.ui.components.EmptyState
import com.mibo.app.ui.components.ErrorState
import com.mibo.app.ui.components.LoadingState
import com.mibo.app.ui.components.navBottomPadding
import com.mibo.app.ui.layerBackdropIf
import com.mibo.app.ui.listScrollAlpha
import com.mibo.app.ui.components.MiboRefreshSpinner
import com.mibo.app.ui.components.GlassCircleIconButton
import com.mibo.app.ui.components.GlassCircleButton
import com.mibo.app.ui.pageContainerColor
import com.mibo.app.ui.pinnedHeight
import kotlinx.coroutines.CancellationException
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBarDefaults
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import com.kyant.backdrop.backdrops.layerBackdrop as kyantLayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop as rememberKyantLayerBackdrop
import com.mibo.app.ui.LocalLiquidBackdrop

/** 楼中楼排序方式：热度 / 正序（最早在前） / 倒序（最新在前）。 */
internal enum class SubReplySort(val label: String) {
    Hot("热度"),
    Old("正序"),
    New("倒序"),
}

internal fun orderSubReplies(list: List<Comment>, sort: SubReplySort): List<Comment> {
    val deduped = list.distinctBy { it.id }
    return when (sort) {
        SubReplySort.Hot -> deduped.sortedWith(
            compareByDescending<Comment> { it.likes }
                .thenBy { parseWeiboTimeMillis(it.createdAt) }
                .thenBy { it.id },
        )
        SubReplySort.Old -> deduped.sortedWith(
            compareBy<Comment> { parseWeiboTimeMillis(it.createdAt) }
                .thenBy { it.id },
        )
        SubReplySort.New -> deduped.sortedWith(
            compareByDescending<Comment> { parseWeiboTimeMillis(it.createdAt) }
                .thenByDescending { it.id },
        )
    }
}

/**
 * 评论详情与楼中楼覆盖层（参考 BiliCO `ReplyDetailOverlay` 实现）：
 * 点击任意评论即可从底部滑入展开完整根评论及其楼中楼列表，支持「热度 / 正序 / 倒序」切换与回复点赞同步。
 */
@Composable
internal fun CommentDetailOverlay(
    root: Comment?,
    statusId: String,
    mid: String,
    readOnly: Boolean,
    onImage: (List<Pic>, Int) -> Unit,
    onRepost: (Comment) -> Unit,
    onReport: (Comment) -> Unit,
    onUser: (User) -> Unit,
    onSyncComment: (Comment) -> Unit,
    /** 根评论被删除成功后回调宿主（正文页列表摘除 + 评论数 -1）；本层随后自行关闭。 */
    onDeleteComment: (Comment) -> Unit = {},
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var displayedRoot by remember { mutableStateOf<Comment?>(null) }
    if (root != null) displayedRoot = root

    val backProgress = remember { Animatable(0f) }
    val backScope = rememberCoroutineScope()
    val backClipShape = remember { RoundedCornerShape(16.dp) }
    LaunchedEffect(root) {
        if (root != null) backProgress.snapTo(0f)
    }
    if (App.settings.predictiveBack) {
        PredictiveBackHandler(enabled = root != null) { events ->
            try {
                events.collect { event ->
                    backProgress.snapTo(event.progress.coerceIn(0f, 1f))
                }
                onClose()
            } catch (cancelled: CancellationException) {
                backScope.launch { backProgress.animateTo(0f, GlassMotion.default()) }
                throw cancelled
            }
        }
    } else {
        BackHandler(enabled = root != null) { onClose() }
    }

    AnimatedVisibility(
        visible = root != null,
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                val bp = backProgress.value.coerceIn(0f, 1f)
                if (bp > 0.001f) {
                    translationX = bp * size.width * 0.30f
                    val scale = 1f - bp * 0.05f
                    scaleX = scale
                    scaleY = scale
                    alpha = 1f - bp * 0.35f
                    shape = backClipShape
                    clip = true
                }
            },
        enter = slideInVertically(
            animationSpec = tween(durationMillis = 280, easing = ExpandEasing),
            initialOffsetY = { it },
        ) + fadeIn(animationSpec = tween(durationMillis = 180)),
        exit = slideOutVertically(
            animationSpec = tween(durationMillis = 240, easing = ExpandEasing),
            targetOffsetY = { it },
        ) + fadeOut(animationSpec = tween(durationMillis = 160)),
    ) {
        val currentRoot = displayedRoot ?: return@AnimatedVisibility
        CommentDetailSheetContent(
            initialRoot = currentRoot,
            statusId = statusId,
            mid = mid,
            readOnly = readOnly,
            active = root != null,
            onImage = onImage,
            onRepost = onRepost,
            onReport = onReport,
            onUser = onUser,
            onSyncComment = onSyncComment,
            onDeleteComment = onDeleteComment,
            onClose = onClose,
        )
    }
}

@Composable
private fun CommentDetailSheetContent(
    initialRoot: Comment,
    statusId: String,
    mid: String,
    readOnly: Boolean,
    active: Boolean,
    onImage: (List<Pic>, Int) -> Unit,
    onRepost: (Comment) -> Unit,
    onReport: (Comment) -> Unit,
    onUser: (User) -> Unit,
    onSyncComment: (Comment) -> Unit,
    onDeleteComment: (Comment) -> Unit,
    onClose: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val listState = rememberLazyListState()

    var rootComment by remember(initialRoot.id) { mutableStateOf(initialRoot) }
    LaunchedEffect(initialRoot) {
        if (initialRoot.id == rootComment.id) rootComment = initialRoot
    }

    val rootPicFileNames = rememberRootPicFileNames(rootComment)

    val rawReplies = remember(initialRoot.id) {
        mutableStateListOf<Comment>().apply { addAll(initialRoot.replies) }
    }
    var replyTotal by remember(initialRoot.id) {
        mutableIntStateOf(maxOf(initialRoot.replyCount, initialRoot.replies.size))
    }
    var sort by remember(initialRoot.id) { mutableStateOf(SubReplySort.Hot) }
    var cursor by remember(initialRoot.id) { mutableStateOf<String?>(null) }
    var cursorType by remember(initialRoot.id) { mutableIntStateOf(0) }
    var loading by remember(initialRoot.id) { mutableStateOf(false) }
    var end by remember(initialRoot.id) { mutableStateOf(false) }
    var error by remember(initialRoot.id) { mutableStateOf<String?>(null) }
    var replyTarget by remember(initialRoot.id) { mutableStateOf<Comment?>(null) }

    suspend fun fetchNextPage(force: Boolean = false): Boolean {
        if (loading || end) return false
        loading = true
        error = null
        return try {
            val page = App.repo.commentReplies(
                cid = rootComment.id,
                maxId = cursor,
                maxIdType = cursorType,
                force = force,
            )
            val before = rawReplies.size
            val byId = rawReplies.associateByTo(LinkedHashMap()) { it.id }
            page.items.forEach { byId[it.id] = it }
            rawReplies.clear()
            rawReplies.addAll(byId.values)
            cursor = page.maxId
            cursorType = page.maxIdType
            if (page.nextPage > 0) replyTotal = maxOf(replyTotal, page.nextPage)
            replyTotal = maxOf(replyTotal, rawReplies.size)
            if (page.items.isEmpty() || rawReplies.size == before ||
                page.maxId.isBlank() || page.maxId == "0"
            ) {
                end = true
            }
            true
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            error = t.message ?: "回复加载失败"
            false
        } finally {
            loading = false
        }
    }

    LaunchedEffect(initialRoot.id) {
        listState.scrollToItem(0)
        cursor = null
        cursorType = 0
        end = false
        fetchNextPage(force = false)
    }

    // 切到正序或倒序时，如果当前线程还有少量未拉取分页，尽量拉齐前几页（最多 4 页）后再按时间排序，
    // 让「倒序」能立刻看到最新回复。
    LaunchedEffect(sort, initialRoot.id) {
        if (sort != SubReplySort.Hot && !end) {
            var extraPages = 0
            while (!end && extraPages < 4 && rawReplies.size < 100) {
                if (!fetchNextPage(force = false)) break
                extraPages++
            }
        }
    }

    LaunchedEffect(listState, rawReplies.size) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            .distinctUntilChanged()
            .collect { lastVisible ->
                if (lastVisible != null && rawReplies.isNotEmpty() && lastVisible >= rawReplies.size + 1) {
                    fetchNextPage(force = false)
                }
            }
    }

    val sortedReplies = remember(rawReplies.toList(), sort, rootPicFileNames) {
        val ordered = orderSubReplies(rawReplies.toList(), sort)
        if (rootPicFileNames.isEmpty()) {
            ordered
        } else {
            ordered.map { reply -> stripInheritedThreadPics(reply, rootPicFileNames) }
        }
    }

    fun toggleRootLike() {
        val current = rootComment
        if (App.repo.isCommentLikeInFlight(current.id)) return
        scope.launch {
            if (App.repo.isCommentLikeInFlight(current.id)) return@launch
            val optimistic = current.copy(
                liked = !current.liked,
                likes = (current.likes + if (current.liked) -1 else 1).coerceAtLeast(0),
            )
            rootComment = optimistic
            onSyncComment(optimistic)
            runCatching { App.repo.likeComment(current.id, current.liked) }
                .onFailure {
                    rootComment = current
                    onSyncComment(current)
                    App.toast(it.message ?: "操作失败")
                }
        }
    }

    /** 楼中楼回复删除成功：从本地列表摘除并把总数减一。 */
    fun deleteSubReply(target: Comment) {
        val idx = rawReplies.indexOfFirst { it.id == target.id }
        if (idx >= 0) rawReplies.removeAt(idx)
        replyTotal = (replyTotal - 1).coerceAtLeast(0)
    }

    fun toggleSubLike(target: Comment) {
        val idx = rawReplies.indexOfFirst { it.id == target.id }
        if (idx < 0) return
        val current = rawReplies[idx]
        if (App.repo.isCommentLikeInFlight(current.id)) return
        scope.launch {
            if (App.repo.isCommentLikeInFlight(current.id)) return@launch
            val now = rawReplies.indexOfFirst { it.id == current.id }
            if (now < 0) return@launch
            rawReplies[now] = current.copy(
                liked = !current.liked,
                likes = (current.likes + if (current.liked) -1 else 1).coerceAtLeast(0),
            )
            runCatching { App.repo.likeComment(current.id, current.liked) }
                .onFailure {
                    val back = rawReplies.indexOfFirst { it.id == current.id }
                    if (back >= 0) rawReplies[back] = current
                    App.toast(it.message ?: "操作失败")
                }
        }
    }

    val topBarHeight = pinnedHeight(TopAppBarDefaults.SmallTopAppBarCenterHeight)
    val backdrop = rememberLayerBackdrop()
    val liquidBackdrop = rememberKyantLayerBackdrop()
    val liquidGlass = App.settings.liquidGlass
    val overlayBackdrop = rememberLayerBackdrop()
    val nestedTone = scheme.surfaceContainer

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(pageContainerColor())
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdropIf(blurEffectsEnabled(), backdrop)
                .then(if (liquidGlass) Modifier.kyantLayerBackdrop(liquidBackdrop) else Modifier)
                .background(pageContainerColor()),
        ) {
            CompositionLocalProvider(LocalBackdrop provides if (blurEffectsEnabled()) backdrop else null) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().scrollEndHaptic(),
                    contentPadding = PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = topBarHeight + 8.dp,
                        bottom = navBottomPadding() + 24.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    item(key = "detail_root_comment") {
                        val rootBody: @Composable () -> Unit = {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = FlatCommentInset,
                                        vertical = 12.dp,
                                    ),
                            ) {
                                Avatar(
                                    url = rootComment.user?.avatar,
                                    size = 36.dp,
                                    verifiedKind = rootComment.user?.verifiedKind ?: VerifiedKind.None,
                                    modifier = Modifier.clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) { rootComment.user?.let(onUser) },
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
                                                text = rootComment.user?.name.orEmpty(),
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
                                                    ) { rootComment.user?.let(onUser) },
                                            )
                                            CommentHeaderBadges(rootComment, 14.dp)
                                        }
                                        CommentMoreButton(
                                            comment = rootComment,
                                            readOnly = readOnly,
                                            onRepost = { onRepost(rootComment) },
                                            onReport = { onReport(rootComment) },
                                            onReply = { replyTarget = rootComment },
                                            onDeleted = {
                                                onDeleteComment(rootComment)
                                                onClose()
                                            },
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    CommentBodyText(
                                        comment = rootComment,
                                        fontSize = 15.sp,
                                        lineHeight = 21.sp,
                                    )
                                    CommentInlinePics(rootComment, 96.dp, onImage)
                                    rootComment.reply?.let { quoted ->
                                        Spacer(Modifier.height(6.dp))
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(nestedTone)
                                                .padding(8.dp),
                                        ) {
                                            Text(
                                                "@${quoted.user?.name.orEmpty()}：",
                                                fontSize = 12.sp,
                                                color = scheme.primary,
                                                modifier = Modifier.clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null,
                                                ) { quoted.user?.let(onUser) },
                                            )
                                            CommentBodyText(
                                                comment = quoted,
                                                fontSize = 13.sp,
                                                lineHeight = 18.sp,
                                            )
                                            CommentInlinePics(quoted, 72.dp, onImage)
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = formatWeiboTime(rootComment.createdAt),
                                            fontSize = 11.sp,
                                            color = scheme.onSurfaceSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        CommentActionButtons(
                                            likes = rootComment.likes,
                                            liked = rootComment.liked,
                                            enabled = !readOnly,
                                            compact = false,
                                            replyModifier = Modifier.testTag("comment_detail_root_reply"),
                                            likeModifier = Modifier.testTag("comment_detail_root_like"),
                                            onReply = { replyTarget = rootComment },
                                            onLike = ::toggleRootLike,
                                        )
                                    }
                                }
                            }
                        }
                        Column {
                            rootBody()
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = FlatCommentInset),
                                color = scheme.dividerLine.copy(alpha = 0.6f),
                                thickness = 0.6.dp,
                            )
                        }
                    }

                    item(key = "detail_sub_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = FlatCommentInset,
                                    end = FlatCommentInset,
                                    top = 8.dp,
                                    bottom = 4.dp,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "相关回复共 ${maxOf(replyTotal, sortedReplies.size)} 条",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            SubReplySortTabRow(
                                sort = sort,
                                onSelectSort = { sort = it },
                            )
                        }
                    }

                    when {
                        sortedReplies.isEmpty() && loading -> {
                            item(key = "sub_loading") { LoadingState() }
                        }
                        sortedReplies.isEmpty() && error != null -> {
                            item(key = "sub_error") {
                                ErrorState(error ?: "加载失败") {
                                    scope.launch { fetchNextPage(force = true) }
                                }
                            }
                        }
                        sortedReplies.isEmpty() -> {
                            item(key = "sub_empty") { EmptyState("暂无楼中楼回复") }
                        }
                        else -> {
                            itemsIndexed(sortedReplies, key = { _, reply -> "sub_${reply.id}" }) { index, reply ->
                                val itemBlock: @Composable () -> Unit = {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .then(
                                                if (readOnly) Modifier
                                                else Modifier.clickable { replyTarget = reply }
                                            )
                                            .padding(
                                                horizontal = FlatCommentInset,
                                                vertical = 12.dp,
                                            ),
                                    ) {
                                        ReplyRow(
                                            reply = reply,
                                            onLike = { toggleSubLike(reply) },
                                            onReply = { replyTarget = reply },
                                            enabled = !readOnly,
                                            showActions = true,
                                            compact = false,
                                            onImage = onImage,
                                            onRepost = onRepost,
                                            onReport = onReport,
                                            onUser = onUser,
                                            onDeleted = ::deleteSubReply,
                                        )
                                    }
                                }
                                Column(Modifier.testTag("sub_reply_card_$index")) {
                                    itemBlock()
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = FlatCommentInset + 46.dp, end = FlatCommentInset),
                                        color = scheme.dividerLine.copy(alpha = 0.45f),
                                        thickness = 0.5.dp,
                                    )
                                }
                            }
                            if (loading) {
                                item(key = "sub_loading_more") {
                                    Box(
                                        modifier = Modifier.fillMaxWidth().height(44.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        MiboRefreshSpinner(size = 18.dp, strokeWidth = 2.dp)
                                    }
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
                AppBarSurface(
                    modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                    containerColor = pageContainerColor(),
                    scrollFraction = { listScrollAlpha(listState, density) },
                ) {
                    SmallTopAppBar(
                        title = "评论详情",
                        color = Color.Transparent,
                        actions = {
                            GlassCircleIconButton(
                                icon = MiuixIcons.Close,
                                contentDescription = "关闭",
                                glassLabel = "comment_detail_close_circle",
                                onClick = onClose,
                                modifier = Modifier.testTag("comment_detail_close"),
                            )
                        },
                    )
                }
            }
        }
    }

    replyTarget?.takeIf { PeacePolicy.isWritable() }?.let { target ->
        CompositionLocalProvider(LocalBackdrop provides if (blurEffectsEnabled()) overlayBackdrop else null) {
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
                        val byId = rawReplies.associateByTo(LinkedHashMap()) { it.id }
                        byId[created.id] = created
                        rawReplies.clear()
                        rawReplies.addAll(byId.values)
                        replyTotal += 1
                        val updatedRoot = rootComment.copy(
                            replyCount = maxOf(rootComment.replyCount + 1, replyTotal),
                            replies = (listOf(created) + rootComment.replies).distinctBy { it.id },
                        )
                        rootComment = updatedRoot
                        onSyncComment(updatedRoot)
                        true
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        App.toast(t.message ?: "回复失败")
                        false
                    }
                },
            )
        }
    }
}

private val SubReplySortEntries = SubReplySort.entries.map { it.label to it }

/** 楼中楼排序迷你分段胶囊（热度 / 正序 / 倒序），与微博正文「热度 / 时间」统一样式。 */
@Composable
private fun SubReplySortTabRow(
    sort: SubReplySort,
    onSelectSort: (SubReplySort) -> Unit,
    modifier: Modifier = Modifier,
) {
    CompactSortSwitch(
        entries = SubReplySortEntries,
        selected = sort,
        onSelect = onSelectSort,
        testTagOf = { "sub_reply_sort_${it.name.lowercase()}" },
        modifier = modifier,
    )
}

/**
 * 楼主评论的有效配图文件名集（自带 pics + 正文直链图 + 「查看图片」短链解析结果）。
 * 服务端会把楼主的图挂到楼中楼回复的 pics 里下发（探针实证：回复正文无图链接、pics 却与
 * 楼主同图），渲染回复时按文件名剔除这些串图；评论详情页与评论列表的内嵌预览共用。
 */
@Composable
internal fun rememberRootPicFileNames(root: Comment): Set<String> {
    var linkPics by remember(root.id) { mutableStateOf<List<Pic>>(emptyList()) }
    LaunchedEffect(root.id) {
        val links = if (root.pics.isEmpty()) {
            extractResolvablePhotoLinksFromHtml(root.textHtml)
        } else {
            emptyList()
        }
        if (links.isNotEmpty()) {
            linkPics = App.repo.resolveInlineImageLinks(links)
        }
    }
    return remember(root, linkPics) {
        val names = HashSet<String>()
        fun addUrl(url: String) {
            val name = url.substringAfterLast('/').substringBefore('?')
            if (name.isNotBlank()) names.add(name)
        }
        root.pics.forEach { addUrl(it.large); addUrl(it.thumb) }
        extractDirectImageUrlsFromHtml(root.textHtml).forEach { (thumb, large) ->
            addUrl(thumb); addUrl(large)
        }
        linkPics.forEach { addUrl(it.large); addUrl(it.thumb) }
        names
    }
}

/** 剔除一条回复里与楼主同名的串图；回复自己正文带评论配图/查看图片链接的图是它自己的，不动。 */
internal fun stripInheritedThreadPics(reply: Comment, rootPicFileNames: Set<String>): Comment {
    if (rootPicFileNames.isEmpty() || reply.pics.isEmpty()) return reply
    if (reply.textHtml.contains("评论配图") || reply.textHtml.contains("查看图片")) return reply
    val kept = reply.pics.filterNot { pic ->
        pic.large.substringAfterLast('/').substringBefore('?') in rootPicFileNames ||
            pic.thumb.substringAfterLast('/').substringBefore('?') in rootPicFileNames
    }
    return if (kept.size == reply.pics.size) reply else reply.copy(pics = kept)
}
