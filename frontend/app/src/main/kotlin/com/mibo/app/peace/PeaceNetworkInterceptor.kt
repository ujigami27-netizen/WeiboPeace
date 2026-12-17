package com.mibo.app.peace

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * 微博Peace 底层 OkHttp 全局只读拦截器（对标 PiliPeace ReadOnlyInterceptor）。
 *
 * 挂在 Api.client 与 Api.uploadClient 最底层：
 * - 锁定态下按请求方法 + URL 路径兜底拦截全部主动对外输出（发博、编辑、评论、回复、转发、
 *   私信发送、媒体上传、资料/头像/封面修改、超话签到、网页举报）；
 * - 严格放行所有浏览读取、登录验证、点赞/收藏/关注/分组/投票，以及个人止损与边界管理
 *   （删自己微博/评论、修改自己微博可见范围、删私信会话、拉黑用户）；
 * - 临时解锁态下透明放行，恢复 100% 原版行为。
 */
object PeaceNetworkInterceptor : Interceptor {

    data class Rule(
        val id: String,
        val label: String,
        val matcher: (method: String, path: String, query: String) -> Boolean,
    )

    private val writeMethods = setOf("POST", "PUT", "PATCH")

    private val rules: List<Rule> = listOf(
        Rule("comment_create", "发表评论") { m, p, _ ->
            m in writeMethods && (p.endsWith("/comments/create") || p.contains("/api/comments/create"))
        },
        Rule("comment_reply", "回复评论") { m, p, _ ->
            m in writeMethods && (p.endsWith("/comments/reply") || p.contains("/api/comments/reply"))
        },
        Rule("status_publish", "发布微博") { m, p, _ ->
            m in writeMethods && (
                p.endsWith("/statuses/send") ||
                    p.endsWith("/statuses/update") ||
                    p.contains("/api/statuses/update")
                )
        },
        Rule("status_repost", "转发微博") { m, p, _ ->
            m in writeMethods && (p.endsWith("/statuses/repost") || p.contains("/api/statuses/repost"))
        },
        Rule("status_edit", "编辑微博") { m, p, _ ->
            m in writeMethods && p.contains("/ajax/statuses/modify") && !p.contains("modifyVisible")
        },
        Rule("dm_send", "发送私信") { m, p, _ ->
            m in writeMethods && (
                p.endsWith("/direct_messages/create") ||
                    p.contains("/api/chat/send") ||
                    p.contains("/api/groupchat/send") ||
                    (p.contains("/webim/") && p.contains("send_message"))
                )
        },
        Rule("profile_edit", "修改个人资料/头像/封面") { m, p, _ ->
            m in writeMethods && (
                p.contains("/ajax/setting/updateProfileBasic") ||
                    p.contains("/account/avatar_upload") ||
                    p.contains("/profile/set/pure/covers")
                )
        },
        Rule("media_upload", "上传图片/视频媒体") { m, p, _ ->
            m in writeMethods && (
                p.contains("/statuses/upload_pic") ||
                    p.contains("/api/statuses/uploadPic") ||
                    p.contains("/upload_img") ||
                    p.contains("/uniupload") ||
                    p.contains("/fileplatform") ||
                    p.contains("/multimedia/upload") ||
                    p.contains("/mss/media_upload") ||
                    p.contains("/direct_messages/upload_pic") ||
                    p.contains("/api/chat/upload") ||
                    p.contains("/interface/upload.php")
                )
        },
        Rule("supertopic_checkin", "超话签到") { _, p, q ->
            p.contains("/super/checkin") ||
                p.contains("/super/active_checkin") ||
                p.contains("/chaohua/page/checkin") ||
                (p.contains("button") && (q.contains("checkin", ignoreCase = true) || p.contains("checkin", ignoreCase = true)))
        },
        Rule("report_spam", "举报/投诉") { _, p, _ ->
            p.contains("/reportspam")
        },
    )

    /** 判断一次 HTTP 请求是否命中只读拦截规则；命中返回对应规则，否则返回 null。 */
    fun matchBlocked(method: String, url: String): Rule? {
        if (!PeacePolicy.isLocked()) return null
        val upperMethod = method.uppercase()
        val withoutFragment = url.substringBefore('#')
        val pathPart = withoutFragment.substringBefore('?')
        val queryPart = withoutFragment.substringAfter('?', "")
        val normalizedPath = if (pathPart.contains("://")) {
            val afterScheme = pathPart.substringAfter("://")
            val slashIdx = afterScheme.indexOf('/')
            if (slashIdx >= 0) afterScheme.substring(slashIdx) else "/"
        } else {
            pathPart
        }
        return rules.firstOrNull { it.matcher(upperMethod, normalizedPath, queryPart) }
    }

    /** 判断 WebView / Route.Web 目标链接是否属于只读态禁止访问的举报或对外输出页。 */
    fun isBlockedWebUrl(url: String): Boolean {
        if (!PeacePolicy.isLocked()) return false
        val lower = url.lowercase()
        return lower.contains("service.account.weibo.com/reportspam") ||
            lower.contains("/reportspam")
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val matched = matchBlocked(request.method, request.url.toString())
        if (matched != null) {
            PeacePolicy.recordBlocked("${matched.label} [${request.method} ${request.url.encodedPath}]")
            val msg = "微博Peace 只读模式已拦截：${matched.label}"
            val bodyJson = """{"ok":0,"errno":-403,"msg":"$msg"}"""
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(403)
                .message("Forbidden by WeiboPeace Read-Only Policy")
                .body(bodyJson.toResponseBody("application/json; charset=utf-8".toMediaType()))
                .build()
        }
        return chain.proceed(request)
    }
}
