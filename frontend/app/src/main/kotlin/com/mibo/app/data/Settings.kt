package com.mibo.app.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray

enum class FeedTabItem(val key: String, val label: String, val tag: String) {
    None("none", "隐藏", "feed_tab_none"),
    Follow("follow", "关注", "feed_tab_follow"),
    Circle("circle", "好友", "feed_tab_circle"),
    Recommend("recommend", "推荐", "feed_tab_recommend"),
    Local("local", "本地关注", "feed_tab_local"),
    Original("original", "原创微博", "feed_tab_original"),
    Special("special", "特别关注", "feed_tab_special"),
    Secret("secret", "悄悄关注", "feed_tab_secret"),
    Favorites("favorites", "收藏", "feed_tab_favorites"),
    Nearby("nearby", "附近", "feed_tab_nearby"),

    /** 热搜榜：不是微博流，顶栏选中后整页换成热搜榜（榜单与搜索面板里的是同一份）。 */
    HotSearch("hotsearch", "热搜", "feed_tab_hotsearch"),

    /**
     * 自建的关注分组。分组本身是账号里的数据，页面上按分组逐个列出，选中哪个由
     * [FeedTabSelection.group] 决定；单独留下这一项只用来表示「分组」这一类。
     */
    Group("group", "关注分组", "feed_tab_group"),
    ;

    companion object {
        fun fromKey(key: String?, default: FeedTabItem): FeedTabItem {
            return entries.firstOrNull { it.key == key } ?: default
        }
    }
}

/** 视频画质档位：播放页选一次后固定，之后所有视频都按所选档位取流。 */
enum class VideoQuality(val key: String, val label: String) {
    NoWatermark("nowm", "无水印"),
    Original("orig", "原画"),
    ;

    companion object {
        fun fromKey(key: String?): VideoQuality = entries.firstOrNull { it.key == key } ?: Original
    }
}

/**
 * 首页某一栏看什么。内置流直接用 [item]；关注分组是 [item] 为 [FeedTabItem.Group]
 * 再加上具体那一组的 gid 与名字 —— 分组是账号里的数据，不能写进枚举。
 */
data class FeedTabSelection(
    val item: FeedTabItem,
    val group: FollowGroup? = null,
) {
    /** 分组跟着 gid 走：同一栏里换个分组就是换了一条流。 */
    val key: String
        get() = when {
            item != FeedTabItem.Group -> item.key
            group != null -> "group_${group.gid}"
            else -> FeedTabItem.Group.key
        }

    val label: String
        get() = when {
            item != FeedTabItem.Group -> item.label
            group != null -> group.title.ifBlank { FeedTabItem.Group.label }
            else -> FeedTabItem.Group.label
        }

    val isGroup: Boolean get() = item == FeedTabItem.Group && group != null
}

/**
 * 设置与顶栏「更多」菜单共用的一份选项：内置流在前，关注分组跟在后。
 *
 * 当前选中的分组即使这次没拉到（分组被删了、或者还没加载完）也留在列表里，
 * 否则那一栏会突然没有对应项、而且没法改回去。
 */
fun feedTabOptions(
    groups: List<FollowGroup>,
    allowNone: Boolean,
    current: FeedTabSelection? = null,
): List<FeedTabSelection> = buildList {
    if (allowNone) add(FeedTabSelection(FeedTabItem.None))
    FeedTabItem.entries
        .filter { it != FeedTabItem.None && it != FeedTabItem.Group }
        .forEach { add(FeedTabSelection(it)) }
    groups.forEach { add(FeedTabSelection(FeedTabItem.Group, it)) }
    current?.takeIf { it.isGroup && groups.none { group -> group.gid == it.group?.gid } }
        ?.let { add(it) }
}

/** 底栏定制页面的分组标签。 */
enum class BottomBarCategory(val label: String) {
    Core("核心与创作"),
    Discovery("常用与发现"),
    Library("我的内容库"),
    Tools("设置与工具"),
}

/**
 * 悬浮底栏可自由组合的栏位项目（COBO #53 移植，用户定横竖分开配置）：
 * 横栏（主胶囊）与竖栏（右下展开竖列）是两个独立列表，同一项可同时出现在两边。
 * 横栏 1~5 项、竖栏 0~8 项（刷新钮固定在竖列顶部，不占名额）；
 * 默认与旧版固定底栏一致：横 消息/微博/搜索，竖 发微博/我。
 */
