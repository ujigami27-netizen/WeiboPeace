package com.mibo.app.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 验证码挂起-唤醒协调器（模式借自 WeiboX 的 CaptchaManager）。
 *
 * 数据层请求撞到风控验证码时调 [await] 把当前协程挂起，UI 层（CaptchaHost）监听
 * [pendingUrl] 弹全屏 WebView 让用户就地过验证；过完或取消后 [resolve] 唤醒，
 * 调用方拿新会话重试原请求。数据层不碰 WebView，UI 层不碰请求，两边只经这里交接。
 *
 * 没有 UI 在场（后台进程、弹窗宿主未挂载）时 [await] 立即返回 false，调用方走原有回落，
 * 绝不把请求无限期挂住。同时只挂一个：已有待验证请求时后来者直接放弃，
 * 免得并发请求排队弹一串验证码页。
 */
object CaptchaGate {

    /** 待验证的验证码页地址，非空即 UI 层应当弹窗。 */
    var pendingUrl by mutableStateOf<String?>(null)
        private set

    /** 本次弹窗顶部的说明文案，非空时宿主用它替换默认文案（由调用方经 [await] 传入）。 */
    var pendingNote by mutableStateOf<String?>(null)
        private set

    /** 弹窗宿主是否已挂载。后台拉数据时没人能过验证，直接跳过。 */
    var uiAttached by mutableStateOf(false)

    private var deferred: CompletableDeferred<Boolean>? = null

    /**
     * 挂起当前协程等用户过验证；true = 已过验证（会话已由 UI 层回写），false = 取消/超时/无 UI。
     * [note] 非空时作为本次弹窗顶部的说明文案，弹窗关闭后自动清空。
     */
    suspend fun await(url: String, note: String? = null): Boolean {
        if (!uiAttached || url.isBlank()) return false
        if (deferred != null) return false
        val mine = CompletableDeferred<Boolean>()
        deferred = mine
        pendingUrl = url
        pendingNote = note
        val solved = withTimeoutOrNull(AWAIT_TIMEOUT_MS) { mine.await() } ?: false
        if (deferred === mine) {
            deferred = null
            pendingUrl = null
            pendingNote = null
        }
        return solved
    }

    /** UI 层在验证完成（[solved] = true）或用户关闭弹窗（false）时调用。 */
    fun resolve(solved: Boolean) {
        pendingUrl = null
        pendingNote = null
        val mine = deferred
        deferred = null
        mine?.complete(solved)
    }

    private const val AWAIT_TIMEOUT_MS = 5 * 60 * 1000L
}
