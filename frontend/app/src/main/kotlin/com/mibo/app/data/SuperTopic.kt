package com.mibo.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

enum class SuperTopicTabKind {
    Feed,
    SortTime,
    Recommend,
    Soul,
    Official,
    Album,
    Video,
    Detail,
    Tag,
}

data class SuperTopicTab(
    val id: String,
    val label: String,
    val containerId: String,
    val kind: SuperTopicTabKind,
)

data class SuperTopicInfo(
    val containerId: String,
    val title: String,
    val description: String,
    val avatar: String = "",
    val readCount: String = "",
    val postCount: String = "",
    val fanCount: String = "",
)

data class SuperTopicPage(
    val info: SuperTopicInfo,
    val items: List<Status>,
    val nextCursor: String?,
    val tabs: List<SuperTopicTab> = emptyList(),
)

/** 浏览过的超话（本地记录，见 Settings.recordSuperTopicVisit）。 */
data class RecentSuperTopic(
    val containerId: String,
    val title: String,
    val avatar: String = "",
)

/**
 * 解析「我关注的超话」容器（100803_-_followsuper）的 cardlist 响应：
 * card_type=11 的卡里 card_group 中 card_type=8 的是超话条目（title_sub=名称、
 * scheme 里带 pageid、desc1 是等级文案、pic 是头像）。返回条目与下一页游标。
 */
fun parseFollowedSuperTopics(root: JSONObject): Pair<List<TopicItem>, String> {
    val data = root.optJSONObject("data") ?: root
    val sinceId = data.optJSONObject("cardlistInfo")?.optString("since_id")?.trim().orEmpty()
    val cards = data.optJSONArray("cards") ?: return emptyList<TopicItem>() to sinceId
    val seen = HashSet<String>()
    val out = ArrayList<TopicItem>()

    fun addItem(item: JSONObject) {
        if (item.optInt("card_type") != 8) return
        val scheme = item.optString("scheme")
        val id = superTopicId(scheme)
            ?: superTopicContainer.find(scheme)?.value?.lowercase()
            ?: return
        val title = item.optString("title_sub").trim()
        if (title.isBlank() || !seen.add(id)) return
        out += TopicItem(
            title = title,
            desc1 = item.optString("desc1").trim(),
            scheme = scheme,
            containerId = id,
            pic = item.optString("pic").trim(),
        )
    }

    for (i in 0 until cards.length()) {
        val card = cards.optJSONObject(i) ?: continue
        addItem(card)
        val group = card.optJSONArray("card_group") ?: continue
        for (j in 0 until group.length()) {
            val item = group.optJSONObject(j) ?: continue
            addItem(item)
        }
    }
    return out to sinceId
}

// 超话 id 规范化：剥掉 1022: 前缀、频道后缀（_-_feed 等）与链接外壳，只留
// 裸的 100808 加 32 位十六进制。store 的键、置顶与状态表都以它为准，
// 同一超话不同入口进来不会记成两份。认不出时返回 null，不猜。
fun canonicalSuperTopicId(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    return superTopicContainer.find(raw)?.value?.lowercase()
}

// JSON 里布尔的几种下发形状（true / 1 / "1"）统一判读，缺字段返回 null。
private fun JSONObject.boolOrNull(key: String): Boolean? {
    val value = opt(key) ?: return null
    if (value == JSONObject.NULL) return null
    return when (value) {
        is Boolean -> value
        is Number -> value.toInt() != 0
        else -> when (value.toString().trim().lowercase()) {
            "1", "true" -> true
            "0", "false" -> false
            else -> null
        }
    }
}

private val superTopicLevelPattern = Regex("LV\\.?\\s*\\d+", RegexOption.IGNORE_CASE)
private val superTopicWhitespace = Regex("\\s+")

// 解析桌面端已关注超话（weibo.com/ajax/profile/topicContent，tabid 为
// 231093_-_chaohua）：只读 data.list 里的已关注项，fixedData 里的推荐
// 整段忽略——这是换掉 m 容器列表混入推荐的关键。following 明确为假的
// 占位项也跳过。返回条目与下一页游标（w:页码，无下一页时为空串）。
// desc1 保持与容器解析同形（等级加简介），desc2 放粉丝文案。
fun parseDesktopFollowedSuperTopics(root: JSONObject, page: Int): Pair<List<TopicItem>, String> {
    val data = root.optJSONObject("data")?.takeIf { it.has("list") } ?: root
    val list = data.optJSONArray("list") ?: return emptyList<TopicItem>() to ""
    val seen = HashSet<String>()
    val out = ArrayList<TopicItem>()
    for (i in 0 until list.length()) {
        val item = list.optJSONObject(i) ?: continue
        val following = item.boolOrNull("following") ?: item.boolOrNull("is_followed")
        if (following == false) continue
        val title = item.str("title").trim()
        if (title.isBlank()) continue
        val rawId = item.str("oid").ifBlank { item.str("idstr") }.ifBlank { item.str("link") }
        val id = canonicalSuperTopicId(rawId) ?: continue
        if (!seen.add(id)) continue
        var level: String? = null
        var followers: String? = null
        val descParts = ArrayList<String>()
        for (raw in listOf(item.str("content1"), item.str("content2"))) {
            var text = raw.replace(superTopicWhitespace, " ").trim()
            if (text.isEmpty()) continue
            val match = superTopicLevelPattern.find(text)
            if (match != null && level == null) {
                level = match.value.replace(superTopicWhitespace, "").uppercase()
                text = text.removeRange(match.range).trim()
            }
            if (text.isEmpty()) continue
            if (followers == null && text.contains("粉丝")) {
                followers = text
            } else {
                descParts += text
            }
        }
        val picRaw = item.str("pic").ifBlank { item.str("avatar_hd") }.trim()
        val pic = when {
            picRaw.startsWith("//") -> "https:$picRaw"
            picRaw.startsWith("http://") -> "https://" + picRaw.removePrefix("http://")
            else -> picRaw
        }
        out += TopicItem(
            title = title,
            desc1 = listOfNotNull(
                level,
                descParts.joinToString(" · ").takeIf { it.isNotEmpty() },
            ).joinToString(" "),
            desc2 = followers.orEmpty(),
            scheme = "https://weibo.com/p/$id/super_index",
            containerId = id,
            pic = pic,
        )
    }
    val maxPage = data.int("max_page", 0)
    val nextCursor = data.int("next_cursor", 0)
    val hasMore = if (maxPage > 0) page < maxPage else nextCursor != 0 && out.isNotEmpty()
    return out to if (hasMore) "w:${page + 1}" else ""
}