enum class BottomBarItem(
    val key: String,
    val label: String,
    val category: BottomBarCategory,
    val description: String,
) {
    Messages("messages", "消息", BottomBarCategory.Core, "切换至消息与私信页面"),
    Feed("feed", "微博", BottomBarCategory.Core, "切换至首页微博信息流"),
    Search("search", "搜索", BottomBarCategory.Core, "展开首页微博与用户搜索"),
    Publish("publish", "发微博", BottomBarCategory.Core, "打开发布新微博编辑器"),
    Profile("profile", "我", BottomBarCategory.Core, "切换至「我」页面"),
    Notifications("notifications", "通知", BottomBarCategory.Discovery, "跳转 @我、评论与赞通知页"),
    Topic("topic", "超话", BottomBarCategory.Discovery, "跳转超话广场"),
    Nearby("nearby", "附近", BottomBarCategory.Discovery, "跳转附近微博"),
    Favorites("favorites", "收藏", BottomBarCategory.Library, "跳转微博与本地收藏"),
    History("history", "历史", BottomBarCategory.Library, "跳转最近浏览历史"),
    MyLikes("my_likes", "我赞过的", BottomBarCategory.Library, "跳转我赞过的微博列表"),
    Drafts("drafts", "草稿", BottomBarCategory.Library, "跳转未发送的微博草稿箱"),
    Accounts("accounts", "账号管理", BottomBarCategory.Tools, "跳转账号切换与管理页"),
    Settings("settings", "设置", BottomBarCategory.Tools, "跳转应用设置主页"),
    KeywordBlock("keyword_block", "屏蔽词", BottomBarCategory.Tools, "跳转屏蔽词设置"),
    About("about", "关于", BottomBarCategory.Tools, "跳转关于页面"),
    ;

    companion object {
        const val HorizontalMinCount: Int = 1
        const val HorizontalMaxCount: Int = 5
        const val VerticalMinCount: Int = 0
        const val VerticalMaxCount: Int = 8

        /** 与旧版固定底栏一致：横栏胶囊 消息/微博/搜索，竖栏 发微博/我。 */
        val DefaultHorizontal: List<BottomBarItem> = listOf(Messages, Feed, Search)
        val DefaultVertical: List<BottomBarItem> = listOf(Publish, Profile)

        fun fromKey(key: String?): BottomBarItem? =
            entries.firstOrNull { it.key == key }

        /** 去重、截到 [max] 项；不足 [min] 项时按 [defaults] 顺序补齐。 */
        fun normalize(
            items: List<BottomBarItem>,
            min: Int,
            max: Int,
            defaults: List<BottomBarItem>,
        ): List<BottomBarItem> = buildList(max) {
            items.forEach { item ->
                if (item !in this && size < max) add(item)
            }
            if (size < min) {
                defaults.forEach { item ->
                    if (item !in this && size < min) add(item)
                }
            }
        }

        fun normalizeHorizontal(items: List<BottomBarItem>): List<BottomBarItem> =
            normalize(items, HorizontalMinCount, HorizontalMaxCount, DefaultHorizontal)

        fun normalizeVertical(items: List<BottomBarItem>): List<BottomBarItem> =
            normalize(items, VerticalMinCount, VerticalMaxCount, DefaultVertical)

        /**
         * 解析持久化字符串。[raw] 为 null 表示从未设置，返回 [defaults]；
         * 空字符串是用户显式清空（竖栏允许 0 项），[min] 为 0 时返回空列表。
         */
        fun parse(
            raw: String?,
            min: Int,
            max: Int,
            defaults: List<BottomBarItem>,
        ): List<BottomBarItem> {
            if (raw == null) return defaults
            val parsed = raw.split(',').mapNotNull { fromKey(it.trim()) }
            if (parsed.isEmpty()) return if (min == 0) emptyList() else defaults
            return normalize(parsed, min, max, defaults)
        }

        fun parseHorizontal(raw: String?): List<BottomBarItem> =
            parse(raw, HorizontalMinCount, HorizontalMaxCount, DefaultHorizontal)

        fun parseVertical(raw: String?): List<BottomBarItem> =
            parse(raw, VerticalMinCount, VerticalMaxCount, DefaultVertical)

        fun encodeHorizontal(items: List<BottomBarItem>): String =
            normalizeHorizontal(items).joinToString(",") { it.key }

        fun encodeVertical(items: List<BottomBarItem>): String =
            normalizeVertical(items).joinToString(",") { it.key }

        fun summary(items: List<BottomBarItem>): String =
            if (items.isEmpty()) "无" else items.joinToString(" · ") { it.label }
    }
}

class Settings(context: Context) {
    private val sp = context.getSharedPreferences("app", Context.MODE_PRIVATE)

    private companion object {
        const val SearchHistoryLimit = 10

        /** 续看位置在 SharedPreferences 里的前缀，后面接流的 key（旧版不分账号）。 */
        const val ScrollKeyPrefix = "scroll_"

        /** 按账号区分的续看位置前缀，格式 `scroll_v2_<uid>_<key>`。 */
        const val ScopedScrollKeyPrefix = "scroll_v2_"

        /** 首页停在某个关注分组时 [feedTabKey] 里的标记，见 [FeedTabSelection.key]。 */
        const val GroupKeyMarker = "group_"
    }

    /** Recent queries, newest first. Backed by `search_history` as a JSON array. */
    val searchHistory = mutableStateListOf<String>().also { list ->
        list.addAll(parseSearchHistoryJson(sp.getString("search_history", null)))
    }

    // 0 = follow system, 1 = light, 2 = dark
    var darkMode by mutableIntStateOf(
        if (sp.contains("dark_mode")) sp.getInt("dark_mode", 0)
        else if (sp.contains("dark")) if (sp.getBoolean("dark", false)) 2 else 1 else 0
    )
        private set

    var fontScale by mutableFloatStateOf(sp.getFloat("font_scale", 1f).coerceIn(0.8f, 1.2f))
        private set

    // 莫奈风格：0 经典2021, 1 表现2025, 2 鲜艳, 3 保真, 4 内容, 5 中性, 6 单色, 7 彩虹, 8 果盘
    // 默认表现2025；已存 accent_mode 的老用户保持所选不变
    var accentMode by mutableIntStateOf(sp.getInt("accent_mode", 1).coerceIn(0, 8))
        private set

    /** 「我」页入口及一级设置选项图标配色样式。 */

    var mainTab by mutableIntStateOf(sp.getInt("main_tab", 0))
        private set

    // 0 = 好友圈, 1 = 关注, 2 = 推荐. New installs open on 关注; the v2 key stored 0 = 关注 and
    // 1 = 推荐, so its value shifts up by one when no v3 value exists yet.
    var feedTab by mutableIntStateOf(
        sp.getInt("feed_tab_v3", (sp.getInt("feed_tab_v2", 0) + 1).coerceIn(0, 2))
    )
        private set

    /** 自定义微博页左侧栏浏览内容（默认好友圈，可设为隐藏、内置流或某个关注分组）。 */
    var feedLeftTab by mutableStateOf(loadFeedSelection("feed_left", FeedTabItem.Circle, ""))
        private set

    /** 自定义微博页中间栏浏览内容（默认关注，不可设为隐藏）。 */
    var feedCenterTab by mutableStateOf(loadFeedSelection("feed_center", FeedTabItem.Follow, ""))
        private set

    /** 自定义微博页右侧栏浏览内容（默认推荐，可设为隐藏、内置流或某个关注分组）。 */
    var feedRightTab by mutableStateOf(loadFeedSelection("feed_right", FeedTabItem.Recommend, ""))
        private set

    /** 顶栏最左栏（五栏布局的第 1 格）：默认隐藏，不启用时顶栏与三栏时代完全一样。 */
    var feedFarLeftTab by mutableStateOf(loadFeedSelection("feed_far_left", FeedTabItem.None, ""))
        private set

