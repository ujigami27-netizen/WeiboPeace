package com.mibo.app.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mibo.app.App
import com.mibo.app.data.MessageItem
import com.mibo.app.data.chatPlainText
import com.mibo.app.data.formatWeiboTime
import com.mibo.app.data.shouldOfferLocalConversationDelete
import com.mibo.app.ui.NavState
import com.mibo.app.ui.pageContainerColor
import com.mibo.app.ui.Route
import com.mibo.app.ui.MiboIcons
import com.mibo.app.ui.components.Avatar
import com.mibo.app.ui.components.ConfirmDialog
import com.mibo.app.ui.components.EmptyState
import com.mibo.app.ui.components.ErrorState
import com.mibo.app.ui.components.LoadingState
import com.mibo.app.ui.components.navBottomPadding
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import kotlinx.coroutines.launch

/**
 * 消息页的列表与滚动状态，提升到主壳里持有，切去「微博」「我」再切回来时保留原位置与已加载内容。
 */
@Stable
class MessagesTabState {
    val listState = LazyListState()
    val items = mutableStateListOf<MessageItem>()
    var page by mutableIntStateOf(1)
        internal set
    var loading by mutableStateOf(false)
        internal set
    var refreshing by mutableStateOf(false)
        internal set
    var end by mutableStateOf(false)
        internal set
    var error by mutableStateOf<String?>(null)
        internal set
    var loaded by mutableStateOf(false)
        internal set

    // showRefresh 只给用户主动刷新用：进入页面时的静默加载不驱动下拉动画。
    suspend fun load(reset: Boolean, force: Boolean = false, showRefresh: Boolean = false) {
        if (loading) return
        loading = true
        if (reset && showRefresh) refreshing = true
        error = null
        try {
            val nextPage = if (reset) 1 else page
            val list = App.repo.messages(nextPage, force)
            if (reset) items.clear()
            val known = items.mapTo(HashSet()) { it.id.ifBlank { it.scheme } }
            list.forEach { item ->
                if (known.add(item.id.ifBlank { item.scheme })) items.add(item)
            }
            page = nextPage + 1
            if (list.isEmpty()) end = true
            loaded = true
            // 底栏「消息」红点的私信部分跟着这份现成列表走，不再单独打一次接口。
            App.syncDmUnread(items)
        } catch (t: Throwable) {
            error = t.message ?: "加载失败"
        } finally {
            loading = false
            refreshing = false
        }
    }
}

/** 会话键：群聊没有 uid，已读记录改用 gid 当键，否则所有群聊会挤在同一条记录里。 */
internal fun MessageItem.chatKey(): String =
    if (gid.isNotBlank()) "gid:$gid" else user?.id.orEmpty()

/**
 * 这条会话有没有没看的新消息：服务端没有已读接口，只能拿「上次点进去时这条会话的
 * 预览文字」比——服务端 unread 还亮着且预览变了就是新消息（行尾小点与底栏红点同款判定）。
 */
internal fun MessageItem.hasUnread(): Boolean =
    unread > 0 && App.store.chatSeen(chatKey()) != text

