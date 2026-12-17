package com.mibo.app.ui.components

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import coil3.BitmapImage
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Size
import com.mibo.app.App
import com.mibo.app.data.Status
import com.mibo.app.data.chatPlainText
import com.mibo.app.data.formatWeiboTime
import java.io.File
import java.io.FileOutputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * 微博分享图（Issue #3）：把一条微博离屏渲染成一张 PNG 卡片，再走系统分享面板发出去。
 *
 * 渲染路线选型：仓内没有现成的 Compose 离屏捕获工具；GraphicsLayer 方案要在 Root 挂一个
 * 捕获宿主、等所有 AsyncImage 加载完再回读，长图还会撞纹理尺寸上限。这里改用
 * Canvas + StaticLayout：先用 Coil（单例加载器，走 App.imageClient 的 Referer/Cookie
 * 拦截器，与界面同一条取图链）把头像与配图全部取成 Bitmap，再纯计算排版绘制，
 * 结果确定、无时序竞态。代价是正文里的表情按 [doge] 文本码呈现（chatPlainText 的
 * alt 替换口径）、@与话题不着色，与「复制原文」的纯文本口径一致。
 *
 * 兜底口径：单张图取不到只跳过那一张，全部配图都取不到就只出文字卡；头像取不到画
 * 昵称首字占位；只有渲染本身失败（建图失败等）才整单失败，由调用方提示。
 */

// 卡片几何（像素，定宽 1080）。
private const val CARD_WIDTH = 1080
private const val PAD = 48f
private const val CONTENT_WIDTH = CARD_WIDTH - PAD * 2
private const val GRID_GAP = 10f
private const val RT_PAD = 28f
private const val MAX_CARD_HEIGHT = 15000

// 浅色卡片配色（分享图只出浅色版）。
private const val COL_NAME = 0xFF141414.toInt()
private const val COL_BODY = 0xFF262626.toInt()
private const val COL_META = 0xFF8C8C8C.toInt()
private const val COL_FOOTER = 0xFFA6A6A6.toInt()
private const val COL_DIVIDER = 0xFFE9E9E9.toInt()
private const val COL_RT_BG = 0xFFF4F4F4.toInt()
private const val COL_PLACEHOLDER = 0xFFEDEDED.toInt()
private const val COL_AVATAR_FALLBACK = 0xFFC9C9C9.toInt()

/** 分享入口：补全文 → 取图 → 渲染 → 落 cache → 拉起系统分享面板。失败抛异常由调用方提示。 */
suspend fun shareStatusImage(context: Context, status: Status) {
    val full = withFullText(status)
    val fetched = fetchImages(context, full)
    val rtFetched = full.retweeted?.let { fetchImages(context, it) }
    val bitmap = renderShareCard(full, fetched, rtFetched)
    try {
        val uri = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "share").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val file = File(dir, "mibo_share_${full.id}.png")
            FileOutputStream(file).use { out ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "分享图保存失败" }
            }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }
        withContext(Dispatchers.Main) {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, "分享图片")
            if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        }
    } finally {
        bitmap.recycle()
    }
}

/** 列表里的长文可能只有截断版：分享图要全文，先按详情页同口径补拉（失败就用手里这份）。 */
private suspend fun withFullText(status: Status): Status {
    var result = status
    if (result.longTextPending) {
        runCatching { App.repo.loadLongTextHtml(result) }.getOrNull()?.let {
            result = result.copy(textHtml = it, longTextPending = false)
        }
    }
    val rt = result.retweeted
    if (rt != null && rt.longTextPending) {
        runCatching { App.repo.loadLongTextHtml(rt) }.getOrNull()?.let {
            result = result.copy(retweeted = rt.copy(textHtml = it, longTextPending = false))
        }
    }
    return result
}

/** 一条微博在卡片里要用的全部位图；单个取不到记 null，绘制时跳过/占位。 */
private class FetchedImages(
    val avatar: Bitmap?,
    /** 与 status.pics.take(9) 对齐。 */
    val pics: List<Bitmap?>,
    val videoCover: Bitmap?,
    val bigPic: Bitmap?,
)