data class SuperTopicCheckinResult(
    val success: Boolean,
    val alreadyChecked: Boolean,
    val message: String,
    val alertTitle: String = "",
    val alertSubtitle: String = "",
    /** 402004：账号级安全验证（行为异常风控），响应 scheme 是官方验证页地址。 */
    val needsCaptcha: Boolean = false,
    /** 402004 响应里的官方验证页地址（security.weibo.com/verify/index?key=…），每次现签现发。 */
    val verifyUrl: String = "",
    /** 登录态已失效（桌面端 100003 / 客户端 -100）：批量签到据此立即停下整批。 */
    val authExpired: Boolean = false,
)

/** 批量签到汇总：done 是今日已签到总数（含本次新签与接口回的已签），fresh 是本次新签数。 */
data class SuperTopicBatchCheckinResult(
    val total: Int,
    val done: Int,
    val fresh: Int,
    val failed: Int,
    val stoppedReason: String = "",
)

/**
 * 解析客户端通道超话签到（`api.weibo.cn/2/page/button` 转发 huati
 * `mobile/super/active_checkin`）的响应：`result=1` 成功；`382004` 今日已签到
 * （网关以 result 或 error_msg 透传）；`result=402004` 需要极验验证；
 * 其余把 `error_msg`/`msg` 原样当失败原因。
 */
fun parseSuperTopicCheckin(root: JSONObject): SuperTopicCheckinResult {
    val resultCode = root.optInt("result", -1)
    val errorMsg = root.str("error_msg").ifBlank { root.str("error") }.trim()
    val msg = root.str("msg").trim()
        .takeIf { it.any { c -> c in '一'..'鿿' } }.orEmpty()
    val data = root.optJSONObject("data")
    val alertTitle = data?.str("alert_title")?.trim().orEmpty()
    val alertSubtitle = data?.str("alert_subtitle")?.trim().orEmpty()
    return when {
        resultCode == 1 -> SuperTopicCheckinResult(
            success = true,
            alreadyChecked = false,
            message = listOf(alertTitle, alertSubtitle)
                .filter { it.isNotBlank() }
                .joinToString("，")
                .ifBlank { msg.ifBlank { "签到成功" } },
            alertTitle = alertTitle,
            alertSubtitle = alertSubtitle,
        )
        resultCode == 382004 || errorMsg.contains("382004") || errorMsg.contains("已签到") ->
            SuperTopicCheckinResult(
                success = false,
                alreadyChecked = true,
                message = "今日已签到",
            )
        resultCode == 402004 -> SuperTopicCheckinResult(
            success = false,
            alreadyChecked = false,
            message = msg.ifBlank { "你最近的行为存在异常，请先验证身份后再进行操作。" },
            needsCaptcha = true,
            verifyUrl = root.optString("scheme").ifBlank { data?.optString("scheme").orEmpty() },
        )
        resultCode == -100 -> SuperTopicCheckinResult(
            success = false,
            alreadyChecked = false,
            message = "登录态已失效，请重新登录",
            authExpired = true,
        )
        else -> SuperTopicCheckinResult(
            success = false,
            alreadyChecked = false,
            message = errorMsg.ifBlank { msg.ifBlank { "签到失败" } },
        )
    }
}

private fun isSuperTopicSignedText(text: String): Boolean {
    val t = text.trim()
    if (t.isEmpty()) return false
    return t.contains("已签") || t.contains("已经签") || t.contains("签过") || t.contains("重复签到")
}

private fun isSuperTopicVerifyScheme(scheme: String): Boolean {
    val lower = scheme.trim().lowercase()
    if (lower.isEmpty()) return false
    return lower.contains("verify") || lower.contains("captcha") || lower.contains("geetest") ||
        lower.contains("security") || lower.contains("passport") || lower.contains("challenge") ||
        lower.contains("validate") || lower.contains("anti")
}

