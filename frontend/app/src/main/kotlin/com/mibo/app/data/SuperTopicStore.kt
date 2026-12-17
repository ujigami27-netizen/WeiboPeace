package com.mibo.app.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean

// 超话状态的统一 store（移植 INF super_topic_store.dart）：账号作用域，列表页与
// 详情页共享同一份签到 / 关注 / 本地置顶状态，不再各页自持一份靠各自请求对齐。
// 签到真相源是桌面 extend / checkin，m 容器已关注列表不带签到状态，未知行靠
// hydrateCheckInStates 后台轻量探活补齐。
//
// 置顶与常访是两回事（用户已定）：置顶是手动 pin、存在这里；常访是
// Settings.recentSuperTopics 的浏览记录，两边独立存储、互不读写，常访行保留。
//
// 切号 / 登出 / 新登录统一走 Repo.resetAccountCaches，那里调 reset() 清内存；
// 落盘数据按 uid 分键，切回来再按 uid 装载，不串号。uidProvider 只在每次
// 访问时现读，构造时不调用，App.init 里先建 store、后建 Repo 也不会踩空。

// 北京时间（UTC+8）日期键 yyyy-MM-dd：微博超话签到按北京时间零点重置。
internal fun beijingDateKey(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.of("Asia/Shanghai"))
        .toLocalDate()
        .toString()

// 今日已签集合的落盘键：带 uid 与北京时间日期，换号 / 跨天天然隔离。
internal fun superTopicCheckedPrefKey(uid: String, day: String): String =
    "super_topic_checked_v1:$uid:$day"

// 本地置顶列表的落盘键：只带 uid，置顶不随日期失效。
internal fun superTopicPinnedPrefKey(uid: String): String =
    "super_topic_pinned_v1:$uid"

internal fun encodePinnedSuperTopics(topics: List<TopicItem>): String {
    val arr = JSONArray()
    topics.forEach { topic ->
        val id = canonicalSuperTopicId(topic.containerId) ?: return@forEach
        arr.put(
            JSONObject().apply {
                put("id", id)
                put("title", topic.title)
                put("desc1", topic.desc1)
                put("desc2", topic.desc2)
                put("scheme", topic.scheme)
                put("pic", topic.pic)
            },
        )
    }
    return arr.toString()
}

internal fun decodePinnedSuperTopics(raw: String?): List<TopicItem> {
    if (raw.isNullOrBlank()) return emptyList()
    val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
    val seen = HashSet<String>()
    val out = ArrayList<TopicItem>()
    for (i in 0 until arr.length()) {
        val item = arr.optJSONObject(i) ?: continue
        val id = canonicalSuperTopicId(item.optString("id")) ?: continue
        val title = item.optString("title").trim()
        if (title.isBlank() || !seen.add(id)) continue
        out += TopicItem(
            title = title,
            desc1 = item.optString("desc1"),
            desc2 = item.optString("desc2"),
            scheme = item.optString("scheme"),
            containerId = id,
            pic = item.optString("pic"),
        )
    }
    return out
}

internal fun decodeCheckedSuperTopicIds(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
    val seen = LinkedHashSet<String>()
    for (i in 0 until arr.length()) {
        canonicalSuperTopicId(arr.optString(i))?.let { seen.add(it) }
    }
    return seen.toList()
}

// 置顶排序：置顶项按 pin 顺序（最近 pin 的在前）提到最前；服务端列表里也有
// 同一超话时，置顶位显示服务端那份较新的条目，下方不再重复出现。
internal fun applySuperTopicPins(
    pinned: List<TopicItem>,
    serverItems: List<TopicItem>,
): List<TopicItem> {
    if (pinned.isEmpty()) return serverItems
    val serverById = LinkedHashMap<String, TopicItem>()
    serverItems.forEach { item ->
        val id = canonicalSuperTopicId(item.containerId) ?: return@forEach
        serverById.putIfAbsent(id, item)
    }
    val pinnedIds = HashSet<String>()
    val result = ArrayList<TopicItem>(serverItems.size + pinned.size)
    pinned.forEach { item ->
        val id = canonicalSuperTopicId(item.containerId) ?: return@forEach
        if (!pinnedIds.add(id)) return@forEach
        result += serverById[id] ?: item
    }
    serverItems.forEach { item ->
        val id = canonicalSuperTopicId(item.containerId)
        if (id != null && id in pinnedIds) return@forEach
        result += item
    }
    return result
}