private suspend fun fetchImages(context: Context, status: Status): FetchedImages {
    val avatar = status.user?.avatar?.takeIf { it.isNotBlank() }
        ?.let { fetchBitmap(context, listOf(it), 240) }
    val pics = status.pics.take(9)
    val picBitmaps = when {
        pics.isEmpty() -> emptyList()
        pics.size == 1 -> listOf(
            fetchBitmap(context, imageSaveCandidates(pics[0].large, pics[0].preserveUrl), CARD_WIDTH),
        )
        else -> coroutineScope {
            pics.map { pic ->
                async { fetchBitmap(context, imageSaveCandidates(pic.large, pic.preserveUrl), 640) }
            }.awaitAll()
        }
    }
    val videoCover = if (pics.isEmpty()) {
        status.video?.cover?.takeIf { it.isNotBlank() }
            ?.let { fetchBitmap(context, listOf(it), CARD_WIDTH) }
    } else {
        null
    }
    val bigPic = if (pics.isEmpty() && status.video == null) {
        status.bigPic?.url?.takeIf { it.isNotBlank() }
            ?.let { fetchBitmap(context, listOf(it), 720) }
    } else {
        null
    }
    return FetchedImages(avatar, picBitmaps, videoCover, bigPic)
}

/** 硬件位图转软件位图：内存缓存命中时 allowHardware(false) 不生效，软件 Canvas 会拒绝绘制。 */
private fun Bitmap.toSoftwareBitmap(): Bitmap =
    if (config == Bitmap.Config.HARDWARE) copy(Bitmap.Config.ARGB_8888, false) ?: this else this

/** 按候选链逐个试（原图档优先，与存图同一口径）；全失败返回 null。 */
private suspend fun fetchBitmap(context: Context, candidates: List<String>, targetPx: Int): Bitmap? {
    val loader = context.imageLoader
    for (url in candidates) {
        if (url.isBlank()) continue
        // 请求构造也纳入 runCatching：这一环抛错只当这张图取不到，
        // 不许击穿「单图失败只跳过」的整单降级口径。
        val result = runCatching {
            val request = ImageRequest.Builder(context)
                .data(url)
                .size(Size(targetPx, targetPx))
                .precision(Precision.INEXACT)
                // 分享卡画在离屏软件 Canvas 上：硬件位图会被 drawBitmap 拒绝，必须强制软件位图。
                .allowHardware(false)
                .build()
            loader.execute(request)
        }.getOrNull()
        if (result is SuccessResult) {
            (result.image as? BitmapImage)?.bitmap?.let { return it.toSoftwareBitmap() }
        }
    }
    return null
}

// ---------- 排版与绘制 ----------

/** 一块已量好高度的内容，draw 时给出左上角坐标自行绘制。 */
private class Block(val height: Float, val draw: (Canvas, Float, Float) -> Unit)