/**
 * 解析桌面端超话签到（`weibo.com/p/aj/general/button` 转发 huati 的 `aj/super/checkin`）的响应：
 * `100000` 成功（data 带 alert_title/alert_subtitle）；`382004` 今日已签到；
 * `388000` 或响应带验证 scheme 时需要安全验证（scheme 即验证页地址）；
 * `100003`/`ok=-100` 是登录失效。其余（含历史实证的 `382001`）按失败原样带回 msg。
 */
fun parseDesktopSuperTopicCheckin(root: JSONObject): SuperTopicCheckinResult {
    val code = root.opt("code")?.toString()?.trim()?.takeIf { it != "null" }.orEmpty()
    val ok = root.optInt("ok", 1)
    val msg = root.str("msg").ifBlank { root.str("message") }.trim()
    val data = root.optJSONObject("data")
    val alertTitle = data?.str("alert_title")?.trim().orEmpty()
    val alertSubtitle = data?.str("alert_subtitle")?.trim().orEmpty()
    val detailMsg = listOf(
        alertTitle,
        data?.str("tipMessage")?.trim().orEmpty(),
        data?.str("toast_msg")?.trim().orEmpty(),
        data?.str("tip_msg")?.trim().orEmpty(),
        msg,
    ).firstOrNull { it.isNotBlank() }.orEmpty()
    val scheme = root.str("scheme").ifBlank { data?.str("scheme").orEmpty() }.trim()
    return when {
        code == "100003" || ok == -100 || msg == "请先登录" -> SuperTopicCheckinResult(
            success = false,
            alreadyChecked = false,
            message = "登录态已失效，请重新登录",
            authExpired = true,
        )
        code == "382004" || root.optInt("is_sign", -1) == 1 ||
            root.optInt("sign_status", -1) == 1 ||
            data?.optInt("is_sign", -1) == 1 || data?.optInt("sign_status", -1) == 1 ||
            isSuperTopicSignedText(data?.str("sign_btn_text").orEmpty()) ||
            isSuperTopicSignedText(msg) || isSuperTopicSignedText(detailMsg) ->
            SuperTopicCheckinResult(
                success = false,
                alreadyChecked = true,
                message = detailMsg.ifBlank { "今日已签到" },
            )
        code == "388000" || msg.contains("验证") || msg.contains("滑块") ||
            isSuperTopicVerifyScheme(scheme) -> SuperTopicCheckinResult(
                success = false,
                alreadyChecked = false,
                message = detailMsg.ifBlank { "需要安全验证，请先完成验证后再签到" },
                needsCaptcha = true,
                verifyUrl = scheme,
            )
        code == "100000" -> SuperTopicCheckinResult(
            success = true,
            alreadyChecked = false,
            message = listOf(alertTitle, alertSubtitle)
                .filter { it.isNotBlank() }
                .joinToString("，")
                .ifBlank { msg.ifBlank { "签到成功" } },
            alertTitle = alertTitle,
            alertSubtitle = alertSubtitle,
        )
        scheme.isNotBlank() -> SuperTopicCheckinResult(
            success = false,
            alreadyChecked = false,
            message = detailMsg.ifBlank { "需要安全验证，请先完成验证后再签到" },
            needsCaptcha = true,
            verifyUrl = scheme,
        )
        // 382006 权限错误：不是登录失效也不是验证，原文带回供上层挑选失败文案时避开。
        code == "382006" -> SuperTopicCheckinResult(
            success = false,
            alreadyChecked = false,
            message = detailMsg.ifBlank { "权限错误（382006）" },
        )
        else -> SuperTopicCheckinResult(
            success = false,
            alreadyChecked = false,
            message = detailMsg.ifBlank { "签到失败" },
        )
    }
}

/**
 * 判读桌面超话扩展接口（`ajax_proxy/chaohua/page/extend`）里今日是否已签：
 * `is_sign`/`sign_status` 为 1，或签到按钮文案已是已签态。预热重试用它消化
 * 「通道报验证、其实已经签上」的误判，避免多弹一次验证页。
 */
fun parseSuperTopicExtendSigned(root: JSONObject): Boolean =
    root.optInt("is_sign", -1) == 1 ||
        root.optInt("sign_status", -1) == 1 ||
        isSuperTopicSignedText(root.str("sign_btn_text"))

// 一次 extend 探活拿到的状态：checkedIn / followed 为 null 表示响应里
// 没给这个字段（未知），与明确的 false 分开，store 据此决定记不记。
data class SuperTopicExtendState(
    val containerId: String,
    val checkedIn: Boolean? = null,
    val followed: Boolean? = null,
)

// 解析桌面 extend（ajax_proxy/chaohua/page/extend）的签到与关注状态：
// 优先读 is_checked / is_followed 布尔字段，缺了再看签到 / 关注按钮文案。
// 字段可能平铺在根上，也可能包在 data 里，两处都看。
fun parseSuperTopicExtendState(root: JSONObject, containerId: String): SuperTopicExtendState {
    val data = root.optJSONObject("data")
    fun bool(key: String): Boolean? = root.boolOrNull(key) ?: data?.boolOrNull(key)
    fun text(key: String): String =
        root.str(key).ifBlank { data?.str(key).orEmpty() }.trim()
    val signText = text("sign_btn_text")
    val checkedIn = bool("is_checked")
        ?: bool("is_sign")
        ?: bool("sign_status")
        ?: when {
            isSuperTopicSignedText(signText) -> true
            signText.contains("签到") -> false
            else -> null
        }
    val followText = text("follow_btn_text")
    val followed = bool("is_followed")
        ?: bool("following")
        ?: when (followText) {
            "已关注" -> true
            "关注", "+关注", "加关注" -> false
            else -> null
        }
    return SuperTopicExtendState(
        containerId = canonicalSuperTopicId(containerId)
            ?: containerId.trim().lowercase(),
        checkedIn = checkedIn,
        followed = followed,
    )
}

