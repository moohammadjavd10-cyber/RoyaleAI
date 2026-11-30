package com.royaleai.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class ArenaCropGeometryTest {
    @Test fun convertsNormalizedBoundsToPixelCropUsingExclusiveEdges() {
        val crop = ArenaCropGeometry.toPixelRect(
            NormalizedArenaRect(0.1f, 0.2f, 0.9f, 0.8f),
            frameWidth = 1000,
            frameHeight = 500
        )
        assertEquals(PixelCropRect(100, 100, 900, 400), crop)
        assertEquals(800, crop.width)
        assertEquals(300, crop.height)
    }

    @Test fun roundsOutwardForFractionalPixelBounds() {
        val crop = ArenaCropGeometry.toPixelRect(
            NormalizedArenaRect(0.101f, 0.201f, 0.899f, 0.799f),
            100,
            100
        )
        assertEquals(PixelCropRect(10, 20, 90, 80), crop)
    }

    @Test fun mapsCroppedDetectionBackToFullFrameCoordinates() {
        val arena = NormalizedArenaRect(0.1f, 0.2f, 0.9f, 0.8f)
        val mapped = ArenaCropGeometry.toFrameBox(
            NormalizedBox(0.25f, 0.5f, 0.75f, 1f),
            arena
        )
        assertEquals(0.3f, mapped.left, 0.0001f)
        assertEquals(0.5f, mapped.top, 0.0001f)
        assertEquals(0.7f, mapped.right, 0.0001f)
        assertEquals(0.8f, mapped.bottom, 0.0001f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOutOfFrameCalibration() {
        NormalizedArenaRect(-0.1f, 0f, 0.9f, 1f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmptyRectangle() {
        NormalizedArenaRect(0.5f, 0.2f, 0.5f, 0.8f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidFrameDimensions() {
        ArenaCropGeometry.toPixelRect(NormalizedArenaRect(0f, 0f, 1f, 1f), 0, 100)
    }
}
