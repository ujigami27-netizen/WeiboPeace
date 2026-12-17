package com.mibo.app.ui.components

import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.text.Editable
import android.text.InputFilter
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.DynamicDrawableSpan
import android.text.style.ImageSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import com.mibo.app.App
import com.mibo.app.data.ComposerTrigger
import com.mibo.app.data.FallbackWeiboEmojiSections
import com.mibo.app.data.Pic
import com.mibo.app.data.StatusMemory
import com.mibo.app.data.FollowGroup
import com.mibo.app.data.TopicSuggestion
import com.mibo.app.data.User
import com.mibo.app.data.WeiboEmoji
import com.mibo.app.data.WeiboEmojiBitmaps
import com.mibo.app.data.WeiboVisibility
import com.mibo.app.data.applyComposerReplacement
import com.mibo.app.data.detectComposerTrigger
import com.mibo.app.ui.MiboIcons
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.icon.extended.Community
import top.yukonga.miuix.kmp.icon.extended.Contacts
import top.yukonga.miuix.kmp.icon.extended.ContactsCircle
import top.yukonga.miuix.kmp.icon.extended.Favorites
import top.yukonga.miuix.kmp.icon.extended.GridView
import top.yukonga.miuix.kmp.icon.extended.Image
import top.yukonga.miuix.kmp.icon.extended.Lock
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val emojiCodePattern = Regex("\\[[^\\]]+\\]")