data class SuperTopicFollowResult(
    val ok: Boolean,
    val authExpired: Boolean = false,
    val message: String = "",
)

// 解析桌面关注 / 取关超话（ajax_proxy/chaohua/page/follow 与 unfollow）
// 的响应信封，判读照 INF：100003 是登录失效；关注成功码 100000 且
// follow_btn_text 不是已关注时其实没关上（多半撞关注上限）；取关成功
// 码 10000 或 100000。无 code 但 ok=1 的形状也认成功。
fun parseSuperTopicFollowResult(root: JSONObject, follow: Boolean): SuperTopicFollowResult {
    val code = root.opt("code")?.toString()?.trim()?.takeIf { it != "null" }.orEmpty()
    val msg = root.str("msg").ifBlank { root.str("message") }.trim()
    if (code == "100003" || root.optInt("ok", 1) == -100 || msg == "请先登录") {
        return SuperTopicFollowResult(
            ok = false,
            authExpired = true,
            message = msg.ifBlank { "请先登录" },
        )
    }
    val codeOk = if (follow) {
        code == "100000"
    } else {
        code == "10000" || code == "100000"
    } || (code.isBlank() && root.optInt("ok", 0) == 1)
    if (!codeOk) {
        return SuperTopicFollowResult(
            ok = false,
            message = msg.ifBlank { if (follow) "关注失败" else "取消关注失败" },
        )
    }
    if (follow) {
        val followText = root.str("follow_btn_text")
            .ifBlank { root.optJSONObject("data")?.str("follow_btn_text").orEmpty() }
            .trim()
        if (followText.isNotBlank() && followText != "已关注") {
            return SuperTopicFollowResult(ok = false, message = msg.ifBlank { "关注失败" })
        }
    }
    return SuperTopicFollowResult(ok = true)
}

/**
 * 从超话页（客户端 `page` 容器）响应里提取签到按钮的 `request_url`：服务端现下发的
 * 链接带新鲜参数，预热重试优先用它，而不是本地拼的固定地址。找不到时返回 null。
 */
fun extractSuperTopicCheckinRequestUrl(root: JSONObject): String? {
    val pageInfo = root.optJSONObject("pageInfo") ?: return null
    fun findInButtons(arr: JSONArray?): String? {
        if (arr == null) return null
        for (i in 0 until arr.length()) {
            val btn = arr.optJSONObject(i) ?: continue
            val params = btn.optJSONObject("params")
            val candidates = listOf(
                params?.str("request_url").orEmpty(),
                btn.str("request_url"),
                btn.str("scheme"),
            )
            val matched = candidates.firstOrNull { url ->
                url.contains("checkin", ignoreCase = true) &&
                    (url.startsWith("http://") || url.startsWith("https://"))
            }
            if (!matched.isNullOrBlank()) return matched
        }
        return null
    }
    return findInButtons(pageInfo.optJSONArray("buttons"))
        ?: findInButtons(pageInfo.optJSONArray("toolbar_menus"))
}

private val superTopicContainer = Regex("100808[0-9a-fA-F]{32}")
private val superTopicCount = Regex("(阅读|帖子|粉丝)([0-9]+(?:\\.[0-9]+)?[万亿千]?\\+?)(?=阅读|帖子|粉丝|$)")
private val superTopicVideoMid = Regex("(?:mid=|status/)([0-9]+)")

private fun normalizedSuperTopicId(value: String): String? =
    value.removeSuffix("_-_feed").takeIf { superTopicContainer.matches(it) }?.lowercase()

fun defaultSuperTopicTabs(baseContainerId: String): List<SuperTopicTab> {
    val id = normalizedSuperTopicId(baseContainerId.trim()) ?: baseContainerId.trim().lowercase()
    return listOf(
        SuperTopicTab("feed", "最新评论", "${id}_-_feed", SuperTopicTabKind.Feed),
        SuperTopicTab("sort_time", "最新发帖", "${id}_-_sort_time", SuperTopicTabKind.SortTime),
        SuperTopicTab("recommend", "热门", "${id}_-_recommend", SuperTopicTabKind.Recommend),
        SuperTopicTab("soul", "精华", "${id}_-_soul", SuperTopicTabKind.Soul),
    )
}

internal fun superTopicTabKind(containerId: String, channelId: String = ""): SuperTopicTabKind {
    val lower = containerId.lowercase()
    return when {
        lower.endsWith("_-_feed") || channelId == "feed" -> SuperTopicTabKind.Feed
        lower.endsWith("_-_sort_time") -> SuperTopicTabKind.SortTime
        lower.endsWith("_-_recommend") -> SuperTopicTabKind.Recommend
        lower.endsWith("_-_soul") -> SuperTopicTabKind.Soul
        lower.endsWith("_-_official") || channelId == "official" -> SuperTopicTabKind.Official
        lower.endsWith("_-_album") || channelId == "album" -> SuperTopicTabKind.Album
        lower.endsWith("_-_video") || channelId == "video" -> SuperTopicTabKind.Video
        lower.endsWith("_-_detail") || channelId == "detail" -> SuperTopicTabKind.Detail
        else -> SuperTopicTabKind.Tag
    }
}