private fun textPaint(size: Float, color: Int, bold: Boolean = false): TextPaint =
    TextPaint().apply {
        flags = Paint.ANTI_ALIAS_FLAG
        textSize = size
        this.color = color
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

private fun makeTextLayout(
    text: String,
    paint: TextPaint,
    width: Float,
    lineExtra: Float,
    maxLines: Int = Int.MAX_VALUE,
): StaticLayout {
    val builder = StaticLayout.Builder.obtain(text, 0, text.length, paint, width.roundToInt())
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setIncludePad(false)
        .setLineSpacing(lineExtra, 1f)
    if (maxLines != Int.MAX_VALUE) {
        builder.setMaxLines(maxLines)
        builder.setEllipsize(TextUtils.TruncateAt.END)
    }
    return builder.build()
}

private fun baselineFor(paint: Paint, centerY: Float): Float {
    val fm = paint.fontMetrics
    return centerY - (fm.ascent + fm.descent) / 2f
}

/** 把位图按 dst 框裁切填满（圆角裁剪）；topCrop 时竖图从顶部取，长图口径与界面一致。 */
private fun drawImageCropped(
    canvas: Canvas,
    bmp: Bitmap,
    dst: RectF,
    radius: Float,
    topCrop: Boolean = false,
    circle: Boolean = false,
) {
    val scale = max(dst.width() / bmp.width, dst.height() / bmp.height)
    val sw = (dst.width() / scale).roundToInt().coerceIn(1, bmp.width)
    val sh = (dst.height() / scale).roundToInt().coerceIn(1, bmp.height)
    val left = (bmp.width - sw) / 2
    val top = if (topCrop) 0 else (bmp.height - sh) / 2
    val src = Rect(left, top, left + sw, top + sh)
    canvas.save()
    val path = Path()
    if (circle) {
        path.addCircle(dst.centerX(), dst.centerY(), dst.width() / 2f, Path.Direction.CW)
    } else {
        path.addRoundRect(dst, radius, radius, Path.Direction.CW)
    }
    canvas.clipPath(path)
    canvas.drawBitmap(bmp.toSoftwareBitmap(), src, dst, imagePaint)
    canvas.restore()
}

private fun drawPlayBadge(canvas: Canvas, cx: Float, cy: Float, r: Float) {
    canvas.drawCircle(
        cx, cy, r,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(120, 0, 0, 0) },
    )
    val tri = Path().apply {
        moveTo(cx - r * 0.30f, cy - r * 0.42f)
        lineTo(cx - r * 0.30f, cy + r * 0.42f)
        lineTo(cx + r * 0.46f, cy)
        close()
    }
    canvas.drawPath(tri, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
}

/** 右下角小角标（时长 / 长图共用）。 */
private fun drawCornerBadge(canvas: Canvas, label: String, right: Float, bottom: Float) {
    if (label.isBlank()) return
    val paint = textPaint(26f, Color.WHITE, bold = true)
    val tw = paint.measureText(label)
    val rect = RectF(right - tw - 26f, bottom - 46f, right - 12f, bottom - 12f)
    canvas.drawRoundRect(
        rect, 8f, 8f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 0, 0, 0) },
    )
    canvas.drawText(label, rect.left + 13f, baselineFor(paint, rect.centerY()), paint)
}

/**
 * 媒体区（配图网格 / 单图 / 视频封面 / 文章卡），与界面 StatusMedia 同一优先级：
 * 有 pics 走网格，其次视频封面，其次 bigPic 大图卡。取不到图的格子直接不画。
 */
