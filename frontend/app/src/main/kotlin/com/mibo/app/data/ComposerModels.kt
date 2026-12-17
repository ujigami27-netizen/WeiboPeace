package com.mibo.app.data

import org.json.JSONObject

sealed interface WeiboVisibility {
    val code: Int
    val label: String
    val summary: String
    val listId: String? get() = null

    data object Public : WeiboVisibility {
        override val code: Int = 0
        override val label: String = "公开"
        override val summary: String = "所有人可见"
    }

    data object Fans : WeiboVisibility {
        override val code: Int = 10
        override val label: String = "仅粉丝"
        override val summary: String = "仅关注你的粉丝可见"
    }

    data object Circle : WeiboVisibility {
        override val code: Int = 6
        override val label: String = "好友圈"
        override val summary: String = "仅互关好友可见"
    }

    data object CloseFriends : WeiboVisibility {
        override val code: Int = 2
        override val label: String = "密友"
        override val summary: String = "仅密友可见"
    }

    data class Group(
        override val listId: String,
        val groupName: String = "",
    ) : WeiboVisibility {
        override val code: Int = 3
        override val label: String = if (groupName.isNotBlank()) groupName else "指定分组"
        override val summary: String = "仅该关注分组内的好友可见"
    }

    data object Self : WeiboVisibility {
        override val code: Int = 1
        override val label: String = "私密"
        override val summary: String = "仅自己可见"
    }

    companion object {
        // 必须是计算属性、不能是初始化求值的 val：val 会在 companion 的 <clinit> 里
        // 把五个 data object 的 INSTANCE 引用一次性冻结进列表，类初始化时序异常时
        // 会冻进一个 null，且冻结后整个进程内不变——可见范围对话框每次打开都对
        // 这个 null 读 label 而闪退（2026-12-08 #314/#316 两轮堆栈定案）。
        // 改成每次访问现取单例：对话框打开时五个类早已初始化完毕，不可能拿到 null。
        val entries: List<WeiboVisibility>
            get() = listOf(Public, Fans, Circle, CloseFriends, Self)

        // 事后修改可见范围（modifyVisible）能改到的四档，与 entries 同为计算属性现取单例。
        // 密友与指定分组在该接口没有对应码（见 modifyVisibleCode），不进这个列表。
        val modifyEntries: List<WeiboVisibility>
            get() = listOf(Public, Fans, Circle, Self)

        // 接口回的 visible.type 换回发帖口径的选项；认不出的类型按公开处理。
        fun fromVisibleType(type: Int?, listId: String = ""): WeiboVisibility = when (type) {
            Fans.code -> Fans
            Circle.code -> Circle
            CloseFriends.code -> CloseFriends
            3 -> Group(listId = listId)
            Self.code -> Self
            else -> Public
        }
    }
}

// 事后修改可见范围接口 `statuses/modifyVisible` 的 visible 码。
// 这套码与发帖的 visible.type 不是同一张表：好友圈发帖是 6、事后改是 2；
// 密友（发帖 2）与指定分组（发帖 3）在这张表里没有位置，返回 null 表示改不了，
// 调用方不要拿发帖码硬凑——把密友的 2 发过去会被服务端当成好友圈。
val WeiboVisibility.modifyVisibleCode: String?
    get() = when (this) {
        WeiboVisibility.Public -> "0"
        WeiboVisibility.Fans -> "10"
        WeiboVisibility.Circle -> "2"
        WeiboVisibility.Self -> "1"
        WeiboVisibility.CloseFriends, is WeiboVisibility.Group -> null
    }

data class TopicSuggestion(
    val title: String,
    val desc: String = "",
    val icon: String = "",
)

sealed interface ComposerTrigger {
    val replaceStart: Int
    val replaceEnd: Int
    val query: String

    data class Mention(
        override val replaceStart: Int,
        override val replaceEnd: Int,
        override val query: String,
    ) : ComposerTrigger

