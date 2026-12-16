package com.mibo.app.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mibo.app.App
import com.mibo.app.peace.PeacePolicy
import com.mibo.app.data.ApiException
import com.mibo.app.data.FeedPage
import com.mibo.app.data.SuperTopicInfo
import com.mibo.app.data.SuperTopicPage
import com.mibo.app.data.SuperTopicTab
import com.mibo.app.data.defaultSuperTopicTabs
import com.mibo.app.data.superTopicId
import com.mibo.app.ui.NavState
import com.mibo.app.ui.PinnedBarDensity
import com.mibo.app.ui.Route
import com.mibo.app.ui.blurEffectsEnabled
import com.mibo.app.ui.components.Avatar
import com.mibo.app.ui.components.BackIconButton
import com.mibo.app.ui.components.EmptyState
import com.mibo.app.ui.components.ErrorState
import com.mibo.app.ui.components.FullPageRefreshTexts
import com.mibo.app.ui.components.LoadingState
import com.mibo.app.ui.components.StatusCard
import com.mibo.app.ui.components.navBottomPadding
import com.mibo.app.ui.layerBackdropIf
import com.mibo.app.ui.twoRowListScrollAlpha
import com.mibo.app.ui.pageContainerColor
import com.mibo.app.ui.pinnedHeight
import com.mibo.app.ui.AppBarSurface
import com.mibo.app.ui.LocalBackdrop
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.kyant.backdrop.backdrops.layerBackdrop as kyantLayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop as rememberKyantLayerBackdrop
import com.mibo.app.ui.LocalLiquidBackdrop

/** Keeps the existing feed's request serialization, refresh and duplicate filtering. */
class SuperTopicStore(
    containerId: String,
    val readOnly: Boolean = false,
    loader: suspend (String?) -> SuperTopicPage,
) {
    var info by mutableStateOf<SuperTopicInfo?>(null)
        private set
    var tabs by mutableStateOf<List<SuperTopicTab>>(emptyList())
        private set
    var lastRequestWasRefresh = true
        private set
    private val cursors = HashSet<String>()
    val feed = FeedStore(containerId, readOnly = readOnly) { cursor, _ ->
        lastRequestWasRefresh = cursor == null
        val page = loader(cursor)
        if (cursor == null) cursors.clear() else cursors.add(cursor)
        if (page.nextCursor != null && page.nextCursor in cursors) {
            throw ApiException("超话分页游标重复，请刷新或网页查看")
        }
        info = page.info
        if (page.tabs.isNotEmpty()) tabs = page.tabs
        FeedPage(page.items, page.nextCursor)
    }
}

