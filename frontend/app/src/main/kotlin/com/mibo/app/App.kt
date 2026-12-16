package com.mibo.app

import com.mibo.app.peace.PeacePolicy

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import okhttp3.OkHttpClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import com.mibo.app.data.CacheStore
import com.mibo.app.data.EditDraft
import com.mibo.app.data.FeedSnapshotStore
import com.mibo.app.data.FollowTags
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import com.mibo.app.data.MessageItem
import com.mibo.app.data.NotificationTab
import com.mibo.app.data.ProbeLog
import com.mibo.app.data.Repo
import com.mibo.app.data.Settings
import com.mibo.app.data.Status
import com.mibo.app.data.BlockedAuthor
import com.mibo.app.data.Store
import com.mibo.app.data.SuperTopicStore
import com.mibo.app.screen.hasUnread
import com.mibo.app.data.UpdateInfo
import com.mibo.app.data.Updater
import com.mibo.app.data.User
import com.mibo.app.data.WeiboEmojiBitmaps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.concurrent.atomic.AtomicBoolean

class MiboApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        App.init(this)
        // 崩溃探针尽早装：未捕获异常写 crash_stack.txt 后原样抛出（通知-点赞闪退排查）。
        ProbeLog.installCrashHandler()
        WeiboEmojiBitmaps.attach(this)
        // 表情表先有内置的一整份，这里只是顺手把接口里的新表情补进来；失败就继续用内置表。
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
            .launch {
                // 延迟到首屏 idle 后再补新表情，不与首屏抢连接；面板首开也会主动拉。
                kotlinx.coroutines.delay(10_000)
                runCatching { App.repo.emotions() }
            }
        // 私信附件在 attachment.api.weibo.com 上，不带 cookie 直接 403，
        // 默认加载器拿不到图，气泡就只剩一圈内边距。只给 weibo 域名挂 cookie。
        SingletonImageLoader.setSafe { ctx ->
            ImageLoader.Builder(ctx)
                .components {
                    add(OkHttpNetworkFetcherFactory(callFactory = { App.imageClient }))
                    // GIF/动图 WebP 解码（minSdk 33 走系统 ImageDecoder）；
                    // 不注册时 Coil 只出首帧，gif 在列表里不动。
                    add(GifDecoder.Factory())
                    add(AnimatedImageDecoder.Factory())
                }
                .build()
        }
    }
}

object App {
    lateinit var context: Context
        private set
    lateinit var store: Store
        private set
    lateinit var repo: Repo
        private set
    lateinit var settings: Settings
        private set
    lateinit var cache: CacheStore
        private set

    // 超话统一状态（签到 / 关注 / 本地置顶），账号作用域，切号重置见
    // Repo.resetAccountCaches。常访 recentSuperTopics 仍在 Settings，不合并。
    lateinit var superTopicStore: SuperTopicStore
        private set

    /** 首页时间线的续看快照，见 [FeedSnapshotStore]。 */
    lateinit var snapshots: FeedSnapshotStore
        private set

    fun isRepoReady(): Boolean = ::repo.isInitialized

