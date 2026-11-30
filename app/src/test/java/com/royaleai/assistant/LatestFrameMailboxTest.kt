package com.royaleai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LatestFrameMailboxTest {
    @Test
    fun takeLatestReturnsNewestOfferedValue() {
        val mailbox = LatestFrameMailbox<Int>()

        mailbox.offer(1)
        mailbox.offer(2)
        mailbox.offer(3)

        assertEquals(3, mailbox.takeLatest())
        assertFalse(mailbox.hasPending())
    }

    @Test
    fun takeLatestEmptiesMailbox() {
        val mailbox = LatestFrameMailbox<String>()

        mailbox.offer("frame")
        assertEquals("frame", mailbox.takeLatest())
        assertNull(mailbox.takeLatest())
    }

    @Test
    fun clearDiscardsPendingValue() {
        val mailbox = LatestFrameMailbox<Int>()

        mailbox.offer(42)
        mailbox.clear()

        assertFalse(mailbox.hasPending())
        assertNull(mailbox.takeLatest())
    }
}
