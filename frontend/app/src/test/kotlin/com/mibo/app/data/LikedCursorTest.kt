package com.mibo.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LikedCursorTest {

    @Test
    fun firstPageHasNoCursor() {
        assertEquals(1 to null, parseLikedCursor(null))
        assertEquals(1 to null, parseLikedCursor(""))
    }

    @Test
    fun pageAdvancesWhilePageHasItems() {
        // 赞容器按 page 翻页：即使服务端不回 since_id，也要能续翻到以前的赞。
        val next = nextLikedCursor(page = 1, sinceId = null, itemCount = 20)
        assertEquals("2|", next)
        assertEquals(2 to null, parseLikedCursor(next))
        assertEquals("3|", nextLikedCursor(page = 2, sinceId = null, itemCount = 7))
    }

    @Test
    fun emptyPageEndsPagination() {
        assertNull(nextLikedCursor(page = 5, sinceId = "123", itemCount = 0))
    }

    @Test
    fun sinceIdIsCarriedAlongsidePage() {
        val next = nextLikedCursor(page = 1, sinceId = "5201234567890123", itemCount = 20)
        assertEquals(2 to "5201234567890123", parseLikedCursor(next))
    }

    @Test
    fun zeroSinceIdIsDropped() {
        assertEquals("2|", nextLikedCursor(page = 1, sinceId = "0", itemCount = 20))
        assertEquals(2 to null, parseLikedCursor("2|0"))
    }

    @Test
    fun legacyCursorsStillParse() {
        // 旧桌面端游标是纯页码，旧客户端游标是纯 since_id 长数字。
        assertEquals(3 to null, parseLikedCursor("3"))
        assertEquals(1 to "5201234567890123", parseLikedCursor("5201234567890123"))
    }
}
