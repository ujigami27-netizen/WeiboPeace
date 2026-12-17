package com.mibo.app.peace

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

class PeaceNetworkInterceptorTest {

    @Before
    fun setUp() {
        PeacePolicy.resetForTest()
    }

    @Test
    fun blocksOutwardWriteAndReportEndpointsWhenLocked() {
        val blockedCases = listOf(
            "POST" to "https://api.weibo.cn/2/comments/create",
            "POST" to "https://m.weibo.cn/api/comments/create",
            "POST" to "https://weibo.com/ajax/comments/reply",
            "POST" to "https://api.weibo.cn/2/statuses/send",
            "POST" to "https://m.weibo.cn/api/statuses/update",
            "POST" to "https://api.weibo.cn/2/statuses/repost",
            "POST" to "https://weibo.com/ajax/statuses/modify",
            "POST" to "https://api.weibo.cn/2/direct_messages/create",
            "POST" to "https://m.weibo.cn/api/chat/send",
            "POST" to "https://m.weibo.cn/api/groupchat/send",
            "POST" to "https://api.weibo.com/webim/groupchat/send_message.json",
            "POST" to "https://picupload.weibo.com/interface/upload.php",
            "POST" to "https://upload.api.weibo.com/2/mss/media_upload.json?type=image",
            "POST" to "https://api.weibo.com/webim/2/direct_messages/upload_pic.json",
            "POST" to "https://m.weibo.cn/api/chat/upload",
            "POST" to "https://weibo.com/ajax_proxy/chaohua/page/checkin",
            "GET" to "http://i.huati.weibo.com/mobile/super/active_checkin?pageid=100808",
            "POST" to "https://weibo.com/ajax/setting/updateProfileBasic",
            "POST" to "https://api.weibo.cn/2/account/avatar_upload",
            "POST" to "https://api.weibo.cn/2/profile/set/pure/covers",
            "GET" to "https://weibo.com/p/aj/general/button?api=http://i.huati.weibo.com/aj/super/checkin",
            "GET" to "https://service.account.weibo.com/reportspam?rid=123&type=2",
        )
        for ((method, url) in blockedCases) {
            assertNotNull("Expected blocked: $method $url", PeaceNetworkInterceptor.matchBlocked(method, url))
        }
        assertTrue(PeaceNetworkInterceptor.isBlockedWebUrl("https://service.account.weibo.com/reportspam?rid=1&type=3"))
    }

    @Test
    fun allowsReadsLossPreventionAndLightInteractionsWhenLocked() {
        val allowedCases = listOf(
            "GET" to "https://api.weibo.cn/2/statuses/friends_timeline",
            "POST" to "https://api.weibo.cn/2/statuses/destroy",
            "POST" to "https://m.weibo.cn/api/comments/delete",
            "POST" to "https://api.weibo.cn/2/comments/destroy",
            "POST" to "https://weibo.com/ajax/statuses/modifyVisible",
            "POST" to "https://api.weibo.cn/2/direct_messages/destroy_batch",
            "POST" to "https://api.weibo.cn/2/blocks/create",
            "POST" to "https://weibo.com/ajax/statuses/filterUser",
            "POST" to "https://api.weibo.cn/2/attitudes/create",
            "POST" to "https://api.weibo.cn/2/friendships/create",
            "POST" to "https://vote.weibo.com/h5/ajax/join",
        )
        for ((method, url) in allowedCases) {
            assertNull("Expected allowed: $method $url", PeaceNetworkInterceptor.matchBlocked(method, url))
        }
        assertFalse(PeaceNetworkInterceptor.isBlockedWebUrl("https://weibo.com/u/123456"))
    }

    @Test
    fun allowsEverythingWhenTemporarilyUnlocked() {
        PeacePolicy.unlockTemporarily()
        assertNull(PeaceNetworkInterceptor.matchBlocked("POST", "https://api.weibo.cn/2/comments/create"))
        assertNull(PeaceNetworkInterceptor.matchBlocked("POST", "https://api.weibo.cn/2/statuses/send"))
        assertFalse(PeaceNetworkInterceptor.isBlockedWebUrl("https://service.account.weibo.com/reportspam?rid=1"))
    }
}
