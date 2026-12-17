package com.mibo.app.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * WebView 访客铸造的交接点，与 [CaptchaGate] 同构：数据层要全量访客 cookie 时调
 * [awaitMint] 挂起，UI 层（VisitorMintHost）监听 [requested] 用不可见 WebView 跑完
 * genvisitor2 → incarnate 流程，把铸到的 cookie 头经 [complete] 回传。
 *
 * 铸造必须在主线程且要有 Activity 窗口挂 WebView，数据层做不到，所以拆成两半；
 * 没有 UI 在场时立即返回 null，调用方按「拿不到全量访客身份」处理。
 */
object VisitorMintGate {

    /** 是否有一次铸造正在等 UI 层执行。 */
    var requested by mutableStateOf(false)
        private set

    /** 铸造宿主是否已挂载。 */
    var uiAttached by mutableStateOf(false)

    private var deferred: CompletableDeferred<String?>? = null

    /** 挂起等 UI 层铸造；返回完整 cookie 头，超时/无 UI/已有铸造在进行时返回 null。 */
    suspend fun awaitMint(): String? {
        if (!uiAttached) return null
        if (deferred != null) return null
        val mine = CompletableDeferred<String?>()
        deferred = mine
        requested = true
        val cookie = withTimeoutOrNull(AWAIT_TIMEOUT_MS) { mine.await() }
        if (deferred === mine) {
            deferred = null
            requested = false
        }
        return cookie
    }

    /** UI 层铸造结束时调用：[cookie] 是铸到的完整 cookie 头，失败传 null。 */
    fun complete(cookie: String?) {
        requested = false
        val mine = deferred
        deferred = null
        mine?.complete(cookie)
    }

    private const val AWAIT_TIMEOUT_MS = 30_000L
}
