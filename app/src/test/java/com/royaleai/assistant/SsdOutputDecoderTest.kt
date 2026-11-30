package com.royaleai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SsdOutputDecoderTest {
    @Test fun convertsYxyxBoxesToLtrbCandidates() {
        val result = SsdOutputDecoder.decode(
            boxesYxyx = floatArrayOf(0.1f, 0.2f, 0.7f, 0.8f),
            classIds = floatArrayOf(12f),
            scores = floatArrayOf(0.9f),
            reportedCount = 1f
        ).single()
        assertEquals(12, result.classId)
        assertEquals(0.2f, result.left, 0.0001f)
        assertEquals(0.1f, result.top, 0.0001f)
        assertEquals(0.8f, result.right, 0.0001f)
        assertEquals(0.7f, result.bottom, 0.0001f)
    }

    @Test fun filtersLowConfidenceAndNonFiniteRows() {
        val result = SsdOutputDecoder.decode(
            boxesYxyx = floatArrayOf(
                0.1f, 0.1f, 0.4f, 0.4f,
                0.2f, 0.2f, 0.5f, 0.5f,
                Float.NaN, 0.1f, 0.4f, 0.4f
            ),
            classIds = floatArrayOf(1f, 2f, 3f),
            scores = floatArrayOf(0.9f, 0.2f, 0.95f),
            reportedCount = 3f
        )
        assertEquals(1, result.size)
        assertEquals(1, result.single().classId)
    }

    @Test fun clampsReportedCountToAvailableRows() {
        val result = SsdOutputDecoder.decode(
            boxesYxyx = floatArrayOf(0.1f, 0.1f, 0.4f, 0.4f),
            classIds = floatArrayOf(4f),
            scores = floatArrayOf(0.8f),
            reportedCount = 99f
        )
        assertEquals(1, result.size)
    }

    @Test fun ignoresNonIntegralClassIdsInsteadOfTruncatingThem() {
        val result = SsdOutputDecoder.decode(
            boxesYxyx = floatArrayOf(
                0.1f, 0.1f, 0.4f, 0.4f,
                0.2f, 0.2f, 0.5f, 0.5f
            ),
            classIds = floatArrayOf(2.5f, 7f),
            scores = floatArrayOf(0.95f, 0.9f),
            reportedCount = 2f
        )
        assertEquals(1, result.size)
        assertEquals(7, result.single().classId)
    }


    @Test fun rejectsFractionalReportedDetectionCount() {
        try {
            SsdOutputDecoder.decode(
                boxesYxyx = floatArrayOf(0.1f, 0.1f, 0.4f, 0.4f),
                classIds = floatArrayOf(1f),
                scores = floatArrayOf(0.9f),
                reportedCount = 0.5f
            )
            assertTrue("Expected fractional detection count to be rejected", false)
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test fun rejectsMalformedBoxTensor() {
        try {
            SsdOutputDecoder.decode(floatArrayOf(0f, 1f, 2f), floatArrayOf(1f), floatArrayOf(1f), 1f)
            assertTrue("Expected malformed tensor to be rejected", false)
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }
}
