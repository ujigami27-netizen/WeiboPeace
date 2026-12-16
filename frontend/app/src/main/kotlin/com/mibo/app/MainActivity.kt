package com.mibo.app

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.mibo.app.screen.PipVideoSession
import com.mibo.app.ui.MiboRoot
import com.mibo.app.ui.MiboTheme
import com.mibo.app.ui.NavState
import com.mibo.app.ui.isDarkTheme

class MainActivity : ComponentActivity() {

    private val pipToggleReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_PIP_TOGGLE) PipVideoSession.togglePlayPause()
        }
    }

    /** 当前挂着参数刷新监听的托管播放器；实例一换就把监听挪过去。 */
    private var pipObservedPlayer: ExoPlayer? = null

    private val pipParamsListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            refreshPipParams()
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            refreshPipParams()
        }
    }

    /** 进过小窗且还没经历回前台的 onStart：onStop 里据此识别「小窗被 X 关掉」。 */
    private var wasInPip = false

    /**
     * 重申窗口 HDR 色彩模式。系统截图会把窗口顶回 SDR 且不恢复（用户真机点名：
     * 截完图屏幕高光也不亮了），回前台/重新获得焦点时强制重设一遍：
     * 先回 DEFAULT 再切 HDR，同值赋值系统可能直接忽略。
     */
    /**
     * HDR headroom 钳到与高光边同档（1.25 倍）：不钳时系统按面板能力给大 headroom，
     * SDR 内容被整体压暗（浅色尤其明显，用户点名）；钳住后只有边淡淡发光、页面不变暗。
     * desiredHdrHeadroom 是 API 35 的 Window 方法，低版本无此钳制、维持原行为。
     */
    private fun applyHdrHeadroom() {
        if (Build.VERSION.SDK_INT >= 35) {
            window.desiredHdrHeadroom = 1.25f
        }
    }

    private fun applyHdrColorMode() {
        // 图片/视频查看器在场时保持 SDR：HDR 窗口压暗 SDR 媒体（见 App.mediaViewerCount）。
        if (!App.settings.hdrGlassHighlight || App.mediaViewerOpen) {
            window.colorMode = ActivityInfo.COLOR_MODE_DEFAULT
            return
        }
        window.colorMode = ActivityInfo.COLOR_MODE_DEFAULT
        window.decorView.post {
            if (App.settings.hdrGlassHighlight && !App.mediaViewerOpen) {
                window.colorMode = ActivityInfo.COLOR_MODE_HDR
                applyHdrHeadroom()
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyHdrColorMode()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        App.init(this)
        // 通知开关开着的话，打开 App 时顺手把轮询服务拉起来（进程被杀后靠这个恢复）。
        if (App.settings.notifyEnabled || App.settings.notifyHotPush) {
            runCatching { com.mibo.app.notify.NotifyPollService.start(this) }
        }
        if (intent?.getBooleanExtra("mibo.open_hot", false) == true) App.requestOpenHotSearch()
        App.startRoute = intent?.getStringExtra("mibo.route")
        handleDeepLinkIntent(intent)
        super.onCreate(savedInstanceState)
        applyOrientation()
        enableEdgeToEdge()

        PipVideoSession.enterPipHandler = { enterPip() }
        PipVideoSession.onSessionChanged = { refreshPipParams() }
        ContextCompat.registerReceiver(
            this,
            pipToggleReceiver,
            IntentFilter(ACTION_PIP_TOGGLE),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        setContent {
            MiboTheme {
                // HDR 玻璃高光：窗口切 HDR 色彩模式，玻璃框描边才能画出超过
                // SDR 白的亮度；关掉回默认。普通内容仍映射在 SDR 区间。
                val hdrHighlight = App.settings.hdrGlassHighlight
                // 查看器打开/关闭都会改这个计数、触发重组，SideEffect 随即切色彩模式。
                val mediaViewerOpen = App.mediaViewerOpen
                val dark = isDarkTheme()
                SideEffect {
                    window.colorMode = if (hdrHighlight && !mediaViewerOpen) {
                        ActivityInfo.COLOR_MODE_HDR
                    } else {
                        ActivityInfo.COLOR_MODE_DEFAULT
                    }
                    if (hdrHighlight) applyHdrHeadroom()
                }
                DisposableEffect(dark) {
                    // The window background is what shows during activity transitions and
                    // before the first Compose frame. Follow the app's own theme instead of
                    // the system's, or a dark app on a light system flashes white.
                    window.setBackgroundDrawable(
                        ColorDrawable(
                            if (dark) Color.rgb(0x30, 0x30, 0x30)
                            else Color.rgb(0xF0, 0xF1, 0xF2)
                        )
                    )
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                        navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        window.isNavigationBarContrastEnforced = false
                    }
                    onDispose {}
                }
                // 进小窗不销毁根 UI：整棵界面树保活，小窗播放层盖在上面。
                // 展开回全屏只是揭掉盖层，不重建界面树，免掉那一下犹豫；
                // 视频页的 PlayerView 回绑由 VideoScreen 在 inPip 变 false 时处理。
                val nav = remember { NavState() }
                Box(Modifier.fillMaxSize()) {
                    // Miuix 没有 COUI 的 ScrollToTopHost（点状态栏回顶部的全局宿主），直接挂根页面。
                    MiboRoot(nav)
                    if (PipVideoSession.inPip) {
                        PipPlayerScreen()
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("mibo.open_hot", false)) App.requestOpenHotSearch()
        handleDeepLinkIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        // 从小窗展开回来会走这里：清掉标记，后面正常切后台的 onStop 不要误杀播放器。
        if (!isInPictureInPictureMode) wasInPip = false
    }

    override fun onResume() {
        super.onResume()
        // 按 Home 没真进成小窗（权限关着等）时，把进窗窗口期收掉，暂停逻辑恢复原样。
        if (!isInPictureInPictureMode) PipVideoSession.enteringPip = false
        applyHdrColorMode()
    }

    override fun onStop() {
        // 小窗被 X 关掉：不会有回前台的 onStart，activity 直接走到 onStop，
        // 这时停播并释放托管播放器。展开回全屏走的是 onStart，不进这个分支。
        if (wasInPip && !isInPictureInPictureMode) {
            wasInPip = false
            PipVideoSession.release()
        }
        if (PipVideoSession.enteringPip && !isInPictureInPictureMode) {
            // 按 Home 没进成小窗（画中画权限关着等）：窗口期收掉，并按老规矩把点播暂停，
            // 别让它在后台继续出声（视频页的 ON_PAUSE 那时被窗口期放行了，靠这里补上）。
            PipVideoSession.enteringPip = false
            PipVideoSession.player?.pause()
        }
        super.onStop()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(pipToggleReceiver) }
        PipVideoSession.enterPipHandler = null
        PipVideoSession.onSessionChanged = null
        pipObservedPlayer?.removeListener(pipParamsListener)
        pipObservedPlayer = null
        super.onDestroy()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // 按 Home 离开且正在播点播视频：先立起进窗窗口期，放行视频页的 ON_PAUSE 暂停逻辑；
        // 真正的进窗由 setAutoEnterEnabled 交给系统（minSdk 33，无低版本手动触发分支）。
        if (PipVideoSession.hasPlayer) {
            PipVideoSession.enteringPip = true
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        PipVideoSession.inPip = isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            wasInPip = true
            PipVideoSession.enteringPip = false
        }
    }

    /** 手动进小窗（视频页的小窗按钮）：权限被关等情况下系统拒绝时返回 false，调用方给提示。 */
    private fun enterPip(): Boolean {
        if (!PipVideoSession.hasPlayer) return false
        if (isInPictureInPictureMode) return true
        PipVideoSession.enteringPip = true
        val entered = runCatching { enterPictureInPictureMode(buildPipParams()) }
            .getOrDefault(false)
        if (!entered) PipVideoSession.enteringPip = false
        return entered
    }

    private fun buildPipParams(): PictureInPictureParams {
        val playing = PipVideoSession.isPlaying
        val toggleIntent = PendingIntent.getBroadcast(
            this,
            0,
            Intent(ACTION_PIP_TOGGLE).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val toggleAction = RemoteAction(
            Icon.createWithResource(
                this,
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
            ),
            if (playing) "暂停" else "播放",
            if (playing) "暂停播放" else "继续播放",
            toggleIntent,
        )
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(PipVideoSession.aspectRatio())
            .setActions(listOf(toggleAction))
            // 托管里有播放器（正在视频页看点播）就允许按 Home 自动缩窗，没有就关掉，
            // 免得在别的页面按 Home 也被系统拽进小窗。
            .setAutoEnterEnabled(PipVideoSession.hasPlayer)
            .setSeamlessResizeEnabled(true)
        PipVideoSession.sourceRect()?.let { builder.setSourceRectHint(it) }
        return builder.build()
    }

    /** 托管播放器出现/消失、播放状态与画面尺寸变化时，把最新参数同步给系统。 */
    private fun refreshPipParams() {
        val current = PipVideoSession.player
        if (pipObservedPlayer !== current) {
            pipObservedPlayer?.removeListener(pipParamsListener)
            pipObservedPlayer = current
            current?.addListener(pipParamsListener)
        }
        runCatching { setPictureInPictureParams(buildPipParams()) }
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val data = intent.dataString ?: return
        App.enqueueDeepLink(data)
    }

    /** 横屏始终允许：方向交回系统（UNSPECIFIED），跟随传感器和系统自己的旋转锁。 */
    private fun applyOrientation() {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    private companion object {
        const val ACTION_PIP_TOGGLE = "io.github.ujigami27.weibopeace.action.PIP_TOGGLE"
    }
}

/** 小窗里的全部内容：只有托管播放器的一块 PlayerView，铺满窗口。 */
@Composable
private fun PipPlayerScreen() {
    val sessionPlayer = PipVideoSession.player ?: return
    var pipView by remember { mutableStateOf<PlayerView?>(null) }
    DisposableEffect(sessionPlayer) {
        onDispose { pipView?.player = null }
    }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                controllerAutoShow = false
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                setBackgroundColor(Color.BLACK)
                player = sessionPlayer
            }.also { pipView = it }
        },
        modifier = Modifier.fillMaxSize(),
    )
}
