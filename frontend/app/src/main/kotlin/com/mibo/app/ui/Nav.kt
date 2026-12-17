package com.mibo.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.mibo.app.App
import top.yukonga.miuix.kmp.glass.GlassMotion
import com.mibo.app.data.NotificationTab
import com.mibo.app.data.ProbeLog
import com.mibo.app.data.Pic
import com.mibo.app.data.RelationKind
import com.mibo.app.screen.SettingsGroup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

val ExpandEasing = CubicBezierEasing(0.3f, 0f, 0.1f, 1f)
const val RouteSlideMillis = 320
const val RouteParallaxDivisor = 4f

/**
 * Critically damped spring (dampingRatio = 1f, stiffness = 380f) for pushed pages:
 * responsive entry/exit without overshoot and smooth velocity handoff from predictive back.
 */
val RouteSlideSpring: AnimationSpec<Float> =
    spring(dampingRatio = 1f, stiffness = 380f, visibilityThreshold = 0.0005f)

/** Kept name for the image viewer's exit, which shares the house spring. */
val ExpandRevealSpring: AnimationSpec<Float> = RouteSlideSpring

/**
 * Image-viewer exit threshold, read against the viewer's own shrink in openFrame
 * (MediaScreens.kt). The viewer layer maps its drawn progress against this value so
 * its thumbnail frame reaches the matching end state when the entry leaves the stack.
 * Keep this internal because the visual layer consumes the same threshold.
 */
internal const val ImageExitLandedProgress = 0.04f

/**
 * 推入页退场落位线：progress 降到此值时页面只剩约 2% 宽的右缘残影、列表视差与
 * 压暗也基本归零，视觉上已经落位。退场 entry 若等弹簧数学终点（阈值 0.0005，
 * 约 0.5s）才移除，落位后起手的第一次滑动会被退场层整段吞掉（v1.98 同类问题
 * 在推入式转场上的复发）；到落位线即停弹簧、提前移除，输入解锁与残尾解耦。
 */
internal const val SlideExitLandedProgress = 0.02f

/**
 * The viewer's own growth out of a thumbnail and back into it. Both ways run at the same rate:
 * a shorter way back read as the picture snapping shut instead of folding away.
 */
const val ImageZoomMillis = 420

/**
 * How far the route being shown is into its own entrance, for a page that draws that entrance
 * itself instead of being moved by the host. 0 is "not there yet", 1 is settled. Meant for layer
 * and draw blocks, so a running transition never recomposes the page.
 */
@Stable
class RouteTransition(
    val progress: () -> Float,
    val exiting: () -> Boolean,
    val offset: () -> Offset = { Offset.Zero },
    val onHasReturnTarget: (Boolean) -> Unit = {},
    /** 图片查看器持续上报退场快照层与缩略图位置，pop 时据此播只绘制的幽灵缩回动画。 */
    val onExitGhost: (String?, Rect?, Rect?, Float, Boolean) -> Unit = { _, _, _, _, _ -> },
)

/**
 * 图片退场幽灵：条目 pop 即移除（下层列表即刻可拖），缩回动画改由 Root 覆盖层
 * 只绘制快照层完成——覆盖层无任何 pointerInput，不参与命中，拖动直达列表。
 * 前三版（摘手势层 / 整页命中穿透 / 直接移除无动画）真机均被否定后换此方案。
 */
@Stable
class ExitGhost(
    val imageUrl: String,
    val thumb: Rect?,
    /** 查看器静止时图片实际显示矩形（Fit 留黑边后的画面），幽灵起始帧与之严丝合缝。 */
    val rest: Rect?,
    val cornerRadius: Float,
    val alignTop: Boolean,
    initialProgress: Float,
) {
    val progress = Animatable(initialProgress)
}

val LocalRouteTransition = staticCompositionLocalOf<RouteTransition?> { null }
internal val LocalCurrentNavEntry = staticCompositionLocalOf<NavEntry?> { null }

/** Whether the current route has finished its initial entrance transition. */
val LocalRouteSettled = staticCompositionLocalOf { true }

@Composable
internal fun rememberIsTopRoute(nav: NavState): Boolean {
    val current = LocalCurrentNavEntry.current ?: return false
    return nav.stack.lastOrNull { !it.exiting } === current
}