// store 的落盘通道：生产走 SharedPreferences，单元测试注入内存假实现。
internal interface SuperTopicKeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
}

private class SharedPreferencesSuperTopicStore(context: Context) : SuperTopicKeyValueStore {
    // 与 Settings 同一份 "app" 偏好文件，键名自带 super_topic 前缀不撞名。
    private val sp = context.applicationContext
        .getSharedPreferences("app", Context.MODE_PRIVATE)

    override fun getString(key: String): String? = sp.getString(key, null)

    override fun putString(key: String, value: String) {
        sp.edit().putString(key, value).apply()
    }
}

class SuperTopicStore internal constructor(
    private val kv: SuperTopicKeyValueStore,
    private val uidProvider: () -> String?,
    private val clock: () -> Long,
) {
    constructor(context: Context, uidProvider: () -> String?) : this(
        SharedPreferencesSuperTopicStore(context),
        uidProvider,
        System::currentTimeMillis,
    )

    private val lock = Any()
    private val checkedState = mutableStateMapOf<String, Boolean>()
    private val followedState = mutableStateMapOf<String, Boolean>()
    private val pinnedState = mutableStateListOf<TopicItem>()
    private val hydratingIds = mutableStateMapOf<String, Boolean>()

    // 任一状态变化就自增：列表页读它即可整表重组，不必逐行订阅每个 id。
    var version by mutableIntStateOf(0)
        private set

    private var boundUid: String? = null
    private var dayKey: String? = null
    private var loadedCheckedKey: String? = null
    private var loadedPinnedKey: String? = null
    private var generation = 0

    // 装载当前账号今日已签集合与置顶列表。所有公开读写都会先走这里，
    // 调用方不必记得手动装载；已装载过同一 uid + 日期时是空转。
    fun ensureLoaded() {
        synchronized(lock) { ensureLoadedLocked() }
    }

    private fun ensureLoadedLocked() {
        val uid = uidProvider()?.trim()?.takeIf { it.isNotEmpty() }
        if (uid != boundUid) {
            // 账号变了却没走 reset（防御）：旧账号内存状态整批作废，再绑新号。
            clearMemoryLocked()
            boundUid = uid
        }
        val today = beijingDateKey(clock())
        if (dayKey != today) {
            // 北京时间跨天：昨日签到状态整批失效，置顶与关注不受影响。
            dayKey = today
            loadedCheckedKey = null
            generation++
            hydratingIds.clear()
            if (checkedState.isNotEmpty()) {
                checkedState.clear()
                version++
            }
        }
        if (uid == null) return
        var changed = false
        val checkedKey = superTopicCheckedPrefKey(uid, today)
        if (loadedCheckedKey != checkedKey) {
            loadedCheckedKey = checkedKey
            decodeCheckedSuperTopicIds(kv.getString(checkedKey)).forEach { id ->
                if (checkedState[id] != true) {
                    checkedState[id] = true
                    changed = true
                }
            }
        }
        val pinnedKey = superTopicPinnedPrefKey(uid)
        if (loadedPinnedKey != pinnedKey) {
            loadedPinnedKey = pinnedKey
            val existingIds = pinnedState.mapNotNull { canonicalSuperTopicId(it.containerId) }
                .toMutableSet()
            decodePinnedSuperTopics(kv.getString(pinnedKey)).forEach { topic ->
                val id = canonicalSuperTopicId(topic.containerId) ?: return@forEach
                if (existingIds.add(id)) {
                    pinnedState += topic
                    changed = true
                }
            }
        }
        if (changed) version++
    }

    private fun clearMemoryLocked() {
        generation++
        loadedCheckedKey = null
        loadedPinnedKey = null
        hydratingIds.clear()
        if (checkedState.isNotEmpty() || followedState.isNotEmpty() || pinnedState.isNotEmpty()) {
            checkedState.clear()
            followedState.clear()
            pinnedState.clear()
            version++
        }
    }

    // 切号 / 登出 / 新登录时清内存（挂 Repo.resetAccountCaches 同一重置点）。
    // 落盘的已签与置顶按 uid 留着，切回该账号时 ensureLoaded 再装回来。
    fun reset() {
        synchronized(lock) {
            clearMemoryLocked()
            boundUid = null
        }
    }

    // 下拉刷新时清掉缓存的 false：他端（官方 App 等）刚签到的超话，
    // 本地 false 不能挡住重新探活；true 是今日事实，不清。
    fun clearUncheckedCache() {
        synchronized(lock) {
            ensureLoadedLocked()
            val unchecked = checkedState.filterValues { !it }.keys.toList()
            if (unchecked.isEmpty()) return
            unchecked.forEach { checkedState.remove(it) }
            version++
        }
    }

    // 今日签到状态：null 是还不知道（等 hydrate 或进详情页探活），别当 false 用。
    fun checkedIn(rawId: String?): Boolean? {
        val id = canonicalSuperTopicId(rawId) ?: return null
        return synchronized(lock) {
            ensureLoadedLocked()
            checkedState[id]
        }
    }

    fun isCheckedIn(rawId: String?): Boolean = checkedIn(rawId) == true

    fun checkedIdsSnapshot(): Set<String> = synchronized(lock) {
        ensureLoadedLocked()
        checkedState.filterValues { it }.keys.toSet()
    }

    // 本会话观察到的关注状态：null 是还没观察到，调用方用列表自身语义兜底。
    fun followed(rawId: String?): Boolean? {
        val id = canonicalSuperTopicId(rawId) ?: return null
        return synchronized(lock) {
            ensureLoadedLocked()
            followedState[id]
        }
    }

    fun isFollowed(rawId: String?, fallback: Boolean = false): Boolean =
        followed(rawId) ?: fallback

    // 本地置顶列表，最近 pin 的在前。与常访 recentSuperTopics 独立，不互读。
    val pinnedTopics: List<TopicItem>
        get() = synchronized(lock) {
            ensureLoadedLocked()
            pinnedState.toList()
        }

    fun isPinned(rawId: String?): Boolean {
        val id = canonicalSuperTopicId(rawId) ?: return false
        return synchronized(lock) {
            ensureLoadedLocked()
            pinnedState.any { canonicalSuperTopicId(it.containerId) == id }
        }
    }

    // pin / 取消 pin，返回操作后的置顶状态。无有效 id 时返回 false 不落盘。
    fun togglePin(topic: TopicItem): Boolean {
        val id = canonicalSuperTopicId(topic.containerId) ?: return false
        return synchronized(lock) {
            ensureLoadedLocked()
            val existing = pinnedState.indexOfFirst {
                canonicalSuperTopicId(it.containerId) == id
            }
            if (existing >= 0) {
                pinnedState.removeAt(existing)
                persistPinnedLocked()
                version++
                false
            } else {
                pinnedState.add(0, topic.copy(containerId = id))
                persistPinnedLocked()
                version++
                true
            }
        }
    }

    fun setPinned(topic: TopicItem, pinned: Boolean): Boolean {
        if (isPinned(topic.containerId) == pinned) return pinned
        return togglePin(topic)
    }

    // 把置顶提到服务端列表最前（规则见 applySuperTopicPins）。
    fun applyPins(serverItems: List<TopicItem>): List<TopicItem> =
        applySuperTopicPins(pinnedTopics, serverItems)

    fun recordCheckIn(rawId: String?, checked: Boolean) {
        val id = canonicalSuperTopicId(rawId) ?: return
        synchronized(lock) {
            ensureLoadedLocked()
            recordCheckInLocked(id, checked)
        }
    }

    private fun recordCheckInLocked(id: String, checked: Boolean) {
        // 今日已签是不可逆事实：迟到的 false（旧探活等）不能把它打回去。
        if (checkedState[id] == true && !checked) return
        if (checkedState[id] == checked) return
        checkedState[id] = checked
        version++
        if (checked) persistCheckedLocked()
    }

    fun recordFollow(rawId: String?, followed: Boolean) {
        val id = canonicalSuperTopicId(rawId) ?: return
        synchronized(lock) {
            ensureLoadedLocked()
            recordFollowLocked(id, followed)
        }
    }

    private fun recordFollowLocked(id: String, followed: Boolean) {
        if (followedState[id] == followed) return
        followedState[id] = followed
        version++
    }

    // 吸收一次 extend 探活结果（签到 + 关注），两页状态由此对齐。
    fun recordExtendState(state: SuperTopicExtendState) {
        val id = canonicalSuperTopicId(state.containerId) ?: return
        synchronized(lock) {
            ensureLoadedLocked()
            recordExtendStateLocked(id, state)
        }
    }

    private fun recordExtendStateLocked(id: String, state: SuperTopicExtendState) {
        state.checkedIn?.let { recordCheckInLocked(id, it) }
        state.followed?.let { recordFollowLocked(id, it) }
    }

    private fun persistCheckedLocked() {
        val uid = boundUid ?: return
        val day = dayKey ?: return
        val ids = checkedState.filterValues { it }.keys.toList()
        kv.putString(superTopicCheckedPrefKey(uid, day), JSONArray(ids).toString())
    }

    private fun persistPinnedLocked() {
        val uid = boundUid ?: return
        kv.putString(superTopicPinnedPrefKey(uid), encodePinnedSuperTopics(pinnedState))
    }

    // 后台 extend 探活是否还在跑，列表页可据此显示轻量加载态。
    val hydrating: Boolean
        get() = hydratingIds.isNotEmpty()

    // 给签到状态未知的行后台探活（fetchExtend 由 Repo 提供，走桌面
    // extend show_recommend=0 轻量通道）：已知的跳过、重复 id 去重、
    // 并发有界；登录失效整批停；探活途中切号 / 跨天，结果整批作废。
    suspend fun hydrateCheckInStates(
        topics: Iterable<TopicItem>,
        concurrency: Int = 3,
        fetchExtend: suspend (String) -> SuperTopicExtendState?,
    ) {
        val queue: List<String>
        val gen: Int
        synchronized(lock) {
            ensureLoadedLocked()
            gen = generation
            val seen = HashSet<String>()
            queue = buildList {
                topics.forEach { topic ->
                    val id = canonicalSuperTopicId(topic.containerId) ?: return@forEach
                    if (!seen.add(id)) return@forEach
                    if (checkedState.containsKey(id) || hydratingIds.containsKey(id)) {
                        return@forEach
                    }
                    add(id)
                }
            }
            queue.forEach { hydratingIds[it] = true }
            if (queue.isNotEmpty()) version++
        }
        if (queue.isEmpty()) return
        val aborted = AtomicBoolean(false)
        val gate = Semaphore(concurrency.coerceAtLeast(1))
        try {
            coroutineScope {
                queue.map { id ->
                    async {
                        gate.withPermit {
                            if (aborted.get()) return@withPermit
                            synchronized(lock) { if (generation != gen) return@withPermit }
                            try {
                                val state = fetchExtend(id)
                                if (state != null) {
                                    synchronized(lock) {
                                        // 探活途中换了号或跨了天：旧结果不写新作用域。
                                        val uid = uidProvider()?.trim()
                                            ?.takeIf { it.isNotEmpty() }
                                        if (uid != boundUid ||
                                            beijingDateKey(clock()) != dayKey
                                        ) {
                                            ensureLoadedLocked()
                                        } else if (generation == gen) {
                                            recordExtendStateLocked(id, state)
                                        }
                                    }
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                if (isHydrateAbort(e)) aborted.set(true)
                            } finally {
                                synchronized(lock) { hydratingIds.remove(id) }
                            }
                        }
                    }
                }.awaitAll()
            }
        } finally {
            synchronized(lock) {
                queue.forEach { hydratingIds.remove(it) }
                version++
            }
        }
    }

    private fun isHydrateAbort(error: Throwable): Boolean = when (error) {
        is ApiException -> error.errno == "-100"
        is ApiHttpException -> error.code in setOf(401, 403, 432)
        else -> false
    }
}
