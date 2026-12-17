package com.mibo.app.screen

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Rect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mibo.app.App
import com.mibo.app.peace.PeacePolicy
import com.mibo.app.data.Membership
import com.mibo.app.data.NotificationItem
import com.mibo.app.data.NotificationTab
import com.mibo.app.data.ProbeLog
import com.mibo.app.data.Status
import com.mibo.app.data.VerifiedKind
import com.mibo.app.data.formatWeiboTime
import com.mibo.app.ui.NavState
import com.mibo.app.ui.PinnedBarDensity
import com.mibo.app.ui.Route
import com.mibo.app.ui.blurEffectsEnabled
import com.mibo.app.ui.components.Avatar
import com.mibo.app.ui.components.BackIconButton
import com.mibo.app.ui.components.GlassCircleIconButton
import com.mibo.app.ui.components.GlassCircleButton
import com.mibo.app.ui.components.ComposerBottomSheet
import com.mibo.app.ui.components.EmptyState
import com.mibo.app.ui.components.ErrorState
import com.mibo.app.ui.components.FullPageRefreshTexts
import com.mibo.app.ui.components.LoadingState
import com.mibo.app.ui.components.MemberBadge
import com.mibo.app.ui.components.StatusCard
import com.mibo.app.ui.components.WeiboText
import com.mibo.app.ui.components.navBottomPadding
import com.mibo.app.ui.glassBarContentTop
import com.mibo.app.ui.layerBackdropIf
import com.mibo.app.ui.twoRowListScrollAlpha
import com.mibo.app.ui.pageContainerColor
import com.mibo.app.ui.pinnedHeight
import com.mibo.app.ui.AppBarSurface
import com.mibo.app.ui.LocalBackdrop
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBarDefaults
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.kyant.backdrop.backdrops.layerBackdrop as kyantLayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop as rememberKyantLayerBackdrop
import com.mibo.app.ui.LocalLiquidBackdrop

/** 双行顶栏的行高（原 COUI TwoRowTopAppBarDefaults 的替代常量，三个双行顶栏页面共用）。 */
internal val TwoRowFirstRowHeight = 56.dp
internal val TwoRowSecondRowHeight = 44.dp

/**
 * 通知页第二行（页签横栏）的行高：照搜索发现页热搜分类横栏的版式——
 * 40dp 全圆角胶囊（自绘页签横栏，规格照库 TabRowWithContour：height = 40.dp、cornerRadius = 20.dp）
 * 加上下各 8dp 留白。
 */
private val NotificationTabsRowHeight = 56.dp

@Stable
private class NotificationTabState(private val tab: NotificationTab) {
    val statuses = mutableStateListOf<Status>()
    val items = mutableStateListOf<NotificationItem>()
    var nextCursor by mutableStateOf<String?>(null)
    var loaded by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var refreshing by mutableStateOf(false)
    var end by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var moreError by mutableStateOf<String?>(null)

    /**
     * 本次打开通知页时该类「上次看到的榜首 id」（取自 Store 既有已看记录，只在首次加载前抓一次）：
     * 逐条红点的边界——列表按新→旧排，排在这条之前的就是没看过的。服务端既不给逐条
     * 已读状态、也不给分类未读计数，这是唯一的本地依据（位置推导，不是逐条真状态）。
     * 「发出」不是未读分类，不抓边界、永不标点。
     */
    var seenBoundaryId by mutableStateOf<String?>(null)
        private set
    private var boundaryCaptured = false

    private val seenCursors = HashSet<String>()

    /** 当前已加载条目里属于未读的 id 集合（边界条目本身与它之后的都算已看）。 */
    fun unreadIds(): Set<String> {
        val boundary = seenBoundaryId ?: return emptySet()
        val ids = if (tab == NotificationTab.AtWeibo) {
            statuses.map { it.id }
        } else {
            items.map { it.id }
        }
        val idx = ids.indexOf(boundary)
        // 边界还没加载到：已加载的都比上次看到的更新，全是未读。
        return if (idx < 0) ids.toSet() else ids.subList(0, idx).toSet()
    }

    suspend fun loadInitial() {
        if (loaded || loading) return
        load(reset = true, showRefresh = false)
    }

