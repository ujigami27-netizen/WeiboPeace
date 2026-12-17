package com.mibo.app.screen

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mibo.app.App
import androidx.compose.runtime.LaunchedEffect
import com.mibo.app.data.WeiboVisibility
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.preference.SwitchPreference
import com.mibo.app.data.applyComposerReplacement
import com.mibo.app.data.detectComposerTrigger
import com.mibo.app.data.resolveMediaPick
import com.mibo.app.ui.AppBarSurface
import com.mibo.app.ui.NavState
import com.mibo.app.ui.PinnedBarDensity
import com.mibo.app.ui.pageContainerColor
import com.mibo.app.ui.MiboIcons
import com.mibo.app.ui.components.ActionIcon
import com.mibo.app.ui.components.BackIconButton
import com.mibo.app.ui.components.ComposerSuggestPanel
import com.mibo.app.ui.components.LoadingState
import com.mibo.app.ui.components.VisibilityPickerDialog
import com.mibo.app.ui.components.VisibilityPill
import com.mibo.app.ui.components.WeiboEmojiPanel
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Add
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.icon.extended.Image
import top.yukonga.miuix.kmp.icon.extended.Play
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import com.mibo.app.ui.PageGlassBackdropHost

@Composable
fun PublishScreen(nav: NavState, draft: String) {
    val scope = rememberCoroutineScope()
    val pageScrollState = rememberScrollState()
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(draft, TextRange(draft.length)))
    }
    var images by remember { mutableStateOf<List<Uri>>(emptyList()) }
    // 视频与图片互斥（官方口径：1 个视频或多张图片）；video 非空时 images 必为空。
    var video by remember { mutableStateOf<Uri?>(null) }
    var videoThumb by remember { mutableStateOf<Bitmap?>(null) }
    var videoDurationMs by remember { mutableStateOf(0L) }
    var publishing by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var emojiOpen by remember { mutableStateOf(false) }
    var visibility by remember { mutableStateOf<WeiboVisibility>(WeiboVisibility.Public) }
    var livePhoto by remember { mutableStateOf(false) }
    var hasMotion by remember { mutableStateOf(false) }
    var visibilityDialog by remember { mutableStateOf(false) }

    val activeTrigger = remember(field.text, field.selection) {
        detectComposerTrigger(field.text, field.selection.end)
    }

    fun insertAtSelection(snippet: String, cursorBack: Int = 0) {
        val current = field.text
        val start = field.selection.min.coerceIn(0, current.length)
        val end = field.selection.max.coerceIn(start, current.length)
        val next = buildString {
            append(current, 0, start)
            append(snippet)
            append(current, end, current.length)
        }
        val nextPos = (start + snippet.length - cursorBack).coerceIn(0, next.length)
        field = TextFieldValue(next, TextRange(nextPos))
    }

    LaunchedEffect(images) {
        livePhoto = false
        hasMotion = false
        val uri = images.singleOrNull() ?: return@LaunchedEffect
        hasMotion = withContext(Dispatchers.IO) {
            runCatching {
                val head = App.context.contentResolver.openInputStream(uri)?.use { input ->
                    val buf = ByteArray(256 * 1024)
                    val n = input.read(buf)
                    if (n <= 0) ByteArray(0) else buf.copyOf(n)
                } ?: ByteArray(0)
                val headText = String(head, Charsets.ISO_8859_1)
                headText.contains("MotionPhoto") || headText.contains("MicroVideo")
            }.getOrDefault(false)
        }
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(9)
    ) { uris ->
        if (uris.isNotEmpty()) {
            val (nextImages, nextVideo) = resolveMediaPick(
                images, video, (images + uris).distinct().take(9), null,
            )
            images = nextImages
            video = nextVideo
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val (nextImages, nextVideo) = resolveMediaPick(images, video, emptyList(), uri)
            images = nextImages
            video = nextVideo
        }
    }

    LaunchedEffect(video) {
        videoThumb = null
        videoDurationMs = 0L
        val uri = video ?: return@LaunchedEffect
        val meta = withContext(Dispatchers.IO) {
            runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(App.context, uri)
                    val duration = retriever
                        .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: 0L
                    val frame = retriever.getFrameAtTime(
                        0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    )
                    duration to frame
                } finally {
                    retriever.release()
                }
            }.getOrNull()
        }
        if (meta != null) {
            videoDurationMs = meta.first
            videoThumb = meta.second
        }
    }

    fun leave() {
        if (field.text.isNotBlank()) App.store.addDraft(field.text)
        nav.pop()
    }

    // 仅在发布中或存在未保存草稿时拦截返回；空编辑页放行给 Root 触发完整预测返回手势
    BackHandler(enabled = publishing || field.text.isNotBlank()) {
        if (!publishing) leave()
    }

    PageGlassBackdropHost {
        Scaffold(
            containerColor = pageContainerColor(),
            topBar = {
                PinnedBarDensity {
                    // 顶栏全模糊（2026-12-15 用户定，逐页不漏）：整幅玻璃材质，按钮悬浮其上。
                    AppBarSurface(modifier = Modifier.fillMaxWidth()) {
                    SmallTopAppBar(
                        color = Color.Transparent,
                        title = "发微博",
                        navigationIcon = { BackIconButton { leave() } },
                        actions = {
                            TextButton(
                                text = if (publishing) "发布中…" else "发布",
                                modifier = Modifier.testTag("publish_send"),
                                enabled = !publishing && (field.text.isNotBlank() || images.isNotEmpty() || video != null),
                                onClick = {
                                    scope.launch {
                                        publishing = true
                                        error = null
                                        try {
                                            val ids = ArrayList<String>()
                                            val selectedVideo = video
                                            if (selectedVideo != null) {
                                                progress = "上传视频 0%"
                                                ids.add(
                                                    App.repo.uploadVideo(selectedVideo) { pct ->
                                                        progress = "上传视频 $pct%"
                                                    },
                                                )
                                            } else {
                                                images.forEachIndexed { index, uri ->
                                                    progress = "上传图片 ${index + 1}/${images.size}"
                                                    ids.add(App.repo.uploadImage(uri, livephoto = livePhoto))
                                                }
                                            }
                                            progress = "正在发布…"
                                            App.repo.publish(
                                                text = field.text.trim(),
                                                picIds = ids,
                                                visible = visibility.code,
                                                listId = visibility.listId,
                                            )
                                            App.notifyPublished()
                                            nav.pop()
                                        } catch (t: Throwable) {
                                            error = t.message ?: "发布失败"
                                        } finally {
                                            progress = ""
                                            publishing = false
                                        }
                                    }
                                },
                            )
                        },
                    )
                    }
                }
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .imePadding()
                    .scrollEndHaptic()
                    .verticalScroll(pageScrollState)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                TextField(
                    value = field,
                    onValueChange = { field = it },
                    modifier = Modifier.fillMaxWidth().testTag("publish_input"),
                    label = "分享新鲜事…",
                    useLabelAsPlaceholder = true,
                    colors = TextFieldDefaults.textFieldColors(
                        backgroundColor = androidx.compose.ui.graphics.Color.Transparent,
                    ),
                    minLines = 7,
                    maxLines = 14,
                )
                if (activeTrigger != null) {
                    Spacer(Modifier.height(8.dp))
                    ComposerSuggestPanel(
                        trigger = activeTrigger,
                        onPickMention = { user ->
                            val (next, nextCursor) = applyComposerReplacement(field.text, activeTrigger, user.name)
                            field = TextFieldValue(next, TextRange(nextCursor))
                        },
                        onPickTopic = { topic ->
                            val (next, nextCursor) = applyComposerReplacement(field.text, activeTrigger, topic.title)
                            field = TextFieldValue(next, TextRange(nextCursor))
                        },
                    )
                }
                Spacer(Modifier.height(10.dp))
                if (video != null) {
                    VideoPreviewBlock(
                        thumb = videoThumb,
                        durationMs = videoDurationMs,
                        onRemove = { video = null },
                    )
                } else if (images.isNotEmpty()) {
                    ImagePickerGrid(images, onRemove = { uri -> images = images - uri }) {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(88.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MiuixTheme.colorScheme.surfaceContainerHigh)
                                .clickable {
                                    picker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(MiuixIcons.Image, "添加图片", Modifier.size(28.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .size(88.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MiuixTheme.colorScheme.surfaceContainerHigh)
                                .clickable {
                                    videoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(MiuixIcons.Play, "添加视频", Modifier.size(28.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "图片最多 9 张，视频限 1 个，二选一",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceSecondary,
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ActionIcon(MiuixIcons.Image, "", onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    })
                    ActionIcon(MiboIcons.Emoji, "", onClick = { emojiOpen = true })
                    ActionIcon(MiboIcons.At, "", onClick = { insertAtSelection("@") })
                    ActionIcon(MiboIcons.Topic, "", onClick = { insertAtSelection("##", cursorBack = 1) })
                    Spacer(Modifier.weight(1f))
                    VisibilityPill(visibility = visibility) {
                        visibilityDialog = true
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${field.text.length}",
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceSecondary,
                    )
                }
                if (hasMotion) {
                    Spacer(Modifier.height(10.dp))
                    SwitchPreference(
                        checked = livePhoto,
                        onCheckedChange = { livePhoto = it },
                        title = "以实况图发布（实验）",
                        summary = "静图与视频段分开上传后关联发布；试发时建议可见范围选「仅自己可见」",
                    )
                }
                if (progress.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(progress, fontSize = 13.sp, color = MiuixTheme.colorScheme.primary)
                }
                if (publishing) {
                    LoadingState()
                }
                if (error != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(error!!, fontSize = 13.sp, color = MiuixTheme.colorScheme.error)
                }
            }
        }
    }

    OverlayBottomSheet(
        show = emojiOpen,
        title = "表情",
        onDismissRequest = { emojiOpen = false },
    ) {
        WeiboEmojiPanel(
            modifier = Modifier.height(260.dp),
            onPick = { emoji -> insertAtSelection(emoji.phrase) },
        )
    }

    if (visibilityDialog) {
        VisibilityPickerDialog(
            selected = visibility,
            onPick = {
                visibility = it
                visibilityDialog = false
            },
            onDismiss = { visibilityDialog = false },
        )
    }
}

private fun formatVideoDuration(ms: Long): String {
    val totalSec = ms / 1000
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}

@Composable
private fun VideoPreviewBlock(
    thumb: Bitmap?,
    durationMs: Long,
    onRemove: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(12.dp))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh),
    ) {
        if (thumb != null) {
            Image(
                bitmap = thumb.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(52.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(MiuixTheme.colorScheme.background.copy(alpha = 0.55f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(MiuixIcons.Play, "视频", Modifier.size(26.dp), tint = Color.White)
        }
        if (durationMs > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MiuixTheme.colorScheme.background.copy(alpha = 0.85f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    formatVideoDuration(durationMs),
                    fontSize = 11.sp,
                    color = MiuixTheme.colorScheme.onSurface,
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .size(22.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(MiuixTheme.colorScheme.background.copy(alpha = 0.85f))
                .clickable { onRemove() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(MiuixIcons.Close, "移除视频", Modifier.size(14.dp))
        }
    }
}

@Composable
private fun ImagePickerGrid(
    images: List<Uri>,
    onRemove: (Uri) -> Unit,
    onAdd: () -> Unit,
) {
    val rows = (images.size + 2) / 3
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (row in 0 until rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (col in 0 until 3) {
                    val index = row * 3 + col
                    if (index < images.size) {
                        val uri = images[index]
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MiuixTheme.colorScheme.surfaceContainerHigh),
                        ) {
                            AsyncImage(
                                model = uri,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(20.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MiuixTheme.colorScheme.background.copy(alpha = 0.85f))
                                    .clickable { onRemove(uri) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(MiuixIcons.Close, "移除", Modifier.size(14.dp))
                            }
                        }
                    } else if (index == images.size && images.size < 9) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MiuixTheme.colorScheme.surfaceContainerHigh)
                                .clickable(onClick = onAdd),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(MiuixIcons.Add, "添加图片", Modifier.size(26.dp))
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