/** Resolve only known supertopic links. Ordinary topic/search links keep their existing route. */
fun superTopicId(raw: String): String? {
    val value = raw.trim()
    if (superTopicContainer.matches(value)) return value.lowercase()
    val uriInput = if (value.startsWith("//")) "https:$value" else value
    val uri = runCatching { URI(uriInput) }.getOrNull() ?: return null
    if (uri.rawUserInfo != null || uri.port != -1) return null
    val scheme = uri.scheme?.lowercase() ?: return null
    val host = uri.host?.lowercase() ?: return null
    val path = uri.rawPath.orEmpty()
    val isWeiboPageHost = host == "weibo.com" || host == "www.weibo.com" || host == "m.weibo.cn" || host == "weibo.cn"
    val desktopId = if ((scheme == "https" || scheme == "http") && isWeiboPageHost) {
        when {
            path.startsWith("/page/") -> normalizedSuperTopicId(path.removePrefix("/page/")) ?: return null
            path.startsWith("/p/") && path != "/p/index" -> {
                val tail = path.removePrefix("/p/")
                val idSeg = tail.substringBefore('/')
                val rest = tail.substringAfter('/', "").trimEnd('/')
                if (rest.isNotEmpty() && rest != "super_index" && rest != "home") return null
                normalizedSuperTopicId(idSeg) ?: return null
            }
            else -> null
        }
    } else null
    when (scheme) {
        "https", "http" -> {
            if (uri.rawFragment != null) return null
            if (desktopId == null && (!isWeiboPageHost || path != "/p/index")) return null
        }
        "sinaweibo" -> {
            if (host != "pageinfo" || path.isNotEmpty() || uri.rawFragment != null) return null
        }
        "intent" -> {
            if (host != "pageinfo" || path.isNotEmpty()) return null
            val parts = uri.rawFragment?.split(';') ?: return null
            if (parts.firstOrNull() != "Intent" || parts.lastOrNull() != "end" ||
                parts.count { it == "scheme=sinaweibo" } != 1 ||
                parts.any { it.startsWith("scheme=") && it != "scheme=sinaweibo" }
            ) return null
        }
        else -> return null
    }
    val params = runCatching {
        uri.rawQuery.orEmpty().split('&').map { part ->
            val pair = part.split('=', limit = 2)
            URLDecoder.decode(pair[0], "UTF-8") to
                URLDecoder.decode(pair.getOrElse(1) { "" }, "UTF-8")
        }
    }.getOrNull() ?: return null
    val ids = params.filter { it.first == "containerid" || (scheme == "sinaweibo" && it.first == "pageid") }
    if (desktopId != null) {
        if (ids.size > 1) return null
        if (ids.isNotEmpty() && normalizedSuperTopicId(ids.single().second) != desktopId) return null
        return desktopId
    }
    if (ids.size != 1) return null
    return normalizedSuperTopicId(ids.single().second)
}

/** pageInfo identity is mandatory, including on an empty or final page. */
fun parseSuperTopic(root: JSONObject, expectedContainerId: String): SuperTopicPage =
    parseSuperTopicInternal(root, expectedContainerId, tabContainerId = null, currentPage = 1)

/** Parses any supertopic channel/sub-tab (`_-_feed`, `_-_sort_time`, `_-_recommend`, `_-_soul`, `_-_official`, `_-_album`, `_-_video`, tag channels). */
fun parseSuperTopicTab(
    root: JSONObject,
    expectedContainerId: String,
    tabContainerId: String,
    currentPage: Int = 1,
): SuperTopicPage =
    parseSuperTopicInternal(root, expectedContainerId, tabContainerId = tabContainerId, currentPage = currentPage)

/** 容器端 `api.weibo.cn/2/page` 直接返回 `{pageInfo, cards, ...}`，包成同一结构复用解析。 */
fun parseContainerSuperTopic(
    root: JSONObject,
    expectedContainerId: String,
    tabContainerId: String,
    currentPage: Int = 1,
): SuperTopicPage {
    val wrapped = JSONObject().put("ok", 1).put("data", root)
    return if (tabContainerId.equals("${normalizedSuperTopicId(expectedContainerId)}_-_feed", ignoreCase = true)) {
        parseSuperTopic(wrapped, expectedContainerId)
    } else {
        parseSuperTopicTab(wrapped, expectedContainerId, tabContainerId, currentPage)
    }
}

