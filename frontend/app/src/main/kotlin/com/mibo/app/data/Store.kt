package com.mibo.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class Store(private val context: Context) {

    /** 已解密文本的内存缓存：重复读不再碰盘，write 同步更新。 */
    private val textCache = HashMap<String, String?>()

    private fun file(name: String) = File(context.filesDir, name)

    /** 读文件。`secret` 的文件走 [SecretStore]，没有 `v1:` 前缀的旧明文照读。 */
    private fun readText(name: String, secret: Boolean = false): String? {
        synchronized(textCache) { if (textCache.containsKey(name)) return textCache[name] }
        val f = file(name)
        val raw = if (f.exists()) runCatching { f.readText() }.getOrNull() else null
        val text = if (raw != null && secret) SecretStore.open(raw) else raw
        synchronized(textCache) { textCache[name] = text }
        return text
    }

    private fun readObject(name: String, secret: Boolean = false): JSONObject? =
        readText(name, secret)?.let { runCatching { JSONObject(it) }.getOrNull() }

    private fun readArray(name: String, secret: Boolean = false): JSONArray {
        val text = readText(name, secret) ?: return JSONArray()
        return runCatching { JSONArray(text) }.getOrDefault(JSONArray())
    }

    private fun write(name: String, value: Any, secret: Boolean = false) {
        runCatching {
            val text = value.toString()
            synchronized(textCache) { textCache[name] = text }
            val payload = if (secret) SecretStore.seal(text) else text
            val f = file(name)
            val tmp = File(f.parentFile, "${f.name}.tmp")
            tmp.writeText(payload)
            if (!tmp.renameTo(f)) {
                f.writeText(payload)
                tmp.delete()
            }
        }
    }

    /** 本地屏蔽的博主：这些博主的微博不再出现在信息流里（设置里可取消屏蔽）。 */
    fun blockedAuthors(): List<BlockedAuthor> {
        val arr = readArray("blocked_authors.json")
        val out = ArrayList<BlockedAuthor>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val uid = o.str("uid")
            if (uid.isNotBlank()) out.add(BlockedAuthor(uid, o.str("name")))
        }
        return out
    }

    fun setBlockedAuthors(list: List<BlockedAuthor>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("uid", it.uid).put("name", it.name)) }
        write("blocked_authors.json", arr)
    }

    /** 本地屏蔽的博文：点「不感兴趣」屏蔽掉的单条微博 id，时间线与搜索结果都不再出现。 */
    fun blockedStatuses(): List<String> {
        val arr = readArray("blocked_statuses.json")
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val id = arr.optString(i)
            if (id.isNotBlank()) out.add(id)
        }
        return out
    }

    fun setBlockedStatuses(list: List<String>) {
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        write("blocked_statuses.json", arr)
    }

    fun session(): Session? {
        val text = readText("session.json", secret = true) ?: return null
        return runCatching {
            val o = JSONObject(text)
            val cookies = o.optJSONObject("cookies").toStringMap()
            val cookie = o.str("cookie").ifBlank { CookieVault.authHeader(cookies, "m.weibo.cn") }
            val gsid = o.optString("gsid")
            val loginType = o.optInt("loginType", if (gsid.isNotBlank()) 4 else 1)
            // 网页会话只有 SUB 在才算登录；客户端会话只要 gsid 还在，就可以靠续签换回新 SUB。
            if (!cookie.contains("SUB=") && !(loginType == 4 && gsid.isNotBlank())) null
            else Session(
                cookie = cookie,
                uid = o.str("uid"),
                savedAt = o.optLong("savedAt"),
                gsid = gsid,
                gsidAt = o.optLong("gsidAt"),
                accessToken = o.optString("accessToken"),
                expires = o.optLong("expires"),
                source = o.optString("source", "web"),
                loginType = loginType,
                cookies = cookies,
            )
        }.getOrNull()
    }

    fun saveSession(
        cookie: String,
        uid: String = "",
        cookies: Map<String, String> = CookieVault.seed(cookie),
    ) {
        val o = JSONObject()
            .put("source", "web")
            .put("cookie", cookie)
            .put("uid", uid)
            .put("savedAt", System.currentTimeMillis())
            .put("loginType", 1)
            .put("cookies", cookies.toJson())
        write("session.json", o, secret = true)
    }

    /** 客户端登录的完整会话：cookie 之外还有能换新 cookie 的 gsid。 */
    fun saveClientSession(
        uid: String,
        gsid: String,
        cookie: String,
        accessToken: String,
        expires: Long,
        cookies: Map<String, String> = CookieVault.seed(cookie),
        gsidAt: Long = System.currentTimeMillis(),
    ) {
        val now = System.currentTimeMillis()
        val o = JSONObject()
            .put("source", "client")
            .put("cookie", cookie)
            .put("uid", uid)
            .put("gsid", gsid)
            .put("gsidAt", gsidAt)
            .put("accessToken", accessToken)
            .put("expires", expires)
            .put("savedAt", now)
            .put("loginType", 4)
            .put("cookies", cookies.toJson())
        write("session.json", o, secret = true)
    }

    /** 续期只换 gsid 与 cookie，账号、昵称这些字段原样留着。 */
    fun updateClientSession(
        gsid: String,
        cookie: String,
        accessToken: String,
        expires: Long,
        cookies: Map<String, String> = CookieVault.seed(cookie),
    ) {
        val o = readObject("session.json", secret = true) ?: JSONObject()
        o.put("source", "client")
        o.put("cookie", cookie)
        o.put("cookies", cookies.toJson())
        o.put("loginType", 4)
        if (gsid.isNotBlank()) o.put("gsid", gsid)
        o.put("gsidAt", System.currentTimeMillis())
        if (accessToken.isNotBlank()) o.put("accessToken", accessToken)
        if (expires > 0) o.put("expires", expires)
        write("session.json", o, secret = true)
    }

    /**
     * 只更新 cookie 表。网页端每次响应都可能滚动 `SUB` / `ALF`，
     * 收下来就直接落盘，不必等下一次登录。
     */
    fun updateCookies(cookies: Map<String, String>) {
        val o = readObject("session.json", secret = true) ?: return
        if (o.length() == 0) return
        val merged = LinkedHashMap(o.optJSONObject("cookies").toStringMap())
        merged.putAll(cookies)
        o.put("cookies", merged.toJson())
        o.put("cookie", CookieVault.header(merged, "m.weibo.cn"))
        o.put("savedAt", System.currentTimeMillis())
        write("session.json", o, secret = true)
    }

    /** 持久化 Share 客户端通路的 `aid` 与 `did`，避免每次请求重领 `guest/login`。 */
    fun clientAid(): String {
        val f = file("device.json")
        if (!f.exists()) return ""
        return runCatching {
            val obj = JSONObject(f.readText())
            if (obj.optInt("aidV", 1) < 2) "" else obj.optString("aid")
        }.getOrDefault("")
    }

    fun saveClientAid(aid: String) {
        if (aid.isBlank()) return
        val f = file("device.json")
        val obj = if (f.exists()) {
            runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject())
        } else {
            JSONObject()
        }
        write("device.json", obj.put("aid", aid).put("aidV", 2))
    }

    fun clientDid(): String {
        val f = file("device.json")
        val obj = if (f.exists()) {
            runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject())
        } else {
            JSONObject()
        }
        val saved = obj.optString("did")
        if (saved.isNotBlank()) return saved
        val did = java.util.UUID.randomUUID().toString().replace("-", "")
        write("device.json", obj.put("did", did))
        return did
    }

    fun clientValidator(): String =
        readObject("validator.json", secret = true)?.str("validator").orEmpty()

    fun saveClientValidator(validator: String) {
        if (validator.isBlank()) return
        write("validator.json", JSONObject().put("validator", validator), secret = true)
    }

    fun clearSession() {
        synchronized(textCache) { textCache["session.json"] = null; textCache["validator.json"] = null }
        file("session.json").delete()
        file("validator.json").delete()
    }

    /** 纯本地模式用的访客 cookie（SUB / SUBP），不对应任何账号，单独存一份免得每次启动重领。 */
    fun visitorCookie(): String? =
        readObject("visitor.json", secret = true)?.str("cookie")?.ifBlank { null }

    fun saveVisitorCookie(cookie: String) {
        write(
            "visitor.json",
            JSONObject().put("cookie", cookie).put("savedAt", System.currentTimeMillis()),
            secret = true,
        )
    }

    /**
     * 全量访客 cookie（WebView 铸造，带 `XSRF-TOKEN`），与只含 SUB/SUBP 的 [visitorCookie] 分开存：
     * 它是 hotflow 等要令牌的接口在访客态的通行证，被拒后清掉重铸，不能和普通访客身份互相覆盖。
     */
    fun visitorFullCookie(): String? =
        readObject("visitor_full.json", secret = true)?.str("cookie")?.ifBlank { null }

    fun saveVisitorFullCookie(cookie: String) {
        write(
            "visitor_full.json",
            JSONObject().put("cookie", cookie).put("savedAt", System.currentTimeMillis()),
            secret = true,
        )
    }

    fun clearVisitorFullCookie() {
        synchronized(textCache) { textCache["visitor_full.json"] = null }
        file("visitor_full.json").delete()
    }

    fun accounts(): List<Account> {
        val arr = readArray("accounts.json", secret = true)
        val out = ArrayList<Account>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val cookie = o.str("cookie")
            if (cookie.isBlank()) continue
            out.add(
                Account(
                    uid = o.str("uid"),
                    name = o.str("name"),
                    avatar = o.str("avatar"),
                    cookie = cookie,
                    gsid = o.optString("gsid"),
                    gsidAt = o.optLong("gsidAt"),
                )
            )
        }
        return out
    }

    fun saveAccount(account: Account) {
        val arr = readArray("accounts.json", secret = true)
        val out = JSONArray()
        val o = JSONObject()
            .put("uid", account.uid)
            .put("name", account.name)
            .put("avatar", account.avatar)
            .put("cookie", account.cookie)
            .put("gsid", account.gsid)
            .put("gsidAt", account.gsidAt)
        out.put(o)
        for (i in 0 until arr.length()) {
            val old = arr.optJSONObject(i) ?: continue
            if (old.str("uid") == account.uid) continue
            if (out.length() >= 10) break
            out.put(old)
        }
        write("accounts.json", out, secret = true)
    }

    fun removeAccount(uid: String) {
        val arr = readArray("accounts.json", secret = true)
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.str("uid") == uid) continue
            out.put(o)
        }
        write("accounts.json", out, secret = true)
    }

    fun drafts(): List<Draft> {
        val arr = readArray("drafts.json")
        val out = ArrayList<Draft>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(Draft(o.str("text"), o.optLong("time")))
        }
        return out
    }

    fun addDraft(text: String) {
        if (text.isBlank()) return
        val arr = readArray("drafts.json")
        val out = JSONArray()
        out.put(JSONObject().put("text", text).put("time", System.currentTimeMillis()))
        for (i in 0 until arr.length()) {
            if (out.length() >= 50) break
            val o = arr.optJSONObject(i) ?: continue
            if (o.str("text") == text) continue
            out.put(o)
        }
        write("drafts.json", out)
    }

    fun removeDraft(time: Long) {
        val arr = readArray("drafts.json")
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optLong("time") == time) continue
            out.put(o)
        }
        write("drafts.json", out)
    }

    fun history(): List<HistoryItem> {
        val arr = readArray("history.json")
        val out = ArrayList<HistoryItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(HistoryItem(o.str("id"), o.str("mid"), o.str("text"), o.str("user"), o.optLong("time"), o.str("html")))
        }
        return out
    }

    fun addHistory(item: HistoryItem) {
        val arr = readArray("history.json")
        val out = JSONArray()
        out.put(
            JSONObject()
                .put("id", item.id)
                .put("mid", item.mid)
                .put("text", item.text)
                .put("user", item.user)
                .put("html", item.html)
                .put("time", System.currentTimeMillis())
        )
        for (i in 0 until arr.length()) {
            if (out.length() >= 100) break
            val o = arr.optJSONObject(i) ?: continue
            if (o.str("id") == item.id) continue
            out.put(o)
        }
        write("history.json", out)
    }

    fun removeHistory(id: String) {
        val arr = readArray("history.json")
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.str("id") == id) continue
            out.put(o)
        }
        write("history.json", out)
    }

    fun clearHistory() = write("history.json", JSONArray())

    /**
     * 本地收藏：全局共用一份 `favorites.json`，跨多账号和纯本地模式共享，切号与退出登录都不清空。
     */
    fun favorites(): List<Status> {
        val arr = readArray("favorites.json")
        val out = ArrayList<Status>(arr.length())
        for (i in 0 until arr.length()) {
            val status = statusFromSnapshot(arr.optJSONObject(i)) ?: continue
            out.add(if (status.favorited) status else status.copy(favorited = true))
        }
        return out
    }

    fun isFavorite(id: String): Boolean {
        if (id.isBlank()) return false
        val arr = readArray("favorites.json")
        for (i in 0 until arr.length()) {
            if (arr.optJSONObject(i)?.str("id") == id) return true
        }
        return false
    }

    fun addFavorite(status: Status) {
        if (status.id.isBlank()) return
        val arr = readArray("favorites.json")
        val out = JSONArray()
        out.put(statusToSnapshot(if (status.favorited) status else status.copy(favorited = true)))
        for (i in 0 until arr.length()) {
            if (out.length() >= 500) break
            val o = arr.optJSONObject(i) ?: continue
            if (o.str("id") == status.id) continue
            out.put(o)
        }
        write("favorites.json", out)
    }

    fun removeFavorite(id: String) {
        if (id.isBlank()) return
        val arr = readArray("favorites.json")
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.str("id") == id) continue
            out.put(o)
        }
        write("favorites.json", out)
    }

    fun toggleFavorite(status: Status): Boolean {
        return if (isFavorite(status.id)) {
            removeFavorite(status.id)
            false
        } else {
            addFavorite(status)
            true
        }
    }

    /** uid -> 关注标记 key。存空串表示「明确清掉」，和「没记过」要分开，否则服务端值会一直补回来。 */
    private fun readFollowTags(): JSONObject {
        val f = file("follows.json")
        if (!f.exists()) return JSONObject()
        return runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject())
    }

    fun hasFollowTag(uid: String): Boolean = readFollowTags().has(uid)

    fun followTags(): Map<String, FollowTag> {
        val o = readFollowTags()
        val out = LinkedHashMap<String, FollowTag>()
        o.keys().forEach { uid -> FollowTag.of(o.optString(uid))?.let { out[uid] = it } }
        return out
    }

    fun setFollowTag(uid: String, tag: FollowTag?) {
        val o = readFollowTags()
        o.put(uid, tag?.key ?: "")
        write("follows.json", o)
    }

    /**
     * uid -> 读到过的最后一条私信 id。
     *
     * 微博的 H5 私信没有暴露「标记已读」的接口，`msglist` 的 unread 会一直是 1。
     * 这里只记本地已读：列表里的未读点只在「最新一条 id 变过」时重新亮起，
     * 和服务端语义一致，也不会因为刷新又把点顶回来。
     */
    private fun readChatSeen(): JSONObject {
        val f = file("chat-seen.json")
        if (!f.exists()) return JSONObject()
        return runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject())
    }

    /**
     * 私信已读按账号分键（`<账号uid>:<会话键>`）：此前只按会话键存，切号后
     * 另一个账号同 uid 会话的已读记录会互相串，红点跟着乱亮/乱灭。
     * 旧版无账号前缀的记录由当前账号认领一次并删除旧键。
     */
    private fun scopedChatKey(chatKey: String): String =
        "${conversationAccountKey()}:$chatKey"

    fun chatSeen(chatKey: String): String {
        val o = readChatSeen()
        val scoped = scopedChatKey(chatKey)
        o.optString(scoped).takeIf { it.isNotBlank() }?.let { return it }
        val legacy = o.optString(chatKey)
        if (legacy.isNotBlank()) {
            o.put(scoped, legacy)
            o.remove(chatKey)
            write("chat-seen.json", o)
        }
        return legacy
    }

    /** token 用会话列表里的预览文字：服务端没有已读接口，只能靠「预览是否变过」判断有没有新消息。 */
    fun markChatSeen(chatKey: String, token: String) {
        if (chatKey.isBlank() || token.isBlank()) return
        val o = readChatSeen()
        val scoped = scopedChatKey(chatKey)
        if (o.optString(scoped) == token && !o.has(chatKey)) return
        o.put(scoped, token)
        o.remove(chatKey)
        write("chat-seen.json", o)
    }

    /** 会话删除后清掉它的本地已读记录，免得同键新会话被误判已读。 */
    fun removeChatSeen(chatKey: String) {
        if (chatKey.isBlank()) return
        val o = readChatSeen()
        val scoped = scopedChatKey(chatKey)
        if (!o.has(scoped) && !o.has(chatKey)) return
        o.remove(scoped)
        o.remove(chatKey)
        write("chat-seen.json", o)
    }

    private fun conversationAccountKey(accountUid: String? = null): String =
        (accountUid ?: session()?.uid).orEmpty().trim().ifBlank { "_default" }

    /** 当前账号本地隐藏的会话键集合（群不存在时本地删除的那批）。 */
    fun hiddenConversationKeys(accountUid: String? = null): Set<String> {
        val root = readObject("hidden-conversations.json") ?: return emptySet()
        val arr = root.optJSONObject("accounts")?.optJSONArray(conversationAccountKey(accountUid))
            ?: return emptySet()
        val out = LinkedHashSet<String>()
        for (i in 0 until arr.length()) {
            val key = arr.optString(i).trim()
            if (key.isNotBlank()) out.add(key)
        }
        return out
    }

    /** 把一条会话记入当前账号的本地隐藏名单，刷新列表时不再显示。 */
    fun hideConversation(item: MessageItem, accountUid: String? = null) {
        val key = conversationStorageKey(item)
        if (key.isBlank()) return
        val accountKey = conversationAccountKey(accountUid)
        val root = readObject("hidden-conversations.json") ?: JSONObject()
        val accounts = root.optJSONObject("accounts") ?: JSONObject()
        val existing = accounts.optJSONArray(accountKey) ?: JSONArray()
        val next = JSONArray()
        var exists = false
        for (i in 0 until existing.length()) {
            val v = existing.optString(i).trim()
            if (v.isBlank()) continue
            if (v == key) exists = true
            next.put(v)
        }
        if (exists) return
        next.put(key)
        accounts.put(accountKey, next)
        root.put("accounts", accounts)
        write("hidden-conversations.json", root)
    }

    /**
     * 视频播放位置记忆：key（视频 oid，无 oid 时为去 query 的流地址）-> {pos, dur, ts}。
     * 退出播放页时记下，重进同一视频续播；播完清除。最多留 200 条，超了按时间淘汰最旧。
     */
    fun videoPosition(key: String): Pair<Long, Long>? {
        if (key.isBlank()) return null
        val o = readObject("video-positions.json")?.optJSONObject(key) ?: return null
        val pos = o.optLong("pos", 0L)
        if (pos <= 0L) return null
        return pos to o.optLong("dur", 0L)
    }

    fun saveVideoPosition(key: String, positionMs: Long, durationMs: Long) {
        if (key.isBlank() || positionMs <= 0L) return
        val root = readObject("video-positions.json") ?: JSONObject()
        root.put(
            key,
            JSONObject()
                .put("pos", positionMs)
                .put("dur", durationMs.coerceAtLeast(0L))
                .put("ts", System.currentTimeMillis()),
        )
        if (root.length() > 200) {
            val keys = root.keys().asSequence()
                .sortedBy { root.optJSONObject(it)?.optLong("ts", 0L) ?: 0L }
                .toList()
            keys.take(root.length() - 200).forEach { root.remove(it) }
        }
        write("video-positions.json", root)
    }

    fun clearVideoPosition(key: String) {
        if (key.isBlank()) return
        val root = readObject("video-positions.json") ?: return
        if (!root.has(key)) return
        root.remove(key)
        write("video-positions.json", root)
    }

    /**
     * 通知类别名 -> 看过的最新一条通知 id（通知页某类首屏加载成功时记下）。
     *
     * 通知接口同样没有未读数，只能拿最新榜首和看过的榜首比：榜首变了就是有没看过的新通知，
     * 「消息」底栏红点的通知部分按这个判定（与后台轮询服务记榜首的做法一致，但各记各的）。
     */
    private fun readNotifSeen(): JSONObject {
        val f = file("notif-seen.json")
        if (!f.exists()) return JSONObject()
        return runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject())
    }

    /**
     * 已看榜首按账号分键（`<账号uid>:<类别>`）：此前只按类别存，切号后拿
     * 上一个账号的榜首和新账号的榜首比，永远对不上，红点切一次亮一次；
     * 切回来又被新账号的榜首覆盖。旧版无前缀记录由当前账号认领一次并删除。
     */
    private fun scopedNotifKey(tab: String): String =
        "${conversationAccountKey()}:$tab"

    fun notifSeen(tab: String): String {
        val o = readNotifSeen()
        val scoped = scopedNotifKey(tab)
        o.optString(scoped).takeIf { it.isNotBlank() }?.let { return it }
        val legacy = o.optString(tab)
        if (legacy.isNotBlank()) {
            o.put(scoped, legacy)
            o.remove(tab)
            write("notif-seen.json", o)
        }
        return legacy
    }

    fun markNotifSeen(tab: String, topId: String) {
        if (tab.isBlank() || topId.isBlank()) return
        val o = readNotifSeen()
        val scoped = scopedNotifKey(tab)
        if (o.optString(scoped) == topId && !o.has(tab)) return
        o.put(scoped, topId)
        o.remove(tab)
        write("notif-seen.json", o)
    }

    private fun readProfileRenameMap(): JSONObject {
        val f = file("profile-rename.json")
        if (!f.exists()) return JSONObject()
        return runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject())
    }

    fun profileRenameRecord(uid: String): ProfileRenameRecord {
        if (uid.isBlank()) return ProfileRenameRecord()
        val item = readProfileRenameMap().optJSONObject(uid) ?: return ProfileRenameRecord()
        return ProfileRenameRecord(
            lastRenamedAtMs = item.optLong("lastRenamedAtMs", 0L),
            lastBlockedAtMs = item.optLong("lastBlockedAtMs", 0L),
            lastBlockedReason = item.optString("lastBlockedReason", ""),
        )
    }

    fun recordProfileRenamed(uid: String, atMs: Long = System.currentTimeMillis()) {
        if (uid.isBlank()) return
        val map = readProfileRenameMap()
        map.put(
            uid,
            JSONObject()
                .put("lastRenamedAtMs", atMs)
                .put("lastBlockedAtMs", 0L)
                .put("lastBlockedReason", ""),
        )
        write("profile-rename.json", map)
    }

    fun recordProfileRenameBlocked(
        uid: String,
        reason: String,
        atMs: Long = System.currentTimeMillis(),
    ) {
        if (uid.isBlank()) return
        val prev = profileRenameRecord(uid)
        val map = readProfileRenameMap()
        map.put(
            uid,
            JSONObject()
                .put("lastRenamedAtMs", prev.lastRenamedAtMs)
                .put("lastBlockedAtMs", atMs)
                .put("lastBlockedReason", reason.take(80)),
        )
        write("profile-rename.json", map)
    }
}