@Composable
fun MessagesScreen(
    nav: NavState,
    topInset: Dp,
    state: MessagesTabState = remember { MessagesTabState() },
) {
    val scope = rememberCoroutineScope()
    val items = state.items
    val listState = state.listState
    val pullState = rememberPullToRefreshState()
    var pendingDelete by remember { mutableStateOf<MessageItem?>(null) }
    var pendingLocalDelete by remember { mutableStateOf<Pair<MessageItem, String>?>(null) }

    // 首次进入消息页静默取最新数据：只换内容，不播放下拉动画；切回时保留已读位置。
    LaunchedEffect(state) {
        if (!state.loaded) state.load(true, force = true)
    }
    LaunchedEffect(listState, items.size) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { last ->
                if (last >= items.size - 2 && items.isNotEmpty() && !state.end) state.load(false)
            }
    }

    PullToRefresh(
        isRefreshing = state.refreshing,
        onRefresh = { scope.launch { state.load(true, force = true, showRefresh = true) } },
        modifier = Modifier.fillMaxSize(),
        pullToRefreshState = pullState,
        contentPadding = PaddingValues(top = topInset),
        refreshTexts = listOf("下拉刷新", "松开刷新", "刷新中…", "刷新完成"),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().scrollEndHaptic().overScrollVertical(),
            contentPadding = PaddingValues(
                top = topInset + 14.dp,
                bottom = 96.dp + navBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            if (!App.repo.guest) {
                item {
                    NotificationEntryRow { nav.push(Route.Notifications()) }
                }
            }
            if (items.isEmpty()) {
                item {
                    when {
                        state.loading || state.refreshing -> LoadingState()
                        state.error != null -> ErrorState(state.error!!) {
                            scope.launch { state.load(true, force = true, showRefresh = true) }
                        }
                        else -> EmptyState("还没有私信")
                    }
                }
            }
            itemsIndexed(items, key = { index, item -> "${item.id.ifBlank { item.scheme }}#$index" }) { index, item ->
                val uid = item.user?.id.orEmpty()
                val chatKey = item.chatKey()
                MessageRow(
                    item = item,
                    seen = !item.hasUnread(),
                    modifier = Modifier.testTag("message_row_$index"),
                    // 长按删除整段会话（群聊走 webim 删除，群不存在时改本地隐藏）。
                    onLongClick = if (item.gid.isNotBlank() || uid.isNotBlank()) {
                        { pendingDelete = item }
                    } else {
                        null
                    },
                ) {
                    App.store.markChatSeen(chatKey, item.text)
                    nav.push(
                        Route.Chat(
                            uid = uid,
                            name = item.user?.name.orEmpty(),
                            gid = item.gid,
                        ),
                    )
                }
            }
            if (items.isNotEmpty()) {
                item {
                    if (state.loading) LoadingState()
                    else if (state.end) Text(
                        "没有更多了",
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceSecondary,
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    )
                }
            }
        }
    }

    pendingDelete?.let { target ->
        val isGroup = target.gid.isNotBlank()
        ConfirmDialog(
            title = if (isGroup) "删除群聊会话" else "删除私信会话",
            message = if (isGroup) {
                "将删除「${target.user?.name.orEmpty()}」的群聊会话记录，删除后不可恢复。"
            } else {
                "将删除与「${target.user?.name.orEmpty()}」的全部私信记录，删除后不可恢复。"
            },
            confirmText = "删除",
            onDismiss = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                scope.launch {
                    runCatching {
                        App.repo.deleteConversation(target.user?.id.orEmpty(), target.gid)
                    }
                        .onSuccess { deleted ->
                            if (deleted) {
                                state.items.remove(target)
                                App.store.removeChatSeen(target.chatKey())
                                App.toast("已删除会话")
                            } else {
                                App.toast("当前登录方式不支持删除会话")
                            }
                        }
                        .onFailure { err ->
                            if (shouldOfferLocalConversationDelete(err, target.gid)) {
                                pendingLocalDelete =
                                    target to (err.message?.trim().orEmpty().ifBlank { "群不存在" })
                            } else {
                                App.toast(err.message ?: "删除失败")
                            }
                        }
                }
            },
        )
    }

    pendingLocalDelete?.let { (target, reason) ->
        ConfirmDialog(
            title = "群聊已不存在",
            message = "服务端提示「$reason」，无法从云端删除该会话。是否改为本地删除，使其不再显示在私信列表中？",
            confirmText = "本地删除",
            onDismiss = { pendingLocalDelete = null },
            onConfirm = {
                pendingLocalDelete = null
                App.store.hideConversation(target)
                state.items.remove(target)
                App.store.removeChatSeen(target.chatKey())
                App.toast("已从本地删除")
            },
        )
    }
}

/**
 * 消息页顶部固定的「通知」入口行（原底栏「消息」弹窗里的通知项移到这里）。
 * 通知任一类有没看过的时行尾亮红点（与底栏「消息」红点同款 8dp error 色），
 * 点进去看过后由 App.markNotificationTabSeen 的既有已读逻辑自动熄灭。
 */
@Composable
private fun NotificationEntryRow(onClick: () -> Unit) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(pageContainerColor())
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("messages_notifications_entry"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(46.dp)
                .background(scheme.surfaceContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(MiboIcons.Bell, "通知", Modifier.size(24.dp), tint = scheme.primary)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            "通知",
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
        )
        if (App.hasNotifUnread) {
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .size(8.dp)
                    // 未读点固定红色，不随强调色变化
                    .background(MiuixTheme.colorScheme.error, CircleShape),
            )
        }
    }
}

@Composable
private fun MessageRow(
    item: MessageItem,
    seen: Boolean,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(pageContainerColor())
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(item.user?.avatar, 46.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.user?.name.orEmpty(),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                Text(
                    formatWeiboTime(item.createdAt),
                    fontSize = 11.sp,
                    color = scheme.onSurfaceSecondary,
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                chatPlainText(item.text),
                fontSize = 13.sp,
                color = scheme.onSurfaceSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (item.unread > 0 && !seen) {
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(8.dp)
                    // 未读点固定红色，不随强调色变化
                    .background(MiuixTheme.colorScheme.error, CircleShape),
            )
        }
    }
}
