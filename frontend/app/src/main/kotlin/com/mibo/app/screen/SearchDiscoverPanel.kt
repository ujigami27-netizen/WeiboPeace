@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.mibo.app.screen

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mibo.app.App
import com.mibo.app.data.HotBoard
import com.mibo.app.data.HotItem
import com.mibo.app.data.formatRelativeMillis
import com.mibo.app.data.Membership
import com.mibo.app.data.SearchSuggestEntry
import com.mibo.app.data.User
import com.mibo.app.data.buildSearchSuggestEntries
import com.mibo.app.ui.components.Avatar
import com.mibo.app.ui.components.EmptyState
import com.mibo.app.ui.components.ErrorState
import com.mibo.app.ui.components.LoadingState
import com.mibo.app.ui.components.MemberBadge
import com.mibo.app.ui.components.fmtCount
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.Close
import top.yukonga.miuix.kmp.icon.extended.Delete
import top.yukonga.miuix.kmp.icon.extended.Search
import top.yukonga.miuix.kmp.glass.GlassMotion
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Stable
class SearchDiscoverState {
    /** 热搜榜固定全部显示，按声明顺序。 */
    val boards: List<HotBoard>
        get() = HotBoard.entries

    /** 用户点过的榜，单独存一个可空的「心愿」。 */
    private var pickedBoard by mutableStateOf<HotBoard?>(null)

    /** 当前显示的榜。 */
    val hotBoard: HotBoard?
        get() = pickedBoard?.takeIf { it in boards } ?: boards.firstOrNull()

    /** 每个榜各存一份，来回切不用重拉。 */
    private val hotBoards = mutableStateMapOf<HotBoard, List<HotItem>>()

    val hot: List<HotItem> get() = hotBoard?.let { hotBoards[it] }.orEmpty()

    var hotLoading by mutableStateOf(false)
        private set
    var hotError by mutableStateOf<String?>(null)
        private set
    var suggestions by mutableStateOf<List<SearchSuggestEntry>>(emptyList())
        internal set
    var editingHistoryItem by mutableStateOf<String?>(null)

    /**
     * 正在拉的榜，以及这一轮的凭据：切榜之后先回来的旧请求不能改新榜的状态。
     * 按榜记而不是一个全局标志——旧榜还在路上时切到新榜，新榜照样要拉。
     */
    private val inflightBoards = HashSet<HotBoard>()
    private var hotToken = 0

    fun selectHotBoard(board: HotBoard) {
        if (board == pickedBoard) return
        pickedBoard = board
        hotError = null
    }

    fun clearEditing() {
        editingHistoryItem = null
    }

    suspend fun loadHot(force: Boolean = false) {
        val board = hotBoard ?: return
        if (!force && board in inflightBoards) return
        val token = ++hotToken
        inflightBoards += board
        hotLoading = true
        hotError = null
        try {
            hotBoards[board] = App.repo.hot(board, force)
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            if (token == hotToken) hotError = t.message ?: "热搜加载失败"
        } finally {
            inflightBoards -= board
            if (token == hotToken) hotLoading = false
        }
    }

    suspend fun ensureHotLoaded() {
        val board = hotBoard ?: return
        if (hotBoards[board] == null && board !in inflightBoards) {
            loadHot(force = false)
        }
    }
}

@Composable
fun rememberSearchDiscoverState(): SearchDiscoverState = remember { SearchDiscoverState() }