    /** 顶栏最右栏（五栏布局的第 5 格）：默认隐藏，口径同最左栏。 */
    var feedFarRightTab by mutableStateOf(loadFeedSelection("feed_far_right", FeedTabItem.None, ""))
        private set

    /** 记录当前停留的微博页栏标识（例如 "left_circle", "follow", "right_recommend"）。 */
    var feedTabKey by mutableStateOf(sp.getString("feed_tab_key", "follow").orEmpty())
        private set

    /** 当前分栏选择归属的账号 uid；空串为未登录/旧版全局档。分栏（含关注分组）按账号存取。 */
    private var feedAccountUid: String = ""

    /**
     * 「本地关注」固定用这个账号的 cookie 取数；空串表示跟随当前登录账号。
     * 标记表本身与账号无关，这条只决定拿谁的身份去拉那批人的内容。
     */
    var localFollowUid by mutableStateOf(sp.getString("local_follow_uid", "").orEmpty())
        private set

    /** 用户在登录页选了「不登录，纯本地浏览」；有登录账号时以账号为准，这条不起作用。 */
    var localMode by mutableStateOf(sp.getBoolean("local_mode", false))
        private set

    /**
     * 附近看哪座城：默认跟着设备定位走；[nearbyCustom] 打开后固定看 [nearbyPlaceName]，
     * 坐标存在下面两项里。微博的同城流只认坐标，选城市也就是换一组坐标。
     */
    var nearbyCustom by mutableStateOf(sp.getBoolean("nearby_custom", false))
        private set

    var nearbyPlaceName by mutableStateOf(sp.getString("nearby_place_name", "").orEmpty())
        private set

    var nearbyPlaceLat by mutableFloatStateOf(sp.getFloat("nearby_place_lat", 0f))
        private set

    var nearbyPlaceLon by mutableFloatStateOf(sp.getFloat("nearby_place_lon", 0f))
        private set

    /** 启动时自动查更新，默认开。 */
    var autoCheckUpdate by mutableStateOf(sp.getBoolean("auto_check_update", true))
        private set

    /** 启动时检测更新（启动静默检查的触发开关，与自动检查更新同时打开才生效），默认开。 */
    var checkUpdateOnStartup by mutableStateOf(sp.getBoolean("check_update_on_startup", true))
        private set

    /** 接收预发布版本；关闭后更新检查只认正式版。默认开，和以前的更新行为一致。 */
    var acceptPrerelease by mutableStateOf(sp.getBoolean("accept_prerelease", true))
        private set

    /**
     * 顶栏与悬浮底栏透明度（0–1，滑杆越大越透，与名称一致）。此前存的是
     * 不透明度倍率 bar_glass_opacity（0–2.5，越大越不透，与名称相反），
     * 首次读取按 alpha = 0.42 × 倍率、透明度 = 1 − alpha 迁移，当前观感不变：
     * 旧默认 42%（alpha 约 0.176）迁移为透明度约 82%，旧 75% 迁移为约 69%。
     */
    var barGlassTransparency by mutableFloatStateOf(
        sp.getFloat(
            "bar_glass_transparency",
            (1f - 0.42f * sp.getFloat("bar_glass_opacity", 0.42f)).coerceIn(0f, 1f),
        )
    )
        private set

    /** 实际玻璃 alpha = 1 − 透明度，四处主题（液态/高透/Miuix/实色）共用。 */
    val barGlassAlpha: Float get() = (1f - barGlassTransparency).coerceIn(0f, 1f)

    /**
     * HDR 玻璃高光：窗口切 HDR 色彩模式，顶栏/底栏玻璃框的描边画到约 1.35 倍
     * SDR 白的亮度（克制档，不夸张）。默认开，设置里可关；关掉窗口回 SDR。
     */
    var hdrGlassHighlight by mutableStateOf(sp.getBoolean("hdr_glass_highlight", true))
        private set

    /** 高透：顶/底栏改走 HyperOS 系统柔光玻璃材质，非小米或失败回退 Miuix 玻璃。默认关，参数写死（克制档）。 */
    var systemGlassExperimental by mutableStateOf(sp.getBoolean("system_glass_experimental_v2", false))
        private set

    /** 液态玻璃：顶/底栏改走 Kyant backdrop 折射材质。新装默认开，与高透互斥。 */
    var liquidGlass by mutableStateOf(sp.getBoolean("liquid_glass", true))
        private set

    /**
     * 液态玻璃折射率（0.5–2.0，滑杆显示 50%–200%）：现标定下 100%（默认 1.0）
     * = 上一标定 60% 的折射强度 = 最初定版 30%，实际折射倍率 = 本值 × 0.3（见 LiquidGlass）。
     * v2 键存上一标定值，首次读到时 ×(100/60) 换算迁移到 v3 并钳到范围内，强度不突变；
     * 更旧的无后缀键先 ×2 到上一标定再同法换算。
     */
    var liquidGlassRefraction by mutableFloatStateOf(
        when {
            sp.contains("liquid_glass_refraction_v3") ->
                sp.getFloat("liquid_glass_refraction_v3", 1f)
            sp.contains("liquid_glass_refraction_v2") ->
                (sp.getFloat("liquid_glass_refraction_v2", 0.6f) * (100f / 60f)).also {
                    sp.edit().putFloat("liquid_glass_refraction_v3", it.coerceIn(0.5f, 2f)).apply()
                }
            sp.contains("liquid_glass_refraction") ->
                (sp.getFloat("liquid_glass_refraction", 0.3f) * 2f * (100f / 60f)).also {
                    sp.edit().putFloat("liquid_glass_refraction_v3", it.coerceIn(0.5f, 2f)).apply()
                }
            else -> 1f
        }.coerceIn(0.5f, 2f),
    )
        private set

    /** 主页状态栏模糊：首页顶栏材质只盖状态栏区域的模糊层开关。默认开（现观感），关时状态栏区域透明、胶囊玻璃不受影响。 */
    var homeStatusBarBlur by mutableStateOf(sp.getBoolean("home_status_bar_blur", true))
        private set

