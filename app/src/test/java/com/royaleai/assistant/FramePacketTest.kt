package com.royaleai.assistant

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class FramePacketTest {
    @Test
    fun storesFrameMetadataAndPayload() {
        val bytes = byteArrayOf(1, 2, 3)
        val packet = FramePacket(7L, 1234L, 640, 360, bytes)

        assertEquals(7L, packet.sequence)
        assertEquals(1234L, packet.timestampElapsedMs)
        assertEquals(640, packet.width)
        assertEquals(360, packet.height)
        assertArrayEquals(bytes, packet.jpegBytes())
    }

    @Test
    fun protectsPayloadFromCallerMutation() {
        val bytes = byteArrayOf(1, 2, 3)
        val packet = FramePacket(1L, 0L, 10, 10, bytes)
        bytes[0] = 9

        val returned = packet.jpegBytes()
        assertArrayEquals(byteArrayOf(1, 2, 3), returned)
        returned[1] = 9
        assertArrayEquals(byteArrayOf(1, 2, 3), packet.jpegBytes())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveSequence() {
        FramePacket(0L, 0L, 10, 10, byteArrayOf(1))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidDimensions() {
        FramePacket(1L, 0L, 0, 10, byteArrayOf(1))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmptyPayload() {
        FramePacket(1L, 0L, 10, 10, byteArrayOf())
    }
}