private fun parseSuperTopicInternal(
    root: JSONObject,
    expectedContainerId: String,
    tabContainerId: String?,
    currentPage: Int,
): SuperTopicPage {
    val expected = normalizedSuperTopicId(expectedContainerId)
        ?: throw ApiException("无效的超话地址")
    if (root.optInt("ok", 0) == -100) throw ApiException("超话需要登录后查看", "-100")
    if (root.optInt("ok", 0) != 1) throw ApiException("超话加载失败")
    val data = root.optJSONObject("data") ?: throw ApiException("超话数据缺失")
    val page = data.optJSONObject("pageInfo") ?: throw ApiException("超话信息缺失")
    val actualCid = page.str("containerid").trim().lowercase()
    val validIdentity = if (tabContainerId == null) {
        normalizedSuperTopicId(actualCid) == expected
    } else {
        val expectedTab = tabContainerId.trim().lowercase()
        actualCid == expectedTab ||
            (expectedTab == "${expected}_-_feed" && actualCid == expected) ||
            actualCid.startsWith("${expected}_-_") ||
            actualCid.startsWith("${expected}__")
    }
    if (!validIdentity) throw ApiException("超话身份校验失败")
    val title = page.str("page_title").trim()
    if (title.isBlank()) throw ApiException("超话名称缺失")
    val items = LinkedHashMap<String, Status>()
    collectSuperTopicCards(data.optJSONArray("cards"), items)
    val rawSince = page.str("since_id").trim()
    val cursor = if (tabContainerId == null) {
        // Read as a string directly. These numeric cursors exceed Int and must never pass through Double.
        rawSince.takeIf { it.matches(Regex("[0-9]+")) && it.any { digit -> digit != '0' } }
    } else {
        resolveSuperTopicTabCursor(rawSince, tabContainerId, items.size, currentPage)
    }
    val counts = LinkedHashMap<String, String>()
    val descriptions = page.optJSONArray("desc_more")
    if (descriptions != null) {
        for (i in 0 until descriptions.length()) {
            val text = (descriptions.opt(i) as? String)?.replace(Regex("[\\s\u3000]+"), "") ?: continue
            for (match in superTopicCount.findAll(text)) {
                counts.putIfAbsent(match.groupValues[1], match.groupValues[2])
            }
        }
    }
    val tabs = extractSuperTopicTabs(data, page, expected)
    return SuperTopicPage(
        info = SuperTopicInfo(
            containerId = expected,
            title = title,
            description = page.str("desc"),
            avatar = page.str("portrait_hd").ifBlank { page.str("portrait") },
            readCount = counts["阅读"].orEmpty(),
            postCount = counts["帖子"] ?: page.str("total").takeIf { it.matches(Regex("[0-9]+")) }.orEmpty(),
            fanCount = counts["粉丝"].orEmpty(),
        ),
        items = items.values.toList(),
        nextCursor = cursor,
        tabs = tabs,
    )
}

private fun resolveSuperTopicTabCursor(
    rawSince: String,
    tabContainerId: String,
    itemCount: Int,
    currentPage: Int,
): String? {
    if (itemCount <= 0) return null
    if (rawSince.isBlank() || rawSince.equals("null", ignoreCase = true) || rawSince.startsWith("-")) return null
    if (rawSince.all { it == '0' }) return null
    if (tabContainerId.lowercase().endsWith("_-_recommend") && rawSince == "1") {
        return "page:${currentPage + 1}"
    }
    return rawSince
}

internal fun extractSuperTopicTabs(
    data: JSONObject,
    page: JSONObject,
    expectedContainerId: String,
): List<SuperTopicTab> {
    val result = LinkedHashMap<String, SuperTopicTab>()
    fun addTab(id: String, name: String, containerId: String) {
        val label = name.trim()
        val cid = containerId.trim()
        val lower = cid.lowercase()
        if (label.isBlank() || cid.isBlank()) return
        if (!lower.startsWith(expectedContainerId)) return
        result.putIfAbsent(
            lower,
            SuperTopicTab(
                id = id.ifBlank { cid },
                label = label,
                containerId = cid,
                kind = superTopicTabKind(lower, id),
            ),
        )
    }

    val cards = data.optJSONArray("cards")
    if (cards != null) {
        for (i in 0 until cards.length()) {
            val card = cards.optJSONObject(i) ?: continue
            val group = card.optJSONArray("card_group") ?: continue
            for (j in 0 until group.length()) {
                val sub = group.optJSONObject(j) ?: continue
                if (sub.str("itemid") != "page_feed_child_tab" && sub.str("card_type") != "121") continue
                val filters = sub.optJSONArray("filter_group") ?: continue
                for (k in 0 until filters.length()) {
                    val f = filters.optJSONObject(k) ?: continue
                    val cid = f.str("containerid")
                    addTab(cid.substringAfter("_-_", "feed"), f.str("name"), cid)
                }
            }
        }
    }

    if (result.isEmpty()) {
        for (tab in defaultSuperTopicTabs(expectedContainerId)) {
            result.putIfAbsent(tab.containerId.lowercase(), tab)
        }
    }

    val headCards = page.optJSONArray("cardlist_head_cards")
    if (headCards != null) {
        for (i in 0 until headCards.length()) {
            val hc = headCards.optJSONObject(i) ?: continue
            val channels = hc.optJSONArray("channel_list") ?: continue
            for (j in 0 until channels.length()) {
                val ch = channels.optJSONObject(j) ?: continue
                val chId = ch.str("id")
                val cid = ch.str("containerid")
                if (chId == "feed" || cid.lowercase() == "${expectedContainerId}_-_feed") continue
                addTab(chId, ch.str("name"), cid)
            }
        }
    }
    return result.values.toList()
}

