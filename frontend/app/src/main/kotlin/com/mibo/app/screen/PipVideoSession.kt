package com.mibo.app.screen

import android.content.Context
import android.graphics.Rect
import android.util.Rational
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.mibo.app.data.Api
import java.lang.ref.WeakReference

/**
 * 画中画小窗的点播播放器托管：视频页的点播 ExoPlayer 不再随页面生灭，而是由这里持有，
 * 页面只负责把 PlayerView 绑上去。进小窗时根 UI 切成纯播放器视图、展开再切回来，
 * 播放器本体与播放位置都不动，续播无缝。
 *
 * 只收点播：直播、实况照片仍走各自的老路径，不经过这里。
 */
object PipVideoSession {

    var player: ExoPlayer? = null
        private set

    var streamUrl: String = ""
        private set

    private var streamReferer: String? = null

    /** 当前是否处于画中画（MainActivity 在 onPictureInPictureModeChanged 里维护，驱动根 UI 切换）。 */
    var inPip by mutableStateOf(false)

    /**
     * 已请求进小窗、但 onPictureInPictureModeChanged 还没落地的窗口期。
     * 视频页的 ON_PAUSE 暂停逻辑要在这个窗口期放行，否则刚进小窗就被自己暂停。
     */
    var enteringPip: Boolean = false

    private var anchorRef: WeakReference<PlayerView>? = null

    /** MainActivity 注册：真正调 enterPictureInPictureMode 的实现。 */
    var enterPipHandler: (() -> Boolean)? = null

    /** MainActivity 注册：托管播放器出现/消失时回调，用来刷新画中画参数。 */
    var onSessionChanged: (() -> Unit)? = null

    val hasPlayer: Boolean get() = player != null

    val isPlaying: Boolean get() = player?.isPlaying == true

    /**
     * 取当前点播播放器：地址与 referer 都没变就复用现有实例（位置、状态原样），
     * 变了就释放旧的按原配置新建（UA / Referer / 数据源工厂与视频页原先的 Builder 配置逐项一致）。
     * [startPositionMs] / [playWhenReady] 只在新建时生效（切画质续播用）。
     */
    fun obtain(
        context: Context,
        url: String,
        referer: String?,
        startPositionMs: Long,
        playWhenReady: Boolean,
    ): ExoPlayer {
        val existing = player
        if (existing != null && streamUrl == url && streamReferer == referer) {
            return existing
        }
        release()
        val appContext = context.applicationContext
        val effectiveReferer = referer?.takeIf { it.isNotBlank() } ?: defaultRefererFor(url)
        val httpFactory = DefaultHttpDataSource.Factory().apply {
            setUserAgent(Api.WEB_UA)
            setAllowCrossProtocolRedirects(true)
            if (!effectiveReferer.isNullOrBlank()) {
                setDefaultRequestProperties(mapOf("Referer" to effectiveReferer))
            }
        }
        val built = ExoPlayer.Builder(appContext)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(DefaultDataSource.Factory(appContext, httpFactory)),
            )
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(url))
                prepare()
                if (startPositionMs > 0L) seekTo(startPositionMs)
                this.playWhenReady = playWhenReady
            }
        player = built
        streamUrl = url
        streamReferer = referer
        onSessionChanged?.invoke()
        return built
    }

    /** 停止并释放托管播放器（小窗被 X 关闭、视频页正常退出时调用）。 */
    fun release() {
        val current = player ?: return
        player = null
        streamUrl = ""
        streamReferer = null
        current.release()
        onSessionChanged?.invoke()
    }

    /**
     * 视频页销毁时回调：进/在小窗中什么都不做（播放器留给小窗视图），
     * 其它情况（正常返回离开视频页）按老行为停播释放。
     * 传进来的不是当前托管实例时（切画质后旧实例的收尾）同样什么都不做。
     */
    fun onViewerDisposed(disposed: ExoPlayer) {
        if (player !== disposed) return
        if (inPip || enteringPip) return
        release()
    }

    /** 登记视频页的 PlayerView，进小窗动画的源区域提示从它量。 */
    fun attachAnchor(view: PlayerView) {
        anchorRef = WeakReference(view)
    }

    fun detachAnchor(view: PlayerView) {
        if (anchorRef?.get() === view) anchorRef = null
    }

    /** 视频页 PlayerView 在窗口中的矩形；拿不到（视图已摘除等）时返回 null，系统退回默认动画。 */
    fun sourceRect(): Rect? {
        val view = anchorRef?.get() ?: return null
        if (!view.isAttachedToWindow) return null
        val rect = Rect()
        return if (view.getGlobalVisibleRect(rect) && !rect.isEmpty) rect else null
    }

    /** 画中画宽高比：取视频实际尺寸，钳制在系统允许的 0.4185–2.39 之间，未知时 16:9。 */
    fun aspectRatio(): Rational {
        val size = player?.videoSize
        val width = size?.width ?: 0
        val height = size?.height ?: 0
        if (width <= 0 || height <= 0) return Rational(16, 9)
        val clamped = (width.toDouble() / height.toDouble()).coerceIn(0.4185, 2.39)
        return Rational((clamped * 100).toInt().coerceAtLeast(1), 100)
    }

    /** 小窗里播放/暂停 RemoteAction 的广播最终落到这里。 */
    fun togglePlayPause() {
        val current = player ?: return
        if (current.isPlaying) {
            current.pause()
        } else {
            if (current.playbackState == Player.STATE_ENDED) current.seekTo(0L)
            current.play()
        }
    }

    /** 请求进入画中画；没有宿主或宿主拒绝时返回 false。 */
    fun enterPip(): Boolean = enterPipHandler?.invoke() ?: false
}
