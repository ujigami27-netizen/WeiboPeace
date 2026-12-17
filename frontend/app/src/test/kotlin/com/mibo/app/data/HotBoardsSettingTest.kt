package com.mibo.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class HotBoardsSettingTest {

    @Test
    fun singleTitle_appendsHotSuffixExceptRealtime() {
        assertEquals("实时热搜", HotBoard.Mine.singleTitle)
        assertEquals("全部热搜", HotBoard.Realtime.singleTitle)
        assertEquals("文娱热搜", HotBoard.Fun.singleTitle)
        assertEquals("社会热搜", HotBoard.Social.singleTitle)
        assertEquals("生活热搜", HotBoard.Life.singleTitle)
    }
}
