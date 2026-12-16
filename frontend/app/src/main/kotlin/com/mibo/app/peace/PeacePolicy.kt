package com.mibo.app.peace

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue

/**
 * 微博Peace 只读保护核心策略（纯内存态，绝不落盘）。
 *
 * 设计原则：
 * - 默认严格锁定，经由 UI + Repo + OkHttp 全局拦截器三层防线拦截所有主动对外输出（发博、编辑、评论、回复、转发、私信发送、媒体上传、超话签到、资料修改、网页举报）
 *   以及系统分享与电商带货跳端；
 * - 对齐 PiliPeace 止损原则：完整保留删自己微博/评论、调整微博可见范围、删私信会话、拉黑，以及浏览、点赞、收藏、关注/分组、投票与本地存图存视频；
 * - 仅在设置深处提供 15 秒冷静期后的 15 分钟纯内存临时解锁，到期或重启自动恢复只读。
 */
object PeacePolicy {
    const val UNLOCK_DURATION_MS: Long = 15L * 60L * 1000L
    const val CALM_DOWN_SECONDS: Int = 15
    const val MAX_BLOCKED_LOG: Int = 100

    /** 是否始终禁用系统分享面板与分享卡片出口。 */
    const val SHARE_ALWAYS_BLOCKED: Boolean = true

    /** 是否始终禁用电商带货自动跳端（京东/淘宝/天猫/唯品会/微博小店）。 */
    const val SHOP_JUMP_ALWAYS_BLOCKED: Boolean = true

    data class BlockedRecord(
        val timestampMs: Long,
        val action: String,
    )

    class ReadOnlyBlockedException(val action: String) :
        IllegalStateException("微博Peace 只读模式已拦截：$action")

    @Volatile
    private var clock: () -> Long = System::currentTimeMillis

    /** 解锁截止时间戳（毫秒）；<= 0 表示处于锁定状态。使用 Compose 状态以便 UI 即时响应。 */
    private var unlockUntilMs by mutableLongStateOf(0L)

    private val _blockedLog = mutableStateListOf<BlockedRecord>()
    val blockedLog: List<BlockedRecord> get() = _blockedLog

    /** 当前是否处于只读锁定态；若临时解锁已过期则自动回锁。 */
    fun isLocked(): Boolean {
        val until = unlockUntilMs
        if (until <= 0L) return true
        if (clock() >= until) {
            unlockUntilMs = 0L
            return true
        }
        return false
    }

    /** 当前是否允许写操作（[isLocked] 的反义）。 */
    fun isWritable(): Boolean = !isLocked()

    /** 若处于临时解锁态，返回剩余秒数；否则返回 0。 */
    fun remainingUnlockSeconds(): Int {
        val until = unlockUntilMs
        if (until <= 0L) return 0
        val remMs = until - clock()
        if (remMs <= 0L) {
            unlockUntilMs = 0L
            return 0
        }
        return ((remMs + 999L) / 1000L).toInt()
    }

    /** 启动纯内存临时解锁（默认 15 分钟）。 */
    fun unlockTemporarily(durationMs: Long = UNLOCK_DURATION_MS) {
        val safeDuration = durationMs.coerceIn(1_000L, UNLOCK_DURATION_MS)
        unlockUntilMs = clock() + safeDuration
    }

    /** 立即恢复只读锁定态。 */
    fun lockNow() {
        unlockUntilMs = 0L
    }

    /** 供数据层写方法调用：锁定态记录拦截并抛出 [ReadOnlyBlockedException]。 */
    fun requireWritable(action: String) {
        if (isLocked()) {
            recordBlocked(action)
            throw ReadOnlyBlockedException(action)
        }
    }

    /** 记录一条拦截事件（UI 兜底或数据层拦截共用）。 */
    fun recordBlocked(action: String) {
        synchronized(_blockedLog) {
            _blockedLog.add(0, BlockedRecord(timestampMs = clock(), action = action))
            while (_blockedLog.size > MAX_BLOCKED_LOG) {
                _blockedLog.removeAt(_blockedLog.lastIndex)
            }
        }
    }

    fun clearBlockedLog() {
        synchronized(_blockedLog) {
            _blockedLog.clear()
        }
    }

    /** 仅用于单元测试重置状态与注入时钟。 */
    internal fun resetForTest(clockProvider: () -> Long = System::currentTimeMillis) {
        clock = clockProvider
        unlockUntilMs = 0L
        clearBlockedLog()
    }
}