    data class Topic(
        override val replaceStart: Int,
        override val replaceEnd: Int,
        override val query: String,
        val hasClosingHash: Boolean,
    ) : ComposerTrigger
}

fun detectComposerTrigger(text: String, cursor: Int): ComposerTrigger? {
    val safeCursor = cursor.coerceIn(0, text.length)
    if (safeCursor == 0) return null

    var i = safeCursor - 1
    while (i >= 0) {
        val ch = text[i]
        if (ch == '@') {
            val query = text.substring(i + 1, safeCursor)
            if (query.length <= 30 && !query.any { it.isWhitespace() }) {
                return ComposerTrigger.Mention(
                    replaceStart = i,
                    replaceEnd = safeCursor,
                    query = query,
                )
            }
            break
        }
        if (ch.isWhitespace() || ch == '#' || ch == '[' || ch == ']') break
        if (safeCursor - i > 30) break
        i--
    }

    val lineStart = text.lastIndexOf('\n', safeCursor - 1).let { if (it < 0) 0 else it + 1 }
    var hashCountBefore = 0
    var lastHashIndex = -1
    for (pos in lineStart until safeCursor) {
        if (text[pos] == '#') {
            hashCountBefore++
            lastHashIndex = pos
        }
    }
    if (hashCountBefore % 2 == 1 && lastHashIndex >= 0) {
        val query = text.substring(lastHashIndex + 1, safeCursor)
        if (query.length <= 40 && !query.contains('@')) {
            val hasClosingHash = safeCursor < text.length && text[safeCursor] == '#'
            val replaceEnd = if (hasClosingHash) safeCursor + 1 else safeCursor
            return ComposerTrigger.Topic(
                replaceStart = lastHashIndex,
                replaceEnd = replaceEnd,
                query = query,
                hasClosingHash = hasClosingHash,
            )
        }
    }

    return null
}

fun applyComposerReplacement(
    text: String,
    trigger: ComposerTrigger,
    chosenValue: String,
): Pair<String, Int> {
    val start = trigger.replaceStart.coerceIn(0, text.length)
    val end = trigger.replaceEnd.coerceIn(start, text.length)
    val token = when (trigger) {
        is ComposerTrigger.Mention -> "@${chosenValue.trim().removePrefix("@")} "
        is ComposerTrigger.Topic -> "#${chosenValue.trim().trim('#')}# "
    }
    val next = buildString {
        append(text, 0, start)
        append(token)
        append(text, end, text.length)
    }
    return next to (start + token.length)
}

/**
 * 发布媒体互斥归一（官方口径：1 个视频或多张图片，不能同发）：本次新选了视频则
 * 清空图片；新选了图片则清掉视频；本次什么都没选则保持现状。
 * 返回 (图片列表, 视频)。
 */
fun <T> resolveMediaPick(
    images: List<T>,
    video: T?,
    newImages: List<T>,
    newVideo: T?,
): Pair<List<T>, T?> = when {
    newVideo != null -> emptyList<T>() to newVideo
    newImages.isNotEmpty() -> newImages to null
    else -> images to video
}

fun parseHotspotTopics(root: JSONObject?): List<TopicSuggestion> {
    if (root == null || root.optInt("ok", 0) != 1) return emptyList()
    val arr = root.optJSONArray("data") ?: return emptyList()
    val seen = HashSet<String>()
    val out = ArrayList<TopicSuggestion>(arr.length())
    for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val title = obj.optString("title", "").trim().trim('#')
            .ifBlank { obj.optString("content", "").trim().trim('#') }
        if (title.isBlank() || !seen.add(title)) continue
        val desc = obj.optString("description", "").trim()
            .ifBlank { obj.optString("category_name", "").trim() }
        val icon = obj.optString("image", "").trim()
            .ifBlank { obj.optString("icon", "").trim() }
        out.add(TopicSuggestion(title = title, desc = desc, icon = icon))
    }
    return out
}