@Composable
fun BindSearchSuggestionsEffect(
    state: SearchDiscoverState,
    query: String,
    active: Boolean,
    submitted: String = "",
) {
    LaunchedEffect(state, query, active, submitted) {
        val keyword = query.trim()
        if (!active || keyword.isBlank() || keyword == submitted) {
            state.suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(250)
        state.suggestions = try {
            val result = App.repo.suggestResult(keyword)
            buildSearchSuggestEntries(result.keywords, result.users)
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
            emptyList()
        }
    }
}

fun Modifier.dismissHistoryEditingOnTap(state: SearchDiscoverState): Modifier =
    this.pointerInput(state) {
        detectTapGestures(
            onTap = {
                if (state.editingHistoryItem != null) {
                    state.clearEditing()
                }
            },
        )
    }

fun LazyListScope.searchDiscoverItems(
    state: SearchDiscoverState,
    suggesting: Boolean,
    history: List<String>,
    onSelectKeyword: (String) -> Unit,
    onRetryHot: () -> Unit,
    onSelectUser: (User) -> Unit = { onSelectKeyword(it.name) },
    hideHotSearch: Boolean = false,
) {
    if (suggesting) {
        itemsIndexed(
            state.suggestions,
            key = { index, entry ->
                when (entry) {
                    is SearchSuggestEntry.Keyword -> "kw_${index}_${entry.term}"
                    is SearchSuggestEntry.Account -> "user_${entry.user.id}"
                }
            },
        ) { _, entry ->
            when (entry) {
                is SearchSuggestEntry.Keyword -> SuggestionRow(entry.term) {
                    state.clearEditing()
                    onSelectKeyword(entry.term)
                }
                is SearchSuggestEntry.Account -> SuggestedUserRow(entry.user) {
                    state.clearEditing()
                    onSelectUser(entry.user)
                }
            }
        }
        return
    }
    if (history.isNotEmpty()) {
        item(key = "search_history_panel") {
            MiboSearchHistoryPanel(
                items = history,
                editingItem = state.editingHistoryItem,
                onItemClick = { keyword -> onSelectKeyword(keyword) },
                onStartEditing = { keyword -> state.editingHistoryItem = keyword },
                onCancelEditing = { state.clearEditing() },
                onRemoveItem = { keyword ->
                    if (state.editingHistoryItem == keyword) state.clearEditing()
                    App.settings.removeSearchHistory(keyword)
                },
                onDeleteAllClick = {
                    state.clearEditing()
                    App.settings.clearSearchHistory()
                },
                title = "搜索历史",
                deleteIconDescription = "清空搜索历史",
            )
        }
    }
    // 「搜索隐藏热搜」打开时整个热搜区（分段栏 + 榜单）不进列表，
    // 头部的 ensureHotLoaded 也随之不组合，隐藏即不拉。
    if (hideHotSearch || state.boards.isEmpty()) return
    item(key = "hot_search_header") {
        HotSearchSectionHeader(state)
    }
    if (state.hot.isEmpty()) {
        item(key = "hot_search_state") {
            val horizontalPadding = searchHorizontalPadding()
            Box(Modifier.padding(horizontal = horizontalPadding)) {
                when {
                    state.hotLoading -> LoadingState()
                    state.hotError != null -> ErrorState(state.hotError!!, onRetry = onRetryHot)
                    else -> EmptyState("这个榜单暂时没有内容")
                }
            }
        }
    } else {
        items(state.hot, key = { state.hotBoard?.name + it.rank.toString() + it.title }) { item ->
            HotSearchRow(item) {
                state.clearEditing()
                onSelectKeyword(item.title)
            }
        }
    }
}

/**
 * 热搜区块头部：勾了多个榜时显示迷你标签栏（COUI `SegmentButton.Tiny` 那一档）；
 * 只勾一个榜时没有可切的东西，在标签栏位置显示「`<榜单名>`热搜」小标题，样式同「搜索历史」。
 *
 * 标签里切的是 [HotBoard]：只换热搜容器的 `filter_type`，列表整块重来，不续看。
 */
@Composable
private fun HotSearchSectionHeader(state: SearchDiscoverState) {
    val boards = state.boards
    val current = state.hotBoard ?: return
    // 标签栏自己在这里补一次取数：切榜时这个 item 一定在组合里（标签就在它身上），
    // 点开搜索面板的那次加载由外面负责，两处都走 ensureHotLoaded，重复调用是空操作。
    LaunchedEffect(current) { state.ensureHotLoaded() }
    val horizontalPadding = searchHorizontalPadding()
    // 只勾了一个榜时没有可切的东西，在原本标签栏位置改用和「搜索历史」同款的小标题。
    if (boards.size == 1) {
        Text(
            text = current.singleTitle,
            color = SearchHistoryDefaults.colors().titleColor,
            style = SearchHistoryDefaults.titleTextStyle(),
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = horizontalPadding,
                    vertical = SearchHistoryDefaults.TitleMarginVertical,
                ),
        )
        return
    }
    TabRowWithContour(
        tabs = boards.map { it.label },
        selectedTabIndex = boards.indexOf(current).coerceAtLeast(0),
        onTabSelected = { index -> state.selectHotBoard(boards[index]) },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = 8.dp),
        // 按用户要求改成图二式全圆角胶囊分段条：高度 40、圆角拉满（选中白丸在灰轨里滑动）。
        height = 40.dp,
        cornerRadius = 20.dp,
    )
}

