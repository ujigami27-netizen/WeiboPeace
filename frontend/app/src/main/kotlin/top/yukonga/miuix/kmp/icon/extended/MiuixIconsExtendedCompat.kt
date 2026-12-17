// Miuix 0.9.5-rc03 起旧 `miuix-icons` 模块被移除，图标改由 `miuix-icons-symbol` 的
// 可变符号图标（MiuixIcons.Symbol.*，类型 VariableSymbol）提供，而本应用各处按旧口径
// 以 ImageVector 形式引用 `MiuixIcons.<名>` 并从 icon.extended 包导入。
// 这里在原包名下补一层同名扩展属性，把符号图标按默认字重转成 ImageVector 并缓存，
// 使既有导入与调用点零改动。个别旧名在符号库里改了名，按库内自身用法对齐：
// Close -> Close1（库内 Snackbar/搜索浮层等关闭按钮均用 Close1）、
// ExpandMore -> ExpandMore1、Sort -> Sort1（均取 1 号字形）、
// Home -> HomeScreen（库示例导航栏主页项用 HomeScreen）。
package top.yukonga.miuix.kmp.icon.extended

import androidx.compose.ui.graphics.vector.ImageVector
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.All
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.Clear
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Community
import top.yukonga.miuix.kmp.icon.symbol.Contacts
import top.yukonga.miuix.kmp.icon.symbol.ContactsCircle
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Create
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.ExpandLess
import top.yukonga.miuix.kmp.icon.symbol.ExpandMore1
import top.yukonga.miuix.kmp.icon.symbol.Favorites
import top.yukonga.miuix.kmp.icon.symbol.Forward
import top.yukonga.miuix.kmp.icon.symbol.GridView
import top.yukonga.miuix.kmp.icon.symbol.Hide
import top.yukonga.miuix.kmp.icon.symbol.HomeScreen
import top.yukonga.miuix.kmp.icon.symbol.Image
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.Location
import top.yukonga.miuix.kmp.icon.symbol.Lock
import top.yukonga.miuix.kmp.icon.symbol.Messages
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Pause
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.icon.symbol.Promotions
import top.yukonga.miuix.kmp.icon.symbol.Recent
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Rename
import top.yukonga.miuix.kmp.icon.symbol.Reply
import top.yukonga.miuix.kmp.icon.symbol.Report
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Send
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.icon.symbol.Share
import top.yukonga.miuix.kmp.icon.symbol.Sort1
import top.yukonga.miuix.kmp.icon.symbol.Tune
import top.yukonga.miuix.kmp.icon.symbol.Undo
import top.yukonga.miuix.kmp.icon.symbol.VolumeOff
import top.yukonga.miuix.kmp.icon.symbol.VolumeUp
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.toImageVector

private val symbolVectorCache = HashMap<String, ImageVector>()

private fun symbolVector(symbol: VariableSymbol): ImageVector =
    synchronized(symbolVectorCache) {
        symbolVectorCache.getOrPut(symbol.name) { symbol.toImageVector() }
    }

val MiuixIcons.Add: ImageVector get() = symbolVector(MiuixIcons.Symbol.Add)

val MiuixIcons.All: ImageVector get() = symbolVector(MiuixIcons.Symbol.All)

val MiuixIcons.Back: ImageVector get() = symbolVector(MiuixIcons.Symbol.Back)

val MiuixIcons.Clear: ImageVector get() = symbolVector(MiuixIcons.Symbol.Clear)

val MiuixIcons.Close: ImageVector get() = symbolVector(MiuixIcons.Symbol.Close1)

val MiuixIcons.Community: ImageVector get() = symbolVector(MiuixIcons.Symbol.Community)

val MiuixIcons.Contacts: ImageVector get() = symbolVector(MiuixIcons.Symbol.Contacts)

val MiuixIcons.ContactsCircle: ImageVector get() = symbolVector(MiuixIcons.Symbol.ContactsCircle)

val MiuixIcons.Copy: ImageVector get() = symbolVector(MiuixIcons.Symbol.Copy)

