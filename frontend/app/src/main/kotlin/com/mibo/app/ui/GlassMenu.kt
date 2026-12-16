package com.mibo.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.mibo.app.App
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassDropdownPopup
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 全局玻璃菜单宿主：使用 Miuix 官方 `GlassDropdownPopup` 与默认 `GlassPopupDefaults.visuals()`
 * （官方 `popupViewGlass` 材质 + 描边 + 阴影），无 backdrop 或低版本自动平滑回退官方实色。
 */
@Composable
fun GlassMenuHost() {
    val request = App.glassMenu
    var last by remember { mutableStateOf<App.GlassMenuRequest?>(null) }
    if (request != null) last = request
    val shown = request ?: last ?: return
    val backdrop = LocalBackdrop.current
    val glassActive = blurEffectsEnabled() && backdrop != null
    var drilled by remember(shown.id) { mutableStateOf<App.GlassMenuItem?>(null) }
    val container = LocalWindowInfo.current.containerSize
    val anchor = if (shown.anchorBounds == Rect.Zero) {
        val cx = container.width / 2f
        val cy = container.height / 2f
        Rect(cx, cy, cx, cy)
    } else {
        shown.anchorBounds
    }
    Box(Modifier.fillMaxSize()) {
        GlassDropdownPopup(
            show = request != null,
            onDismissRequest = { App.dismissGlassMenu() },
            anchorBounds = anchor,
            backdrop = if (glassActive) backdrop else null,
            sizing = GlassPopupSizing(maxHeight = 640.dp),
            visuals = GlassPopupDefaults.visuals(),
        ) {
            // 将全部条目包入单个 Column，避免 GlassPopupColumn 仅采样前 8 项固有高度。
            Column {
                val current = drilled
                if (current == null) {
                    shown.items.forEach { item ->
                        GlassMenuRow(item = item, onDrill = { drilled = it })
                    }
                } else {
                    GlassPopupItem(text = "返回", onClick = { drilled = null })
                    current.children.orEmpty().forEach { child ->
                        GlassMenuRow(item = child, onDrill = { drilled = it })
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassMenuRow(item: App.GlassMenuItem, onDrill: (App.GlassMenuItem) -> Unit) {
    val scheme = MiuixTheme.colorScheme
    GlassPopupItem(
        text = item.text,
        summary = item.summary,
        icon = item.icon,
        selected = item.selected,
        showArrow = item.children != null,
        contentColor = if (item.danger) scheme.error else scheme.onSurfaceContainer,
        onClick = {
            if (item.children != null) {
                onDrill(item)
            } else {
                App.dismissGlassMenu()
                item.onClick?.invoke()
            }
        },
    )
}

/** 点赞前确认宿主：使用 Miuix 官方 GlassDropdownPopup / GlassDialog 默认材质。 */
@Composable
fun LikeConfirmHost() {
    val request = App.likeConfirm
    var last by remember { mutableStateOf<App.LikeConfirmRequest?>(null) }
    if (request != null) last = request
    val shown = request ?: last ?: return
    val status = shown.status
    val backdrop = LocalBackdrop.current
    val glassActive = blurEffectsEnabled() && backdrop != null
    val name = status.user?.name?.takeIf { it.isNotBlank() } ?: "该微博"
    val text = status.plainText.replace('\n', ' ').take(60)
    val summary = if (text.isBlank()) "@$name" else "@$name：$text"
    val anchor = shown.anchor
    if (anchor != null && anchor != Rect.Zero) {
        Box(Modifier.fillMaxSize()) {
            GlassDropdownPopup(
                show = request != null,
                onDismissRequest = { App.resolveLikeConfirm(false) },
                anchorBounds = anchor,
                backdrop = if (glassActive) backdrop else null,
                visuals = GlassPopupDefaults.visuals(),
            ) {
                GlassPopupItem(
                    text = "点赞",
                    summary = summary,
                    onClick = { App.resolveLikeConfirm(true) },
                )
            }
        }
    } else {
        GlassDialog(
            show = request != null,
            onDismissRequest = { App.resolveLikeConfirm(false) },
            backdrop = if (glassActive) backdrop else null,
            title = "确认点赞？",
            summary = summary,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassDialogButton(
                    onClick = { App.resolveLikeConfirm(false) },
                    modifier = Modifier.weight(1f),
                ) { Text("取消") }
                GlassDialogButton(
                    onClick = { App.resolveLikeConfirm(true) },
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Primary,
                ) { Text("点赞") }
            }
        }
    }
}

/** 收藏前确认宿主：使用 Miuix 官方 GlassDropdownPopup / GlassDialog 默认材质。 */
@Composable
fun FavConfirmHost() {
    val request = App.favConfirm
    var last by remember { mutableStateOf<App.FavConfirmRequest?>(null) }
    if (request != null) last = request
    val shown = request ?: last ?: return
    val status = shown.status
    val backdrop = LocalBackdrop.current
    val glassActive = blurEffectsEnabled() && backdrop != null
    val name = status.user?.name?.takeIf { it.isNotBlank() } ?: "该微博"
    val text = status.plainText.replace('\n', ' ').take(60)
    val summary = if (text.isBlank()) "@$name" else "@$name：$text"
    val anchor = shown.anchor
    if (anchor != null && anchor != Rect.Zero) {
        Box(Modifier.fillMaxSize()) {
            GlassDropdownPopup(
                show = request != null,
                onDismissRequest = { App.resolveFavConfirm(false) },
                anchorBounds = anchor,
                backdrop = if (glassActive) backdrop else null,
                visuals = GlassPopupDefaults.visuals(),
            ) {
                GlassPopupItem(
                    text = "收藏",
                    summary = summary,
                    onClick = { App.resolveFavConfirm(true) },
                )
            }
        }
    } else {
        GlassDialog(
            show = request != null,
            onDismissRequest = { App.resolveFavConfirm(false) },
            backdrop = if (glassActive) backdrop else null,
            title = "确认收藏？",
            summary = summary,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassDialogButton(
                    onClick = { App.resolveFavConfirm(false) },
                    modifier = Modifier.weight(1f),
                ) { Text("取消") }
                GlassDialogButton(
                    onClick = { App.resolveFavConfirm(true) },
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Primary,
                ) { Text("收藏") }
            }
        }
    }
}