private fun collectSuperTopicCards(cards: JSONArray?, items: MutableMap<String, Status>) {
    if (cards == null) return
    for (i in 0 until cards.length()) {
        val card = cards.optJSONObject(i) ?: continue
        card.optJSONObject("mblog")?.takeUnless { it.isPromotedStatus() }
            ?.let { Status.from(it)?.let { status -> items.putIfAbsent(status.id, status) } }
        val cardType = card.str("card_type")
        if (cardType == "47") {
            val pics = card.optJSONArray("pics")
            if (pics != null) {
                for (p in 0 until pics.length()) {
                    val picObj = pics.optJSONObject(p) ?: continue
                    picObj.optJSONObject("mblog")?.takeUnless { it.isPromotedStatus() }
                        ?.let { Status.from(it)?.let { status -> items.putIfAbsent(status.id, status) } }
                }
            }
        } else if (cardType == "52") {
            val videoItems = card.optJSONArray("items")
            if (videoItems != null) {
                for (v in 0 until videoItems.length()) {
                    val item = videoItems.optJSONObject(v) ?: continue
                    superTopicVideoStatus(item)?.let { items.putIfAbsent(it.id, it) }
                }
            }
        } else {
            superTopicWboxCardStatus(card)?.let { items.putIfAbsent(it.id, it) }
        }
        collectSuperTopicCards(card.optJSONArray("card_group"), items)
    }
}

private fun superTopicWboxCardStatus(card: JSONObject): Status? {
    val scheme = card.str("scheme").trim()
    if (!com.mibo.app.ui.isWeiboWboxLink(scheme)) return null
    val pic = normalizeWeiboMediaUrl(
        card.str("pic")
            .ifBlank { card.str("item_pic") }
            .ifBlank { card.optJSONObject("page_pic")?.str("url").orEmpty() },
    )
    if (pic.isBlank() || isGenericCardIcon(pic)) return null
    val title = card.str("title_sub")
        .ifBlank { card.str("title") }
        .ifBlank { card.str("item_title") }
        .ifBlank { card.str("desc1") }
        .ifBlank { "超话卡片" }
        .trim()
    val subtitle = card.str("desc1")
        .ifBlank { card.str("desc") }
        .takeIf { it.isNotBlank() && it != title }
        .orEmpty()
    val itemId = card.str("itemid").ifBlank { scheme.hashCode().toUInt().toString() }
    val id = "st_card_$itemId"
    return Status(
        id = id,
        mid = id,
        textHtml = title,
        createdAt = "",
        source = "超话卡片",
        user = null,
        bigPic = BigPicInfo(
            url = pic,
            scheme = scheme,
            title = title,
            subtitle = subtitle,
        ),
    )
}

private fun superTopicVideoStatus(item: JSONObject): Status? {
    val rawScheme = item.str("scheme").ifBlank { item.str("pic_scheme") }
    val decodedScheme = runCatching { URLDecoder.decode(rawScheme, "UTF-8") }.getOrDefault(rawScheme)
    val mid = superTopicVideoMid.find(decodedScheme)?.groupValues?.getOrNull(1).orEmpty()
    if (mid.isBlank()) return null
    val title = item.str("title").ifBlank { "超话视频" }
    val author = item.str("desc1").ifBlank { "超话视频" }
    val pic = item.str("pic")
    val duration = item.optDouble("video_duration", 0.0)
    val durationLabel = if (duration > 0.0) {
        val sec = duration.toInt()
        String.format("%02d:%02d", sec / 60, sec % 60)
    } else ""
    return Status(
        id = mid,
        mid = mid,
        textHtml = title,
        createdAt = durationLabel,
        source = "超话视频",
        user = User(id = "", name = author, avatar = ""),
        pics = if (pic.isNotBlank()) listOf(Pic(thumb = pic, large = pic)) else emptyList(),
    )
}

/** Comprehensive search may contain native supertopic cards alongside ordinary search results. */
fun parseSuperTopicSearch(root: JSONObject?): List<TopicItem> {
    if (root?.optInt("ok", 0) == -100) throw ApiException("超话需要登录后查看", "-100")
    // 客户端通道的 searchIndex 把结果包成 {"data": ...}、没有 ok 字段，缺失不能判失败。
    if (root == null || (root.has("ok") && root.optInt("ok", 0) != 1)) return emptyList()
    val topics = LinkedHashMap<String, TopicItem>()
    collectSuperTopicSearchCards(root.optJSONObject("data")?.optJSONArray("cards"), topics)
    return topics.values.toList()
}

private fun collectSuperTopicSearchCards(cards: JSONArray?, topics: MutableMap<String, TopicItem>) {
    if (cards == null) return
    for (i in 0 until cards.length()) {
        val card = cards.optJSONObject(i) ?: continue
        if (card.has("mblog")) continue
        val scheme = card.opt("scheme") as? String ?: ""
        val containerId = superTopicId(card.opt("containerid") as? String ?: "") ?: superTopicId(scheme)
        val title = stripHtml(card.opt("title_sub") as? String).trim('#', ' ', '\u00a0')
            .ifBlank { stripHtml(card.opt("title") as? String).trim('#', ' ', '\u00a0') }
            .ifBlank { stripHtml(card.opt("item_title") as? String).trim('#', ' ', '\u00a0') }
        if (containerId != null && title.isNotBlank()) {
            val pic = normalizeWeiboMediaUrl(card.opt("pic") as? String ?: "")
                .takeUnless { isGenericCardIcon(it) }
                .orEmpty()
            topics.putIfAbsent(
                containerId,
                TopicItem(
                    title = title,
                    desc1 = (card.opt("desc1") as? String).orEmpty()
                        .ifBlank { card.opt("item_desc") as? String ?: "" },
                    desc2 = card.opt("desc2") as? String ?: "",
                    scheme = scheme,
                    containerId = containerId,
                    pic = pic,
                ),
            )
        }
        collectSuperTopicSearchCards(card.optJSONArray("card_group"), topics)
        collectSuperTopicSearchCards(card.optJSONArray("group"), topics)
    }
}