val MiuixIcons.Create: ImageVector get() = symbolVector(MiuixIcons.Symbol.Create)

val MiuixIcons.Delete: ImageVector get() = symbolVector(MiuixIcons.Symbol.Delete)

val MiuixIcons.Download: ImageVector get() = symbolVector(MiuixIcons.Symbol.Download)

val MiuixIcons.Edit: ImageVector get() = symbolVector(MiuixIcons.Symbol.Edit)

val MiuixIcons.ExpandLess: ImageVector get() = symbolVector(MiuixIcons.Symbol.ExpandLess)

val MiuixIcons.ExpandMore: ImageVector get() = symbolVector(MiuixIcons.Symbol.ExpandMore1)

val MiuixIcons.Favorites: ImageVector get() = symbolVector(MiuixIcons.Symbol.Favorites)

val MiuixIcons.Forward: ImageVector get() = symbolVector(MiuixIcons.Symbol.Forward)

val MiuixIcons.GridView: ImageVector get() = symbolVector(MiuixIcons.Symbol.GridView)

val MiuixIcons.Hide: ImageVector get() = symbolVector(MiuixIcons.Symbol.Hide)

val MiuixIcons.Home: ImageVector get() = symbolVector(MiuixIcons.Symbol.HomeScreen)

val MiuixIcons.Image: ImageVector get() = symbolVector(MiuixIcons.Symbol.Image)

val MiuixIcons.Link: ImageVector get() = symbolVector(MiuixIcons.Symbol.Link)

val MiuixIcons.Location: ImageVector get() = symbolVector(MiuixIcons.Symbol.Location)

val MiuixIcons.Lock: ImageVector get() = symbolVector(MiuixIcons.Symbol.Lock)

val MiuixIcons.Messages: ImageVector get() = symbolVector(MiuixIcons.Symbol.Messages)

val MiuixIcons.More: ImageVector get() = symbolVector(MiuixIcons.Symbol.More)

val MiuixIcons.Ok: ImageVector get() = symbolVector(MiuixIcons.Symbol.Ok)

val MiuixIcons.Pause: ImageVector get() = symbolVector(MiuixIcons.Symbol.Pause)

val MiuixIcons.Play: ImageVector get() = symbolVector(MiuixIcons.Symbol.Play)

val MiuixIcons.Promotions: ImageVector get() = symbolVector(MiuixIcons.Symbol.Promotions)

val MiuixIcons.Recent: ImageVector get() = symbolVector(MiuixIcons.Symbol.Recent)

val MiuixIcons.Refresh: ImageVector get() = symbolVector(MiuixIcons.Symbol.Refresh)

val MiuixIcons.Rename: ImageVector get() = symbolVector(MiuixIcons.Symbol.Rename)

val MiuixIcons.Reply: ImageVector get() = symbolVector(MiuixIcons.Symbol.Reply)

val MiuixIcons.Report: ImageVector get() = symbolVector(MiuixIcons.Symbol.Report)

val MiuixIcons.Search: ImageVector get() = symbolVector(MiuixIcons.Symbol.Search)

val MiuixIcons.Send: ImageVector get() = symbolVector(MiuixIcons.Symbol.Send)

val MiuixIcons.Settings: ImageVector get() = symbolVector(MiuixIcons.Symbol.Settings)

val MiuixIcons.Share: ImageVector get() = symbolVector(MiuixIcons.Symbol.Share)

val MiuixIcons.Sort: ImageVector get() = symbolVector(MiuixIcons.Symbol.Sort1)

val MiuixIcons.Tune: ImageVector get() = symbolVector(MiuixIcons.Symbol.Tune)

val MiuixIcons.Undo: ImageVector get() = symbolVector(MiuixIcons.Symbol.Undo)

val MiuixIcons.VolumeOff: ImageVector get() = symbolVector(MiuixIcons.Symbol.VolumeOff)

val MiuixIcons.VolumeUp: ImageVector get() = symbolVector(MiuixIcons.Symbol.VolumeUp)