    suspend fun refresh() {
        load(reset = true, showRefresh = true)
    }

    suspend fun loadMore() {
        if (loading || end) return
        val cursor = nextCursor ?: return
        if (!seenCursors.add(cursor)) {
            end = true
            return
        }
        load(reset = false, showRefresh = false, cursor = cursor)
    }

    suspend fun toggleStatusLike(index: Int, anchor: Rect? = null) {
        val current = statuses.getOrNull(index) ?: return
        val updated = App.toggleStatusLike(current, anchor) ?: return
        val realIdx = statuses.indexOfFirst { it.id == current.id }
        if (realIdx >= 0) {
            statuses[realIdx] = updated
        }
    }

    private suspend fun load(reset: Boolean, showRefresh: Boolean, cursor: String? = null) {
        if (loading) return
        // 抓边界必须赶在任何「标记已看」之前：本页的标记只会在列表加载完且成为当前页后
        // 由页面层触发（见 NotificationsScreen 里的标记效应），时机恒晚于首次 load 开始。
        if (!boundaryCaptured && tab != NotificationTab.SentComment) {
            boundaryCaptured = true
            seenBoundaryId = App.store.notifSeen(tab.name).takeIf { it.isNotBlank() }
        }
        loading = true
        if (reset && showRefresh) refreshing = true
        try {
            val page = App.repo.notifications(tab, cursor)
            if (reset) {
                statuses.clear()
                items.clear()
                seenCursors.clear()
                error = null
                end = false
            }
            moreError = null
            if (tab == NotificationTab.AtWeibo) {
                val known = statuses.mapTo(HashSet()) { it.id }
                page.statuses.forEach { if (known.add(it.id)) statuses.add(it) }
            } else {
                val known = items.mapTo(HashSet()) { it.id }
                page.notifications.forEach { if (known.add(it.id)) items.add(it) }
            }
            nextCursor = page.nextCursor
            if (page.nextCursor == null || (page.statuses.isEmpty() && page.notifications.isEmpty())) {
                end = true
            }
            loaded = true
            // 注意：这里不再顺手标记已看。pager 会预加载相邻分类，加载完 != 用户看过；
            // 标记已看改由页面层在「本类成为停稳的当前页且列表已加载」时触发。
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            val message = t.message ?: "加载失败"
            val emptyNow = if (tab == NotificationTab.AtWeibo) statuses.isEmpty() else items.isEmpty()
            if (emptyNow) error = message else moreError = message
        } finally {
            loading = false
            refreshing = false
        }
    }
}

