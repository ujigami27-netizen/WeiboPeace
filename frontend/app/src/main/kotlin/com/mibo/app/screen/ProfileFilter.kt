package com.mibo.app.screen

import android.app.DatePickerDialog
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mibo.app.data.Status
import com.mibo.app.data.parseWeiboTimeMillis
import java.util.Calendar
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.icon.extended.Tune
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 发布类型。原创走服务端 `feature=1`，「赞过的」在 Mibo 的混排流里按 [Status.profileLiked] 本地筛。 */
enum class ProfilePublishFilter(val label: String, val feature: Int?) {
    All("全部微博", null),
    Original("原创微博", 1),
    Likes("赞过的微博", null),
}

/** 内容类型。服务端只认一个 feature 值，其余组合在本地再筛一遍。 */
enum class ProfileContentFilter(val label: String, val feature: Int?) {
    All("全部", null),
    Video("视频", 3),
    Image("图片", 2),
}

data class DateValue(val year: Int, val month: Int, val day: Int)

/**
 * 起始与结束日期范围筛选（闭区间 `[start 00:00:00, end 次日 00:00:00)`）。
 * 支持只设起始时间、只设结束时间或同时设置起止时间；若 `start > end`，通过 [normalized] 自动纠正顺序。
 */
data class ProfileDateFilter(
    val start: DateValue? = null,
    val end: DateValue? = null,
) {
    val active: Boolean get() = start != null || end != null

    val startMillis: Long?
        get() = normalized().start?.let { epochMillisOfDate(it.year, it.month, it.day) }

    val endMillis: Long?
        get() = normalized().end?.let { nextDateValue(it) }?.let { epochMillisOfDate(it.year, it.month, it.day) }

    fun normalized(): ProfileDateFilter {
        val s = start
        val e = end
        return if (s != null && e != null && compareDateValue(s, e) > 0) {
            ProfileDateFilter(start = e, end = s)
        } else {
            this
        }
    }

    fun describe(): String? {
        val norm = normalized()
        val s = norm.start
        val e = norm.end
        return when {
            s != null && e != null -> if (s == e) formatDateValue(s) else "${formatDateValue(s)} - ${formatDateValue(e)}"
            s != null -> "${formatDateValue(s)} 起"
            e != null -> "至 ${formatDateValue(e)}"
            else -> null
        }
    }

    /** 解析不出时间的条目按「保留」处理，宁可多给一条，也不因为格式差异把内容吞掉。 */
    internal fun contains(millis: Long): Boolean {
        if (!active || millis <= 0L) return true
        val startMs = startMillis
        val endMs = endMillis
        if (startMs != null && millis < startMs) return false
        if (endMs != null && millis >= endMs) return false
        return true
    }
}

internal fun epochMillisOfDate(year: Int, month: Int, day: Int): Long =
    Calendar.getInstance().apply {
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, month - 1)
        set(Calendar.DAY_OF_MONTH, day)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

internal fun daysInMonth(year: Int, month: Int): Int = when (month) {
    1, 3, 5, 7, 8, 10, 12 -> 31
    4, 6, 9, 11 -> 30
    2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
    else -> 30
}

internal fun compareDateValue(a: DateValue, b: DateValue): Int =
    compareValuesBy(a, b, { it.year }, { it.month }, { it.day })

internal fun formatDateValue(d: DateValue): String =
    "${d.year}-${d.month.toString().padStart(2, '0')}-${d.day.toString().padStart(2, '0')}"

internal fun nextDateValue(d: DateValue): DateValue {
    val maxDay = daysInMonth(d.year, d.month)
    return when {
        d.day < maxDay -> d.copy(day = d.day + 1)
        d.month < 12 -> DateValue(d.year, d.month + 1, 1)
        else -> DateValue(d.year + 1, 1, 1)
    }
}

internal fun todayDateValue(): DateValue {
    val cal = Calendar.getInstance()
    return DateValue(
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH) + 1,
        cal.get(Calendar.DAY_OF_MONTH),
    )
}

/** 个人主页筛选状态。revision 变化时主页列表会清空并按新条件重拉。 */
@Stable
class ProfileFilterState {
    var publish by mutableStateOf(ProfilePublishFilter.All)
        private set
    var content by mutableStateOf(ProfileContentFilter.All)
        private set
    var date by mutableStateOf(ProfileDateFilter())
        private set
    var revision by mutableIntStateOf(0)
        private set

    val active: Boolean
        get() = publish != ProfilePublishFilter.All || content != ProfileContentFilter.All || date.active

    /** 交给列表接口的 feature；内容类型优先，其次发布类型（「赞过的」不走服务端）。 */
    val serverFeature: Int?
        get() = content.feature ?: publish.feature

    fun update(
        publish: ProfilePublishFilter = this.publish,
        content: ProfileContentFilter = this.content,
        date: ProfileDateFilter = this.date,
    ) {
        val normalizedDate = date.normalized()
        if (this.publish == publish && this.content == content && this.date == normalizedDate) return
        this.publish = publish
        this.content = content
        this.date = normalizedDate
        revision++
    }

    fun clear() = update(ProfilePublishFilter.All, ProfileContentFilter.All, ProfileDateFilter())
}

internal fun ProfileFilterState.matches(status: Status): Boolean {
    if (!matchesContent(status, content)) return false
    if (!matchesPublish(status, publish)) return false
    if (date.active) {
        val millis = parseWeiboTimeMillis(status.createdAt)
        if (!date.contains(millis)) return false
    }
    return true
}

