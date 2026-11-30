package com.royaleai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CapturedFramePacketTest {
    @Test
    fun acceptsValidFrameAndPreservesMetadata() {
        val metadata = CapturedFrameMetadata(7L, 1234L, 640, 360)
        val packet = CapturedFramePacket(byteArrayOf(1, 2), metadata)
        assertEquals(metadata, packet.metadata)
    }

    @Test
    fun rejectsNonPositiveSequence() {
        assertThrows(IllegalArgumentException::class.java) {
            CapturedFrameMetadata(0L, 1234L, 640, 360)
        }
    }

    @Test
    fun rejectsNonPositiveTimestamp() {
        assertThrows(IllegalArgumentException::class.java) {
            CapturedFrameMetadata(1L, 0L, 640, 360)
        }
    }

    @Test
    fun rejectsInvalidDimensions() {
        assertThrows(IllegalArgumentException::class.java) {
            CapturedFrameMetadata(1L, 1234L, 640, 0)
        }
    }

    @Test
    fun rejectsEmptyJpeg() {
        assertThrows(IllegalArgumentException::class.java) {
            CapturedFramePacket(byteArrayOf(), CapturedFrameMetadata(1L, 1234L, 640, 360))
        }
    }
}
