package com.mibo.app.data

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class SuperTopicStoreTest {

    private val sampleId = "1008083da293788e69d1df81b6832c26b94d34"
    private val otherId = "10080873b0cd20a108df1955d55cf6dc5da5f4"

    private class FakeKv : SuperTopicKeyValueStore {
        val map = HashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
        }
    }

    private fun topic(id: String, title: String) = TopicItem(
        title = title,
        containerId = id,
        pic = "https://example.com/$title.jpg",
    )

    @Test
    fun beijingDateKeyRollsOverAtBeijingMidnight() {
        // 2026-12-14T15:59Z 是北京时间 23:59，仍是 14 日；16:00Z 起是 15 日。
        assertEquals(
            "2026-12-14",
            beijingDateKey(Instant.parse("2026-12-14T15:59:00Z").toEpochMilli()),
        )
        assertEquals(
            "2026-12-15",
            beijingDateKey(Instant.parse("2026-12-14T16:00:00Z").toEpochMilli()),
        )
    }

    @Test
    fun canonicalIdStripsPrefixesAndChannelSuffixes() {
        assertEquals(sampleId, canonicalSuperTopicId(sampleId))
        assertEquals(sampleId, canonicalSuperTopicId("1022:$sampleId"))
        assertEquals(sampleId, canonicalSuperTopicId("${sampleId}_-_feed"))
        assertEquals(sampleId, canonicalSuperTopicId("${sampleId}_-_sort_time"))
        assertEquals(
            sampleId,
            canonicalSuperTopicId("https://weibo.com/p/$sampleId/super_index"),
        )
        assertNull(canonicalSuperTopicId(null))
        assertNull(canonicalSuperTopicId(""))
        assertNull(canonicalSuperTopicId("100808rec"))
    }

    @Test
    fun checkedAndPinnedPersistPerAccountAndReload() {
        val kv = FakeKv()
        var uid: String? = "111"
        val noon = Instant.parse("2026-12-14T04:00:00Z").toEpochMilli()
        val store = SuperTopicStore(kv, { uid }) { noon }
        store.recordCheckIn(sampleId, true)
        store.recordCheckIn(otherId, false)
        assertTrue(store.togglePin(topic(sampleId, "云图计划")))
        // 落盘键带 uid 与北京时间日期；false 不落盘。
        assertEquals(
            "[\"$sampleId\"]",
            kv.map[superTopicCheckedPrefKey("111", "2026-12-14")],
        )
        assertTrue(kv.map.containsKey(superTopicPinnedPrefKey("111")))

        // 新实例同账号：已签与置顶装回来，false 不在。
        val reloaded = SuperTopicStore(kv, { uid }) { noon }
        assertEquals(true, reloaded.checkedIn(sampleId))
        assertNull(reloaded.checkedIn(otherId))
        assertEquals(listOf(sampleId), reloaded.pinnedTopics.map { it.containerId })

        // 切号走 reset：内存清空，新账号看不到旧账号状态，自己的为空。
        reloaded.reset()
        uid = "222"
        assertNull(reloaded.checkedIn(sampleId))
        assertTrue(reloaded.pinnedTopics.isEmpty())

        // 切回旧账号：按 uid 重新装载。
        reloaded.reset()
        uid = "111"
        assertEquals(true, reloaded.checkedIn(sampleId))
        assertEquals(1, reloaded.pinnedTopics.size)
    }

    @Test
    fun uidChangeWithoutResetStillClearsScope() {
        val kv = FakeKv()
        var uid: String? = "111"
        val noon = Instant.parse("2026-12-14T04:00:00Z").toEpochMilli()
        val store = SuperTopicStore(kv, { uid }) { noon }
        store.recordCheckIn(sampleId, true)
        store.togglePin(topic(sampleId, "云图计划"))
        // 没走 reset 直接换 uid（防御路径）：旧状态不能串到新账号。
        uid = "222"
        assertNull(store.checkedIn(sampleId))
        assertTrue(store.pinnedTopics.isEmpty())
        assertFalse(store.isPinned(sampleId))
    }

    @Test
    fun dayRolloverClearsCheckedButKeepsPinned() {
        val kv = FakeKv()
        var now = Instant.parse("2026-12-14T15:00:00Z").toEpochMilli()
        val store = SuperTopicStore(kv, { "111" }) { now }
        store.recordCheckIn(sampleId, true)
        store.togglePin(topic(sampleId, "云图计划"))
        now = Instant.parse("2026-12-14T16:30:00Z").toEpochMilli()
        assertNull(store.checkedIn(sampleId))
        assertEquals(1, store.pinnedTopics.size)
    }

    @Test
    fun clearUncheckedDropsFalseKeepsTrueAndTrueIsIrreversible() {
        val kv = FakeKv()
        val noon = Instant.parse("2026-12-14T04:00:00Z").toEpochMilli()
        val store = SuperTopicStore(kv, { "111" }) { noon }
        store.recordCheckIn(sampleId, true)
        store.recordCheckIn(otherId, false)
        // 今日已签不可被迟到的 false 打回。
        store.recordCheckIn(sampleId, false)
        assertEquals(true, store.checkedIn(sampleId))
        // 下拉刷新清 false：他端签到后可重新探活，true 保留。
        store.clearUncheckedCache()
        assertEquals(true, store.checkedIn(sampleId))
        assertNull(store.checkedIn(otherId))
        assertEquals(setOf(sampleId), store.checkedIdsSnapshot())
    }

    @Test
    fun togglePinOrderAndApplyPinsDedupesWithFresherServerItem() {
        val kv = FakeKv()
        val noon = Instant.parse("2026-12-14T04:00:00Z").toEpochMilli()
        val store = SuperTopicStore(kv, { "111" }) { noon }
        assertTrue(store.togglePin(topic(sampleId, "旧标题")))
        assertTrue(store.togglePin(topic(otherId, "曼城")))
        // 最近 pin 的在前。
        assertEquals(
            listOf(otherId, sampleId),
            store.pinnedTopics.map { it.containerId },
        )
        val server = listOf(
            topic(sampleId, "新标题"),
            topic("100808aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "路人"),
        )
        val applied = store.applyPins(server)
        assertEquals(
            listOf(otherId, sampleId, "100808aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"),
            applied.map { it.containerId },
        )
        // 置顶位用服务端较新的条目，不重复。
        assertEquals("新标题", applied[1].title)
        // 再 toggle 是取消置顶并落盘。
        assertFalse(store.togglePin(topic(otherId, "曼城")))
        assertEquals(listOf(sampleId), store.pinnedTopics.map { it.containerId })
        val reloaded = SuperTopicStore(kv, { "111" }) { noon }
        assertEquals(listOf(sampleId), reloaded.pinnedTopics.map { it.containerId })
    }

    @Test
    fun hydrateFillsUnknownSkipsKnownAndAbortsOnAuth() = runBlocking {
        val kv = FakeKv()
        val noon = Instant.parse("2026-12-14T04:00:00Z").toEpochMilli()
        val store = SuperTopicStore(kv, { "111" }) { noon }
        store.recordCheckIn(sampleId, false)
        val called = ArrayList<String>()
        store.hydrateCheckInStates(
            listOf(topic(sampleId, "已知"), topic(otherId, "未知"), topic(otherId, "重复")),
        ) { id ->
            called += id
            SuperTopicExtendState(id, checkedIn = true, followed = true)
        }
        // 已知 false 与重复 id 都不探。
        assertEquals(listOf(otherId), called)
        assertEquals(true, store.checkedIn(otherId))
        assertEquals(true, store.followed(otherId))
        assertFalse(store.hydrating)

        // 登录失效整批停：后面的 id 不再探。
        val thirdId = "100808bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        val fourthId = "100808cccccccccccccccccccccccccccccccc"
        val abortedCalls = ArrayList<String>()
        store.hydrateCheckInStates(
            listOf(topic(thirdId, "三"), topic(fourthId, "四")),
            concurrency = 1,
        ) { id ->
            abortedCalls += id
            throw ApiException("登录态已失效，请重新登录", "-100")
        }
        assertEquals(listOf(thirdId), abortedCalls)
        assertNull(store.checkedIn(thirdId))
    }

    @Test
    fun desktopFollowedReadsOnlyDataListAndIgnoresFixedData() {
        val root = JSONObject(
            """
            {
              "ok": 1,
              "data": {
                "name": "关注的超话",
                "max_page": 2,
                "fixedData": [
                  {"name": "推荐超话", "list": [
                    {"title": "GTA6", "oid": "1022:$otherId", "following": false}
                  ]}
                ],
                "list": [
                  {
                    "title": "云图计划",
                    "oid": "1022:$sampleId",
                    "pic": "//wx1.sinaimg.cn/yt.jpg",
                    "content1": "LV.7 少女前线：云图计划",
                    "content2": "粉丝数：221604",
                    "following": true
                  },
                  {
                    "title": "未关注占位",
                    "oid": "1022:$otherId",
                    "following": false
                  }
                ]
              }
            }
            """.trimIndent(),
        )
        val (items, next) = parseDesktopFollowedSuperTopics(root, 1)
        assertEquals(1, items.size)
        assertEquals("云图计划", items[0].title)
        assertEquals(sampleId, items[0].containerId)
        assertEquals("https://wx1.sinaimg.cn/yt.jpg", items[0].pic)
        assertEquals("LV.7 少女前线：云图计划", items[0].desc1)
        assertEquals("粉丝数：221604", items[0].desc2)
        assertEquals("w:2", next)
        // 最后一页无下一页游标。
        assertEquals("", parseDesktopFollowedSuperTopics(root, 2).second)
    }

    @Test
    fun extendStateAndFollowResultParsing() {
        val extend = parseSuperTopicExtendState(
            JSONObject("""{"is_checked": 1, "is_followed": true}"""),
            "1022:$sampleId",
        )
        assertEquals(sampleId, extend.containerId)
        assertEquals(true, extend.checkedIn)
        assertEquals(true, extend.followed)

        val byText = parseSuperTopicExtendState(
            JSONObject("""{"sign_btn_text": "签到", "follow_btn_text": "关注"}"""),
            sampleId,
        )
        assertEquals(false, byText.checkedIn)
        assertEquals(false, byText.followed)

        val unknown = parseSuperTopicExtendState(JSONObject("{}"), sampleId)
        assertNull(unknown.checkedIn)
        assertNull(unknown.followed)

        assertTrue(
            parseSuperTopicFollowResult(
                JSONObject("""{"code": 100000, "follow_btn_text": "已关注"}"""),
                follow = true,
            ).ok,
        )
        // code 成功但按钮仍是关注：撞上限，没关上。
        assertFalse(
            parseSuperTopicFollowResult(
                JSONObject(
                    """{"code": 100000, "follow_btn_text": "关注", "msg": "关注上限"}""",
                ),
                follow = true,
            ).ok,
        )
        assertTrue(
            parseSuperTopicFollowResult(
                JSONObject("""{"code": 10000}"""),
                follow = false,
            ).ok,
        )
        assertTrue(
            parseSuperTopicFollowResult(
                JSONObject("""{"code": 100003}"""),
                follow = true,
            ).authExpired,
        )
    }
}