    /** 悬浮底栏整体偏移（dp）：x 正值右移、y 正值下移，范围 -32..32，默认 0（原位置）。 */
    var barOffsetX by mutableFloatStateOf(sp.getFloat("bar_offset_x", 0f))
        private set

    var barOffsetY by mutableFloatStateOf(sp.getFloat("bar_offset_y", 0f))
        private set

    /** 悬浮底栏大小比例：1 为原大小，范围 0.85..1.15，经缩放密度作用于底栏与展开三钮。 */
    var barScale by mutableFloatStateOf(sp.getFloat("bar_scale", 1f))
        private set

    /** 展开按钮自动关闭：开启后底栏三钮展开时，点任意其他地方就收起。默认关（展开后常驻）。 */
    var expandAutoClose by mutableStateOf(sp.getBoolean("expand_auto_close", false))
        private set

    /**
     * 底栏横竖两栏的初始值（横栏胶囊 / 竖栏展开列，各自独立）。
     * 旧版单列表键 `bottom_bar_order` 若还在，做一次迁移拆分：前 3 项进横栏、
     * 其余进竖栏，写新键并删旧键；新键已存在则直接读新键。
     */
    private val initialBottomBar: Pair<List<BottomBarItem>, List<BottomBarItem>> = run {
        val rawHorizontal = sp.getString("bottom_bar_horizontal", null)
        val rawVertical = sp.getString("bottom_bar_vertical", null)
        if (rawHorizontal != null || rawVertical != null) {
            BottomBarItem.parseHorizontal(rawHorizontal) to
                BottomBarItem.parseVertical(rawVertical)
        } else {
            val legacy = sp.getString("bottom_bar_order", null)
            if (legacy == null) {
                BottomBarItem.DefaultHorizontal to BottomBarItem.DefaultVertical
            } else {
                val parsed = legacy.split(',')
                    .mapNotNull { BottomBarItem.fromKey(it.trim()) }
                    .distinct()
                val horizontal = BottomBarItem.normalizeHorizontal(parsed.take(3))
                val vertical = BottomBarItem.normalizeVertical(parsed.drop(3))
                sp.edit()
                    .putString(
                        "bottom_bar_horizontal",
                        BottomBarItem.encodeHorizontal(horizontal),
                    )
                    .putString(
                        "bottom_bar_vertical",
                        BottomBarItem.encodeVertical(vertical),
                    )
                    .remove("bottom_bar_order")
                    .apply()
                horizontal to vertical
            }
        }
    }

    /** 底栏横栏（胶囊）栏位，1~5 项。 */
    var bottomBarHorizontal by mutableStateOf(initialBottomBar.first)
        private set

    /** 底栏竖栏（展开竖列）栏位，0~8 项；刷新钮固定在竖列顶部，不占名额。 */
    var bottomBarVertical by mutableStateOf(initialBottomBar.second)
        private set

    /** 滑动时隐藏顶栏和底栏：向下滑动浏览时自动收起两栏，向上滑动恢复。默认关。 */
    var hideBarsOnScroll by mutableStateOf(sp.getBoolean("hide_bars_on_scroll", true))
        private set


    /** 使用内置浏览器打开外部网页：开启后在应用内 WebView 打开，关闭后直接跳转系统浏览器。默认开。 */
    var inAppBrowser by mutableStateOf(sp.getBoolean("in_app_browser", true))
        private set

    /** 预测性返回手势：开启后返回手势跟手预览页面，关闭后按普通返回处理。默认开。 */
    var predictiveBack by mutableStateOf(sp.getBoolean("predictive_back", true))
        private set

    /** 实况图滑动自动播放：开启后进入或滑动到实况图时自动播放一次，结束后仅支持长按重播。默认开。 */
    var livePhotoAutoPlay by mutableStateOf(sp.getBoolean("live_photo_auto_play", true))
        private set

    /** 实况图声音播放：开启后播放实况图附带的视频声音，关闭时静音播放。默认开。 */
    var livePhotoSound by mutableStateOf(sp.getBoolean("live_photo_sound", true))
        private set

    /** 视频画质：播放页顶栏选一次后固定，解析与播放都按此档位取流。默认原画。 */
    var videoQuality by mutableStateOf(VideoQuality.fromKey(sp.getString("video_quality", null)))
        private set

    /** 前台监测新帖：应用在前台时每 20 秒检测一次关注流，有新微博时刷新按钮发光提醒。默认关。 */
    var monitorNewPosts by mutableStateOf(sp.getBoolean("monitor_new_posts", false))

    /** 逆序浏览：开启后首页时间线刷新不回顶，停在上次读到的位置，新微博按时间从旧到新接着读。默认关。 */
    var reverseBrowse by mutableStateOf(sp.getBoolean("reverse_browse", false))
        private set

    var likeConfirm by mutableStateOf(sp.getBoolean("like_confirm", true))
        private set

    var favoriteConfirm by mutableStateOf(sp.getBoolean("favorite_confirm", true))
        private set

    var superTopicAutoCheckin by mutableStateOf(sp.getBoolean("super_topic_auto_checkin", false))
        private set

    /** 搜索隐藏热搜：开启后搜索页只显示搜索框与搜索历史，热搜区不显示也不再请求热搜数据。默认关。 */
    var searchHideHotSearch by mutableStateOf(sp.getBoolean("search_hide_hot_search", false))
        private set

    /** 后台通知总开关：开启后前台服务定时轮询新的赞 / 评论 / @，有新的就发系统通知。默认关。 */
    var notifyEnabled by mutableStateOf(sp.getBoolean("notify_enabled", false))
        private set

    /** 后台通知轮询间隔（秒）：越短越及时也越耗电。默认 60 秒，范围 10..3600。 */
    var notifyIntervalSeconds by mutableStateOf(sp.getInt("notify_interval_seconds", 60))
        private set

    /** 上次检查更新的时间戳。 */
    var updateCheckedAt by mutableLongStateOf(sp.getLong("update_checked_at", 0L))
        private set

