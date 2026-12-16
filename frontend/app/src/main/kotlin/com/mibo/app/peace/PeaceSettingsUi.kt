package com.mibo.app.peace

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mibo.app.App
import com.mibo.app.ui.components.SectionTitle
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 嵌入设置页深处的「阅读保护」分组：
 * - 锁定态展示冷静期临时解锁入口（15 秒倒计时，主按钮优先「继续保持只读」）；
 * - 解锁态每秒刷新剩余时间，支持一键立刻回锁；
 * - 提供当前会话拦截记录查看。
 */
fun LazyListScope.peaceProtectionSection(
    onOpenUnlockDialog: () -> Unit,
    onOpenBlockedLog: () -> Unit,
) {
    item(key = "peace-protection-title") {
        SectionTitle("阅读保护")
    }
    item(key = "peace-protection-card") {
        val locked = PeacePolicy.isLocked()
        var remainSec by remember(locked) { mutableIntStateOf(PeacePolicy.remainingUnlockSeconds()) }
        LaunchedEffect(locked) {
            if (!locked) {
                while (true) {
                    val rem = PeacePolicy.remainingUnlockSeconds()
                    remainSec = rem
                    if (rem <= 0) {
                        App.toast("已自动恢复只读保护")
                        break
                    }
                    delay(1000L)
                }
            }
        }
        val statusSummary = if (locked) {
            "已锁定 · 拦截发博、评论、转发、私信发送、分享与带货跳端"
        } else {
            val mm = remainSec / 60
            val ss = remainSec % 60
            "临时解锁中 · 剩余 %02d:%02d（到期或重启自动回锁）".format(mm, ss)
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = CardDefaults.CornerRadius,
            insideMargin = PaddingValues(0.dp),
        ) {
            ArrowPreference(
                title = "微博Peace 只读模式",
                summary = statusSummary,
                endActions = {
                    Text(
                        text = if (locked) "已开启" else "点击回锁",
                        fontSize = 12.sp,
                        color = if (locked) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantActions,
                    )
                },
                onClick = {
                    if (locked) {
                        onOpenUnlockDialog()
                    } else {
                        PeacePolicy.lockNow()
                        App.toast("已恢复只读模式")
                    }
                },
            )
            ArrowPreference(
                title = "本次会话拦截记录",
                summary = if (PeacePolicy.blockedLog.isEmpty()) {
                    "暂无被拦截的写操作"
                } else {
                    "已拦截 ${PeacePolicy.blockedLog.size} 次主动输出请求"
                },
                onClick = onOpenBlockedLog,
            )
        }
    }
}

@Composable
fun PeaceUnlockCalmDownDialog(
    show: Boolean,
    onDismiss: () -> Unit,
) {
    if (!show) return

    var countdown by remember(show) { mutableIntStateOf(PeacePolicy.CALM_DOWN_SECONDS) }
    LaunchedEffect(show) {
        countdown = PeacePolicy.CALM_DOWN_SECONDS
        while (countdown > 0) {
            delay(1000L)
            countdown -= 1
        }
    }

    OverlayDialog(
        show = true,
        title = "临时解锁只读模式",
        summary = "解锁后将在 15 分钟后或重启应用时自动恢复只读；系统分享与带货跳端仍保持关闭。",
        onDismissRequest = onDismiss,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(
                    text = if (countdown > 0) "解锁 (${countdown}s)" else "临时解锁 15 分钟",
                    enabled = countdown == 0,
                    onClick = {
                        PeacePolicy.unlockTemporarily()
                        App.toast("已临时解锁 15 分钟，到期自动恢复只读")
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = "继续保持只读",
                    onClick = onDismiss,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
fun PeaceBlockedLogDialog(
    show: Boolean,
    onDismiss: () -> Unit,
) {
    if (!show) return

    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val records = PeacePolicy.blockedLog

    OverlayDialog(
        show = true,
        title = "本次会话拦截记录",
        onDismissRequest = onDismiss,
    ) {
        Column(Modifier.fillMaxWidth()) {
            if (records.isEmpty()) {
                Text(
                    text = "当前会话尚未拦截任何写操作。",
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceSecondary,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(records) { rec ->
                        Row(Modifier.fillMaxWidth()) {
                            Text(
                                text = fmt.format(Date(rec.timestampMs)),
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurfaceSecondary,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = rec.action,
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (records.isNotEmpty()) {
                    TextButton(
                        text = "清空记录",
                        onClick = { PeacePolicy.clearBlockedLog() },
                        modifier = Modifier.weight(1f),
                    )
                }
                TextButton(
                    text = "关闭",
                    onClick = onDismiss,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