@Composable
fun NotificationsScreen(
    nav: NavState,
    initialTab: NotificationTab = NotificationTab.AtWeibo,
) {
    val scope = rememberCoroutineScope()
    val tabs = remember { NotificationTab.entries }
    val initialPage = remember(initialTab, tabs) { tabs.indexOf(initialTab).coerceAtLeast(0) }
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { tabs.size })
    // 五类 state 与 listState 在 remember 时一次预建齐，组合与 draw 期只读不写：
    // 此前 getOrPut 在组合期（顶栏 scrollFraction 的 draw 期也调）写 SnapshotStateMap，
    // 写快照状态触发的失效与正在进行的组合/绘制相撞，是通知页闪退的嫌疑点之一。
    val states = remember { tabs.associateWith { NotificationTabState(it) } }
    val listStates = remember { tabs.associateWith { LazyListState() } }
    val backdrop = rememberLayerBackdrop()
    val liquidBackdrop = rememberKyantLayerBackdrop()
    val liquidGlass = App.settings.liquidGlass
    val blur = blurEffectsEnabled()
    val horizontalPadding = searchHorizontalPadding()
    var replyTarget by remember { mutableStateOf<NotificationItem?>(null) }

    fun stateFor(tab: NotificationTab): NotificationTabState = states.getValue(tab)

    fun listStateFor(tab: NotificationTab): LazyListState = listStates.getValue(tab)

    // 第一行照详情页 SmallTopAppBar 的中心行高（返回/刷新钮与详情页同高），第二行是页签横栏行高。
    val topBarHeight = pinnedHeight(TopAppBarDefaults.SmallTopAppBarCenterHeight, NotificationTabsRowHeight)

    Box(Modifier.fillMaxSize().background(pageContainerColor()).testTag("notifications_page")) {
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdropIf(blur, backdrop)
                .then(if (liquidGlass) Modifier.kyantLayerBackdrop(liquidBackdrop) else Modifier)
                .background(pageContainerColor()),
        ) {
            CompositionLocalProvider(LocalBackdrop provides if (blur) backdrop else null) {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 1,
                    modifier = Modifier.fillMaxSize(),
                ) { pageIndex ->
                    val tab = tabs[pageIndex]
                    val state = stateFor(tab)
                    val listState = listStateFor(tab)
                    val pullState = rememberPullToRefreshState()

                    SyncLikedStatuses(state.statuses)
                    LaunchedEffect(state) {
                        state.loadInitial()
                    }
                    // 标记已看的唯一时机：本类是 pager 停稳后的当前页、且列表已经加载出来。
                    // 预加载的相邻页（beyondViewportPageCount = 1）和滑动路过的页都不触发，
                    // 按「真正打开这一类、看到列表之后才消除」执行；消除走既有
                    // App.markNotificationTabSeen（本地已看记录 + 红点重算），不新增机制。
                    val isSettledCurrent = !pagerState.isScrollInProgress &&
                        pagerState.currentPage == pageIndex
                    val topId = if (tab == NotificationTab.AtWeibo) {
                        state.statuses.firstOrNull()?.id
                    } else {
                        state.items.firstOrNull()?.id
                    }
                    LaunchedEffect(isSettledCurrent, state.loaded, topId) {
                        if (isSettledCurrent && state.loaded && !topId.isNullOrBlank()) {
                            App.markNotificationTabSeen(tab, topId)
                        }
                    }
                    // 逐条未读集合（按上次看到的榜首做边界推导，见 NotificationTabState）。
                    val unreadIds = state.unreadIds()
                    LaunchedEffect(listState, state.statuses.size, state.items.size) {
                        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                            .collect { last ->
                                val count = if (tab == NotificationTab.AtWeibo) state.statuses.size else state.items.size
                                if (count > 0 && last >= count - 2 && !state.end && state.moreError == null) {
                                    state.loadMore()
                                }
                            }
                    }

                    PullToRefresh(
                        isRefreshing = state.refreshing,
                        onRefresh = { scope.launch { state.refresh() } },
                        modifier = Modifier.fillMaxSize().testTag("notifications_tab_${tab.name}"),
                        pullToRefreshState = pullState,
                        contentPadding = PaddingValues(top = topBarHeight),
                        refreshTexts = FullPageRefreshTexts,
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().scrollEndHaptic().overScrollVertical(),
                            contentPadding = PaddingValues(
                                start = 0.dp,
                                top = glassBarContentTop(topBarHeight, 8.dp),
                                end = 0.dp,
                                bottom = 16.dp + navBottomPadding(),
                            ),
                            verticalArrangement = Arrangement.spacedBy(0.dp),
                        ) {
                            val isEmpty = if (tab == NotificationTab.AtWeibo) {
                                state.statuses.isEmpty()
                            } else {
                                state.items.isEmpty()
                            }
                            if (isEmpty) {
                                item(key = "state") {
                                    when {
                                        state.refreshing || (!state.loaded && state.error == null) -> LoadingState()
                                        state.error != null -> ErrorState(state.error!!) {
                                            scope.launch { state.refresh() }
                                        }
                                        else -> EmptyState("暂时没有${tab.label}消息")
                                    }
                                }
                            }
                            if (tab == NotificationTab.AtWeibo) {
                                itemsIndexed(state.statuses, key = { _, status -> status.id }) { index, status ->
                                                                        // 未读的那条在卡片右上角叠一个红点（只叠加、不改 StatusCard 本身）。
                                    Box(Modifier.fillMaxWidth()) {
                                        StatusCard(
                                            status = status,
                                            onOpen = { nav.push(Route.Detail(status.id, status.mid)) },
                                            onOpenQuoted = { quoted ->
                                                nav.push(Route.Detail(quoted.id, quoted.mid))
                                            },
                                            onUser = { if (it.id.isNotBlank()) nav.push(Route.Profile(it.id)) },
                                            onImage = { pics, idx -> nav.push(Route.Images(pics, idx)) },
                                            onVideo = { nav.push(Route.Video(it.url, it.title, it.isLive, it.altUrl, it.oid)) },
                                            onLike = { anchor -> scope.launch { state.toggleStatusLike(index, anchor) } },
                                            onRepost = { App.requestRepost(status) },
                                            onComment = { nav.push(Route.Detail(status.id, status.mid)) },
                                        )
                                        if (status.id in unreadIds) {
                                            Box(
                                                Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(top = 10.dp, end = 12.dp)
                                                    .size(8.dp)
                                                    .background(
                                                        MiuixTheme.colorScheme.error,
                                                        CircleShape,
                                                    ),
                                            )
                                        }
                                    }
                                }
                            } else {
                                val canReply = tab == NotificationTab.AtComment || tab == NotificationTab.Comment
                                itemsIndexed(state.items, key = { index, item -> "${item.id}#$index" }) { _, item ->
                                    NotificationRow(
                                        item = item,
                                        unread = item.id in unreadIds,
                                        canReply = canReply &&
                                            PeacePolicy.isWritable() &&
                                            item.targetStatus?.id?.isNotBlank() == true &&
                                            item.commentId.isNotBlank(),
                                        onUser = { uid -> if (uid.isNotBlank()) nav.push(Route.Profile(uid)) },
                                        onOpenStatus = { status ->
                                            if (status.id.isNotBlank() && status.id != "0") {
                                                nav.push(Route.Detail(status.id, status.mid.ifBlank { status.id }))
                                            } else {
                                                App.toast("原微博不可查看")
                                            }
                                        },
                                        onReply = { replyTarget = item },
                                    )
                                }
                            }
                            if (!isEmpty) {
                                item(key = "footer") {
                                    when {
                                        state.loading && !state.refreshing -> LoadingState()
                                        state.moreError != null -> TextButton(
                                            text = "加载失败，点此重试",
                                            onClick = { scope.launch { state.loadMore() } },
                                        )
                                        state.end -> Text(
                                            "没有更多了",
                                            fontSize = 12.sp,
                                            color = MiuixTheme.colorScheme.onSurfaceSecondary,
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        CompositionLocalProvider(
            LocalBackdrop provides if (blur) backdrop else null,
            LocalLiquidBackdrop provides if (liquidGlass) liquidBackdrop else null,
        ) {
            PinnedBarDensity {
                val barDensity = LocalDensity.current
                val selectedIdx = pagerState.currentPage.coerceIn(0, tabs.lastIndex)
                val currentTab = tabs[selectedIdx]
                AppBarSurface(
                    modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                    containerColor = pageContainerColor(),
                    scrollFraction = {
                        val activeTab = tabs[pagerState.currentPage.coerceIn(0, tabs.lastIndex)]
                        twoRowListScrollAlpha(listStateFor(activeTab), barDensity)
                    },
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        // 手排双行栏没有 SmallTopAppBar 的自动避让，自己补状态栏高度，
                        // 否则第一行会压在时钟/电量上（超话页双行栏同款处理）。
                        Spacer(Modifier.height(WindowInsets.statusBars.asPaddingValues().calculateTopPadding()))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(TopAppBarDefaults.SmallTopAppBarCenterHeight)
                                .padding(horizontal = horizontalPadding),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BackIconButton { nav.pop() }
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "通知",
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 1,
                                fontSize = 20.sp,
                                fontWeight = FontWeight(550),
                                overflow = TextOverflow.Ellipsis,
                                softWrap = false,
                                modifier = Modifier.weight(1f),
                            )
                            GlassCircleIconButton(
                                icon = MiuixIcons.Refresh,
                                contentDescription = "刷新",
                                glassLabel = "notifications_refresh_circle",
                                onClick = { scope.launch { stateFor(currentTab).refresh() } },
                                modifier = Modifier.testTag("notifications_refresh"),
                            )
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(NotificationTabsRowHeight),
                            contentAlignment = Alignment.Center,
                        ) {
                            // 页签横栏照搜索发现页热搜分类横栏：全圆角胶囊 + 选中深灰药丸滑动指示，
                            // 高度 40、圆角 20，与 HotSearchSectionHeader 同一组数值；
                            // 自绘版（NotificationTabRow）每格还能挂逐类未读红点。
                            NotificationTabRow(
                                tabs = tabs,
                                selectedIndex = selectedIdx,
                                onTabSelected = { idx ->
                                    scope.launch {
                                        // 翻页动画被手势打断/页面销毁时会抛，吞掉不崩；
                                        // 非取消类异常记探针留证（通知-点赞闪退排查）。
                                        try {
                                            pagerState.animateScrollToPage(idx)
                                        } catch (e: CancellationException) {
                                            // 正常取消，静默。
                                        } catch (t: Throwable) {
                                            ProbeLog.appendText(
                                                "notif_pager",
                                                "animateScrollToPage($idx) failed: ${t.stackTraceToString()}",
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalPadding),
                            )
                        }
                    }
                }
            }
        }
    }

    replyTarget?.takeIf { PeacePolicy.isWritable() }?.let { target ->
        val status = target.targetStatus
        if (status != null && target.commentId.isNotBlank()) {
            ComposerBottomSheet(
                title = "回复 @${target.user?.name.orEmpty()}",
                hint = "写回复",
                submitText = "回复",
                draftKey = "reply:${target.commentId}",
                maxImages = 1,
                onDismiss = { replyTarget = null },
                onSubmit = { text, images, _ ->
                    try {
                        val picIds = images.map { App.repo.uploadImage(it) }
                        App.repo.replyComment(
                            id = status.id,
                            mid = status.mid.ifBlank { status.id },
                            cid = target.commentId,
                            text = text,
                            picIds = picIds,
                        )
                        App.toast("回复成功")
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
}

/**
 * 通知页页签横栏（自绘，替代 Miuix 的 TabRowWithContour）。
 *
 * 库的 TabRowWithContour 只收 List<String> 纯文本标签，格里放不下任何自定义内容，
 * 逐类未读红点无处可挂（首页 SegmentedTabRow 也是同因自绘）。这里照库的规格复刻观感：
 * 外层胶囊超椭圆底色 surface、外圆角 = 格圆角 20dp + 内边距 5dp = 25dp；选中药丸
 * surfaceContainer、圆角 20dp，位置以「格」为单位走 200ms 线性补间（与库内指示器同一条
 * 动画曲线）；格等宽平分、格间距 5dp；文字 14sp（= 库 body2），选中 Bold + onBackground、
 * 未选 Normal + onSurfaceVariantSummary。联动与原来一致：选中下标仍取 pager 的
 * currentPage（滑动 pager 时高亮跟随移动），点格仍走 onTabSelected 切页。
 *
 * 红点：该类未读（App.notifTabUnread[tab] == true，与底栏红点同一套本地推导）时在
 * 文字右侧亮一颗 8dp error 红点，与通知行、消息页入口同款；「发出」是自己发的评论，
 * 按既有口径不算未读、永不标点。某类被真正看过后 App.markNotificationTabSeen 会重算
 * notifTabUnread，这里的点随之熄灭，不另设消除逻辑。
 */
@Composable
private fun NotificationTabRow(
    tabs: List<NotificationTab>,
    selectedIndex: Int,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MiuixTheme.colorScheme
    // 首次组合直接落在当前选中格上（remember 初值），之后每次选中变化才滑动过去。
    val indicatorPosition = remember { Animatable(selectedIndex.toFloat()) }
    LaunchedEffect(selectedIndex) {
        indicatorPosition.animateTo(selectedIndex.toFloat(), tween(200, easing = LinearEasing))
    }
    BoxWithConstraints(
        modifier
            .height(40.dp)
            .squircleBackground(color = scheme.surface, cornerRadius = 25.dp)
            .padding(5.dp),
    ) {
        val spacing = 5.dp
        val tabWidth = if (tabs.isEmpty()) {
            0.dp
        } else {
            (maxWidth - spacing * (tabs.size - 1)) / tabs.size
        }
        // 选中药丸：尺寸恒为一格宽，随动画位置平移。
        Box(
            Modifier
                .offset(x = (tabWidth + spacing) * indicatorPosition.value)
                .width(tabWidth)
                .fillMaxHeight()
                .squircleBackground(color = scheme.surfaceContainer, cornerRadius = 20.dp),
        )
        Row(
            Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(spacing),
        ) {
            tabs.forEachIndexed { index, tab ->
                val selected = index == selectedIndex
                val unread = tab != NotificationTab.SentComment &&
                    App.notifTabUnread[tab] == true
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .selectable(
                            selected = selected,
                            role = Role.Tab,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onTabSelected(index) },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = tab.label,
                            color = if (selected) {
                                scheme.onBackground
                            } else {
                                scheme.onSurfaceVariantSummary
                            },
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (unread) {
                            Spacer(Modifier.width(4.dp))
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .background(scheme.error, CircleShape),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationRow(
    item: NotificationItem,
    canReply: Boolean,
    onUser: (String) -> Unit,
    onOpenStatus: (Status) -> Unit,
    onReply: () -> Unit,
    // 这条是不是没看过的（按榜首边界推导）：是就在时间右侧亮同款 8dp 红点。
    unread: Boolean = false,
) {
    val scheme = MiuixTheme.colorScheme
    val user = item.user
    val target = item.targetStatus
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                if (target != null) {
                    onOpenStatus(target)
                } else if (!user?.id.isNullOrBlank()) {
                    onUser(user!!.id)
                }
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Avatar(
                url = user?.avatar,
                size = 38.dp,
                verifiedKind = user?.verifiedKind ?: VerifiedKind.None,
                modifier = Modifier.clickable(enabled = !user?.id.isNullOrBlank()) {
                    onUser(user?.id.orEmpty())
                },
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = user?.name.orEmpty().ifBlank { "微博用户" },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    val membership = user?.membership ?: Membership.None
                    if (membership != Membership.None) {
                        Spacer(Modifier.width(4.dp))
                        MemberBadge(membership, compact = true, rank = user?.mbrank ?: 0)
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = formatWeiboTime(item.createdAt),
                        fontSize = 11.sp,
                        color = scheme.onSurfaceSecondary,
                    )
                    if (unread) {
                        Spacer(Modifier.width(6.dp))
                        Box(
                            Modifier
                                .size(8.dp)
                                .background(scheme.error, CircleShape),
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = item.actionLabel,
                    fontSize = 12.sp,
                    color = scheme.onSurfaceSecondary,
                )
                if (item.textHtml.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    WeiboText(
                        html = item.textHtml,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                    )
                }
                if (item.replyTextHtml.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(scheme.surfaceContainer)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        val prefix = if (item.replyUserName.isNotBlank()) {
                            "@${item.replyUserName}："
                        } else {
                            "我的评论："
                        }
                        Text(
                            text = prefix,
                            fontSize = 12.sp,
                            color = scheme.primary,
                        )
                        Spacer(Modifier.height(2.dp))
                        WeiboText(
                            html = item.replyTextHtml,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            maxLines = 3,
                        )
                    }
                }
                if (target != null) {
                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(scheme.surfaceContainer)
                            .clickable { onOpenStatus(target) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        val owner = target.user?.name.orEmpty()
                        if (owner.isNotBlank()) {
                            Text(
                                text = "@$owner",
                                fontSize = 12.sp,
                                color = scheme.primary,
                            )
                            Spacer(Modifier.height(2.dp))
                        }
                        if (target.textHtml.isNotBlank()) {
                            WeiboText(
                                html = target.textHtml,
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                maxLines = 3,
                            )
                        }
                    }
                }
                if (canReply) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Text(
                            text = "回复",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = scheme.onSurface,
                            modifier = Modifier
                                .clip(RoundedCornerShape(11.dp))
                                .background(
                                    scheme.onSurface.copy(
                                        alpha = if (scheme.background.luminance() < 0.5f) 0.16f else 0.08f,
                                    ),
                                )
                                .clickable(onClick = onReply)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
        HorizontalDivider(
            color = scheme.dividerLine.copy(alpha = 0.6f),
            thickness = 0.6.dp,
        )
    }
}