@Composable
fun HotSearchRow(
    item: HotItem,
    horizontalPadding: androidx.compose.ui.unit.Dp = searchHorizontalPadding(),
    onClick: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            // hotgov 置顶条不占排名：排名格留空对齐，标题旁的 label 说明身份。
            if (item.pinned) "" else item.rank.toString(),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (item.rank <= 3) scheme.primary else scheme.onSurfaceSecondary,
            modifier = Modifier.width(28.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                item.title,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // ajax 榜单才有上榜时刻；容器源回落的条目 onboardAt 为 0，不显示这行。
            if (item.onboardAt > 0L) {
                Text(
                    "${formatRelativeMillis(item.onboardAt)}上榜",
                    fontSize = 10.sp,
                    color = scheme.onSurfaceSecondary,
                )
            }
        }
        if (item.heat.isNotBlank()) {
            Text(
                item.heat,
                fontSize = 12.sp,
                color = scheme.onSurfaceSecondary,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        if (item.label.isNotBlank()) {
            Text(
                item.label,
                fontSize = 10.sp,
                color = scheme.onSurfaceSecondary,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

@Composable
fun SuggestionRow(
    term: String,
    horizontalPadding: androidx.compose.ui.unit.Dp = searchHorizontalPadding(),
    onClick: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            MiuixIcons.Search,
            null,
            Modifier.size(16.dp),
            tint = scheme.onSurfaceSecondary,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            term,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 搜索联想第 5–7 位的推荐大V/官方号行：头像+认证标、昵称、会员标与粉丝数，点击直达主页。 */
@Composable
private fun SuggestedUserRow(
    user: User,
    horizontalPadding: Dp = searchHorizontalPadding(),
    onClick: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(user.avatar, 28.dp, verifiedKind = user.verifiedKind)
        Spacer(Modifier.width(10.dp))
        Text(
            text = user.name,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (user.membership != Membership.None) {
            Spacer(Modifier.width(5.dp))
            MemberBadge(user.membership, compact = true, rank = user.mbrank)
        }
        if (user.followers > 0) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = "粉丝: ${fmtCount(user.followers)}",
                fontSize = 12.sp,
                color = scheme.onSurfaceSecondary,
                maxLines = 1,
            )
        }
    }
}

private val SearchInEase = CubicBezierEasing(0.42f, 0f, 1f, 1f)

private data class SearchHistoryColors(
    val titleColor: Color,
    val deleteIconColor: Color,
)

/**
 * 搜索历史区的尺寸/颜色常量（替代 COUI 的 SearchHistoryViewDefaults，Miuix 无对应件）。
 * 数值按原组件的视觉规格近似：标题 16sp Medium、chip 高 32dp、单行横滑。
 */
private object SearchHistoryDefaults {
    val TitleMarginVertical = 8.dp
    val PaddingTop = 8.dp
    val PaddingBottom = 8.dp
    val DeleteIconSize = 20.dp
    val DeleteIconEndMargin = 4.dp
    val FlowMarginTop = 6.dp
    val FlowItemSpacing = 8.dp
    val ChipHeight = 32.dp

    fun titleTextStyle(): TextStyle = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium)

    @Composable
    fun colors(): SearchHistoryColors = SearchHistoryColors(
        titleColor = MiuixTheme.colorScheme.onSurface,
        deleteIconColor = MiuixTheme.colorScheme.onSurfaceSecondary,
    )
}

private val HistoryEase = CubicBezierEasing(0.3f, 0f, 0.1f, 1f)
private val HistoryPressSpring = GlassMotion.pressDown<Float>()
private val HistoryChipPressedLight = Color(0x1F000000)
private val HistoryChipPressedDark = Color(0x33FFFFFF)

private fun Density.historyChipPressScale(size: Size): Float {
    val area = size.width.toDp().value * size.height.toDp().value
    val minArea = 48f * 48f
    val maxArea = 328f * 220f
    return when {
        area <= minArea -> 0.92f
        area >= maxArea -> 0.98f
        else -> {
            val t = SearchInEase.transform((area - minArea) / (maxArea - minArea))
            0.92f + (0.98f - 0.92f) * t
        }
    }
}

@Composable
fun MiboSearchHistoryPanel(
    items: List<String>,
    editingItem: String?,
    onItemClick: (String) -> Unit,
    onStartEditing: (String) -> Unit,
    onCancelEditing: () -> Unit,
    onRemoveItem: (String) -> Unit,
    onDeleteAllClick: () -> Unit,
    title: String,
    deleteIconDescription: String,
) {
    val scope = rememberCoroutineScope()
    val viewAlpha = remember { Animatable(1f) }
    var clearingAll by remember { mutableStateOf(false) }
    val colors = SearchHistoryDefaults.colors()
    val anyEditing = editingItem != null

    LaunchedEffect(items.isEmpty()) {
        if (items.isNotEmpty() && !clearingAll && viewAlpha.value < 1f) {
            viewAlpha.snapTo(1f)
        }
    }

    val horizontalPadding = searchHorizontalPadding()

    Column(
        modifier = Modifier
            .graphicsLayer { alpha = viewAlpha.value }
            .padding(
                top = SearchHistoryDefaults.PaddingTop,
                bottom = SearchHistoryDefaults.PaddingBottom,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = horizontalPadding,
                    vertical = SearchHistoryDefaults.TitleMarginVertical,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                color = colors.titleColor,
                style = SearchHistoryDefaults.titleTextStyle(),
            )
            Box(
                modifier = Modifier
                    .padding(end = SearchHistoryDefaults.DeleteIconEndMargin)
                    .size(SearchHistoryDefaults.DeleteIconSize)
                    .clickable(enabled = !clearingAll) {
                        clearingAll = true
                        onCancelEditing()
                        scope.launch {
                            viewAlpha.animateTo(
                                targetValue = 0f,
                                animationSpec = tween(durationMillis = 300, easing = HistoryEase),
                            )
                            onDeleteAllClick()
                            clearingAll = false
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MiuixIcons.Delete,
                    contentDescription = deleteIconDescription,
                    modifier = Modifier.size(SearchHistoryDefaults.DeleteIconSize),
                    tint = colors.deleteIconColor,
                )
            }
        }

        // 单行横滑（同 muju 搜索历史）：不再多行折叠，也没有展开/收起钮。
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = SearchHistoryDefaults.FlowMarginTop),
            horizontalArrangement = Arrangement.spacedBy(SearchHistoryDefaults.FlowItemSpacing),
            contentPadding = PaddingValues(horizontal = horizontalPadding),
        ) {
            items(items, key = { it }) { item ->
                SearchHistoryChip(
                    item = item,
                    isEditing = editingItem == item,
                    anyEditing = anyEditing,
                    onClick = { onItemClick(item) },
                    onStartEditing = { onStartEditing(item) },
                    onCancelEditing = onCancelEditing,
                    onCommitRemove = { onRemoveItem(item) },
                )
            }
        }
    }
}

@Composable
private fun SearchHistoryChip(
    item: String,
    isEditing: Boolean,
    anyEditing: Boolean,
    onClick: () -> Unit,
    onStartEditing: () -> Unit,
    onCancelEditing: () -> Unit,
    onCommitRemove: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
    val containerColor = MiuixTheme.colorScheme.surfaceContainer
    val contentColor = MiuixTheme.colorScheme.onSurface

    var removing by remember(item) { mutableStateOf(false) }
    var committed by remember(item) { mutableStateOf(false) }
    val latestRemoving by rememberUpdatedState(removing)
    val latestCommitted by rememberUpdatedState(committed)
    val latestCommit by rememberUpdatedState(onCommitRemove)

    val removeProgress = remember(item) { Animatable(1f) }
    LaunchedEffect(removing) {
        if (removing) {
            removeProgress.animateTo(0f, tween(durationMillis = 250, easing = HistoryEase))
            committed = true
            latestCommit()
        }
    }
    DisposableEffect(item) {
        onDispose {
            if (latestRemoving && !latestCommitted) {
                latestCommit()
            }
        }
    }

    val reveal by animateFloatAsState(
        targetValue = if (isEditing) 1f else 0f,
        animationSpec = tween(durationMillis = 280, easing = HistoryEase),
        label = "historyChipDeleteReveal",
    )

    val interactionSource = remember { MutableInteractionSource() }
    val dismissInteractionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scaleProgress by animateFloatAsState(
        targetValue = if (!removing && isPressed) 1f else 0f,
        animationSpec = HistoryPressSpring,
        label = "historyChipPressScale",
    )
    val tintProgress = remember { Animatable(0f) }
    LaunchedEffect(removing, isPressed) {
        if (!removing && isPressed) {
            tintProgress.animateTo(1f, HistoryPressSpring)
        } else if (removing) {
            tintProgress.snapTo(0f)
        } else if (tintProgress.value > 0f) {
            tintProgress.animateTo(0f, HistoryPressSpring)
        }
    }

    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val pressTint = if (dark) HistoryChipPressedDark else HistoryChipPressedLight
    val fillColor = if (tintProgress.value > 0f) {
        pressTint.copy(alpha = pressTint.alpha * tintProgress.value).compositeOver(containerColor)
    } else {
        containerColor
    }

    val shape = remember { RoundedCornerShape(50) }
    var chipSize by remember { mutableStateOf(Size.Zero) }
    val pressEndRatio = remember(chipSize, density) {
        if (chipSize == Size.Zero) 0.94f else with(density) { historyChipPressScale(chipSize) }
    }

    val startPadding = insideMargin.calculateStartPadding(layoutDirection)
    val endPadding = insideMargin.calculateEndPadding(layoutDirection)
    val topPadding = insideMargin.calculateTopPadding()
    val bottomPadding = insideMargin.calculateBottomPadding()
    val dismissStartPadding = 4.dp
    val dismissEndPadding = 6.dp
    val dismissIconSize = 14.dp

    val removeScale = removeProgress.value
    Layout(
        content = {
            Box(
                modifier = Modifier
                    .onSizeChanged { chipSize = Size(it.width.toFloat(), it.height.toFloat()) }
                    .graphicsLayer {
                        val pressScale = 1f - (1f - pressEndRatio) * scaleProgress
                        val shrinkScale = 0.8f + 0.2f * removeScale
                        val scale = pressScale * shrinkScale
                        scaleX = scale
                        scaleY = scale
                        alpha = removeScale
                    }
                    .widthIn(max = 200.dp)
                    .clip(shape)
                    .drawBehind {
                        drawOutline(shape.createOutline(size, layoutDirection, this), fillColor)
                    }
                    .combinedClickable(
                        interactionSource = interactionSource,
                        indication = null,
                        enabled = !removing,
                        onClick = {
                            if (anyEditing) {
                                onCancelEditing()
                            } else {
                                onClick()
                            }
                        },
                        onLongClick = {
                            if (!removing) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onStartEditing()
                            }
                        },
                    ),
            ) {
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = SearchHistoryDefaults.ChipHeight)
                        .padding(start = startPadding, top = topPadding, bottom = bottomPadding),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = item,
                        color = contentColor,
                        style = TextStyle(fontSize = 13.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 160.dp),
                    )
                    Layout(
                        content = {
                            if (isEditing || reveal > 0.01f) {
                                Box(
                                    modifier = Modifier
                                        .size(dismissIconSize)
                                        .graphicsLayer {
                                            val f = reveal.coerceIn(0f, 1f)
                                            val iconScale = 0.3f + 0.7f * f
                                            scaleX = iconScale
                                            scaleY = iconScale
                                            alpha = f
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = MiuixIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(dismissIconSize),
                                        tint = contentColor,
                                    )
                                }
                            }
                            if (isEditing && !removing) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .testTag("search_history_delete")
                                        .semantics {
                                            contentDescription = "删除 $item"
                                        }
                                        .clickable(
                                            interactionSource = dismissInteractionSource,
                                            indication = null,
                                            role = Role.Button,
                                            onClick = { removing = true },
                                        ),
                                )
                            }
                        },
                    ) { measurables, constraints ->
                        val endPx = endPadding.roundToPx()
                        val fullSlotPx = dismissStartPadding.roundToPx() +
                            dismissIconSize.roundToPx() +
                            dismissEndPadding.roundToPx()
                        val slotWidth = (endPx + (fullSlotPx - endPx) * reveal)
                            .roundToInt()
                            .coerceIn(0, constraints.maxWidth)
                        val slotHeight = SearchHistoryDefaults.ChipHeight.roundToPx()
                        val loose = Constraints(
                            minWidth = 0,
                            maxWidth = constraints.maxWidth,
                            minHeight = 0,
                            maxHeight = constraints.maxHeight,
                        )
                        val iconPlaceable = if (isEditing || reveal > 0.01f) {
                            measurables.firstOrNull()?.measure(loose)
                        } else {
                            null
                        }
                        val hitPlaceable = if (isEditing && !removing) {
                            val hitIdx = if (iconPlaceable != null) 1 else 0
                            measurables.getOrNull(hitIdx)?.measure(loose)
                        } else {
                            null
                        }
                        layout(slotWidth, slotHeight) {
                            val iconX = (dismissStartPadding.toPx() * reveal).roundToInt()
                            iconPlaceable?.let { icon ->
                                val iconY = (slotHeight - icon.height) / 2
                                icon.place(iconX, iconY)
                                hitPlaceable?.let { hit ->
                                    val hitX = iconX + (icon.width - hit.width) / 2
                                    val hitY = (slotHeight - hit.height) / 2
                                    hit.place(hitX, hitY)
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val placeable = measurables.single().measure(constraints)
        val width = if (removeScale >= 0.999f) {
            placeable.width
        } else {
            (placeable.width * removeScale).roundToInt().coerceAtLeast(0)
        }
        layout(width, placeable.height) {
            placeable.place((width - placeable.width) / 2, 0)
        }
    }
}
