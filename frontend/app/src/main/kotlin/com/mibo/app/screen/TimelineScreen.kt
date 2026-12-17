package com.mibo.app.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Rect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mibo.app.App
import com.mibo.app.data.FeedGap
import com.mibo.app.data.FeedPage
import com.mibo.app.data.FollowTag
import com.mibo.app.data.FollowTags
import com.mibo.app.data.ProbeLog
import com.mibo.app.data.Status
import com.mibo.app.data.isKeywordBlocked
import com.mibo.app.data.parseWeiboTimeMillis
import com.mibo.app.ui.NavState
import com.mibo.app.ui.FeedTitleRowHeight
import com.mibo.app.ui.Route
import com.mibo.app.ui.components.EmptyState
import com.mibo.app.ui.components.MiboRefreshSpinner
import com.mibo.app.ui.components.ErrorState
import com.mibo.app.ui.components.FullPageRefreshTexts
import com.mibo.app.ui.components.LoadingState
import com.mibo.app.ui.components.StatusCard
import com.mibo.app.ui.components.navBottomPadding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

enum class FeedFilter(val label: String, val emptyText: String) {
    All("关注", "这里还没有微博"),
    Following("关注", "这里还没有微博"),
    Original("原创微博", "还没有原创微博"),
    Unread("未读微博", "还没有未读微博"),
    Favorites("收藏", "还没有收藏的微博"),
    Special("特别关注", "特别关注还没有内容"),
    Circle("好友", "好友还没有内容"),
    Secret("悄悄关注", "还没有悄悄关注的人"),
    Local("本地关注", "还没有本地关注"),
}

internal sealed interface FeedEntry {
    val key: String

    data class Post(val status: Status, val statusIndex: Int) : FeedEntry {
        override val key: String get() = status.id
    }

    data class Gap(val gap: FeedGap) : FeedEntry {
        override val key: String get() = gapEntryKey(gap.id)
    }

    data class ReadMarker(val beforeStatusId: String) : FeedEntry {
        override val key: String get() = readMarkerEntryKey(beforeStatusId)
    }
}

private fun gapEntryKey(gapId: String): String = "gap:$gapId"

internal fun readMarkerEntryKey(beforeStatusId: String): String = "read_marker:$beforeStatusId"

internal data class PrependAnchor(val key: String, val scrollOffset: Int)

internal sealed interface GapAnchor {
    data class TopItem(val key: String, val scrollOffset: Int) : GapAnchor
    data class ViewportItem(val key: String, val itemOffset: Int) : GapAnchor
}

internal data class PendingGapRestore(val targetIndex: Int, val itemOffset: Int)

internal interface ScrollAnchorController {
    fun captureForPrepend(): PrependAnchor?
    fun restoreAfterPrepend(anchor: PrependAnchor?)
    fun captureForGap(gap: FeedGap): GapAnchor?
    fun restoreAfterGap(anchor: GapAnchor?, beforeStatusId: String, gapId: String)
}

