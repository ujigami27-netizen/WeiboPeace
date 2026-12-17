package com.mibo.app.data

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Disk cache for GET responses. Lists are intentionally allowed to go stale: the app
 * shows the cached page on entry and only hits the network when the user pulls to
 * refresh or explicitly asks for a reload. Keys include the session cookie so accounts
 * never see each other's pages.
 */
class CacheStore(context: Context) {
    private val dir = File(context.filesDir, "http-cache").apply { mkdirs() }
    private val maxBytes = 16L * 1024 * 1024

    /** 内存层：回看上一屏不再读盘解析。40 条 LRU，key 与磁盘一致（含 cookie 哈希）。 */
    private val memory = object : LinkedHashMap<String, JSONObject>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, JSONObject>) = size > 40
    }

    /** trim 攒批：累计写入 1MB 或 32 次才全目录扫一次；初值拉满，首写先清一轮旧缓存。 */
    private var bytesSinceTrim = Long.MAX_VALUE / 2
    private var writesSinceTrim = 0

    fun key(url: String, cookie: String?): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(((cookie ?: "") + "\n" + url).toByteArray())
        val out = StringBuilder(digest.size * 2)
        digest.forEach { byte ->
            val value = byte.toInt() and 0xff
            out.append(HEX[value ushr 4]).append(HEX[value and 0x0f])
        }
        return out.toString()
    }

    fun read(url: String, cookie: String?): JSONObject? {
        val k = key(url, cookie)
        synchronized(memory) { memory[k]?.let { return it } }
        val file = File(dir, k + ".json")
        if (!file.exists()) return null
        val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return null
        synchronized(memory) { memory[k] = json }
        return json
    }

    fun write(url: String, cookie: String?, json: JSONObject) {
        runCatching {
            val k = key(url, cookie)
            val text = json.toString()
            File(dir, k + ".json").writeText(text)
            synchronized(memory) { memory[k] = json }
            bytesSinceTrim += text.length
            if (++writesSinceTrim >= 32 || bytesSinceTrim >= 1024 * 1024) {
                writesSinceTrim = 0
                bytesSinceTrim = 0
                trim()
            }
        }
    }

    fun invalidate(url: String, cookie: String?) {
        val k = key(url, cookie)
        synchronized(memory) { memory.remove(k) }
        runCatching { File(dir, k + ".json").delete() }
    }

    fun clear() {
        synchronized(memory) { memory.clear() }
        runCatching { dir.listFiles()?.forEach { it.delete() } }
    }

    private fun trim() {
        val files = dir.listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        files.sortedBy { it.lastModified() }.forEach { file ->
            if (total <= maxBytes) return
            total -= file.length()
            file.delete()
        }
    }

    private companion object {
        val HEX = "0123456789abcdef".toCharArray()
    }
}