/**
 * 预测性返回的动效参数（原 COUI PredictiveBackMotionDefaults 的本地等价物，Miuix 无对应）。
 * 数值按手感取近似：fling 退出动画的最短时长、跟手速度上限与回弹弹簧。
 */
internal object MiboPredictiveBackMotion {
    const val MIN_IMAGE_FLING_EXIT_MILLIS = 280

    fun flingDecaySpec(millis: Int): AnimationSpec<Offset> =
        tween(millis, easing = FastOutSlowInEasing)

    fun flingReturnSpringSpec(): AnimationSpec<Offset> =
        GlassMotion.default()
}

sealed interface Route {
    data object Main : Route
    /** [relogin] 是要重新登录的那个已保存账号的名字，用来提示该登哪个号。 */
    data class Login(val addAccount: Boolean = false, val fresh: Boolean = false, val relogin: String? = null) : Route
    /** 手机号 + 短信验证码登录（Share 方案）：拿到 gsid 后可长期自动换取新 Cookie。 */
    data class SmsLogin(val addAccount: Boolean = false, val relogin: String? = null) : Route
    data class Detail(val id: String, val mid: String, val readOnly: Boolean = false) : Route
    data class EditHistory(val mid: String) : Route
    data class Profile(val uid: String?) : Route
    data class ProfileSearch(val uid: String) : Route
    data class Relations(val uid: String, val kind: RelationKind) : Route
    data class Publish(val draft: String = "") : Route
    data class Chat(val uid: String = "", val name: String, val gid: String = "") : Route
    data class Notifications(val initialTab: NotificationTab = NotificationTab.AtWeibo) : Route
    data class Web(val url: String, val title: String) : Route
    data class Container(val cid: String, val title: String) : Route
    data class SuperTopic(val containerId: String, val fallbackUrl: String) : Route
    data class TopicFeed(val topic: String) : Route
    data object Drafts : Route
    data object History : Route
    data object Accounts : Route
    data object Favorites : Route
    data object MyLikes : Route
    data object Settings : Route
    data class SettingsDetail(val group: SettingsGroup) : Route
    data object BarPosition : Route
    data object AccountRelated : Route
    data object NotifySettings : Route
    data object BlockedAuthors : Route
    data object KeywordBlock : Route
    data object About : Route
    data object Nearby : Route
    data class Topic(val name: String = "") : Route
    data class Images(
        val pics: List<Pic>,
        val index: Int,
        val editableAvatar: Boolean = false,
    ) : Route
    data class Video(val url: String, val title: String, val isLive: Boolean = false, val altUrl: String = "", val oid: String = "") : Route
    data class Vote(val voteId: String) : Route
}

class NavEntry(
    val route: Route,
    initialProgress: Float = 1f,
) {
    val id = nextId++
    val progress = Animatable(initialProgress)
    val offset = Animatable(Offset.Zero, Offset.VectorConverter)
    var exiting by mutableStateOf(false)
    var hasSettled by mutableStateOf(initialProgress >= 1f)

    /** True while a back gesture is pulling this entry away, before it is actually popped. */
    var previewing by mutableStateOf(false)

    /** Bumped on each predictive-back attempt so an interrupted cancel ease-back won't clear a newer gesture. */
    var previewGeneration = 0

    /** Cancel recovery is owned by the UI scope and joined before a new gesture. */
    var previewReturnJob: Job? = null

    /** Whether an image viewer entry has a thumbnail origin to return into when flinging back. */
    var hasReturnTarget = true

    /** 查看器上报的退场快照与缩略图落点，pop 时转交 [ExitGhost]。 */
    var exitImageUrl: String? = null
    var exitThumb: Rect? = null
    var exitRest: Rect? = null
    var exitCornerRadius = 0f
    var exitAlignTop = false

    /**
     * The viewer grows out of the thumbnail that was tapped rather than sliding in from the right.
     * It draws that growth itself, so it needs the entry's own progress (see [LocalRouteTransition])
     * and the host must leave the page where it is.
     */
    val growsFromImage: Boolean get() = route is Route.Images

    private companion object {
        var nextId = 0
    }
}

