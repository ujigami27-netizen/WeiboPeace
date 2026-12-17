package com.mibo.app.ui

import android.os.Build
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mibo.app.App
import com.mibo.app.data.ProbeLog
import java.lang.reflect.InvocationTargetException
import java.util.WeakHashMap

/**
 * 系统柔光玻璃探针（v2.34 试用）：HyperOS 框架给普通 View 加了柔光玻璃扩展方法，
 * 这里反射调用把底栏玻璃层换成系统材质；方法缺失或调用失败一律回退 Miuix 玻璃。
 * 方法名、调用顺序与 42 槽统一基参为公开文档记载的事实（HyperLight SFG API 文档
 * 第 3.4/4 节），实现为自写，未复制其客户端代码。
 *
 * 未验证点（真机探针要回答的）：普通第三方进程反射调用是否被系统拦截；
 * 采样的是同窗口底栏下方滚动内容还是窗口后方；与 HDR 边/透明度叠加表现。
 * 结果逐方法写入实验数据（system_glass 段）。
 */
internal object SystemGlassProbe {
    // 统一基参 float[42]（文档 3.4 槽位表）。基参是通知/锁屏场景的系统值，
    // 直接下发到浅色底栏是灰色实心块（真机截图定案）：压暗槽 7 把亮背景往
    // 深灰紫混、背景亮度槽 34 无补偿、整体透明度槽 18 满额。默认偏移（原厂
    // 预设）就是针对这三点的修正，见 FIXED_OFFSETS。
    private val BASE_PARAMS = floatArrayOf(
        0.67f, 0.16f, 0.09f, 0f, 0.24f, 1.4f, -0.02f, 0.30f, 0.6f, 1.0f,
        0.03f, 1f, 1f, 1f, 0.10f, 0.2f, 0.3f, 1f, 1f, 72f,
        3.8f, 80f, 800f, 1.2f, 1f, -0.4f, 0.6f, -0.8f, 1.4f, 0.7f,
        0.8f, 1.15f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f,
    )


    /**
     * 定版参数（用户截图克制档，写死不可调）：背景模糊 80%、玻璃模糊小 80%、大 80%；
     * 柔光强度 0%、饱和度 0%、亮度 -100%、压暗 -100%、内部白色 +20%、
     * 整体透明度 -60%、反射强度 0%、背景亮度 0.30（另含克制预设隐藏槽
     * 14 透明度 -8、16 内部混色 -5）。偏移语义：非零基参 base*(1+offset/10)，
     * 百分比显示 = offset×10；零基参（槽 34）直赋。
     */
    private val FIXED_OFFSETS: Map<Int, Float> = mapOf(
        6 to -10f, 7 to -10f, 14 to -8f, 15 to 2f, 16 to -5f, 18 to -6f, 34 to 0.3f,
    )

    /** 按定版偏移算 42 槽下发值；槽 18 再乘顶/底栏透明度滑杆。 */
    fun tunedParams(barAlpha: Float): FloatArray {
        val out = BASE_PARAMS.clone()
        for ((i, offset) in FIXED_OFFSETS) {
            out[i] = if (BASE_PARAMS[i] == 0f) offset else BASE_PARAMS[i] * (1f + offset / 10f)
        }
        out[18] = (out[18] * barAlpha).coerceIn(0f, 1f)
        return out
    }

    // 定版模糊半径（文档示例量级 36/500/100 的 80%）。
    private const val GLASS_BLUR_SMALL = 28
    private const val GLASS_BLUR_BIG = 400
    private const val BACKGROUND_BLUR_RADIUS = 80

    private data class Spec(val name: String, val types: Array<Class<*>>)