    fun applyMainTab(value: Int) {
        mainTab = value
        sp.edit().putInt("main_tab", value).apply()
    }

    fun applyVideoQuality(value: VideoQuality) {
        videoQuality = value
        sp.edit().putString("video_quality", value.key).apply()
    }

    /** Records a submitted query, newest first, keeping at most [SearchHistoryLimit] entries. */
    fun pushSearchHistory(keyword: String) {
        if (!pushSearchHistoryItem(searchHistory, keyword, SearchHistoryLimit)) return
        saveSearchHistory()
    }

    /** Removes a single entry from [searchHistory] and persists the change. */
    fun removeSearchHistory(keyword: String) {
        if (!removeSearchHistoryItem(searchHistory, keyword)) return
        saveSearchHistory()
    }

    fun clearSearchHistory() {
        searchHistory.clear()
        saveSearchHistory()
    }

    private fun saveSearchHistory() {
        sp.edit().putString("search_history", encodeSearchHistoryJson(searchHistory)).apply()
    }

    fun applyFeedTab(value: Int) {
        feedTab = value.coerceIn(0, 2)
        sp.edit().putInt("feed_tab_v3", feedTab).apply()
    }

    fun applyFeedLeftTab(selection: FeedTabSelection) {
        feedLeftTab = selection
        saveFeedSelection("feed_left", selection)
    }

    fun applyFeedCenterTab(selection: FeedTabSelection) {
        if (selection.item == FeedTabItem.None) return
        feedCenterTab = selection
        saveFeedSelection("feed_center", selection)
    }

    fun applyFeedRightTab(selection: FeedTabSelection) {
        feedRightTab = selection
        saveFeedSelection("feed_right", selection)
    }

    fun applyFeedFarLeftTab(selection: FeedTabSelection) {
        feedFarLeftTab = selection
        saveFeedSelection("feed_far_left", selection)
    }

    fun applyFeedFarRightTab(selection: FeedTabSelection) {
        feedFarRightTab = selection
        saveFeedSelection("feed_far_right", selection)
    }

    /**
     * 某个账号的首页栏上次停在哪儿：卡片下标与偏了几像素。按账号和流分开记，
     * 切换账号后各保持各自的阅读位置，不会互相带跑。
     */
    fun feedScroll(owner: String, key: String): Pair<Int, Int>? {
        val raw = sp.getString(scopedFeedScrollPrefKey(owner, key), null)
            ?: sp.getString(ScrollKeyPrefix + key, null)
            ?: return null
        val parts = raw.split(',')
        if (parts.size != 2) return null
        val index = parts[0].toIntOrNull() ?: return null
        val offset = parts[1].toIntOrNull() ?: return null
        return index.coerceAtLeast(0) to offset.coerceAtLeast(0)
    }

    fun applyFeedScroll(owner: String, key: String, index: Int, offset: Int) {
        val editor = sp.edit()
            .putString(
                scopedFeedScrollPrefKey(owner, key),
                "${index.coerceAtLeast(0)},${offset.coerceAtLeast(0)}",
            )
        val legacy = ScrollKeyPrefix + key
        if (sp.contains(legacy)) editor.remove(legacy)
        editor.apply()
    }

    /** 切号时只清旧版未按账号区分的滚动位置，避免串到新账号，保留各账号自己的位置。 */
    fun clearLegacyFeedScrolls() {
        val editor = sp.edit()
        sp.all.keys
            .filter { it.startsWith(ScrollKeyPrefix) && !it.startsWith(ScopedScrollKeyPrefix) }
            .forEach(editor::remove)
        editor.apply()
    }

    /** 退出登录时清掉所有账号的续看位置。 */
    fun clearFeedScrolls() {
        val editor = sp.edit()
        sp.all.keys.filter { it.startsWith(ScrollKeyPrefix) }.forEach(editor::remove)
        editor.apply()
    }

    /**
     * 切到 [uid] 账号的分栏选择：先把当前选择存回旧账号，再载入新账号自己存的那份，
     * 切回来原样恢复（此前切号直接把分组栏覆写成默认流，浏览设置就此丢失）。
     * 新账号从没存过时以旧版全局档为底：第一个账号认领全局档（含分组），
     * 之后其他账号只继承非分组项，分组退回各栏默认，免得串到别人的 gid。
     * uid 为空串（退出登录/纯本地）载入全局档且分组只在内存里退回默认，不覆写存档。
     */
    fun loadFeedSelectionsFor(uid: String) {
        if (uid == feedAccountUid) return
        if (feedAccountUid.isNotBlank()) saveAllFeedSelections(feedAccountUid)
        feedAccountUid = uid
        val claimLegacy = uid.isNotBlank() &&
            sp.getString("feed_scoped_owner", null).isNullOrBlank()
        if (claimLegacy) sp.edit().putString("feed_scoped_owner", uid).apply()
        feedFarLeftTab = loadScopedFeedSelection("feed_far_left", FeedTabItem.None, uid, claimLegacy)
        feedLeftTab = loadScopedFeedSelection("feed_left", FeedTabItem.Circle, uid, claimLegacy)
        feedCenterTab = loadScopedFeedSelection("feed_center", FeedTabItem.Follow, uid, claimLegacy)
        feedRightTab = loadScopedFeedSelection("feed_right", FeedTabItem.Recommend, uid, claimLegacy)
        feedFarRightTab = loadScopedFeedSelection("feed_far_right", FeedTabItem.None, uid, claimLegacy)
        if (feedCenterTab.item == FeedTabItem.None) {
            feedCenterTab = FeedTabSelection(FeedTabItem.Follow)
        }
        feedTabKey = loadScopedFeedTabKey(uid, claimLegacy)
        if (uid.isNotBlank()) saveAllFeedSelections(uid)
    }

    private fun saveAllFeedSelections(uid: String) {
        saveFeedSelection("feed_far_left", feedFarLeftTab, uid)
        saveFeedSelection("feed_left", feedLeftTab, uid)
        saveFeedSelection("feed_center", feedCenterTab, uid)
        saveFeedSelection("feed_right", feedRightTab, uid)
        saveFeedSelection("feed_far_right", feedFarRightTab, uid)
        sp.edit().putString("feed_tab_key_$uid", feedTabKey).apply()
    }

