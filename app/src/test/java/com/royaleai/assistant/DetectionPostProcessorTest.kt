package com.royaleai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DetectionPostProcessorTest {
    private fun box(
        classId: Int = 1,
        confidence: Float = 0.9f,
        left: Float = 0.1f,
        top: Float = 0.1f,
        right: Float = 0.5f,
        bottom: Float = 0.5f
    ) = DetectionCandidate(classId, confidence, left, top, right, bottom)

    @Test
    fun suppressesOverlappingBoxesOfSameClass() {
        val result = DetectionPostProcessor.process(
            listOf(box(confidence = 0.9f), box(confidence = 0.8f, left = 0.12f, top = 0.12f, right = 0.48f, bottom = 0.48f)),
            confidenceThreshold = 0.1f,
            iouThreshold = 0.5f
        )
        assertEquals(1, result.size)
        assertEquals(0.9f, result.single().confidence)
    }

    @Test
    fun keepsOverlappingBoxesOfDifferentClasses() {
        val result = DetectionPostProcessor.process(
            listOf(box(classId = 1), box(classId = 2, confidence = 0.8f)),
            confidenceThreshold = 0.1f
        )
        assertEquals(2, result.size)
    }

    @Test
    fun removesMalformedAndLowConfidenceCandidates() {
        val result = DetectionPostProcessor.process(
            listOf(
                box(confidence = 0.2f),
                box(left = -0.1f),
                box(left = 0.7f, right = 0.6f),
                box(confidence = Float.NaN),
                box(classId = -1)
            ),
            confidenceThreshold = 0.5f
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun respectsMaximumDetectionCount() {
        val result = DetectionPostProcessor.process(
            listOf(box(classId = 1), box(classId = 2, confidence = 0.8f), box(classId = 3, confidence = 0.7f)),
            confidenceThreshold = 0.1f,
            maxDetections = 2
        )
        assertEquals(listOf(1, 2), result.map { it.classId })
    }

    @Test
    fun exposesArenaRelativeCenter() {
        val result = DetectionPostProcessor.process(listOf(box()), confidenceThreshold = 0.1f)
        assertEquals(0.3f, result.single().centerX, 0.0001f)
        assertEquals(0.3f, result.single().centerY, 0.0001f)
    }
}