    private val SPECS = listOf(
        Spec("setPassWindowBlurEnabled", arrayOf(Boolean::class.javaPrimitiveType!!)),
        Spec("setMiViewBlurMode", arrayOf(Int::class.javaPrimitiveType!!)),
        Spec("setMiBackgroundBlurMode", arrayOf(Int::class.javaPrimitiveType!!)),
        Spec("setMiBackgroundBlurRadius", arrayOf(Int::class.javaPrimitiveType!!)),
        Spec("setMiViewMaterialType", arrayOf(Int::class.javaPrimitiveType!!)),
        Spec(
            "setMiGlassSdfMaxSize",
            arrayOf(Float::class.javaPrimitiveType!!, Float::class.javaPrimitiveType!!),
        ),
        Spec(
            "setMiGlassBlurRadius",
            arrayOf(Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!),
        ),
        Spec("setMiGlass", arrayOf(FloatArray::class.java)),
    )

    @Volatile
    private var presentCache: Boolean? = null

    private val logged = mutableSetOf<String>()
    private val appliedSignatures = WeakHashMap<View, String>()
    private val lastApplyLogAt = mutableMapOf<String, Long>()

    private fun deviceLine(): String {
        fun prop(key: String): String = runCatching {
            Class.forName("android.os.SystemProperties")
                .getMethod("get", String::class.java, String::class.java)
                .invoke(null, key, "") as? String
        }.getOrNull().orEmpty()
        return "device=${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}) " +
            "android=${Build.VERSION.RELEASE} sdk=${Build.VERSION.SDK_INT} " +
            "incremental=${Build.VERSION.INCREMENTAL} " +
            "miOs=${prop("ro.mi.os.version.name")} miui=${prop("ro.miui.ui.version.name")}"
    }

    private fun logOnce(key: String, body: String) {
        synchronized(logged) {
            if (!logged.add(key)) return
        }
        ProbeLog.appendText("system_glass", body)
    }

    /** 8 个框架扩展方法是否都在（非小米/HyperOS 上不存在）。结果记一次实验数据。 */
    fun methodsPresent(): Boolean {
        presentCache?.let { return it }
        val lines = mutableListOf<String>()
        var all = true
        for (spec in SPECS) {
            val found = runCatching {
                View::class.java.getMethod(spec.name, *spec.types)
            }.isSuccess
            if (!found) all = false
            lines += "${spec.name}: ${if (found) "exists" else "missing"}"
        }
        logOnce(
            "methods_present",
            "probe=methods_present all=$all\n${deviceLine()}\n" + lines.joinToString("\n"),
        )
        presentCache = all
        return all
    }