@Stable
class NavState {
    val stack = mutableStateListOf<NavEntry>(
        NavEntry(
            when {
                App.startRoute == "main" -> Route.Main
                App.repo.hasSession() || App.settings.localMode -> Route.Main
                else -> Route.SmsLogin()
            }
        )
    )

    private var host: CoroutineScope? = null

    var mainTab by mutableIntStateOf(App.settings.mainTab)
        private set

    /** Bumped on every stack change, including a pane page being swapped for another. */
    var navigationVersion by mutableIntStateOf(0)
        private set

    /**
     * True while the window is wide enough to read a page beside the list. The host sets this from
     * the window configuration, so [push] knows whether a page takes the right pane instead of
     * covering the whole window.
     */
    var wide by mutableStateOf(false)

    /** 正在播的图片退场幽灵（只绘制、不吃触摸），Root 覆盖层消费。 */
    var exitGhost by mutableStateOf<ExitGhost?>(null)
        private set

    /**
     * The detail page drawn beside the list. Only a detail opened straight from the main screen
     * takes the pane; a deeper page still covers the window, so the list on the left is always the
     * page the detail was opened from.
     */
    val paneEntry: NavEntry?
        get() {
            if (!wide || stack.size != 2) return null
            if (stack[0].route !is Route.Main) return null
            return stack[1].takeIf { it.route is Route.Detail }
        }

    val current: Route get() = stack.last().route

    fun attach(scope: CoroutineScope) {
        host = scope
    }

    fun setTab(index: Int) {
        mainTab = index
        App.settings.applyMainTab(index)
    }

    fun push(route: Route) {
        navigationVersion++
        val pane = paneEntry
        if (pane != null && route is Route.Detail) {
            pane.exiting = true
            stack.remove(pane)
            stack.add(NavEntry(route, initialProgress = 1f))
            return
        }
        val opensInPane = wide && route is Route.Detail && stack.size == 1 &&
            stack[0].route is Route.Main
        val entry = NavEntry(route, initialProgress = if (opensInPane) 1f else 0f)
        stack.add(entry)
        if (opensInPane) return
        val scope = host ?: return
        scope.launch {
            withFrameNanos { }
            if (stack.lastOrNull() !== entry || entry.exiting || entry.previewing) return@launch
            if (entry.growsFromImage) {
                entry.progress.animateTo(1f, tween(ImageZoomMillis, easing = ExpandEasing))
            } else {
                entry.progress.animateTo(1f, RouteSlideSpring)
            }
            if (!entry.exiting && stack.lastOrNull() === entry) {
                entry.hasSettled = true
            }
        }
    }

    /** Closes a page hosted in the right pane. It left the window without covering anything, so
     * there is no full-page exit to play. */
    fun dismissPane() {
        val entry = paneEntry ?: return
        if (entry.exiting) return
        entry.exiting = true
        stack.remove(entry)
        navigationVersion++
    }