private fun planMedia(status: Status, fetched: FetchedImages, width: Float, gap: Float): Block? {
    val pics = status.pics.take(9)
    if (pics.isNotEmpty()) {
        if (pics.size == 1) {
            val bmp = fetched.pics.firstOrNull() ?: return null
            val aspect = bmp.width.toFloat() / bmp.height
            val naturalHeight = width / aspect
            val height = naturalHeight.coerceIn(width * 0.5f, width * 1.6f)
            val isLong = naturalHeight > width * 1.6f
            return Block(height) { canvas, x, y ->
                drawImageCropped(canvas, bmp, RectF(x, y, x + width, y + height), 16f, topCrop = isLong)
                if (pics[0].isVideo) {
                    drawPlayBadge(canvas, x + width / 2f, y + height / 2f, 40f)
                    if (pics[0].durationSec > 0) {
                        drawCornerBadge(canvas, formatVideoDuration(pics[0].durationSec), x + width - 6f, y + height - 6f)
                    }
                } else if (isLong) {
                    drawCornerBadge(canvas, "长图", x + width - 6f, y + height - 6f)
                }
            }
        }
        val ok = pics.indices.filter { fetched.pics.getOrNull(it) != null }
        if (ok.isEmpty()) return null
        val cell = (width - gap * 2) / 3f
        val rows = ceil(ok.size / 3f).toInt()
        val height = rows * cell + (rows - 1) * gap
        return Block(height) { canvas, x, y ->
            ok.forEachIndexed { pos, picIndex ->
                val bmp = fetched.pics[picIndex]!!
                val cx = x + (pos % 3) * (cell + gap)
                val cy = y + (pos / 3) * (cell + gap)
                drawImageCropped(canvas, bmp, RectF(cx, cy, cx + cell, cy + cell), 12f)
                if (pics[picIndex].isVideo) {
                    drawPlayBadge(canvas, cx + cell / 2f, cy + cell / 2f, 26f)
                }
            }
        }
    }
    val video = status.video
    if (video != null && video.url.isNotBlank()) {
        val cover = fetched.videoCover
        val aspect = if (cover != null) cover.width.toFloat() / cover.height else 16f / 9f
        val height = (width / aspect).coerceIn(width * 0.45f, width * 0.9f)
        return Block(height) { canvas, x, y ->
            val dst = RectF(x, y, x + width, y + height)
            if (cover != null) {
                drawImageCropped(canvas, cover, dst, 16f)
            } else {
                canvas.drawRoundRect(
                    dst, 16f, 16f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COL_PLACEHOLDER },
                )
            }
            drawPlayBadge(canvas, x + width / 2f, y + height / 2f, 46f)
            if (video.durationSec > 0) {
                drawCornerBadge(canvas, formatVideoDuration(video.durationSec), x + width - 6f, y + height - 6f)
            }
        }
    }
    val bigPic = status.bigPic
    if (bigPic != null && bigPic.url.isNotBlank()) {
        val bmp = fetched.bigPic
        if (bigPic.title.isBlank()) {
            if (bmp == null) return null
            val aspect = bmp.width.toFloat() / bmp.height
            val height = (width / aspect).coerceIn(width * 0.5f, width * 1.2f)
            return Block(height) { canvas, x, y ->
                drawImageCropped(canvas, bmp, RectF(x, y, x + width, y + height), 16f, topCrop = true)
            }
        }
        // 文章/链接卡：左标题摘要 + 右方形封面（封面取不到就纯文字）。
        val titlePaint = textPaint(38f, COL_BODY, bold = true)
        val subPaint = textPaint(30f, COL_META)
        val textWidth = if (bmp != null) width - 190f - 24f else width
        val titleLayout = makeTextLayout(bigPic.title, titlePaint, textWidth, 8f, maxLines = 2)
        val subLayout = if (bigPic.subtitle.isNotBlank()) {
            makeTextLayout(bigPic.subtitle, subPaint, textWidth, 6f, maxLines = 2)
        } else {
            null
        }
        val textHeight = titleLayout.height + (subLayout?.let { 10f + it.height } ?: 0f)
        val height = max(190f, textHeight)
        return Block(height) { canvas, x, y ->
            if (bmp != null) {
                drawImageCropped(
                    canvas, bmp,
                    RectF(x + width - 190f, y, x + width, y + 190f),
                    12f,
                )
            }
            canvas.save()
            canvas.translate(x, y)
            titleLayout.draw(canvas)
            canvas.restore()
            if (subLayout != null) {
                canvas.save()
                canvas.translate(x, y + titleLayout.height + 10f)
                subLayout.draw(canvas)
                canvas.restore()
            }
        }
    }
    return null
}

/** 转发原博块：浅灰圆角底，内含「@作者：」行、原文与其媒体区（一层，不再嵌套）。 */
private fun planRetweet(rt: Status, fetched: FetchedImages, width: Float, bodyMaxLines: Int): Block {
    val innerWidth = width - RT_PAD * 2
    val authorPaint = textPaint(36f, COL_BODY, bold = true)
    val author = TextUtils.ellipsize(
        "@${rt.user?.name.orEmpty()}：", authorPaint, innerWidth, TextUtils.TruncateAt.END,
    ).toString()
    val bodyText = chatPlainText(rt.textHtml)
    val bodyLayout = if (bodyText.isNotBlank()) {
        makeTextLayout(bodyText, textPaint(38f, COL_BODY), innerWidth, 12f, maxLines = bodyMaxLines)
    } else {
        null
    }
    val media = planMedia(rt, fetched, innerWidth, 8f)
    var height = RT_PAD + 44f
    if (bodyLayout != null) height += 8f + bodyLayout.height
    if (media != null) height += 16f + media.height
    height += RT_PAD
    return Block(height) { canvas, x, y ->
        val bg = RectF(x, y, x + width, y + height)
        canvas.drawRoundRect(
            bg, 20f, 20f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COL_RT_BG },
        )
        var cy = y + RT_PAD
        canvas.drawText(author, x + RT_PAD, baselineFor(authorPaint, cy + 22f), authorPaint)
        cy += 44f
        if (bodyLayout != null) {
            cy += 8f
            canvas.save()
            canvas.translate(x + RT_PAD, cy)
            bodyLayout.draw(canvas)
            canvas.restore()
            cy += bodyLayout.height
        }
        if (media != null) {
            cy += 16f
            media.draw(canvas, x + RT_PAD, cy)
        }
    }
}