@Stable
class ComposerInputState internal constructor(
    initialText: String,
    initialCursor: Int = initialText.length,
) {
    internal var editText: EmojiSpanEditText? = null

    var text by mutableStateOf(initialText)
        internal set

    var cursor by mutableIntStateOf(initialCursor.coerceIn(0, initialText.length))
        internal set

    fun insert(code: String, cursorBack: Int = 0) {
        val edit = editText
        if (edit == null) {
            text += code
            cursor = (text.length - cursorBack).coerceIn(0, text.length)
            return
        }
        val editable = edit.text ?: return
        val start = edit.selectionStart.coerceIn(0, editable.length)
        val end = edit.selectionEnd.coerceIn(start, editable.length)
        editable.replace(start, end, code)
        val nextPos = (start + code.length - cursorBack).coerceIn(0, editable.length)
        edit.setSelection(nextPos)
        cursor = nextPos
    }

    fun replaceTrigger(trigger: ComposerTrigger, chosenValue: String) {
        val edit = editText
        if (edit == null) {
            val (next, nextCursor) = applyComposerReplacement(text, trigger, chosenValue)
            text = next
            cursor = nextCursor
            return
        }
        val editable = edit.text ?: return
        val start = trigger.replaceStart.coerceIn(0, editable.length)
        val end = trigger.replaceEnd.coerceIn(start, editable.length)
        val token = when (trigger) {
            is ComposerTrigger.Mention -> "@${chosenValue.trim().removePrefix("@")} "
            is ComposerTrigger.Topic -> "#${chosenValue.trim().trim('#')}# "
        }
        editable.replace(start, end, token)
        val nextPos = (start + token.length).coerceIn(0, editable.length)
        edit.setSelection(nextPos)
        cursor = nextPos
    }

    fun focus() {
        val edit = editText ?: return
        edit.requestFocus()
        edit.post {
            val imm = edit.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            @Suppress("DEPRECATION")
            imm?.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun clearFocus() {
        val edit = editText ?: return
        edit.clearFocus()
        val imm = edit.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(edit.windowToken, 0)
    }
}

@Composable
fun rememberComposerInputState(
    initialText: String = "",
    initialCursor: Int = initialText.length,
): ComposerInputState =
    remember { ComposerInputState(initialText, initialCursor) }

/**
 * 编辑层草稿暂存（仅内存、按目标 key）：输入状态只活在编辑层的 remember 里，层一旦离开组合就没了，
 * 所以误触关闭后同一目标重开要靠这里恢复。发送成功或点 ✕ 明确放弃时清除；key 由调用点按目标 id
 * 给出，不同目标互不串草稿。
 */
internal object ComposerDraftStore {
    private val drafts = HashMap<String, String>()

    @Synchronized
    fun get(key: String): String? = drafts[key]

    @Synchronized
    fun put(key: String, text: String) {
        if (text.isEmpty()) drafts.remove(key) else drafts[key] = text
    }

    @Synchronized
    fun clear(key: String) {
        drafts.remove(key)
    }
}

@Composable
fun ComposerBottomSheet(
    title: String,
    hint: String,
    submitText: String = "发布",
    initialText: String = "",
    initialCursor: Int? = null,
    draftKey: String? = null,
    allowEmpty: Boolean = false,
    showVisibility: Boolean = false,
    maxLength: Int = 500,
    maxImages: Int = 0,
    /** 已有的原图（编辑微博用）：只展示、不可增删，保存时由调用方按 pid 原样回传。 */
    lockedPics: List<Pic> = emptyList(),
    onDismiss: () -> Unit,
    onSubmit: suspend (String, List<Uri>, WeiboVisibility) -> Boolean,
) {
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val restoredDraft = remember(draftKey) { draftKey?.let { ComposerDraftStore.get(it) } }
    // 有草稿时光标回末尾续写；无草稿才用调用方给的初始光标（转发链预填时置于开头）。
    val input = rememberComposerInputState(
        restoredDraft ?: initialText,
        if (restoredDraft != null) (restoredDraft ?: initialText).length
        else initialCursor ?: initialText.length,
    )

    LaunchedEffect(input.text) {
        if (draftKey != null) ComposerDraftStore.put(draftKey, input.text)
    }
    var images by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var emojiPanel by remember { mutableStateOf(false) }
    var visibility by remember { mutableStateOf<WeiboVisibility>(WeiboVisibility.Public) }
    var visibilityDialog by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }

    val singleImagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null && maxImages > 0) {
            images = listOf(uri)
        }
    }
    val multiImagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxImages.coerceAtLeast(2)),
    ) { uris ->
        if (uris.isNotEmpty() && maxImages > 0) {
            images = (images + uris).distinct().take(maxImages)
        }
    }

    fun pickImages() {
        if (maxImages <= 0 || submitting) return
        emojiPanel = false
        val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        if (maxImages == 1) {
            singleImagePicker.launch(request)
        } else {
            multiImagePicker.launch(request)
        }
    }

    var shown by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    var afterExit by remember { mutableStateOf<(() -> Unit)?>(null) }

    LaunchedEffect(Unit) {
        shown = true
        delay(80)
        if (!closing && !emojiPanel) input.focus()
    }

    fun leave(next: () -> Unit) {
        if (closing) return
        closing = true
        input.clearFocus()
        focusManager.clearFocus()
        afterExit = next
        shown = false
    }

    val activeTrigger = remember(input.text, input.cursor, emojiPanel) {
        if (emojiPanel) null else detectComposerTrigger(input.text, input.cursor)
    }

    val density = LocalDensity.current
    val keyboard = with(density) { WindowInsets.ime.getBottom(density).toDp() }
    val keyboardGapProgress = (keyboard / ComposerPanel.KeyboardGapRange).coerceIn(0f, 1f)
    val bottomGap = ComposerPanel.BottomInset +
        (ComposerPanel.KeyboardBottomInset - ComposerPanel.BottomInset) * keyboardGapProgress

    val canSubmit = !submitting && (allowEmpty || input.text.isNotBlank() || images.isNotEmpty())

    OverlayBottomSheet(
        show = shown,
        // Miuix 没有 showDragHandle / panelPaddingBottom：拖拽柄用透明色隐藏，
        // 底部留白由 insideMargin.height（即 bottomGap）承担，与原 panelPaddingBottom = 0 等价。
        dragHandleColor = Color.Transparent,
        backgroundColor = ComposerPanel.panelColor(),
        insideMargin = DpSize(ComposerPanel.SideInset, bottomGap),
        allowDismiss = !submitting,
        onDismissRequest = { if (!submitting) leave(onDismiss) },
        onDismissFinished = { afterExit?.invoke() },
    ) {
        BackHandler(enabled = shown && !closing) {
            when {
                visibilityDialog -> visibilityDialog = false
                emojiPanel -> emojiPanel = false
                !submitting -> leave(onDismiss)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = ComposerPanel.ToolbarHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CloseCapsule(onClick = {
                if (!submitting) {
                    // ✕ 是明确放弃：草稿一并清掉；点层外/返回键关掉属误触，草稿保留待重开恢复。
                    if (draftKey != null) ComposerDraftStore.clear(draftKey)
                    leave(onDismiss)
                }
            })
            Text(
                text = title,
                style = MiuixTheme.textStyles.body1,
                fontWeight = FontWeight.Bold,
                color = MiuixTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
            )
            Spacer(Modifier.width(60.dp))
        }
        Spacer(Modifier.height(ComposerPanel.ToolbarToBodyGap))

        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val belowField = (if (images.isNotEmpty() || lockedPics.isNotEmpty()) ComposerPanel.MediaPreviewHeight else 0.dp) +
                (if (activeTrigger != null) ComposerPanel.SuggestHeight else 0.dp) +
                (if (emojiPanel) ComposerPanel.EmojiHeight else 0.dp) +
                ComposerPanel.ToolsGap + ComposerPanel.ToolsHeight +
                ComposerPanel.ActionGap + ComposerPanel.ActionHeight
            val editorMax = (maxHeight - belowField).coerceAtLeast(ComposerPanel.MinEditorHeight)
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = editorMax)
                    .squircleSurface(
                        color = ComposerPanel.surfaceColor(),
                        cornerRadius = ComposerPanel.EditorRadius,
                    ),
            ) {
                ComposerEditText(
                    state = input,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .padding(horizontal = 12.dp),
                    hint = hint,
                    maxCount = maxLength,
                    minLines = 2,
                    maxLines = 5,
                    textStyle = MiuixTheme.textStyles.body1,
                    onFocused = { emojiPanel = false },
                )
                Text(
                    text = "${input.text.length}/$maxLength",
                    style = trimmedLineHeight,
                    fontSize = 12.sp,
                    lineHeight = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceSecondary,
                    modifier = Modifier
                        .align(Alignment.End)
                        .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                )
            }
        }

        if (images.isNotEmpty()) {
            ComposerImageStrip(
                images = images,
                enabled = !submitting,
                onRemove = { uri -> images = images - uri },
                onPreviewClick = ::pickImages,
            )
        }

        if (lockedPics.isNotEmpty()) {
            LockedPicStrip(pics = lockedPics)
        }

        if (activeTrigger != null) {
            ComposerSuggestPanel(
                trigger = activeTrigger,
                modifier = Modifier.padding(top = 8.dp),
                onPickMention = { user -> input.replaceTrigger(activeTrigger, user.name) },
                onPickTopic = { topic -> input.replaceTrigger(activeTrigger, topic.title) },
            )
        }

        if (emojiPanel) {
            WeiboEmojiPanel(
                modifier = Modifier
                    .height(212.dp)
                    .padding(top = 8.dp),
                onPick = { emoji -> input.insert(emoji.phrase) },
            )
        }

        Spacer(Modifier.height(ComposerPanel.ToolsGap))
        Row(
            Modifier
                .fillMaxWidth()
                .height(ComposerPanel.ToolsHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (maxImages > 0) {
                ToolbarIcon(
                    icon = MiuixIcons.Image,
                    selected = images.isNotEmpty(),
                    enabled = !submitting,
                    modifier = Modifier.testTag("composer_image"),
                    onClick = ::pickImages,
                )
                Spacer(Modifier.width(8.dp))
            }
            ToolbarIcon(MiboIcons.Emoji, selected = emojiPanel, enabled = !submitting) {
                emojiPanel = !emojiPanel
                if (emojiPanel) {
                    input.clearFocus()
                    focusManager.clearFocus()
                } else {
                    input.focus()
                }
            }
            Spacer(Modifier.width(8.dp))
            ToolbarIcon(MiboIcons.At, selected = activeTrigger is ComposerTrigger.Mention, enabled = !submitting) {
                emojiPanel = false
                input.insert("@")
                input.focus()
            }
            Spacer(Modifier.width(8.dp))
            ToolbarIcon(MiboIcons.Topic, selected = activeTrigger is ComposerTrigger.Topic, enabled = !submitting) {
                emojiPanel = false
                input.insert("##", cursorBack = 1)
                input.focus()
            }
            Spacer(Modifier.weight(1f))
            if (showVisibility) {
                VisibilityPill(visibility = visibility) {
                    if (!submitting) {
                        input.clearFocus()
                        focusManager.clearFocus()
                        visibilityDialog = true
                    }
                }
            }
        }

        Spacer(Modifier.height(ComposerPanel.ActionGap))
        ActionCapsule(
            text = if (submitting) "发送中…" else submitText,
            enabled = canSubmit,
            onClick = {
                if (submitting) return@ActionCapsule
                submitting = true
                scope.launch {
                    val ok = onSubmit(input.text.trim(), images, visibility)
                    submitting = false
                    if (ok) {
                        if (draftKey != null) ComposerDraftStore.clear(draftKey)
                        leave(onDismiss)
                    }
                }
            },
        )
    }

    if (visibilityDialog) {
        VisibilityPickerDialog(
            selected = visibility,
            onPick = {
                visibility = it
                visibilityDialog = false
                if (!emojiPanel) input.focus()
            },
            onDismiss = {
                visibilityDialog = false
                if (!emojiPanel) input.focus()
            },
        )
    }
}

