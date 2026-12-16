package com.mibo.app.data

import com.mibo.app.peace.PeacePolicy

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import com.mibo.app.App
import com.mibo.app.data.FollowTag
import com.mibo.app.data.FollowTags
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLDecoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** `/api/config` 下发的 st 会过期，过期后写操作一律 403（errno 100006 请求非法）。 */
private const val ST_TTL_MS = 10 * 60 * 1000L

/** 网页会话的心跳间隔：像浏览器一样隔几小时打开一次页面，让服务端重发 SUB。 */
private const val WEB_HEARTBEAT_MS = 6 * 60 * 60 * 1000L

/**
 * 客户端登录的 cookie 多久换一次。参考 Share：6 小时用 `gsid` 换一次新四域 cookie，
 * 远早于 `SUB` 真正过期的时间；就算临时没换成功也有好几天重试窗口。
 */
private const val GSID_TTL_MS = 6 * 60 * 60 * 1000L

/** 续签失败后的最小重试冷却，避免每次列表请求连续打登录接口。 */
private const val CLIENT_REFRESH_COOLDOWN_MS = 60_000L

/** 同一条微博两次点赞之间的最小间隔，低于这个值基本只会换来 20016。 */
private const val LIKE_COOLDOWN_MS = 1500L

/** 连续跨帖点赞的最小间隔，避免快速滑屏连赞把微博频控打满。 */
private const val LIKE_PACING_MS = 400L

/** 特别关注名单缓存时间：名单变动不频繁，翻页时不必每页重拉。 */
private const val SPECIAL_UIDS_TTL_MS = 5 * 60 * 1000L

/** 关注分组列表缓存：分组只在网页版改，开一次「更多」菜单不必每次打一遍 weibo.com。 */
private const val GROUP_FEED_PAGE_SIZE = 25
private const val FOLLOW_GROUPS_TTL_MS = 10 * 60 * 1000L

/** 服务端关注名单缓存的有效期：给推荐流过滤已关注作者用，过期后下一次取数时重拉。 */
private const val FOLLOWED_UIDS_TTL_MS = 10 * 60 * 1000L

/** 关注名单最多翻多少页（每页 20 人）：防异常账号把单次过滤拖成无底洞。 */
private const val FOLLOWED_UIDS_MAX_PAGES = 100

/** `setGroup` 里「未分组」的占位 id：清空分组时也得把它提交回去。 */
private const val UNGROUPED_GID = "0"

/** 分组时间线一页拉多少条，和网页版「我的分组」一致。 */

/** 关注 / 粉丝列表接口固定一页 20 人；粉丝列表按已拉取的条数翻页。 */
private const val RELATION_PAGE_SIZE = 20

/** 特别关注流单次最多回扫多少页关注流、凑够多少条就停。 */
private const val SPECIAL_SCAN_PAGES = 4
private const val SPECIAL_PAGE_SIZE = 12

/** 关注流里扫不到时，最多拼几个特别关注用户的主页时间线兜底。 */
private const val SPECIAL_DIRECT_USERS = 5

/** 一轮拼流最多花多久；到点就用已有结果返回，避免下拉头长时间挂着。 */
private const val SPECIAL_REFRESH_BUDGET_MS = 15_000L

/** 访客身份被拒后多久内不再重领：真要登录的接口也回 -100，不能每次都去领一个新的。 */
private const val VISITOR_RETRY_MS = 60_000L

const val WEIBO_PROFILE_EDIT_URL = "https://weibo.com/set/index"

/** 原生修改头像/背景图受限于当前登录方式或风控时，提示可切到网页版编辑页面。 */
class ProfileWebFallbackException(message: String) : Exception(message)

private const val GUEST_BLOCKED = "纯本地模式看不了这里，登录后可用"
private const val LOGIN_REQUIRED = "纯本地模式不能这样操作，登录后可用"

/** 登录渠道。数字与 Share 账号表里的 `loginType` 对齐：1 网页、4 客户端。 */
const val LOGIN_TYPE_WEB = 1
const val LOGIN_TYPE_CLIENT = 4
private const val WEBIM_SOURCE = "209678993"

/** 「本地关注」每轮并发拉几个人的主页时间线：并发再高容易被微博限流。 */
private const val TAG_FEED_CONCURRENCY = 4

/** 「本地关注」一页给多少条：多个人合并时按全局时间切，不按人切。 */
private const val TAG_FEED_PAGE_SIZE = 20

/** 为了让页与页之间保持时间序，翻得慢的人最多再补几轮。 */
private const val TAG_FEED_CATCHUP_ROUNDS = 3

/** 游标里表示「这个人已经翻到底」的记号。 */
private const val TAG_CURSOR_END = ""

/** [uid] 为空或不在 [accounts] 里时返回 [current]，否则返回那个账号的 cookie。 */
internal fun pickLocalFollowCookie(uid: String, accounts: List<Account>, current: String?): String? {
    if (uid.isBlank()) return current
    return accounts.firstOrNull { it.uid == uid }?.cookie?.takeIf { it.isNotBlank() } ?: current
}

/**
 * 「本地关注」的翻页游标：uid -> 这个人翻到的 since_id，空串表示他已经没有更早的微博。
 * 存成 JSON 是为了让一条流里每个人各记各的进度。
 */
internal fun encodeTagCursor(next: Map<String, String>): String {
    val o = JSONObject()
    next.forEach { (uid, since) -> o.put(uid, since) }
    return o.toString()
}

/** 解析失败或没游标时返回空表，等于所有人从头拉一遍。 */
internal fun parseTagCursor(cursor: String?): Map<String, String> {
    if (cursor.isNullOrBlank()) return emptyMap()
    val o = runCatching { JSONObject(cursor) }.getOrNull() ?: return emptyMap()
    val out = LinkedHashMap<String, String>()
    o.keys().forEach { uid -> out[uid] = o.optString(uid) }
    return out
}

/** 合并后的第 [size] 条微博的 id，作为这一页的时间切点；条数不够时没有切点。 */
private fun tagFeedCut(fetched: Map<String, List<Status>>, size: Int): Long? =
    fetched.values.asSequence()
        .flatten()
        .mapNotNull { it.id.toLongOrNull() }
        .sortedDescending()
        .elementAtOrNull(size - 1)

/**
 * 网页版分组表：分类下每一项的 `group` 才是分组，`gid` 是分组 id、`title` 是名字。
 *
 * 只认「我的分组」——用户自己在微博里建的分组都在这里，`groupstimeline` 也只认这批 gid。
 * 「默认分组」里是全部关注 / 最新微博 / 原创这些微博内置的固定组（它们的 gid 传给
 * `groupstimeline` 会直接回「列表不存在」），而且都有各自的入口了，不能混进来。
 * 特别关注 / 互相关注 / 悄悄关注 虽然也在分组表里，但首页已各有一个入口，跳过不重复列。
 */
internal fun parseFollowGroups(root: JSONObject?): List<FollowGroup> {
    val categories = root?.optJSONArray("groups") ?: return emptyList()
    val groups = LinkedHashMap<String, FollowGroup>()
    for (i in 0 until categories.length()) {
        val category = categories.optJSONObject(i) ?: continue
        if (category.str("title") != "我的分组") continue
        val items = category.optJSONArray("group") ?: continue
        for (j in 0 until items.length()) {
            val item = items.optJSONObject(j) ?: continue
            val gid = item.str("gid").ifBlank { item.str("id") }
            val title = item.str("title")
            if (gid.isBlank() || title.isBlank()) continue
            if (title == "特别关注" || title == "互相关注" || title == "悄悄关注") continue
            groups.putIfAbsent(gid, FollowGroup(gid, title))
        }
    }
    return groups.values.toList()
}

/** `setGroup` 的 `list_ids` / `origin_list_ids`：空选择落成 `0`（未分组），别传空串。 */
internal fun groupIdsParam(ids: List<String>): String =
    ids.filter { it.isNotBlank() }.joinToString(",").ifBlank { UNGROUPED_GID }

/** 客户端通道 `groups/members_add` / `groups/members_destroy` 表单：参数名必须是单数 `uid`，传 `uids` 会直接报「参数错误」。 */
internal fun clientGroupMemberForm(listId: String, uid: String): Map<String, String> =
    mapOf("list_id" to listId, "uid" to uid)

/** 计算关注分组变更：返回 `(需要加入的 gid, 需要移出的 gid)`，并自动过滤空串与已删除的分组。 */
internal fun diffProfileGroupIds(
    selected: List<String>,
    origin: List<String>,
    deleted: Set<String> = emptySet(),
): Pair<Set<String>, Set<String>> {
    val target = selected.asSequence().filter { it.isNotBlank() && it !in deleted }.toSet()
    val current = origin.asSequence().filter { it.isNotBlank() && it !in deleted }.toSet()
    return (target - current) to (current - target)
}

/**
 * `ajax/profile/getGroupList` 的分组 id 列表。
 *
 * 网页版换过结构：`data` 有时是数组，有时是 `data.lists`；两种都认。
 * `id=0` 是「未分组」占位，不能提交回去。
 */
internal fun parseGroupIds(root: JSONObject?): List<String> {
    val data = root?.opt("data") ?: return emptyList()
    val arr = when (data) {
        is JSONArray -> data
        is JSONObject -> data.optJSONArray("lists") ?: JSONArray()
        else -> JSONArray()
    }
    val ids = LinkedHashSet<String>()
    for (i in 0 until arr.length()) {
        val item = arr.optJSONObject(i) ?: continue
        val gid = item.str("idstr").ifBlank { item.str("id") }
        if (gid.isNotBlank() && gid != "0") ids.add(gid)
    }
    return ids.toList()
}

/** 网页版「基本资料」(`ajax/profile/detail`) 的白名单解析：字段名换过几轮，缺了就留空。 */
internal fun parseProfileDetail(data: JSONObject?): ProfileDetail {
    if (data == null) return ProfileDetail()
    fun value(key: String): Any? = data.opt(key)?.takeIf { it != JSONObject.NULL }
    fun text(key: String): String = (value(key) as? String)?.trim().orEmpty()
    fun structured(key: String): String = when (val v = value(key)) {
        is String -> v.trim()
        is JSONObject -> v.str("name").ifBlank { v.str("school") }.ifBlank { v.str("title") }
        else -> ""
    }
    val created = when (val v = value("created_at")) {
        is Number -> runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(v.toLong() * 1000))
        }.getOrDefault("")
        is String -> v.trim()
        else -> ""
    }
    val labels = buildList {
        val arr = data.optJSONArray("labels") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val item = arr.opt(i)
            val name = when (item) {
                is JSONObject -> item.str("name").ifBlank { item.str("title") }
                is String -> item
                else -> ""
            }
            if (name.isNotBlank()) add(name)
        }
    }
    val credit = data.optJSONObject("sunshine_credit")?.str("level").orEmpty()
        .ifBlank { data.str("sunshine_credit") }
    return ProfileDetail(
        gender = when (text("gender").lowercase()) {
            "m", "male" -> "男"
            "f", "female" -> "女"
            else -> ""
        },
        birthday = text("birthday"),
        location = text("location"),
        ipLocation = text("ip_location"),
        createdAt = created,
        education = structured("education"),
        company = structured("company"),
        credit = credit,
        labels = labels,
        description = text("description"),
    )
}

/** 一个人这一轮拉到的最旧一条的 id。 */
private fun oldestStatusId(items: List<Status>?): Long? =
    items?.mapNotNull { it.id.toLongOrNull() }?.minOrNull()

/**
 * 微博搜索结果的排序。[type] 是微博搜索频道表里给的值：
 * 综合 `type=1`、实时 `type=61`、热门 `type=60`。
 */
enum class SearchSort(val label: String, val type: Int) {
    Comprehensive("综合", 1),
    Latest("最新", 61),
    Hot("最热", 60),
}

/** 话题详情页顶部分类标签，对应微博搜索频道 `100103type=X`。 */
enum class TopicChannel(val label: String, val type: Int) {
    Comprehensive("综合", 1),
    Latest("实时", 61),
    Pictures("图片", 63),
    Videos("视频", 64),
    Following("关注", 62),
    Hot("热门", 60),
}

class Repo(private val context: Context, private val store: Store) {

    /** 续期要串行：冷启动和并发请求可能同时看到需要续签的 gsid。 */
    private val clientRefreshLock = Mutex()

    @Volatile
    private var lastClientRefreshFailAt: Long = 0L

    @Volatile
    var session: Session? = store.session()
        private set

    @Volatile
    private var cachedConfig: Config? = null

    @Volatile
    private var configCookie: String? = null

    @Volatile
    private var cachedConfigAt: Long = 0L

    /** 访客 cookie：没登录时所有只读请求都带它，见 [get]。 */
    @Volatile
    private var visitorCookie: String? = store.visitorCookie()

    @Volatile
    private var visitorAt: Long = 0L

    /**
     * 全量访客 cookie（带 `XSRF-TOKEN`，WebView 铸造得来）：普通访客身份只有 SUB/SUBP，
     * hotflow 这类要令牌的接口在访客态得靠它，见 [visitorFullFor]。
     */
    @Volatile
    private var visitorFullCookie: String? = store.visitorFullCookie()

    @Volatile
    private var visitorMintAt: Long = 0L

    /** 铸造要挂起等 UI 层 WebView 跑完，慢于普通重领，单独一把锁免得堵住 [visitorFor]。 */
    private val visitorMintLock = Mutex()

    @Volatile
    private var clientMessagesNextCursor: String = "0"

    private val relationCursors = java.util.concurrent.ConcurrentHashMap<String, String>()

    private val uploadedContainerMedia =
        java.util.concurrent.ConcurrentHashMap<String, ContainerApi.UploadedMedia>()

    private val visitorLock = Mutex()

    /** 全局本地收藏状态：跨多账号与纯本地模式共用，切号与登出均保留。冷启动异步装载，不压首帧。 */
    val localFavoriteIds = mutableStateMapOf<String, Boolean>()

    @Volatile
    private var favoritesLoaded = false
    private val favoritesRemovedBeforeLoad = mutableSetOf<String>()

    var favoritesVersion by mutableIntStateOf(0)
        private set

    init {
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
            .launch {
                val loaded = runCatching { store.favorites() }.getOrDefault(emptyList())
                synchronized(favoritesRemovedBeforeLoad) {
                    loaded.forEach { if (it.id !in favoritesRemovedBeforeLoad) localFavoriteIds[it.id] = true }
                    favoritesLoaded = true
                }
                favoritesVersion++
            }
    }

    val deletedStatusIds = mutableStateMapOf<String, Boolean>()

    var deletedVersion by mutableIntStateOf(0)
        private set

    // 本机刚改过可见范围的微博（id 与 mid 两键同值）：列表与详情里的卡片副本
    // 还是改之前的 visible，靠这份覆盖即时显示新范围，等下次刷新拿到服务端
    // 新本体后自然一致。只存本进程，不落盘。
    val visibilityOverrides = mutableStateMapOf<String, StatusVisibility>()

    var visibilityVersion by mutableIntStateOf(0)
        private set

    fun visibilityOverride(id: String, mid: String = ""): StatusVisibility? =
        visibilityOverrides[id] ?: mid.takeIf { it.isNotBlank() }?.let { visibilityOverrides[it] }

    data class StatusLikeEvent(
        val id: String,
        val liked: Boolean,
        val attitudes: Int,
        val seq: Long,
    )

    val statusLikeEvents = mutableStateMapOf<String, StatusLikeEvent>()

    var likeVersion by mutableIntStateOf(0)
        private set

    private var likeEventSeq: Long = 0L

    fun currentLikeSeq(): Long = likeEventSeq

    fun recordStatusLike(id: String, liked: Boolean, attitudes: Int) {
        if (id.isBlank()) return
        if (statusLikeEvents.size > 400) {
            statusLikeEvents.entries
                .sortedBy { it.value.seq }
                .take(100)
                .map { it.key }
                .forEach { statusLikeEvents.remove(it) }
        }
        val seq = ++likeEventSeq
        statusLikeEvents[id] = StatusLikeEvent(id, liked, attitudes, seq)
        likeVersion++
    }

    @Volatile
    private var cachedEmotionSections: List<EmojiSection> = emptyList()

    @Volatile
    private var cachedEmotionCookie: String? = null

    @Volatile
    private var cachedMentionFriends: List<User> = emptyList()

    @Volatile
    private var cachedMentionUid: String? = null

    @Volatile
    private var cachedHotspotTopics: List<TopicSuggestion> = emptyList()

    init {
        // 网页端每次都可能在响应里滚一份新的 SUB / ALF，收到就收进表里，不进缓存也不去重。
        Api.cookieSink = { url, headers, hadAuthCookie -> absorbCookies(url, headers, hadAuthCookie) }
    }

    /** 读数据用的 cookie：登录了就是账号的，纯本地模式下是访客的（可能还没领到）。 */
    fun cookie(): String? = session?.cookie ?: visitorCookie

    /**
     * 把一次响应里的 `Set-Cookie` 合进当前会话。
     *
     * 这是登录态能留住的关键：网页端靠「隔几天来一次、每次都收回新 cookie」续命，
     * 只读不写的话手里那份只会慢慢过期。纯本地模式下落到访客 cookie 上。
     */
    private fun absorbCookies(url: HttpUrl, setCookies: List<String>, hadAuthCookie: Boolean = true) {
        if (setCookies.isEmpty()) return
        val active = session
        if (active == null) {
            val seed = CookieVault.seed(visitorCookie.orEmpty(), ".${url.host}")
            val merged = CookieVault.absorb(seed, url, setCookies)
            val header = CookieVault.header(merged, "m.weibo.cn")
            if (header.isBlank() || header == visitorCookie) return
            visitorCookie = header
            store.saveVisitorCookie(header)
            return
        }
        // 访客兜底请求没带当前账号 SUB，不能把访客响应的 Set-Cookie（如 MLOGIN=0）并进登录表。
        if (!hadAuthCookie && !url.host.contains("passport", ignoreCase = true)) return
        val base = if (active.cookies.isEmpty()) CookieVault.seed(active.cookie) else active.cookies
        val merged = CookieVault.absorb(base, url, setCookies)
        if (merged == base) return
        store.updateCookies(merged)
        val header = CookieVault.authHeader(merged, "m.weibo.cn")
        if (!header.contains("SUB=")) {
            if (active.loginType == LOGIN_TYPE_CLIENT && active.gsid.isNotBlank()) {
                // 客户端会话还有 gsid 可以换新 cookie，不能清掉 session。
                session = active.copy(cookies = merged, cookie = header)
            } else {
                // 服务端把 SUB 删了就是这个账号被登出了，内存里也立刻降级，别拿空壳继续请求。
                session = null
            }
            return
        }
        session = active.copy(cookies = merged, cookie = header.ifBlank { active.cookie })
        cachedConfig = null
        configCookie = null
        cachedConfigAt = 0L
        cachedEmotionSections = emptyList()
        cachedEmotionCookie = null
        cachedMentionFriends = emptyList()
        cachedMentionUid = null
        cachedHotspotTopics = emptyList()
        clientMobileRejectedSub = null
        clientMobileRejectedAt = 0L
        hotflowCommentIds.clear()
        hotflowReplyCids.clear()
    }

    /**
     * 整表灌进 WebView，对应 Share 的 `C0353Gz.O000000o(account, true)`。
     * 这样一来站内 WebView 用的永远是本地这一份，不会和 App 的登录态各走一路。
     */
    suspend fun injectCookies(cookies: Map<String, String> = session?.cookies.orEmpty()) {
        if (cookies.isEmpty()) return
        withContext(Dispatchers.Main) { CookieVault.inject(cookies) }
    }

    /**
     * 验证码在 WebView 里过完后，UI 层把 CookieManager 里的整表交回来落盘。
     *
     * 登录态：整表就是这个账号的最新 cookie 表（与网页登录完成时同一口径），换上后
     * 清掉 config 缓存与风控拒访标记，让重试走新会话。访客态：过验证换来的身份带
     * XSRF 就存进全量访客槽，只有 SUB 就当普通访客身份刷新。两个方向都只写各自的表，
     * 访客结果绝不并进登录表、登录结果也不动访客槽。
     */
    fun onCaptchaSolved(header: String, table: Map<String, String>) {
        val active = session
        if (active == null) {
            if (header.contains("XSRF-TOKEN=") && header.contains("SUB=")) {
                visitorFullCookie = header
                store.saveVisitorFullCookie(header)
            } else if (header.contains("SUB=")) {
                visitorCookie = header
                store.saveVisitorCookie(header)
            }
            return
        }
        if (table.isEmpty()) return
        val newHeader = CookieVault.authHeader(table, "m.weibo.cn")
        if (!newHeader.contains("SUB=")) return
        store.updateCookies(table)
        session = active.copy(cookies = table, cookie = newHeader)
        App.settings.markCaptchaSolvedToday()
        cachedConfig = null
        configCookie = null
        cachedConfigAt = 0L
        clientMobileRejectedSub = null
        clientMobileRejectedAt = 0L
    }

    fun hasSession(): Boolean =
        session?.let { it.loggedIn || (it.loginType == LOGIN_TYPE_CLIENT && it.gsid.isNotBlank()) } == true

    /** 纯本地模式：没有登录账号，只读浏览，关注全靠本机标记。 */
    val guest: Boolean get() = !hasSession()

    fun isFavorited(id: String): Boolean = id.isNotBlank() && localFavoriteIds[id] == true

    fun isFavorited(status: Status): Boolean = isFavorited(status.id)

    fun isDeleted(id: String): Boolean = id.isNotBlank() && deletedStatusIds[id] == true

    fun toggleLocalFavorite(status: Status): Boolean {
        val nowFavorited = store.toggleFavorite(status)
        if (nowFavorited) localFavoriteIds[status.id] = true else {
            localFavoriteIds.remove(status.id)
            if (!favoritesLoaded) synchronized(favoritesRemovedBeforeLoad) {
                favoritesRemovedBeforeLoad.add(status.id)
            }
        }
        favoritesVersion++
        return nowFavorited
    }

    /** 写操作只认登录账号的 cookie，访客身份发出去只会被拒。 */
    private fun loginCookie(): String =
        session?.takeIf { it.loggedIn }?.cookie ?: throw ApiException(LOGIN_REQUIRED)

    internal fun desktopCookieOrNull(): String? {
        val active = session ?: return visitorCookie
        return CookieVault.desktopAuthHeader(active.cookies, CookieVault.WEIBO_COM)
            .ifBlank { active.cookie }
    }

    @Volatile
    private var clientMobileRejectedSub: String? = null

    @Volatile
    private var clientMobileRejectedAt: Long = 0L