private fun matchesContent(status: Status, content: ProfileContentFilter): Boolean = when (content) {
    ProfileContentFilter.All -> true
    ProfileContentFilter.Video -> status.video != null
    ProfileContentFilter.Image -> status.pics.isNotEmpty()
}

private fun matchesPublish(status: Status, publish: ProfilePublishFilter): Boolean = when (publish) {
    ProfilePublishFilter.All -> true
    ProfilePublishFilter.Original -> status.retweeted == null
    // Mibo 的主页流本身就混排赞过的微博（profileLiked 标记），按标记筛即可。
    ProfilePublishFilter.Likes -> status.profileLiked
}

/** 主页流顶部的筛选条：入口按钮 + 已生效条件的摘要 chip（可单独关掉）。放在列表里，不动顶栏。 */
@Composable
fun ProfileFilterBar(
    filter: ProfileFilterState,
    onOpenSheet: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(if (filter.active) scheme.secondaryContainer else scheme.surfaceContainer)
                .clickable(onClick = onOpenSheet)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = MiuixIcons.Tune,
                contentDescription = "筛选",
                modifier = Modifier.size(14.dp),
                tint = if (filter.active) scheme.onSecondaryContainer else scheme.onSurfaceSecondary,
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = "筛选",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = if (filter.active) scheme.onSecondaryContainer else scheme.onSurfaceSecondary,
            )
        }
        if (filter.publish != ProfilePublishFilter.All) {
            ProfileFilterChip(
                label = filter.publish.label,
                onClick = onOpenSheet,
                onClear = { filter.update(publish = ProfilePublishFilter.All) },
            )
        }
        if (filter.content != ProfileContentFilter.All) {
            ProfileFilterChip(
                label = filter.content.label,
                onClick = onOpenSheet,
                onClear = { filter.update(content = ProfileContentFilter.All) },
            )
        }
        filter.date.describe()?.let { label ->
            ProfileFilterChip(
                label = label,
                onClick = onOpenSheet,
                onClear = { filter.update(date = ProfileDateFilter()) },
            )
        }
        if (filter.active) {
            Text(
                text = "清除",
                fontSize = 12.sp,
                color = scheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { filter.clear() }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun ProfileFilterChip(
    label: String,
    onClick: () -> Unit,
    onClear: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(scheme.secondaryContainer)
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = scheme.onSecondaryContainer,
        )
        Icon(
            imageVector = MiuixIcons.Close,
            contentDescription = "清除该条件",
            modifier = Modifier
                .size(18.dp)
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onClear)
                .padding(3.dp),
            tint = scheme.onSecondaryContainer,
        )
    }
}

/** 底部筛选面板：发布类型 / 内容类型 / 时间范围三组，一次应用。 */
@Composable
fun ProfileFilterSheet(
    show: Boolean,
    filter: ProfileFilterState,
    onDismissRequest: () -> Unit,
) {
    val context = LocalContext.current
    var publish by remember(show) { mutableStateOf(filter.publish) }
    var content by remember(show) { mutableStateOf(filter.content) }
    var start by remember(show) { mutableStateOf(filter.date.start) }
    var end by remember(show) { mutableStateOf(filter.date.end) }

    OverlayBottomSheet(
        show = show,
        title = "筛选",
        onDismissRequest = onDismissRequest,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            FilterSection(title = "发布类型") {
                ProfilePublishFilter.entries.forEach { option ->
                    FilterOptionPill(
                        label = option.label,
                        selected = publish == option,
                        onClick = { publish = option },
                    )
                }
            }
            FilterSection(title = "内容类型") {
                ProfileContentFilter.entries.forEach { option ->
                    FilterOptionPill(
                        label = option.label,
                        selected = content == option,
                        onClick = { content = option },
                    )
                }
            }
            FilterSection(title = "时间范围") {
                DateRangeRow(
                    label = "起始时间",
                    value = start,
                    context = context,
                    onPick = { start = it },
                    onClear = { start = null },
                )
                DateRangeRow(
                    label = "结束时间",
                    value = end,
                    context = context,
                    onPick = { end = it },
                    onClear = { end = null },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    text = "重置",
                    onClick = {
                        publish = ProfilePublishFilter.All
                        content = ProfileContentFilter.All
                        start = null
                        end = null
                    },
                )
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = {
                        filter.update(
                            publish = publish,
                            content = content,
                            date = ProfileDateFilter(start = start, end = end),
                        )
                        onDismissRequest()
                    },
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text("应用筛选")
                }
            }
        }
    }
}

@Composable
private fun FilterSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceSecondary,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun FilterOptionPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Text(
        text = label,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        color = if (selected) scheme.onPrimary else scheme.onSurface,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) scheme.primary else scheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

@Composable
private fun DateRangeRow(
    label: String,
    value: DateValue?,
    context: Context,
    onPick: (DateValue) -> Unit,
    onClear: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(scheme.surfaceContainer)
            .clickable {
                val initial = value ?: todayDateValue()
                DatePickerDialog(
                    context,
                    { _, year, month, day -> onPick(DateValue(year, month + 1, day)) },
                    initial.year,
                    initial.month - 1,
                    initial.day,
                ).show()
            }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = label,
                fontSize = 12.sp,
                color = scheme.onSurfaceSecondary,
            )
            Text(
                text = value?.let { formatDateValue(it) } ?: "不限",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
            )
        }
        if (value != null) {
            Text(
                text = "清除",
                fontSize = 12.sp,
                color = scheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(onClick = onClear)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
    Spacer(Modifier.height(2.dp))
}