class FeedStore(
    /** 这条流的标识：默认取数容器用它，快照与滚动位置也按它分文件。 */
    val key: String,
    /** 只读的流：卡片照常展示，但不给点赞 / 评论 / 转发。 */
    val readOnly: Boolean = false,
    /**
     * 把已经拉到的列表和游标存盘，冷启动时接着上次看到的地方继续。
     * 只给首页那几栏开：别的地方进来应该是一条新流，不该沿用上次的列表。
     */
    val resumable: Boolean = false,
    /**
     * 关注流专用：服务端偶尔会把一条很久以前的微博混进刷新第一页（每次都是同一条，
     * 清缓存也没用，因为它就在账号侧的返回里）。开启后，刷新时把发布时间明显
     * 脱队的老微博滤掉，并记一条 ProbeLog 留证。
     */
    val dropStaleOutliers: Boolean = false,
    /**
     * 这条流是否支持逆序浏览（关注 / 分组这类按时间排的流才支持；推荐这种算法流开了也没意义）。
     * 是否真正生效还看设置里的「逆序浏览」开关，见 [reverseActive]。
     */
    val reverseCapable: Boolean = false,
    /**
     * 推荐流专用：滤掉已关注博主与「不感兴趣」抑制的博主。已关注的判定三路并查——
     * 服务端关注名单（拉不到时不按名单杀）、载荷自带的 `user.following` 标记、本地关注名单。
     * 其他流不开启，行为不变。
     */
    val excludeFollowedAuthors: Boolean = false,
    /**
     * 推荐流专用：本会话里已经展示过的博文不再重复出现，下拉刷新与翻页追加都按 id 滤已见；
     * 已见集只在内存里，规模封顶后丢最早的。
     */
    val sessionDedup: Boolean = false,
    private val reverseBrowseEnabled: () -> Boolean = { App.settings.reverseBrowse },
    private val snapshotOwner: () -> String = { App.repo.session?.uid.orEmpty() },
    private val isStatusDeleted: (String) -> Boolean = { id -> App.isRepoReady() && App.repo.isDeleted(id) },
    private val loader: suspend (cursor: String?, force: Boolean) -> FeedPage = { cursor, force ->
        App.repo.container(key, sinceId = cursor, force = force)
    },
) {
    val items = mutableStateListOf<Status>()
    val gaps = mutableStateListOf<FeedGap>()
    var lastReadBeforeStatusId by mutableStateOf<String?>(null)
        private set
    var sinceId by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var end by mutableStateOf(false)
        private set
    var loaded by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /**
     * Bumped every time [fetch] swaps the whole list. The screen watches it to put the list back on
     * the first card: a keyed LazyColumn keeps the card that was on top glued to the viewport when
     * it reappears further down, so a refresh started mid-feed would otherwise leave the reader
     * staring at the same card with the new posts hidden above it.
     */
    var generation by mutableIntStateOf(0)
        private set

    internal var scrollAnchorController: ScrollAnchorController? = null
    internal var pendingGapRestore: PendingGapRestore? = null
    internal var gapRestoreGeneration by mutableIntStateOf(0)
        private set

    private var nextGapSeq = 0L

    /** [sessionDedup] 的已见博文 id 集：按展示顺序排列，超上限时从最早的开始丢。 */
    private val seenStatusIds = LinkedHashSet<String>()

    /** 这一份列表是从上次的快照填回来的，不是这次新拉的。 */
    var resumed by mutableStateOf(false)
        private set

    /** 快照恢复后要落到的位置，由界面取走一次。 */
    private var pendingScroll: Pair<Int, Int>? = null

    fun takePendingScroll(): Pair<Int, Int>? = pendingScroll.also { pendingScroll = null }

    /** 逆序浏览是否对这条流生效：流本身支持，且设置里的开关已打开。 */
    val reverseActive: Boolean get() = reverseCapable && reverseBrowseEnabled()

    /** 逆序刷新后要落到的位置：未读里最旧的一条微博 id，由界面取走一次。 */
    private var pendingReverseAnchorId: String? = null

    fun takePendingReverseAnchor(): String? =
        pendingReverseAnchorId.also { pendingReverseAnchorId = null }

    internal fun takePendingGapRestore(): PendingGapRestore? =
        pendingGapRestore.also { pendingGapRestore = null }

    internal fun requestGapRestore(targetIndex: Int, itemOffset: Int) {
        pendingGapRestore = PendingGapRestore(targetIndex, itemOffset)
        gapRestoreGeneration++
    }

    internal fun entries(): List<FeedEntry> = buildList(items.size + gaps.size + 1) {
        val gapByBefore = gaps.associateBy { it.beforeStatusId }
        val markerBefore = lastReadBeforeStatusId
        items.forEachIndexed { index, status ->
            val gap = gapByBefore[status.id]
            if (gap != null) {
                add(FeedEntry.Gap(gap))
            } else if (index > 0 && status.id == markerBefore) {
                add(FeedEntry.ReadMarker(status.id))
            }
            add(FeedEntry.Post(status, index))
        }
    }

    internal fun entryKeys(): List<String> = buildList(items.size + gaps.size + 1) {
        val gapByBefore = gaps.associateBy { it.beforeStatusId }
        val markerBefore = lastReadBeforeStatusId
        items.forEachIndexed { index, status ->
            val gap = gapByBefore[status.id]
            if (gap != null) {
                add(gapEntryKey(gap.id))
            } else if (index > 0 && status.id == markerBefore) {
                add(readMarkerEntryKey(status.id))
            }
            add(status.id)
        }
    }

    internal fun entryCount(): Int {
        val markerBefore = lastReadBeforeStatusId
        val hasMarker = markerBefore != null &&
            gaps.none { it.beforeStatusId == markerBefore } &&
            items.indexOfFirst { it.id == markerBefore } > 0
        return items.size + gaps.size + if (hasMarker) 1 else 0
    }

    internal fun owner(): String = snapshotOwner()

    /** 推荐流的服务端关注名单：没开 [excludeFollowedAuthors] 或名单拉不到时为 null（不按名单过滤）。 */
    private suspend fun followedIdsOrNull(): Set<String>? =
        if (excludeFollowedAuthors && App.isRepoReady()) App.repo.followedUids() else null

    /**
     * 这条博文的作者是否该在推荐流里滤掉：被「不感兴趣」抑制、载荷标了已关注、
     * 在本地关注名单里、或在服务端关注名单里，任一命中即滤。作者信息缺失时不滤，
     * 名单没拉到时不按名单滤——宁可放行，不误杀。
     */
    private fun isFollowedOrSuppressed(status: Status, followedIds: Set<String>?): Boolean {
        if (!excludeFollowedAuthors) return false
        val user = status.user ?: return false
        if (user.id.isBlank()) return false
        if (user.id in App.suppressedAuthorIds) return true
        if (user.following) return true
        if (FollowTags[user.id] == FollowTag.Local) return true
        return followedIds != null && user.id in followedIds
    }

    /** 把刚展示的博文记进已见集（[sessionDedup] 关时不动），超上限丢最早的。 */
    private fun markSeen(list: List<Status>) {
        if (!sessionDedup) return
        list.forEach { seenStatusIds.add(it.id) }
        while (seenStatusIds.size > SeenStatusCap) {
            val iter = seenStatusIds.iterator()
            if (!iter.hasNext()) break
            iter.next()
            iter.remove()
        }
    }

    private fun nextGapId(): String = "${System.currentTimeMillis()}_${++nextGapSeq}"

    // 静默加载与主动刷新分开：只有后者驱动下拉动画，切 tab 触发的首次加载不播。
    private var fetching = false
    internal var lastAppliedLikeSeq: Long = if (App.isRepoReady()) App.repo.currentLikeSeq() else 0L

    /**
     * 所有取数排同一队。
     *
     * 下拉手势在松手那一刻就把刷新头拉下来了，接着调 [refresh]；如果这时恰好有一次加载在跑
     * （切筛选的首次加载、关注/取关触发的自动刷新、上拉翻页），老代码直接 return，刷新头就
     * 永远停在「刷新中」，页面再也不回落。现在改成排队等前一次收尾，再补一次强制刷新。
     */
    private val lock = Mutex()

    suspend fun loadInitial() {
        if (loaded) return
        lock.withLock {
            if (loaded) return@withLock
            if (resumable) resume()
            if (!loaded) fetch(force = false)
        }
    }

    /**
     * 冷启动把上一次的列表填回来：翻过几页、游标在哪、有没有到底，全都跟关掉之前一样，
     * 不再重发请求；位置由 [App.settings] 里记的那一条补上。
     */
    private suspend fun resume() {
        val ownerId = snapshotOwner()
        val snapshot = withContext(Dispatchers.IO) {
            runCatching { App.snapshots.load(ownerId, key) }.getOrNull()
        } ?: return
        if (snapshot.items.isEmpty()) return
        // 快照恢复不等网络：关注名单只用已缓存的那份，载荷标记与本地名单照常生效。
        val followedIds = if (excludeFollowedAuthors && App.isRepoReady()) App.repo.followedUidsCached() else null
        items.clear()
        items.addAll(snapshot.items.filter { it.user?.id !in App.blockedAuthorIds && it.id !in App.blockedStatusIds && !it.isKeywordBlocked() && !isFollowedOrSuppressed(it, followedIds) })
        markSeen(items)
        gaps.clear()
        gaps.addAll(snapshot.gaps)
        lastReadBeforeStatusId = snapshot.lastReadBeforeStatusId
        sinceId = snapshot.sinceId
        end = snapshot.end
        loaded = true
        resumed = true
        pendingScroll = App.settings.feedScroll(ownerId, key)
    }

    // 快照落盘后台异步（抄 COBO #58）：刷新收尾不再等写盘，串行锁防多次落盘交错。
    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val persistLock = Mutex()

    private fun persist() {
        if (!resumable || items.isEmpty()) return
        val ownerId = snapshotOwner()
        val snapshotItems = items.toList()
        val snapshotGaps = gaps.toList()
        val snapshotMarker = lastReadBeforeStatusId
        val cursor = sinceId
        val atEnd = end
        persistScope.launch {
            persistLock.withLock {
                runCatching {
                    App.snapshots.save(
                        ownerId,
                        key,
                        snapshotItems,
                        cursor,
                        atEnd,
                        snapshotGaps,
                        snapshotMarker,
                    )
                }
            }
        }
    }

    fun removeDeleted(deletedIds: Map<String, Boolean>) {
        if (deletedIds.isEmpty()) return
        val removedIds = items.asSequence()
            .filter { it.id in deletedIds || (it.mid.isNotBlank() && it.mid in deletedIds) }
            .mapTo(HashSet()) { it.id }
        if (removedIds.isEmpty()) return
        val marker = lastReadBeforeStatusId
        if (marker != null && marker in removedIds) {
            val markerIdx = items.indexOfFirst { it.id == marker }
            lastReadBeforeStatusId = if (markerIdx >= 0) {
                items.subList(markerIdx + 1, items.size)
                    .firstOrNull { it.id !in removedIds }
                    ?.id
            } else {
                null
            }
        }
        items.removeAll { it.id in removedIds }
        gaps.removeAll { it.beforeStatusId in removedIds }
    }

    suspend fun refresh() {
        // 已经有一次刷新在跑：它的 finally 会把 refreshing 降下来，这里直接跟它收尾。
        if (refreshing) return
        refreshing = true
        val startedAt = System.currentTimeMillis()
        try {
            lock.withLock { fetch(force = true) }
            // 刷新头只在观察到 isRefreshing 变化时才收尾。列表为空或命中缓存时取数
            // 瞬间返回，true→false 落在同一帧里，界面根本看不到中间那一跳，头就永远停在
            // 「刷新中」。这里给标志一个最短可见时间，保证至少有一帧读到 true。
            val left = MinRefreshVisibleMillis - (System.currentTimeMillis() - startedAt)
            if (left > 0) delay(left)
        } finally {
            refreshing = false
        }
    }

    private suspend fun fetch(force: Boolean) {
        fetching = true
        error = null
        try {
            val previousHeadId = items.firstOrNull()?.id
            if (reverseActive && previousHeadId != null) {
                fetchReverse(previousHeadId, force)
                return
            }
            val page = loader(null, force)
            val followedIds = followedIdsOrNull()
            val known = HashSet<String>()
            val unique = page.items.filter { !isStatusDeleted(it.id) && it.user?.id !in App.blockedAuthorIds && it.id !in App.blockedStatusIds && !it.isKeywordBlocked() && !isFollowedOrSuppressed(it, followedIds) && known.add(it.id) }
            var visible = if (dropStaleOutliers) filterStaleOutliers(unique) else unique
            if (sessionDedup) {
                val fresh = visible.filter { it.id !in seenStatusIds }
                // 整页都是本会话见过的旧博文：算法流偶尔整页重复投放，清掉已见记录
                // 照常展示，也好过刷出一个空列表。
                if (fresh.isEmpty() && visible.isNotEmpty()) seenStatusIds.clear() else visible = fresh
                markSeen(visible)
            }
            gaps.clear()
            items.clear()
            items.addAll(visible)
            lastReadBeforeStatusId = if (
                previousHeadId != null && visible.indexOfFirst { it.id == previousHeadId } > 0
            ) {
                previousHeadId
            } else {
                null
            }
            sinceId = page.sinceId
            end = visible.isEmpty()
            lastAppliedLikeSeq = if (App.isRepoReady()) App.repo.currentLikeSeq() else 0L
            loaded = true
            // 这次是真的拉回来了，列表不再代表「上次的快照」，后面的刷新该照常回顶。
            resumed = false
            generation++
            persist()
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            error = t.message ?: "加载失败"
            if (items.isNotEmpty()) App.toast(error!!)
        } finally {
            fetching = false
        }
    }

    /**
     * 逆序浏览的刷新：不整表替换，而是把新微博接到旧列表的头上，人留在原来的阅读位置。
     *
     * 先拉第一页；上次的头一条不在这一页里，就顺着游标再补拉最多 [AutoBridgeMaxExtraPages]
     * 页直到接上；还接不上就在断层处留一个 [FeedGap]，点一下继续往旧的方向补。
     * 刷新前后用滚动锚点把人留在原阅读位置，新帖接在上方、旧头前挂阅读标记，
     * 往上滑就是按发布时间从旧到新读。多次刷新留下的多个断点共存，各自补拉。
     */
    private suspend fun fetchReverse(previousHeadId: String, force: Boolean) {
        val oldItems = items.toList()
        val oldIds = oldItems.mapTo(HashSet()) { it.id }
        val oldSinceId = sinceId
        val oldEnd = end
        val segment = ArrayList<Status>()
        val seen = HashSet<String>()
        var cursor: String? = null
        var lastSinceId: String? = null
        var bridged = false
        var extraPages = 0
        while (true) {
            val page = loader(cursor, force && extraPages == 0)
            lastSinceId = page.sinceId?.takeIf { it.isNotBlank() }
            // 置顶旧帖会把旧头顶到页首、后面还跟着没见过的新帖：这不算接上，
            // 跳过这条置顶继续收新帖并顺游标补拉，别让它掩盖中间的断层。
            // 旧头出现在新帖之后（或页首之后全是旧帖）才是真接上。
            val headIndex = page.items.indexOfFirst { it.id == previousHeadId }
            val pinnedOldHead = headIndex == 0 &&
                page.items.drop(1).any { it.id !in oldIds }
            for ((index, status) in page.items.withIndex()) {
                if (status.id == previousHeadId) {
                    if (pinnedOldHead && index == 0) continue
                    bridged = true
                    break
                }
                if (seen.add(status.id)) segment.add(status)
            }
            if (bridged) break
            val next = lastSinceId
            if (next == null || next == cursor || extraPages >= AutoBridgeMaxExtraPages) break
            cursor = next
            extraPages++
        }
        val filtered = segment.filter {
            it.id !in oldIds && !isStatusDeleted(it.id) &&
                it.user?.id !in App.blockedAuthorIds && it.id !in App.blockedStatusIds && !it.isKeywordBlocked()
        }
        val visible = if (dropStaleOutliers) filterStaleOutliers(filtered) else filtered
        // 前插前先抓住当前阅读位置，插完恢复：人留在原地，新帖在上方，
        // 不 bump generation（那是整表替换回顶的信号，逆序增量刷新不该触发）。
        val anchor = scrollAnchorController?.captureForPrepend()
        if (visible.isNotEmpty()) {
            items.addAll(0, visible)
        }
        if (!bridged && lastSinceId != null) {
            // 多断点共存：不清已有 gaps，只增删本次断层。同一个 beforeStatusId
            // 已有断点则更新它的游标，避免 entries 按 beforeStatusId 建索引时撞键。
            val existingIdx = gaps.indexOfFirst { it.beforeStatusId == previousHeadId }
            val gap = FeedGap(
                id = if (existingIdx >= 0) gaps[existingIdx].id else nextGapId(),
                cursor = lastSinceId!!,
                beforeStatusId = previousHeadId,
                loadedCount = if (existingIdx >= 0) gaps[existingIdx].loadedCount else 0,
            )
            if (existingIdx >= 0) {
                gaps[existingIdx] = gap
            } else {
                // 按 beforeStatusId 在列表中的位置插入，保持 gaps 与列表同序。
                val beforePos = items.indexOfFirst { it.id == previousHeadId }
                val insertAt = gaps.indexOfFirst { existing ->
                    items.indexOfFirst { it.id == existing.beforeStatusId } > beforePos
                }
                if (insertAt >= 0) gaps.add(insertAt, gap) else gaps.add(gap)
            }
        }
        // 零新内容清掉「上次阅读到这里」标记；有新内容才挂在旧头前面。
        lastReadBeforeStatusId = if (visible.isEmpty()) null else previousHeadId
        sinceId = oldSinceId
        end = oldEnd
        lastAppliedLikeSeq = if (App.isRepoReady()) App.repo.currentLikeSeq() else 0L
        loaded = true
        resumed = false
        pendingReverseAnchorId = null
        scrollAnchorController?.restoreAfterPrepend(anchor)
        persist()
    }

    /**
     * 滤掉刷新第一页里发布时间明显脱队的老微博：整页以新帖为主（≥70% 在最新一条的
     * 3 天内）时，比最新一条老超过 3 天的条目判为服务端混入的陈旧条目并丢弃；
     * 整页本身就旧（很久没刷）时不滤，避免误删。解析不出时间的条目一律保留。
     * 丢弃的条目写一条 ProbeLog，留着日后核对服务端到底塞了什么。
     */
    private fun filterStaleOutliers(pageItems: List<Status>): List<Status> {
        if (pageItems.size < 5) return pageItems
        val times = pageItems.map { parseWeiboTimeMillis(it.createdAt) }
        val newest = times.maxOrNull() ?: 0L
        if (newest <= 0L) return pageItems
        val threshold = newest - 3L * 24 * 60 * 60 * 1000
        val freshCount = times.count { it >= threshold }
        if (freshCount < pageItems.size * 0.7) return pageItems
        val kept = ArrayList<Status>(pageItems.size)
        pageItems.forEachIndexed { index, status ->
            val t = times[index]
            if (t in 1 until threshold) {
                ProbeLog.appendText(
                    "stale-outlier dropped",
                    "id=${status.id} author=${status.user?.name}(${status.user?.id}) " +
                        "createdAt=${status.createdAt} index=$index pageSize=${pageItems.size}",
                )
            } else {
                kept.add(status)
            }
        }
        return kept
    }

    suspend fun loadGap(gapId: String) {
        val currentIdx = gaps.indexOfFirst { it.id == gapId }
        if (currentIdx < 0) return
        val currentGap = gaps[currentIdx]
        if (currentGap.loading) return
        gaps[currentIdx] = currentGap.copy(loading = true, error = null)
        try {
            lock.withLock {
                val lockedIdx = gaps.indexOfFirst { it.id == gapId }
                val gap = gaps.getOrNull(lockedIdx) ?: return@withLock
                val page = loader(gap.cursor, false)
                val anchorIndex = items.indexOfFirst { it.id == gap.beforeStatusId }
                if (anchorIndex < 0) {
                    gaps.removeAt(lockedIdx)
                    persist()
                    return@withLock
                }

                val belowIds = items.subList(anchorIndex, items.size)
                    .take(HeadOverlapWindow)
                    .mapTo(HashSet()) { it.id }
                val hitIdx = page.items.indexOfFirst { it.id in belowIds }
                val slice = if (hitIdx >= 0) page.items.take(hitIdx) else page.items
                val existingIds = items.mapTo(HashSet()) { it.id }
                val newItems = slice.distinctBy { it.id }.filter { it.id !in existingIds && it.user?.id !in App.blockedAuthorIds && it.id !in App.blockedStatusIds && !it.isKeywordBlocked() }
                val nextCursor = page.sinceId?.takeIf { it.isNotBlank() }
                val exhausted = hitIdx >= 0 || nextCursor == null || nextCursor == gap.cursor

                val anchor = scrollAnchorController?.captureForGap(gap)
                if (newItems.isNotEmpty()) {
                    items.addAll(anchorIndex, newItems)
                }
                if (exhausted) {
                    gaps.removeAt(lockedIdx)
                } else {
                    gaps[lockedIdx] = gap.copy(
                        cursor = nextCursor,
                        loading = false,
                        error = null,
                        loadedCount = gap.loadedCount + newItems.size,
                    )
                }
                scrollAnchorController?.restoreAfterGap(anchor, gap.beforeStatusId, gapId)
                persist()
            }
        } catch (c: CancellationException) {
            val idx = gaps.indexOfFirst { it.id == gapId }
            if (idx >= 0) gaps[idx] = gaps[idx].copy(loading = false)
            throw c
        } catch (t: Throwable) {
            val idx = gaps.indexOfFirst { it.id == gapId }
            if (idx >= 0) {
                gaps[idx] = gaps[idx].copy(loading = false, error = t.message ?: "加载失败")
            }
        }
    }

    suspend fun loadMore() {
        if (loading || end || refreshing || fetching) return
        val cursor = sinceId ?: return
        loading = true
        error = null
        try {
            lock.withLock {
                val page = loader(cursor, false)
                val followedIds = followedIdsOrNull()
                val known = items.mapTo(HashSet()) { it.id }
                val added = ArrayList<Status>()
                page.items.forEach {
                    if (it.user?.id !in App.blockedAuthorIds && it.id !in App.blockedStatusIds && !it.isKeywordBlocked() &&
                        !isFollowedOrSuppressed(it, followedIds) &&
                        (!sessionDedup || it.id !in seenStatusIds) && known.add(it.id)
                    ) {
                        items.add(it)
                        added.add(it)
                    }
                }
                markSeen(added)
                sinceId = page.sinceId
                if (page.items.isEmpty()) end = true
                persist()
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            error = t.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    suspend fun like(index: Int, anchor: Rect? = null) {
        if (readOnly) return
        val status = items.getOrNull(index) ?: return
        val updated = App.toggleStatusLike(status, anchor) ?: return
        val currentIdx = items.indexOfFirst { it.id == status.id }
        if (currentIdx >= 0) {
            items[currentIdx] = updated
        }
        lastAppliedLikeSeq = if (App.isRepoReady()) App.repo.currentLikeSeq() else 0L
    }

    internal fun syncLikedStatuses(events: Map<String, com.mibo.app.data.Repo.StatusLikeEvent>) {
        if (events.isEmpty()) return
        val maxSeq = applyLikeEventsToList(items, events, lastAppliedLikeSeq)
        if (maxSeq > lastAppliedLikeSeq) lastAppliedLikeSeq = maxSeq
    }
}

/**
 * 每一页的位置记忆。左右滑会把整页拆掉重装，滚动位置本身记在 `LazyListState` 里；这里只记
 * 这一格上一次交给的是哪个流，以及已经为哪一次刷新回到过顶部。
 */
internal class PageMemory {
    var store: FeedStore? = null
    var generation = -1
    /** 这一格是不是已经装载过一次；第一次装载不算刷新，不该把人拉回顶部。 */
    var seen = false
}

/**
 * 首页信息流各栏的滚动位置与页面记忆，提升到主壳里持有，切去「消息」「我」再切回主页时
 * 保留原来的浏览位置，不再重新建在顶部。
 */
@Stable
class TimelineScrollHolder {
    private val listStates = HashMap<String, LazyListState>()
    private val pageMemories = HashMap<String, PageMemory>()

    internal fun listStateFor(slotKey: String): LazyListState =
        listStates.getOrPut(slotKey) { LazyListState() }

    internal fun memoryFor(slotKey: String): PageMemory =
        pageMemories.getOrPut(slotKey) { PageMemory() }
}

@Composable
fun TimelineScreen(
    nav: NavState,
    pagerState: PagerState,
    /** One store per pager page, in the order of the header segments. */
    stores: List<FeedStore>,
    emptyTexts: List<String>,
    followStore: FeedStore,
    recommendStore: FeedStore,
    /** 监测自动刷新的覆盖页之一：停在特别关注页时也跟关注页一样回顶刷新。 */
    specialStore: FeedStore? = null,
    topInset: Dp,
    onScrollOffset: (Float) -> Unit,
    slotKeys: List<String> = stores.indices.map { it.toString() },
    scrollHolder: TimelineScrollHolder = remember { TimelineScrollHolder() },
    /** 页号在 [hotPages] 里的页不是微博流，渲染成热搜榜；点词条走 [onHotSearchKeyword]。 */
    hotPages: Set<Int> = emptySet(),
    onHotSearchKeyword: (String) -> Unit = {},
) {
    // The list states live in scrollHolder so bottom-tab switches keep each page's position.
    val listStates = stores.indices.map { index ->
        scrollHolder.listStateFor(slotKeys.getOrElse(index) { index.toString() })
    }
    val pageMemory = stores.indices.map { index ->
        scrollHolder.memoryFor(slotKeys.getOrElse(index) { index.toString() })
    }
    // The header folds its title row away one pixel per pixel scrolled; past the first item the
    // row is already gone, so a large sentinel collapses it fully.
    // 左右那几页跟着当前页一起走，但只补第一行收进去的那一段：滑到多深，两边也只停在收满一行
    // 的位置。翻页前两边就已经在各自该在的地方，滑过去不会跳，也就用不着动画。回到顶部时
    // 两边一起回去。
    val foldPx = with(LocalDensity.current) { FeedTitleRowHeight.toPx() }
    LaunchedEffect(pagerState, listStates, foldPx) {
        snapshotFlow {
            val current = pagerState.currentPage
            val state = listStates.getOrNull(current)
            val offset = when {
                state == null -> 0f
                state.firstVisibleItemIndex > 0 -> Float.MAX_VALUE
                else -> state.firstVisibleItemScrollOffset.toFloat()
            }
            current to offset
        }.collect { (current, offset) ->
            val synced = offset.coerceAtMost(foldPx).roundToInt()
            listStates.forEachIndexed { index, state ->
                if (index == current) return@forEachIndexed
                // 只动还停在顶部那一段的页；已经滚到深处的那几页有自己的位置，不能碰。
                if (state.firstVisibleItemIndex != 0 || state.firstVisibleItemScrollOffset > foldPx) {
                    return@forEachIndexed
                }
                if (state.firstVisibleItemScrollOffset != synced) state.requestScrollToItem(0, synced)
            }
            onScrollOffset(offset)
        }
    }
    val currentFollowStore by rememberUpdatedState(followStore)
    val currentSpecialStore by rememberUpdatedState(specialStore)
    val currentStores by rememberUpdatedState(stores)
    DisposableEffect(stores, listStates, pagerState.currentPage) {
        val bindings = ArrayList<Pair<FeedStore, ScrollAnchorController>>()
        fun attach(index: Int) {
            val store = stores.getOrNull(index) ?: return
            val listState = listStates.getOrNull(index) ?: return
            val controller = object : ScrollAnchorController {
                override fun captureForPrepend(): PrependAnchor? {
                    if (store.items.isEmpty()) return null
                    val keys = store.entryKeys()
                    val idx = listState.firstVisibleItemIndex.coerceIn(0, (keys.size - 1).coerceAtLeast(0))
                    val key = keys.getOrNull(idx) ?: return null
                    return PrependAnchor(key, listState.firstVisibleItemScrollOffset)
                }

                override fun restoreAfterPrepend(anchor: PrependAnchor?) {
                    if (anchor == null) return
                    val newIndex = store.entryKeys().indexOf(anchor.key)
                    if (newIndex >= 0) {
                        listState.requestScrollToItem(newIndex, anchor.scrollOffset)
                    }
                }

                override fun captureForGap(gap: FeedGap): GapAnchor? {
                    val layout = listState.layoutInfo
                    val visible = layout.visibleItemsInfo
                    val gapKey = gapEntryKey(gap.id)
                    val gapInfo = visible.firstOrNull { it.key == gapKey }
                    val viewportH = layout.viewportSize.height
                    if (gapInfo != null && viewportH > 0 && gapInfo.offset > viewportH * 0.55f) {
                        val keys = store.entryKeys()
                        val firstKey = keys.getOrNull(listState.firstVisibleItemIndex) ?: return null
                        return GapAnchor.TopItem(firstKey, listState.firstVisibleItemScrollOffset)
                    }
                    val beforeInfo = visible.firstOrNull { it.key == gap.beforeStatusId }
                    if (beforeInfo != null) {
                        return GapAnchor.ViewportItem(gap.beforeStatusId, beforeInfo.offset)
                    }
                    if (gapInfo != null) {
                        return GapAnchor.ViewportItem(gapKey, gapInfo.offset)
                    }
                    val keys = store.entryKeys()
                    val firstKey = keys.getOrNull(listState.firstVisibleItemIndex) ?: return null
                    return GapAnchor.TopItem(firstKey, listState.firstVisibleItemScrollOffset)
                }

                override fun restoreAfterGap(
                    anchor: GapAnchor?,
                    beforeStatusId: String,
                    gapId: String,
                ) {
                    if (anchor == null) return
                    val newKeys = store.entryKeys()
                    when (anchor) {
                        is GapAnchor.TopItem -> {
                            val newIndex = newKeys.indexOf(anchor.key)
                            if (newIndex >= 0) {
                                listState.requestScrollToItem(newIndex, anchor.scrollOffset)
                            }
                        }
                        is GapAnchor.ViewportItem -> {
                            val targetKey = anchor.key.takeIf { it in newKeys } ?: beforeStatusId
                            val targetIndex = newKeys.indexOf(targetKey)
                            if (targetIndex >= 0) {
                                if (anchor.itemOffset <= 0) {
                                    listState.requestScrollToItem(targetIndex, -anchor.itemOffset)
                                } else {
                                    store.requestGapRestore(targetIndex, anchor.itemOffset)
                                }
                            }
                        }
                    }
                }
            }
            store.scrollAnchorController = controller
            bindings.add(store to controller)
        }
        val activePage = pagerState.currentPage
        stores.indices.forEach { idx -> if (idx != activePage) attach(idx) }
        attach(activePage)
        onDispose {
            for ((store, controller) in bindings) {
                if (store.scrollAnchorController === controller) {
                    store.scrollAnchorController = null
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        App.feedTopEvents.collect { scrollToTop ->
            val page = pagerState.currentPage
            val store = currentStores.getOrNull(page) ?: return@collect
            val listState = listStates.getOrNull(page)
            // 抄 COBO #58：触发即并行发请求，不等回顶动画播完；列表提交仍由
            // generation 观察者落位。逆序浏览时不滑回顶。
            val refreshJob = launch { store.refresh() }
            if (scrollToTop && !store.reverseActive) {
                listState?.glideToTop()
            }
            refreshJob.join()
        }
    }
    LaunchedEffect(Unit) {
        App.feedScrollTopEvents.collect {
            // 只回顶不刷新：逆序浏览时悬浮钮变「回到顶部」，滑回列表起点（第 0 条），
            // 不触发刷新——逆序读法下刷新会把人送去未读起点，回顶是单独的动作。
            val page = pagerState.currentPage
            listStates.getOrNull(page)?.glideToTop()
        }
    }
    LaunchedEffect(Unit) {
        App.friendsTopEvents.collect {
            // 自动刷新只针对关注页与特别关注页：当前页正是这两条流之一才回顶刷新，
            // 在推荐等页面时直接忽略。
            val page = pagerState.currentPage
            val store = currentStores.getOrNull(page) ?: return@collect
            if (store !== currentFollowStore && store !== currentSpecialStore) return@collect
            // 逆序浏览与监测自动刷新互斥（同 Share）：开了逆序就停在原地按顺序读，
            // 监测到新帖也不回顶刷新，等用户自己下拉。
            if (store.reverseActive) return@collect
            val refreshJob = launch { store.refresh() }
            listStates.getOrNull(page)?.glideToTop()
            refreshJob.join()
        }
    }
    LaunchedEffect(Unit) {
        App.followEvents.collect { currentFollowStore.refresh() }
    }
    LaunchedEffect(Unit) {
        App.authorBlockedEvents.collect { uid ->
            currentStores.forEach { store -> store.items.removeAll { item -> item.user?.id == uid } }
        }
    }
    LaunchedEffect(Unit) {
        App.statusBlockedEvents.collect { id ->
            currentStores.forEach { store -> store.items.removeAll { item -> item.id == id } }
        }
    }
    LaunchedEffect(Unit) {
        App.authorSuppressedEvents.collect { uid ->
            // 「不感兴趣」的作者抑制只收推荐流：其他流里这个博主的博文不动。
            recommendStore.items.removeAll { item -> item.user?.id == uid }
        }
    }
    var lastFeedVersion by remember { mutableIntStateOf(App.feedVersion) }
    LaunchedEffect(App.feedVersion) {
        if (App.feedVersion > lastFeedVersion) {
            lastFeedVersion = App.feedVersion
            recommendStore.refresh()
        }
    }

    HorizontalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize(),
    ) { page ->
        if (page in hotPages) {
            HotSearchTabPage(
                topInset = topInset,
                onSelectKeyword = onHotSearchKeyword,
            )
            return@HorizontalPager
        }
        val store = stores.getOrNull(page) ?: return@HorizontalPager
        val emptyText = emptyTexts.getOrNull(page).orEmpty()
        val listState = listStates.getOrNull(page) ?: return@HorizontalPager
        TimelinePage(
            nav = nav,
            store = store,
            page = page,
            topInset = topInset,
            emptyText = emptyText,
            listState = listState,
            memory = pageMemory.getOrNull(page) ?: return@HorizontalPager,
        )
    }
}

/**
 * 顶栏「热搜」栏的整页：就是搜索面板里的那份热搜榜（同一份状态机、同一个榜单接口），
 * 单独成页时没有搜索历史与联想，只剩榜单。点词条由外层接去首页搜索面板里搜。
 */
@Composable
private fun HotSearchTabPage(
    topInset: Dp,
    onSelectKeyword: (String) -> Unit,
) {
    val state = rememberSearchDiscoverState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(state.hotBoard) { state.ensureHotLoaded() }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = topInset + 16.dp,
            bottom = 96.dp + navBottomPadding(),
        ),
    ) {
        searchDiscoverItems(
            state = state,
            suggesting = false,
            history = emptyList(),
            onSelectKeyword = onSelectKeyword,
            onRetryHot = { scope.launch { state.loadHot(force = true) } },
        )
    }
}

@Composable
fun SyncDeletedStatuses(store: FeedStore) {
    val version = App.repo.deletedVersion
    LaunchedEffect(store, version) {
        if (App.repo.deletedStatusIds.isNotEmpty()) {
            store.removeDeleted(App.repo.deletedStatusIds)
        }
    }
    SyncLikedStatuses(store)
}

@Composable
fun SyncDeletedStatuses(items: SnapshotStateList<Status>) {
    val version = App.repo.deletedVersion
    LaunchedEffect(items, version) {
        val deleted = App.repo.deletedStatusIds
        if (deleted.isNotEmpty()) {
            items.removeAll { it.id in deleted || (it.mid.isNotBlank() && it.mid in deleted) }
        }
    }
    SyncLikedStatuses(items)
}

@Composable
fun SyncLikedStatuses(store: FeedStore) {
    val version = App.repo.likeVersion
    LaunchedEffect(store, version) {
        store.syncLikedStatuses(App.repo.statusLikeEvents)
    }
}

@Composable
fun SyncLikedStatuses(vararg lists: SnapshotStateList<Status>) {
    val version = App.repo.likeVersion
    var appliedSeq by remember(*lists) { mutableLongStateOf(App.repo.currentLikeSeq()) }
    LaunchedEffect(*lists, version) {
        val events = App.repo.statusLikeEvents
        if (events.isEmpty()) return@LaunchedEffect
        var maxSeq = appliedSeq
        for (items in lists) {
            maxSeq = maxOf(maxSeq, applyLikeEventsToList(items, events, appliedSeq))
        }
        if (maxSeq > appliedSeq) appliedSeq = maxSeq
    }
}

private fun applyLikeEventsToList(
    items: MutableList<Status>,
    events: Map<String, com.mibo.app.data.Repo.StatusLikeEvent>,
    sinceSeq: Long,
): Long {
    var maxSeq = sinceSeq
    for (idx in items.indices) {
        val current = items[idx]
        val event = events[current.id]?.takeIf { it.seq > sinceSeq }
        val retweet = current.retweeted
        val retweetEvent = retweet?.let { rt -> events[rt.id]?.takeIf { it.seq > sinceSeq } }
        if (event == null && retweetEvent == null) continue
        if (event != null && event.seq > maxSeq) maxSeq = event.seq
        if (retweetEvent != null && retweetEvent.seq > maxSeq) maxSeq = retweetEvent.seq
        val nextRetweeted = if (retweetEvent != null) {
            retweet.copy(
                liked = retweetEvent.liked,
                attitudes = retweetEvent.attitudes,
            )
        } else {
            retweet
        }
        items[idx] = current.copy(
            liked = event?.liked ?: current.liked,
            attitudes = event?.attitudes ?: current.attitudes,
            retweeted = nextRetweeted,
        )
    }
    return maxOf(maxSeq, events.values.maxOfOrNull { it.seq } ?: maxSeq)
}

@Composable
private fun TimelinePage(
    nav: NavState,
    store: FeedStore,
    page: Int,
    topInset: Dp,
    emptyText: String,
    listState: LazyListState,
    memory: PageMemory,
) {
    val scope = rememberCoroutineScope()
    val pullState = rememberPullToRefreshState()

    LaunchedEffect(store) {
        val previous = memory.store
        memory.store = store
        // 滑走会把整页拆掉，滑回来是重新组合；位置记在 LazyListState 里，只有这一格换成了别的
        // 流（换筛选）才该从头来。
        if (previous !== store) {
            memory.generation = store.generation
            memory.seen = store.loaded
            if (previous != null) listState.scrollToItem(0)
        }
        if (!store.loaded) store.loadInitial()
    }
    // Every completed load of a fresh page lands the reader on the first card, including a
    // refresh started from the bottom accessory while scrolled deep in the list. 滑回来时
    // generation 没变，位置要留着，不能跟着再回一次顶。
    LaunchedEffect(store.generation) {
        if (store.generation > memory.generation) {
            memory.generation = store.generation
            // 第一次装载不算刷新：这一页要么本来就停在第一条，要么刚被顶到模糊的下沿，
            // 两种位置都不该再被拉回顶部。
            if (memory.seen) {
                if (store.reverseActive) {
                    // 逆序浏览不回顶：落到未读里最旧的一条，从那往上按时间顺序读；
                    // 没有新微博时锚点为空，位置原样不动。
                    val anchorId = store.takePendingReverseAnchor()
                    if (anchorId != null) {
                        val target = store.entryKeys().indexOf(anchorId)
                        if (target >= 0) listState.scrollToItem(target)
                    }
                } else {
                    listState.glideToTop()
                }
            }
            memory.seen = true
        }
    }
    SyncDeletedStatuses(store)
    LaunchedEffect(store.gapRestoreGeneration) {
        val restore = store.takePendingGapRestore() ?: return@LaunchedEffect
        val total = store.entryCount()
        if (restore.targetIndex in 0 until total) {
            listState.scrollToItem(restore.targetIndex, 0)
            listState.scrollBy(-restore.itemOffset.toFloat())
        }
    }
    LaunchedEffect(listState, store) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { last ->
                val total = store.entryCount()
                if (last >= total - 2 && store.items.isNotEmpty()) store.loadMore()
            }
    }
    // 快照恢复之后落回上次停下的那张卡片。只落一次：之后的位置归 LazyListState 自己管。
    // 落位之前不能开始记位置：那一刻列表还是空的，(0,0) 会把存档里的位置直接盖掉。
    var scrollReady by remember(store) { mutableStateOf(false) }
    LaunchedEffect(store, store.loaded) {
        if (!store.loaded) return@LaunchedEffect
        // 从快照填回来的列表算「已经看过」：下一次刷新要回到顶部，不能把人留在旧位置上。
        if (store.resumed) memory.seen = true
        val target = store.takePendingScroll()
        if (target != null) {
            val last = store.entryCount() - 1
            if (last >= 0) listState.scrollToItem(target.first.coerceIn(0, last), target.second)
        }
        scrollReady = true
    }
    // 停在哪要记住：进程被杀或切换账号后再回来，快照填好就直接落到这里。滚动中不写，停稳一会儿再写，
    // 离开页面或切换账号时立刻补写一次，避免刚停下来就切号丢失位置。
    val scrollOwner = remember(store) { store.owner() }
    LaunchedEffect(listState, store, scrollReady, scrollOwner) {
        if (!store.resumable || !scrollReady) return@LaunchedEffect
        snapshotFlow {
            Triple(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
                listState.isScrollInProgress,
            )
        }.collectLatest { (index, offset, scrolling) ->
            if (scrolling) return@collectLatest
            delay(ScrollSaveDelayMillis)
            App.settings.applyFeedScroll(scrollOwner, store.key, index, offset)
        }
    }
    DisposableEffect(listState, store, scrollReady, scrollOwner) {
        onDispose {
            if (store.resumable && scrollReady) {
                App.settings.applyFeedScroll(
                    scrollOwner,
                    store.key,
                    listState.firstVisibleItemIndex,
                    listState.firstVisibleItemScrollOffset,
                )
            }
        }
    }

    PullToRefresh(
        isRefreshing = store.refreshing,
        onRefresh = { scope.launch { store.refresh() } },
        modifier = Modifier.fillMaxSize().testTag("feed_page_$page"),
        pullToRefreshState = pullState,
        contentPadding = PaddingValues(top = topInset),
        refreshTexts = FullPageRefreshTexts,
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().scrollEndHaptic().overScrollVertical(),
            contentPadding = PaddingValues(
                start = 0.dp,
                top = topInset + 16.dp,
                end = 0.dp,
                bottom = 96.dp + navBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            if (store.items.isEmpty()) {
                item {
                    when {
                        store.refreshing -> LoadingState()
                        store.error != null -> ErrorState(store.error!!) {
                            scope.launch { store.refresh() }
                        }
                        store.loaded -> EmptyState(emptyText)
                        else -> LoadingState()
                    }
                }
            }
            val entries = store.entries()
            itemsIndexed(
                items = entries,
                key = { _, entry -> entry.key },
                contentType = { _, entry ->
                    when (entry) {
                        is FeedEntry.Gap -> "gap"
                        is FeedEntry.ReadMarker -> "read_marker"
                        is FeedEntry.Post -> "post"
                    }
                },
            ) { entryIndex, entry ->
                when (entry) {
                    is FeedEntry.Gap -> {
                        FeedGapCard(
                            gap = entry.gap,
                            modifier = Modifier,
                            onClick = { scope.launch { store.loadGap(entry.gap.id) } },
                        )
                    }
                    is FeedEntry.ReadMarker -> {
                        FeedReadMarker(
                            refreshing = store.refreshing,
                            onClick = { scope.launch { store.refresh() } },
                        )
                    }
                    is FeedEntry.Post -> {
                        val status = entry.status
                        val index = entry.statusIndex
                        StatusCard(
                            status = status,
                            modifier = Modifier.testTag("feed_card_$index"),
                            onOpen = { nav.push(Route.Detail(status.id, status.mid, store.readOnly)) },
                            onUser = { nav.push(Route.Profile(it.id)) },
                            onImage = { pics, i -> nav.push(Route.Images(pics, i)) },
                            onVideo = { nav.push(Route.Video(it.url, it.title, it.isLive, it.altUrl, it.oid)) },
                            onLike = { anchor -> scope.launch { store.like(index, anchor) } },
                            onRepost = { App.requestRepost(status) },
                            onComment = { App.requestComment(status) },
                            actionsEnabled = !store.readOnly,
                            onOpenQuoted = { quoted ->
                                nav.push(Route.Detail(quoted.id, quoted.mid, store.readOnly))
                            },
                        )
                    }
                }
            }
            if (store.items.isNotEmpty()) {
                item {
                    if (store.loading) {
                        LoadingState()
                    } else if (store.end) {
                        Text(
                            text = "没有更多了",
                            color = MiuixTheme.colorScheme.onSurfaceSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * `LazyListState.animateScrollToItem` teleports when the target is more than one item away, so a
 * "back to top" from deep in the feed looks like a cut. This drives the scroll frame by frame
 * instead, at a speed chosen so the whole trip takes roughly [GlideSeconds].
 */
private suspend fun LazyListState.glideToTop() {
    if (firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0) return

    // Item heights are only known once measured; the visible ones give a good average for the
    // off-screen stretch above the viewport.
    val visible = layoutInfo.visibleItemsInfo
    val averageHeight = visible.map { it.size }.average().toFloat().takeIf { it > 0f } ?: 800f
    val estimated = firstVisibleItemIndex * averageHeight + firstVisibleItemScrollOffset
    val speed = (estimated / GlideSeconds).coerceIn(MinGlideSpeed, MaxGlideSpeed)

    val started = withFrameNanos { it }
    var last = started
    while (true) {
        val now = withFrameNanos { it }
        val elapsed = (now - started) / 1_000_000_000f
        val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
        last = now

        val rampIn = (elapsed / 0.08f).coerceIn(0f, 1f)
        // Only the last few hundred pixels ease out; a long tail would make the trip feel slow.
        val settle = if (firstVisibleItemIndex == 0) {
            (0.55f + 0.45f * (firstVisibleItemScrollOffset / 300f)).coerceIn(0.55f, 1f)
        } else {
            1f
        }
        scrollBy(-speed * rampIn * settle * dt)

        if (firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0) return
        if (elapsed > GlideSeconds * 2f) {
            scrollToItem(0)
            return
        }
    }
}

@Composable
private fun FeedGapCard(
    gap: FeedGap,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("feed_gap_${gap.id}")
            .then(if (gap.loading) Modifier else Modifier.clickable(onClick = onClick))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
            if (gap.loading) {
                MiboRefreshSpinner(size = 16.dp, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "正在加载中间未读微博…",
                    color = scheme.onSurfaceSecondary,
                    fontSize = 13.sp,
                )
            } else if (gap.error != null) {
                Text(
                    text = "加载失败（${gap.error}），点击重试",
                    color = scheme.error,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            } else {
                val label = if (gap.loadedCount > 0) {
                    "已补拉 ${gap.loadedCount} 条 · 点击继续加载未读微博"
                } else {
                    "点击加载中间未读微博"
                }
                Text(
                    text = label,
                    color = scheme.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
    }
}

/**
 * 「上次阅读到这里，点击刷新」分割标记：左右横线 + 居中文字，无外框。
 */
@Composable
private fun FeedReadMarker(
    refreshing: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("feed_read_marker")
            .then(if (refreshing) Modifier else Modifier.clickable(onClick = onClick))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = scheme.dividerLine.copy(alpha = 0.6f),
            thickness = 0.6.dp,
        )
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (refreshing) {
                MiboRefreshSpinner(size = 16.dp, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "正在刷新…",
                    color = scheme.onSurfaceSecondary,
                    fontSize = 13.sp,
                )
            } else {
                Text(
                    text = "上次阅读到这里，点击刷新",
                    color = scheme.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = scheme.dividerLine.copy(alpha = 0.6f),
            thickness = 0.6.dp,
        )
    }
}

/** 刷新头最短可见时间：空列表/命中缓存时也要让界面看到一次 `refreshing = true`。 */
private const val MinRefreshVisibleMillis = 120L

/** 推荐流会话级已见集的上限：够覆盖一次会话的正常刷量，超了丢最早的。 */
private const val SeenStatusCap = 3000

/** 列表停稳多久才记位置：一路划过去只留最后一处。 */
private const val ScrollSaveDelayMillis = 260L

/** 倒序浏览刷新遇断层时自动顺着游标补拉的最多额外页数，避免一直转圈。 */
private const val AutoBridgeMaxExtraPages = 2

/** 判断新页是否与旧块接上的头部样本窗口大小（容忍前几条偶发被删）。 */
private const val HeadOverlapWindow = 15

private const val GlideSeconds = 0.3f
// Short trips still get a visible ride: the floor is low enough that a one-card hop takes about
// GlideSeconds instead of finishing inside a couple of frames.
private const val MinGlideSpeed = 1_200f
private const val MaxGlideSpeed = 28_000f