    /**
     * 按文档前置序列对 [view] 下发系统玻璃。尺寸或透明度没变时去重不重发；
     * 任一步抛异常记日志并返回 false，调用方回退 Miuix 玻璃。
     */
    fun apply(view: View, label: String, overallAlpha: Float): Boolean {
        if (view.width <= 0 || view.height <= 0) return true // 等布局出尺寸再下发
        val params = tunedParams(overallAlpha)
        val bgBlur = BACKGROUND_BLUR_RADIUS
        val smallBlur = GLASS_BLUR_SMALL
        val bigBlur = GLASS_BLUR_BIG
        val signature = "${view.width}x${view.height}@$overallAlpha#" +
            "${params.contentHashCode()}/$bgBlur/$smallBlur/$bigBlur"
        val previous = synchronized(appliedSignatures) { appliedSignatures[view] }
        if (previous == signature) return true
        // 参数变化时先关再开 passWindowBlur：框架可能缓存首次下发的玻璃参数，
        // 只重调 setMiGlass 不刷新（真机反馈调节无效的嫌疑之一），开关一轮强制重读。
        val steps: List<Pair<String, Array<Any>>> = buildList {
            if (previous != null) add("setPassWindowBlurEnabled" to arrayOf<Any>(false))
            add("setPassWindowBlurEnabled" to arrayOf<Any>(true))
            add("setMiViewBlurMode" to arrayOf<Any>(1))
            add("setMiBackgroundBlurMode" to arrayOf<Any>(1))
            add("setMiBackgroundBlurRadius" to arrayOf<Any>(bgBlur))
            add("setMiViewMaterialType" to arrayOf<Any>(1))
            add(
                "setMiGlassSdfMaxSize" to
                    arrayOf<Any>(view.width.toFloat(), view.height.toFloat()),
            )
            add("setMiGlassBlurRadius" to arrayOf<Any>(smallBlur, bigBlur))
            add("setMiGlass" to arrayOf<Any>(params))
        }
        val lines = mutableListOf<String>()
        var ok = true
        // 防 HyperLight 等模块二次改写参数（文档 5 节的标记事实）。
        runCatching { view.setTag(0x484C5347, java.lang.Boolean.TRUE) }
        for ((name, args) in steps) {
            val spec = SPECS.first { it.name == name }
            val result = runCatching {
                View::class.java.getMethod(name, *spec.types).invoke(view, *args)
            }
            if (result.isSuccess) {
                lines += "$name: ok"
            } else {
                ok = false
                val e = result.exceptionOrNull()
                val cause = (e as? InvocationTargetException)?.targetException ?: e
                lines += "$name: FAIL ${cause?.javaClass?.name}: ${cause?.message}"
            }
        }
        view.invalidate()
        // 每次真实下发记关键参数（同 label 500ms 节流，拖滑杆不刷爆实验数据），
        // 真机核对滑杆值有没有进 float[42]。
        val now = System.currentTimeMillis()
        val shouldLog = synchronized(lastApplyLogAt) {
            if (now - (lastApplyLogAt[label] ?: 0L) >= 500L) {
                lastApplyLogAt[label] = now
                true
            } else {
                false
            }
        }
        if (shouldLog) {
            ProbeLog.appendText(
                "system_glass",
                "probe=apply label=$label ok=$ok size=${view.width}x${view.height} " +
                    "alpha=$overallAlpha " +
                    "slot18=${params[18]} slot7=${params[7]} slot34=${params[34]} " +
                    "slot4=${params[4]} slot5=${params[5]} slot6=${params[6]} " +
                    "slot15=${params[15]} slot24=${params[24]} " +
                    "blurBg=$bgBlur blurSmall=$smallBlur blurBig=$bigBlur\n" +
                    "${deviceLine()}\n" + lines.joinToString("\n"),
            )
        }
        if (ok) {
            synchronized(appliedSignatures) { appliedSignatures[view] = signature }
        }
        return ok
    }
}

/**
 * 底栏玻璃背景层：开关开且系统方法齐全时垫一层 AndroidView 走系统柔光玻璃
 * （HDR 边保留在上层），否则原样画 [fallback]（Miuix 玻璃或实色）。
 * 反射下发失败时自动切回 fallback，并经 [onFailure] 通知调用方（如横胶囊容器形状）。
 */
@Composable
internal fun SystemGlassBackground(
    cornerRadius: Dp,
    isDark: Boolean,
    label: String,
    fallback: Modifier,
    modifier: Modifier = Modifier,
    onFailure: () -> Unit = {},
) {
    var failed by remember(label) { mutableStateOf(false) }
    val present = remember { SystemGlassProbe.methodsPresent() }
    val enabled = App.settings.systemGlassExperimental && !failed && present
    if (!enabled) {
        Box(modifier.then(fallback))
        return
    }
    val alpha = App.settings.barGlassAlpha
    Box(modifier) {
        AndroidView(
            factory = { context ->
                View(context).apply {
                    isClickable = false
                    isFocusable = false
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                        // 尺寸变化（含首次布局）重调全序列，含 setMiGlassSdfMaxSize。
                        if (!SystemGlassProbe.apply(v, label, App.settings.barGlassAlpha)) {
                            failed = true
                            onFailure()
                        }
                    }
                }
            },
            update = { view ->
                if (!SystemGlassProbe.apply(view, label, alpha)) {
                    failed = true
                    onFailure()
                }
            },
            modifier = Modifier
                .matchParentSize()
                .clip(RoundedCornerShape(cornerRadius)),
        )
        // HDR 玻璃框高光保留：单独一层只画边，不挡系统玻璃采样。
        if (cornerRadius > 0.dp) {
            Box(Modifier.matchParentSize().hdrGlassEdge(cornerRadius, isDark))
        }
    }
}