    private fun loadScopedFeedSelection(
        prefix: String,
        default: FeedTabItem,
        uid: String,
        claimLegacy: Boolean,
    ): FeedTabSelection {
        if (uid.isNotBlank() && sp.contains("${prefix}_tab_$uid")) {
            return loadFeedSelection(prefix, default, "_$uid")
        }
        val legacy = loadFeedSelection(prefix, default, "")
        return if (legacy.isGroup && !claimLegacy) FeedTabSelection(default) else legacy
    }

    private fun loadScopedFeedTabKey(uid: String, claimLegacy: Boolean): String {
        if (uid.isNotBlank()) {
            sp.getString("feed_tab_key_$uid", null)?.let { return it }
        }
        val legacy = sp.getString("feed_tab_key", "follow").orEmpty()
        return if (legacy.contains(GroupKeyMarker) && !claimLegacy) {
            FeedTabItem.Follow.key
        } else {
            legacy.ifBlank { FeedTabItem.Follow.key }
        }
    }

    private fun loadFeedSelection(
        prefix: String,
        default: FeedTabItem,
        suffix: String,
    ): FeedTabSelection {
        val item = FeedTabItem.fromKey(sp.getString("${prefix}_tab$suffix", null), default)
        if (item != FeedTabItem.Group) return FeedTabSelection(item)
        val gid = sp.getString("${prefix}_group_gid$suffix", "").orEmpty()
        val title = sp.getString("${prefix}_group_title$suffix", "").orEmpty()
        // 只存到「分组」这一档但没有具体组时退回内置的默认流，免得首页出现一条空栏。
        return if (gid.isBlank()) FeedTabSelection(default) else FeedTabSelection(item, FollowGroup(gid, title))
    }

    private fun saveFeedSelection(
        prefix: String,
        selection: FeedTabSelection,
        uid: String = feedAccountUid,
    ) {
        val suffix = if (uid.isBlank()) "" else "_$uid"
        sp.edit()
            .putString("${prefix}_tab$suffix", selection.item.key)
            .putString("${prefix}_group_gid$suffix", selection.group?.gid.orEmpty())
            .putString("${prefix}_group_title$suffix", selection.group?.title.orEmpty())
            .apply()
    }

    /** 附近改回跟设备定位走。 */
    fun applyNearbyDevice() {
        nearbyCustom = false
        sp.edit().putBoolean("nearby_custom", false).apply()
    }

    /** 附近固定看某座城：名字只用来在界面上说明现在看的是哪儿。 */
    fun applyNearbyPlace(name: String, lat: Double, lon: Double) {
        nearbyCustom = true
        nearbyPlaceName = name
        nearbyPlaceLat = lat.toFloat()
        nearbyPlaceLon = lon.toFloat()
        sp.edit()
            .putBoolean("nearby_custom", true)
            .putString("nearby_place_name", name)
            .putFloat("nearby_place_lat", lat.toFloat())
            .putFloat("nearby_place_lon", lon.toFloat())
            .apply()
    }

    fun applyFeedTabKey(key: String) {
        feedTabKey = key
        val prefKey = if (feedAccountUid.isBlank()) "feed_tab_key" else "feed_tab_key_$feedAccountUid"
        sp.edit().putString(prefKey, key).apply()
    }

    fun applyAutoCheckUpdate(value: Boolean) {
        autoCheckUpdate = value
        sp.edit().putBoolean("auto_check_update", value).apply()
    }

    fun applyCheckUpdateOnStartup(value: Boolean) {
        checkUpdateOnStartup = value
        sp.edit().putBoolean("check_update_on_startup", value).apply()
    }

    fun applyAcceptPrerelease(value: Boolean) {
        acceptPrerelease = value
        sp.edit().putBoolean("accept_prerelease", value).apply()
    }

    fun applyBarGlassAlpha(value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        barGlassTransparency = clamped
        sp.edit().putFloat("bar_glass_transparency", clamped).apply()
    }

    fun applyHdrGlassHighlight(value: Boolean) {
        hdrGlassHighlight = value
        sp.edit().putBoolean("hdr_glass_highlight", value).apply()
    }

    fun applySystemGlassExperimental(value: Boolean) {
        systemGlassExperimental = value
        // 与液态玻璃互斥：开高透自动关液态。
        if (value && liquidGlass) {
            liquidGlass = false
            sp.edit().putBoolean("liquid_glass", false).apply()
        }
        sp.edit().putBoolean("system_glass_experimental_v2", value).apply()
    }

    fun applyLiquidGlass(value: Boolean) {
        liquidGlass = value
        // 与高透互斥：开液态自动关高透。
        if (value && systemGlassExperimental) {
            systemGlassExperimental = false
            sp.edit().putBoolean("system_glass_experimental_v2", false).apply()
        }
        sp.edit().putBoolean("liquid_glass", value).apply()
    }

    fun applyLiquidGlassRefraction(value: Float) {
        val clamped = value.coerceIn(0.5f, 2f)
        liquidGlassRefraction = clamped
        sp.edit().putFloat("liquid_glass_refraction_v3", clamped).apply()
    }

    fun applyHomeStatusBarBlur(value: Boolean) {
        homeStatusBarBlur = value
        sp.edit().putBoolean("home_status_bar_blur", value).apply()
    }

    fun applyBarOffsetX(value: Float) {
        val clamped = value.coerceIn(-32f, 32f)
        barOffsetX = clamped
        sp.edit().putFloat("bar_offset_x", clamped).apply()
    }

    fun applyBarOffsetY(value: Float) {
        val clamped = value.coerceIn(-32f, 32f)
        barOffsetY = clamped
        sp.edit().putFloat("bar_offset_y", clamped).apply()
    }

    fun applyBarScale(value: Float) {
        val clamped = value.coerceIn(0.85f, 1.15f)
        barScale = clamped
        sp.edit().putFloat("bar_scale", clamped).apply()
    }