@Composable
fun SuperTopicScreen(nav: NavState, containerId: String, fallbackUrl: String) {
    val baseId = remember(containerId) { superTopicId(containerId) ?: containerId }
    val scope = rememberCoroutineScope()
    var tabs by remember(baseId) { mutableStateOf(defaultSuperTopicTabs(baseId)) }
    val stores = remember(baseId) { mutableStateMapOf<String, SuperTopicStore>() }
    val listStates = remember(baseId) { mutableStateMapOf<String, LazyListState>() }

    fun storeFor(tab: SuperTopicTab): SuperTopicStore =
        stores.getOrPut(tab.containerId) {
            SuperTopicStore(tab.containerId, readOnly = App.repo.guest) { cursor ->
                App.repo.superTopicTab(baseId, tab.containerId, cursor)
            }
        }

    fun listStateFor(tab: SuperTopicTab): LazyListState =
        listStates.getOrPut(tab.containerId) { LazyListState() }

    val defaultTab = tabs.first()
    val defaultStore = storeFor(defaultTab)
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabs.size })
    val backdrop = rememberLayerBackdrop()
    val liquidBackdrop = rememberKyantLayerBackdrop()
    val liquidGlass = App.settings.liquidGlass
    val blur = blurEffectsEnabled()
    val density = LocalDensity.current
    val horizontalPadding = searchHorizontalPadding()
    var checkinBusy by remember(baseId) { mutableStateOf(false) }
    var followBusy by remember(baseId) { mutableStateOf(false) }
    // 签到 / 关注状态读统一 store（与列表页共享），version 变化触发重组；
    // store 还不知道签到时回退旧本地记录。写操作成功后 Repo 回写 store。
    val topicStore = App.superTopicStore
    val storeVersion = topicStore.version
    val checkedInToday = topicStore.isCheckedIn(baseId) ||
        App.repo.superTopicCheckedInToday(baseId)
    val followed = topicStore.followed(baseId)

    // 进详情页探活一次 extend，把真实签到 / 关注状态同步进 store。
    LaunchedEffect(baseId) {
        if (!App.repo.guest) {
            runCatching { App.repo.superTopicExtendState(baseId) }
        }
    }

    val fallbackTopHeight = pinnedHeight(TwoRowFirstRowHeight, TwoRowSecondRowHeight)
    var barHeightPx by remember { mutableIntStateOf(0) }
    val topBarHeight = if (barHeightPx > 0) {
        with(density) { barHeightPx.toDp() }
    } else {
        fallbackTopHeight
    }

    LaunchedEffect(defaultStore.tabs) {
        if (defaultStore.tabs.isNotEmpty()) {
            tabs = defaultStore.tabs
        }
    }

    val headerInfo = defaultStore.info ?: stores.values.firstNotNullOfOrNull { it.info }
    val title = headerInfo?.title ?: "超话"

    // 浏览记录：超话信息加载出来后记一笔，供话题页「浏览过的超话」展示。
    LaunchedEffect(headerInfo?.containerId, headerInfo?.title) {
        val info = headerInfo ?: return@LaunchedEffect
        if (info.title.isNotBlank()) {
            App.settings.recordSuperTopicVisit(info.containerId, info.title, info.avatar)
        }
    }

    Box(Modifier.fillMaxSize().background(pageContainerColor()).testTag("supertopic_page")) {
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
                    val store = storeFor(tab)
                    val feed = store.feed
                    val listState = listStateFor(tab)
                    val pullState = rememberPullToRefreshState()

                    SyncDeletedStatuses(feed)
                    LaunchedEffect(store) {
                        if (!feed.loaded) feed.loadInitial()
                    }
                    LaunchedEffect(listState, feed, feed.items.size) {
                        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                            .collect { last ->
                                if (feed.items.isNotEmpty() && last >= feed.items.size - 1 && feed.error == null) {
                                    feed.loadMore()
                                }
                            }
                    }
                    LaunchedEffect(feed.generation) {
                        if (feed.loaded) listState.scrollToItem(0)
                    }

                    PullToRefresh(
                        isRefreshing = feed.refreshing,
                        onRefresh = { scope.launch { feed.refresh() } },
                        modifier = Modifier.fillMaxSize().testTag("supertopic_tab_${tab.id}"),
                        pullToRefreshState = pullState,
                        contentPadding = PaddingValues(top = topBarHeight),
                        refreshTexts = FullPageRefreshTexts,
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().scrollEndHaptic().overScrollVertical(),
                            contentPadding = PaddingValues(
                                start = 0.dp,
                                top = topBarHeight + 8.dp,
                                end = 0.dp,
                                bottom = 12.dp + navBottomPadding(),
                            ),
                            verticalArrangement = Arrangement.spacedBy(0.dp),
                        ) {
                            if (pageIndex == 0) {
                                item(key = "header") {
                                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                        (store.info ?: headerInfo)?.let { info ->
                                            Row {
                                                Avatar(info.avatar, 56.dp)
                                                Spacer(Modifier.width(12.dp))
                                                Column {
                                                    Text(info.title, fontSize = 20.sp)
                                                    Spacer(Modifier.height(4.dp))
                                                    val counts = listOf(
                                                        info.readCount.takeIf { it.isNotBlank() }?.let { "阅读 $it" },
                                                        info.postCount.takeIf { it.isNotBlank() }?.let { "帖子 $it" },
                                                        info.fanCount.takeIf { it.isNotBlank() }?.let { "粉丝 $it" },
                                                    ).filterNotNull().joinToString(" · ")
                                                    if (counts.isNotBlank()) Text(counts, fontSize = 12.sp)
                                                }
                                                if (!App.repo.guest) {
                                                    Spacer(Modifier.weight(1f))
                                                    TextButton(
                                                        text = when {
                                                            followBusy -> "处理中…"
                                                            followed == true -> "已关注"
                                                            followed == false -> "关注"
                                                            else -> "关注"
                                                        },
                                                        enabled = !followBusy,
                                                        onClick = {
                                                            followBusy = true
                                                            scope.launch {
                                                                try {
                                                                    App.repo.setSuperTopicFollowing(
                                                                        baseId,
                                                                        followed != true,
                                                                    )
                                                                } catch (e: CancellationException) {
                                                                    throw e
                                                                } catch (e: Exception) {
                                                                    App.toast(e.message ?: "操作失败")
                                                                } finally {
                                                                    followBusy = false
                                                                }
                                                            }
                                                        },
                                                        modifier = Modifier.testTag("supertopic_follow"),
                                                    )
                                                    if (PeacePolicy.isWritable()) TextButton(
                                                        text = when {
                                                            checkinBusy -> "签到中…"
                                                            checkedInToday -> "已签到"
                                                            else -> "签到"
                                                        },
                                                        enabled = !checkinBusy && !checkedInToday,
                                                        onClick = {
                                                            checkinBusy = true
                                                            scope.launch {
                                                                try {
                                                                    // 成功后 Repo 回写 store，按钮随 version 刷新。
                                                                    val result = App.repo.superTopicCheckin(baseId)
                                                                    App.toast(result.message)
                                                                } catch (e: CancellationException) {
                                                                    throw e
                                                                } catch (e: Exception) {
                                                                    App.toast(e.message ?: "签到失败")
                                                                } finally {
                                                                    checkinBusy = false
                                                                }
                                                            }
                                                        },
                                                        modifier = Modifier.testTag("supertopic_checkin"),
                                                    )
                                                }
                                            }
                                            if (info.description.isNotBlank()) {
                                                Spacer(Modifier.height(10.dp))
                                                Text(info.description, fontSize = 14.sp)
                                            }
                                            Spacer(Modifier.height(8.dp))
                                        }
                                        if (feed.error?.contains("登录") == true) {
                                            TextButton(text = "前往登录", onClick = { nav.push(Route.SmsLogin()) })
                                        }
                                    }
                                }
                            }
                            if (feed.items.isEmpty()) {
                                item(key = "state") {
                                    when {
                                        feed.refreshing || (!feed.loaded && feed.error == null) -> LoadingState()
                                        feed.error != null -> Column {
                                            ErrorState(feed.error!!) {
                                                scope.launch { feed.refresh() }
                                            }
                                            if (pageIndex != 0 && feed.error?.contains("登录") == true) {
                                                TextButton(text = "前往登录", onClick = { nav.push(Route.SmsLogin()) })
                                            }
                                        }
                                        else -> EmptyState("这个分类暂时没有内容")
                                    }
                                }
                            }
                            itemsIndexed(feed.items, key = { _, status -> "${tab.containerId}-${status.id}" }) { index, status ->
                                                                StatusCard(
                                    status = status,
                                    actionsEnabled = !feed.readOnly,
                                    onOpen = { nav.push(Route.Detail(status.id, status.mid, feed.readOnly)) },
                                    onOpenQuoted = { quoted ->
                                        nav.push(Route.Detail(quoted.id, quoted.mid, feed.readOnly))
                                    },
                                    onUser = { if (it.id.isNotBlank()) nav.push(Route.Profile(it.id)) },
                                    onImage = { pics, idx -> nav.push(Route.Images(pics, idx)) },
                                    onVideo = { nav.push(Route.Video(it.url, it.title, it.isLive, it.altUrl, it.oid)) },
                                    onLike = { anchor -> scope.launch { feed.like(index, anchor) } },
                                    onRepost = { App.requestRepost(status) },
                                    onComment = { nav.push(Route.Detail(status.id, status.mid, feed.readOnly)) },
                                )
                            }
                            if (feed.items.isNotEmpty()) {
                                item(key = "pagination") {
                                    when {
                                        feed.loading || feed.refreshing -> LoadingState()
                                        feed.error != null -> ErrorState(feed.error!!) {
                                            scope.launch {
                                                if (store.lastRequestWasRefresh) feed.refresh() else feed.loadMore()
                                            }
                                        }
                                        feed.end || feed.sinceId == null -> EmptyState("已到最后一页")
                                        else -> TextButton(
                                            text = "加载更多",
                                            onClick = { scope.launch { feed.loadMore() } },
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
                val selectedIdx = pagerState.currentPage.coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
                // Miuix 没有 SearchFilterTopAppBar：双行栏改为 AppBarSurface 里手排两行，
                // 第二行 = 分类菜单按钮（锚点）+ 药丸 chips 标签行（菜单里仍带图标）。
                AppBarSurface(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .onSizeChanged { barHeightPx = it.height },
                    containerColor = pageContainerColor(),
                    scrollFraction = {
                        val activeTab = tabs[pagerState.currentPage.coerceIn(0, (tabs.size - 1).coerceAtLeast(0))]
                        twoRowListScrollAlpha(listStateFor(activeTab), barDensity, contentGap = 8.dp)
                    },
                ) {
                    Column {
                        // 手排双行栏没有 SmallTopAppBar 的自动避让，自己补状态栏高度，
                        // 否则第一行会压在时钟/电量上（Shell 的双行栏同款处理）。
                        Spacer(Modifier.height(WindowInsets.statusBars.asPaddingValues().calculateTopPadding()))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(TwoRowFirstRowHeight)
                                .padding(horizontal = horizontalPadding),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BackIconButton { nav.pop() }
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = title,
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 1,
                                fontSize = 20.sp,
                                fontWeight = FontWeight(550),
                                overflow = TextOverflow.Ellipsis,
                                softWrap = false,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(TwoRowSecondRowHeight)
                                .padding(horizontal = horizontalPadding),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // 分类标签：药丸 chips（选中填充主题色淡底+同色字与边，未选深底浅边），
                            // 横向可滚，选中项自动滚进视野。不再用 Miuix TabRow 的分段胶囊。
                            val tabRowState = rememberLazyListState()
                            LaunchedEffect(selectedIdx) {
                                if (tabs.isNotEmpty()) tabRowState.animateScrollToItem(selectedIdx)
                            }
                            LazyRow(
                                state = tabRowState,
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                itemsIndexed(tabs, key = { _, tab -> tab.containerId }) { idx, tab ->
                                    val selected = idx == selectedIdx
                                    val scheme = MiuixTheme.colorScheme
                                    Box(
                                        modifier = Modifier
                                            .height(34.dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(
                                                if (selected) {
                                                    scheme.primary.copy(alpha = 0.25f)
                                                } else {
                                                    scheme.surfaceContainerHigh
                                                },
                                            )
                                            .border(
                                                1.dp,
                                                if (selected) {
                                                    scheme.primary.copy(alpha = 0.5f)
                                                } else {
                                                    scheme.onSurface.copy(alpha = 0.22f)
                                                },
                                                RoundedCornerShape(50),
                                            )
                                            .clickable {
                                                scope.launch { pagerState.animateScrollToPage(idx) }
                                            }
                                            .padding(horizontal = 16.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            tab.label,
                                            fontSize = 14.sp,
                                            maxLines = 1,
                                            color = if (selected) scheme.primary else scheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