    /** Coil 专用客户端：微博图床与附件域名补全 Referer/UA 及登录 cookie。 */
    val imageClient: OkHttpClient by lazy {
        OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            val host = req.url.host.lowercase()
            val isWeiboHost = IMAGE_REFERER_HOSTS.any { host == it || host.endsWith(".$it") }
            if (!isWeiboHost) {
                chain.proceed(req)
            } else {
                val referer = if (host == "upload.api.weibo.com" || host == "attachment.api.weibo.com") {
                    "https://api.weibo.com/chat/"
                } else {
                    "https://weibo.com/"
                }
                val builder = req.newBuilder()
                    .header("User-Agent", com.mibo.app.data.Api.WEB_UA)
                    .header("Referer", referer)
                if (host == "weibo.com" || host.endsWith(".weibo.com")) {
                    val cookie = runCatching { repo.desktopCookieOrNull() ?: repo.cookie() }.getOrNull()
                    if (!cookie.isNullOrBlank()) builder.header("Cookie", cookie)
                }
                chain.proceed(builder.build())
            }
        }.build()
    }

    private val IMAGE_REFERER_HOSTS = listOf(
        "sinaimg.cn",
        "sinaimg.com",
        "weibocdn.com",
        "weibo.com",
        "weibo.cn",
    )

    var feedVersion by mutableIntStateOf(0)
        private set

    /**
     * 图片/视频查看器打开计数（嵌套打开不提前恢复）。查看器在场时 MainActivity
     * 把窗口切回 COLOR_MODE_DEFAULT：HDR 窗口会把 SDR 图片整体压暗发灰、截图
     * 色调映射更明显（用户真机对比预览与相册点名），headroom 钳制也压不住；
     * 查看器里没有玻璃高光要亮，关掉零损失，退出后按设置恢复 HDR。
     */
    var mediaViewerCount by mutableIntStateOf(0)
        private set

    val mediaViewerOpen: Boolean get() = mediaViewerCount > 0

    fun onMediaViewerOpened() {
        mediaViewerCount++
    }

    fun onMediaViewerClosed() {
        mediaViewerCount = (mediaViewerCount - 1).coerceAtLeast(0)
    }

    /** `am start --es mibo.route main` 可跳过登录判断直接进主页（调试用）。 */
    var startRoute: String? = null

    /** 待处理的外部深链（流体云/系统跳转传入），由根节点消费后清空。 */
    var pendingDeepLink by mutableStateOf<String?>(null)
        private set
    var deepLinkVersion by mutableIntStateOf(0)
        private set

    /** 热点推送通知点击后待打开热搜页的标记，由首页消费后清空。 */
    var pendingOpenHotSearch by mutableStateOf(false)
        private set

    fun requestOpenHotSearch() {
        pendingOpenHotSearch = true
    }

    fun consumeOpenHotSearch() {
        pendingOpenHotSearch = false
    }

    fun enqueueDeepLink(rawUrl: String?) {
        val trimmed = rawUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return
        pendingDeepLink = trimmed
        deepLinkVersion++
    }

    fun consumeDeepLink(): String? {
        val target = pendingDeepLink
        pendingDeepLink = null
        return target
    }

    /** 正在检查更新：设置页那一行据此换成「正在检查…」。 */
    var checkingUpdate by mutableStateOf(false)
        private set

    /** 查到的新版本；非空时根节点弹更新提示，关掉就清空。 */
    var pendingUpdate by mutableStateOf<UpdateInfo?>(null)
        private set

    fun dismissUpdate() {
        pendingUpdate = null
    }

    /**
     * 查一次更新。[manual] 为 true 时无论有没有结果都给反馈（toast），
     * 自动检查只在真的查到新版本时挂上 [pendingUpdate]。
     */
    suspend fun checkUpdate(manual: Boolean): UpdateInfo? {
        if (checkingUpdate) {
            if (manual) toast("正在检查更新…")
            return pendingUpdate
        }
        checkingUpdate = true
        try {
            val current = Updater.currentVersion(context)
            val info = Updater.latest(current, includePrerelease = settings.acceptPrerelease)
            settings.applyUpdateCheckedAt(System.currentTimeMillis())
            if (info == null) {
                pendingUpdate = null
                if (manual) toast("已是最新版本 $current")
                return null
            }
            pendingUpdate = info
            return info
        } catch (t: Throwable) {
            if (manual) toast(t.message ?: "检查更新失败")
            return null
        } finally {
            checkingUpdate = false
        }
    }

    val feedTopEvents = MutableSharedFlow<Boolean>(extraBufferCapacity = 1)
    /** 只回顶不刷新：逆序浏览开启时悬浮钮的动作（滑回列表起点，不动数据）。 */
    val feedScrollTopEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** 监测新帖专用：只有关注页在看时才回顶刷新，其它页（推荐等）不打扰。 */
    val friendsTopEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val detailRefreshEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val followEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val profileUpdatedEvents = MutableSharedFlow<User>(extraBufferCapacity = 4)
    var profileRenameVersion by mutableIntStateOf(0)
        private set


    fun notifyFollowChanged() {
        followEvents.tryEmit(Unit)
    }

    fun notifyProfileUpdated(user: User) {
        profileUpdatedEvents.tryEmit(user)
    }

    fun notifyProfileRenameUpdated() {
        profileRenameVersion++
    }

    fun notifyPublished() {
        feedVersion++
    }

    /** 「消息」底栏红点：有没看的私信或互动通知时为 true，由 [refreshMessageBadge] 维护。 */
    var hasMessageUnread by mutableStateOf(false)
        private set

    /**
     * 未读消息总数（底栏隐藏「消息」时转移到「我」按钮的 +N 角标用）：
     * 私信部分是各未读会话的服务端 unread 之和（与红点同一份 hasUnread 判定）；
     * 互动通知没有具体计数（只比榜首 id），每个有未读的类别按 1 计。
     */
    var messageUnreadCount by mutableStateOf(0)
        private set

    /**
     * 通知四类（赞/评论/@微博/@评论）各自有没有没看过的，与 [publishMessageBadge]
     * 同一份判定，供消息页「通知」入口与通知页分类读；没有具体计数，只有布尔。
     */
    val notifTabUnread = mutableStateMapOf<NotificationTab, Boolean>()

    /** 通知里任一类有没看过的（消息页「通知」入口行红点用；私信未读不算在这里）。 */
    var hasNotifUnread by mutableStateOf(false)
        private set

    private val badgeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val badgeGate = AtomicBoolean(false)

    /** 红点要查的互动通知类别（与后台轮询 NotifyPollService 同一组；「发出」是自己发的评论，不算未读）。 */
    private val badgeTabs = listOf(
        NotificationTab.Like,
        NotificationTab.Comment,
        NotificationTab.AtWeibo,
        NotificationTab.AtComment,
    )

    /** 最近一次拉到的各类通知榜首 id；与 [Store.notifSeen] 比，对不上就是有没看过的。 */
    private val badgeNotifTops = HashMap<NotificationTab, String>()
    private var badgeDmUnreadCount = 0

    /**
     * 重算「消息」红点（主壳回到最上层时调：启动、回前台、从子页读完返回都走这里）。
     *
     * 私信部分：[dmItems] 给了就用现成列表（消息页已加载时），没给才拉第一页——
     * 客户端通道的分页游标在 Repo 里，列表正用着时不能乱拉第一页把它打乱。
     * 通知部分逐类拉第一页比榜首；从没记过已看榜首的类先静默记下、不点亮
     * （与后台轮询首次只记不报的策略一致，免得被历史通知点亮）。
     * 任一处拉取失败都保留旧结论，不因网络抖动把红点闪没。
     */
    /**
     * 切号/退出登录时调：内存里的榜首与私信未读数是上一个账号的，整批清掉，
     * 红点先熄灭，等新账号第一次拉取后按其自己的已看记录重算，不串号。
     */
    fun onAccountSwitched() {
        badgeNotifTops.clear()
        badgeDmUnreadCount = 0
        publishMessageBadge()
    }

    fun refreshMessageBadge(dmItems: List<MessageItem>? = null) {
        if (!isRepoReady() || repo.guest) {
            badgeDmUnreadCount = 0
            hasMessageUnread = false
            messageUnreadCount = 0
            hasNotifUnread = false
            notifTabUnread.clear()
            return
        }
        if (!badgeGate.compareAndSet(false, true)) return
        val badgeUid = repo.session?.uid.orEmpty()
        badgeScope.launch {
            try {
                if (dmItems != null) {
                    badgeDmUnreadCount = dmItems.unreadMessageCount()
                } else {
                    runCatching { repo.messages(1, force = true) }
                        .getOrNull()
                        ?.let { fresh -> badgeDmUnreadCount = fresh.unreadMessageCount() }
                }
                for (tab in badgeTabs) {
                    // 拉取途中切了号：旧账号的结果整批作废，不写榜首也不记已看。
                    if (repo.session?.uid.orEmpty() != badgeUid) return@launch
                    val page = runCatching { repo.notifications(tab) }.getOrNull() ?: continue
                    val topId = page.statuses.firstOrNull()?.id
                        ?: page.notifications.firstOrNull()?.id
                        ?: continue
                    if (topId.isBlank()) continue
                    badgeNotifTops[tab] = topId
                    if (store.notifSeen(tab.name).isBlank()) {
                        store.markNotifSeen(tab.name, topId)
                    }
                }
                if (repo.session?.uid.orEmpty() == badgeUid) publishMessageBadge()
            } finally {
                badgeGate.set(false)
            }
        }
    }

    /** 消息页列表加载/刷新完调：用已加载的会话重算私信部分（零额外请求）。 */
    fun syncDmUnread(items: List<MessageItem>) {
        badgeDmUnreadCount = items.unreadMessageCount()
        publishMessageBadge()
    }

    /** 未读私信总数：只算 hasUnread 判定为没看的会话，累加其服务端 unread。 */
    private fun List<MessageItem>.unreadMessageCount(): Int =
        sumOf { if (it.hasUnread()) it.unread.coerceAtLeast(1) else 0 }

    /** 通知页某类首屏看过后调：记下已看榜首并重算红点（零额外请求）。 */
    fun markNotificationTabSeen(tab: NotificationTab, topId: String) {
        if (topId.isBlank()) return
        badgeNotifTops[tab] = topId
        store.markNotifSeen(tab.name, topId)
        publishMessageBadge()
    }

    private fun publishMessageBadge() {
        // 逐类判定与原聚合判定同一公式，顺手把每类结论写进 notifTabUnread 供分类红点读。
        var notifUnread = false
        for (tab in badgeTabs) {
            val top = badgeNotifTops[tab]
            val seen = store.notifSeen(tab.name)
            val unread = !top.isNullOrBlank() && seen.isNotBlank() && top != seen
            notifTabUnread[tab] = unread
            if (unread) notifUnread = true
        }
        hasNotifUnread = notifUnread
        // 通知无具体计数，每个有未读的类别按 1 计入总数（见 messageUnreadCount 说明）。
        messageUnreadCount = badgeDmUnreadCount + notifTabUnread.values.count { it }
        hasMessageUnread = messageUnreadCount > 0
    }

    fun requestFeedTop(scrollToTop: Boolean = true) {
        feedTopEvents.tryEmit(scrollToTop)
    }

    fun requestFeedScrollToTop() {
        feedScrollTopEvents.tryEmit(Unit)
    }

    fun requestFriendsTop() {
        friendsTopEvents.tryEmit(Unit)
    }

    fun requestDetailRefresh(statusId: String) {
        if (statusId.isNotBlank()) detailRefreshEvents.tryEmit(statusId)
    }

    /** 应用内 Toast 事件：根节点的玻璃 Toast 宿主订阅显示，替代系统 Toast（系统样式没法做柔光玻璃）。 */
    data class ToastEvent(val message: String, val id: Long)

    var toastEvent by mutableStateOf<ToastEvent?>(null)
        private set

    fun toast(message: String) {
        if (message.isBlank()) return
        toastEvent = ToastEvent(message, System.nanoTime())
    }

    /** 全局玻璃菜单条目：根节点宿主统一渲染成整块柔光玻璃（miuix-glass 的 GlassDropdownPopup）。 */
    data class GlassMenuItem(
        val text: String,
        val summary: String? = null,
        val selected: Boolean = false,
        val icon: ImageVector? = null,
        val danger: Boolean = false,
        val children: List<GlassMenuItem>? = null,
        val onClick: (() -> Unit)? = null,
    )

    /** 一次玻璃菜单请求：锚点窗口坐标 + 条目 + 关闭回调（点外部/返回/选中叶子都会走 dismissGlassMenu）。 */
    data class GlassMenuRequest(
        val anchorBounds: Rect,
        val items: List<GlassMenuItem>,
        val onDismissed: () -> Unit = {},
        val id: Long = 0L,
    )

    var glassMenu by mutableStateOf<GlassMenuRequest?>(null)
        private set

    private var glassMenuSeq = 0L

    fun showGlassMenu(anchorBounds: Rect, items: List<GlassMenuItem>, onDismissed: () -> Unit = {}) {
        if (items.isEmpty()) return
        glassMenuSeq += 1
        glassMenu = GlassMenuRequest(anchorBounds, items, onDismissed, glassMenuSeq)
    }

    fun dismissGlassMenu() {
        val current = glassMenu ?: return
        glassMenu = null
        current.onDismissed()
    }

    /** 信息流里点转发：全局转发框的目标微博，宿主在 Root 渲染（详情页有自己的转发框，不走这里）。 */
    var repostTarget by mutableStateOf<Status?>(null)
        private set

    fun requestRepost(status: Status) {
        if (PeacePolicy.isLocked()) {
            PeacePolicy.recordBlocked("转发微博")
            toast("微博Peace 只读模式已拦截转发")
            return
        }
        if (repo.guest) {
            toast("请先登录")
            return
        }
        repostTarget = status
    }

    fun dismissRepost() {
        repostTarget = null
    }

    /** 信息流里点评论：全局评论框的目标微博，宿主在 Root 渲染（详情页有自己的评论框，不走这里）。 */
    var commentTarget by mutableStateOf<Status?>(null)
        private set

    fun requestComment(status: Status) {
        if (PeacePolicy.isLocked()) {
            PeacePolicy.recordBlocked("发表评论")
            toast("微博Peace 只读模式已拦截评论")
            return
        }
        if (repo.guest) {
            toast("请先登录")
            return
        }
        commentTarget = status
    }

    fun dismissComment() {
        commentTarget = null
    }

    /** 编辑自己微博：卡片菜单点「编辑微博」并通过 Repo.editCheck 后把素材放这里，宿主在 Root 渲染编辑框。 */
    var editTarget by mutableStateOf<EditDraft?>(null)
        private set

    fun requestEdit(draft: EditDraft) {
        if (repo.guest) {
            toast("请先登录")
            return
        }
        editTarget = draft
    }

    fun dismissEdit() {
        editTarget = null
    }

    /** 本地屏蔽的博主：列表给设置页管理，uid 集合给信息流过滤。 */
    var blockedAuthors by mutableStateOf<List<BlockedAuthor>>(emptyList())
        private set
    val blockedAuthorIds: Set<String> get() = blockedAuthors.mapTo(HashSet()) { it.uid }

    /** 某博主刚被屏蔽的事件（uid）：首页信息流据此把已加载的卡片即时移除。 */
    val authorBlockedEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)

    fun blockAuthor(uid: String, name: String) {
        if (uid.isBlank() || blockedAuthors.any { it.uid == uid }) return
        blockedAuthors = blockedAuthors + BlockedAuthor(uid, name)
        store.setBlockedAuthors(blockedAuthors)
        authorBlockedEvents.tryEmit(uid)
    }

    fun unblockAuthor(uid: String) {
        if (blockedAuthors.none { it.uid == uid }) return
        blockedAuthors = blockedAuthors.filterNot { it.uid == uid }
        store.setBlockedAuthors(blockedAuthors)
    }

    /** 本地屏蔽的博文（「不感兴趣」）：名单落盘，id 集合给各列表过滤。 */
    var blockedStatuses by mutableStateOf<List<String>>(emptyList())
        private set
    val blockedStatusIds: Set<String> get() = blockedStatuses.toSet()

    /** 某条博文刚被屏蔽的事件（博文 id）：各列表据此把已加载的卡片即时移除。 */
    val statusBlockedEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)

    fun blockStatus(id: String) {
        if (id.isBlank() || id in blockedStatusIds) return
        blockedStatuses = blockedStatuses + id
        store.setBlockedStatuses(blockedStatuses)
        statusBlockedEvents.tryEmit(id)
    }

    /** 「不感兴趣」抑制的博主 uid 集合：名单存设置（SharedPreferences），推荐流过滤用。 */
    val suppressedAuthorIds: Set<String> get() = settings.suppressedAuthors.toSet()

    /** 某博主刚被「不感兴趣」抑制的事件（uid）：首页据此把推荐流里已加载的该作者博文即时移除。 */
    val authorSuppressedEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)

    fun suppressAuthor(uid: String) {
        if (uid.isBlank() || uid in suppressedAuthorIds) return
        settings.addSuppressedAuthor(uid)
        authorSuppressedEvents.tryEmit(uid)
    }

    /** 点赞前确认的挂起请求：根节点的柔光玻璃对话框宿主渲染它，确认/取消后唤醒等待方。 */
    class LikeConfirmRequest(
        val status: Status,
        val deferred: CompletableDeferred<Boolean>,
        val anchor: Rect? = null,
    )

    var likeConfirm by mutableStateOf<LikeConfirmRequest?>(null)
        private set

    fun resolveLikeConfirm(ok: Boolean) {
        val current = likeConfirm ?: return
        likeConfirm = null
        current.deferred.complete(ok)
    }

    /** 收藏前确认的挂起请求：与点赞确认同理，根节点的柔光玻璃对话框宿主渲染它。 */
    class FavConfirmRequest(
        val status: Status,
        val deferred: CompletableDeferred<Boolean>,
        val anchor: Rect? = null,
    )

    var favConfirm by mutableStateOf<FavConfirmRequest?>(null)
        private set

    fun resolveFavConfirm(ok: Boolean) {
        val current = favConfirm ?: return
        favConfirm = null
        current.deferred.complete(ok)
    }

    /**
     * 收藏前确认闸门：开关关或访客直接放行；已有确认在等时视为取消，防重复弹。
     */
    suspend fun awaitFavoriteConfirm(status: Status, anchor: Rect? = null): Boolean {
        if (!settings.favoriteConfirm || repo.guest) return true
        if (favConfirm != null) return false
        val deferred = CompletableDeferred<Boolean>()
        favConfirm = FavConfirmRequest(status, deferred, anchor)
        return try {
            deferred.await()
        } catch (c: CancellationException) {
            if (favConfirm?.deferred === deferred) favConfirm = null
            throw c
        }
    }

    /**
     * 统一执行微博点赞/取消赞：防重复点击、成功后同步所有列表状态，失败弹出可读提示。
     */
    suspend fun toggleStatusLike(status: Status, anchor: Rect? = null): Status? {
        if (status.id.isBlank() || repo.isLikeInFlight(status.id)) return null
        if (repo.isLikeInFlight(status.id)) return null
        if (!status.liked && settings.likeConfirm && !repo.guest) {
            // 点赞前先弹柔光玻璃确认（取消赞不确认）；已有确认在等时忽略重复点击。
            if (likeConfirm != null) return null
            val deferred = CompletableDeferred<Boolean>()
            likeConfirm = LikeConfirmRequest(status, deferred, anchor)
            try {
                if (!deferred.await()) return null
            } catch (c: CancellationException) {
                if (likeConfirm?.deferred === deferred) likeConfirm = null
                throw c
            }
        }
        return try {
            repo.like(status.id, status.liked)
            val nextLiked = !status.liked
            val nextAttitudes = (status.attitudes + if (status.liked) -1 else 1).coerceAtLeast(0)
            repo.recordStatusLike(status.id, nextLiked, nextAttitudes)
            status.copy(liked = nextLiked, attitudes = nextAttitudes)
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            toast(t.message ?: "操作失败")
            null
        }
    }

    fun init(context: Context) {
        if (this::store.isInitialized) return
        this.context = context.applicationContext
        store = Store(this.context)
        blockedAuthors = store.blockedAuthors()
        blockedStatuses = store.blockedStatuses()
        FollowTags.attach(store)
        cache = CacheStore(this.context)
        snapshots = FeedSnapshotStore(this.context)
        // store 先于 Repo 建：resetAccountCaches 挂了它的 reset，任何时候
        // 调用都不能踩未初始化。uid 现读 Repo 会话，构造时不调用 provider。
        superTopicStore = SuperTopicStore(this.context) {
            if (isRepoReady()) repo.session?.uid else null
        }
        repo = Repo(this.context, store)
        settings = Settings(this.context)
        settings.loadFeedSelectionsFor(repo.session?.uid.orEmpty())
        superTopicStore.ensureLoaded()
    }
}