    private fun subFingerprint(cookie: String?): String =
        cookie.orEmpty()
            .split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("SUB=") }
            .orEmpty()

    private fun isClientMobileRejected(cookie: String?): Boolean {
        val sub = subFingerprint(cookie)
        if (sub.isBlank() || sub != clientMobileRejectedSub) return false
        return System.currentTimeMillis() - clientMobileRejectedAt < 10 * 60 * 1000L
    }

    private fun markClientMobileRejected(cookie: String?) {
        val sub = subFingerprint(cookie)
        if (sub.isNotBlank()) {
            clientMobileRejectedSub = sub
            clientMobileRejectedAt = System.currentTimeMillis()
        }
    }

    /**
     * 拒访标记是给登录会话做冷却的，只认当前会话自己的 cookie：访客 cookie 被 hotflow
     * 拒时绝不能打这个标记——访客 SUB 一旦进了冷却表，会连带堵住其他访客兜底读，
     * 而访客身份本来就可以直接重领，不需要冷却。
     */
    private fun markRejectedIfSessionCookie(cookie: String?) {
        if (cookie != null && cookie == session?.cookie) markClientMobileRejected(cookie)
    }

    private fun isPrivateMobileEndpoint(url: String): Boolean =
        url.contains("/feed/friends") ||
            url.contains("/feed/circle") ||
            url.contains("/message/") ||
            url.contains("/api/chat/") ||
            url.contains("/api/config") ||
            url.contains("230267") ||
            url.contains("230869") ||
            url.contains("selfgroupfollow") ||
            url.contains("selffollowed") ||
            url.contains("selffans")

    private suspend fun fetchPublicMobileWithVisitorFallback(url: String, force: Boolean): JSONObject? {
        if (isPrivateMobileEndpoint(url)) return null
        val firstVisitor = runCatching { visitorFor(stale = null) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull() ?: return null
        val vRoot = try {
            Api.get(url, firstVisitor, force)
        } catch (e: ApiHttpException) {
            if (e.code != 432) throw e
            null
        }
        if (vRoot != null && vRoot.optInt("ok", 1) != -100) return vRoot
        val freshVisitor = runCatching { visitorFor(stale = firstVisitor) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull() ?: return null
        if (freshVisitor == firstVisitor) return null
        val vRetry = runCatching { Api.get(url, freshVisitor, force = true) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
        return vRetry?.takeIf { it.optInt("ok", 1) != -100 }
    }

    /** 风控验证码的地址就藏在 `ok:-100` 响应的 `url` 字段里（WeiboX 同口径）；没有就不是验证码。 */
    private fun captchaUrlOf(root: JSONObject): String? {
        if (root.optInt("ok", 1) != -100) return null
        val url = root.optString("url")
        return url.takeIf { it.startsWith("http") && it.contains("captcha", ignoreCase = true) }
    }

    /**
     * 撞到验证码时让用户就地过验证：挂起等 UI 层弹窗处理，过完返回 true，调用方拿
     * （已回写的）新会话重试一次。用户取消或没有 UI 在场返回 false，走原有回落。
     * 只挂公开读路径：私密接口的 -100 多半是真没权限，弹验证码也救不回来。
     */
    private suspend fun solveCaptchaIfAny(root: JSONObject, url: String): Boolean {
        if (isPrivateMobileEndpoint(url)) return false
        val captchaUrl = captchaUrlOf(root) ?: return false
        return CaptchaGate.await(captchaUrl)
    }

    /**
     * 只读请求的统一入口。登录态直接走 [Api.get]；登录态的公开接口遇 `ok:-100` 或 432 时，
     * 客户端会话先按 SUB 指纹冷却/续签，仍被拒或网页登录态被风控拦截时回落到访客身份读取，
     * 避免反复刷 `account/login`、也避免误伤公开页面。
     */
    private suspend fun get(url: String, cookie: String?, force: Boolean = false): JSONObject {
        val active = session
        if (active != null && active.loginType == LOGIN_TYPE_CLIENT && active.gsid.isNotBlank()) {
            val current = session ?: active
            val reqCookie = if (cookie.isNullOrBlank() || cookie == active.cookie) cookie() else cookie
            val skipClientMobile = reqCookie == current.cookie &&
                isClientMobileRejected(current.cookie) &&
                !isPrivateMobileEndpoint(url)
            val root = if (skipClientMobile) {
                JSONObject().put("ok", -100)
            } else {
                try {
                    Api.get(url, reqCookie, force)
                } catch (e: ApiHttpException) {
                    if (e.code != 432) throw e
                    JSONObject().put("ok", -100).put("msg", "HTTP 432")
                }
            }
            if (root.optInt("ok", 1) != -100) return root
            if (!skipClientMobile && reqCookie == current.cookie) {
                if (refreshClientSession(force = true)) {
                    val refreshed = session ?: current
                    val retry = runCatching { Api.get(url, refreshed.cookie, force = true) }.getOrNull()
                    if (retry != null && retry.optInt("ok", 1) != -100) {
                        clientMobileRejectedSub = null
                        return retry
                    }
                    markClientMobileRejected(refreshed.cookie)
                } else {
                    markClientMobileRejected(current.cookie)
                }
            }
            fetchPublicMobileWithVisitorFallback(url, force)?.let { return it }
            return root
        }
        if (active != null || (cookie != null && cookie != visitorCookie)) {
            val root = try {
                Api.get(url, cookie, force)
            } catch (e: ApiHttpException) {
                if (e.code != 432 || isPrivateMobileEndpoint(url)) throw e
                return fetchPublicMobileWithVisitorFallback(url, force) ?: throw e
            }
            if (root.optInt("ok", 1) == -100 && active != null && !isPrivateMobileEndpoint(url)) {
                // 风控验证码先让用户就地过：过完会话已回写，用新 cookie 原地重试一次，
                // 不行再走访客回落。调用方传的是别家账号的 cookie 时不接管，避免串号。
                if ((cookie == null || cookie == active.cookie) && solveCaptchaIfAny(root, url)) {
                    val retry = runCatching { Api.get(url, cookie(), force = true) }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrNull()
                    if (retry != null && retry.optInt("ok", 1) != -100) return retry
                }
                fetchPublicMobileWithVisitorFallback(url, force)?.let { return it }
            }
            return root
        }
        val first = cookie ?: visitorFor(stale = null)
        val root = try {
            Api.get(url, first, force)
        } catch (e: ApiHttpException) {
            if (e.code != 432) throw e
            null
        }
        if (root != null && root.optInt("ok", 1) != -100) return root
        // 访客身份撞验证码：过验证换来的会话已回写进访客槽（带 XSRF 的进全量槽），拿它重试一次；
        // 取消或没过再按老路重领访客身份。
        if (root != null && solveCaptchaIfAny(root, url)) {
            val solvedCookie = visitorFullCookie ?: visitorCookie
            val retry = runCatching { Api.get(url, solvedCookie, force = true) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
            if (retry != null && retry.optInt("ok", 1) != -100) return retry
        }
        val fresh = visitorFor(stale = first)
        if (fresh == first) throw ApiException(GUEST_BLOCKED)
        val retry = Api.get(url, fresh, force = true)
        if (retry.optInt("ok", 1) == -100) throw ApiException(GUEST_BLOCKED)
        return retry
    }

    /** 拿一个可用的访客 cookie；[stale] 是刚被拒的那个，只有它还是当前值时才重领，且一分钟内只领一次。 */
    private suspend fun visitorFor(stale: String?): String = visitorLock.withLock {
        val current = visitorCookie
        if (current != null && current != stale) return@withLock current
        if (current != null && System.currentTimeMillis() - visitorAt < VISITOR_RETRY_MS) return@withLock current
        val fresh = Api.genVisitor()
        store.saveVisitorCookie(fresh)
        visitorCookie = fresh
        visitorAt = System.currentTimeMillis()
        fresh
    }

    /**
     * 拿一份带 XSRF 的全量访客 cookie：落盘有现成的就用，没有才走 WebView 铸造升级路径
     * （经 [VisitorMintGate] 让 UI 层跑 genvisitor2 → incarnate）。铸造慢且要 UI 在场，
     * 失败后一分钟内不再重试，免得每个读不到的页面都去弹一次铸造。只在访客态有意义。
     */
    private suspend fun visitorFullFor(): String? {
        if (session != null) return null
        visitorFullCookie?.let { if (xsrfTokenOf(it) != null) return it }
        return visitorMintLock.withLock {
            visitorFullCookie?.let { if (xsrfTokenOf(it) != null) return@withLock it }
            val now = System.currentTimeMillis()
            if (now - visitorMintAt < VISITOR_RETRY_MS) return@withLock null
            visitorMintAt = now
            val minted = VisitorMintGate.awaitMint() ?: return@withLock null
            if (!minted.contains("SUB=") || xsrfTokenOf(minted) == null) return@withLock null
            visitorFullCookie = minted
            store.saveVisitorFullCookie(minted)
            minted
        }
    }

    /** 全量访客 cookie 被服务端拒后清掉，下次 [visitorFullFor] 重新铸。 */
    private fun clearVisitorFull() {
        visitorFullCookie = null
        store.clearVisitorFullCookie()
    }

    /** 从 cookie 头里拆 `XSRF-TOKEN` 的值；hotflow 等接口要把它经 `X-XSRF-TOKEN` 头单独发。 */
    private fun xsrfTokenOf(cookie: String?): String? =
        cookie.orEmpty()
            .split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("XSRF-TOKEN=") }
            ?.substringAfter('=')
            ?.ifBlank { null }

    fun enterLocalMode() {
        App.settings.applyLocalMode(true)
    }

    /** 切换到已保存账号：客户端登录保留 gsid 以支持无感续签，网页登录保留 cookie 会话。 */
    fun switchAccount(account: Account) {
        resetAccountCaches()
        App.settings.applyLocalMode(false)
        if (account.gsid.isNotBlank()) {
            store.saveClientSession(
                uid = account.uid,
                gsid = account.gsid,
                cookie = account.cookie,
                accessToken = "",
                expires = 0L,
                gsidAt = account.gsidAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
            )
        } else {
            store.saveSession(account.cookie, account.uid)
        }
        session = store.session()
        App.settings.loadFeedSelectionsFor(account.uid)
    }

    fun logout() {
        resetAccountCaches(clearSnapshotsAndScrolls = true)
        ClientLogin.resetValidator()
        store.clearSession()
        session = null
        App.settings.loadFeedSelectionsFor("")
    }

    /**
     * 换账号 / 退出登录时把跟「这个人」绑定的短期接口缓存整批清掉。
     *
     * 关注分组与特别关注名单都带有效期，有效期只对生成它的那个账号成立：不清就会在十分钟内
     * 沿用上一个账号的分组和名单。续看快照与滚动位置已经按账号 UID 分开存放，切号时保留
     * 各自上次的列表与位置，只有主动退出登录才全部清掉。
     */
    private fun resetAccountCaches(
        clearSnapshotsAndScrolls: Boolean = false,
    ) {
        App.cache.clear()
        if (clearSnapshotsAndScrolls) {
            App.snapshots.clear()
            App.settings.clearFeedScrolls()
        } else {
            App.settings.clearLegacyFeedScrolls()
        }
        App.onAccountSwitched()
        // 超话统一状态是账号作用域的：切号 / 登出 / 新登录都在这里清内存，
        // 落盘的已签与置顶按 uid 分键保留，切回来再装载，不串号。
        App.superTopicStore.reset()
        cachedFollowGroups = emptyList()
        cachedFollowGroupsAt = 0L
        cachedCircleGroupId = null
        specialUids = emptySet()
        specialUidsAt = 0L
        cachedConfig = null
        configCookie = null
        cachedConfigAt = 0L
        cachedEmotionSections = emptyList()
        cachedEmotionCookie = null
        cachedMentionFriends = emptyList()
        cachedMentionUid = null
        cachedHotspotTopics = emptyList()
        relationCursors.clear()
        uploadedContainerMedia.clear()
        clientMobileRejectedSub = null
        clientMobileRejectedAt = 0L
        hotflowCommentIds.clear()
        hotflowReplyCids.clear()
        statusLikeEvents.clear()
        likeVersion++
    }

    private suspend fun configFor(cookie: String, force: Boolean = false): Config {
        val fresh = System.currentTimeMillis() - cachedConfigAt < ST_TTL_MS
        if (!force && fresh && cachedConfig != null && configCookie == cookie) return cachedConfig!!
        val root = Api.get("https://m.weibo.cn/api/config", cookie, force = true)
        val data = root.optJSONObject("data")
        val config = Config(
            uid = data?.str("uid").orEmpty(),
            st = data?.str("st").orEmpty(),
            loggedIn = data?.optBoolean("login", false) == true || !data?.str("uid").isNullOrBlank(),
        )
        cachedConfig = config
        configCookie = cookie
        cachedConfigAt = System.currentTimeMillis()
        return config
    }

    suspend fun config(force: Boolean = false): Config {
        val cookie = session?.cookie ?: return Config("", "", false)
        return configFor(cookie, force)
    }

    suspend fun st(): String = config().st

    suspend fun loginWithCookie(
        cookie: String,
        cookies: Map<String, String> = CookieVault.seed(cookie),
    ): Account? {
        val cfg = configFor(cookie, force = true)
        if (!cfg.loggedIn || cfg.uid.isBlank()) return null
        val user = runCatching { profileFor(cookie, cfg.uid, force = true) }.getOrNull()
        resetAccountCaches()
        App.settings.applyLocalMode(false)
        store.saveSession(cookie, cfg.uid, cookies)
        session = store.session()
        App.settings.loadFeedSelectionsFor(session?.uid.orEmpty())
        cachedConfig = cfg
        configCookie = cookie
        cachedConfigAt = System.currentTimeMillis()
        // 网页登录也把 cookie 灌回 WebView：站内打开的页面跟 App 用同一份登录态。
        injectCookies(session?.cookies.orEmpty())
        val account = Account(
            uid = cfg.uid,
            name = user?.name.orEmpty(),
            avatar = user?.avatar.orEmpty(),
            cookie = cookie,
        )
        store.saveAccount(account)
        return account
    }

    sealed interface ClientLoginStep {
        data class Success(val account: Account) : ClientLoginStep
        data class Captcha(val challenge: ClientLogin.CaptchaChallenge) : ClientLoginStep
        data class SafetyVerify(val challenge: ClientLogin.SafetyChallenge) : ClientLoginStep
        data class WebVerify(val url: String, val message: String) : ClientLoginStep
    }

    suspend fun sendLoginCode(phone: String, area: String = "") {
        ClientLogin.sendCode(phone, area)
    }

    /** 账号 + 密码登录首步（Share 方案），可能直接成功或进入登录保护 / 验证码。 */
    suspend fun loginWithPassword(
        account: String,
        password: String,
        cpt: String? = null,
        cptCode: String? = null,
        alt: String? = null,
    ): ClientLoginStep = mapClientOutcome(
        ClientLogin.loginWithPassword(account, password, cpt, cptCode, alt),
    )

    suspend fun sendSafetyVerifyCode(
        phone: ClientLogin.VerifyPhone,
        retcode: String,
    ): ClientLogin.SafetySmsSent = ClientLogin.sendSafetyVerifyCode(phone, retcode)

    suspend fun submitSafetyVerifyCode(
        account: String,
        password: String,
        phone: ClientLogin.VerifyPhone,
        retcode: String,
        number: String,
        smsCode: String,
    ): ClientLoginStep = mapClientOutcome(
        ClientLogin.submitSafetyVerifyCode(account, password, phone, retcode, number, smsCode),
    )

    /**
     * 短信验证码登录（Share 方案）：拿到长期 `gsid` 与四域 Cookie 表，
     * 并用 `m.weibo.cn` 核验一次确认会话可用。
     */
    suspend fun loginWithClient(phone: String, code: String, area: String = ""): Account =
        finishClientLogin(ClientLogin.verify(phone, area, code))

    private suspend fun mapClientOutcome(outcome: ClientLogin.Outcome): ClientLoginStep = when (outcome) {
        is ClientLogin.Outcome.Success -> ClientLoginStep.Success(finishClientLogin(outcome.result))
        is ClientLogin.Outcome.Captcha -> ClientLoginStep.Captcha(outcome.challenge)
        is ClientLogin.Outcome.SafetyVerify -> ClientLoginStep.SafetyVerify(outcome.challenge)
        is ClientLogin.Outcome.WebVerify -> ClientLoginStep.WebVerify(outcome.url, outcome.message)
    }

    private fun isClientChannel(): Boolean =
        session?.let { it.loginType == LOGIN_TYPE_CLIENT && it.gsid.isNotBlank() && it.uid.isNotBlank() } == true

    /** 会话被拒/被风控的错误：客户端容器通道与网页接口的几种常见返回。 */
    private fun isAuthRejection(e: Throwable): Boolean = when (e) {
        is ApiHttpException -> e.code in setOf(401, 403, 418, 432)
        is ApiException -> e.errno == "432" || e.errno in ContainerApi.AUTH_ERRNOS
        else -> false
    }

    /**
     * appkey 授权不足。微博按 appkey 等级放行容器通道的写接口，收紧后返回
     * `40314 / 10005`（`permission denied! Need a high level appkey!`）。
     * 这类错误换 appkey 无解，只能改走网页通道。
     */
    private fun isAppkeyRejection(e: Throwable): Boolean {
        val errno = (e as? ApiException)?.errno
        if (errno == "40314" || errno == "10005") return true
        return e.message?.contains("high level appkey", ignoreCase = true) == true
    }

    private suspend fun <T> withContainerAuth(
        block: suspend (uid: String, gsid: String, aid: String) -> T,
    ): T {
        val active = session?.takeIf {
            it.loginType == LOGIN_TYPE_CLIENT && it.gsid.isNotBlank() && it.uid.isNotBlank()
        } ?: throw ApiException(LOGIN_REQUIRED, errno = "-100")
        val aid = ClientLogin.ensureAid()
        suspend fun retryWithRefreshedSession(): T {
            val refreshed = session?.takeIf { it.gsid.isNotBlank() && it.uid.isNotBlank() }
                ?: throw ApiException(LOGIN_REQUIRED, errno = "-100")
            return block(refreshed.uid, refreshed.gsid, aid)
        }
        return try {
            block(active.uid, active.gsid, aid)
        } catch (e: ApiException) {
            if (e.errno in ContainerApi.AUTH_ERRNOS && refreshClientSession(force = true, bypassCooldown = true)) {
                retryWithRefreshedSession()
            } else {
                throw e
            }
        } catch (e: ApiHttpException) {
            if (e.code in setOf(401, 403, 418, 432) && refreshClientSession(force = true, bypassCooldown = true)) {
                retryWithRefreshedSession()
            } else {
                throw e
            }
        }
    }

    private suspend fun containerGet(path: String, extra: Map<String, String?> = emptyMap()): JSONObject =
        withContainerAuth { uid, gsid, aid -> ContainerApi.get(path, uid, gsid, aid, extra) }

    private suspend fun containerGetRaw(path: String, extra: Map<String, String?> = emptyMap()): String =
        withContainerAuth { uid, gsid, aid -> ContainerApi.getRaw(path, uid, gsid, aid, extra) }

    private suspend fun containerPost(
        path: String,
        form: Map<String, String> = emptyMap(),
        queryExtra: Map<String, String?> = emptyMap(),
    ): JSONObject = withContainerAuth { uid, gsid, aid ->
        ContainerApi.post(path, uid, gsid, aid, form, queryExtra)
    }

    private suspend fun containerPostMultipart(
        path: String,
        parts: Map<String, String> = emptyMap(),
        queryExtra: Map<String, String?> = emptyMap(),
    ): JSONObject = withContainerAuth { uid, gsid, aid ->
        ContainerApi.postMultipart(path, uid, gsid, aid, parts, queryExtra)
    }

    private suspend fun finishClientLogin(result: ClientLogin.Result): Account {
        if (result.uid.isBlank() || result.gsid.isBlank()) throw ApiException("登录失败：缺少客户端会话凭证")
        var effectiveCookies = if (result.cookies.isNotEmpty()) result.cookies else CookieVault.seed(result.cookie)
        var effectiveGsid = result.gsid
        var effectiveCookie = result.cookie
        val aid = ClientLogin.ensureAid()
        val containerUser = runCatching {
            val prof = ContainerApi.get("profile", result.uid, effectiveGsid, aid, mapOf("uid" to result.uid))
            User.from(prof.optJSONObject("userInfo"))
        }.getOrNull()

        var cfg = if (effectiveCookie.isNotBlank()) {
            runCatching { configFor(effectiveCookie, force = true) }.getOrNull() ?: Config("", "", false)
        } else {
            Config("", "", false)
        }
        if (!cfg.loggedIn && effectiveCookie.isNotBlank()) {
            val subPairs = CookieVault.parseHeader(effectiveCookie).filter {
                val key = it.substringBefore('=').trim()
                key == "SUB" || key == "SUBP"
            }
            if (subPairs.isNotEmpty()) {
                val subOnly = CookieVault.joinHeader(subPairs)
                val subCfg = runCatching { configFor(subOnly, force = true) }.getOrNull()
                if (subCfg?.loggedIn == true) {
                    cfg = subCfg
                    effectiveCookie = subOnly
                }
            }
        }
        if (!cfg.loggedIn && containerUser == null) {
            val refreshed = runCatching { ClientLogin.refresh(result.uid, result.gsid) }.getOrNull()
            if (refreshed != null && refreshed.cookie.isNotBlank()) {
                val refCfg = runCatching { configFor(refreshed.cookie, force = true) }.getOrNull()
                if (refCfg?.loggedIn == true) {
                    cfg = refCfg
                    effectiveCookie = refreshed.cookie
                    if (refreshed.gsid.isNotBlank()) effectiveGsid = refreshed.gsid
                    if (refreshed.cookies.isNotEmpty()) effectiveCookies = refreshed.cookies
                }
            }
        }
        val uid = cfg.uid.ifBlank { result.uid }
        val desktopUser = if (containerUser == null && !cfg.loggedIn) {
            runCatching {
                val desktopCookie = CookieVault.desktopAuthHeader(effectiveCookies, "weibo.com")
                val info = Api.getDesktop(
                    "https://weibo.com/ajax/profile/info?uid=$uid",
                    desktopCookie,
                )
                val ok = info.optInt("ok", 0) == 1
                val u = info.optJSONObject("data")?.optJSONObject("user")
                val screen = u?.str("screen_name").orEmpty()
                if (ok && u != null) {
                    User(
                        id = uid,
                        name = screen,
                        avatar = u.str("avatar_large").ifBlank { u.str("profile_image_url") },
                    )
                } else {
                    null
                }
            }.getOrNull()
        } else {
            null
        }
        if (containerUser == null && !cfg.loggedIn && desktopUser == null) {
            throw ApiException("登录成功，但会话验证未通过")
        }
        val user = containerUser
            ?: desktopUser
            ?: runCatching { profileFor(effectiveCookie, uid, force = true) }.getOrNull()
        resetAccountCaches()
        App.settings.applyLocalMode(false)
        val now = System.currentTimeMillis()
        store.saveClientSession(
            uid = uid,
            gsid = effectiveGsid,
            cookie = effectiveCookie,
            accessToken = result.accessToken,
            expires = result.expires,
            cookies = effectiveCookies,
            gsidAt = now,
        )
        session = store.session()
        App.settings.loadFeedSelectionsFor(session?.uid.orEmpty())
        cachedConfig = cfg
        configCookie = effectiveCookie
        cachedConfigAt = now
        lastClientRefreshFailAt = 0L
        injectCookies(session?.cookies.orEmpty())
        val account = Account(
            uid = uid,
            name = user?.name.orEmpty(),
            avatar = user?.avatar.orEmpty(),
            cookie = effectiveCookie,
            gsid = effectiveGsid,
            gsidAt = now,
        )
        store.saveAccount(account)
        return account
    }

    /** 用客户端会话前确认 gsid 还没过期；刚换过不久就直接用缓存。 */
    private suspend fun ensureClientSession(): Boolean {
        val active = session ?: return false
        if (active.loginType != LOGIN_TYPE_CLIENT || active.gsid.isBlank()) return false
        if (System.currentTimeMillis() - active.gsidAt < GSID_TTL_MS) return true
        return refreshClientSession(force = false)
    }

    /**
     * Share 方案核心：拿 `gsid` 调 `account/login` 换回一整套新四域 Cookie，
     * 原地替换本地 `session.json` / `accounts.json` 并灌回 WebView。
     */
    private suspend fun refreshClientSession(force: Boolean, bypassCooldown: Boolean = false): Boolean =
        clientRefreshLock.withLock {
            val active = session ?: return@withLock false
            if (active.loginType != LOGIN_TYPE_CLIENT || active.gsid.isBlank()) return@withLock false
            if (!force && System.currentTimeMillis() - active.gsidAt < GSID_TTL_MS) {
                return@withLock true
            }
            val now = System.currentTimeMillis()
            if (!bypassCooldown && now - lastClientRefreshFailAt < CLIENT_REFRESH_COOLDOWN_MS) {
                return@withLock false
            }
            val attempt = runCatching { ClientLogin.refresh(active.uid, active.gsid) }
            val result = attempt.getOrNull()
            if (result == null || (result.cookie.isBlank() && result.gsid.isBlank())) {
                lastClientRefreshFailAt = System.currentTimeMillis()
                val errCode = (attempt.exceptionOrNull() as? ApiException)?.errno
                if (!active.loggedIn && errCode in setOf("50113002", "-100", "21327", "21315")) {
                    session = null
                }
                return@withLock false
            }
            applyRefreshedClient(active, result)
            true
        }

    private suspend fun applyRefreshedClient(active: Session, result: ClientLogin.Result) {
        lastClientRefreshFailAt = 0L
        val gsid = result.gsid.ifBlank { active.gsid }
        val cookie = result.cookie.ifBlank { active.cookie }
        val cookies = if (result.cookies.isEmpty()) active.cookies else result.cookies
        store.updateClientSession(gsid, cookie, result.accessToken, result.expires, cookies)
        session = store.session()
        App.cache.clear()
        cachedConfig = null
        configCookie = null
        cachedConfigAt = 0L
        injectCookies(cookies)
        val known = store.accounts().firstOrNull { it.uid == active.uid }
        if (known != null) {
            store.saveAccount(
                known.copy(
                    cookie = cookie,
                    gsid = gsid,
                    gsidAt = System.currentTimeMillis(),
                )
            )
        }
    }

    /** 手动触发一次 Share `gsid` 续签，成功返回 null，失败返回原因。 */
    suspend fun refreshClientSessionNow(): String? {
        val active = session ?: return "当前未登录"
        if (active.loginType != LOGIN_TYPE_CLIENT || active.gsid.isBlank()) {
            return "当前为网页登录，请改用客户端登录以获取长期 gsid"
        }
        return runCatching {
            if (refreshClientSession(force = true, bypassCooldown = true)) null else "续签失败，请稍后重试或重新登录"
        }.getOrElse { it.message ?: "续签失败" }
    }

    /**
     * 冷启动时顺手续一次登录态：
     * - 客户端会话（`gsid`）：距上次换 Cookie 超过 [GSID_TTL_MS] 时静默换一套新表；
     * - 网页会话：像浏览器一样打开一次 `m.weibo.cn` 刷新短命 cookie，最后把表灌回 WebView。
     */
    suspend fun refreshSessionIfStale() {
        val active = session ?: return
        if (active.loginType == LOGIN_TYPE_CLIENT && active.gsid.isNotBlank()) {
            if (System.currentTimeMillis() - active.gsidAt >= GSID_TTL_MS) {
                refreshClientSession(force = true, bypassCooldown = true)
            }
        } else if (active.loggedIn) {
            webHeartbeat(active)
        }
        injectCookies(session?.cookies.orEmpty())
    }

    /** 隔几小时才真的打一次，冷启动频繁也不会反复请求。 */
    private suspend fun webHeartbeat(active: Session) {
        if (System.currentTimeMillis() - active.savedAt < WEB_HEARTBEAT_MS) return
        runCatching { Api.getHtml("https://m.weibo.cn/", active.cookie) }
    }

    private val longTextCache = java.util.concurrent.ConcurrentHashMap<String, JSONObject>()

    private fun extractExtendLongContent(ext: JSONObject?): String {
        if (ext == null) return ""
        val payload = ext.optJSONObject("data") ?: ext
        return payload.str("longTextContent")
            .ifBlank { ext.str("longTextContent") }
            .ifBlank { payload.optJSONObject("longText")?.str("longTextContent").orEmpty() }
            .ifBlank { ext.optJSONObject("longText")?.str("longTextContent").orEmpty() }
    }

    private fun applyExtendPayload(target: JSONObject, ext: JSONObject) {
        val payload = ext.optJSONObject("data") ?: ext
        val longContent = extractExtendLongContent(ext)
        if (longContent.isNotBlank()) {
            val longObj = (target.optJSONObject("longText") ?: JSONObject()).apply {
                put("longTextContent", longContent)
            }
            target.put("longText", longObj)
        }
        val extUrls = payload.optJSONArray("url_struct")
            ?: ext.optJSONArray("url_struct")
            ?: payload.optJSONObject("longText")?.optJSONArray("url_struct")
        if (extUrls != null && extUrls.length() > 0) {
            val existing = target.optJSONArray("url_struct")
            if (existing == null || existing.length() == 0) {
                target.put("url_struct", extUrls)
            } else {
                val merged = JSONArray()
                for (i in 0 until existing.length()) merged.put(existing.opt(i))
                for (i in 0 until extUrls.length()) merged.put(extUrls.opt(i))
                target.put("url_struct", merged)
            }
        }
        val extTopics = payload.optJSONArray("topic_struct")
            ?: ext.optJSONArray("topic_struct")
            ?: payload.optJSONObject("longText")?.optJSONArray("topic_struct")
        if (extTopics != null && extTopics.length() > 0) {
            val existing = target.optJSONArray("topic_struct")
            if (existing == null || existing.length() == 0) {
                target.put("topic_struct", extTopics)
            } else {
                val merged = JSONArray()
                for (i in 0 until existing.length()) merged.put(existing.opt(i))
                for (i in 0 until extTopics.length()) merged.put(extTopics.opt(i))
                target.put("topic_struct", merged)
            }
        }
        if (target.optJSONObject("page_info") == null) {
            val extPage = payload.optJSONObject("page_info") ?: ext.optJSONObject("page_info")
            if (extPage != null) target.put("page_info", extPage)
        }
    }

    /**
     * extend 三级通道（容器 extend → 移动端 extend → 桌面 longtext），按 [accept]
     * 逐级验内容：某一级回的是截断版冒充的「假全文」时不停在那一级，继续下一级；
     * 都不过则回第一级的原始结果，交给调用方按自己的口径处置（与旧行为一致）。
     * 默认 [accept] 只看非空，保持既有调用方的行为不变。
     */
    private suspend fun fetchLongTextExtend(
        id: String,
        mid: String,
        accept: (String) -> Boolean = { it.isNotBlank() },
    ): JSONObject? {
        val containerExt = try {
            containerGet("statuses/extend", mapOf("id" to id))
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            null
        }
        if (accept(extractExtendLongContent(containerExt))) return containerExt

        val cookieStr = cookie()
        if (!cookieStr.isNullOrBlank()) {
            val mobileExt = try {
                get(Api.url("https://m.weibo.cn/statuses/extend", mapOf("id" to id)), cookieStr, force = true)
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                null
            }
            if (accept(extractExtendLongContent(mobileExt))) return mobileExt
        }

        val deskCookie = desktopCookieOrNull()
        val queryId = mid.ifBlank { id }
        if (!deskCookie.isNullOrBlank() && queryId.isNotBlank()) {
            val deskExt = try {
                Api.getDesktop(
                    Api.url("https://weibo.com/ajax/statuses/longtext", mapOf("id" to queryId)),
                    deskCookie,
                )
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                null
            }
            if (accept(extractExtendLongContent(deskExt))) return deskExt
        }
        return containerExt
    }

    /**
     * 按需补拉一条长微博的全文 HTML。列表预取只覆盖根博与第一层转发，转发链深处、
     * 桌面/访客通道拿到的截断版靠它兜底：先走 extend 三级通道，还拿不到就用
     * statuses/show（isGetLongText=1 会把全文内联回 longText），最后试移动端 show。
     * 拉不到返回 null，调用方保持截断版展示。
     */
    suspend fun loadLongTextHtml(status: Status): String? {
        val id = status.id
        if (id.isBlank()) return null
        var payload: JSONObject? = null
        var content = ""
        // 某一级通道回来的若是截断版冒充的「假全文」，弃掉继续下一级。判别走
        // isGenuineFullText 的形态判别（候选带截断尾巴、或剥掉尾巴后不比手里这份长），
        // 不再用「须长出 8 字」的长度余量——真全文离截断处只差几个字时会被余量误杀，
        // 表现就是点「展开全文」恒报加载失败。
        fun usable(c: String): Boolean = isGenuineFullText(c, status.textHtml)
        // 被判「假全文」弃掉的候选先留着：里面可能混着第三种结局——正文其实已是
        // 全文，补拉拿回的就是同一份（见函数末尾的已完整判定）。
        val rejected = ArrayList<Pair<String, JSONObject?>>()
        fun rejectIfFake(stage: String) {
            if (content.isNotBlank() && !usable(content)) {
                rejected.add(content to payload)
                content = ""
                payload = null
            }
        }
        val ext = fetchLongTextExtend(id, status.mid) { c -> usable(c) }
        if (ext != null) {
            content = extractExtendLongContent(ext)
            if (content.isNotBlank()) payload = ext.optJSONObject("data") ?: ext
        }
        rejectIfFake("extend")
        if (content.isBlank()) {
            val show = try {
                if (isClientChannel()) {
                    containerGet("statuses/show", mapOf("id" to id, "isGetLongText" to "1"))
                } else {
                    null
                }
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                null
            }
            val showData = show?.optJSONObject("data") ?: show
            val showContent = showData?.optJSONObject("longText")?.str("longTextContent").orEmpty()
            if (showContent.isNotBlank()) {
                content = showContent
                payload = showData
            }
        }
        rejectIfFake("show")
        if (content.isBlank() && !cookie().isNullOrBlank()) {
            val mobile = try {
                get(Api.url("https://m.weibo.cn/statuses/show", mapOf("id" to id)), cookie(), true)
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                null
            }
            val data = mobile?.optJSONObject("data")
            val mobileContent = data?.optJSONObject("longText")?.str("longTextContent").orEmpty()
            if (mobileContent.isNotBlank()) {
                content = mobileContent
                payload = data
            }
        }
        rejectIfFake("mobile")
        if (content.isBlank()) {
            // 第三种结局「已是全文」：某一级候选与手里这份是同一份完整正文
            // （待补是误判：标记假截断漏网、或截断证据只是作者的省略号标点）。
            // 把候选按其 url_struct 格式化后交回调用方换上，入口随之消失、不再
            // 报加载失败；带截断尾巴的假候选在 isAlreadyCompleteText 里过不了，
            // 仍回 null 走原来的失败提示。
            for ((raw, pl) in rejected) {
                val uStruct = pl?.optJSONArray("url_struct")
                    ?: pl?.optJSONObject("longText")?.optJSONArray("url_struct")
                val tStruct = pl?.optJSONArray("topic_struct")
                    ?: pl?.optJSONObject("longText")?.optJSONArray("topic_struct")
                val formatted = enrichSuperTopicLinks(
                    formatContainerTextToHtml(raw, uStruct, tStruct),
                    uStruct,
                )
                if (!isAlreadyCompleteText(formatted, status.textHtml)) continue
                if (longTextCache[id] == null) {
                    if (longTextCache.size > 200) longTextCache.clear()
                    longTextCache[id] = JSONObject().put("longTextContent", raw)
                }
                return formatted
            }
            return null
        }
        if (longTextCache[id] == null) {
            if (longTextCache.size > 200) longTextCache.clear()
            longTextCache[id] = JSONObject().put("longTextContent", content)
        }
        val urlStruct = payload?.optJSONArray("url_struct")
            ?: payload?.optJSONObject("longText")?.optJSONArray("url_struct")
        val topicStruct = payload?.optJSONArray("topic_struct")
            ?: payload?.optJSONObject("longText")?.optJSONArray("topic_struct")
        return enrichSuperTopicLinks(formatContainerTextToHtml(content, urlStruct, topicStruct), urlStruct)
    }

    // 抄 COBO #58：列表路径只套用已缓存长文，不再阻塞等长文网络补全；
    // 未缓存的长文进详情时由 enrichContainerLongTextObjects 真补。
    private fun collectMissingLongTextCandidates(roots: List<JSONObject>): List<Pair<String, JSONObject>> {
        if (!isClientChannel() || roots.isEmpty()) return emptyList()
        val candidates = ArrayList<Pair<String, JSONObject>>()
        val seenIds = HashSet<String>()
        fun collect(obj: JSONObject?) {
            if (obj == null || obj.isPromotedStatus()) return
            val id = obj.str("idstr").ifBlank { obj.str("id") }.ifBlank { obj.str("mid") }
            val needsExtend = (obj.optBoolean("isLongText") || obj.optBoolean("truncated")) &&
                obj.optJSONObject("longText")?.str("longTextContent").isNullOrBlank()
            if (id.isNotBlank() && needsExtend && seenIds.add(id)) {
                val cached = longTextCache[id]
                if (cached != null) {
                    applyExtendPayload(obj, cached)
                } else {
                    candidates.add(id to obj)
                }
            }
        }
        for (root in roots) {
            collect(root)
            collect(root.optJSONObject("retweeted_status"))
        }
        return candidates
    }

    private fun applyCachedLongTextArray(arr: JSONArray?) {
        if (!isClientChannel() || arr == null || arr.length() == 0) return
        val list = ArrayList<JSONObject>(arr.length())
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let(list::add)
        }
        collectMissingLongTextCandidates(list)
    }

    private fun extractMblogsFromCardsRoot(root: JSONObject?): List<JSONObject> {
        if (!isClientChannel() || root == null) return emptyList()
        val mblogs = ArrayList<JSONObject>()
        fun walk(node: Any?) {
            when (node) {
                is JSONObject -> {
                    node.optJSONObject("mblog")?.let(mblogs::add)
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        if (k != "mblog") walk(node.opt(k))
                    }
                }
                is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i))
            }
        }
        walk(root.optJSONArray("cards") ?: root.optJSONObject("data")?.optJSONArray("cards"))
        return mblogs
    }

    private fun applyCachedLongTextCardsRoot(root: JSONObject?) {
        val mblogs = extractMblogsFromCardsRoot(root)
        if (mblogs.isNotEmpty()) collectMissingLongTextCandidates(mblogs)
    }

    private suspend fun enrichContainerLongTextObjects(roots: List<JSONObject>) {
        val candidates = collectMissingLongTextCandidates(roots)
        if (candidates.isEmpty()) return
        coroutineScope {
            val gate = Semaphore(6)
            candidates.map { (id, target) ->
                async {
                    gate.withPermit {
                        val mid = target.str("mid").ifBlank { target.str("mblogid") }
                        val ext = fetchLongTextExtend(id, mid)
                        if (ext != null) {
                            if (extractExtendLongContent(ext).isNotBlank()) {
                                if (longTextCache.size > 200) longTextCache.clear()
                                longTextCache[id] = ext
                            }
                            applyExtendPayload(target, ext)
                        }
                    }
                }
            }.awaitAll()
        }
    }


    private suspend fun parseContainerStatusPage(root: JSONObject, boundaryId: String? = null): FeedPage {
        val arr = root.optJSONArray("statuses") ?: JSONArray()
        applyCachedLongTextArray(arr)
        val rawItems = statusesOf(arr)
        val pageItems = if (boundaryId.isNullOrBlank()) rawItems else rawItems.filter { it.id != boundaryId }
        val items = dropUnfollowedInsertions(pageItems)
        val cursor = root.str("next_cursor_str")
            .ifBlank { root.str("next_cursor") }
            .ifBlank { root.str("max_id") }
            .takeIf { it.isNotBlank() && it != "0" && it != boundaryId }
            ?: items.lastOrNull()?.id?.takeIf { items.size >= 5 }
        return FeedPage(items, cursor)
    }

    /**
     * 关注类时间线（关注/好友圈/特别关注/分组）里混进的未关注博主投放：这类流的作者
     * 本应全是已关注的人，作者明确未关注的整条丢掉——广告和推荐投放都走这条路进来，
     * 光靠 mark/promotion 标记总有漏网的形态。保险：本页没有任何一条标了
     * following=true，说明这批数据没带关注字段，整页不过滤；自己的博永远保留。
     *
     * 另有一条不依赖载荷标记的判定先行：本地关注的人按定义就没有网络关注，他们的博
     * 被服务端插入关注流时，载荷的 following 标记缺失或为假都可能被上面的整页保险
     * 放行，所以先按本地名单反向剔除；载荷明确标了 following=true 的以载荷为准
     * （说明已是真网络关注，不剔）。
     */
    private fun dropUnfollowedInsertions(items: List<Status>): List<Status> {
        val localOnly = FollowTags.uids(FollowTag.Local)
        val visible = if (localOnly.isEmpty()) {
            items
        } else {
            val localSet = localOnly.toSet()
            items.filter { s -> s.user?.id !in localSet || s.user?.following == true }
        }
        if (visible.none { it.user?.following == true }) return visible
        val myUid = session?.uid.orEmpty()
        return visible.filter { s ->
            val u = s.user ?: return@filter true
            u.following || u.id == myUid
        }
    }

    suspend fun container(
        cid: String,
        sinceId: String? = null,
        extra: Map<String, String> = emptyMap(),
        force: Boolean = false,
        cookie: String? = this.cookie(),
        allowClientChannel: Boolean = true,
    ): FeedPage {
        if (allowClientChannel && isClientChannel() && (cookie == null || cookie == this.cookie())) {
            if (cid == "102803" && extra.isEmpty()) {
                val params = LinkedHashMap<String, String?>()
                params["group_id"] = "102803"
                params["refresh_type"] = if (sinceId.isNullOrBlank()) "0" else "1"
                params["count"] = "15"
                params["isGetLongText"] = "1"
                if (!sinceId.isNullOrBlank()) params["max_id"] = sinceId
                val root = containerGet("statuses/unread_hot_timeline", params)
                val arr = root.optJSONArray("statuses") ?: JSONArray()
                applyCachedLongTextArray(arr)
                val items = statusesOf(arr)
                // 游标字段与 friends/timeline 同族：next_cursor_str / next_cursor 优先，
                // max_id 兜底，再不行用本页最后一条的 id 当 max_id 续翻（与
                // parseContainerStatusPage 同一套口径）。旧实现只认 max_id：接口回
                // next_cursor 时游标恒为空，推荐页就永远停在第一页、拉到底不再加载。
                val next = root.str("next_cursor_str")
                    .ifBlank { root.str("next_cursor") }
                    .ifBlank { root.str("max_id") }
                    .takeIf { it.isNotBlank() && it != "0" && it != sinceId }
                    ?: items.lastOrNull()?.id?.takeIf { items.size >= 5 && it != sinceId }
                ProbeLog.appendText(
                    "hot_cursor",
                    "req=${sinceId ?: "-"} next_cursor_str=${root.str("next_cursor_str")} " +
                        "next_cursor=${root.str("next_cursor")} max_id=${root.str("max_id")} " +
                        "items=${items.size} next=${next ?: "-"}",
                )
                return FeedPage(items, next)
            }
            val params = LinkedHashMap<String, String?>()
            params["containerid"] = cid
            if (!sinceId.isNullOrBlank()) params["since_id"] = sinceId
            extra.forEach { (k, v) -> params[k] = v }
            val endpoint = if (cid.startsWith("100103")) "searchall" else "cardlist"
            val root = try {
                containerGet(endpoint, params)
            } catch (e: Throwable) {
                // 客户端会话被风控拦截时搜索整页报错；搜索是公开内容，回落到下面按访客身份读。
                if (!cid.startsWith("100103") || !isAuthRejection(e)) throw e
                null
            }
            if (root != null) {
                applyCachedLongTextCardsRoot(root)
                return parseContainerCards(root)
            }
        }
        val params = LinkedHashMap<String, String?>()
        params["containerid"] = cid
        if (!sinceId.isNullOrBlank()) params["since_id"] = sinceId
        params.putAll(extra)
        val root = get(Api.url("https://m.weibo.cn/api/container/getIndex", params), cookie, force)
        var page = parseCards(root)
        // 推荐容器偶尔不回 cardlistInfo.since_id：游标为空就永远翻不了页。
        // 用本页最后一条的 id 兜底当 since_id 续翻（容器游标本就是末条锚点）。
        if (cid == "102803" && page.sinceId.isNullOrBlank() && page.items.size >= 5) {
            page = page.copy(sinceId = page.items.last().id)
        }
        if (page.items.isEmpty() && root.optInt("ok", 1) != 1) {
            val message = root.str("msg", "加载失败")
            if (message.contains("还没有内容") || message.contains("暂无")) {
                return FeedPage(emptyList(), null)
            }
            throw ApiException(message)
        }
        return page
    }

    /**
     * The "关注" feed. 客户端登录走容器 `statuses/friends/timeline`，网页登录走 `/feed/friends`。
     */
    suspend fun friends(maxId: String? = null, force: Boolean = false): FeedPage {
        if (isClientChannel()) {
            val params = LinkedHashMap<String, String?>()
            params["count"] = "20"
            params["isGetLongText"] = "1"
            if (!maxId.isNullOrBlank()) params["max_id"] = maxId
            val root = containerGet("statuses/friends/timeline", params)
            return parseContainerStatusPage(root, maxId)
        }
        val page = statusFeed("https://m.weibo.cn/feed/friends", maxId, force)
        return page.copy(items = dropUnfollowedInsertions(page.items))
    }

    /** The "好友圈" feed: 客户端登录走 `groups/timeline`（`10009<uid>`），网页登录走 `/feed/circle`。 */
    suspend fun circle(maxId: String? = null, force: Boolean = false): FeedPage {
        if (isClientChannel()) {
            val uid = session?.uid.orEmpty()
            val params = LinkedHashMap<String, String?>()
            params["list_id"] = "10009$uid"
            params["count"] = GROUP_FEED_PAGE_SIZE.toString()
            params["isGetLongText"] = "1"
            if (!maxId.isNullOrBlank()) params["max_id"] = maxId
            val root = containerGet("groups/timeline", params)
            return parseContainerStatusPage(root, maxId)
        }
        val page = statusFeed("https://m.weibo.cn/feed/circle", maxId, force)
        return page.copy(items = dropUnfollowedInsertions(page.items))
    }

    /**
     * The "特别关注" feed.
     */
    suspend fun special(maxId: String? = null, force: Boolean = false): FeedPage {
        if (isClientChannel()) {
            val gid = runCatching {
                findGroupIdByTitle(containerGet("groups/allgroups"), "特别关注")
            }.getOrNull() ?: "4040233714204024"
            val params = LinkedHashMap<String, String?>()
            params["list_id"] = gid
            params["count"] = GROUP_FEED_PAGE_SIZE.toString()
            params["isGetLongText"] = "1"
            if (!maxId.isNullOrBlank()) params["max_id"] = maxId
            val page = parseContainerStatusPage(containerGet("groups/timeline", params), maxId)
            val localUids = FollowTags.uids(FollowTag.Special)
            if (maxId.isNullOrBlank() && localUids.isNotEmpty()) {
                val extra = byUsers(localUids.toSet(), maxId = null, force = force)
                if (extra.items.isNotEmpty()) {
                    val merged = LinkedHashMap<String, Status>()
                    (page.items + extra.items).forEach { merged.putIfAbsent(it.id, it) }
                    val sorted = merged.values.sortedByDescending { it.id.toLongOrNull() ?: 0L }
                    return FeedPage(sorted, page.sinceId)
                }
            }
            return page
        }
        return byUsers(specialFollowUids(force) + FollowTags.uids(FollowTag.Special), maxId, force)
    }

    /** 「悄悄关注」：服务端没有这个名单，就按本机打的「悄悄」标记拼。 */
    suspend fun secret(maxId: String? = null, force: Boolean = false): FeedPage =
        byUsers(FollowTags.uids(FollowTag.Secret).toSet(), maxId, force)

    @Volatile
    private var cachedFollowGroups: List<FollowGroup> = emptyList()

    @Volatile
    private var cachedFollowGroupsAt: Long = 0L

    @Volatile
    private var cachedCircleGroupId: String? = null

    private suspend fun fetchDesktopAllGroups(): JSONObject =
        if (isClientChannel()) {
            containerGet("groups/allgroups")
        } else {
            Api.getDesktop(
                Api.url(
                    "https://weibo.com/ajax/feed/allGroups",
                    mapOf("is_new_segment" to "1", "fetch_hot" to "1"),
                ),
                desktopCookieOrNull(),
            )
        }

    /**
     * 账号里的自建关注分组。
     *
     * 列表在网页版 `ajax/feed/allGroups` 里：「我的分组」是自建分组，「默认分组」放着特别关注、
     * 互相关注这类固定组（这两个已经有单独入口，这里跳过）。纯本地模式拿不到分组，返回空表。
     */
    suspend fun followGroups(force: Boolean = false): List<FollowGroup> {
        if (guest) return emptyList()
        val fresh = System.currentTimeMillis() - cachedFollowGroupsAt < FOLLOW_GROUPS_TTL_MS
        if (!force && fresh) return cachedFollowGroups
        val root = fetchDesktopAllGroups()
        val groups = parseFollowGroups(root)
        cachedFollowGroups = groups
        cachedFollowGroupsAt = System.currentTimeMillis()
        cachedCircleGroupId = findGroupIdByTitle(root, "好友圈", "互相关注")
        return groups
    }

    private fun parseDesktopTimeline(root: JSONObject): FeedPage {
        val statuses = root.optJSONArray("statuses") ?: JSONArray()
        val items = statusesOf(statuses)
        if (items.isEmpty() && root.optInt("ok", 1) != 1) {
            // 网页版两种字段名都出现过：老接口回 msg，新接口回 message。
            val message = root.str("msg").ifBlank { root.str("message") }.ifBlank { "加载失败" }
            if (message.contains("还没有") || message.contains("暂无")) return FeedPage(emptyList(), null)
            throw ApiException(message)
        }
        // 到底时 max_id / since_id 回 0，0 不能再当游标发回去。
        val cursor = root.str("max_id")
            .ifBlank { root.optJSONObject("data")?.str("since_id").orEmpty() }
            .takeIf { it.isNotBlank() && it != "0" }
        return FeedPage(items, cursor)
    }

    /**
     * 某个关注分组的时间线。
     *
     * 走网页版「我的分组」的那条流（`ajax/feed/groupstimeline`）：它是按分组整体排序的，
     * 翻页游标在 `max_id`（部分响应放在 `data.since_id`）。卡片的配图、视频字段
     * [Status.from] 都认，和别处那条流看到的是同一套结构。
     */
    suspend fun groupFeed(gid: String, maxId: String? = null): FeedPage {
        if (gid.isBlank()) return FeedPage(emptyList(), null)
        if (isClientChannel()) {
            val params = LinkedHashMap<String, String?>()
            params["list_id"] = gid
            params["count"] = GROUP_FEED_PAGE_SIZE.toString()
            params["isGetLongText"] = "1"
            if (!maxId.isNullOrBlank()) params["max_id"] = maxId
            return parseContainerStatusPage(containerGet("groups/timeline", params), maxId)
        }
        val params = LinkedHashMap<String, String?>()
        params["list_id"] = gid
        params["refresh"] = "4"
        params["fast_refresh"] = "1"
        params["count"] = GROUP_FEED_PAGE_SIZE.toString()
        if (!maxId.isNullOrBlank()) params["max_id"] = maxId
        val root = try {
            Api.getDesktop(
                Api.url("https://weibo.com/ajax/feed/groupstimeline", params),
                desktopCookieOrNull(),
            )
        } catch (e: ApiHttpException) {
            // 分组在网页版被删掉之后，这个 gid 会回 400「列表不存在」。
            val message = runCatching { JSONObject(e.body).str("message", "") }.getOrDefault("")
            if (message.contains("列表不存在")) throw ApiException("这个分组已经不存在了，在「更多」里换一个")
            throw e
        }
        return parseDesktopTimeline(root)
    }

    /**
     * 「本地关注」：把本机打了「本地」标记的人的主页时间线合并成一条能一直往下翻的流。
     *
     * 游标是「uid -> 这个人翻到哪了」的 JSON，每个人单独记 since_id，才不会因为某个人更新
     * 得多就把别人的旧微博挤掉。合并按全局时间序切页：页尾定在全局第 N 条，谁这一轮还没
     * 翻到这条线就以他为准再补一页——不然下一页会冒出比本页最后一条更新的微博。
     */
    suspend fun localFollows(maxId: String? = null, force: Boolean = false): FeedPage {
        val uids = FollowTags.uids(FollowTag.Local)
        if (uids.isEmpty()) return FeedPage(emptyList(), null)
        val cookie = localFollowCookie()
        val positions = parseTagCursor(maxId)
        val deadline = System.currentTimeMillis() + SPECIAL_REFRESH_BUDGET_MS
        val lock = Mutex()
        val fetched = HashMap<String, MutableList<Status>>()
        val pending = HashMap<String, String?>()
        val done = HashSet<String>()
        uids.forEach { uid ->
            if (positions[uid] == TAG_CURSOR_END) done.add(uid) else pending[uid] = positions[uid]
        }

        suspend fun pull(targets: List<String>) {
            if (targets.isEmpty()) return
            coroutineScope {
                val permits = Semaphore(TAG_FEED_CONCURRENCY)
                targets.map { uid ->
                    async {
                        if (System.currentTimeMillis() > deadline) return@async
                        permits.withPermit {
                            val since = lock.withLock { pending[uid] }
                            val page = runCatching {
                                container("107603$uid", sinceId = since, force = force, cookie = cookie)
                            }.getOrNull() ?: return@withPermit
                            lock.withLock {
                                // 容器里夹带的他人博文（混排/推荐卡的 mblog 也会被解析进来）
                                // 不算这个人的时间线：只收作者就是他本人的，他转发的博
                                // 外层作者仍是他，照收。
                                val own = page.items.filter { it.user?.id == uid }
                                // since_id 是闭区间：边界那条会原样再回来一次，只要更旧的。
                                val cutoff = since?.toLongOrNull()
                                val items = if (cutoff == null) own else own.filter {
                                    (it.id.toLongOrNull() ?: Long.MIN_VALUE) < cutoff
                                }
                                fetched.getOrPut(uid) { ArrayList() }.addAll(items)
                                if (page.sinceId.isNullOrBlank()) {
                                    done.add(uid)
                                    pending.remove(uid)
                                } else {
                                    pending[uid] = page.sinceId
                                }
                            }
                        }
                    }
                }.awaitAll()
            }
        }

        val alive = uids.filter { it !in done }
        pull(alive)
        repeat(TAG_FEED_CATCHUP_ROUNDS - 1) {
            val cut = tagFeedCut(fetched, TAG_FEED_PAGE_SIZE) ?: return@repeat
            val behind = alive.filter { uid ->
                uid !in done && (oldestStatusId(fetched[uid]) ?: Long.MAX_VALUE) > cut
            }
            pull(behind)
        }

        val merged = LinkedHashMap<String, Pair<Status, String>>()
        fetched.forEach { (uid, items) -> items.forEach { merged.putIfAbsent(it.id, it to uid) } }
        val ordered = merged.values.sortedByDescending { it.first.id.toLongOrNull() ?: 0L }
        val page = ordered.take(TAG_FEED_PAGE_SIZE)
        if (page.isEmpty()) return FeedPage(emptyList(), null)

        val emittedOldest = HashMap<String, String>()
        val emittedCount = HashMap<String, Int>()
        page.forEach { (status, uid) ->
            emittedOldest[uid] = status.id
            emittedCount[uid] = (emittedCount[uid] ?: 0) + 1
        }
        val cursor = LinkedHashMap<String, String>()
        for (uid in uids) {
            val total = fetched[uid]?.size ?: 0
            val sent = emittedCount[uid] ?: 0
            val oldest = emittedOldest[uid]
            val old = positions[uid]
            if (uid in done && sent == total) {
                cursor[uid] = TAG_CURSOR_END
            } else if (oldest != null) {
                // 只推到真正发出去的最旧一条；被切在页外的下轮会重新拉，不会漏。
                cursor[uid] = oldest
            } else if (old != null) {
                cursor[uid] = old
            }
        }
        return FeedPage(page.map { it.first }, encodeTagCursor(cursor))
    }

    /**
     * 「本地关注」的取数身份：设置里选了哪个已保存账号就用它的 cookie，
     * 没选、或那个账号已经被删掉，就回到当前登录账号。
     */
    private fun localFollowCookie(): String? =
        if (guest) cookie() else pickLocalFollowCookie(App.settings.localFollowUid, store.accounts(), cookie())

    /**
     * 把一组人的微博拼成一条流。
     *
     * 先扫关注流，按原本的时间序把他们挑出来（这样和「关注」看到的是同一批卡片）；本机标记的
     * 人可能压根不在关注流里，所以再补一次各自的主页时间线，按 id 倒序去重。
     */
    private suspend fun byUsers(
        uids: Set<String>,
        maxId: String?,
        force: Boolean,
        cookie: String? = this.cookie(),
    ): FeedPage {
        if (uids.isEmpty()) return FeedPage(emptyList(), null)
        val kept = LinkedHashMap<String, Status>()
        var cursor = maxId
        var scanned = 0
        // 拼流要发好几次请求，网络半死时一路 25s 超时叠起来，下拉头会挂很久。给整轮一个预算，
        // 到点就用手上已有的返回：宁可比平时少几条，也不能让刷新看起来永远不结束。
        val deadline = System.currentTimeMillis() + SPECIAL_REFRESH_BUDGET_MS
        while (scanned < SPECIAL_SCAN_PAGES && kept.size < SPECIAL_PAGE_SIZE) {
            if (scanned > 0 && System.currentTimeMillis() > deadline) break
            val page = if (cookie == this.cookie()) {
                friends(cursor, force)
            } else {
                statusFeed("https://m.weibo.cn/feed/friends", cursor, force, cookie)
            }
            scanned++
            for (status in page.items) {
                val user = status.user ?: continue
                if (user.id in uids) kept[status.id] = status
            }
            cursor = page.sinceId
            if (cursor.isNullOrBlank()) break
        }
        if (kept.size < SPECIAL_PAGE_SIZE) {
            for (uid in uids.take(SPECIAL_DIRECT_USERS)) {
                if (System.currentTimeMillis() > deadline) break
                val page = runCatching {
                    container("107603$uid", force = force, cookie = cookie)
                }.getOrNull() ?: continue
                // 同 localFollows：容器夹带的他人博文不算他本人的，只收作者是他本人的。
                for (status in page.items) {
                    if (status.user?.id == uid) kept.putIfAbsent(status.id, status)
                }
            }
        }
        val items = kept.values
            .sortedByDescending { it.id.toLongOrNull() ?: 0L }
            .take(SPECIAL_PAGE_SIZE * 2)
        return FeedPage(items, null)
    }

    @Volatile
    private var specialUids: Set<String> = emptySet()

    @Volatile
    private var specialUidsAt: Long = 0L

    /**
     * 特别关注名单。
     *
     * m.weibo.cn 没有现成的「特别关注」容器（231093_-_specialfollow 直接返回 ok:0），
     * 真名单在 weibo.com 的分组表里：先按标题找出「特别关注」这一组的 gid，再用
     * 231093_-_selfgroupfollow_-_<gid> 拉成员；这条挂了就退回分组时间线，只从里面挖 uid。
     */
    private suspend fun specialFollowUids(force: Boolean): Set<String> {
        val fresh = System.currentTimeMillis() - specialUidsAt < SPECIAL_UIDS_TTL_MS
        if (!force && fresh) return specialUids
        val ids = HashSet<String>()
        val gid = runCatching { specialGroupId() }.getOrNull()
        if (!gid.isNullOrBlank()) {
            runCatching {
                val url = Api.url(
                    "https://m.weibo.cn/api/container/getIndex",
                    linkedMapOf<String, String?>("containerid" to "231093_-_selfgroupfollow_-_$gid", "page" to "1"),
                )
                collectUserIds(get(url, cookie(), force), ids)
            }
            if (ids.isEmpty()) {
                runCatching {
                    val root = Api.getDesktop("https://weibo.com/ajax/feed/groupstimeline?list_id=$gid", desktopCookieOrNull())
                    val statuses = root.optJSONArray("statuses") ?: JSONArray()
                    for (i in 0 until statuses.length()) {
                        statuses.optJSONObject(i)
                            ?.optJSONObject("user")
                            ?.str("id")
                            ?.takeIf { it.isNotBlank() }
                            ?.let(ids::add)
                    }
                }
            }
        }
        specialUids = ids
        specialUidsAt = System.currentTimeMillis()
        return ids
    }

    /** 通知过滤用：特别关注名单（服务端名单 + 本地标记），走缓存不强制刷新。 */
    suspend fun specialFollowUidSet(): Set<String> =
        runCatching { specialFollowUids(false) }.getOrDefault(emptySet()) + FollowTags.uids(FollowTag.Special)

    /** weibo.com 分组表里标题为「特别关注」那一组的 gid，4040233714204024 是它的历史固定值。 */
    private suspend fun specialGroupId(): String? =
        findGroupIdByTitle(fetchDesktopAllGroups(), "特别关注")

    private suspend fun circleGroupId(force: Boolean): String? {
        if (!force && !cachedCircleGroupId.isNullOrBlank()) return cachedCircleGroupId
        val root = fetchDesktopAllGroups()
        return findGroupIdByTitle(root, "好友圈", "互相关注").also { cachedCircleGroupId = it }
    }

    private fun findGroupIdByTitle(root: JSONObject?, vararg titles: String): String? {
        val groups = root?.optJSONArray("groups") ?: return null
        for (wanted in titles) {
            for (i in 0 until groups.length()) {
                val items = groups.optJSONObject(i)?.optJSONArray("group") ?: continue
                for (j in 0 until items.length()) {
                    val item = items.optJSONObject(j) ?: continue
                    if (item.str("title") == wanted) {
                        item.str("gid").ifBlank { item.str("id") }.takeIf { it.isNotBlank() }?.let { return it }
                    }
                }
            }
        }
        return null
    }

    /** 卡片里挖用户：关注类容器的 user 可能挂在卡片本身，也可能挂在 mblog 里，统一递归取。 */
    private fun collectUserIds(node: Any?, into: MutableSet<String>) {
        when (node) {
            is JSONObject -> {
                node.optJSONObject("user")?.str("id")?.takeIf { it.isNotBlank() }?.let(into::add)
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (key == "user") continue
                    collectUserIds(node.opt(key), into)
                }
            }
            is JSONArray -> for (i in 0 until node.length()) collectUserIds(node.opt(i), into)
        }
    }

    private suspend fun statusFeed(
        base: String,
        maxId: String?,
        force: Boolean,
        cookie: String? = this.cookie(),
        extra: Map<String, String?> = emptyMap(),
    ): FeedPage {
        val params = LinkedHashMap<String, String?>()
        if (!maxId.isNullOrBlank()) params["max_id"] = maxId
        params.putAll(extra)
        val root = get(Api.url(base, params), cookie, force)
        val data = root.optJSONObject("data")
        if (data == null) {
            if (root.optInt("ok", 1) == 1) return FeedPage(emptyList(), null)
            val message = root.str("msg", "加载失败")
            if (message.contains("还没有内容") || message.contains("暂无")) {
                return FeedPage(emptyList(), null)
            }
            throw ApiException(message)
        }
        if (maxId.isNullOrBlank() && data.opt("statuses") == false) {
            throw ApiException("加载失败", "-100")
        }
        val arr = data.optJSONArray("statuses") ?: JSONArray()
        val items = statusesOf(arr)
        val next = data.str("max_id").ifBlank { data.str("since_id") }
        return FeedPage(items, next.ifBlank { null })
    }

    /**
     * 热搜榜：先走 weibo.com/ajax 榜单（hot_band 系，条目带热度值与上榜时刻）；
     * 拉取失败或回空时回落旧的 m.weibo.cn 容器源（INF 的 hot_band 换源口径，
     * 容器源就是 INF 的回落源；两个源的排名/热度可能有分钟级不一致，不混排）。
     * 我的热搜（mineBand）要登录态：访客读不到时解析为空，同样走回落。
     */
    suspend fun hot(board: HotBoard = HotBoard.Realtime, force: Boolean = false): List<HotItem> {
        val ajax = try {
            parseHotBand(
                Api.getDesktop(
                    "https://weibo.com/ajax/statuses/${board.ajaxPath}",
                    desktopCookieOrNull(),
                ),
                board,
            )
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
            null
        }
        if (!ajax.isNullOrEmpty()) return ajax
        val cid = "106003type=25&t=3&disable_hot=1&filter_type=${board.filterType}"
        if (isClientChannel()) {
            val root = containerGet("page", mapOf("containerid" to cid))
            return parseContainerHotItems(root)
        }
        val cookie = cookie()
        val root = get(
            Api.url(
                "https://m.weibo.cn/api/container/getIndex",
                mapOf("containerid" to cid),
            ),
            cookie,
            force,
        )
        return parseHotItems(root)
    }

    /**
     * #话题# 的头部信息（m.s.weibo.com/ajax_topic/detail，INF 的 topicDetail 口径）：
     * 无鉴权，但必须带该话题自己的 vtopic 页作 Referer，否则服务端回 100001「非法请求」
     * （已实测：带 Referer 回 code 100000 全量数据，不带回 100001）。
     * 非话题词 detail 回空是常态：解析为空时返回 null，调用方整卡不渲染、不报错。
     */
    suspend fun topicDetail(topic: String): TopicInfo? {
        val query = topic.trim()
        if (query.isEmpty()) return null
        val referer = "https://m.s.weibo.com/vtopic/detail_new?q=" +
            java.net.URLEncoder.encode(query, "UTF-8")
        val root = try {
            Api.getDesktop(
                Api.url("https://m.s.weibo.com/ajax_topic/detail", mapOf("q" to query)),
                desktopCookieOrNull(),
                referer,
            )
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
            return null
        }
        if (root.str("code") != "100000") return null
        return parseTopicDetail(root)
    }

    /**
     * 搜索联想词与推荐大V/官方号。
     * 并行拉取联想词条（`page/get_search_suggest` 或 H5 `/api/search/suggest`）与用户检索，
     * 返回关键词列表及最多 3 位匹配的认证大V/官方账号。
     */
    internal suspend fun suggestResult(keyword: String): SearchSuggestResult = coroutineScope {
        val suggestDeferred = async { fetchRawSuggest(keyword) }
        val usersDeferred = async {
            if (keyword.isBlank()) emptyList()
            else runCatching { searchUsers(keyword, page = 1, force = false) }.getOrDefault(emptyList())
        }
        val rawSuggest = suggestDeferred.await()
        val searchedUsers = usersDeferred.await()
        val matchedUsers = filterRecommendedSearchUsers(
            query = keyword,
            users = searchedUsers,
            directRecommendations = rawSuggest.users,
            limit = 3,
        )
        SearchSuggestResult(
            keywords = rawSuggest.keywords,
            users = matchedUsers,
        )
    }

    suspend fun suggest(keyword: String): List<String> = suggestResult(keyword).keywords

    private suspend fun fetchRawSuggest(keyword: String): SearchSuggestResult {
        if (isClientChannel()) {
            val raw = runCatching { containerGetRaw("page/get_search_suggest", mapOf("q" to keyword)) }.getOrNull()
            if (!raw.isNullOrBlank()) {
                val parsed = ContainerApi.parseSearchSuggestResult(raw)
                if (parsed.keywords.isNotEmpty() || parsed.users.isNotEmpty()) return parsed
            }
        }
        val url = Api.url("https://m.weibo.cn/api/search/suggest", mapOf("keyword" to keyword))
        var cookie = cookie() ?: return SearchSuggestResult(emptyList())
        var st = configFor(cookie).st
        var data: JSONObject? = null
        // 这接口会没头没脑地回 ok:0「请求失败」，同一组参数隔一会儿再问一次就出结果，
        // 三试已经够用；访客 cookie 过期时顺手换一个身份再试。
        for (attempt in 0 until 3) {
            if (attempt > 0) delay(150)
            try {
                data = Api.getWithSt(url, cookie, st).optJSONObject("data")
                if (data != null) break
            } catch (e: ApiHttpException) {
                if (e.code != 432 || session != null) return SearchSuggestResult(emptyList())
                cookie = visitorFor(stale = cookie)
                st = configFor(cookie, force = true).st
            }
        }
        val arr = data?.optJSONArray("suggestion") ?: return SearchSuggestResult(emptyList())
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val text = arr.optJSONObject(i)?.str("suggestion").orEmpty()
            if (text.isNotBlank() && text !in out) out.add(text)
        }
        return SearchSuggestResult(out)
    }

    suspend fun superTopic(containerId: String, sinceId: String? = null): SuperTopicPage {
        val id = superTopicId(containerId) ?: throw ApiException("无效的超话地址")
        val cursor = sinceId?.takeIf { it.isNotBlank() }
        if (cursor != null && !cursor.matches(Regex("[0-9]+"))) throw ApiException("无效的超话翻页参数")
        return superTopicTab(id, "${id}_-_feed", cursor)
    }

    suspend fun superTopicTab(
        baseContainerId: String,
        tabContainerId: String,
        cursor: String? = null,
    ): SuperTopicPage {
        val id = superTopicId(baseContainerId) ?: throw ApiException("无效的超话地址")
        if (!hasSession()) throw ApiException("超话需要登录后查看", "-100")
        val tabId = tabContainerId.trim().takeIf { it.lowercase().startsWith(id) } ?: "${id}_-_feed"
        val pageCursor = cursor?.takeIf { it.isNotBlank() }
        val pageNumber = if (pageCursor?.startsWith("page:") == true) {
            pageCursor.removePrefix("page:").toIntOrNull()?.coerceAtLeast(2)
                ?: throw ApiException("无效的超话翻页参数")
        } else null
        val params = buildMap {
            put("containerid", tabId)
            if (pageNumber != null) {
                put("page", pageNumber.toString())
            } else {
                put("since_id", pageCursor)
            }
        }
        if (isClientChannel()) {
            val root = containerGet("page", params)
            val parsed = parseContainerSuperTopic(root, id, tabId, currentPage = pageNumber ?: 1)
            return if (tabId.lowercase().endsWith("_-_video") && parsed.items.isNotEmpty()) {
                hydrateSuperTopicVideoItems(parsed)
            } else {
                parsed
            }
        }
        val root = try {
            get(Api.url("https://m.weibo.cn/api/container/getIndex", params), loginCookie(), force = true)
        } catch (e: ApiHttpException) {
            if (e.code == 432) throw ApiException("超话需要登录后查看", "432")
            throw ApiException("超话加载失败（HTTP ${e.code}）")
        } catch (e: ApiException) {
            if (e.errno == "-100" || e.message == GUEST_BLOCKED) {
                throw ApiException("超话需要登录后查看", "-100")
            }
            throw ApiException("超话加载失败")
        }
        val parsed = if (tabId.equals("${id}_-_feed", ignoreCase = true)) {
            parseSuperTopic(root, id)
        } else {
            parseSuperTopicTab(root, id, tabId, currentPage = pageNumber ?: 1)
        }
        return if (tabId.lowercase().endsWith("_-_video") && parsed.items.isNotEmpty()) {
            hydrateSuperTopicVideoItems(parsed)
        } else {
            parsed
        }
    }

    // 我关注的超话：优先走桌面端 profile/topicContent（只读 data.list，
    // fixedData 推荐整段忽略，去掉 m 容器列表混入推荐的问题）；桌面源
    // 拿不到或为空时回退旧容器路。返回服务端顺序，置顶排序是列表页的
    // 事（store.applyPins），这里不重排，批量签到顺序也不受置顶影响。
    suspend fun followedSuperTopics(): List<TopicItem> {
        if (!hasSession()) return emptyList()
        val desktop = runCatching { followedSuperTopicsFromDesktop() }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
        if (!desktop.isNullOrEmpty()) return desktop
        return followedSuperTopicsFromContainer()
    }

    // 桌面已关注源：逐页取回（上限 6 页防失控），每条回写 store 关注状态。
    // 客户端登录拼出的组合 cookie 未必过桌面鉴权，空结果不算数、交回退路；
    // 真关注为零的账号会多打一次容器请求，容器也空时最终就是空列表。
    private suspend fun followedSuperTopicsFromDesktop(): List<TopicItem> {
        val uid = session?.uid.orEmpty()
        if (uid.isBlank() || desktopCookieOrNull() == null) return emptyList()
        val out = ArrayList<TopicItem>()
        val seen = HashSet<String>()
        var page = 1
        repeat(6) {
            val root = Api.getDesktop(
                Api.url(
                    "https://weibo.com/ajax/profile/topicContent",
                    mapOf("tabid" to "231093_-_chaohua", "page" to page.toString()),
                ),
                desktopCookieOrNull(),
                "https://weibo.com/u/page/follow/$uid/231093_-_chaohua",
            )
            if (page == 1) {
                ProbeLog.appendText(
                    "followed_super_topics_desktop",
                    root.toString().take(3000),
                )
            }
            if (root.optInt("ok", 1) == 0 ||
                root.opt("code")?.toString() == "100003"
            ) {
                return out
            }
            val (items, next) = parseDesktopFollowedSuperTopics(root, page)
            var added = 0
            items.forEach { item ->
                val id = item.containerId ?: return@forEach
                if (seen.add(id)) {
                    out += item
                    added++
                    App.superTopicStore.recordFollow(id, true)
                }
            }
            if (next.isBlank() || added == 0) return out
            page = next.removePrefix("w:").toIntOrNull() ?: return out
        }
        return out
    }

    // 旧容器路（回退）：客户端 cardlist 容器 100803_-_followsuper（官方
    // App 同一数据源），cardlistInfo.since_id 是不透明游标，逐页取回直到
    // 为空（上限 6 页防失控）。第一页原始响应记进实验日志对照形状。
    private suspend fun followedSuperTopicsFromContainer(): List<TopicItem> {
        val out = ArrayList<TopicItem>()
        val seen = HashSet<String>()
        var cursor: String? = null
        repeat(6) {
            val params = buildMap {
                put("containerid", "100803_-_followsuper")
                if (!cursor.isNullOrBlank()) put("since_id", cursor)
            }
            val root = containerGet("cardlist", params)
            if (cursor == null) {
                ProbeLog.appendText("followed_super_topics", root.toString().take(3000))
            }
            val (page, next) = parseFollowedSuperTopics(root)
            page.forEach { item ->
                val id = item.containerId ?: return@forEach
                if (seen.add(id)) {
                    out += item
                    App.superTopicStore.recordFollow(id, true)
                }
            }
            if (next.isBlank() || next == cursor) return out
            cursor = next
        }
        return out
    }

    // 今日是否已签：先问统一 store（账号作用域、北京时间日期键），store
    // 还不知道时回退旧的 Settings 本地日期记录（无 uid 分键的历史数据，
    // 只读不回填，免得把上一个账号的记录写进新账号的 store）。
    fun superTopicCheckedInToday(containerId: String): Boolean {
        App.superTopicStore.checkedIn(containerId)?.let { return it }
        val id = canonicalSuperTopicId(containerId) ?: return false
        return App.settings.isSuperTopicCheckedInToday(id)
    }

    // 签到成功 / 今日已签的统一回写：旧 Settings 记录保留兼容，store 是
    // 跨页真相源（按 uid 加北京时间日期落盘）。
    private fun recordSuperTopicCheckedIn(id: String) {
        App.settings.markSuperTopicCheckin(id)
        App.superTopicStore.recordCheckIn(id, true)
    }

    // 下拉刷新时调：清 store 里缓存的 false 签到状态，他端刚签到的超话
    // 重新探活；true 不清。列表页接线时在刷新动作里调这一句。
    fun clearUncheckedSuperTopicCache() {
        App.superTopicStore.clearUncheckedCache()
    }

    // 桌面 extend 轻量探活（show_recommend=0）：拿真实签到与关注状态并
    // 回写 store。登录失效抛 errno -100，hydrate 据此整批停下。
    suspend fun superTopicExtendState(containerId: String): SuperTopicExtendState? {
        val id = canonicalSuperTopicId(containerId) ?: return null
        if (!hasSession()) return null
        val root = Api.getDesktop(
            Api.url(
                "https://weibo.com/ajax_proxy/chaohua/page/extend",
                mapOf("page_id" to id, "show_recommend" to "0"),
            ),
            desktopCookieOrNull(),
            "https://weibo.com/p/$id/super_index",
        )
        if (root.opt("code")?.toString() == "100003" || root.optInt("ok", 1) == -100) {
            throw ApiException("登录态已失效，请重新登录", "-100")
        }
        val state = parseSuperTopicExtendState(root, id)
        App.superTopicStore.recordExtendState(state)
        return state
    }

    // 给列表里签到状态未知的行后台探活补齐（并发 3，见 store 说明）。
    // 列表页拿到已关注列表后调它，行状态随 store.version 刷新。
    suspend fun hydrateSuperTopicCheckins(topics: List<TopicItem>) {
        if (!hasSession()) return
        App.superTopicStore.hydrateCheckInStates(topics) { id ->
            superTopicExtendState(id)
        }
    }

    // 关注 / 取关超话：桌面 chaohua/page/follow 与 unfollow（现有桌面写
    // 通道 desktopPost），成功后回写 store 关注状态，失败抛原文案。
    suspend fun setSuperTopicFollowing(containerId: String, follow: Boolean) {
        val id = canonicalSuperTopicId(containerId)
            ?: throw ApiException("无效的超话地址")
        if (!hasSession()) throw ApiException("超话关注需要登录", "-100")
        val path = if (follow) {
            "/ajax_proxy/chaohua/page/follow"
        } else {
            "/ajax_proxy/chaohua/page/unfollow"
        }
        val root = desktopPost(
            path,
            form = linkedMapOf("page_id" to id),
            referer = "https://weibo.com/p/$id/super_index",
        )
        ProbeLog.appendText(
            "super_topic_follow",
            "id=$id follow=$follow resp=${root.toString().take(500)}",
        )
        val result = parseSuperTopicFollowResult(root, follow)
        if (!result.ok) {
            throw ApiException(
                result.message.ifBlank { if (follow) "关注失败" else "取消关注失败" },
                if (result.authExpired) "-100" else null,
            )
        }
        App.superTopicStore.recordFollow(id, follow)
    }

    /**
     * 超话签到：客户端网关优先（官方 App 同款 `page/button` 转发 huati 的
     * `mobile/super/active_checkin`，gsid 体系鉴权）；客户端通道本身失败时再走桌面端
     * `p/aj/general/button` 兜底。任一通道报安全验证时，先「预热」探一次桌面 extend
     * 是否其实已签、并重取新鲜的签到链接重试客户端，都消化不掉才弹 CaptchaGate。
     * 成功与「今日已签到」都会把当天日期记进设置，按钮状态当天内保持已签到。
     */
    suspend fun superTopicCheckin(containerId: String): SuperTopicCheckinResult =
        superTopicCheckin(containerId, captchaTried = false)

    private suspend fun superTopicCheckin(
        containerId: String,
        captchaTried: Boolean,
    ): SuperTopicCheckinResult {
        PeacePolicy.requireWritable("超话签到")
        val id = superTopicId(containerId) ?: throw ApiException("无效的超话地址")
        if (!hasSession()) throw ApiException("超话签到需要登录", "-100")
        // 客户端通道的 HTTP 层错误（418 太频繁 / 511 需身份验证）仍按原文案抛出，
        // 其余异常先落成失败结果，给桌面端兜底留机会。
        val result = try {
            clientSuperTopicCheckin(id)
        } catch (e: ApiException) {
            val msg = e.message.orEmpty()
            if (msg.contains("频繁") || msg.contains("身份验证")) throw e
            SuperTopicCheckinResult(false, false, msg.ifBlank { "签到失败" })
        }
        if (result.success || result.alreadyChecked) {
            recordSuperTopicCheckedIn(id)
            return result
        }
        // 中间层：桌面新版 ajax_proxy 通道（COBO 8ad48b52/7d02b4da），带同源
        // Referer 与官网表单字段，排在客户端之后、旧版 legacy 之前。
        val proxy = desktopProxySuperTopicCheckin(id)
        if (proxy != null && (proxy.success || proxy.alreadyChecked)) {
            recordSuperTopicCheckedIn(id)
            return proxy
        }
        // 桌面端兜底通道：客户端撞 appkey 限制/风控时，桌面端可能直接签成。
        // 注意客户端登录拼出的组合 Cookie 不是完整网页 SSO 会话，桌面端历史上恒回
        // 382001（见 supertopic-checkin-research.md），失败只记日志、静默回落客户端结果。
        val desktop = desktopSuperTopicCheckin(id)
        if (desktop != null && (desktop.success || desktop.alreadyChecked)) {
            recordSuperTopicCheckedIn(id)
            return desktop
        }
        var verify = when {
            result.needsCaptcha -> result
            proxy?.needsCaptcha == true -> proxy
            desktop?.needsCaptcha == true -> desktop
            else -> null
        }
        if (verify != null && !captchaTried) {
            // 预热重试：通道报验证不等于没签上，先探 extend 的已签状态，再重取
            // 新鲜的签到链接重试一次客户端，能在本地消化的就不弹验证页。
            val warmed = warmupSuperTopicCheckin(id)
            if (warmed != null) {
                if (warmed.success || warmed.alreadyChecked) {
                    recordSuperTopicCheckedIn(id)
                    return warmed
                }
                if (warmed.needsCaptcha) verify = warmed
            }
        }
        // 402004 是账号级安全验证（2026-12-06 真机日志实证：五个超话全回 402004、
        // msg「行为异常」+ scheme 指向 security.weibo.com 验证页，不是话题级极验）。
        // 就地弹官方验证页（CaptchaGate，与读接口验证码同一套宿主），过完会话已被
        // UI 层回写，拿新会话重试一次；用户取消或重试仍被拦就把结果交回调用方。
        if (verify != null && !captchaTried && verify.verifyUrl.isNotBlank()) {
            // 每日首签撞 402004 是账号日风控的例行验证：本地还没记下今日已过验时，
            // 弹窗顶部先把话说清，免得被当成故障；今日已过验还撞验证则用默认文案。
            val note = if (App.settings.isCaptchaSolvedToday()) null
                else "今日首次签到需验证一次，属正常现象；验证后今日其余超话将自动签到"
            val solved = CaptchaGate.await(verify.verifyUrl, note)
            ProbeLog.appendText("super_checkin_client", "id=$id captcha_gate=$solved")
            if (solved) return superTopicCheckin(containerId, captchaTried = true)
            return verify
        }
        if (verify != null) return verify
        // 两条通道都没成且不涉及验证：桌面端结果只用于成功路径，
        // 失败文案仍以客户端通道为准（桌面端的 382001 等码对用户没有意义）。
        if (result.authExpired) return result
        if (proxy != null && proxy.authExpired) return proxy
        if (desktop != null && desktop.authExpired) return desktop
        return result
    }

    /** 客户端通道签到一次：网关 `page/button` 转发移动端签到，errno=402003 最多重试 2 次。 */
    private suspend fun clientSuperTopicCheckin(
        id: String,
        requestUrl: String = "http://i.huati.weibo.com/mobile/super/active_checkin?pageid=$id",
    ): SuperTopicCheckinResult {
        var root: JSONObject? = null
        // errno=402003 是网关的「重试」信号，最多试 2 次。
        for (attempt in 1..2) {
            val text = try {
                containerGetRaw(
                    "page/button",
                    mapOf(
                        "request_url" to requestUrl,
                        "ul_ctime" to System.currentTimeMillis().toString(),
                    ),
                )
            } catch (e: ApiHttpException) {
                ProbeLog.appendText("super_checkin_client", "id=$id http=${e.code}")
                throw ApiException(
                    when (e.code) {
                        418 -> "签到太频繁，请稍后再试"
                        511 -> "签到需要身份验证，请先在官方 App 完成"
                        else -> "签到失败（HTTP ${e.code}）"
                    },
                )
            }
            ProbeLog.appendText("super_checkin_client", "id=$id resp=$text")
            root = try {
                JSONObject(text)
            } catch (e: Throwable) {
                null
            }
            if (root == null || root.optInt("errno", -1) != 402003) break
        }
        val json = root ?: throw ApiException("签到失败")
        return parseSuperTopicCheckin(json)
    }

    /**
     * 中间层签到：桌面新版 `/ajax_proxy/chaohua/page/checkin`（COBO 8ad48b52 +
     * 7d02b4da 修 400），表单带 `scene_id=pc_checkin`、Referer 用同源超话页。
     * 无桌面 cookie 返回 null 静默回落；HTTP 401/403/432 判会话过期，
     * 其余 HTTP 失败带码带回，不冒充权限错误。
     */
    private suspend fun desktopProxySuperTopicCheckin(id: String): SuperTopicCheckinResult? {
        if (desktopCookieOrNull() == null) return null
        return try {
            val root = desktopPost(
                "/ajax_proxy/chaohua/page/checkin",
                form = linkedMapOf(
                    "scene_id" to "pc_checkin",
                    "page_id" to id,
                ),
                referer = "https://weibo.com/page/$id",
            )
            ProbeLog.appendText("super_checkin_proxy", "id=$id resp=${root.toString().take(500)}")
            parseDesktopSuperTopicCheckin(root)
        } catch (e: ApiHttpException) {
            ProbeLog.appendText("super_checkin_proxy", "id=$id http=${e.code}")
            val auth = e.code in setOf(401, 403, 432)
            SuperTopicCheckinResult(
                success = false,
                alreadyChecked = false,
                message = if (auth) "登录态已失效，请重新登录（HTTP ${e.code}）"
                    else "签到失败（HTTP ${e.code}）",
                authExpired = auth,
            )
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            ProbeLog.appendText("super_checkin_proxy", "id=$id error=${e.message}")
            null
        }
    }

    /** 桌面端兜底签到：无桌面 cookie 或通道异常时返回 null（静默回落，不打断主流程）。 */
    private suspend fun desktopSuperTopicCheckin(id: String): SuperTopicCheckinResult? {
        val cookie = desktopCookieOrNull() ?: return null
        val url = Api.url(
            "https://weibo.com/p/aj/general/button",
            linkedMapOf(
                "ajwvr" to "6",
                "api" to "http://i.huati.weibo.com/aj/super/checkin",
                "texta" to "签到",
                "textb" to "已签到",
                "status" to "0",
                "id" to id,
                "location" to "page_100808_super_index",
                "timezone" to "GMT 0800",
                "lang" to "zh-cn",
                "plat" to "Win32",
                "__rnd" to System.currentTimeMillis().toString(),
            ),
        )
        return try {
            val root = Api.getDesktop(url, cookie, "https://weibo.com/p/$id/super_index")
            ProbeLog.appendText("super_checkin_desktop", "id=$id resp=${root.toString().take(500)}")
            parseDesktopSuperTopicCheckin(root)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            ProbeLog.appendText("super_checkin_desktop", "id=$id error=${e.message}")
            null
        }
    }

    /**
     * 预热重试：先调桌面 extend 看今日是否已签（已签直接记成功）；没签则重拉超话页，
     * 取服务端现下发的签到 request_url 再试一次客户端。全程失败返回 null，交回原验证结果。
     */
    private suspend fun warmupSuperTopicCheckin(id: String): SuperTopicCheckinResult? {
        val signed = try {
            val root = Api.getDesktop(
                Api.url("https://weibo.com/ajax_proxy/chaohua/page/extend", mapOf("page_id" to id)),
                desktopCookieOrNull(),
                "https://weibo.com/p/$id/super_index",
            )
            // extend 探到的签到 / 关注状态顺手回写统一 store，两页对齐。
            val state = parseSuperTopicExtendState(root, id)
            App.superTopicStore.recordExtendState(state)
            state.checkedIn == true || parseSuperTopicExtendSigned(root)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            ProbeLog.appendText("super_checkin_warmup", "id=$id extend_error=${e.message}")
            false
        }
        if (signed) {
            ProbeLog.appendText("super_checkin_warmup", "id=$id extend_signed=1")
            return SuperTopicCheckinResult(
                success = false,
                alreadyChecked = true,
                message = "今日已签到",
            )
        }
        val freshUrl = try {
            val page = containerGet("page", mapOf("containerid" to "${id}_-_feed"))
            extractSuperTopicCheckinRequestUrl(page)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            ProbeLog.appendText("super_checkin_warmup", "id=$id page_error=${e.message}")
            null
        } ?: return null
        ProbeLog.appendText("super_checkin_warmup", "id=$id retry_url=$freshUrl")
        return try {
            clientSuperTopicCheckin(id, freshUrl)
        } catch (e: ApiException) {
            ProbeLog.appendText("super_checkin_warmup", "id=$id retry_error=${e.message}")
            null
        }
    }

    /**
     * 给「我关注的超话」批量签到：本地记录今日已签的跳过、不打接口；其余逐个调
     * [superTopicCheckin]，个间停顿 600ms 防 418 限频。402004 安全验证在单个签到
     * 内部就地弹页处理：过完验证该话题自动重试、后续话题一般随之放行。停手规则：
     * 登录失效立即停；验证没过（取消或重试仍被拦）先给后面的超话一次机会，
     * 连续两次仍被拦说明账号级风控未解，停下整批，避免连环弹页、加重风控；
     * 「太频繁」同理立即停。结果汇总交调用方播报。
     */
    suspend fun checkinAllFollowedSuperTopics(): SuperTopicBatchCheckinResult {
        PeacePolicy.requireWritable("批量超话签到")
        if (!hasSession()) throw ApiException("超话签到需要登录", "-100")
        val topics = followedSuperTopics()
        var done = 0
        var fresh = 0
        var failed = 0
        var stopped = ""
        var consecutiveVerifies = 0
        for (topic in topics) {
            val cid = topic.containerId ?: continue
            if (superTopicCheckedInToday(cid)) {
                done++
                continue
            }
            var halt = false
            try {
                val r = superTopicCheckin(cid)
                when {
                    r.success -> {
                        done++
                        fresh++
                        consecutiveVerifies = 0
                    }
                    r.alreadyChecked -> {
                        done++
                        consecutiveVerifies = 0
                    }
                    r.authExpired -> {
                        // 登录失效，后面的签到必然同样失败，立即停下整批。
                        stopped = "登录已失效，其余签到已暂停"
                        halt = true
                    }
                    r.needsCaptcha -> {
                        // 验证在单个签到内部弹页处理过了，回到这里说明没过。
                        // 偶发一次先继续给后面的超话机会；连续两次仍被拦
                        // 说明账号级风控未解，停下整批。
                        consecutiveVerifies++
                        if (consecutiveVerifies >= 2) {
                            stopped = "连续签到需要安全验证，其余签到已暂停"
                            halt = true
                        }
                    }
                    else -> {
                        failed++
                        consecutiveVerifies = 0
                    }
                }
            } catch (e: ApiException) {
                if (e.errno == "-100") {
                    stopped = "登录已失效，其余签到已暂停"
                    halt = true
                } else {
                    failed++
                    consecutiveVerifies = 0
                    val msg = e.message.orEmpty()
                    if (msg.contains("频繁") || msg.contains("身份验证")) {
                        stopped = msg
                        halt = true
                    }
                }
            }
            if (halt) break
            delay(600)
        }
        return SuperTopicBatchCheckinResult(
            total = topics.size,
            done = done,
            fresh = fresh,
            failed = failed,
            stoppedReason = stopped,
        )
    }

    /**
     * 超话「视频」流（`_-_video`）的 `card_type=52` 仅带精简标题、封面与 `mid`，
     * 缺少博主头像和可播放的视频流地址；按 `mid` 并发通过 `statuses/show` 补全完整微博。
     */
    private suspend fun hydrateSuperTopicVideoItems(page: SuperTopicPage): SuperTopicPage = coroutineScope {
        val gate = Semaphore(6)
        val hydrated = page.items.map { item ->
            if (item.video != null && !item.user?.avatar.isNullOrBlank()) {
                async { item }
            } else {
                async {
                    gate.withPermit {
                        try {
                            detail(item.id, force = false) ?: item
                        } catch (e: Throwable) {
                            if (e is CancellationException) throw e
                            item
                        }
                    }
                }
            }
        }.awaitAll()
        page.copy(items = hydrated)
    }

    suspend fun searchSuperTopics(query: String): List<TopicItem> {
        if (!hasSession()) throw ApiException("超话需要登录后查看", "-100")
        return try {
            val fromComprehensive = searchIndex("100103type=1&q=$query", 1, true, ::parseSuperTopicSearch)
                .map { topic ->
                    if (topic.title == "超话") {
                        val id = topic.containerId ?: throw ApiException("超话身份缺失")
                        topic.copy(title = superTopic(id).info.title)
                    } else topic
                }
            val fromTab = if (fromComprehensive.isEmpty()) {
                searchSuperTopicCards(query, 1, force = true).filter { it.containerId != null }
            } else {
                runCatching {
                    searchSuperTopicCards(query, 1, force = true).filter { it.containerId != null }
                }.getOrDefault(emptyList())
            }
            val merged = LinkedHashMap<String, TopicItem>()
            for (item in fromComprehensive) {
                val id = item.containerId ?: continue
                merged[id] = item
            }
            for (item in fromTab) {
                val id = item.containerId ?: continue
                val existing = merged[id]
                if (existing == null) {
                    merged[id] = item
                } else if (existing.pic.isBlank() && item.pic.isNotBlank()) {
                    merged[id] = existing.copy(pic = item.pic)
                }
            }
            merged.values.toList()
        } catch (e: ApiHttpException) {
            if (e.code == 432) throw ApiException("超话需要登录后查看", "432")
            throw ApiException("超话搜索失败（HTTP ${e.code}）")
        } catch (e: ApiException) {
            if (e.errno == "432") throw ApiException("超话需要登录后查看", "432")
            if (e.errno == "-100" || e.message == GUEST_BLOCKED) {
                throw ApiException("超话需要登录后查看", "-100")
            }
            throw ApiException("超话搜索失败")
        }
    }

    suspend fun search(
        query: String,
        page: Int = 1,
        force: Boolean = true,
        sort: SearchSort = SearchSort.Comprehensive,
    ): FeedPage {
        val cid = "100103type=${sort.type}&q=$query"
        return container(
            cid,
            extra = if (page > 1) mapOf("page" to page.toString()) else emptyMap(),
            force = force,
        )
    }

    suspend fun topicChannelFeed(
        query: String,
        channel: TopicChannel,
        cursor: String? = null,
        force: Boolean = false,
    ): FeedPage {
        val page = cursor?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val cid = "100103type=${channel.type}&q=$query"
        val res = container(
            cid,
            extra = if (page > 1) mapOf("page" to page.toString()) else emptyMap(),
            force = force,
        )
        val next = if (res.items.isNotEmpty()) (page + 1).toString() else null
        return FeedPage(res.items, next)
    }

    /**
     * 搜索的「用户」分类（containerid 的 `type=3`）。和微博搜索一样按 page 翻页，
     * 空页就是到底了。
     */
    suspend fun searchUsers(query: String, page: Int = 1, force: Boolean = true): List<User> =
        searchIndex("100103type=3&q=$query&t=0", page, force, ::parseUserCards)

    /** 搜索的「话题」分类（`type=38`）。 */
    suspend fun searchTopics(query: String, page: Int = 1, force: Boolean = true): List<TopicItem> =
        searchIndex("100103type=38&q=$query&t=0", page, force, ::parseTopicCards)

    /** 搜索的「图片」分类（`type=63`）。 */
    suspend fun searchPictures(query: String, page: Int = 1, force: Boolean = true): FeedPage =
        container(
            "100103type=63&q=$query&t=0",
            extra = if (page > 1) mapOf("page" to page.toString()) else emptyMap(),
            force = force,
        )

    /** 搜索的「视频」分类（`type=64`）。 */
    suspend fun searchVideos(query: String, page: Int = 1, force: Boolean = true): FeedPage =
        container(
            "100103type=64&q=$query&t=0",
            extra = if (page > 1) mapOf("page" to page.toString()) else emptyMap(),
            force = force,
        )

    /** 搜索的「关注」分类（`type=62`）：在我关注的人中搜相关微博。 */
    suspend fun searchFollowing(query: String, page: Int = 1, force: Boolean = true): FeedPage {
        if (guest) return FeedPage(emptyList(), null)
        return container(
            "100103type=62&q=$query&t=0",
            extra = if (page > 1) mapOf("page" to page.toString()) else emptyMap(),
            force = force,
        )
    }

    /** 搜索的「超话」分类（`type=98`）。 */
    suspend fun searchSuperTopicCards(query: String, page: Int = 1, force: Boolean = true): List<TopicItem> =
        searchIndex("100103type=98&q=$query&t=0", page, force, ::parseTopicCards)

    /** 搜索的「地点」分类（`type=92`）。 */
    suspend fun searchPlaces(query: String, page: Int = 1, force: Boolean = true): List<TopicItem> =
        searchIndex("100103type=92&q=$query&t=0", page, force, ::parseTopicCards)

    private suspend fun <T> searchIndex(
        cid: String,
        page: Int,
        force: Boolean,
        parse: (JSONObject?) -> List<T>,
    ): List<T> {
        val params = LinkedHashMap<String, String?>()
        params["containerid"] = cid
        params["page_type"] = "searchall"
        params["page"] = page.coerceAtLeast(1).toString()
        if (isClientChannel()) {
            val root = try {
                containerGet("searchall", params)
            } catch (e: Throwable) {
                // 同 [container]：客户端搜索被风控拦下时，回落到下面的访客身份读取。
                if (!isAuthRejection(e)) throw e
                null
            }
            if (root != null) return parse(JSONObject().put("ok", 1).put("data", root))
        }
        val root = get(Api.url("https://m.weibo.cn/api/container/getIndex", params), cookie(), force)
        val items = parse(root)
        if (items.isEmpty() && root.optInt("ok", 1) != 1) {
            val message = root.str("msg", "搜索失败")
            if (message.contains("还没有内容") || message.contains("暂无")) return emptyList()
            throw ApiException(message)
        }
        return items
    }

    suspend fun detail(id: String, force: Boolean = false): Status? {
        var parsed: Status? = if (isClientChannel()) {
            val root = containerGet("statuses/show", mapOf("id" to id, "isGetLongText" to "1"))
            enrichContainerLongTextObjects(listOf(root))
            val clientStatus = Status.from(root)
            // 解析层会把「假全文」（longTextContent 实为截断版）判成 longTextPending，
            // 详情兜底跟着这个判定走，只看内容空不空会漏掉这种情况。
            val stillTruncated = clientStatus?.longTextPending == true
            if (stillTruncated && !cookie().isNullOrBlank()) {
                val mobileRoot = runCatching {
                    get(Api.url("https://m.weibo.cn/statuses/show", mapOf("id" to id)), cookie(), force)
                }.getOrNull()
                Status.from(mobileRoot?.optJSONObject("data")) ?: clientStatus
            } else {
                clientStatus
            }
        } else {
            val root = get(
                Api.url("https://m.weibo.cn/statuses/show", mapOf("id" to id)),
                cookie(),
                force,
            )
            Status.from(root.optJSONObject("data"))
        }
        if (parsed == null) return null
        return verifyDetailFullText(parsed)
    }

    /**
     * 客户端网关偶尔把截断版当完整微博下发：不标 isLongText、longTextContent 还是空的
     * （实测一条转发链长文：text 只有 141 字、两个标记都是 false），解析层无从判断、
     * 补拉永远不会触发。详情页统一拿 extend 的全文核对一次：比手里这份长才换上，
     * 短帖 extend 返回空、等长则保持原样，不会误伤正常微博。被转发原博同理核对。
     */
    private suspend fun verifyDetailFullText(s: Status): Status {
        if (s.plainText.length < 50 && (s.retweeted?.plainText?.length ?: 0) < 50) return s
        val ext = fetchLongTextExtend(s.id, s.mid) ?: return s
        val payload = ext.optJSONObject("data") ?: ext
        fun swap(current: Status, content: String, holder: JSONObject): Status {
            if (content.isBlank()) return current
            // 与补拉同一套形态判别：截断版冒充的过不了，真全文只长几个字也不误杀。
            if (!isGenuineFullText(content, current.textHtml)) return current
            val urlStruct = holder.optJSONArray("url_struct")
                ?: holder.optJSONObject("longText")?.optJSONArray("url_struct")
            val topicStruct = holder.optJSONArray("topic_struct")
                ?: holder.optJSONObject("longText")?.optJSONArray("topic_struct")
            return current.copy(
                textHtml = enrichSuperTopicLinks(
                    formatContainerTextToHtml(content, urlStruct, topicStruct),
                    urlStruct,
                ),
                isLongText = true,
                longTextPending = false,
            )
        }
        var out = swap(s, extractExtendLongContent(ext), payload)
        val rt = out.retweeted
        val rtObj = payload.optJSONObject("retweeted_status")
        if (rt != null && rtObj != null) {
            val rtContent = rtObj.str("longTextContent")
                .ifBlank { rtObj.optJSONObject("longText")?.str("longTextContent").orEmpty() }
            out = out.copy(retweeted = swap(rt, rtContent, rtObj))
        }
        return out
    }

    suspend fun editHistory(mid: String, page: Int = 1): List<EditVersion> {
        if (mid.isBlank()) return emptyList()
        val root = Api.getDesktop(
            Api.url(
                "https://weibo.com/ajax/statuses/editHistory",
                mapOf("mid" to mid, "page" to page.coerceAtLeast(1).toString()),
            ),
            desktopCookieOrNull(),
        )
        val arr = root.optJSONArray("statuses") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                EditVersion.from(arr.optJSONObject(i))?.let(::add)
            }
        }
    }

    /**
     * 编辑前检查：问 weibo.com 这条微博现在还能不能改。服务端拒绝（非本人、编辑次数上限、
     * 带广告等）回 `ok: 0` + `message` 原句，直接透传给用户看；通过也可能带 `tip_message`
     * （服务端引导去官方客户端），同样原样透传、不打开编辑器。通过时回包里的 status 是
     * 微博的最新本体，编辑器拿它预填——列表里的卡片副本可能已过期，拿它保存会把别处
     * 刚改好的内容覆盖回去。
     */
    suspend fun editCheck(mid: String): EditDraft {
        if (guest) throw ApiException(LOGIN_REQUIRED)
        val root = Api.getDesktop(
            Api.url(
                "https://weibo.com/ajax/statuses/checkCanEdit",
                mapOf("mid" to mid),
            ),
            desktopCookie(),
        )
        if (root.optInt("ok", 1) == 0) {
            throw ApiException(
                root.str("message").ifBlank { root.str("msg", "这条微博现在不能编辑") },
            )
        }
        val tip = root.str("tip_message")
        if (tip.isNotBlank()) throw ApiException(tip)
        val statusObj = root.optJSONObject("status")
            ?: throw ApiException("这条微博现在不能编辑")
        editBlockedReason(statusObj)?.let { throw ApiException(it) }
        var status = Status.from(statusObj)
            ?: throw ApiException("这条微博现在不能编辑")
        // 长文只拿到截断版时先补全文：把截断版存回去等于把微博后半截删掉。
        if (status.longTextPending) {
            val full = runCatching { detail(mid) }.getOrNull()
            if (full == null || full.longTextPending) {
                throw ApiException("没有取到这条长微博的全文，暂时不能编辑")
            }
            status = status.copy(
                textHtml = full.textHtml,
                isLongText = true,
                longTextPending = false,
            )
        }
        // 原图 pid 以回包为准（顺序即展示顺序）；图在但 pid 凑不齐说明有图认不出来，
        // 保存时回传不全会把那张图弄丢，直接拒编。
        val picIds = editPicIds(statusObj, status)
        if (status.pics.isNotEmpty() && picIds.size != status.pics.size) {
            throw ApiException("这条微博的图片认不出来，编辑会丢图，请在微博官方客户端编辑")
        }
        val visibleType = status.visibility?.type?.takeIf { it >= 0 }
        return EditDraft(status, picIds, visibleType)
    }

    /**
     * 保存编辑：只改文字。原图按 pid 原样回传、可见范围带回原值，
     * 避免一次编辑顺手把图清掉或把可见性改成公开。
     */
    suspend fun editStatus(draft: EditDraft, content: String): Status {
        PeacePolicy.requireWritable("编辑微博")
        if (guest) throw ApiException(LOGIN_REQUIRED)
        val form = LinkedHashMap<String, String>()
        form["content"] = content
        form["mid"] = draft.status.mid.ifBlank { draft.status.id }
        draft.visibleType?.let { form["visible"] = it.toString() }
        if (draft.picIds.isNotEmpty()) {
            val arr = JSONArray()
            for (pid in draft.picIds) {
                arr.put(JSONObject().put("type", editPicType(pid)).put("pid", pid))
            }
            form["pic_id"] = arr.toString()
            form["need_transcode"] = "1"
        }
        val root = desktopPost("/ajax/statuses/modify", form = form)
        if (root.optInt("ok", 1) == 0) {
            throw ApiException(
                root.str("msg").ifBlank { root.str("message", "保存失败") },
            )
        }
        return Status.from(root.optJSONObject("data"))
            ?: throw ApiException(
                root.str("msg").ifBlank { root.str("message", "保存失败") },
            )
    }

    // 同一条微博改可见范围的在飞标记：连点只放行一次，免得连打两次写接口招频控。
    private val modifyVisibleInFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    // 事后修改自己微博的可见范围：桌面通道 `statuses/modifyVisible`，与编辑微博同族，
    // 走 desktopPost 的 XSRF 刷新重试；referer 按网页版详情页给。
    // visible 码与发帖的 visible.type 不是同一张表（好友圈 6 改传 2），映射收在
    // modifyVisibleCode；密友与指定分组该接口改不了，直接报错不发请求。
    // 成功后把新范围记进 visibilityOverrides，各处卡片即时回写，并清缓存
    // 免得重进列表还读到改之前的本体。
    suspend fun modifyVisible(status: Status, visibility: WeiboVisibility): StatusVisibility {
        PeacePolicy.requireWritable("修改微博可见范围")
        if (guest) throw ApiException(LOGIN_REQUIRED)
        val code = visibility.modifyVisibleCode
            ?: throw ApiException("这种可见范围不能事后修改，请在微博官方客户端操作")
        val targetId = status.id.ifBlank { status.mid }
        if (targetId.isBlank()) throw ApiException("这条微博现在不能修改可见范围")
        if (!modifyVisibleInFlight.add(targetId)) {
            throw ApiException("正在修改可见范围，请稍候")
        }
        try {
            val root = desktopPost(
                "/ajax/statuses/modifyVisible",
                form = mapOf(
                    "ids" to targetId,
                    "visible" to code,
                ),
                referer = "https://weibo.com/detail/$targetId",
            )
            checkDesktopOk(root, "修改可见范围失败")
            val applied = StatusVisibility(
                type = visibility.code,
                label = defaultVisibilityLabel(visibility.code),
            )
            withContext(Dispatchers.Main.immediate) {
                visibilityOverrides[targetId] = applied
                if (status.mid.isNotBlank()) visibilityOverrides[status.mid] = applied
                if (status.id.isNotBlank()) visibilityOverrides[status.id] = applied
                visibilityVersion++
            }
            App.cache.clear()
            return applied
        } finally {
            modifyVisibleInFlight.remove(targetId)
        }
    }

    /**
     * 编辑的防丢护栏（对着 checkCanEdit 回包的原始 JSON 判，比解析后的模型全）：
     * modify 只回传文字与图片，带视频/音频/头条文章的微博存回去会把那些内容弄丢，
     * 这类一律拒编、引导去官方客户端。返回 null 表示可编。
     */
    private fun editBlockedReason(statusObj: JSONObject): String? {
        val page = statusObj.optJSONObject("page_info")
        if (page != null) {
            val type = page.str("type").lowercase()
            val objType = page.str("object_type").lowercase()
            if (type == "video" || objType == "video" || objType == "podcast_audio" || type == "44") {
                return "带视频或音频的微博请在微博官方客户端编辑"
            }
            if (type == "article") return "带头条文章的微博请在微博官方客户端编辑"
            val link = page.str("page_url")
                .ifBlank { page.str("url") }
                .ifBlank { page.str("scheme") }
            val host = hostOf(link)
            if (host == "card.weibo.com" || host == "media.weibo.cn") {
                return "带头条文章的微博请在微博官方客户端编辑"
            }
        }
        if (statusObj.optJSONObject("blog_audio") != null) {
            return "带视频或音频的微博请在微博官方客户端编辑"
        }
        // 混排图集里的内嵌视频同样带不回来。
        val mixItems = statusObj.optJSONObject("mix_media_info")?.optJSONArray("items")
        if (mixItems != null) {
            for (i in 0 until mixItems.length()) {
                if (mixItems.optJSONObject(i)?.str("type").equals("video", ignoreCase = true)) {
                    return "带视频或音频的微博请在微博官方客户端编辑"
                }
            }
        }
        return null
    }

    /** checkCanEdit 回包里原图的 pid 列表：优先 `pic_ids` 数组，缺了退回 `pic_infos` 的键序。 */
    private fun editPicIds(statusObj: JSONObject, status: Status): List<String> {
        val ids = statusObj.optJSONArray("pic_ids")
        val fromJson = buildList {
            if (ids != null) {
                for (i in 0 until ids.length()) {
                    ids.optString(i).orEmpty().takeIf { it.isNotBlank() }?.let(::add)
                }
            }
            if (isEmpty()) {
                val infos = statusObj.optJSONObject("pic_infos")
                if (infos != null) {
                    val keys = infos.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        if (key.isNotBlank()) add(key)
                    }
                }
            }
        }
        if (fromJson.size == status.pics.size) return fromJson
        // JSON 里凑不齐时再从图片地址的文件名里认 pid（单图微博只有 original_pic 一路）。
        val fromUrls = status.pics.map { pic -> sinaPidOf(pic.large) ?: sinaPidOf(pic.thumb) }
        if (fromUrls.size == status.pics.size && fromUrls.all { it != null }) {
            return fromUrls.filterNotNull()
        }
        return fromJson
    }

    /** sinaimg 地址末段文件名（去扩展名）就是 pid；占位地址与外链认不出时返回 null。 */
    private fun sinaPidOf(url: String): String? {
        if (!url.contains("sinaimg.cn/")) return null
        val name = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
        val pid = name.substringBefore('.')
        return pid.takeIf { it.length >= 16 && it.all { c -> c.isLetterOrDigit() } }
    }

    /** GIF 的 pid 第 22 个字符是 g，保存时 type 要如实报，不然动图会被转成静图。 */
    private fun editPicType(pid: String): String =
        if (pid.length > 21 && (pid[21] == 'g' || pid[21] == 'G')) "image/gif" else "image/jpeg"

    private val voteCache = java.util.concurrent.ConcurrentHashMap<String, VoteInfo>()
    private val statusVoteIdCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val photoPageCache = java.util.concurrent.ConcurrentHashMap<String, List<Pic>>()
    private val inlineLinkPicsCache = java.util.concurrent.ConcurrentHashMap<String, List<Pic>>()

    private fun cookieForHost(host: String): String? {
        val lower = host.lowercase()
        return if (lower == "weibo.com" || lower.endsWith(".weibo.com")) {
            desktopCookieOrNull()?.takeIf { it.isNotBlank() } ?: cookie()
        } else {
            cookie()
        }
    }

    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url).host.orEmpty().lowercase() }.getOrDefault("")

    suspend fun resolveShortUrl(url: String): String =
        runCatching { Api.resolveRedirect(url, cookie(), ::cookieForHost) }.getOrDefault(url)

    /** 同步读取已解析过的内联图片缓存；只要全部链接都有缓存就立即返回（避免列表滚动时反复闪动）。 */
    fun cachedInlineImageLinks(urls: List<String>): List<Pic>? {
        if (urls.isEmpty()) return emptyList()
        val out = LinkedHashMap<String, Pic>()
        for (url in urls) {
            val cached = inlineLinkPicsCache[url] ?: return null
            cached.forEach { pic -> out.putIfAbsent(pic.large, pic) }
        }
        return out.values.toList()
    }

    /** 批量解析「查看图片 / 评论配图」短链与 `photo.weibo.com` 链接，供卡片直接内联展示缩略图。 */
    suspend fun resolveInlineImageLinks(urls: List<String>): List<Pic> {
        if (urls.isEmpty()) return emptyList()
        val out = LinkedHashMap<String, Pic>()
        for (raw in urls) {
            val resolvedPics = inlineLinkPicsCache[raw] ?: run {
                val target = com.mibo.app.ui.unwrapWeiboLink(raw)
                val afterShort = if (com.mibo.app.ui.isWeiboShortLink(target)) {
                    com.mibo.app.ui.unwrapWeiboLink(resolveShortUrl(target))
                } else {
                    target
                }
                val fetched = when {
                    com.mibo.app.ui.isImageLink(afterShort) -> {
                        val thumb = normalizeWeiboMediaUrl(afterShort)
                        listOf(Pic(thumb = thumb, large = com.mibo.app.ui.toLargeSinaImageUrl(thumb)))
                    }
                    com.mibo.app.ui.isWeiboPhotoPageLink(afterShort) -> resolveWeiboPhotoPics(afterShort)
                    else -> emptyList()
                }
                // 失败或暂时拿到空列表时不写永久缓存，避免单次 Cookie 失效或超时后整场再也不重试。
                if (fetched.isNotEmpty()) {
                    inlineLinkPicsCache[raw] = fetched
                }
                fetched
            }
            resolvedPics.forEach { pic -> out.putIfAbsent(pic.large, pic) }
        }
        return out.values.toList()
    }

    /**
     * 解析 `photo.weibo.com` 评论配图或图片链接页，尽量抽取出 `sinaimg.cn` 直链以原生看图页打开；
     * 若目标页本身直接 302 到图片直链也一并兼容。解析失败时返回空列表交回网页兜底。
     */
    suspend fun resolveWeiboPhotoPics(url: String): List<Pic> {
        val target = com.mibo.app.ui.resolveWeiboLink(url) ?: url
        if (target.isBlank()) return emptyList()
        photoPageCache[target]?.let { return it }
        com.mibo.app.ui.extractWeiboPhotoPid(target)?.let { pid ->
            val pics = listOf(
                Pic(
                    thumb = "https://wx1.sinaimg.cn/orj360/$pid.jpg",
                    large = "https://wx1.sinaimg.cn/large/$pid.jpg",
                ),
            )
            photoPageCache[target] = pics
            return pics
        }
        if (isClientChannel() && session?.loggedIn != true) {
            runCatching { ensureClientSession() }
        }
        val redirected = resolveShortUrl(target)
        if (com.mibo.app.ui.isImageLink(redirected)) {
            val normalized = normalizeWeiboMediaUrl(redirected)
            val pics = listOf(Pic(thumb = normalized, large = com.mibo.app.ui.toLargeSinaImageUrl(normalized)))
            photoPageCache[target] = pics
            return pics
        }
        com.mibo.app.ui.extractWeiboPhotoPid(redirected)?.let { pid ->
            val pics = listOf(
                Pic(
                    thumb = "https://wx1.sinaimg.cn/orj360/$pid.jpg",
                    large = "https://wx1.sinaimg.cn/large/$pid.jpg",
                ),
            )
            photoPageCache[target] = pics
            return pics
        }
        val host = hostOf(redirected)
        val isDesktopHost = host == "weibo.com" || host.endsWith(".weibo.com")
        var html = runCatching {
            Api.getHtml(redirected, cookieForHost(host), desktop = isDesktopHost)
        }.getOrNull().orEmpty()
        var urls = com.mibo.app.ui.extractSinaImageUrlsFromHtml(html)
        if (urls.isEmpty() && isClientChannel() &&
            (html.isBlank() || html.contains("P_forbid") || html.contains("passport.weibo"))
        ) {
            if (runCatching { refreshClientSession(force = true, bypassCooldown = true) }.getOrDefault(false)) {
                val retried = resolveShortUrl(target)
                val retryHost = hostOf(retried)
                val retryDesktop = retryHost == "weibo.com" || retryHost.endsWith(".weibo.com")
                html = runCatching {
                    Api.getHtml(retried, cookieForHost(retryHost), desktop = retryDesktop)
                }.getOrNull().orEmpty()
                urls = com.mibo.app.ui.extractSinaImageUrlsFromHtml(html)
            }
        }
        if (urls.isEmpty() && isDesktopHost) {
            val mobileHtml = runCatching { Api.getHtml(redirected, cookie(), desktop = false) }.getOrNull().orEmpty()
            urls = com.mibo.app.ui.extractSinaImageUrlsFromHtml(mobileHtml)
        }
        if (urls.isEmpty()) return emptyList()
        val pics = urls.map { img ->
            Pic(thumb = img, large = com.mibo.app.ui.toLargeSinaImageUrl(img))
        }
        photoPageCache[target] = pics
        return pics
    }

    suspend fun resolveStatusVoteId(statusId: String, textHtml: String): String? {
        statusVoteIdCache[statusId]?.let { return it }
        val tcnMatch = Regex("""https?://t\.cn/[a-zA-Z0-9]+""").find(textHtml)
        if (tcnMatch != null) {
            val redirected = resolveShortUrl(tcnMatch.value)
            val vid = extractVoteId(redirected)
            if (vid != null) {
                statusVoteIdCache[statusId] = vid
                return vid
            }
        }
        val resolved = runCatching {
            val root = Api.getDesktop("https://weibo.com/ajax/statuses/show?id=$statusId", desktopCookieOrNull())
            val page = root.optJSONObject("page_info")
            val card = page?.optJSONObject("card_info")
            val voteObj = card?.optJSONObject("vote_object")
            voteObj?.str("id")?.takeIf { it.isNotBlank() }
                ?: extractVoteId(page?.str("page_url"))
                ?: extractVoteIdFromUrlStruct(root.optJSONArray("url_struct"))
        }.getOrNull()
        if (resolved != null) {
            statusVoteIdCache[statusId] = resolved
        }
        return resolved
    }

    suspend fun fetchVote(voteId: String, force: Boolean = false): VoteInfo {
        if (!force) {
            voteCache[voteId]?.let { return it }
        }
        val url = "https://vote.weibo.com/h5/index/index?vote_id=$voteId"
        val html = Api.getHtml(url, cookie())
        val regex = Regex("""window\.__DATA__\s*=\s*(\{.*?\})\s*\|\|\s*''\s*;""", RegexOption.DOT_MATCHES_ALL)
        val match = regex.find(html) ?: throw ApiException("无法解析投票页面数据")
        val root = try {
            JSONObject(match.groupValues[1])
        } catch (_: Throwable) {
            throw ApiException("投票数据格式错误")
        }
        val sk = root.str("sk")
        val vi = root.optJSONObject("vote_info") ?: throw ApiException("未找到投票信息")
        val parsed = parseVoteInfoJson(voteId, sk, vi)
        voteCache[voteId] = parsed
        return parsed
    }

    suspend fun castVote(voteId: String, optionIds: List<String>, sk: String): VoteInfo {
        PeacePolicy.requireWritable("参与投票")
        if (optionIds.isEmpty()) throw ApiException("请选择投票选项")
        val cookie = loginCookie()
        val form = mapOf(
            "vote_id" to voteId,
            "vote_optionids" to optionIds.joinToString(","),
            "sk" to sk,
        )
        val referer = "https://vote.weibo.com/h5/index/index?vote_id=$voteId"
        val root = Api.postVote(
            "https://vote.weibo.com/vote/h5/aj/vote/index",
            form,
            cookie,
            referer,
        )
        val code = root.optInt("code", 0)
        if (code != 1) {
            throw ApiException(root.str("msg").ifBlank { "投票失败 ($code)" })
        }
        val data = root.optJSONObject("data")
        val vi = data?.optJSONObject("vote_info")
        if (vi != null) {
            val parsed = parseVoteInfoJson(voteId, sk, vi)
            voteCache[voteId] = parsed
            return parsed
        }
        return fetchVote(voteId, force = true)
    }

    suspend fun uncastVote(voteId: String, sk: String): VoteInfo {
        PeacePolicy.requireWritable("取消投票")
        val cookie = loginCookie()
        val form = mapOf(
            "vote_id" to voteId,
            "sk" to sk,
        )
        val referer = "https://vote.weibo.com/h5/index/index?vote_id=$voteId"
        val root = Api.postVote(
            "https://vote.weibo.com/vote/h5/aj/cancelvote/index",
            form,
            cookie,
            referer,
        )
        val code = root.optInt("code", 0)
        if (code != 1) {
            throw ApiException(root.str("msg").ifBlank { "取消投票失败 ($code)" })
        }
        val data = root.optJSONObject("data")
        val vi = data?.optJSONObject("vote_info")
        if (vi != null) {
            val parsed = parseVoteInfoJson(voteId, sk, vi)
            voteCache[voteId] = parsed
            return parsed
        }
        return fetchVote(voteId, force = true)
    }

    private val hotflowCommentIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val hotflowReplyCids = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * hotflow 未命中（被拒/空首屏/异常）的负缓存：客户端通道每开一帖先试 hotflow
     * 再回落容器，命中不了时等于白等一轮 RTT 才开始真正拉评论。同一帖 5 分钟内
     * 不再重试 hotflow、直走容器；强制刷新（force）不受限，命中后立即清除。
     */
    private val hotflowMissAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun hotflowRecentlyMissed(key: String): Boolean {
        val at = hotflowMissAt[key] ?: return false
        if (System.currentTimeMillis() - at < 5 * 60 * 1000L) return true
        hotflowMissAt.remove(key)
        return false
    }

    private suspend fun tryHotflowComments(
        id: String,
        mid: String,
        maxId: String?,
        maxIdType: Int,
        force: Boolean,
        cookie: String?,
    ): CommentPage? {
        if (cookie.isNullOrBlank() || !cookie.contains("SUB=") || isClientMobileRejected(cookie)) return null
        val params = LinkedHashMap<String, String?>()
        params["id"] = id
        params["mid"] = mid.ifBlank { id }
        if (maxId.isNullOrBlank()) {
            params["max_id_type"] = "0"
        } else {
            params["max_id"] = maxId
            params["max_id_type"] = maxIdType.toString()
        }
        val url = Api.url("https://m.weibo.cn/comments/hotflow", params)
        val root = try {
            Api.get(url, cookie, force)
        } catch (e: ApiHttpException) {
            if (e.code == 432) markRejectedIfSessionCookie(cookie)
            return null
        } catch (_: Throwable) {
            return null
        }
        val ok = root.optInt("ok", 1)
        if (ok == -100) {
            markRejectedIfSessionCookie(cookie)
            return null
        }
        if (ok != 1) return null
        val data = root.optJSONObject("data") ?: return null
        val arr = data.optJSONArray("data") ?: JSONArray()
        val items = ArrayList<Comment>(arr.length())
        for (i in 0 until arr.length()) {
            Comment.from(arr.optJSONObject(i))?.let(items::add)
        }
        if (maxId.isNullOrBlank() && items.isEmpty()) return null
        return CommentPage(
            items = items,
            maxId = data.str("max_id"),
            maxIdType = data.int("max_id_type"),
        )
    }

    private suspend fun tryHotflowReplies(
        cid: String,
        maxId: String?,
        maxIdType: Int,
        force: Boolean,
        cookie: String?,
    ): CommentPage? {
        if (cookie.isNullOrBlank() || !cookie.contains("SUB=") || isClientMobileRejected(cookie)) return null
        val params = LinkedHashMap<String, String?>()
        params["cid"] = cid
        params["max_id"] = maxId ?: "0"
        params["max_id_type"] = maxIdType.toString()
        val url = Api.url("https://m.weibo.cn/comments/hotFlowChild", params)
        val root = try {
            Api.get(url, cookie, force)
        } catch (e: ApiHttpException) {
            if (e.code == 432) markRejectedIfSessionCookie(cookie)
            return null
        } catch (_: Throwable) {
            return null
        }
        val ok = root.optInt("ok", 1)
        if (ok == -100) {
            markRejectedIfSessionCookie(cookie)
            return null
        }
        if (ok != 1) return null
        val arr = root.optJSONArray("data") ?: JSONArray()
        val items = ArrayList<Comment>(arr.length())
        for (i in 0 until arr.length()) {
            Comment.from(arr.optJSONObject(i), depth = 1)?.let(items::add)
        }
        if (maxId.isNullOrBlank() && items.isEmpty()) return null
        val total = root.optInt("total_number", 0)
        return CommentPage(
            items = items,
            maxId = root.str("max_id"),
            maxIdType = root.int("max_id_type"),
            nextPage = if (total > 0) total else 0,
        )
    }

    /**
     * 按需补拉一条截断长评论的全文（v2.04 定案通道，见 COMMENT-FULLTEXT-FIX.md）：
     * [anchorId] 是评论尾部「全文」锚点的 href，实测等于该评论的 associate_status_id，
     * 全文挂在它名下——用评论自身 id 查各通道只会回「该微博不存在」。
     * 主通道 H5 statuses/show(id=anchorId) 的 data.text 即完整正文；拿不到时备选
     * H5 statuses/extend 的 data.longTextContent（可能是字符串，也可能是含 content
     * 字段的对象）。全程 runCatching，失败/为空返回 null，调用方保持截断版展示，
     * 绝不抛异常影响评论加载。返回的是可直接喂 WeiboText 的正文（与评论 textHtml 同形态）。
     */
    suspend fun fetchCommentFullText(anchorId: String): String? {
        if (anchorId.isBlank()) return null
        val ck = cookie()
        if (ck.isNullOrBlank()) return null
        val shown = runCatching {
            get(Api.url("https://m.weibo.cn/statuses/show", mapOf("id" to anchorId)), ck, true)
        }.getOrNull()
        val showText = shown?.optJSONObject("data")?.str("text").orEmpty()
        if (showText.isNotBlank()) return showText
        val ext = runCatching {
            get(Api.url("https://m.weibo.cn/statuses/extend", mapOf("id" to anchorId)), ck, force = true)
        }.getOrNull() ?: return null
        val data = ext.optJSONObject("data") ?: ext
        val raw = data.opt("longTextContent")
        val content = when (raw) {
            is JSONObject -> raw.str("content").ifBlank { raw.str("longTextContent") }
            is String -> raw
            else -> extractExtendLongContent(ext)
        }
        return content.ifBlank { null }
    }

    /** `api/comments/show` 普通分页：按页码翻，`data.max` 是最后一页。时间排序与访客态热门回落共用。 */
    private suspend fun showCommentsPage(id: String, page: Int, force: Boolean): CommentPage {
        val curPage = page.coerceAtLeast(1)
        val root = get(
            Api.url(
                "https://m.weibo.cn/api/comments/show",
                mapOf("id" to id, "page" to curPage.toString()),
            ),
            cookie(),
            force,
        )
        val data = root.optJSONObject("data") ?: return CommentPage(emptyList(), "", 0)
        val arr = data.optJSONArray("data") ?: JSONArray()
        val items = ArrayList<Comment>()
        for (i in 0 until arr.length()) {
            Comment.from(arr.optJSONObject(i))?.let(items::add)
        }
        val last = data.optInt("max", 0)
        return CommentPage(
            items = items,
            maxId = "",
            maxIdType = 0,
            nextPage = if (items.isNotEmpty() && curPage < last) curPage + 1 else 0,
        )
    }

    /**
     * 访客态 hotflow：全量访客 cookie 在手才走，XSRF 从 cookie 里拆出来经 st 发头
     * （[Api.getWithSt]），不经 [get] 的回落链免得失败时把事情绕复杂。被拒（异常 /
     * `ok` 非 1）返回 null，调用方清掉这份全量 cookie 并回落普通分页。
     */
    private suspend fun guestHotflowComments(
        id: String,
        mid: String,
        maxId: String?,
        maxIdType: Int,
        fullCookie: String,
        xsrf: String,
    ): CommentPage? {
        val params = LinkedHashMap<String, String?>()
        params["id"] = id
        params["mid"] = mid.ifBlank { id }
        if (maxId.isNullOrBlank()) {
            params["max_id_type"] = "0"
        } else {
            params["max_id"] = maxId
            params["max_id_type"] = maxIdType.toString()
        }
        val root = try {
            Api.getWithSt(Api.url("https://m.weibo.cn/comments/hotflow", params), fullCookie, xsrf)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return null
        }
        if (root.optInt("ok", 1) != 1) return null
        val data = root.optJSONObject("data") ?: return null
        val arr = data.optJSONArray("data") ?: JSONArray()
        val items = ArrayList<Comment>()
        for (i in 0 until arr.length()) {
            Comment.from(arr.optJSONObject(i))?.let(items::add)
        }
        if (maxId.isNullOrBlank() && items.isEmpty()) return null
        return CommentPage(
            items = items,
            maxId = data.str("max_id"),
            maxIdType = data.int("max_id_type"),
        )
    }

    suspend fun comments(
        id: String,
        mid: String,
        sort: CommentSort = CommentSort.Hot,
        maxId: String? = null,
        maxIdType: Int = 0,
        page: Int = 1,
        force: Boolean = false,
    ): CommentPage {
        if (isClientChannel()) {
            if (sort == CommentSort.Time) {
                val curPage = page.coerceAtLeast(1)
                val root = containerGet(
                    "comments/show",
                    mapOf("id" to id, "page" to curPage.toString(), "count" to "20"),
                )
                val arr = root.optJSONArray("comments") ?: JSONArray()
                val items = ArrayList<Comment>(arr.length())
                for (i in 0 until arr.length()) {
                    Comment.from(arr.optJSONObject(i))?.let(items::add)
                }
                val total = root.optInt("total_number", 0)
                val hasMore = items.isNotEmpty() && (root.optLong("next_cursor", 0L) > 0L || curPage * 20 < total)
                return CommentPage(
                    items = items,
                    maxId = "",
                    maxIdType = 0,
                    nextPage = if (hasMore) curPage + 1 else 0,
                )
            }
            // Share 3.9.6 客户端通道的 comments/build_comments 渠道较老，有时不返回铁粉/钻粉 comment_badge；
            // 有可用 SUB Cookie 时优先走 H5 hotflow 拿完整粉丝标识，被拒或空结果立即回落容器通道。
            if ((maxId.isNullOrBlank() || hotflowCommentIds.contains(id)) &&
                (force || !hotflowRecentlyMissed("c:$id"))
            ) {
                val hotflowPage = tryHotflowComments(id, mid, maxId, maxIdType, force, cookie())
                if (hotflowPage != null) {
                    hotflowCommentIds.add(id)
                    hotflowMissAt.remove("c:$id")
                    return hotflowPage
                }
                hotflowCommentIds.remove(id)
                if (maxId.isNullOrBlank()) hotflowMissAt["c:$id"] = System.currentTimeMillis()
            }
            val params = LinkedHashMap<String, String?>()
            params["id"] = id
            params["is_show_bulletin"] = "2"
            params["fetch_level"] = "0"
            params["count"] = "20"
            if (maxId.isNullOrBlank()) {
                params["max_id_type"] = "0"
            } else {
                params["max_id"] = maxId
                params["max_id_type"] = maxIdType.toString()
            }
            val root = containerGet("comments/build_comments", params)
            val arr = root.optJSONArray("root_comments") ?: JSONArray()
            val items = ArrayList<Comment>(arr.length())
            for (i in 0 until arr.length()) {
                Comment.from(arr.optJSONObject(i))?.let(items::add)
            }
            val nextMax = root.str("max_id_str").ifBlank { root.str("max_id") }.let { if (it == "0") "" else it }
            return CommentPage(
                items = items,
                maxId = nextMax,
                maxIdType = root.int("max_id_type"),
            )
        }
        if (sort == CommentSort.Time) {
            // The chronological list is the plain status page's comment API: a page number per
            // request and `data.max` as the last page, where the hot list hands back a cursor.
            return showCommentsPage(id, page, force)
        }
        if (session == null) {
            // 访客态热门评论要过 gating：hotflow 按「XSRF 在手才走」设计（WeiboX 同口径），
            // 裸 SUB 无令牌头硬撞成功率存疑，吃 432 还会连累访客身份。先拿全量访客 cookie
            // （落盘的或现铸的）走带令牌的 hotflow；拿不到或被拒就退普通分页，列表照样有内容。
            val full = visitorFullFor()
            val xsrf = xsrfTokenOf(full)
            if (full != null && xsrf != null) {
                val hot = guestHotflowComments(id, mid, maxId, maxIdType, full, xsrf)
                if (hot != null) return hot
                clearVisitorFull()
            }
            return showCommentsPage(id, page, force)
        }
        val params = LinkedHashMap<String, String?>()
        params["id"] = id
        params["mid"] = mid.ifBlank { id }
        if (maxId.isNullOrBlank()) {
            params["max_id_type"] = "0"
        } else {
            params["max_id"] = maxId
            params["max_id_type"] = maxIdType.toString()
        }
        val root = get(
            Api.url("https://m.weibo.cn/comments/hotflow", params),
            cookie(),
            force,
        )
        val data = root.optJSONObject("data") ?: return CommentPage(emptyList(), "", 0)
        val arr = data.optJSONArray("data") ?: JSONArray()
        val items = ArrayList<Comment>()
        for (i in 0 until arr.length()) {
            Comment.from(arr.optJSONObject(i))?.let(items::add)
        }
        return CommentPage(
            items = items,
            maxId = data.str("max_id"),
            maxIdType = data.int("max_id_type"),
        )
    }

    /**
     * 详情页转发列表，按页拉：客户端通道走容器 `statuses/repost_timeline`；
     * 客户端登录但非容器通道时先试桌面 `ajax/statuses/repostTimeline`；
     * 其余走 H5 `api/statuses/repostTimeline`。三路都是页码分页。
     */
    suspend fun reposts(
        id: String,
        mid: String,
        page: Int = 1,
        force: Boolean = false,
    ): RepostPage {
        val curPage = page.coerceAtLeast(1)
        val targetId = id.ifBlank { mid }
        if (isClientChannel()) {
            val root = containerGet(
                "statuses/repost_timeline",
                mapOf("id" to targetId, "page" to curPage.toString(), "count" to "20"),
            )
            return parseRepostsClient(root, curPage)
        }
        if (session?.loginType == LOGIN_TYPE_CLIENT) {
            val desk = desktopCookieOrNull()
            if (desk != null) {
                val desktopPage = runCatching {
                    val root = Api.getDesktop(
                        Api.url(
                            "https://weibo.com/ajax/statuses/repostTimeline",
                            mapOf("id" to targetId, "page" to curPage.toString()),
                        ),
                        desk,
                    )
                    if (root.optInt("ok", 0) == 1) parseRepostsDesktop(root, curPage) else null
                }.getOrNull()
                if (desktopPage != null) return desktopPage
            }
        }
        val root = get(
            Api.url(
                "https://m.weibo.cn/api/statuses/repostTimeline",
                mapOf("id" to targetId, "page" to curPage.toString()),
            ),
            cookie(),
            force,
        )
        return parseRepostsWeb(root, curPage)
    }

    /**
     * Replies under one comment ("楼中楼"). The hot list only inlines a preview, so the full
     * thread comes from `comments/hotFlowChild`, paged with the `max_id` cursor it hands back.
     */
    suspend fun commentReplies(
        cid: String,
        maxId: String? = null,
        maxIdType: Int = 0,
        force: Boolean = false,
    ): CommentPage {
        if (isClientChannel()) {
            if ((maxId.isNullOrBlank() || hotflowReplyCids.contains(cid)) &&
                (force || !hotflowRecentlyMissed("r:$cid"))
            ) {
                val hotflowPage = tryHotflowReplies(cid, maxId, maxIdType, force, cookie())
                if (hotflowPage != null) {
                    hotflowReplyCids.add(cid)
                    hotflowMissAt.remove("r:$cid")
                    return hotflowPage
                }
                hotflowReplyCids.remove(cid)
                if (maxId.isNullOrBlank()) hotflowMissAt["r:$cid"] = System.currentTimeMillis()
            }
            val params = LinkedHashMap<String, String?>()
            params["id"] = cid
            params["is_show_bulletin"] = "2"
            params["fetch_level"] = "1"
            params["count"] = "20"
            params["max_id"] = maxId ?: "0"
            params["max_id_type"] = maxIdType.toString()
            val root = containerGet("comments/build_comments", params)
            val arr = root.optJSONArray("comments") ?: JSONArray()
            val items = ArrayList<Comment>(arr.length())
            for (i in 0 until arr.length()) {
                Comment.from(arr.optJSONObject(i), depth = 1)?.let(items::add)
            }
            val total = root.optInt("total_number", 0)
            val nextMax = root.str("max_id_str").ifBlank { root.str("max_id") }.let { if (it == "0") "" else it }
            return CommentPage(
                items = items,
                maxId = nextMax,
                maxIdType = root.int("max_id_type"),
                nextPage = if (total > 0) total else 0,
            )
        }
        val params = LinkedHashMap<String, String?>()
        params["cid"] = cid
        params["max_id"] = maxId ?: "0"
        params["max_id_type"] = maxIdType.toString()
        val hotFlowChildUrl = Api.url("https://m.weibo.cn/comments/hotFlowChild", params)
        // 访客态同热门评论的 gating：有全量访客 cookie 就带 XSRF 令牌头打，被拒再回落普通读法
        // （楼中楼没有 comments/show 那样的平替接口，回落只能还是 hotFlowChild 本身）。
        val guestFull = if (session == null) visitorFullFor() else null
        val guestXsrf = xsrfTokenOf(guestFull)
        val root = if (guestFull != null && guestXsrf != null) {
            runCatching { Api.getWithSt(hotFlowChildUrl, guestFull, guestXsrf) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
                ?.takeIf { it.optInt("ok", 1) == 1 }
            ?: get(hotFlowChildUrl, cookie(), force)
        } else {
            get(
                hotFlowChildUrl,
                cookie(),
                force,
            )
        }
        val arr = root.optJSONArray("data") ?: JSONArray()
        val items = ArrayList<Comment>()
        for (i in 0 until arr.length()) {
            Comment.from(arr.optJSONObject(i), depth = 1)?.let(items::add)
        }
        val total = root.optInt("total_number", 0)
        return CommentPage(
            items = items,
            maxId = root.str("max_id"),
            maxIdType = root.int("max_id_type"),
            nextPage = if (total > 0) total else 0,
        )
    }

    /**
     * 写操作统一带 st。st 过期时服务端回的是 `HTTP 403` + `errno:100006 请求非法`，而不是
     * JSON 里的普通失败，所以 403 也要当成「st 失效」处理：强制刷新一次 config 再重试，
     * 否则一段时间之后赞、关注、转发会整片 403。
     */
    /**
     * 正文里的 @ 链接只有昵称（`/n/<昵称>`），没有 uid。用用户搜索接口换回 uid，
     * 点 @ 才能在应用内打开主页而不是掉进 WebView。
     */
    suspend fun uidForName(name: String): String? {
        val q = java.net.URLEncoder.encode(name, "UTF-8")
        val root = if (isClientChannel()) {
            val raw = containerGet("searchall", mapOf("containerid" to "100103type=3&q=$q"))
            JSONObject().put("data", raw)
        } else {
            get(
                Api.url(
                    "https://m.weibo.cn/api/container/getIndex",
                    mapOf("containerid" to "100103type=3&q=$q"),
                ),
                cookie(),
            )
        }
        val cards = root.optJSONObject("data")?.optJSONArray("cards") ?: return null
        var fallback: String? = null
        for (i in 0 until cards.length()) {
            val group = cards.optJSONObject(i)?.optJSONArray("card_group") ?: continue
            for (j in 0 until group.length()) {
                val user = group.optJSONObject(j)?.optJSONObject("user") ?: continue
                val id = user.str("id")
                if (id.isBlank()) continue
                if (user.str("screen_name") == name) return id
                if (fallback == null) fallback = id
            }
        }
        return fallback
    }

    private suspend fun postJson(url: String, form: Map<String, String>): JSONObject {
        val cookie = loginCookie()
        var st = st()
        var root = try {
            Api.post(url, form + ("st" to st), cookie, st)
        } catch (e: ApiHttpException) {
            if (!e.isCsrfRejection()) throw e
            st = config(force = true).st
            Api.post(url, form + ("st" to st), cookie, st)
        }
        if (root.optInt("ok", 0) != 1 && (root.str("msg").contains("st", ignoreCase = true) || isCsrfBody(root))) {
            st = config(force = true).st
            root = Api.post(url, form + ("st" to st), cookie, st)
        }
        return root
    }

    private fun isCsrfBody(root: JSONObject): Boolean =
        root.str("errno") == "100006" || root.str("msg").contains("非法")

    private fun ApiHttpException.isCsrfRejection(): Boolean =
        code == 403 || body.contains("100006") || body.contains("请求非法")

    private fun isClientLogin(): Boolean =
        session?.loginType == LOGIN_TYPE_CLIENT

    private fun checkDesktopOk(root: JSONObject, fallback: String): JSONObject {
        if (root.optInt("ok", 0) != 1) {
            throw ApiException(root.str("msg").ifBlank { root.str("message", fallback) })
        }
        return root
    }

    private suspend fun postOk(url: String, form: Map<String, String>): Boolean {
        val root = postJson(url, form)
        if (root.optInt("ok", 0) != 1) throw ApiException(root.str("msg", "操作失败"))
        return true
    }

    suspend fun likeComment(id: String, liked: Boolean): Boolean {
        if (!commentLikeInFlight.add(id)) throw ApiException("正在处理点赞，请稍候")
        return try {
            if (isClientChannel()) {
                containerPost(
                    if (liked) "like/destroy" else "like/update",
                    form = mapOf("object_id" to id, "object_type" to "comment"),
                )
                true
            } else {
                try {
                    postOk(
                        if (liked) "https://m.weibo.cn/comment/dislike" else "https://m.weibo.cn/comment/like",
                        mapOf("id" to id),
                    )
                } catch (e: Throwable) {
                    if (e is CancellationException || !shouldFallbackLikeToDesktop(e) || !hasDesktopCookie()) {
                        throw e
                    }
                    val body = JSONObject()
                        .put("object_id", id)
                        .put("object_type", "comment")
                        .toString()
                    checkDesktopOk(
                        desktopPost(
                            if (liked) "/ajax/statuses/destroyLike" else "/ajax/statuses/updateLike",
                            json = body,
                        ),
                        "操作失败",
                    )
                    true
                }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            throw ApiException(formatLikeErrorMessage(t), (t as? ApiException)?.errno)
        } finally {
            commentLikeInFlight.remove(id)
        }
    }

    /** 同一条微博连点两下会连着打两次接口，微博随即回 20016「update weibo too fast!」。 */
    private val likeBusy = java.util.Collections.synchronizedMap(HashMap<String, Long>())
    private val likeInFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val commentLikeInFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val likeRateLock = Mutex()

    @Volatile
    private var lastLikeApiAt: Long = 0L

    fun isLikeInFlight(id: String): Boolean = id.isNotBlank() && likeInFlight.contains(id)

    fun isCommentLikeInFlight(id: String): Boolean = id.isNotBlank() && commentLikeInFlight.contains(id)

    private fun hasDesktopCookie(): Boolean {
        val active = session ?: return false
        if (!hasSession()) return false
        val header = CookieVault.desktopAuthHeader(active.cookies, CookieVault.WEIBO_COM)
            .ifBlank { active.cookie }
        return header.contains("SUB=")
    }

    private suspend fun performLike(id: String, liked: Boolean) {
        if (isClientChannel()) {
            containerPost(
                if (liked) "like/cancel_like" else "like/set_like",
                form = mapOf("id" to id),
            )
            return
        }
        try {
            postOk(
                if (liked) "https://m.weibo.cn/api/attitudes/destroy"
                else "https://m.weibo.cn/api/attitudes/create",
                if (liked) mapOf("id" to id) else mapOf("id" to id, "attitude" to "heart"),
            )
        } catch (e: Throwable) {
            if (e is CancellationException || !shouldFallbackLikeToDesktop(e) || !hasDesktopCookie()) {
                throw e
            }
            val body = JSONObject().put("id", id).toString()
            checkDesktopOk(
                desktopPost(
                    if (liked) "/ajax/statuses/cancelLike" else "/ajax/statuses/setLike",
                    json = body,
                ),
                "操作失败",
            )
        }
    }

    suspend fun like(id: String, liked: Boolean): Boolean {
        if (!likeInFlight.add(id)) throw ApiException("正在处理点赞，请稍候")
        return try {
            likeRateLock.withLock {
                val now = System.currentTimeMillis()
                val sameStatusWait = synchronized(likeBusy) {
                    val last = likeBusy[id]
                    if (last != null) (LIKE_COOLDOWN_MS - (now - last)).coerceAtLeast(0L) else 0L
                }
                val pacingWait = (LIKE_PACING_MS - (now - lastLikeApiAt)).coerceAtLeast(0L)
                val waitMs = maxOf(sameStatusWait, pacingWait)
                if (waitMs > 0L) delay(waitMs)
                try {
                    performLike(id, liked)
                } finally {
                    val finishedAt = System.currentTimeMillis()
                    lastLikeApiAt = finishedAt
                    synchronized(likeBusy) { likeBusy[id] = finishedAt }
                }
            }
            App.cache.invalidate(
                Api.url("https://m.weibo.cn/statuses/show", mapOf("id" to id)),
                cookie(),
            )
            true
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            synchronized(likeBusy) { likeBusy.remove(id) }
            throw ApiException(formatLikeErrorMessage(t), (t as? ApiException)?.errno)
        } finally {
            likeInFlight.remove(id)
        }
    }

    /** 切换微博账号里的收藏状态，[favorited] 表示切换前的状态，不影响本地收藏。 */
    suspend fun favorite(id: String, favorited: Boolean): Boolean {
        if (!hasSession()) throw ApiException(LOGIN_REQUIRED, errno = "-100")
        if (isClientChannel()) {
            containerPost(
                if (favorited) "favorites/destroy" else "favorites/create",
                form = mapOf("id" to id),
            )
        } else {
            postOk(
                "https://m.weibo.cn/api/favorites/${if (favorited) "destroy" else "create"}",
                mapOf("id" to id),
            )
        }
        App.cache.invalidate(
            Api.url("https://m.weibo.cn/statuses/show", mapOf("id" to id)),
            cookie(),
        )
        return true
    }

    /** 将当前账号的微博收藏合并到全局本地收藏，保留已有的本地收藏。 */
    suspend fun syncLocalFavorites(): Int {
        if (!hasSession()) throw ApiException(LOGIN_REQUIRED, errno = "-100")
        var cursor: String? = null
        val seenCursors = HashSet<String>()
        var added = 0
        var changed = false
        while (true) {
            val page = cloudFavorites(cursor, force = true)
            withContext(Dispatchers.Main.immediate) {
                page.items.forEach { status ->
                    if (!isFavorited(status.id)) added++
                    store.addFavorite(status)
                    localFavoriteIds[status.id] = true
                }
            }
            changed = changed || page.items.isNotEmpty()
            val next = page.sinceId?.takeIf { it.isNotBlank() && seenCursors.add(it) } ?: break
            cursor = next
        }
        if (changed) {
            withContext(Dispatchers.Main.immediate) { favoritesVersion++ }
        }
        return added
    }

    /**
     * 关注 / 取消关注。
     *
     * 容器通道的 `friendships/create`、`friendships/destroy` 要求 appkey 拿到该接口授权，
     * 微博收紧后只会返回 `40314 permission denied! Need a high level appkey!`。这种情况改走网页通道：
     * 先试 H5 的 `m.weibo.cn/api/friendships/create`（带 `st`），再退桌面 AJAX
     * `weibo.com/ajax/friendships/create`（写操作必须 form-encoded，`create` 用 `friend_uid`、
     * `destory` 用 `uid`，拼写按上游实际实现保留）。
     */
    suspend fun follow(uid: String, follow: Boolean): Boolean {
        var lastFailure: Throwable? = null
        if (isClientChannel()) {
            try {
                containerPost(
                    if (follow) "friendships/create" else "friendships/destroy",
                    form = mapOf("uid" to uid),
                )
                applyFollow(uid)
                return true
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                if (!isAppkeyRejection(t)) throw t
                lastFailure = t
            }
        }
        try {
            followViaMobileWeb(uid, follow)
            applyFollow(uid)
            return true
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            lastFailure = t
        }
        try {
            followViaDesktop(uid, follow)
            applyFollow(uid)
            return true
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            lastFailure = t
        }
        throw lastFailure?.takeIf { it is ApiException && !isAppkeyRejection(it) }
            ?: ApiException("关注失败，请稍后重试")
    }

    /** 关注状态变化后刷掉个人主页的容器缓存，让主页重新拉取；关注名单缓存一并作废。 */
    private fun applyFollow(uid: String) {
        followedUidCache = null
        App.cache.invalidate(
            Api.url(
                "https://m.weibo.cn/api/container/getIndex",
                mapOf("type" to "uid", "value" to uid),
            ),
            loginCookie(),
        )
    }

    private suspend fun followViaMobileWeb(uid: String, follow: Boolean) {
        val cookie = loginCookie()
        val url = if (follow) {
            "https://m.weibo.cn/api/friendships/create"
        } else {
            // The mobile web app really uses this spelling for unfollow.
            "https://m.weibo.cn/api/friendships/destory"
        }
        var st = st()
        var root = Api.post(url, mapOf("uid" to uid, "st" to st), cookie, st)
        if (!root.has("data") && root.optInt("ok", 0) != 1 &&
            root.str("msg").contains("st", ignoreCase = true)
        ) {
            st = config(force = true).st
            root = Api.post(url, mapOf("uid" to uid, "st" to st), cookie, st)
        }
        val ok = root.has("data") || root.optInt("ok", 0) == 1
        if (!ok) {
            throw ApiException(
                root.str("msg", "操作失败"),
                root.str("errno").ifBlank { null },
            )
        }
    }

    /**
     * 桌面端关注：网页版对这两个接口的参数名不对称——关注传 `friend_uid`，
     * 取消关注传 `uid`，而且取消关注的路径上游拼成了 `destory`。
     */
    private suspend fun followViaDesktop(uid: String, follow: Boolean) {
        if (!hasDesktopCookie()) throw ApiException(LOGIN_REQUIRED)
        val path = if (follow) "/ajax/friendships/create" else "/ajax/friendships/destory"
        val form = if (follow) mapOf("friend_uid" to uid) else mapOf("uid" to uid)
        checkDesktopOk(desktopPost(path, form = form), "操作失败")
    }

    suspend fun comment(
        id: String,
        mid: String,
        text: String,
        picIds: List<String> = emptyList(),
    ): Boolean {
        PeacePolicy.requireWritable("发表评论")
        val effectiveText = if (picIds.isNotEmpty() && text.isBlank()) "图片评论" else text
        val ok = if (isClientChannel()) {
            val mediaList = picIds.map { fid ->
                uploadedContainerMedia.remove(fid) ?: ContainerApi.UploadedMedia(fid = fid)
            }
            containerPost(
                "comments/create",
                form = ContainerApi.buildCommentParts(id, effectiveText, mediaList),
            )
            true
        } else if (picIds.isNotEmpty() && hasDesktopCookie()) {
            val root = desktopPost(
                "/ajax/comments/create",
                form = mapOf(
                    "id" to id,
                    "comment" to effectiveText,
                    "pic_id" to picIds.joinToString(","),
                    "is_repost" to "0",
                    "is_comment" to "0",
                ),
            )
            if (root.optInt("ok", 0) != 1) {
                throw ApiException(root.str("msg").ifBlank { root.str("message", "评论失败") })
            }
            true
        } else {
            // The mobile endpoint takes the body as `content`; `comment` gets rejected as 100013 参数缺失.
            val form = LinkedHashMap<String, String>()
            form["id"] = id
            form["mid"] = mid.ifBlank { id }
            form["content"] = effectiveText
            if (picIds.isNotEmpty()) form["picId"] = picIds.joinToString(",")
            postOk("https://m.weibo.cn/api/comments/create", form)
        }
        App.cache.clear()
        return ok
    }

    /**
     * Answers a comment inside its own thread. `cid` is the comment being answered: a top-level
     * comment id for the first reply, or a reply id to nest under that particular reply. The
     * created reply comes back so the thread can show it without re-reading a lagging list.
     */
    suspend fun replyComment(
        id: String,
        mid: String,
        cid: String,
        text: String,
        picIds: List<String> = emptyList(),
    ): Comment {
        PeacePolicy.requireWritable("回复评论")
        val effectiveText = if (picIds.isNotEmpty() && text.isBlank()) "图片评论" else text
        if (isClientChannel()) {
            val mediaList = picIds.map { fid ->
                uploadedContainerMedia.remove(fid) ?: ContainerApi.UploadedMedia(fid = fid)
            }
            val root = containerPost(
                "comments/reply",
                form = ContainerApi.buildReplyCommentParts(id, cid, effectiveText, mediaList),
            )
            App.cache.clear()
            return Comment.from(root, depth = 1) ?: throw ApiException("回复失败")
        }
        if (picIds.isNotEmpty() && hasDesktopCookie()) {
            val root = desktopPost(
                "/ajax/comments/reply",
                form = mapOf(
                    "id" to id,
                    "cid" to cid,
                    "comment" to effectiveText,
                    "pic_id" to picIds.joinToString(","),
                    "is_repost" to "0",
                    "is_comment" to "0",
                ),
            )
            if (root.optInt("ok", 0) != 1) {
                throw ApiException(root.str("msg").ifBlank { root.str("message", "回复失败") })
            }
            App.cache.clear()
            return Comment.from(root.optJSONObject("data"), depth = 1)
                ?: throw ApiException("回复失败")
        }
        val form = LinkedHashMap<String, String>()
        form["id"] = id
        form["mid"] = mid.ifBlank { id }
        form["cid"] = cid
        form["content"] = effectiveText
        if (picIds.isNotEmpty()) form["picId"] = picIds.joinToString(",")
        val root = postJson("https://m.weibo.cn/api/comments/reply", form)
        if (root.optInt("ok", 0) != 1) throw ApiException(root.str("msg").ifBlank { root.str("message", "回复失败") })
        App.cache.clear()
        return Comment.from(root.optJSONObject("data"), depth = 1)
            ?: throw ApiException("回复失败")
    }

    /**
     * 删除自己发出的一条评论（顶层评论与楼中楼回复共用，[cid] 即评论 id）。
     * 客户端通道走容器协议 `comments/destroy`（cid），与 comments/create、comments/reply 同族；
     * 网页通道走 m 站 `api/comments/delete`（cid，postJson 自动带 st）。
     * 删完清缓存，免得正文重进时还从缓存里读到这条评论。
     */
    suspend fun deleteComment(cid: String): Boolean {
        PeacePolicy.requireWritable("删除评论")
        if (isClientChannel()) {
            containerPost("comments/destroy", form = mapOf("cid" to cid))
        } else {
            postOk("https://m.weibo.cn/api/comments/delete", mapOf("cid" to cid))
        }
        App.cache.clear()
        return true
    }

    suspend fun repost(
        id: String,
        mid: String,
        text: String,
        visible: Int = 0,
        picIds: List<String> = emptyList(),
        listId: String? = null,
    ): Boolean {
        PeacePolicy.requireWritable("转发微博")
        val ok = if (isClientChannel()) {
            if (picIds.isNotEmpty()) {
                val mediaList = picIds.map { fid ->
                    uploadedContainerMedia.remove(fid) ?: ContainerApi.UploadedMedia(fid = fid)
                }
                val parts = ContainerApi.buildRepostParts(id, text, visible, mediaList, listId)
                containerPostMultipart(
                    "statuses/repost",
                    parts = parts,
                    queryExtra = mapOf(
                        "luicode" to "10000001",
                        "uicode" to "10000713",
                        "moduleID" to "704",
                    ),
                )
            } else {
                val form = linkedMapOf(
                    "id" to id,
                    "status" to text,
                    "visible" to visible.toString(),
                )
                if (visible == 3 && !listId.isNullOrBlank()) {
                    form["list_id"] = listId
                }
                containerPost("statuses/repost", form = form)
            }
            true
        } else {
            val form = LinkedHashMap<String, String>()
            form["id"] = id
            form["mid"] = mid.ifBlank { id }
            form["content"] = if (picIds.isNotEmpty() && text.isBlank()) "转发微博" else text
            if (visible != 0) form["visible"] = visible.toString()
            if (visible == 3 && !listId.isNullOrBlank()) form["list_id"] = listId
            if (picIds.isNotEmpty()) form["picId"] = picIds.joinToString(",")
            postOk("https://m.weibo.cn/api/statuses/repost", form)
        }
        App.cache.clear()
        return ok
    }

    suspend fun publish(
        text: String,
        picIds: List<String>,
        visible: Int = 0,
        listId: String? = null,
    ): Boolean {
        PeacePolicy.requireWritable("发布微博")
        val ok = if (isClientChannel()) {
            val mediaList = picIds.map { fid ->
                uploadedContainerMedia.remove(fid) ?: ContainerApi.UploadedMedia(fid = fid)
            }
            // 图文与视频互斥的兜底校验：UI 已互斥，这里防其他调用方混传。
            if (mediaList.size > 1 && mediaList.any { it.type == "video" }) {
                throw ApiException("视频不能与图片一起发布")
            }
            val parts = ContainerApi.buildPublishParts(text, visible, mediaList, listId)
            val sendResp = containerPostMultipart("statuses/send", parts = parts)
            if (mediaList.any { it.type == "livephoto" || it.type == "video" }) {
                ProbeLog.append("publish_send_response", sendResp)
            }
            true
        } else {
            val form = LinkedHashMap<String, String>()
            form["content"] = text
            form["visible"] = visible.toString()
            if (visible == 3 && !listId.isNullOrBlank()) form["list_id"] = listId
            if (picIds.isNotEmpty()) form["pic_ids"] = picIds.joinToString(",")
            postOk("https://m.weibo.cn/api/statuses/update", form)
        }
        App.cache.clear()
        return ok
    }

    suspend fun deleteStatus(id: String, mid: String = ""): Boolean {
        PeacePolicy.requireWritable("删除微博")
        val targetMid = mid.ifBlank { id }
        val ok = if (isClientChannel()) {
            containerPost("statuses/destroy", form = mapOf("id" to targetMid))
            true
        } else {
            postOk(
                "https://m.weibo.cn/profile/delMyblog",
                mapOf("mid" to targetMid),
            )
        }
        store.removeFavorite(id)
        if (targetMid != id) store.removeFavorite(targetMid)
        withContext(Dispatchers.Main.immediate) {
            if (localFavoriteIds.remove(id) != null || (targetMid != id && localFavoriteIds.remove(targetMid) != null)) {
                favoritesVersion++
            }
            deletedStatusIds[id] = true
            if (targetMid.isNotBlank()) deletedStatusIds[targetMid] = true
            deletedVersion++
        }
        App.cache.clear()
        return ok
    }

    suspend fun emotions(): List<EmojiSection> {
        val activeCookie = cookie().orEmpty()
        if (cachedEmotionSections.isNotEmpty() && cachedEmotionCookie == activeCookie) {
            return cachedEmotionSections
        }
        val sections = try {
            val root = Api.getDesktop("https://weibo.com/ajax/statuses/config", activeCookie)
            parseWeiboEmotions(root)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            emptyList()
        }
        if (sections.isNotEmpty()) {
            cachedEmotionSections = sections
            cachedEmotionCookie = activeCookie
            return sections
        }
        return FallbackWeiboEmojiSections
    }

    suspend fun mentionCandidates(query: String): List<User> {
        val friends = loadMentionFriends()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return friends.take(20)
        val merged = LinkedHashMap<String, User>()
        friends.filter { it.name.contains(trimmed, ignoreCase = true) }
            .forEach { merged.putIfAbsent(it.id, it) }
        val searched = try {
            searchUsers(trimmed, page = 1, force = false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
        searched.forEach { merged.putIfAbsent(it.id, it) }
        return merged.values.take(20)
    }

    private suspend fun loadMentionFriends(): List<User> {
        val uid = session?.uid.orEmpty()
        if (cachedMentionFriends.isNotEmpty() && cachedMentionUid == uid) {
            return cachedMentionFriends
        }
        if (isClientChannel() && uid.isNotBlank()) {
            val containerFriends = runCatching {
                val root = containerGet(
                    "friendships/friends",
                    mapOf("uid" to uid, "count" to "30", "cursor" to "0"),
                )
                val arr = root.optJSONArray("users")
                buildList<User> {
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            User.from(arr.optJSONObject(i))?.let(::add)
                        }
                    }
                }
            }.getOrDefault(emptyList())
            if (containerFriends.isNotEmpty()) {
                cachedMentionFriends = containerFriends
                cachedMentionUid = uid
                return containerFriends
            }
        }
        val cookie = cookie() ?: return emptyList()
        val fromCompose = try {
            val root = get(
                Api.url("https://m.weibo.cn/api/friendships/friends", mapOf("page" to "1")),
                cookie,
                force = false,
            )
            val arr = root.optJSONObject("data")?.optJSONArray("users")
            buildList<User> {
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        User.from(arr.optJSONObject(i))?.let(::add)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
        val fromDesktop = if (fromCompose.isEmpty() && isClientLogin() && uid.isNotBlank()) {
            runCatching {
                val root = Api.getDesktop(
                    Api.url("https://weibo.com/ajax/friendships/friends", mapOf("uid" to uid, "page" to "1")),
                    desktopCookieOrNull(),
                )
                val arr = root.optJSONArray("users")
                buildList<User> {
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            User.from(arr.optJSONObject(i))?.let(::add)
                        }
                    }
                }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val result = if (fromCompose.isNotEmpty() || fromDesktop.isNotEmpty() || uid.isBlank()) {
            fromCompose.ifEmpty { fromDesktop }
        } else {
            try {
                relations(uid, RelationKind.Following, page = 1, force = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyList()
            }
        }
        if (result.isNotEmpty()) {
            cachedMentionFriends = result
            cachedMentionUid = uid
        }
        return result
    }

    suspend fun topicCandidates(query: String): List<TopicSuggestion> {
        val trimmed = query.trim().trim('#')
        val cookie = cookie()
        if (trimmed.isEmpty()) {
            if (cachedHotspotTopics.isNotEmpty()) return cachedHotspotTopics
            val hotTopics = if (isClientChannel()) {
                emptyList()
            } else {
                try {
                    val root = get("https://m.weibo.cn/api/suggest/hotspot", cookie, force = false)
                    parseHotspotTopics(root)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    emptyList()
                }
            }
            val result = if (hotTopics.isNotEmpty()) {
                hotTopics
            } else {
                try {
                    hot(HotBoard.Realtime, force = false).take(20).map {
                        TopicSuggestion(title = it.title, desc = it.label)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    emptyList()
                }
            }
            if (result.isNotEmpty()) cachedHotspotTopics = result
            return result.take(20)
        }
        val out = LinkedHashMap<String, TopicSuggestion>()
        if (!isClientChannel()) {
            try {
                val root = get(
                    Api.url("https://m.weibo.cn/api/suggest/shotspot", mapOf("keyword" to trimmed)),
                    cookie,
                    force = false,
                )
                parseHotspotTopics(root).forEach { out.putIfAbsent(it.title, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
        if (out.isEmpty()) {
            try {
                searchTopics(trimmed, page = 1, force = false).forEach {
                    val clean = it.title.trim('#')
                    if (clean.isNotBlank()) out.putIfAbsent(clean, TopicSuggestion(clean, it.desc1))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
        out.putIfAbsent(trimmed, TopicSuggestion(title = trimmed, desc = "新话题"))
        return out.values.take(20)
    }

    suspend fun uploadImage(uri: Uri, livephoto: Boolean = false): String {
        PeacePolicy.requireWritable("上传图片")
        val resolver = context.contentResolver
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw ApiException("无法读取图片")
        val mime = resolver.getType(uri) ?: "image/jpeg"
        val name = when {
            mime.contains("png") -> "pic.png"
            mime.contains("gif") -> "pic.gif"
            mime.contains("webp") -> "pic.webp"
            else -> "pic.jpg"
        }
        if (isClientChannel()) {
            val md5Hex = ContainerApi.md5Hex(bytes)
            if (livephoto) {
                // 实况发布正解（2026-11-27）：本地把动态照片拆成静图 + 尾部视频段，
                // 双路上传后由发布媒体项关联（见 ContainerApi.uploadLivePhoto）。
                // 拆不出视频段时退回下面的普通图片发布，不让整条微博发不出去。
                val split = splitMotionPhotoBytes(bytes)
                if (split != null) {
                    val live = withContainerAuth { uid, gsid, aid ->
                        ContainerApi.uploadLivePhoto(uid, gsid, aid, split.first, split.second)
                    }
                    uploadedContainerMedia[live.fid] = live
                    return live.fid
                }
            }
            val uploaded = withContainerAuth { uid, gsid, aid ->
                ContainerApi.uploadPic(uid, gsid, aid, bytes, name, md5Hex)
            }
            uploadedContainerMedia[uploaded.fid] = uploaded
            return uploaded.fid
        }
        if (isClientLogin()) {
            val md5Hex = ContainerApi.md5Hex(bytes)
            val root = Api.uploadDesktopPic(bytes, session?.uid.orEmpty(), md5Hex, mime, desktopCookie())
            val pid = root.optJSONObject("pic")?.str("pid").orEmpty()
                .ifBlank { root.optJSONObject("data")?.optJSONObject("pics")?.optJSONObject("pic_1")?.str("pid").orEmpty() }
            if (pid.isBlank()) throw ApiException(root.str("msg").ifBlank { root.str("errno", "图片上传失败") })
            return pid
        }
        val cookie = loginCookie()
        val st = st()
        val root = Api.upload(
            "https://m.weibo.cn/api/statuses/uploadPic",
            bytes,
            name,
            mime,
            cookie,
            st,
        )
        val id = root.str("pic_id")
        if (id.isBlank()) throw ApiException(root.str("msg", "图片上传失败"))
        return id
    }

    /**
     * 发布视频（v1.93）：把所选视频流式拷进 cache 临时文件（一遍拷贝同时增量算
     * MD5，禁止整文件 readBytes），再走 [ContainerApi.uploadVideo] 的 video 分支
     * 分片上传拿 media_id，登记进 [uploadedContainerMedia] 后由 [publish] 以
     * type=video 条目发布。[onProgress] 回报 0..100 的上传百分比。
     * 仅客户端登录通道可用——网页/游客登录态没有这条链路，提前明确失败，
     * 不要让用户等传完才报错。
     */
    suspend fun uploadVideo(uri: Uri, onProgress: (Int) -> Unit = {}): String {
        PeacePolicy.requireWritable("上传视频")
        if (!isClientChannel()) throw ApiException("发布视频需要使用客户端登录")
        val resolver = context.contentResolver
        val mime = resolver.getType(uri).orEmpty()
        val displayName = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull().orEmpty()
        val fileName = displayName.ifBlank {
            if (mime.contains("quicktime")) "video.mov" else "video.mp4"
        }
        val tmp = File(context.cacheDir, "publish_video_${System.currentTimeMillis()}.tmp")
        try {
            val md5Hex = withContext(Dispatchers.IO) {
                val md5 = MessageDigest.getInstance("MD5")
                val length = resolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().buffered().use { out ->
                        val buf = ByteArray(256 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            md5.update(buf, 0, n)
                            out.write(buf, 0, n)
                            total += n
                        }
                        total
                    }
                } ?: throw ApiException("无法读取视频")
                if (length <= 0L) throw ApiException("视频内容为空")
                md5.digest().joinToString("") { "%02x".format(it) }
            }
            onProgress(0)
            val uploaded = withContainerAuth { uid, gsid, aid ->
                ContainerApi.uploadVideo(uid, gsid, aid, tmp, fileName, md5Hex) { sent, total ->
                    onProgress(if (total > 0L) (sent * 100L / total).toInt().coerceIn(0, 100) else 0)
                }
            }
            uploadedContainerMedia[uploaded.fid] = uploaded
            return uploaded.fid
        } finally {
            tmp.delete()
        }
    }

    /** 把动态照片字节拆成 (静图 JPEG, 尾部 MP4 视频段)；拆不出返回 null。 */
    private fun splitMotionPhotoBytes(bytes: ByteArray): Pair<ByteArray, ByteArray>? {
        val tmp = File(context.cacheDir, "livephoto_split.jpg")
        return try {
            tmp.writeBytes(bytes)
            val videoLength = MotionPhotoParser.parse(tmp, expectMotionPhoto = true).embeddedVideoLength
                ?: return null
            if (videoLength <= 0L || videoLength >= bytes.size.toLong()) return null
            val videoSize = videoLength.toInt()
            val still = bytes.copyOfRange(0, bytes.size - videoSize)
            val video = bytes.copyOfRange(bytes.size - videoSize, bytes.size)
            if (still.isEmpty() || video.isEmpty()) null else still to video
        } catch (_: Throwable) {
            null
        } finally {
            tmp.delete()
        }
    }

    suspend fun messages(page: Int, force: Boolean = false): List<MessageItem> {
        val raw = fetchMessages(page, force)
        return filterVisibleConversations(raw, store.hiddenConversationKeys())
    }

    private suspend fun fetchMessages(page: Int, force: Boolean): List<MessageItem> {
        if (isClientChannel()) {
            val cursor = if (page <= 1) {
                clientMessagesNextCursor = "0"
                "0"
            } else {
                clientMessagesNextCursor.takeIf { it.isNotBlank() && it != "0" } ?: return emptyList()
            }
            val root = containerGet(
                "direct_messages/user_list",
                mapOf("count" to "30", "cursor" to cursor),
            )
            val next = root.str("next_cursor")
            clientMessagesNextCursor = if (next == cursor) "0" else next
            val arr = root.optJSONArray("user_list") ?: JSONArray()
            return parseClientMessageEntries(arr)
        }
        val active = session
        if (active?.loginType == LOGIN_TYPE_CLIENT) {
            return clientMessages(page)
        }
        val root = get(
            Api.url("https://m.weibo.cn/message/msglist", mapOf("page" to page.toString())),
            cookie(),
            force,
        )
        val arr = root.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<MessageItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                MessageItem(
                    id = o.str("id"),
                    text = o.str("text"),
                    createdAt = o.str("created_at"),
                    user = User.from(o.optJSONObject("user")),
                    unread = o.int("unread"),
                    scheme = o.str("scheme"),
                    gid = chatGidOf(o.str("scheme")),
                )
            )
        }
        return out
    }

    /**
     * 删除整段会话（消息页长按删除用）。
     *
     * 一对一私信只有客户端通道有官方接口 `direct_messages/destroy_batch`
     * （按对方 uid 删整段对话）；其他登录通道没有可用接口，返回 false 让界面
     * 提示，本地列表也不动。群聊走 webim `groupchat/delete_message`
     * （id=gid、keep_entrance=0，COBO 同款），群已解散时服务端回「群不存在」，
     * 界面据此提供本地删除并隐藏。
     */
    suspend fun deleteConversation(uid: String, gid: String = ""): Boolean {
        PeacePolicy.requireWritable("删除私信会话")
        val targetGid = gid.trim()
        if (targetGid.isNotBlank()) {
            webImRequest {
                Api.postWebIm(
                    "https://api.weibo.com/webim/groupchat/delete_message.json",
                    linkedMapOf(
                        "id" to targetGid,
                        "keep_entrance" to "0",
                        "source" to WEBIM_SOURCE,
                    ),
                    it,
                )
            }
            return true
        }
        if (uid.isBlank() || !isClientChannel()) return false
        containerPost("direct_messages/destroy_batch", mapOf("uid" to uid))
        return true
    }

    /**
     * 聊天记录。接口给的是**最新在前**，[ChatPage.messages] 保持这个顺序，
     * 界面用 `reverseLayout = true` 铺，index 0 落在屏幕最下面。
     *
     * 群聊走 `api/groupchat/list`（参数 `gid`），返回是**旧→新**，这里统一翻成最新在前。
     *
     * @param maxId 取更早的一屏（传当前最旧那条的 id）
     * @param sinceId 取更新的消息（轮询用）
     */
    suspend fun chat(
        uid: String = "",
        gid: String = "",
        maxId: String? = null,
        sinceId: String? = null,
        count: Int = 20,
        force: Boolean = false,
    ): ChatPage {
        val isGroup = gid.isNotBlank()
        if (isClientChannel() && !isGroup) {
            val params = LinkedHashMap<String, String?>()
            params["uid"] = uid
            params["count"] = count.toString()
            if (!maxId.isNullOrBlank()) {
                params["max_id"] = maxId.toLongOrNull()?.minus(1)?.toString() ?: maxId
            } else if (!sinceId.isNullOrBlank()) {
                params["since_id"] = sinceId
            }
            val root = containerGet("direct_messages/conversation", params)
            val arr = root.optJSONArray("direct_messages") ?: return ChatPage(emptyList(), emptyMap(), "", 0)
            return parseClientChatPage(arr)
        }
        val active = session
        if (active?.loginType == LOGIN_TYPE_CLIENT) {
            return clientChat(uid, gid, maxId, sinceId, count)
        }
        val params = LinkedHashMap<String, String?>()
        params[if (isGroup) "gid" else "uid"] = if (isGroup) gid else uid
        params["count"] = count.toString()
        params["max_id"] = maxId
        params["since_id"] = sinceId
        if (sinceId != null) params["is_continuous"] = "1"
        val url = Api.url(
            if (isGroup) "https://m.weibo.cn/api/groupchat/list"
            else "https://m.weibo.cn/api/chat/list",
            params,
        )
        val root = get(url, cookie(), force)
        if (root.optInt("ok", 1) == 0) {
            // errno 要带出去：20003 是对方注销，界面据此不再给「重试」。
            throw ApiException(root.str("msg", "聊天记录加载失败"), root.str("errno"))
        }
        val data = root.optJSONObject("data")
            ?: return ChatPage(emptyList(), emptyMap(), "", 0)
        return parseChatPage(data, isGroup)
    }

    /** 发一条纯文字私信。群聊传 [gid]，一对一传 [uid]。 */
    suspend fun sendChat(uid: String, text: String, gid: String = ""): ChatMessage? {
        PeacePolicy.requireWritable("发送私信")
        if (isClientChannel() && gid.isBlank()) {
            val root = containerPost("direct_messages/create", mapOf("uid" to uid, "text" to text))
            return ChatMessage.fromClient(root)
        }
        if (isClientLogin()) {
            return clientSendChat(uid, gid, text)
        }
        return if (gid.isNotBlank()) {
            sendChatForm(
                "https://m.weibo.cn/api/groupchat/send",
                mapOf("gid" to gid, "content" to text),
            )
        } else {
            sendChatForm(
                "https://m.weibo.cn/api/chat/send",
                mapOf("uid" to uid, "content" to text),
            )
        }
    }

    private suspend fun desktopSuperTopicTab(
        baseId: String,
        tabId: String,
        cursor: String?,
    ): SuperTopicPage {
        val params = LinkedHashMap<String, String?>()
        params["containerid"] = baseId
        params["flowId"] = tabId
        if (cursor?.startsWith("ch:") == true) {
            val extra = runCatching { JSONObject(cursor.removePrefix("ch:")) }.getOrNull()
            extra?.keys()?.forEach { key ->
                val v = extra.opt(key)
                if (v != null && v != JSONObject.NULL) params[key] = v.toString()
            }
        }
        val root = Api.getDesktop(
            Api.url("https://weibo.com/ajax_proxy/chaohua/page", params),
            desktopCookieOrNull(),
        )
        val parsed = parseDesktopSuperTopic(root, baseId, tabId)
        return if (tabId.lowercase().endsWith("_-_video") && parsed.items.isNotEmpty()) {
            hydrateSuperTopicVideoItems(parsed)
        } else {
            parsed
        }
    }

    private suspend fun webImRequest(send: suspend (String) -> JSONObject): JSONObject {
        if (session?.let { !it.loggedIn && it.loginType == LOGIN_TYPE_CLIENT && it.gsid.isNotBlank() } == true) {
            ensureClientSession()
        }
        var root = send(desktopCookie())
        if (root.int("error_code") == 21301 && refreshClientSession(force = true)) {
            root = send(desktopCookie())
        }
        val errCode = root.int("error_code", 0)
        if (errCode != 0) {
            val msg = root.str("error").ifBlank { "私信请求失败（$errCode）" }
            throw ApiException(msg, errCode.toString())
        }
        return root
    }

    private suspend fun clientMessages(page: Int): List<MessageItem> {
        val cursor = if (page <= 1) {
            clientMessagesNextCursor = "0"
            "0"
        } else {
            clientMessagesNextCursor.takeIf { it.isNotBlank() && it != "0" } ?: return emptyList()
        }
        val url = Api.url(
            "https://api.weibo.com/webim/2/direct_messages/contacts.json",
            linkedMapOf(
                "special_source" to "3",
                "source" to WEBIM_SOURCE,
                "cursor" to cursor,
                "count" to "30",
                "is_include_folder" to "0",
            ),
        )
        val root = webImRequest { Api.getWebIm(url, it) }
        val next = root.str("next_cursor")
        clientMessagesNextCursor = if (next == cursor) "0" else next
        val arr = root.optJSONArray("contacts") ?: root.optJSONArray("user_list") ?: return emptyList()
        return parseClientMessageEntries(arr)
    }

    private fun parseClientMessageEntries(arr: JSONArray): List<MessageItem> {
        val out = ArrayList<MessageItem>(arr.length())
        for (i in 0 until arr.length()) {
            val entry = arr.optJSONObject(i) ?: continue
            val userObj = entry.optJSONObject("user")
            val dm = entry.optJSONObject("message") ?: entry.optJSONObject("direct_message")
            val user = User.from(userObj) ?: continue
            val numericId = user.id.toLongOrNull()
            if (numericId != null && numericId <= 0L) continue
            val userType = userObj?.int("type", 1) ?: 1
            if (userType !in 1..2) continue
            val folderId = dm?.str("folder_id").orEmpty()
            if (folderId.isNotBlank() && folderId != "0") continue
            val isGroup = userObj?.optJSONArray("members") != null ||
                (userObj?.int("max_member_count") ?: 0) > 0 ||
                userType == 2
            val gid = dm?.str("gid").orEmpty().ifBlank { if (isGroup) user.id else "" }
            val scheme = if (gid.isNotBlank()) {
                "/message/chat?gid=$gid"
            } else {
                "/message/chat?uid=${user.id}"
            }
            val msgId = dm?.str("idstr").orEmpty()
                .ifBlank { dm?.str("id").orEmpty() }
                .ifBlank { user.id }
            val previewText = dm?.str("text").orEmpty().ifBlank {
                if (dm?.int("type") == 499) {
                    runCatching { JSONObject(dm.str("msg")).str("content1") }.getOrNull().orEmpty()
                } else {
                    ""
                }.ifBlank { dm?.str("msg").orEmpty() }
            }
            out.add(
                MessageItem(
                    id = msgId,
                    text = previewText,
                    createdAt = dm?.str("created_at").orEmpty(),
                    user = user,
                    unread = entry.int("unread_count"),
                    scheme = scheme,
                    gid = gid,
                )
            )
        }
        return out
    }

    private suspend fun clientChat(
        uid: String,
        gid: String,
        maxId: String?,
        sinceId: String?,
        count: Int,
    ): ChatPage {
        val isGroup = gid.isNotBlank()
        val params = LinkedHashMap<String, String?>()
        params["source"] = WEBIM_SOURCE
        params["count"] = count.toString()
        if (isGroup) {
            params["convert_emoji"] = "1"
            params["query_sender"] = "1"
            params["id"] = gid
        } else {
            params["uid"] = uid
        }
        if (!maxId.isNullOrBlank()) {
            params["max_id"] = maxId.toLongOrNull()?.minus(1)?.toString() ?: maxId
        } else if (!sinceId.isNullOrBlank()) {
            params["since_id"] = sinceId
        }
        val endpoint = if (isGroup) {
            "https://api.weibo.com/webim/groupchat/query_messages.json"
        } else {
            "https://api.weibo.com/webim/2/direct_messages/conversation.json"
        }
        val root = webImRequest { Api.getWebIm(Api.url(endpoint, params), it) }
        val arr = (if (isGroup) root.optJSONArray("messages") else root.optJSONArray("direct_messages"))
            ?: return ChatPage(emptyList(), emptyMap(), "", 0)
        return parseClientChatPage(arr)
    }

    private fun parseClientChatPage(arr: JSONArray): ChatPage {
        val messages = ArrayList<ChatMessage>(arr.length())
        val users = HashMap<String, User>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            ChatMessage.fromClient(o)?.let { messages.add(it) }
            User.from(o.optJSONObject("sender"))?.let { u -> users[u.id] = u }
            User.from(o.optJSONObject("from_user"))?.let { u -> users[u.id] = u }
            User.from(o.optJSONObject("recipient"))?.let { u -> users[u.id] = u }
        }
        // 统一保证最新在前（index 0 落在 reverseLayout 底部）。
        if (messages.size >= 2) {
            val firstId = messages.first().id.toLongOrNull() ?: 0L
            val lastId = messages.last().id.toLongOrNull() ?: 0L
            if (firstId in 1 until lastId) messages.reverse()
        }
        return ChatPage(messages, users, "", messages.size)
    }

    private suspend fun clientSendChat(uid: String, gid: String, text: String): ChatMessage? {
        val isGroup = gid.isNotBlank()
        val form = LinkedHashMap<String, String>()
        form["source"] = WEBIM_SOURCE
        if (isGroup) {
            form["id"] = gid
            form["content"] = text
            form["return_detail"] = "1"
        } else {
            form["uid"] = uid
            form["text"] = text
        }
        val endpoint = if (isGroup) {
            "https://api.weibo.com/webim/groupchat/send_message.json"
        } else {
            "https://api.weibo.com/webim/2/direct_messages/new.json"
        }
        val root = webImRequest { Api.postWebIm(endpoint, form, it) }
        return ChatMessage.fromClient(root)
    }

    /**
     * 发图片私信。
     *
     * H5 是两步：先 `api/chat/upload`（multipart `file` + `tuid`）拿 `fids`，
     * 再把 `fids` 交给 `api/chat/send`（`media_type=1`，`content` 留空）。
     * 群聊的发送接口是 `api/groupchat/send`，参数换成 `gid`。
     */
    suspend fun sendChatImage(uid: String, fids: String, gid: String = ""): ChatMessage? {
        PeacePolicy.requireWritable("发送私信图片")
        val url: String
        val form: Map<String, String>
        if (gid.isNotBlank()) {
            url = "https://m.weibo.cn/api/groupchat/send"
            form = mapOf("gid" to gid, "content" to "", "media_type" to "1", "fids" to fids)
        } else {
            url = "https://m.weibo.cn/api/chat/send"
            form = mapOf("uid" to uid, "content" to "", "media_type" to "1", "fids" to fids)
        }
        return try {
            sendChatForm(url, form)
        } catch (e: ApiException) {
            // 同 uploadChatImage：服务端明确拒绝（ok != 1）才走到这里，客户端登录先续签
            // 换新网页 Cookie 再重试一次是安全的，不会重复发送。
            if (isClientLogin() && refreshClientSession(force = true)) {
                sendChatForm(url, form)
            } else {
                throw e
            }
        }
    }

    private suspend fun sendChatForm(url: String, form: Map<String, String>): ChatMessage? {
        val root = postJson(url, form)
        if (root.optInt("ok", 0) != 1) {
            // 关注门槛这类业务拦截，人话在 extra 里，msg 只有「出错了，未知错误」。
            throw ApiException(
                root.str("extra").ifBlank { root.str("msg", "发送失败") },
                root.str("errno"),
            )
        }
        return ChatMessage.from(
            root.optJSONObject("data")?.optJSONArray("msgs")?.optJSONObject(0),
        )
    }

    /**
     * 发一张图片私信（一步到位，供聊天页调用）。
     *
     * 客户端通道（gsid）走容器：图片先用发微博那套 MSS 上传（init/upload）拿到 fid，
     * 再 `direct_messages/create` 带 fid 发送——收到的图片私信在容器通道里正是
     * `attachinfo[].fid` + `media_type=1`。H5 那条路（`api/chat/upload`）只认网页
     * Cookie，客户端登录的网页 Cookie 会被 m.weibo.cn 的 SSO 直接拒掉（ok=-100 跳
     * passport 登录页，2026-11-26 实测），所以客户端会话不再走它。
     * 其余会话（网页登录、群聊）仍走 H5 两步。
     */
    suspend fun sendChatImageMessage(uid: String, uri: Uri, gid: String = ""): ChatMessage? {
        PeacePolicy.requireWritable("发送私信图片")
        if (gid.isBlank() && isClientChannel()) {
            val resolver = context.contentResolver
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw ApiException("无法读取图片")
            val mime = resolver.getType(uri) ?: "image/jpeg"
            val name = when {
                mime.contains("png") -> "pic.png"
                mime.contains("gif") -> "pic.gif"
                mime.contains("webp") -> "pic.webp"
                else -> "pic.jpg"
            }
            // create 的图片字段已实测锁定为 fids，值必须是纯数字（"param fids
            // must be digit !"）。但发微博的 unistore 上传只给复合 media_id 或图片
            // pid，永远凑不出数字 fid——数字 fid 只能来自私信年代的上传口。依次试：
            // 一、老 MSS media_upload（2014 年那套，返回数字 media_id）用客户端
            //     登录的 access_token + webim 的 source；
            // 二、webim 的 upload_pic（桌面网页聊天上传口，存在性未证实）；
            // 三、unistore 上传的候选值兜底（已知大概率被拒，留诊断）。
            val errors = ArrayList<String>()
            suspend fun createWithFids(fids: String): ChatMessage? {
                val root = containerPost(
                    "direct_messages/create",
                    mapOf("uid" to uid, "text" to "", "fids" to fids, "media_type" to "1"),
                )
                return ChatMessage.fromClient(root)
            }
            val token = session?.accessToken.orEmpty()
            if (token.isNotBlank()) {
                // access_token 放 query（OAuth 惯例），source 两个候选都试：
                // 209678993 是 webim/私信下载用的，7501641714 是容器分享的。
                val mssUrls = listOf(
                    "https://upload.api.weibo.com/2/mss/media_upload.json?source=209678993&type=image&access_token=$token",
                    "https://upload.api.weibo.com/2/mss/media_upload.json?source=7501641714&type=image&access_token=$token",
                )
                for ((index, url) in mssUrls.withIndex()) {
                    try {
                        val root = Api.upload(url, bytes, name, mime, "", null, field = "media")
                        val mediaId = root.str("media_id")
                        if (mediaId.isNotBlank() && mediaId.all { it.isDigit() }) {
                            return createWithFids(mediaId)
                        }
                        errors.add("mss${index + 1}:${root.toString().take(70)}")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ApiHttpException) {
                        errors.add("mss${index + 1}:HTTP${e.code}:${e.body.take(70)}")
                    } catch (e: Throwable) {
                        errors.add("mss${index + 1}:${e.message}")
                    }
                }
            } else {
                errors.add("mss:无accessToken")
            }
            try {
                val root = Api.upload(
                    "https://api.weibo.com/webim/2/direct_messages/upload_pic.json?source=209678993",
                    bytes, name, mime, desktopCookie(), null,
                    field = "pic",
                )
                val webFid = root.str("fid").ifBlank { root.str("media_id") }
                    .ifBlank { root.optJSONObject("data")?.str("fid").orEmpty() }
                if (webFid.isNotBlank() && webFid.all { it.isDigit() }) {
                    return createWithFids(webFid)
                }
                errors.add("webim:${root.toString().take(70)}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiHttpException) {
                errors.add("webim:HTTP${e.code}:${e.body.take(70)}")
            } catch (e: Throwable) {
                errors.add("webim:${e.message}")
            }
            val uploaded = withContainerAuth { cUid, gsid, aid ->
                ContainerApi.uploadPic(cUid, gsid, aid, bytes, name, ContainerApi.md5Hex(bytes))
            }
            val fidCandidates = buildList {
                if (uploaded.dmFid.isNotBlank() && uploaded.dmFid.all { it.isDigit() }) add(uploaded.dmFid)
                val prefix = uploaded.mediaId.substringBefore(':', "")
                if (prefix.isNotBlank() && prefix.all { it.isDigit() }) add(prefix)
                add(uploaded.dmFid)
                add(uploaded.fid)
            }.filter { it.isNotBlank() }.distinct()
            for (candidate in fidCandidates) {
                try {
                    return createWithFids(candidate)
                } catch (e: ApiException) {
                    errors.add("$candidate→${e.message}")
                    val msg = e.message.orEmpty()
                    if (!msg.contains("不能为空") && !msg.contains("参数") &&
                        !msg.contains("fids") && !msg.contains("digit")
                    ) {
                        throw e
                    }
                }
            }
            throw ApiException("发图失败：" + errors.joinToString(" | ").take(320))
        }
        val fids = uploadChatImage(uid, uri, gid)
        return sendChatImage(uid, fids, gid)
    }

    /** 上传私信图片，返回 `fids`。群聊传 [gid]，上传字段换成 `tochatid`。 */
    suspend fun uploadChatImage(uid: String, uri: Uri, gid: String = ""): String {
        PeacePolicy.requireWritable("上传私信图片")
        val resolver = context.contentResolver
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw ApiException("无法读取图片")
        val mime = resolver.getType(uri) ?: "image/jpeg"
        val name = "chat." + (mime.substringAfterLast('/', "jpg"))
        var root: JSONObject? = null
        var failure: Throwable? = null
        try {
            root = uploadChatAttempt(uid, gid, bytes, name, mime)
        } catch (e: ApiHttpException) {
            // HTTP 层被拒（多半是网页登录态失效）：先记下，续签换新 Cookie 后重试。
            failure = e
        }
        if ((root == null || root.optInt("ok", 0) != 1) && isClientLogin() &&
            refreshClientSession(force = true, bypassCooldown = true)
        ) {
            // 私信发图只有 H5 一条路（m.weibo.cn + 网页 Cookie），而客户端登录的网页 Cookie
            // 会先于 gsid 过期：文字走容器通道照常能发，图片却会被拒。续签换新 Cookie 后重试。
            try {
                root = uploadChatAttempt(uid, gid, bytes, name, mime)
                failure = null
            } catch (e: ApiHttpException) {
                failure = e
            }
        }
        val fids = root?.optJSONObject("data")?.str("fids").orEmpty()
        if (fids.isBlank()) {
            val msg = root?.str("msg").orEmpty()
            val errno = root?.str("errno").orEmpty()
            throw ApiException(
                when {
                    msg.isNotBlank() -> msg
                    errno.isNotBlank() -> "图片上传失败（$errno）"
                    root != null -> "图片上传失败：${root.toString().take(120)}"
                    else -> "图片上传失败：${failure?.message ?: "网络异常"}"
                },
                errno,
            )
        }
        return fids
    }

    /** 一次上传尝试：现取登录 Cookie 与 st，CSRF 拒绝时换新 st 再试一次。 */
    private suspend fun uploadChatAttempt(
        uid: String,
        gid: String,
        bytes: ByteArray,
        name: String,
        mime: String,
    ): JSONObject {
        val cookie = loginCookie()
        var st = st()
        var root = uploadChat(uid, gid, bytes, name, mime, cookie, st)
        if (root.optInt("ok", 0) != 1 && isCsrfBody(root)) {
            st = config(force = true).st
            root = uploadChat(uid, gid, bytes, name, mime, cookie, st)
        }
        return root
    }

    private suspend fun uploadChat(
        uid: String,
        gid: String,
        bytes: ByteArray,
        name: String,
        mime: String,
        cookie: String,
        st: String,
    ) = Api.upload(
        "https://m.weibo.cn/api/chat/upload",
        bytes,
        name,
        mime,
        cookie,
        st,
        field = "file",
        extra = if (gid.isNotBlank()) mapOf("tochatid" to gid) else mapOf("tuid" to uid),
    )

    /** 收到的赞首屏桌面受阻后固定走容器分页链的账号 uid，避免两通道游标混用。 */
    @Volatile
    private var likeTabForceContainerUid: String? = null

    suspend fun notifications(tab: NotificationTab, maxId: String? = null): NotificationPage {
        if (!hasSession()) throw ApiException(LOGIN_REQUIRED, errno = "-100")
        if (tab == NotificationTab.Like) return likeNotifications(maxId)
        if (isClientChannel()) {
            val path = when (tab) {
                NotificationTab.AtWeibo -> "statuses/mentions"
                NotificationTab.AtComment -> "comments/mentions"
                NotificationTab.Comment -> "comments/to_me"
                NotificationTab.SentComment -> "comments/by_me"
                NotificationTab.Like -> "like/to_me"
            }
            val params = LinkedHashMap<String, String?>()
            params["count"] = "20"
            if (!maxId.isNullOrBlank() && maxId != "0") params["max_id"] = maxId
            return parseContainerNotifications(containerGet(path, params), tab)
        }
        val params = LinkedHashMap<String, String?>()
        if (!maxId.isNullOrBlank() && maxId != "0") params["max_id"] = maxId
        val url = Api.url("https://weibo.com${tab.path}", params)
        return try {
            val root = Api.getDesktop(url, desktopCookieOrNull())
            parseDesktopNotifications(root, tab)
        } catch (e: ApiException) {
            if (isClientLogin() && e.errno == "-100" && refreshClientSession(force = true)) {
                parseDesktopNotifications(Api.getDesktop(url, desktopCookieOrNull()), tab)
            } else {
                throw e
            }
        } catch (e: ApiHttpException) {
            if (isClientLogin() && (e.code == 403 || e.code == 418 || e.code == 432) && refreshClientSession(force = true)) {
                parseDesktopNotifications(Api.getDesktop(url, desktopCookieOrNull()), tab)
            } else {
                throw e
            }
        }
    }

    /**
     * 收到的赞优先走桌面端 `ajax/message/attitudes`：客户端容器 `like/to_me`
     * 只回微博被赞，会漏掉未读数已统计的评论被赞（COBO a15b0a5c）。
     * 仅客户端通道首屏桌面请求受阻时回退容器，并固定同一分页链不混游标。
     */
    private suspend fun likeNotifications(maxId: String?): NotificationPage {
        val isFirstPage = maxId.isNullOrBlank() || maxId == "0"
        val activeUid = session?.uid.orEmpty()
        if (isFirstPage) likeTabForceContainerUid = null
        val useContainerFallback = isClientChannel() && !isFirstPage &&
            likeTabForceContainerUid != null && likeTabForceContainerUid == activeUid
        if (!useContainerFallback) {
            val params = LinkedHashMap<String, String?>()
            if (!isFirstPage) params["max_id"] = maxId
            val url = Api.url("https://weibo.com${NotificationTab.Like.path}", params)
            try {
                return parseDesktopNotifications(
                    Api.getDesktop(url, desktopCookieOrNull(), "https://weibo.com/like/inbox"),
                    NotificationTab.Like,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                if (!isClientChannel() || !isFirstPage) throw t
                likeTabForceContainerUid = activeUid
            }
        }
        val params = LinkedHashMap<String, String?>()
        params["count"] = "20"
        if (!isFirstPage) params["max_id"] = maxId
        return parseContainerNotifications(
            containerGet("like/to_me", params),
            NotificationTab.Like,
        )
    }

    suspend fun profileFor(cookie: String?, uid: String, force: Boolean = false): User? {
        if (isClientChannel() && (cookie == null || cookie == this.cookie())) {
            runCatching {
                User.from(containerGet("profile", mapOf("uid" to uid)).optJSONObject("userInfo"))
            }.onFailure { if (it is CancellationException) throw it }.getOrNull()?.let { return it }
            runCatching {
                User.from(containerGet("users/show", mapOf("uid" to uid)))
            }.onFailure { if (it is CancellationException) throw it }.getOrNull()?.let { return it }
        }
        if (session?.loginType == LOGIN_TYPE_CLIENT) {
            desktopProfile(uid)?.let { return it }
        }
        val url = Api.url(
            "https://m.weibo.cn/api/container/getIndex",
            mapOf("type" to "uid", "value" to uid),
        )
        fun pick(root: JSONObject): User? =
            User.from(root.optJSONObject("data")?.optJSONObject("userInfo"))

        runCatching { pick(get(url, cookie, force)) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()?.let { return it }

        // 缓存里可能躺着早先的失败响应（`ok:0`、登录墙，或者没有 userInfo 的旧结构），
        // 那样主页会一直显示 0 关注 0 粉丝。命中空壳就强制回源一次，再试 containerid 形式。
        if (!force) {
            runCatching { pick(get(url, cookie, true)) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()?.let { return it }
            val alt = Api.url(
                "https://m.weibo.cn/api/container/getIndex",
                mapOf("containerid" to "100505$uid"),
            )
            runCatching { pick(get(alt, cookie, true)) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()?.let { return it }
        }
        return desktopProfile(uid)
    }

    private suspend fun desktopProfile(uid: String): User? {
        suspend fun fetchWith(cookieStr: String?): User? {
            if (cookieStr.isNullOrBlank()) return null
            return runCatching {
                val info = Api.getDesktop(
                    Api.url("https://weibo.com/ajax/profile/info", mapOf("uid" to uid)),
                    cookieStr,
                )
                if (info.optInt("ok", 0) != 1) null
                else User.from(info.optJSONObject("data")?.optJSONObject("user"))
            }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        }
        val primary = desktopCookieOrNull()
        fetchWith(primary)?.let { return it }
        val visitor = runCatching { visitorFor(stale = null) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
        if (!visitor.isNullOrBlank() && visitor != primary) {
            fetchWith(visitor)?.let { return it }
        }
        return null
    }

    suspend fun profile(uid: String, force: Boolean = false): User? =
        profileFor(cookie(), uid, force)

    private val profileLikeTimesCache = HashMap<String, Map<String, Long>>()

    /**
     * 他人主页流里「赞过的微博」的点赞时间表：mblog id -> 点赞时刻（毫秒）。
     * 赞容器（`230869<uid>_-_mix`）每张卡 itemid 的尾段是点赞序号；序号与微博 id
     * 同一套时间编码（高 42 位起 ≈ 秒 * 2^22，探针实测两组 (id, created_at)
     * 校准偏移完全一致），用容器里微博自身的 (created_at, id) 校准偏移后即可
     * 解出点赞时间。取不到返回空表，主页流退化为只分组、不带时间。
     */
    suspend fun profileLikeTimes(uid: String, force: Boolean = false): Map<String, Long> {
        if (!force) profileLikeTimesCache[uid]?.let { return it }
        val result = runCatching { fetchProfileLikeTimes(uid) }.getOrDefault(emptyMap())
        if (result.isNotEmpty()) profileLikeTimesCache[uid] = result
        return result
    }

    private suspend fun fetchProfileLikeTimes(uid: String): Map<String, Long> {
        val cid = "230869${uid}_-_mix"

        suspend fun fetchPage(sinceId: String?): JSONObject? {
            return try {
                if (isClientChannel()) {
                    val params = mutableMapOf("containerid" to cid, "count" to "20")
                    if (!sinceId.isNullOrBlank()) params["since_id"] = sinceId
                    containerGet("profile/statuses", params)
                } else {
                    val params = mutableMapOf("containerid" to cid)
                    if (!sinceId.isNullOrBlank()) params["since_id"] = sinceId
                    get(Api.url("https://m.weibo.cn/api/container/getIndex", params), cookie(), false)
                }
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                null
            }
        }

        fun cardsOf(page: JSONObject?): JSONArray? =
            page?.optJSONArray("cards") ?: page?.optJSONObject("data")?.optJSONArray("cards")

        fun cursorOf(page: JSONObject?): String =
            page?.optJSONObject("cardlistInfo")?.str("since_id")?.ifBlank { null }
                ?: page?.optJSONObject("data")?.optJSONObject("cardlistInfo")?.str("since_id")?.ifBlank { null }
                ?: page?.optJSONObject("data")?.str("since_id")?.ifBlank { null }
                ?: page?.str("since_id").orEmpty()

        val entries = LinkedHashMap<String, Long>()
        val offsets = ArrayList<Long>()

        fun collect(cards: JSONArray?) {
            if (cards == null) return
            fun handle(card: JSONObject) {
                val mblog = card.optJSONObject("mblog") ?: return
                val mid = mblog.str("idstr").ifBlank { mblog.str("id") }
                val midLong = mid.toLongOrNull() ?: return
                val createdSec = parseWeiboTimeMillis(mblog.str("created_at")) / 1000
                if (createdSec > 0) offsets.add(createdSec - (midLong shr 22))
                val entry = card.str("itemid").substringAfterLast('_', "")
                    .takeIf { it.isNotBlank() && it.all(Char::isDigit) }
                    ?.toLongOrNull() ?: return
                entries.putIfAbsent(mid, entry)
            }
            for (i in 0 until cards.length()) {
                val card = cards.optJSONObject(i) ?: continue
                handle(card)
                val group = card.optJSONArray("card_group") ?: continue
                for (k in 0 until group.length()) {
                    group.optJSONObject(k)?.let { handle(it) }
                }
            }
        }

        var cursor: String? = null
        var pages = 0
        while (pages < 6) {
            pages++
            val page = fetchPage(cursor) ?: break
            val before = entries.size
            collect(cardsOf(page))
            val next = cursorOf(page).ifBlank { null }
            if (next == null || next == cursor || entries.size == before) break
            cursor = next
        }
        if (entries.isEmpty() || offsets.isEmpty()) return emptyMap()
        val offset = offsets.sorted()[offsets.size / 2]
        val out = HashMap<String, Long>(entries.size)
        for ((mid, entry) in entries) {
            out[mid] = ((entry shr 22) + offset) * 1000L
        }
        return out
    }

    // ---- 主页「更多」菜单：关注分组 / 基本资料 / 拉黑 ----

    /** 桌面端 cookie：`.weibo.com` 自己的 XSRF-TOKEN 要留着，身份字段再从别的域补齐。 */
    private fun desktopCookie(): String {
        val active = session?.takeIf { hasSession() } ?: throw ApiException(LOGIN_REQUIRED)
        val header = CookieVault.desktopAuthHeader(active.cookies, CookieVault.WEIBO_COM)
            .ifBlank { active.cookie }
        if (!header.contains("SUB=")) throw ApiException(LOGIN_REQUIRED)
        return header
    }

    private fun desktopXsrf(): String? {
        val active = session ?: return null
        return CookieVault.cookieValue(active.cookies, CookieVault.WEIBO_COM, "XSRF-TOKEN")
            ?: CookieVault.cookieValue(active.cookies, CookieVault.WEIBO_CN, "XSRF-TOKEN")
    }

    /**
     * `.weibo.com` 的 XSRF-TOKEN 过期时，读一次主站配置让服务端重发一份。
     * 这条响应只是用来种 cookie，内容本身不用。
     */
    private suspend fun refreshDesktopAuth() {
        runCatching { Api.getDesktop("https://weibo.com/ajax/config/get_config", desktopCookie()) }
    }

    /**
     * 桌面端写操作。`errno:100006 / 请求非法` 说明 XSRF 过期了，刷新一次再重试；
     * 其余错误原样抛出，别把「没有权限」误当成令牌问题。
     */
    private suspend fun desktopPost(
        path: String,
        form: Map<String, String>? = null,
        json: String? = null,
        referer: String = "https://weibo.com/",
    ): JSONObject {
        if (session?.let { !it.loggedIn && it.loginType == LOGIN_TYPE_CLIENT && it.gsid.isNotBlank() } == true) {
            ensureClientSession()
        }
        val url = "https://weibo.com$path"
        suspend fun send(): JSONObject {
            val cookie = desktopCookie()
            val token = desktopXsrf()
            return if (json != null) {
                Api.postDesktopJson(url, json, cookie, token)
            } else {
                Api.postDesktopForm(url, form.orEmpty(), cookie, token, referer)
            }
        }
        var last: Throwable? = null
        for (attempt in 0..1) {
            if (attempt == 1) refreshDesktopAuth()
            try {
                val root = send()
                if (!isCsrfBody(root) || attempt == 1) return root
            } catch (e: ApiHttpException) {
                if (!e.isCsrfRejection() || attempt == 1) throw e
                last = e
            }
        }
        throw last ?: ApiException("操作失败")
    }

    /**
     * 某个人的关注分组：能勾选的自建分组 + 他当前已在的分组。
     *
     * 分组列表复用首页中间栏那份 `ajax/feed/allGroups`，两处以后看到的是同一批；
     * 已加入的从 `ajax/profile/getGroupList` 取，提交时原样当作 `origin_list_ids`。
     *
     * `getGroupList` 只认「自己关注的人」，没关注时直接 400，网页端也是把这次读取吞掉
     * 当空处理，所以这里同样兜成空列表，别让它把整个菜单点死。
     */
    suspend fun profileGroups(uid: String): ProfileGroupSelection {
        if (guest) throw ApiException(LOGIN_REQUIRED)
        val assigned = runCatching {
            parseGroupIds(
                Api.getDesktop(
                    Api.url("https://weibo.com/ajax/profile/getGroupList", mapOf("uid" to uid)),
                    desktopCookie(),
                ),
            )
        }.getOrDefault(emptyList())
        val groups = followGroups(force = true).map { group ->
            ProfileGroup(
                gid = group.gid,
                name = group.title,
                joined = group.gid in assigned,
            )
        }
        return ProfileGroupSelection(groups, assigned)
    }

    /**
     * 新建关注分组：网页端 `ajax/profile/createGroup`。
     *
     * `isOpen` 是「公开分组」开关，这里固定建私有分组；建完把分组列表缓存清掉，
     * 下次打开对话框会重新打一遍 `ajax/feed/allGroups` 拿到新的那一项。
     */
    suspend fun createProfileGroup(name: String): ProfileGroup {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) throw ApiException("分组名称不能为空")
        if (isClientChannel()) {
            val root = containerPost("groups/create", form = mapOf("name" to trimmed, "mode" to "private"))
            cachedFollowGroupsAt = 0L
            return ProfileGroup(
                gid = root.str("idstr").ifBlank { root.str("id") },
                name = root.str("name").ifBlank { trimmed },
            )
        }
        val json = JSONObject()
            .put("name", trimmed)
            .put("isOpen", false)
            .toString()
        val root = desktopWrite("新建分组失败", "/ajax/profile/createGroup", json)
        val data = root.optJSONObject("data")
        if (root.optInt("ok", 0) != 1 || data == null) {
            throw ApiException(root.str("msg").ifBlank { root.str("message", "新建分组失败") })
        }
        cachedFollowGroupsAt = 0L
        return ProfileGroup(
            gid = data.str("idstr").ifBlank { data.str("id") },
            name = data.str("name").ifBlank { trimmed },
        )
    }

    /**
     * 重命名分组：网页端 `ajax/profile/updateGroup`。
     *
     * 官方前端还会带 `isOpen`，但那是「公开分组」开关，带上等于把私有组改成公开，
     * 不带也能改名且服务端保持原样，所以这里只发名字。
     */
    suspend fun renameProfileGroup(gid: String, name: String): ProfileGroup {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) throw ApiException("分组名称不能为空")
        if (isClientChannel()) {
            val root = containerPost("groups/update", form = mapOf("list_id" to gid, "name" to trimmed))
            cachedFollowGroupsAt = 0L
            return ProfileGroup(gid = gid, name = root.str("name").ifBlank { trimmed })
        }
        val json = JSONObject()
            .put("list_id", gid)
            .put("name", trimmed)
            .toString()
        val root = desktopWrite("重命名分组失败", "/ajax/profile/updateGroup", json)
        if (root.optInt("ok", 0) != 1) {
            throw ApiException(root.str("msg").ifBlank { root.str("message", "重命名分组失败") })
        }
        cachedFollowGroupsAt = 0L
        val saved = root.optJSONObject("data")?.str("name").orEmpty()
        return ProfileGroup(gid = gid, name = saved.ifBlank { trimmed })
    }

    /** 删除分组：网页端 `ajax/profile/destroyGroup`，组里的人会掉回「未分组」。 */
    suspend fun deleteProfileGroup(gid: String) {
        if (gid.isBlank()) throw ApiException("分组不存在")
        if (isClientChannel()) {
            containerPost("!/groups/destroy", form = mapOf("list_id" to gid))
            cachedFollowGroupsAt = 0L
            return
        }
        val json = JSONObject().put("list_id", gid).toString()
        val root = desktopWrite("删除分组失败", "/ajax/profile/destroyGroup", json)
        if (root.optInt("ok", 0) != 1) {
            throw ApiException(root.str("msg").ifBlank { root.str("message", "删除分组失败") })
        }
        cachedFollowGroupsAt = 0L
    }

    /** 调整分组顺序：网页端 `ajax/profile/updateGroupOrder`，`list_ids` 按新顺序逗号拼接。 */
    suspend fun reorderProfileGroups(gids: List<String>) {
        val ids = gids.filter { it.isNotBlank() }
        if (ids.size < 2) return
        val json = JSONObject().put("list_ids", ids.joinToString(",")).toString()
        val root = desktopWrite("调整分组顺序失败", "/ajax/profile/updateGroupOrder", json)
        val applied = root.optJSONObject("data")?.optBoolean("result") ?: (root.optInt("ok", 0) == 1)
        if (!applied) throw ApiException(root.str("msg").ifBlank { "调整分组顺序失败" })
        cachedFollowGroupsAt = 0L
    }

    /**
     * 写操作的统一入口。
     *
     * 网页端被频率限制或参数不合法时只回一段 HTML 的 400，[ApiHttpException] 的 "HTTP 400"
     * 没法直接给用户看，这里换成一句能看懂的提示；其他错误原样往上抛。
     */
    private suspend fun desktopWrite(fallback: String, path: String, json: String): JSONObject =
        try {
            desktopPost(path, json = json)
        } catch (e: ApiHttpException) {
            if (e.code == 400) throw ApiException("$fallback，可能已达上限或操作太频繁，稍后再试") else throw e
        }

    /**
     * 把这个人整体换到 [selected] 这几个分组；[origin] 是打开菜单时读到的原分组。
     *
     * 网页端是「整组替换」：`list_ids` 给最终结果，`origin_list_ids` 告诉服务端要摘掉哪些，
     * 两个都缺一不可（只给 `list_ids` 时旧分组不会被移除）。空选择用 `0` 表示「未分组」。
     * 官方前端还会带一个 `list_name`，但中文名进 JSON 会被网关直接 400，服务端并不依赖它。
     */
    suspend fun setProfileGroups(
        uid: String,
        selected: List<String>,
        origin: List<String>,
        deleted: Set<String> = emptySet(),
    ): Boolean {
        if (isClientChannel()) {
            val (toAdd, toRemove) = diffProfileGroupIds(selected, origin, deleted)
            for (gid in toAdd) {
                val root = containerPost("groups/members_add", form = clientGroupMemberForm(gid, uid))
                if (root.has("result") && !root.optBoolean("result", true)) {
                    throw ApiException(root.str("errmsg").ifBlank { root.str("msg", "加入关注分组失败") })
                }
            }
            for (gid in toRemove) {
                val root = containerPost("groups/members_destroy", form = clientGroupMemberForm(gid, uid))
                if (root.has("result") && !root.optBoolean("result", true)) {
                    throw ApiException(root.str("errmsg").ifBlank { root.str("msg", "移出关注分组失败") })
                }
            }
            return true
        }
        val cleanSelected = selected.filter { it.isNotBlank() && it !in deleted }
        val cleanOrigin = origin.filter { it.isNotBlank() && it !in deleted }
        val json = JSONObject()
            .put("uids", uid)
            .put("list_ids", groupIdsParam(cleanSelected))
            .put("origin_list_ids", groupIdsParam(cleanOrigin))
            .toString()
        val root = desktopWrite("设置分组失败", "/ajax/profile/setGroup", json)
        val applied = root.optJSONObject("data")?.optBoolean("result") ?: false
        if (root.optInt("ok", 0) != 1 || !applied) {
            throw ApiException(root.str("msg").ifBlank { root.str("message", "设置分组失败") })
        }
        return true
    }

    /** 网页版「基本资料」：性别、生日、所在地、注册时间这些 m.weibo.cn 的 userInfo 里没有的字段。 */
    suspend fun profileDetail(uid: String): ProfileDetail {
        if (isClientChannel()) {
            val desktop = desktopCookieOrNull()?.let { desk ->
                runCatching {
                    val root = Api.getDesktop(
                        Api.url("https://weibo.com/ajax/profile/detail", mapOf("uid" to uid)),
                        desk,
                    )
                    if (root.optInt("ok", 0) == 1) root.optJSONObject("data") else null
                }.getOrNull()
            }
            if (desktop != null) return parseProfileDetail(desktop)
            val userInfo = containerGet("profile", mapOf("uid" to uid)).optJSONObject("userInfo")
            return parseProfileDetail(userInfo)
        }
        return parseProfileDetail(
            Api.getDesktop(
                Api.url("https://weibo.com/ajax/profile/detail", mapOf("uid" to uid)),
                desktopCookie(),
            ).optJSONObject("data"),
        )
    }

    /**
     * 加入黑名单：网页端 `ajax/statuses/filterUser`。
     * `status/interact/follow` 全填 1，分别对应「不让他看我的微博 / 不让他与我互动 / 不让他关注我」。
     */
    suspend fun blockUser(uid: String): Boolean {
        val numeric = uid.toLongOrNull() ?: throw ApiException("用户不存在")
        if (isClientChannel()) {
            containerPost("blocks/create", form = mapOf("uid" to numeric.toString()))
            return true
        }
        val json = JSONObject()
            .put("uid", numeric)
            .put("status", 1)
            .put("interact", 1)
            .put("follow", 1)
            .toString()
        val root = desktopPost("/ajax/statuses/filterUser", json = json)
        if (root.optInt("ok", 0) != 1) {
            throw ApiException(root.str("msg").ifBlank { root.str("message", "拉黑失败") })
        }
        return true
    }

    suspend fun ownUid(): String =
        session?.uid?.takeIf { it.isNotBlank() } ?: config().uid

    /**
     * 尝试从网页端资料设置接口读取服务端返回的上次改名时间 / 剩余改名次数等提示字段；
     * 若接口未公开该字段或请求失败则返回 null，由本机记录兜底。
     */
    suspend fun syncServerRenameHint(): Boolean {
        if (guest) return false
        val uid = runCatching { ownUid() }.getOrNull().orEmpty()
        if (uid.isBlank()) return false
        val deskCookie = desktopCookieOrNull() ?: return false
        val data = runCatching {
            val root = Api.getDesktop("https://weibo.com/ajax/setting/getBasicInfo", deskCookie)
            if (root.optInt("ok", 0) == 1) root.optJSONObject("data") else null
        }.getOrNull() ?: return false

        val timeKeys = listOf(
            "screen_name_modify_time",
            "modify_name_time",
            "last_modify_name_time",
            "last_rename_time",
            "nickname_modify_time",
            "name_modify_time",
        )
        for (key in timeKeys) {
            val rawVal = data.opt(key)?.takeIf { it != JSONObject.NULL } ?: continue
            val tsMs = when (rawVal) {
                is Number -> rawVal.toLong().let { if (it in 1L..9_999_999_999L) it * 1000L else it }
                is String -> rawVal.trim().toLongOrNull()?.let { if (it in 1L..9_999_999_999L) it * 1000L else it }
                    ?: runCatching {
                        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).parse(rawVal.trim())?.time
                    }.getOrNull()
                    ?: runCatching {
                        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(rawVal.trim())?.time
                    }.getOrNull()
                else -> null
            }
            if (tsMs != null && tsMs > 0L) {
                val current = store.profileRenameRecord(uid)
                if (tsMs > current.lastRenamedAtMs) {
                    store.recordProfileRenamed(uid, tsMs)
                    App.notifyProfileRenameUpdated()
                    return true
                }
            }
        }
        return false
    }

    /**
     * 修改当前账号基础资料（昵称 / 个人简介）。
     * 客户端登录优先走 `users/update`（仅通道/认证类失败且有桌面 Cookie 时回退网页端 `updateProfileBasic`）；
     * 网页 Cookie 登录直接走 `weibo.com/ajax/setting/updateProfileBasic`。
     */
    suspend fun updateProfileBasic(
        screenName: String? = null,
        description: String? = null,
        membership: Membership = Membership.None,
    ): User {
        PeacePolicy.requireWritable("修改个人资料")
        if (guest) throw ApiException(LOGIN_REQUIRED)
        val trimmedName = screenName?.trim()
        if (screenName != null && trimmedName.isNullOrEmpty()) {
            throw ApiException("昵称不能为空")
        }
        val uid = ownUid()
        val renaming = trimmedName != null
        val form = LinkedHashMap<String, String>()
        if (trimmedName != null) form["screen_name"] = trimmedName
        if (description != null) form["description"] = description.trim()
        if (form.isEmpty()) throw ApiException("没有需要修改的资料")

        suspend fun submitDesktop(previousErr: Throwable? = null): User? {
            val root = try {
                desktopPost("/ajax/setting/updateProfileBasic", form = form)
            } catch (e: ApiHttpException) {
                val msg = resolveProfileUpdateErrorMessage(
                    err = e,
                    renaming = renaming,
                    membership = membership,
                    previousErr = previousErr,
                )
                if (renaming && isProfileRenameLimitFailure(e.code, msg)) {
                    store.recordProfileRenameBlocked(uid, msg)
                    App.notifyProfileRenameUpdated()
                }
                throw ApiException(msg)
            }
            if (root.optInt("ok", 0) != 1) {
                val rawMsg = root.str("msg").ifBlank { root.str("message", previousErr?.message ?: "修改资料失败") }
                if (renaming && isProfileRenameLimitFailure(null, rawMsg)) {
                    store.recordProfileRenameBlocked(uid, rawMsg)
                    App.notifyProfileRenameUpdated()
                }
                throw ApiException(rawMsg)
            }
            return User.from(root.optJSONObject("data")?.optJSONObject("user"))
        }

        var parsedUser: User? = null
        if (isClientChannel()) {
            val clientResp = runCatching {
                withContainerAuth { authUid, gsid, aid ->
                    ContainerApi.updateProfileBasic(
                        uid = authUid,
                        gsid = gsid,
                        aid = aid,
                        screenName = trimmedName,
                        description = description?.trim(),
                    )
                }
            }
            if (clientResp.isSuccess) {
                parsedUser = User.from(clientResp.getOrThrow())
            } else {
                val err = clientResp.exceptionOrNull()
                val isAuthOrChannelErr = err is ApiHttpException ||
                    (err as? ApiException)?.errno in ContainerApi.AUTH_ERRNOS ||
                    err?.message.isNullOrBlank() ||
                    err?.message == "请求失败"
                if (isAuthOrChannelErr && desktopCookieOrNull() != null) {
                    parsedUser = submitDesktop(previousErr = err)
                } else {
                    val msg = resolveProfileUpdateErrorMessage(
                        err = err ?: ApiException("修改资料失败"),
                        renaming = renaming,
                        membership = membership,
                    )
                    if (renaming && isProfileRenameLimitFailure((err as? ApiHttpException)?.code, msg)) {
                        store.recordProfileRenameBlocked(uid, msg)
                        App.notifyProfileRenameUpdated()
                    }
                    throw ApiException(msg, (err as? ApiException)?.errno)
                }
            }
        } else {
            parsedUser = submitDesktop()
        }

        if (renaming) {
            store.recordProfileRenamed(uid)
            App.notifyProfileRenameUpdated()
        }

        val fresh = runCatching { profile(uid, force = true) }.getOrNull()
        val base = fresh ?: parsedUser ?: User(id = uid, name = trimmedName.orEmpty(), avatar = "")
        val merged = base.copy(
            name = trimmedName ?: base.name,
            description = description?.trim() ?: base.description,
        )
        return syncUpdatedProfile(uid, merged)
    }

    /** 上传并更换当前账号头像；非客户端会话或接口受限时抛出异常，由页面提供网页版编辑入口。 */
    suspend fun updateAvatar(
        bytes: ByteArray,
        fileName: String = "avatar.jpg",
        mimeType: String = "image/jpeg",
        cropWidth: Int = 720,
    ): User {
        PeacePolicy.requireWritable("修改头像")
        if (guest) throw ApiException(LOGIN_REQUIRED)
        if (!isClientChannel()) {
            throw ProfileWebFallbackException("当前登录方式暂不支持直接上传头像，请前往微博网页版更换")
        }
        val uid = ownUid()
        val root = withContainerAuth { authUid, gsid, aid ->
            ContainerApi.uploadAvatar(
                uid = authUid,
                gsid = gsid,
                aid = aid,
                bytes = bytes,
                fileName = fileName,
                mimeType = mimeType,
                cropWidth = cropWidth,
            )
        }
        val fromResp = User.from(root.optJSONObject("user") ?: root)
        val avatarFromResp = fromResp?.avatar.orEmpty()
            .ifBlank { root.str("avatar_hd") }
            .ifBlank { root.str("avatar_large") }
            .ifBlank { root.str("profile_image_url") }
        val fresh = runCatching { profile(uid, force = true) }.getOrNull()
        val base = fresh ?: fromResp ?: User(id = uid, name = "", avatar = avatarFromResp)
        val merged = if (avatarFromResp.isNotBlank()) base.copy(avatar = avatarFromResp) else base
        return syncUpdatedProfile(uid, merged)
    }

    /** 更换当前账号主页背景图；非客户端会话时提示通过网页版修改。 */
    suspend fun updateCover(
        bytes: ByteArray,
        fileName: String = "cover.jpg",
    ): User {
        PeacePolicy.requireWritable("修改主页封面")
        if (guest) throw ApiException(LOGIN_REQUIRED)
        if (!isClientChannel()) {
            throw ProfileWebFallbackException("当前登录方式暂不支持直接更换背景图，请前往微博网页版修改")
        }
        val uid = ownUid()
        withContainerAuth { authUid, gsid, aid ->
            ContainerApi.updateCover(
                uid = authUid,
                gsid = gsid,
                aid = aid,
                bytes = bytes,
                fileName = fileName,
            )
        }
        val fresh = runCatching { profile(uid, force = true) }.getOrNull()
            ?: User(id = uid, name = "", avatar = "")
        return syncUpdatedProfile(uid, fresh)
    }

    private fun syncUpdatedProfile(uid: String, updated: User): User {
        val current = store.accounts().firstOrNull { it.uid == uid }
        if (current != null) {
            store.saveAccount(
                current.copy(
                    name = updated.name.ifBlank { current.name },
                    avatar = updated.avatar.ifBlank { current.avatar },
                ),
            )
        }
        App.notifyProfileUpdated(updated)
        return updated
    }

    suspend fun userStatuses(
        uid: String,
        sinceId: String? = null,
        force: Boolean = false,
        feature: Int? = null,
    ): FeedPage {
        suspend fun fetchClient(): FeedPage {
            val params = LinkedHashMap<String, String?>()
            params["containerid"] = "107603$uid"
            params["count"] = "20"
            params["isGetLongText"] = "1"
            if (feature != null) params["feature"] = feature.toString()
            if (!sinceId.isNullOrBlank()) params["since_id"] = sinceId
            val root = containerGet("profile/statuses", params)
            applyCachedLongTextCardsRoot(root)
            return parseContainerCards(root)
        }
        suspend fun fetchMobile(): FeedPage =
            container(
                "107603$uid",
                sinceId,
                extra = if (feature != null) mapOf("feature" to feature.toString()) else emptyMap(),
                force = force,
                allowClientChannel = false,
            )
        suspend fun fetchDesktop(): FeedPage? =
            desktopUserStatusesWithVisitorFallback(uid, sinceId, feature)

        // 桌面通道的游标只认桌面自己发的 `wb:` 形式，落到别处只会白跑，直接走桌面兜底链。
        if (sinceId?.startsWith("wb:") == true) {
            return fetchDesktop() ?: throw ApiException("加载失败")
        }
        if (isClientChannel()) {
            val primaryError = try {
                return fetchClient()
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                e
            }
            val mobileFallback = runCatching { fetchMobile() }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
            if (mobileFallback != null && mobileFallback.items.isNotEmpty()) {
                return mobileFallback
            }
            if (sinceId == null) {
                val desktopFallback = runCatching { fetchDesktop() }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
                if (desktopFallback != null && desktopFallback.items.isNotEmpty()) {
                    return desktopFallback
                }
            }
            if (mobileFallback != null) return mobileFallback
            throw primaryError
        }
        if (session?.loginType == LOGIN_TYPE_CLIENT && sinceId == null) {
            val desktop = runCatching { fetchDesktop() }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
            if (desktop != null) return desktop
        }
        return try {
            val mobilePage = fetchMobile()
            if (sinceId == null && mobilePage.items.isEmpty()) {
                val desktop = runCatching { fetchDesktop() }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
                if (desktop != null && desktop.items.isNotEmpty()) return desktop
            }
            mobilePage
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            if (sinceId == null) {
                val desktop = runCatching { fetchDesktop() }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
                if (desktop != null) return desktop
            }
            throw e
        }
    }

    private suspend fun desktopUserStatusesWithVisitorFallback(
        uid: String,
        cursor: String?,
        feature: Int? = null,
    ): FeedPage? {
        val primary = desktopCookieOrNull()
        if (!primary.isNullOrBlank()) {
            val authed = runCatching { desktopUserStatuses(uid, cursor, primary, feature) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
            if (authed != null) return authed
        }
        val visitor = runCatching { visitorFor(stale = null) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
        if (!visitor.isNullOrBlank() && visitor != primary) {
            val guestPage = runCatching { desktopUserStatuses(uid, cursor, visitor, feature) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
            if (guestPage != null && guestPage.items.isNotEmpty()) return guestPage
        }
        return null
    }

    private suspend fun desktopUserStatuses(
        uid: String,
        cursor: String?,
        desk: String? = desktopCookieOrNull(),
        feature: Int? = null,
    ): FeedPage? {
        if (desk.isNullOrBlank()) return null
        var page = 1
        var since = ""
        if (!cursor.isNullOrBlank()) {
            if (!cursor.startsWith("wb:")) return null
            val rest = cursor.removePrefix("wb:")
            page = rest.substringBefore(':').toIntOrNull()?.coerceAtLeast(1) ?: return null
            since = rest.substringAfter(':', "")
        }
        val params = LinkedHashMap<String, String?>()
        params["uid"] = uid
        params["page"] = page.toString()
        params["feature"] = (feature ?: 0).toString()
        if (since.isNotBlank()) params["since_id"] = since
        val root = Api.getDesktop(
            Api.url("https://weibo.com/ajax/statuses/mymblog", params),
            desk,
        )
        if (root.optInt("ok", 0) != 1) return null
        val data = root.optJSONObject("data") ?: return null
        val list = data.optJSONArray("list") ?: JSONArray()
        val items = statusesOf(list)
        val nextSince = data.str("since_id")
        val nextCursor = if (items.isNotEmpty() && nextSince.isNotBlank() && nextSince != "0") {
            "wb:${page + 1}:$nextSince"
        } else {
            null
        }
        return FeedPage(items, nextCursor)
    }

    /**
     * 主页内搜索：网页端 `ajax/statuses/searchProfile` 按关键词搜某个人的微博，按页码翻页。
     *
     * 这个接口只认网页登录 cookie（要有 `SUB`）加 `X-XSRF-TOKEN`：客户端登录先试着用 gsid
     * 换一份网页会话（[ensureClientSession]），访客 / 换不到时退到能拿到的最佳 cookie 硬发，
     * 结果里带 [ProfileSearchResult.cookieLimited] 让页面提示可能不完整。
     * 响应结构（`data.total` + `data.list`，ajax 格式）未经真机验证，每次请求都记一条
     * `profile_search` 探针，出问题先看日志里的首条 key 集合再改解析。
     */
    suspend fun searchProfileStatuses(uid: String, query: String, page: Int): ProfileSearchResult {
        val current = page.coerceAtLeast(1)
        if (session?.let { !it.loggedIn && it.loginType == LOGIN_TYPE_CLIENT && it.gsid.isNotBlank() } == true) {
            ensureClientSession()
        }
        val cookie = runCatching { desktopCookie() }.getOrNull()
            ?: desktopCookieOrNull().orEmpty()
        val limited = !cookie.contains("SUB=")
        val url = Api.url(
            "https://weibo.com/ajax/statuses/searchProfile",
            linkedMapOf(
                "uid" to uid,
                "q" to query,
                "page" to current.toString(),
                "count" to "20",
            ),
        )
        fun log(extra: String) {
            ProbeLog.appendText(
                "profile_search",
                "uid=$uid q=${query.take(20)} page=$current limited=$limited $extra",
            )
        }
        val root = try {
            val json = Api.getDesktopSt(url, cookie, desktopXsrf(), referer = "https://weibo.com/u/$uid")
            log("http=200")
            json
        } catch (e: ApiHttpException) {
            log("http=${e.code}")
            throw e
        }
        val data = root.optJSONObject("data")
        if (data == null) {
            val msg = root.str("msg").ifBlank { root.str("error") }
            log("no_data msg=${msg.take(80)}")
            if (msg.isNotBlank()) throw ApiException(msg)
            return ProfileSearchResult(emptyList(), 0, limited)
        }
        val list = data.optJSONArray("list")
        val firstKeys = list?.optJSONObject(0)?.let { first ->
            val keys = ArrayList<String>()
            val iter = first.keys()
            while (iter.hasNext()) keys.add(iter.next())
            keys.joinToString(",")
        }.orEmpty()
        log("total=${data.optInt("total")} list=${list?.length() ?: 0} firstKeys=$firstKeys")
        val items = try {
            if (list == null) emptyList() else statusesOf(list)
        } catch (t: Throwable) {
            ProbeLog.appendText("profile_search", "parse_error=${t.message}")
            throw ApiException("搜索结果解析失败")
        }
        return ProfileSearchResult(items, data.optInt("total"), limited)
    }

    /**
     * 关注 / 粉丝列表。自己的列表走 `selffollowed` / `selffans`（别人那套容器对自己的
     * 账号不完整），别人的走 `231051`；关注按页码翻，粉丝按已拉取的条数偏移翻。
     */
    suspend fun relations(
        uid: String,
        kind: RelationKind,
        page: Int,
        force: Boolean = false,
    ): List<User> {
        val current = page.coerceAtLeast(1)
        if (isClientChannel()) {
            val cacheKey = "$uid:${kind.name}"
            val cursor = if (current == 1) "0" else relationCursors["$cacheKey:$current"] ?: return emptyList()
            if (current > 1 && cursor == "0") return emptyList()
            val path = if (kind == RelationKind.Following) "friendships/friends" else "friendships/followers"
            val root = containerGet(
                path,
                mapOf("uid" to uid, "count" to RELATION_PAGE_SIZE.toString(), "cursor" to cursor),
            )
            val nextCursor = root.str("next_cursor").ifBlank { "0" }
            relationCursors["$cacheKey:${current + 1}"] = nextCursor
            val arr = root.optJSONArray("users") ?: return emptyList()
            return buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    User.from(arr.optJSONObject(i))?.let(::add)
                }
            }
        }
        val own = uid.isNotBlank() && uid == ownUid()
        val cid = when (kind) {
            RelationKind.Following ->
                if (own) "231093_-_selffollowed" else "231051_-_followers_-_$uid"
            RelationKind.Followers ->
                if (own) "231016_-_selffans" else "231051_-_fans_-_$uid"
        }
        val params = LinkedHashMap<String, String?>()
        params["containerid"] = cid
        when (kind) {
            RelationKind.Following -> params["page"] = current.toString()
            RelationKind.Followers -> params["since_id"] = ((current - 1) * RELATION_PAGE_SIZE).toString()
        }
        val root = get(Api.url("https://m.weibo.cn/api/container/getIndex", params), cookie(), force)
        return parseRelationUsers(root)
    }

    private var followedUidCache: Set<String>? = null
    private var followedUidCacheAt = 0L

    /** 已缓存的关注名单（可能过期，也可能还没拉到过）：给快照恢复这种不能等网络的路径用。 */
    fun followedUidsCached(): Set<String>? = followedUidCache

    /**
     * 服务端关注名单（uid 集合）：推荐流拿它滤掉已关注博主。整表翻页拉全并缓存
     * [FOLLOWED_UIDS_TTL_MS]；拉取失败返回 null，调用方据此降级为不按名单过滤，绝不误杀。
     * 访客没有关注名单，返回空集。
     */
    suspend fun followedUids(): Set<String>? {
        if (guest) return emptySet()
        val cached = followedUidCache
        if (cached != null && System.currentTimeMillis() - followedUidCacheAt < FOLLOWED_UIDS_TTL_MS) {
            return cached
        }
        val myUid = session?.uid?.takeIf { it.isNotBlank() } ?: return null
        return try {
            val all = HashSet<String>()
            var page = 1
            while (page <= FOLLOWED_UIDS_MAX_PAGES) {
                val users = relations(myUid, RelationKind.Following, page)
                if (users.isEmpty()) break
                users.forEach { if (it.id.isNotBlank()) all.add(it.id) }
                page++
            }
            followedUidCache = all
            followedUidCacheAt = System.currentTimeMillis()
            all
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            null
        }
    }

    suspend fun favorites(cursor: String? = null, force: Boolean = false): FeedPage =
        FeedPage(store.favorites(), null)

    /** 账号云端收藏：客户端通道走 `2/favorites`，桌面端走 `ajax/favorites/all_fav`，网页端走 `230267`。 */
    suspend fun cloudFavorites(cursor: String? = null, force: Boolean = false): FeedPage {
        if (!hasSession()) throw ApiException(LOGIN_REQUIRED, errno = "-100")
        val page = cursor?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        if (isClientChannel()) {
            val root = containerGet("favorites", mapOf("page" to page.toString(), "count" to "20"))
            val payload = root.optJSONObject("data") ?: root
            val favs = payload.optJSONArray("favorites")
            if (favs != null) {
                val list = ArrayList<JSONObject>(favs.length())
                for (i in 0 until favs.length()) {
                    val entry = favs.optJSONObject(i) ?: continue
                    (entry.optJSONObject("status") ?: entry).let(list::add)
                }
                collectMissingLongTextCandidates(list)
            } else {
                applyCachedLongTextArray(payload.optJSONArray("statuses") ?: payload.optJSONArray("list"))
            }
            return parseCloudFavoritesPayload(root, page)
        }
        val uid = ownUid()
        if (session?.loginType == LOGIN_TYPE_CLIENT) {
            val desk = desktopCookieOrNull()
            if (desk != null) {
                val root = Api.getDesktop(
                    Api.url(
                        "https://weibo.com/ajax/favorites/all_fav",
                        mapOf("uid" to uid, "page" to page.toString(), "count" to "20"),
                    ),
                    desk,
                )
                return parseCloudFavoritesPayload(root, page)
            }
        }
        return container("230267", cursor, force = force)
    }

    /**
     * 我赞过的微博：从个人主页 `tabsInfo` 解析赞容器，或走桌面端 `ajax/statuses/mylike`。
     *
     * 赞容器（`230869<uid>_-_mix`）是按 page 翻页的卡片容器（INF 同款实现即
     * `getIndex` 带 page、cardlistInfo 回 page），不是主页微博流那种 since_id
     * 游标流：只传 since_id 时服务端要么不回游标、要么忽略参数重发第一页，
     * 列表就停在最近一页、以前的赞永远翻不到。游标因此同时携带页码与
     * since_id（见 [parseLikedCursor]），请求两个参数都带，服务端认哪个都
     * 能推进；下一页游标只看本页有没有内容，空页才算到底（与收藏的
     * page 翻页同一口径），不再依赖 cardlistInfo.since_id 是否下发。
     */
    suspend fun likedStatuses(uid: String, cursor: String? = null, force: Boolean = false): FeedPage {
        if (!hasSession()) throw ApiException(LOGIN_REQUIRED, errno = "-100")
        val (page, sinceId) = parseLikedCursor(cursor)
        if (isClientChannel()) {
            val cid = runCatching {
                extractLikeTabContainerId(containerGet("profile", mapOf("uid" to uid)))
            }.getOrNull() ?: "230869${uid}_-_mix"
            val params = LinkedHashMap<String, String?>()
            params["containerid"] = cid
            params["count"] = "20"
            params["isGetLongText"] = "1"
            if (page > 1) params["page"] = page.toString()
            if (!sinceId.isNullOrBlank()) params["since_id"] = sinceId
            val root = containerGet("profile/statuses", params)
            applyCachedLongTextCardsRoot(root)
            val parsed = parseContainerCards(root)
            if (parsed.items.isNotEmpty() || root.optJSONArray("cards") != null) {
                return parsed.copy(
                    sinceId = nextLikedCursor(page, parsed.sinceId, parsed.items.size),
                )
            }
            val arr = root.optJSONArray("statuses")
            applyCachedLongTextArray(arr)
            return if (arr != null) {
                val items = statusesOf(arr)
                FeedPage(items, nextLikedCursor(page, null, items.size))
            } else {
                parsed.copy(sinceId = nextLikedCursor(page, parsed.sinceId, parsed.items.size))
            }
        }
        if (session?.loginType == LOGIN_TYPE_CLIENT) {
            val desktop = runCatching { desktopLikedStatuses(uid, cursor) }.getOrNull()
            if (desktop != null) return desktop
        }
        val profileRoot = runCatching {
            get(
                Api.url("https://m.weibo.cn/api/container/getIndex", mapOf("type" to "uid", "value" to uid)),
                cookie(),
                force,
            )
        }.getOrNull()
        val cid = extractLikeTabContainerId(profileRoot) ?: "230869${uid}_-_mix"
        val res = container(
            cid,
            sinceId,
            extra = if (page > 1) mapOf("page" to page.toString()) else emptyMap(),
            force = force,
            allowClientChannel = false,
        )
        return res.copy(sinceId = nextLikedCursor(page, res.sinceId, res.items.size))
    }

    private suspend fun desktopLikedStatuses(uid: String, cursor: String?): FeedPage? {
        val desk = desktopCookieOrNull() ?: return null
        val (page, _) = parseLikedCursor(cursor)
        val root = Api.getDesktop(
            Api.url(
                "https://weibo.com/ajax/statuses/mylike",
                mapOf("uid" to uid, "page" to page.toString(), "feature" to "0"),
            ),
            desk,
        )
        if (root.optInt("ok", 0) != 1) return null
        val list = root.optJSONObject("data")?.optJSONArray("list") ?: JSONArray()
        val items = statusesOf(list)
        // 旧口径「满 15 条才给下一页」会在一页里混有已删/不可见微博被解析
        // 滤掉时提前断页；改成有内容就续翻、空页终止，与收藏同一口径。
        return FeedPage(items, nextLikedCursor(page, null, items.size))
    }

    /**
     * 附近 / 同城流。
     */
    suspend fun nearby(
        lat: String,
        lon: String,
        maxId: String? = null,
        force: Boolean = false,
    ): FeedPage {
        if (isClientChannel() && maxId?.contains("_-_") != true) {
            val params = LinkedHashMap<String, String?>()
            params["group_id"] = "102803_2222"
            params["refresh_type"] = if (maxId.isNullOrBlank()) "0" else "1"
            params["count"] = "15"
            params["isGetLongText"] = "1"
            params["lat"] = lat
            params["lon"] = lon
            if (!maxId.isNullOrBlank()) params["max_id"] = maxId
            val root = containerGet("statuses/unread_hot_timeline", params)
            val arr = root.optJSONArray("statuses") ?: JSONArray()
            applyCachedLongTextArray(arr)
            val items = statusesOf(arr)
            val next = root.str("max_id").takeIf { it.isNotBlank() && it != "0" && it != maxId }
            return FeedPage(items, next)
        }
        val useDesktop = isClientLogin() || maxId?.contains("_-_") == true
        if (useDesktop) {
            return desktopNearby(lat, lon, maxId)
        }
        val mobile = runCatching {
            statusFeed(
                "https://m.weibo.cn/api/feed/trendtop?containerid=102803_2222",
                maxId,
                force,
                extra = mapOf("lat" to lat, "lon" to lon),
            )
        }.getOrNull()
        if (mobile != null && (mobile.items.isNotEmpty() || !maxId.isNullOrBlank())) {
            return mobile
        }
        return desktopNearby(lat, lon, maxId)
    }

    private suspend fun desktopNearby(
        lat: String,
        lon: String,
        maxId: String?,
    ): FeedPage {
        if (isClientLogin()) ensureClientSession()
        val params = LinkedHashMap<String, String?>()
        params["group_id"] = "1028032222"
        params["containerid"] = "102803_2222"
        params["extparam"] = "discover|new_feed"
        params["refresh"] = if (maxId.isNullOrBlank()) "0" else "2"
        params["count"] = "15"
        params["lat"] = lat
        params["lon"] = lon
        if (!maxId.isNullOrBlank()) params["max_id"] = maxId
        val url = Api.url("https://weibo.com/ajax/feed/hottimeline", params)
        val initialCookie = desktopCookieOrNull() ?: visitorFor(null)
        val root = try {
            Api.getDesktop(url, initialCookie)
        } catch (e: ApiHttpException) {
            if (isClientLogin() && (e.code == 403 || e.code == 418 || e.code == 432) && refreshClientSession(force = true)) {
                Api.getDesktop(url, desktopCookieOrNull() ?: visitorFor(null))
            } else {
                Api.getDesktop(url, visitorFor(null))
            }
        }
        val page = runCatching { parseDesktopTimeline(root) }.getOrNull()
        if (page != null && page.items.isNotEmpty()) return page
        if (root.optInt("ok", 1) != 1 || page == null) {
            if (isClientLogin() && refreshClientSession(force = true)) {
                val retried = runCatching {
                    parseDesktopTimeline(Api.getDesktop(url, desktopCookieOrNull() ?: visitorFor(null)))
                }.getOrNull()
                if (retried != null && retried.items.isNotEmpty()) return retried
            }
            val visitorRoot = Api.getDesktop(url, visitorFor(null))
            return parseDesktopTimeline(visitorRoot)
        }
        return page
    }

    /**
     * 「附近」能选的城市。
     *
     * 微博网页版切城市用的就是 `2306860024` 这个容器，`needlocation=1` 时每条城市链接里的
     * `push_mid=qiehuan_<cityId>_<lon>_<lat>` 直接带着坐标，取出来喂给同城流就能换一座城。
     * 接口抽风或返回空时兜底常见城市列表，保证切换城市弹窗可用。
     */
    suspend fun nearbyCities(force: Boolean = false): List<NearbyPlace> {
        if (isClientChannel()) {
            val places = runCatching {
                val root = containerGet(
                    "cardlist",
                    linkedMapOf(
                        "containerid" to "2306860024_____8008631000000000000",
                        "needlocation" to "1",
                        "extparam" to "city",
                    ),
                )
                parseNearbyPlaces(JSONObject().put("data", root))
            }.getOrDefault(emptyList())
            if (places.isNotEmpty()) return places
            return DEFAULT_NEARBY_PLACES
        }
        val url = Api.url(
            "https://m.weibo.cn/api/container/getIndex",
            linkedMapOf(
                "containerid" to "2306860024_____8008631000000000000",
                "needlocation" to "1",
                "extparam" to "city",
            ),
        )
        val places = runCatching { parseNearbyPlaces(get(url, cookie(), force)) }.getOrDefault(emptyList())
        if (places.isNotEmpty()) return places
        val visitorPlaces = runCatching {
            parseNearbyPlaces(Api.get(url, visitorFor(null), force = true))
        }.getOrDefault(emptyList())
        return visitorPlaces.ifEmpty { DEFAULT_NEARBY_PLACES }
    }

}

internal fun extractLikeTabContainerId(root: JSONObject?): String? {
    val tabs = root?.optJSONObject("data")?.optJSONObject("tabsInfo")?.optJSONArray("tabs")
        ?: root?.optJSONObject("tabsInfo")?.optJSONArray("tabs")
        ?: return null
    for (i in 0 until tabs.length()) {
        val tab = tabs.optJSONObject(i) ?: continue
        val cid = tab.str("containerid").ifBlank { tab.str("container_id") }
        if (cid.isBlank()) continue
        val tabKey = tab.str("tabKey")
        val tabType = tab.str("tab_type")
        val title = tab.str("title")
        if (tabKey == "like" || tabType == "like" || title == "赞" || cid.startsWith("230869")) {
            return cid
        }
    }
    return null
}

/**
 * 「我赞过的」游标编解码：`页码|since_id`。赞容器按 page 翻页，但客户端
 * 通道也可能回 since_id，两个都带上、请求时两个都传，服务端认哪个都能
 * 推进。兼容旧游标：纯小整数是旧桌面端页码，纯长数字是旧 since_id。
 */
internal fun parseLikedCursor(cursor: String?): Pair<Int, String?> {
    val raw = cursor?.trim().orEmpty()
    if (raw.isEmpty()) return 1 to null
    if ('|' in raw) {
        val page = raw.substringBefore('|').toIntOrNull()?.coerceAtLeast(1) ?: 1
        val since = raw.substringAfter('|').takeIf { it.isNotBlank() && it != "0" }
        return page to since
    }
    val asPage = raw.toIntOrNull()
    return if (asPage != null && asPage in 1..100_000) {
        asPage to null
    } else {
        1 to raw.takeIf { it != "0" }
    }
}

/** 下一页游标：本页有内容就续翻（页码加一），空页返回 null 算到底。 */
internal fun nextLikedCursor(page: Int, sinceId: String?, itemCount: Int): String? =
    if (itemCount <= 0) {
        null
    } else {
        "${page.coerceAtLeast(1) + 1}|${sinceId?.takeIf { it.isNotBlank() && it != "0" }.orEmpty()}"
    }

internal fun parseCloudFavoritesPayload(root: JSONObject, page: Int, pageSize: Int = 20): FeedPage {
    val payload = root.optJSONObject("data") ?: root
    val items = ArrayList<Status>()
    val favs = payload.optJSONArray("favorites")
    if (favs != null) {
        for (i in 0 until favs.length()) {
            val entry = favs.optJSONObject(i) ?: continue
            val statusObj = entry.optJSONObject("status") ?: entry
            Status.from(statusObj)?.let(items::add)
        }
    } else {
        val list = payload.optJSONArray("statuses") ?: payload.optJSONArray("list")
        if (list != null) {
            items.addAll(statusesOf(list))
        }
    }
    val total = payload.int("total_number")
    val hasMore = items.isNotEmpty() && (
        items.size >= pageSize ||
            (total > 0 && page * pageSize < total)
        )
    return FeedPage(items, if (hasMore) (page + 1).toString() else null)
}

/** 城市链接里的坐标：`qiehuan_8008631000000000000_121.47_31.23` 是 经度_纬度。 */
private val NearbyPlaceScheme = Regex("qiehuan_\\d+_([\\d.]+)_([\\d.]+)")

private fun parseNearbyPlaces(root: JSONObject): List<NearbyPlace> {
    val cards = root.optJSONObject("data")?.optJSONArray("cards") ?: return emptyList()
    val places = LinkedHashMap<String, NearbyPlace>()

    fun add(name: String?, scheme: String?) {
        if (name.isNullOrBlank() || scheme.isNullOrBlank()) return
        val decoded = runCatching { URLDecoder.decode(scheme, "UTF-8") }.getOrDefault(scheme)
        val match = NearbyPlaceScheme.find(decoded) ?: return
        val lon = match.groupValues[1].toDoubleOrNull() ?: return
        val lat = match.groupValues[2].toDoubleOrNull() ?: return
        if (lon == 0.0 && lat == 0.0) return
        val label = name.trim()
        places.putIfAbsent(label, NearbyPlace(label, lat, lon))
    }

    for (i in 0 until cards.length()) {
        val groups = cards.optJSONObject(i)?.optJSONArray("card_group") ?: continue
        for (j in 0 until groups.length()) {
            val group = groups.optJSONObject(j) ?: continue
            // 历史城市卡：名字在同项 tag 的 display_name 上，链接在 tag_scheme 上。
            val tags = group.optJSONObject("profile_tag")?.optJSONArray("tags")
            if (tags != null) {
                for (k in 0 until tags.length()) {
                    val tag = tags.optJSONObject(k) ?: continue
                    add(tag.str("display_name"), tag.str("tag_scheme"))
                }
            }
            // 省市卡：一格里三个城市，名字在 title_sub、链接在 scheme 上。
            val items = group.optJSONArray("group") ?: continue
            for (k in 0 until items.length()) {
                val item = items.optJSONObject(k) ?: continue
                add(item.str("title_sub"), item.str("scheme"))
            }
        }
    }
    return places.values.toList()
}

private val DEFAULT_NEARBY_PLACES = listOf(
    NearbyPlace("北京", 39.9042, 116.4074),
    NearbyPlace("上海", 31.2304, 121.4737),
    NearbyPlace("广州", 23.1291, 113.2644),
    NearbyPlace("深圳", 22.5431, 114.0579),
    NearbyPlace("成都", 30.5728, 104.0668),
    NearbyPlace("杭州", 30.2741, 120.1551),
    NearbyPlace("重庆", 29.5630, 106.5516),
    NearbyPlace("武汉", 30.5928, 114.3055),
    NearbyPlace("西安", 34.3416, 108.9398),
    NearbyPlace("南京", 32.0603, 118.7969),
    NearbyPlace("苏州", 31.2989, 120.5853),
    NearbyPlace("长沙", 28.2282, 112.9388),
    NearbyPlace("天津", 39.0842, 117.2009),
    NearbyPlace("郑州", 34.7466, 113.6254),
    NearbyPlace("青岛", 36.0671, 120.3826),
    NearbyPlace("厦门", 24.4798, 118.0894),
    NearbyPlace("沈阳", 41.8057, 123.4315),
    NearbyPlace("大连", 38.9140, 121.6147),
    NearbyPlace("昆明", 24.8801, 102.8329),
    NearbyPlace("合肥", 31.8206, 117.2272),
    NearbyPlace("哈尔滨", 45.8038, 126.5349),
    NearbyPlace("济南", 36.6512, 117.1201),
    NearbyPlace("福州", 26.0745, 119.2965),
    NearbyPlace("香港", 22.3193, 114.1694),
    NearbyPlace("台北", 25.0330, 121.5654),
    NearbyPlace("东京", 35.6762, 139.6503),
)

internal fun extractWeiboHttpErrorMessage(body: String): String {
    val trimmed = body.trim()
    if (trimmed.isEmpty()) return ""
    if (trimmed.startsWith("{")) {
        val json = runCatching { JSONObject(trimmed) }.getOrNull()
        if (json != null) {
            val dataObj = json.optJSONObject("data")
            val candidates = listOf(
                json.str("errmsg"),
                json.str("error"),
                json.str("msg"),
                json.str("message"),
                dataObj?.str("msg").orEmpty(),
                dataObj?.str("message").orEmpty(),
            )
            val hit = candidates.firstOrNull { it.isNotBlank() }
            if (!hit.isNullOrBlank()) return hit.trim()
        }
    }
    return ""
}

internal fun isProfileRenameLimitFailure(httpCode: Int?, message: String): Boolean {
    if (httpCode == 400) return true
    return message.contains("次数") ||
        message.contains("上限") ||
        message.contains("频繁") ||
        message.contains("间隔") ||
        message.contains("冷却") ||
        message.contains("改名") ||
        message.contains("修改") && (message.contains("限制") || message.contains("天") || message.contains("年"))
}

internal fun resolveProfileUpdateErrorMessage(
    err: Throwable,
    renaming: Boolean,
    membership: Membership,
    previousErr: Throwable? = null,
): String {
    if (err is ApiHttpException) {
        val parsed = extractWeiboHttpErrorMessage(err.body)
        if (parsed.isNotBlank()) return parsed
        val prevMsg = previousErr?.message.orEmpty().trim()
        if (prevMsg.isNotBlank() && !prevMsg.startsWith("HTTP ") && prevMsg != "请求失败") {
            return prevMsg
        }
        if (err.code == 400) {
            return if (renaming) {
                when (membership) {
                    Membership.None ->
                        "修改失败：非会员每年仅限改名 1 次，当前可能已达上限或处于冷却期（HTTP 400）"
                    Membership.Vip, Membership.Svip, Membership.Vvip ->
                        "修改失败：未达到微博两次改名的时间间隔或已达本年度改名次数上限（HTTP 400）"
                }
            } else {
                "保存失败：请检查填写内容是否合规或稍后再试（HTTP 400）"
            }
        }
        return "修改资料失败（HTTP ${err.code}）"
    }
    val raw = err.message.orEmpty().trim()
    return raw.ifBlank { "修改资料失败" }
}

internal fun shouldFallbackLikeToDesktop(err: Throwable): Boolean {
    if (err is ApiHttpException) {
        return err.code in setOf(400, 403, 412, 418, 429, 432)
    }
    if (err is ApiException) {
        val errno = err.errno.orEmpty()
        if (errno == "-100") return false
        val msg = err.message.orEmpty()
        if (msg == LOGIN_REQUIRED || msg.contains("未登录")) return false
        return errno in setOf("100005", "100006", "20016", "20031") ||
            msg.contains("频繁") ||
            msg.contains("too fast", ignoreCase = true) ||
            msg.contains("非法") ||
            msg.contains("验证") ||
            msg == "操作失败"
    }
    return false
}

internal fun formatLikeErrorMessage(err: Throwable): String {
    val errno = (err as? ApiException)?.errno.orEmpty()
    val raw = err.message.orEmpty().trim()
    if (errno == "20016" || raw.contains("too fast", ignoreCase = true) || raw.contains("out of limit", ignoreCase = true)) {
        return "点赞太频繁了，请稍后再试"
    }
    if (errno == "20019" || raw.contains("too greedy", ignoreCase = true)) {
        return "请勿重复操作"
    }
    if (err is ApiHttpException) {
        val parsed = extractWeiboHttpErrorMessage(err.body)
        if (parsed.isNotBlank()) return parsed
        return if (err.code == 429) "点赞太频繁了，请稍后再试" else "操作失败（HTTP ${err.code}）"
    }
    return raw.ifBlank { "操作失败" }
}

/** 群聊删除失败且服务端明说群不存在时，界面改为提供本地删除并隐藏会话。 */
internal fun shouldOfferLocalConversationDelete(error: Throwable, gid: String): Boolean {
    if (gid.trim().isBlank()) return false
    val message = error.message.orEmpty()
    return message.contains("群不存在") || message.contains("群聊不存在")
}
