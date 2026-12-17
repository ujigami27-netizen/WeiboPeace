package com.mibo.app.data

import com.mibo.app.App
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * 实况图发布实验的只读探测日志：把 multimedia/multidiscovery 与图片上传 init 的
 * 响应（脱敏后）落盘，供设置「应用相关」一键复制出来分析。
 * 只保留结构与端点：密钥类字段打码，URL 去掉查询串，长字符串截断。
 */
internal object ProbeLog {
    /**
     * 设置里「实验数据」入口的开关（用户规则 2026-11-28）：无需调试的版本隐藏，
     * 只有带探针/需要导日志调试的版本才在本轮改包里改成 true。
     * 隐藏只是不显示入口，日志照常落盘。
     */
    const val ENTRY_VISIBLE: Boolean = true

    private const val MAX_BYTES = 180_000
    private val lock = Any()
    private var crashHandlerInstalled = false

    /**
     * 崩溃探针：未捕获异常先把栈写进 crash_stack.txt，再原样交给原 handler
     * （进程照常崩、系统照常报，不吞）。App 启动最早处调一次，重复调无副作用。
     * 写文件本身失败也绝不挡住原 handler。
     */
    fun installCrashHandler() {
        synchronized(lock) {
            if (crashHandlerInstalled) return
            crashHandlerInstalled = true
        }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                appendText(
                    "crash_stack",
                    "thread=${thread.name} time=${System.currentTimeMillis()}\n" +
                        error.stackTraceToString(),
                )
            }
            if (previous != null) {
                previous.uncaughtException(thread, error)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
            }
        }
    }

    private fun file(): File = File(App.context.filesDir, "livephoto_probe.txt")

    // crash_stack 单独落盘（2026-12-08 防抹改动，保留）：此前与其它段共用一个
    // 180KB 文件，write() 超限时整文件清空再写——正常刷几页超话大 JSON 就能顶满，
    // 下一次写入会把 crash_stack 一并抹掉。单独文件后不再受清空逻辑影响。
    private fun crashFile(): File = File(App.context.filesDir, "crash_stack.txt")

    fun append(section: String, json: JSONObject?) {
        runCatching {
            val body = if (json == null) "<null>" else redact(json).toString(2)
            write(section, "==== $section ====\n$body\n")
        }
    }

    fun appendText(section: String, body: String) {
        runCatching { write(section, "==== $section ====\n$body\n") }
    }

    private fun write(section: String, text: String) {
        synchronized(lock) {
            if (section == "crash_stack") {
                crashFile().appendText(text)
                return
            }
            val f = file()
            if (f.exists() && f.length() > MAX_BYTES) f.writeText("")
            f.appendText(text)
        }
    }

    fun read(): String = runCatching {
        file().takeIf { it.exists() }?.readText().orEmpty() +
            crashFile().takeIf { it.exists() }?.readText().orEmpty()
    }.getOrDefault("")

    private fun redactValue(key: String, value: Any?): Any? {
        val k = key.lowercase()
        if (k.contains("sign") || k.contains("token") || k.contains("secret") ||
            k.contains("gsid") || k.contains("cookie") || k.contains("validator") || k == "auth"
        ) {
            return "<redacted>"
        }
        return when (value) {
            is JSONObject -> redact(value)
            is JSONArray -> redact(value)
            is String -> when {
                value.startsWith("http") -> value.substringBefore('?')
                value.length > 100 -> value.take(60) + "…(" + value.length + ")"
                else -> value
            }
            else -> value
        }
    }

    private fun redact(json: JSONObject): JSONObject {
        val out = JSONObject()
        val keys = json.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            out.put(k, redactValue(k, json.opt(k)) ?: JSONObject.NULL)
        }
        return out
    }

    private fun redact(arr: JSONArray): JSONArray {
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            out.put(redactValue("", arr.opt(i)) ?: JSONObject.NULL)
        }
        return out
    }
}