data class BlockedAuthor(val uid: String, val name: String)

data class ProfileRenameRecord(
    val lastRenamedAtMs: Long = 0L,
    val lastBlockedAtMs: Long = 0L,
    val lastBlockedReason: String = "",
)

data class ProfileRenameStatus(
    val summary: String,
    val limited: Boolean,
)

private const val ONE_DAY_MS = 86_400_000L

internal fun computeProfileRenameStatus(
    record: ProfileRenameRecord,
    membership: Membership,
    nowMs: Long = System.currentTimeMillis(),
): ProfileRenameStatus {
    val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
    val lastTimeText = if (record.lastRenamedAtMs > 0L) {
        fmt.format(java.util.Date(record.lastRenamedAtMs))
    } else {
        "暂无本机记录"
    }
    val recentBlock = record.lastBlockedAtMs > 0L && record.lastBlockedAtMs >= record.lastRenamedAtMs
    if (recentBlock) {
        val reason = record.lastBlockedReason
            .removePrefix("修改失败：")
            .replace(Regex("\\s*（HTTP\\s*\\d+）"), "")
            .trim()
            .ifBlank { "未到改名间隔或次数已达上限" }
        return ProfileRenameStatus(
            summary = "上次改名：$lastTimeText · 当前暂不可改名（$reason）",
            limited = true,
        )
    }
    if (record.lastRenamedAtMs > 0L) {
        val elapsed = (nowMs - record.lastRenamedAtMs).coerceAtLeast(0L)
        return when (membership) {
            Membership.None -> {
                if (elapsed < 365L * ONE_DAY_MS) {
                    ProfileRenameStatus(
                        summary = "上次改名：$lastTimeText · 非会员每年限改 1 次，当前暂不可改",
                        limited = true,
                    )
                } else {
                    ProfileRenameStatus(
                        summary = "上次改名：$lastTimeText · 当前可尝试改名",
                        limited = false,
                    )
                }
            }
            Membership.Vip, Membership.Svip, Membership.Vvip -> {
                if (elapsed < 7L * ONE_DAY_MS) {
                    ProfileRenameStatus(
                        summary = "上次改名：$lastTimeText · 距上次不足 7 天，可能处于冷却期",
                        limited = true,
                    )
                } else {
                    ProfileRenameStatus(
                        summary = "上次改名：$lastTimeText · 当前可尝试改名（以年度次数为准）",
                        limited = false,
                    )
                }
            }
        }
    }
    return when (membership) {
        Membership.None -> ProfileRenameStatus(
            summary = "上次改名：暂无本机记录 · 非会员每年限改 1 次，可尝试提交",
            limited = false,
        )
        Membership.Vip, Membership.Svip, Membership.Vvip -> ProfileRenameStatus(
            summary = "上次改名：暂无本机记录 · 会员享年度多次改名（需满足间隔），可尝试提交",
            limited = false,
        )
    }
}
