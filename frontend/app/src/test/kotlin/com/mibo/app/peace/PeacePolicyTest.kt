package com.mibo.app.peace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class PeacePolicyTest {
    private var nowMs = 1_700_000_000_000L

    @Before
    fun setUp() {
        nowMs = 1_700_000_000_000L
        PeacePolicy.resetForTest { nowMs }
    }

    @Test
    fun lockedByDefaultAndBlocksWrites() {
        assertTrue(PeacePolicy.isLocked())
        assertFalse(PeacePolicy.isWritable())
        assertEquals(0, PeacePolicy.remainingUnlockSeconds())

        try {
            PeacePolicy.requireWritable("发布微博")
            fail("Expected ReadOnlyBlockedException")
        } catch (e: PeacePolicy.ReadOnlyBlockedException) {
            assertEquals("发布微博", e.action)
        }
        assertEquals(1, PeacePolicy.blockedLog.size)
        assertEquals("发布微博", PeacePolicy.blockedLog.first().action)
    }

    @Test
    fun temporaryUnlockExpiresAutomaticallyAfter15Minutes() {
        PeacePolicy.unlockTemporarily()
        assertFalse(PeacePolicy.isLocked())
        assertTrue(PeacePolicy.isWritable())
        assertEquals(900, PeacePolicy.remainingUnlockSeconds())

        // Write passes while unlocked
        PeacePolicy.requireWritable("发表评论")
        assertTrue(PeacePolicy.blockedLog.isEmpty())

        // Advance 14m59s -> still unlocked
        nowMs += 14L * 60L * 1000L + 59_000L
        assertFalse(PeacePolicy.isLocked())
        assertEquals(1, PeacePolicy.remainingUnlockSeconds())

        // Advance past 15m -> automatically re-locked
        nowMs += 1_000L
        assertTrue(PeacePolicy.isLocked())
        assertEquals(0, PeacePolicy.remainingUnlockSeconds())
    }

    @Test
    fun lockNowRelocksImmediatelyAndLogIsBounded() {
        PeacePolicy.unlockTemporarily()
        assertTrue(PeacePolicy.isWritable())
        PeacePolicy.lockNow()
        assertTrue(PeacePolicy.isLocked())

        repeat(PeacePolicy.MAX_BLOCKED_LOG + 25) { i ->
            PeacePolicy.recordBlocked("action-$i")
        }
        assertEquals(PeacePolicy.MAX_BLOCKED_LOG, PeacePolicy.blockedLog.size)
        assertEquals("action-${PeacePolicy.MAX_BLOCKED_LOG + 24}", PeacePolicy.blockedLog.first().action)
    }

    @Test
    fun shareAndShopJumpAreAlwaysBlocked() {
        assertTrue(PeacePolicy.SHARE_ALWAYS_BLOCKED)
        assertTrue(PeacePolicy.SHOP_JUMP_ALWAYS_BLOCKED)
    }
}