/**
 * 解析桌面端超话页（`weibo.com/ajax_proxy/chaohua/page`）的响应。
 *
 * 供 `LOGIN_TYPE_CLIENT` 下读取超话首页与切换频道使用，保持与 [parseSuperTopic] 一致的输出结构。
 */
fun parseDesktopSuperTopic(
    root: JSONObject,
    expectedContainerId: String,
    tabContainerId: String? = null,
): SuperTopicPage {
    val expected = normalizedSuperTopicId(expectedContainerId)
        ?: throw ApiException("无效的超话地址")
    val headerData = root.optJSONObject("header")?.optJSONObject("data")
    val itemsArr = root.optJSONArray("items")
    if (headerData == null && itemsArr == null) {
        val code = root.int("code")
        val msg = root.str("msg").ifBlank { "超话加载失败" }
        if (code == -100) throw ApiException("超话需要登录后查看", "-100")
        throw ApiException(msg)
    }
    val oid = headerData?.str("oid").orEmpty()
    if (oid.isNotBlank()) {
        val actualId = normalizedSuperTopicId(oid.removePrefix("1022:"))
        if (actualId != null && actualId != expected) {
            throw ApiException("超话身份校验失败")
        }
    }
    val title = headerData?.str("nick").orEmpty()
        .ifBlank { headerData?.str("page_title").orEmpty() }
        .ifBlank { if (tabContainerId != null) "超话" else "" }
        .trim()
    if (title.isBlank()) throw ApiException("超话名称缺失")

    var description = headerData?.str("desc").orEmpty()
    if (description.isBlank()) {
        val descList = headerData?.optJSONArray("desc_list")
        if (descList != null) {
            for (i in 0 until descList.length()) {
                val entry = descList.optJSONObject(i) ?: continue
                val text = entry.str("text")
                if (text.startsWith("简介：")) {
                    description = text.removePrefix("简介：").trim()
                    break
                }
            }
        }
    }

    var postCount = ""
    var fanCount = ""
    val descMore = headerData?.optJSONArray("desc_more")
    if (descMore != null) {
        for (i in 0 until descMore.length()) {
            val entry = descMore.optJSONObject(i) ?: continue
            val label = entry.str("desc").trim()
            val num = entry.str("desc_num").trim()
            if (num.isBlank() || label.isBlank()) continue
            when {
                label.contains("帖") -> if (postCount.isBlank()) postCount = num
                else -> if (fanCount.isBlank()) fanCount = num
            }
        }
    }

    val statuses = LinkedHashMap<String, Status>()
    collectDesktopChaohuaItems(itemsArr, statuses)

    val tabs = LinkedHashMap<String, SuperTopicTab>()
    val channels = root.optJSONObject("channelInfo")?.optJSONArray("channels")
    if (channels != null) {
        for (i in 0 until channels.length()) {
            val ch = channels.optJSONObject(i) ?: continue
            val flowId = ch.str("flowId").trim()
            val label = ch.str("title").trim()
            val chId = ch.str("channelId").trim()
            if (flowId.isBlank() || label.isBlank()) continue
            val lower = flowId.lowercase()
            if (!lower.startsWith(expected)) continue
            tabs.putIfAbsent(
                lower,
                SuperTopicTab(
                    id = chId.ifBlank { flowId },
                    label = label,
                    containerId = flowId,
                    kind = superTopicTabKind(lower, chId),
                ),
            )
        }
    }
    if (tabs.isEmpty()) {
        for (tab in defaultSuperTopicTabs(expected)) {
            tabs.putIfAbsent(tab.containerId.lowercase(), tab)
        }
    }

    val moreParams = root.optJSONObject("moreInfo")?.optJSONObject("params")
    val nextCursor = if (statuses.isNotEmpty() && moreParams != null && moreParams.length() > 0) {
        "ch:$moreParams"
    } else {
        null
    }

    return SuperTopicPage(
        info = SuperTopicInfo(
            containerId = expected,
            title = title,
            description = description,
            avatar = headerData?.str("portrait_hd").orEmpty().ifBlank { headerData?.str("portrait").orEmpty() },
            readCount = "",
            postCount = postCount,
            fanCount = fanCount,
        ),
        items = statuses.values.toList(),
        nextCursor = nextCursor,
        tabs = tabs.values.toList(),
    )
}

private fun collectDesktopChaohuaItems(arr: JSONArray?, out: MutableMap<String, Status>) {
    if (arr == null) return
    for (i in 0 until arr.length()) {
        val node = arr.optJSONObject(i) ?: continue
        if (node.str("category") == "feed") {
            node.optJSONObject("data")?.takeUnless { it.isPromotedStatus() }?.let { data ->
                Status.from(data)?.let { out.putIfAbsent(it.id, it) }
            }
        }
        collectDesktopChaohuaItems(node.optJSONArray("items"), out)
    }
}