    fun pop(initialVelocity: Offset = Offset.Zero, initialProgressVelocity: Float = 0f) {
        if (stack.size <= 1) return
        val entry = stack.last()
        if (entry.exiting) return
        if (!entry.growsFromImage) {
            entry.previewGeneration++
            entry.previewReturnJob?.cancel()
            entry.previewReturnJob = null
        }
        navigationVersion++
        if (entry === paneEntry) {
            entry.exiting = true
            stack.remove(entry)
            return
        }
        entry.exiting = true
        if (entry.growsFromImage) {
            // 图片页 pop 即移除条目（列表即刻可拖，#475 已真机证实），缩回动画改由
            // 只绘制的幽灵覆盖层播快照（Root 消费 exitGhost）：覆盖层无 pointerInput、
            // 不参与命中，动画期间起手的拖动直达下层列表。#475 无动画被用户否定，
            // 此版把动画找回来且不牺牲即刻可拖。无快照（未录到）时退化为直接移除。
            val layer = entry.exitImageUrl
            val scope = host
            stack.remove(entry)
            if (layer != null && scope != null) {
                val ghost = ExitGhost(
                    imageUrl = layer,
                    thumb = entry.exitThumb,
                    rest = entry.exitRest,
                    cornerRadius = entry.exitCornerRadius,
                    alignTop = entry.exitAlignTop,
                    initialProgress = entry.progress.value,
                )
                exitGhost = ghost
                ProbeLog.appendText(
                    "viewer_exit",
                    "ghost-started thumb=${ghost.thumb} rest=${ghost.rest} progress=${ghost.progress.value}",
                )
                scope.launch {
                    coroutineScope {
                        launch {
                            ghost.progress.animateTo(
                                targetValue = 0f,
                                animationSpec = ExpandRevealSpring,
                                initialVelocity = initialProgressVelocity,
                            )
                        }
                        launch {
                            withFrameNanos { }
                            while (ghost.progress.value > ImageExitLandedProgress) {
                                withFrameNanos { }
                            }
                            ghost.progress.stop()
                        }
                    }
                    if (exitGhost === ghost) exitGhost = null
                    ProbeLog.appendText("viewer_exit", "ghost-landed")
                }
            } else {
                ProbeLog.appendText("viewer_exit", "ghost-missing layer=$layer scope=$scope")
            }
            return
        }
        val scope = host
        if (scope == null) {
            stack.remove(entry)
            return
        }
        scope.launch {
            val hasFlingOffset = entry.offset.value != Offset.Zero || initialVelocity != Offset.Zero
            coroutineScope {
                if (entry.growsFromImage) {
                    launch {
                        entry.progress.animateTo(
                            targetValue = 0f,
                            animationSpec = ExpandRevealSpring,
                            initialVelocity = initialProgressVelocity,
                        )
                    }
                    launch {
                        withFrameNanos { }
                        while (entry.progress.value > ImageExitLandedProgress) {
                            withFrameNanos { }
                        }
                        entry.progress.stop()
                        entry.offset.stop()
                    }
                } else {
                    launch {
                        entry.progress.animateTo(
                            targetValue = 0f,
                            animationSpec = RouteSlideSpring,
                            initialVelocity = initialProgressVelocity,
                        )
                    }
                    // 落位即放行（同图片页 watcher）：progress 到落位线就停掉
                    // progress 与 offset 两条动画，coroutineScope 随即退出、
                    // entry 提前移除，返回后第一次滑动不再被退场层吞掉。
                    launch {
                        withFrameNanos { }
                        while (entry.progress.value > SlideExitLandedProgress) {
                            withFrameNanos { }
                        }
                        entry.progress.stop()
                        entry.offset.stop()
                    }
                }
                if (hasFlingOffset) {
                    launch {
                        if (entry.growsFromImage && !entry.hasReturnTarget) {
                            val flingRemaining = entry.progress.value.coerceIn(0f, 1f)
                            val flingMillis = maxOf(
                                (ImageZoomMillis * flingRemaining).toInt().coerceAtLeast(1),
                                MiboPredictiveBackMotion.MIN_IMAGE_FLING_EXIT_MILLIS,
                            )
                            entry.offset.animateTo(
                                targetValue = entry.offset.value + initialVelocity * 0.14f,
                                animationSpec = MiboPredictiveBackMotion.flingDecaySpec(flingMillis),
                            )
                        } else {
                            entry.offset.animateTo(
                                targetValue = Offset.Zero,
                                animationSpec = MiboPredictiveBackMotion.flingReturnSpringSpec(),
                                initialVelocity = initialVelocity,
                            )
                        }
                    }
                }
            }
            stack.remove(entry)
        }
    }

    fun reset(route: Route) {
        stack.clear()
        stack.add(NavEntry(route))
        navigationVersion++
    }

    /** Removes an entry whose progress was already driven to zero by a back gesture. */
    fun completePredictivePop(entry: NavEntry) {
        if (stack.lastOrNull() === entry) {
            entry.exiting = true
            stack.remove(entry)
            navigationVersion++
        }
    }

    /** Removes the top entry immediately after a self-driven exit animation (e.g. drag-to-dismiss). */
    fun popImmediate() {
        if (stack.size <= 1) return
        val entry = stack.last()
        if (entry.exiting) return
        entry.exiting = true
        stack.remove(entry)
        navigationVersion++
    }
}