private fun renderShareCard(status: Status, fetched: FetchedImages, rtFetched: FetchedImages?): Bitmap {
    var plan = planCard(status, fetched, rtFetched, Int.MAX_VALUE)
    if (plan.totalHeight > MAX_CARD_HEIGHT) {
        // 极端长文兜底：正文截行重排，避免建出超限位图。
        plan = planCard(status, fetched, rtFetched, 120)
    }
    val bitmap = Bitmap.createBitmap(CARD_WIDTH, plan.totalHeight, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(Color.WHITE)
    plan.draw(canvas)
    return bitmap
}

private class CardPlan(val totalHeight: Int, val draw: (Canvas) -> Unit)

private fun planCard(
    status: Status,
    fetched: FetchedImages,
    rtFetched: FetchedImages?,
    bodyMaxLines: Int,
): CardPlan {
    val blocks = ArrayList<Pair<Float, Block>>()
    // 头：头像 + 昵称 + 时间/来源。
    val namePaint = textPaint(46f, COL_NAME, bold = true)
    val metaPaint = textPaint(30f, COL_META)
    val name = TextUtils.ellipsize(
        status.user?.name.orEmpty().ifBlank { "微博用户" },
        namePaint, CONTENT_WIDTH - 104f - 24f, TextUtils.TruncateAt.END,
    ).toString()
    val meta = buildString {
        append(formatWeiboTime(status.createdAt))
        if (status.source.isNotBlank()) {
            append(" 来自 ")
            append(status.source)
        }
    }
    blocks += 0f to Block(104f) { canvas, x, y ->
        val avatarBox = RectF(x, y, x + 104f, y + 104f)
        val avatar = fetched.avatar
        if (avatar != null) {
            drawImageCropped(canvas, avatar, avatarBox, 0f, circle = true)
        } else {
            canvas.drawCircle(
                avatarBox.centerX(), avatarBox.centerY(), 52f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COL_AVATAR_FALLBACK },
            )
            val initial = name.take(1)
            val initialPaint = textPaint(52f, Color.WHITE, bold = true)
            val tw = initialPaint.measureText(initial)
            canvas.drawText(
                initial, avatarBox.centerX() - tw / 2f,
                baselineFor(initialPaint, avatarBox.centerY()), initialPaint,
            )
        }
        val textX = x + 104f + 24f
        canvas.drawText(name, textX, baselineFor(namePaint, y + 32f), namePaint)
        if (meta.isNotBlank()) {
            canvas.drawText(meta, textX, baselineFor(metaPaint, y + 78f), metaPaint)
        }
    }
    // 正文（全文）。
    val bodyText = chatPlainText(status.textHtml)
    if (bodyText.isNotBlank()) {
        val layout = makeTextLayout(bodyText, textPaint(42f, COL_BODY), CONTENT_WIDTH, 14f, maxLines = bodyMaxLines)
        blocks += 28f to Block(layout.height.toFloat()) { canvas, x, y ->
            canvas.save()
            canvas.translate(x, y)
            layout.draw(canvas)
            canvas.restore()
        }
    }
    // 媒体区。
    planMedia(status, fetched, CONTENT_WIDTH, GRID_GAP)?.let { blocks += 24f to it }
    // 转发原博块。
    val rt = status.retweeted
    if (rt != null && rtFetched != null) {
        blocks += 24f to planRetweet(rt, rtFetched, CONTENT_WIDTH, bodyMaxLines)
    }
    // 尾：分隔线 + 「来自 Mibo」。
    val footerPaint = textPaint(28f, COL_FOOTER)
    blocks += 36f to Block(2f + 24f + 40f) { canvas, x, y ->
        canvas.drawRect(
            x, y, x + CONTENT_WIDTH, y + 2f,
            Paint().apply { color = COL_DIVIDER },
        )
        canvas.drawText("来自 Mibo", x, baselineFor(footerPaint, y + 2f + 24f + 20f), footerPaint)
    }
    var total = PAD
    for ((gap, block) in blocks) total += gap + block.height
    total += PAD
    return CardPlan(total.roundToInt()) { canvas ->
        var y = PAD
        for ((gap, block) in blocks) {
            y += gap
            block.draw(canvas, PAD, y)
            y += block.height
        }
    }
}
