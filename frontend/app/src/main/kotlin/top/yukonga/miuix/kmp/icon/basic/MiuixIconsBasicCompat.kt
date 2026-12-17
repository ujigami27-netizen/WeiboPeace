// 同 icon.extended 的兼容层（见 MiuixIconsExtendedCompat.kt 的说明）：
// rc02 时代 icon.basic 包里只有 Close 被本应用引用（聊天页、搜索发现面板的关闭按钮，
// 原写作 MiuixIcons.Basic.Close，rc03 起 MiuixIcons 已无 Basic 子对象，调用点已改 MiuixIcons.Close）。
// 这里在原包名下补同名扩展属性，符号图标取库内关闭按钮通用的 Close1。
package top.yukonga.miuix.kmp.icon.basic

import androidx.compose.ui.graphics.vector.ImageVector
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.toImageVector

private val symbolVectorCache = HashMap<String, ImageVector>()

private fun symbolVector(symbol: VariableSymbol): ImageVector =
    synchronized(symbolVectorCache) {
        symbolVectorCache.getOrPut(symbol.name) { symbol.toImageVector() }
    }

val MiuixIcons.Close: ImageVector get() = symbolVector(MiuixIcons.Symbol.Close1)