    /** 首页「收藏」流看哪一份：false 本地收藏（默认），true 账号云端收藏。 */
    var favoritesCloud by mutableStateOf(sp.getBoolean("favorites_cloud", false))
        private set

    fun applyFavoritesCloud(value: Boolean) {
        favoritesCloud = value
        sp.edit().putBoolean("favorites_cloud", value).apply()
    }


    fun applyExpandAutoClose(value: Boolean) {
        expandAutoClose = value
        sp.edit().putBoolean("expand_auto_close", value).apply()
    }

    fun applyBottomBarHorizontal(items: List<BottomBarItem>) {
        val normalized = BottomBarItem.normalizeHorizontal(items)
        bottomBarHorizontal = normalized
        sp.edit()
            .putString("bottom_bar_horizontal", BottomBarItem.encodeHorizontal(normalized))
            .apply()
    }

    fun applyBottomBarVertical(items: List<BottomBarItem>) {
        val normalized = BottomBarItem.normalizeVertical(items)
        bottomBarVertical = normalized
        sp.edit()
            .putString("bottom_bar_vertical", BottomBarItem.encodeVertical(normalized))
            .apply()
    }

    /** 底栏横竖两栏同时恢复默认。 */
    fun applyBottomBarDefaults() {
        applyBottomBarHorizontal(BottomBarItem.DefaultHorizontal)
        applyBottomBarVertical(BottomBarItem.DefaultVertical)
    }

    fun applyHideBarsOnScroll(value: Boolean) {
        hideBarsOnScroll = value
        sp.edit().putBoolean("hide_bars_on_scroll", value).apply()
    }


    fun applyInAppBrowser(value: Boolean) {
        inAppBrowser = value
        sp.edit().putBoolean("in_app_browser", value).apply()
    }

    fun applyPredictiveBack(value: Boolean) {
        predictiveBack = value
        sp.edit().putBoolean("predictive_back", value).apply()
    }






    fun applyLivePhotoAutoPlay(value: Boolean) {
        livePhotoAutoPlay = value
        sp.edit().putBoolean("live_photo_auto_play", value).apply()
    }

    fun applyLivePhotoSound(value: Boolean) {
        livePhotoSound = value
        sp.edit().putBoolean("live_photo_sound", value).apply()
    }

    fun applyMonitorNewPosts(value: Boolean) {
        monitorNewPosts = value
        sp.edit().putBoolean("monitor_new_posts", value).apply()
    }

    fun applyReverseBrowse(value: Boolean) {
        reverseBrowse = value
        sp.edit().putBoolean("reverse_browse", value).apply()
    }

    /** 监测新帖的检测间隔（秒）：前台时每隔该秒数轻查一次关注流，默认 20。 */
    var monitorIntervalSeconds by mutableStateOf(sp.getInt("monitor_interval_seconds", 20))
        private set

    fun applyMonitorIntervalSeconds(value: Int) {
        val coerced = value.coerceIn(5, 3600)
        monitorIntervalSeconds = coerced
        sp.edit().putInt("monitor_interval_seconds", coerced).apply()
    }

    fun applyLikeConfirm(value: Boolean) {
        likeConfirm = value
        sp.edit().putBoolean("like_confirm", value).apply()
    }

    fun applyFavoriteConfirm(value: Boolean) {
        favoriteConfirm = value
        sp.edit().putBoolean("favorite_confirm", value).apply()
    }

    fun applySuperTopicAutoCheckin(value: Boolean) {
        superTopicAutoCheckin = value
        sp.edit().putBoolean("super_topic_auto_checkin", value).apply()
    }

    fun applySearchHideHotSearch(value: Boolean) {
        searchHideHotSearch = value
        sp.edit().putBoolean("search_hide_hot_search", value).apply()
    }

    /** 关键词屏蔽总开关：开启后正文或转发原文命中名单关键词的微博在各列表里隐藏。默认关。 */
    var keywordBlockEnabled by mutableStateOf(sp.getBoolean("keyword_block_enabled", false))
        private set

    /** 屏蔽关键词名单，按添加顺序排列。存 `blocked_keywords` JSON 数组，与搜索历史同款。 */
    val blockedKeywords = mutableStateListOf<String>().also { list ->
        list.addAll(parseSearchHistoryJson(sp.getString("blocked_keywords", null)))
    }

    fun applyKeywordBlockEnabled(value: Boolean) {
        keywordBlockEnabled = value
        sp.edit().putBoolean("keyword_block_enabled", value).apply()
    }

    /** 添加一个关键词：去空白后为空、或与已有词只差大小写时不重复添加。 */
    fun addBlockedKeyword(keyword: String) {
        val word = keyword.trim()
        if (word.isEmpty()) return
        if (blockedKeywords.any { it.equals(word, ignoreCase = true) }) return
        blockedKeywords.add(word)
        saveBlockedKeywords()
    }

    fun removeBlockedKeyword(keyword: String) {
        if (!blockedKeywords.remove(keyword)) return
        saveBlockedKeywords()
    }

    private fun saveBlockedKeywords() {
        sp.edit().putString("blocked_keywords", encodeSearchHistoryJson(blockedKeywords)).apply()
    }

    /**
     * 「不感兴趣」抑制的博主 uid，按添加顺序排列。点了某条微博的「不感兴趣」，这个博主
     * 在推荐流里不再出现（其他流不受影响）。存 `suppressed_authors` JSON 数组，与关键词同款。
     */
    val suppressedAuthors = mutableStateListOf<String>().also { list ->
        list.addAll(parseSearchHistoryJson(sp.getString("suppressed_authors", null)))
    }

    fun addSuppressedAuthor(uid: String) {
        val id = uid.trim()
        if (id.isEmpty() || id in suppressedAuthors) return
        suppressedAuthors.add(id)
        saveSuppressedAuthors()
    }

    fun removeSuppressedAuthor(uid: String) {
        if (!suppressedAuthors.remove(uid)) return
        saveSuppressedAuthors()
    }

    private fun saveSuppressedAuthors() {
        sp.edit().putString("suppressed_authors", encodeSearchHistoryJson(suppressedAuthors)).apply()
    }