@Composable
fun ComposerSuggestPanel(
    trigger: ComposerTrigger,
    modifier: Modifier = Modifier,
    onPickMention: (User) -> Unit,
    onPickTopic: (TopicSuggestion) -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    var loading by remember { mutableStateOf(false) }
    var users by remember { mutableStateOf<List<User>>(emptyList()) }
    var topics by remember { mutableStateOf<List<TopicSuggestion>>(emptyList()) }

    LaunchedEffect(trigger) {
        loading = true
        if (trigger.query.isNotBlank()) delay(150)
        try {
            when (trigger) {
                is ComposerTrigger.Mention -> {
                    users = App.repo.mentionCandidates(trigger.query)
                    topics = emptyList()
                }
                is ComposerTrigger.Topic -> {
                    topics = App.repo.topicCandidates(trigger.query)
                    users = emptyList()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            users = emptyList()
            topics = emptyList()
        } finally {
            loading = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 160.dp)
            .squircleSurface(
                color = ComposerPanel.surfaceColor(),
                cornerRadius = 16.dp,
            )
            .scrollEndHaptic()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 4.dp),
    ) {
        when (trigger) {
            is ComposerTrigger.Mention -> {
                if (loading && users.isEmpty()) {
                    SuggestHintRow("正在查找好友…")
                } else if (users.isEmpty()) {
                    SuggestHintRow(if (trigger.query.isBlank()) "暂无关注好友，输入昵称搜索" else "没有找到「${trigger.query}」")
                } else {
                    users.forEach { user ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPickMention(user) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Avatar(user.avatar, 28.dp, verifiedKind = user.verifiedKind)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = user.name,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = scheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (user.description.isNotBlank()) {
                                    Text(
                                        text = user.description,
                                        fontSize = 11.sp,
                                        color = scheme.onSurfaceSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            is ComposerTrigger.Topic -> {
                if (loading && topics.isEmpty()) {
                    SuggestHintRow("正在搜索话题…")
                } else if (topics.isEmpty()) {
                    SuggestHintRow("输入关键词添加 #话题#")
                } else {
                    topics.forEach { topic ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPickTopic(topic) }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = MiboIcons.Topic,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = scheme.primary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "#${topic.title}#",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (topic.desc.isNotBlank()) {
                                    Text(
                                        text = topic.desc,
                                        fontSize = 11.sp,
                                        color = scheme.onSurfaceSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestHintRow(message: String) {
    Text(
        text = message,
        fontSize = 12.sp,
        color = MiuixTheme.colorScheme.onSurfaceSecondary,
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
    )
}

private fun visibilityIcon(visibility: WeiboVisibility): ImageVector = when (visibility) {
    WeiboVisibility.Public -> MiuixIcons.Community
    WeiboVisibility.Fans -> MiuixIcons.ContactsCircle
    WeiboVisibility.Circle -> MiuixIcons.Contacts
    WeiboVisibility.CloseFriends -> MiuixIcons.Favorites
    is WeiboVisibility.Group -> MiuixIcons.GridView
    WeiboVisibility.Self -> MiuixIcons.Lock
    // 兜底：sealed when 编译期已穷尽，但运行期一旦传入 null 或未知子类型，
    // 无 else 会抛 NoWhenBranchMatchedException（#314 堆栈抛点）。
    // 对话框图标绝不能因此闪退，退回默认「公开」图标。
    else -> MiuixIcons.Community
}

@Composable
fun VisibilityPill(
    visibility: WeiboVisibility,
    onClick: () -> Unit,
) {
    val capsuleShape = rememberComposerCapsuleShape()
    val scheme = MiuixTheme.colorScheme
    val active = visibility != WeiboVisibility.Public
    val icon = visibilityIcon(visibility)
    Row(
        modifier = Modifier
            .clip(capsuleShape)
            .background(if (active) scheme.secondaryContainer else ComposerPanel.surfaceColor())
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = "可见范围",
            modifier = Modifier.size(15.dp),
            tint = if (active) scheme.onSecondaryContainer else scheme.onSurfaceSecondary,
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = visibility.label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (active) scheme.onSecondaryContainer else scheme.onSurfaceSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 120.dp),
        )
    }
}

@Composable
fun VisibilityPickerDialog(
    selected: WeiboVisibility,
    onPick: (WeiboVisibility) -> Unit,
    onDismiss: () -> Unit,
    // 事后修改可见范围复用本弹窗时传 modifyEntries 并关掉分组区：
    // modifyVisible 改不了密友与指定分组，给了选项也只会失败。
    options: List<WeiboVisibility> = WeiboVisibility.entries,
    showGroups: Boolean = true,
) {
    val scheme = MiuixTheme.colorScheme
    val rowShape = remember { RoundedCornerShape(14.dp) }
    // 探针定案（2026-12-08）：点开必闪退，死点在对话框内容组合里第一行选项进入
    // 组合之前——内容 lambda 已开始、分组已加载，唯独首行自身的第一条语句没跑到。
    // 这一段里只剩两件依赖组合上下文的事：给首行求图标（符号图标转 ImageVector）
    // 和行内读 MiuixTheme.colorScheme。两件都提前到对话框本层组合里做完（与底部
    // 「公开」pill 同一组合上下文，pill 一直正常），结果当普通参数传进内容，
    // 内容组合里不再做这两件事。
    val fixedOptionIcons = remember(options) {
        options.map { option -> option to visibilityIcon(option) }
    }
    val groupRowIcon = remember { MiuixIcons.GridView }
    val selectedRowIcon = remember { MiuixIcons.Ok }
    val isGuest = App.repo.guest
    var groups by remember { mutableStateOf<List<FollowGroup>>(emptyList()) }
    var groupsLoading by remember { mutableStateOf(showGroups && !isGuest) }
    var groupsError by remember { mutableStateOf(false) }
    var reloadNonce by remember { mutableIntStateOf(0) }

    // 开关用与全应用其他 OverlayDialog 一致的自管理式：挂载后自己翻开，
    // 关闭动画走完（onDismissFinished）再把选择结果递给调用方，并补上其他
    // 对话框都传的 outsideMargin。（此前是全应用唯一由外部 show 直接驱动、
    // 且常驻组合的 OverlayDialog；改自管理后真机仍闪退，才有了上面的探针定案。）
    var show by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<WeiboVisibility?>(null) }
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { show = true }

    LaunchedEffect(isGuest, reloadNonce) {
        if (!showGroups || isGuest) {
            groups = emptyList()
            groupsLoading = false
            groupsError = false
            return@LaunchedEffect
        }
        groupsLoading = true
        groupsError = false
        try {
            groups = App.repo.followGroups(force = reloadNonce > 0)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            groupsError = true
        } finally {
            groupsLoading = false
        }
    }

    OverlayDialog(
        show = show,
        title = "谁可以看",
        outsideMargin = DpSize(16.dp, 8.dp),
        onDismissRequest = { show = false },
        onDismissFinished = {
            if (!settled) {
                settled = true
                val value = picked
                if (value != null) onPick(value) else onDismiss()
            }
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            fixedOptionIcons.forEach { (option, icon) ->
                VisibilityOptionRow(
                    icon = icon,
                    label = option.label,
                    summary = option.summary,
                    selected = option == selected,
                    rowShape = rowShape,
                    scheme = scheme,
                    selectedIcon = selectedRowIcon,
                    onClick = {
                        picked = option
                        show = false
                    },
                )
            }
            if (showGroups && !isGuest) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    color = scheme.dividerLine,
                )
                Text(
                    text = "指定分组可见",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurfaceSecondary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
                when {
                    groupsLoading -> Text(
                        text = "正在加载关注分组…",
                        fontSize = 12.sp,
                        color = scheme.onSurfaceSecondary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                    groupsError -> Text(
                        text = "关注分组加载失败，轻点重试",
                        fontSize = 12.sp,
                        color = scheme.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(rowShape)
                            .clickable { reloadNonce++ }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                    groups.isEmpty() -> Text(
                        text = "暂无自建关注分组",
                        fontSize = 12.sp,
                        color = scheme.onSurfaceSecondary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                    else -> groups.forEach { group ->
                        val option = WeiboVisibility.Group(listId = group.gid, groupName = group.title)
                        val isSelected = selected is WeiboVisibility.Group && selected.listId == group.gid
                        VisibilityOptionRow(
                            icon = groupRowIcon,
                            label = group.title,
                            summary = option.summary,
                            selected = isSelected,
                            rowShape = rowShape,
                            scheme = scheme,
                            selectedIcon = selectedRowIcon,
                            onClick = {
                                picked = option
                                show = false
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VisibilityOptionRow(
    icon: ImageVector,
    label: String,
    summary: String,
    selected: Boolean,
    rowShape: Shape,
    scheme: Colors,
    selectedIcon: ImageVector,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = if (selected) scheme.primary else scheme.onSurface,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = label,
                style = MiuixTheme.textStyles.body1,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = summary,
                fontSize = 12.sp,
                color = scheme.onSurfaceSecondary,
            )
        }
        if (selected) {
            Icon(
                imageVector = selectedIcon,
                contentDescription = "已选择",
                modifier = Modifier.size(20.dp),
                tint = scheme.primary,
            )
        }
    }
}

@Composable
fun WeiboEmojiPanel(
    modifier: Modifier = Modifier,
    onPick: (WeiboEmoji) -> Unit,
) {
    var sections by remember { mutableStateOf(FallbackWeiboEmojiSections) }
    var selectedSection by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        val loaded = App.repo.emotions()
        if (loaded.isNotEmpty()) {
            sections = loaded
            selectedSection = 0
        }
    }

    val safeIndex = selectedSection.coerceIn(0, (sections.size - 1).coerceAtLeast(0))
    val items = sections.getOrNull(safeIndex)?.items.orEmpty()
    val hasImages = remember(items) { items.any { it.url.isNotBlank() } }
    val isPureUnicode = remember(items) { items.isNotEmpty() && !hasImages && !items.first().phrase.startsWith("[") }
    val columns = if (hasImages || isPureUnicode) 7 else 4
    val mediaCellShape = remember { RoundedCornerShape(8.dp) }
    val chipCellShape = remember { RoundedCornerShape(10.dp) }

    Column(modifier.fillMaxWidth()) {
        // Miuix 无 ChipTabGroup，改用 TabRow（tabs 为纯文本列表）。
        TabRow(
            tabs = sections.map { it.label },
            selectedTabIndex = safeIndex,
            onTabSelected = { selectedSection = it },
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(6.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .scrollEndHaptic()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items.chunked(columns).forEach { row ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    row.forEach { emoji ->
                        if (emoji.url.isNotBlank()) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(mediaCellShape)
                                    .clickable { onPick(emoji) }
                                    .padding(vertical = 5.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                AsyncImage(
                                    model = emoji.url,
                                    contentDescription = emoji.phrase,
                                    modifier = Modifier.size(30.dp),
                                    onSuccess = { state ->
                                        WeiboEmojiBitmaps.cacheFromCoil(emoji.phrase, state.result.image)
                                    },
                                )
                            }
                        } else if (isPureUnicode) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(mediaCellShape)
                                    .clickable { onPick(emoji) }
                                    .padding(vertical = 5.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(emoji.phrase, fontSize = 22.sp)
                            }
                        } else {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(chipCellShape)
                                    .background(ComposerPanel.surfaceColor())
                                    .clickable { onPick(emoji) }
                                    .padding(horizontal = 4.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = emoji.phrase.removeSurrounding("[", "]"),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun ComposerEditText(
    state: ComposerInputState,
    modifier: Modifier = Modifier,
    hint: String = "",
    maxCount: Int = 500,
    minLines: Int = 2,
    maxLines: Int = 5,
    textStyle: TextStyle = MiuixTheme.textStyles.body1,
    onFocused: (() -> Unit)? = null,
) {
    val textColor = MiuixTheme.colorScheme.onSurface.toArgb()
    val hintColor = MiuixTheme.colorScheme.onSurfaceSecondary.toArgb()
    val fontSizeSp = textStyle.fontSize.let { if (it.type == TextUnitType.Sp) it.value else 16f }
    val emojiSizePx = with(LocalDensity.current) { (fontSizeSp * 1.2f).sp.toPx() }.toInt().coerceAtLeast(16)
    val currentOnFocused by rememberUpdatedState(onFocused)

    LaunchedEffect(state.text, emojiSizePx) {
        val codes = emojiCodePattern.findAll(state.text).map { it.value }.distinct().toList()
        if (codes.isEmpty()) return@LaunchedEffect
        if (codes.any { !WeiboEmojiBitmaps.hasUrl(it) }) {
            App.repo.emotions()
        }
        var changed = false
        for (code in codes) {
            if (WeiboEmojiBitmaps.getCached(code) != null || WeiboEmojiBitmaps.hasFailed(code)) continue
            // 加载成功要把占位换成真图；刚标记失败也要重绘，把占位撤掉露出文字。
            if (WeiboEmojiBitmaps.ensureLoaded(code) || WeiboEmojiBitmaps.hasFailed(code)) {
                changed = true
            }
        }
        if (changed) {
            state.editText?.reRenderEmoji(emojiSizePx)
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            EmojiSpanEditText(context).apply {
                val verticalPadding = (10 * resources.displayMetrics.density).toInt()
                setBackgroundColor(AndroidColor.TRANSPARENT)
                gravity = Gravity.TOP or Gravity.START
                inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                    android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                imeOptions = EditorInfo.IME_FLAG_NO_ENTER_ACTION
                setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp)
                setLineSpacing(0f, 1.158f)
                setTextColor(textColor)
                setHintTextColor(hintColor)
                this.hint = hint
                this.minLines = minLines
                this.maxLines = maxLines
                filters = arrayOf(InputFilter.LengthFilter(maxCount))
                setPadding(0, verticalPadding, 0, verticalPadding)
                isFocusableInTouchMode = true
                includeFontPadding = false
                setText(state.text)
                setSelection(state.cursor.coerceIn(0, state.text.length))
                reRenderEmoji(emojiSizePx)
                onCursorMoved = { pos -> state.cursor = pos }
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) {
                        if (s == null) return
                        state.text = s.toString()
                        state.cursor = selectionStart.coerceIn(0, s.length)
                        renderEmojiSpans(s, emojiSizePx)
                    }
                })
                setOnFocusChangeListener { _, focused ->
                    if (focused) currentOnFocused?.invoke()
                }
                state.editText = this
            }
        },
        update = { view ->
            view.setTextColor(textColor)
            view.setHintTextColor(hintColor)
            if (view.text.toString() != state.text) {
                val caret = view.selectionStart.coerceAtLeast(0)
                view.setText(state.text)
                view.setSelection(caret.coerceAtMost(view.text.length))
                view.reRenderEmoji(emojiSizePx)
            }
            state.editText = view
        },
    )

    DisposableEffect(state) {
        onDispose { state.editText = null }
    }
}

private class EmojiImageSpan(
    drawable: Drawable,
    val phrase: String,
    val sizePx: Int,
    val isPlaceholder: Boolean,
) : ImageSpan(drawable, DynamicDrawableSpan.ALIGN_CENTER)

private data class DesiredEmojiSpan(
    val start: Int,
    val end: Int,
    val phrase: String,
    val drawable: Drawable,
    val isPlaceholder: Boolean,
)

/**
 * 表情图 span 按差分更新：没变的 span 原样留着，只增删真正变了的，避免每次敲字都把全部
 * 表情 span 拆掉重建造成闪烁。图还没下好的表情先用同尺寸透明占位把位置占住，
 * 下好后原地换真图，文字不会先以 `[doge]` 样子出现、加载完再跳成图。
 */
internal fun EditText.renderEmojiSpans(editable: Editable?, sizePx: Int) {
    if (editable == null) return
    runCatching {
        if (editable.isEmpty()) {
            editable.getSpans(0, 0, ImageSpan::class.java).forEach(editable::removeSpan)
            return
        }
        val desired = ArrayList<DesiredEmojiSpan>()
        for (match in emojiCodePattern.findAll(editable)) {
            val cached = WeiboEmojiBitmaps.getCached(match.value)
            val (drawable, isPlaceholder) = when {
                cached != null -> BitmapDrawable(resources, cached).apply {
                    setBounds(0, 0, sizePx, sizePx)
                } to false
                WeiboEmojiBitmaps.hasUrl(match.value) && !WeiboEmojiBitmaps.hasFailed(match.value) ->
                    ColorDrawable(AndroidColor.TRANSPARENT).apply {
                        setBounds(0, 0, sizePx, sizePx)
                    } to true
                else -> continue
            }
            desired += DesiredEmojiSpan(
                start = match.range.first,
                end = match.range.last + 1,
                phrase = match.value,
                drawable = drawable,
                isPlaceholder = isPlaceholder,
            )
        }
        val existing = editable.getSpans(0, editable.length, ImageSpan::class.java)
        val existingSorted = existing.sortedBy { editable.getSpanStart(it) }
        val unchanged = existingSorted.size == desired.size && existingSorted.indices.all { idx ->
            val span = existingSorted[idx] as? EmojiImageSpan ?: return@all false
            val target = desired[idx]
            span.phrase == target.phrase &&
                span.sizePx == sizePx &&
                span.isPlaceholder == target.isPlaceholder &&
                editable.getSpanStart(span) == target.start &&
                editable.getSpanEnd(span) == target.end
        }
        if (unchanged) return

        val reusableByKey = HashMap<Triple<Int, Int, String>, EmojiImageSpan>()
        for (span in existing) {
            val emojiSpan = span as? EmojiImageSpan
            if (emojiSpan != null && emojiSpan.sizePx == sizePx) {
                val start = editable.getSpanStart(emojiSpan)
                val end = editable.getSpanEnd(emojiSpan)
                val key = Triple(start, end, emojiSpan.phrase)
                val matchTarget = desired.firstOrNull {
                    it.start == start && it.end == end && it.phrase == emojiSpan.phrase && it.isPlaceholder == emojiSpan.isPlaceholder
                }
                if (matchTarget != null && key !in reusableByKey) {
                    reusableByKey[key] = emojiSpan
                    continue
                }
            }
            editable.removeSpan(span)
        }
        for (target in desired) {
            val key = Triple(target.start, target.end, target.phrase)
            if (key in reusableByKey) continue
            editable.setSpan(
                EmojiImageSpan(target.drawable, target.phrase, sizePx, target.isPlaceholder),
                target.start,
                target.end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
    }
}

private fun emojiRangeAt(text: CharSequence, offset: Int): IntRange? {
    for (match in emojiCodePattern.findAll(text)) {
        if (WeiboEmojiBitmaps.getCached(match.value) == null && !WeiboEmojiBitmaps.hasUrl(match.value)) continue
        if (offset > match.range.first && offset <= match.range.last + 1) return match.range
    }
    return null
}

internal class EmojiSpanEditText(context: Context) : EditText(context) {
    var onCursorMoved: ((Int) -> Unit)? = null

    fun reRenderEmoji(sizePx: Int) {
        renderEmojiSpans(text, sizePx)
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        if (selStart >= 0) onCursorMoved?.invoke(selStart)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DEL && selectionStart == selectionEnd && selectionStart > 0) {
            val range = emojiRangeAt(text ?: return super.onKeyDown(keyCode, event), selectionStart)
            if (range != null) {
                text?.delete(range.first, range.last + 1)
                setSelection(range.first.coerceAtMost(text?.length ?: 0))
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val base = super.onCreateInputConnection(outAttrs) ?: return null
        return object : InputConnectionWrapper(base, true) {
            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                if (deleteWholeEmoji(beforeLength)) return true
                return super.deleteSurroundingText(beforeLength, afterLength)
            }

            override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
                if (deleteWholeEmoji(beforeLength)) return true
                return super.deleteSurroundingTextInCodePoints(beforeLength, afterLength)
            }
        }
    }

    private fun deleteWholeEmoji(beforeLength: Int): Boolean {
        if (beforeLength <= 0 || selectionStart != selectionEnd || selectionStart <= 0) return false
        val editable = text ?: return false
        val caret = selectionStart
        val range = emojiRangeAt(editable, caret) ?: return false
        if (caret - beforeLength > range.first) {
            editable.delete(range.first, caret)
            setSelection(range.first.coerceAtMost(editable.length))
            return true
        }
        return false
    }
}

private object ComposerPanel {
    val SideInset = 10.dp
    val BottomInset = 30.dp
    val KeyboardBottomInset = 4.dp
    val KeyboardGapRange = 80.dp
    val ToolbarHeight = 50.dp
    val ToolbarButtonHeight = 40.dp
    val ToolbarToBodyGap = 8.dp
    val EditorRadius = 20.dp
    val MinEditorHeight = 76.dp
    val MediaPreviewHeight = 84.dp
    val SuggestHeight = 168.dp
    val EmojiHeight = 220.dp
    val ToolsHeight = 36.dp
    val ToolsGap = 8.dp
    val ActionGap = 8.dp
    val ActionHeight = 44.dp
    val ToolbarFillDark = Color(0x20FFFFFF)
    val ToolbarHaloLight = Shadow(
        radius = 16.dp,
        color = Color.Black,
        offset = DpOffset(0.dp, 6.dp),
        alpha = 0.12f,
    )
    val ToolbarHaloDark = Shadow(
        radius = 16.dp,
        color = Color.White,
        offset = DpOffset(0.dp, 6.dp),
        alpha = 0.05f,
    )
    val ActionEdgeGradient = listOf(
        Color.White.copy(alpha = 0.18f),
        Color.Transparent,
        Color.White.copy(alpha = 0.15f),
    )

    /**
     * 面板底色。跟顶栏那个玻璃按钮同一档：深色下比页面再压暗一档，浅色下比页面提亮一档，
     * 展开来不会是一整片跟页面同色的灰/白。
     */
    @Composable
    fun panelColor(): Color {
        val bg = MiuixTheme.colorScheme.background
        return if (bg.luminance() < 0.5f) lerp(bg, Color.Black, 0.2f) else lerp(bg, Color.White, 0.4f)
    }

    /** 面板里的输入框、候选条、表情格：深色下退到页面底色，浅色下用卡片白，避免整块纯白/浅灰。 */
    @Composable
    fun surfaceColor(): Color {
        val scheme = MiuixTheme.colorScheme
        return if (scheme.background.luminance() < 0.5f) scheme.background else scheme.surfaceContainer
    }
}

@Composable
private fun rememberComposerCapsuleShape(): Shape =
    // 原 COUI CapsuleOutlineShape（连续曲率胶囊），按简报以 RoundedCornerShape(50%) 替代。
    remember { RoundedCornerShape(50) }

@Composable
private fun PanelToolbarButton(
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val fill = if (isDark) ComposerPanel.ToolbarFillDark else Color.Transparent
    val halo = if (isDark) ComposerPanel.ToolbarHaloDark else ComposerPanel.ToolbarHaloLight
    val capsuleShape = rememberComposerCapsuleShape()
    Box {
        Box(
            modifier = Modifier
                .matchParentSize()
                .drawWithContent {
                    val capsule = Path().apply {
                        addOutline(capsuleShape.createOutline(size, layoutDirection, this@drawWithContent))
                    }
                    clipPath(capsule, ClipOp.Difference) { this@drawWithContent.drawContent() }
                }
                .dropShadow(capsuleShape, halo),
        )
        Box(
            modifier = Modifier
                .clip(capsuleShape)
                .background(fill)
                // 原 COUI 的 materialShadowEdge（渐变描边 + 内阴影）Miuix 无对应，已删除，仅保留填充与外光晕。
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}

@Composable
private fun CloseCapsule(onClick: () -> Unit) {
    PanelToolbarButton(onClick = onClick) {
        Box(
            modifier = Modifier
                .height(ComposerPanel.ToolbarButtonHeight)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "关闭",
                style = trimmedLineHeight,
                fontSize = 14.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onBackground,
            )
        }
    }
}

@Composable
private fun ActionCapsule(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val capsuleShape = rememberComposerCapsuleShape()
    val scheme = MiuixTheme.colorScheme
    val actionGradient = listOf(scheme.primary, lerp(scheme.primary, Color.White, 0.14f))
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(ComposerPanel.ActionHeight)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .clip(capsuleShape)
            .background(Brush.verticalGradient(actionGradient))
            .border(
                BorderStroke(1.dp, Brush.verticalGradient(ComposerPanel.ActionEdgeGradient)),
                capsuleShape,
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = trimmedLineHeight,
            fontSize = 16.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
            color = scheme.onPrimary,
        )
    }
}

/** 编辑微博时原图的只读预览条：没有移除按钮、也不能加图，保存时按 pid 原样回传。 */
@Composable
private fun LockedPicStrip(pics: List<Pic>) {
    val thumbShape = remember { RoundedCornerShape(12.dp) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        pics.forEach { pic ->
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(thumbShape)
                    .background(ComposerPanel.surfaceColor()),
            ) {
                AsyncImage(
                    model = pic.thumb.ifBlank { pic.large },
                    contentDescription = "原图",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            }
        }
    }
}

@Composable
private fun ComposerImageStrip(
    images: List<Uri>,
    enabled: Boolean,
    onRemove: (Uri) -> Unit,
    onPreviewClick: () -> Unit,
) {
    val thumbShape = remember { RoundedCornerShape(12.dp) }
    val closeShape = remember { RoundedCornerShape(10.dp) }
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        images.forEach { uri ->
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(thumbShape)
                    .background(ComposerPanel.surfaceColor())
                    .clickable(enabled = enabled, onClick = onPreviewClick),
            ) {
                AsyncImage(
                    model = uri,
                    contentDescription = "已选配图",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(20.dp)
                        .clip(closeShape)
                        .background(scheme.background.copy(alpha = 0.85f))
                        .clickable(enabled = enabled) { onRemove(uri) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MiuixIcons.Close,
                        contentDescription = "移除配图",
                        modifier = Modifier.size(13.dp),
                        tint = scheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolbarIcon(
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.92f else 1f,
        animationSpec = if (pressed && enabled) {
            tween(durationMillis = 70)
        } else {
            spring(dampingRatio = 0.35f, stiffness = Spring.StiffnessMedium)
        },
        label = "composerToolbarIconPressScale",
    )
    val shape = remember { RoundedCornerShape(8.dp) }
    Box(
        modifier = modifier
            .size(36.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
                alpha = if (enabled) 1f else 0.45f
            }
            .clip(shape)
            .background(if (selected) MiuixTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = if (selected) {
                MiuixTheme.colorScheme.onSecondaryContainer
            } else {
                MiuixTheme.colorScheme.onSurfaceSecondary
            },
        )
    }
}

private val trimmedLineHeight: TextStyle = TextStyle(
    lineHeightStyle = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.Both,
    ),
)

/**
 * 全局转发框宿主：信息流（首页/超话/搜索等）点转发时由 [App.requestRepost] 唤起，
 * 参数与详情页的转发框一致。挂在 Root 的全局弹层里，采样根背板。
 */
@Composable
fun RepostComposerHost() {
    val target = App.repostTarget ?: return
    ComposerBottomSheet(
        title = "转发",
        hint = "说点什么",
        submitText = "转发",
        allowEmpty = true,
        draftKey = "repost:${target.id}",
        showVisibility = true,
        maxImages = 1,
        onDismiss = { App.dismissRepost() },
        onSubmit = { text, images, visibility ->
            try {
                val picIds = images.map { App.repo.uploadImage(it) }
                App.repo.repost(target.id, target.mid, text, visibility.code, picIds, listId = visibility.listId)
                App.toast("已转发")
                true
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                App.toast(t.message ?: "转发失败")
                false
            }
        },
    )
}

/**
 * 全局编辑微博框宿主：卡片 ⋯ 菜单点「编辑微博」、Repo.editCheck 通过后由 [App.requestEdit] 唤起。
 * 只改文字：原图锁定展示、不可增删，保存时 Repo 按 pid 原样回传；保存成功后把新本体
 * 塞回 [StatusMemory] 并通知详情页刷新，列表下次加载也会是新文本。
 */
@Composable
fun EditStatusComposerHost() {
    val draft = App.editTarget ?: return
    ComposerBottomSheet(
        title = "编辑微博",
        hint = "编辑微博",
        submitText = "保存",
        initialText = draft.status.plainText,
        maxLength = 2000,
        lockedPics = draft.status.pics,
        onDismiss = { App.dismissEdit() },
        onSubmit = { text, _, _ ->
            try {
                val updated = App.repo.editStatus(draft, text)
                StatusMemory.remember(updated)
                App.requestDetailRefresh(updated.id)
                App.toast("已保存")
                true
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                App.toast(t.message ?: "保存失败")
                false
            }
        },
    )
}

/**
 * 全局评论框宿主：信息流（首页/超话/搜索等）点评论时由 [App.requestComment] 唤起，
 * 参数与详情页的评论框一致。挂在 Root 的全局弹层里，采样根背板。
 */
@Composable
fun CommentComposerHost() {
    val target = App.commentTarget ?: return
    ComposerBottomSheet(
        title = "评论",
        hint = "写评论",
        submitText = "发布",
        draftKey = "comment:${target.id}",
        maxImages = 1,
        onDismiss = { App.dismissComment() },
        onSubmit = { text, images, _ ->
            try {
                val picIds = images.map { App.repo.uploadImage(it) }
                App.repo.comment(target.id, target.mid, text, picIds)
                App.toast("评论成功")
                true
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                App.toast(t.message ?: "评论失败")
                false
            }
        },
    )
}