    /** 后台通知是否也推关注新帖：默认关；开了之后每轮轮询顺带查关注流，有新帖发通知。 */
    var notifyNewPosts by mutableStateOf(sp.getBoolean("notify_new_posts", false))
        private set

    fun applyNotifyNewPosts(value: Boolean) {
        notifyNewPosts = value
        sp.edit().putBoolean("notify_new_posts", value).apply()
    }

    /** 微博热点推送：开后后台约每 30 分钟查一次热搜榜，新热点词条发系统通知。默认关。 */
    var notifyHotPush by mutableStateOf(sp.getBoolean("notify_hot_push", false))
        private set

    fun applyNotifyHotPush(value: Boolean) {
        notifyHotPush = value
        sp.edit().putBoolean("notify_hot_push", value).apply()
    }

    /** 只推送特别关注：开后互动通知与新帖推送只报特别关注的人，名单拉不到时不拦截。 */
    var notifySpecialOnly by mutableStateOf(sp.getBoolean("notify_special_only", false))
        private set

    fun applyNotifySpecialOnly(value: Boolean) {
        notifySpecialOnly = value
        sp.edit().putBoolean("notify_special_only", value).apply()
    }

    fun applyNotifyEnabled(value: Boolean) {
        notifyEnabled = value
        sp.edit().putBoolean("notify_enabled", value).apply()
    }

    fun applyNotifyIntervalSeconds(value: Int) {
        val coerced = value.coerceIn(10, 3600)
        notifyIntervalSeconds = coerced
        sp.edit().putInt("notify_interval_seconds", coerced).apply()
    }


    fun applyLocalFollowUid(uid: String) {
        localFollowUid = uid
        sp.edit().putString("local_follow_uid", uid).apply()
    }

    fun applyLocalMode(value: Boolean) {
        localMode = value
        sp.edit().putBoolean("local_mode", value).apply()
    }

    fun applyUpdateCheckedAt(value: Long) {
        updateCheckedAt = value
        sp.edit().putLong("update_checked_at", value).apply()
    }

    /** 超话签到没有状态查询接口，签成功/已签后把当地日期记下来，当天再进超话页直接显示已签到。 */
    fun superTopicCheckinDay(containerId: String): String =
        sp.getString("st_checkin_$containerId", "").orEmpty()

    fun markSuperTopicCheckin(containerId: String) {
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            .format(java.util.Date())
        sp.edit().putString("st_checkin_$containerId", today).apply()
    }

    fun isSuperTopicCheckedInToday(containerId: String): Boolean {
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            .format(java.util.Date())
        return superTopicCheckinDay(containerId) == today
    }

    /** 账号级安全验证最近一次过完的当地日期：签到每日首撞验证时，弹窗文案靠它判断是不是「今日首次」。 */
    fun captchaSolvedDay(): String =
        sp.getString("captcha_solved_day", "").orEmpty()

    fun markCaptchaSolvedToday() {
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            .format(java.util.Date())
        sp.edit().putString("captcha_solved_day", today).apply()
    }

    fun isCaptchaSolvedToday(): Boolean {
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            .format(java.util.Date())
        return captchaSolvedDay() == today
    }

    /** 浏览过的超话：打开超话页时记录（id/名称/头像），最近在前，最多 24 条。 */
    fun recentSuperTopics(): List<RecentSuperTopic> {
        val raw = sp.getString("recent_super_topics", "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id").trim()
                val title = o.optString("title").trim()
                if (id.isBlank() || title.isBlank()) {
                    null
                } else {
                    RecentSuperTopic(id, title, o.optString("avatar"))
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun recordSuperTopicVisit(containerId: String, title: String, avatar: String) {
        if (containerId.isBlank() || title.isBlank()) return
        val rest = recentSuperTopics().filter { !it.containerId.equals(containerId, ignoreCase = true) }
        val merged = (listOf(RecentSuperTopic(containerId, title, avatar)) + rest).take(24)
        val arr = org.json.JSONArray()
        merged.forEach { t ->
            arr.put(
                org.json.JSONObject().apply {
                    put("id", t.containerId)
                    put("title", t.title)
                    put("avatar", t.avatar)
                },
            )
        }
        sp.edit().putString("recent_super_topics", arr.toString()).apply()
    }

    fun clearRecentSuperTopics() {
        sp.edit().remove("recent_super_topics").apply()
    }

    fun applyDarkMode(value: Int) {
        darkMode = value
        sp.edit().putInt("dark_mode", value).apply()
    }

    fun applyFontScale(value: Float) {
        val clamped = value.coerceIn(0.8f, 1.2f)
        fontScale = clamped
        sp.edit().putFloat("font_scale", clamped).apply()
    }

    fun cycleDarkMode(): Int {
        val next = (darkMode + 1) % 3
        applyDarkMode(next)
        return next
    }

    fun applyAccentMode(value: Int) {
        accentMode = value.coerceIn(0, 8)
        sp.edit().putInt("accent_mode", accentMode).apply()
    }

    fun cycleAccentMode(): Int {
        val next = (accentMode + 1) % 9
        applyAccentMode(next)
        return next
    }
}


internal fun parseSearchHistoryJson(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val item = arr.optString(i).trim()
                if (item.isNotEmpty() && item !in this) add(item)
            }
        }
    }.getOrDefault(emptyList())
}

internal fun encodeSearchHistoryJson(history: List<String>): String {
    val arr = JSONArray()
    history.forEach(arr::put)
    return arr.toString()
}

internal fun pushSearchHistoryItem(
    history: MutableList<String>,
    keyword: String,
    limit: Int = 10,
): Boolean {
    val query = keyword.trim()
    if (query.isEmpty()) return false
    history.remove(query)
    history.add(0, query)
    while (history.size > limit) {
        history.removeAt(history.lastIndex)
    }
    return true
}

internal fun removeSearchHistoryItem(
    history: MutableList<String>,
    keyword: String,
): Boolean = history.remove(keyword)

internal fun scopedFeedScrollPrefKey(owner: String, key: String): String =
    "scroll_v2_${snapshotOwnerKey(owner)}_$key"
