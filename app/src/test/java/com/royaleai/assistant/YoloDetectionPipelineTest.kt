package com.royaleai.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class YoloDetectionPipelineTest {
    @Test fun appliesClassAwareNmsAfterYoloDecode() {
        val spec = YoloOutputSpec(
            classCount = 2,
            layout = YoloTensorLayout.FEATURES_LAST,
            coordinateUnits = YoloCoordinateUnits.NORMALIZED,
            inputWidth = 640,
            inputHeight = 640
        )
        val detections = YoloDetectionPipeline.decodeAndProcess(
            tensor = floatArrayOf(
                0.5f, 0.5f, 0.4f, 0.4f, 0.9f, 0.1f,
                0.51f, 0.5f, 0.4f, 0.4f, 0.8f, 0.2f,
                0.5f, 0.5f, 0.4f, 0.4f, 0.1f, 0.95f
            ),
            predictionCount = 3,
            spec = spec,
            scoreThreshold = 0.25f,
            iouThreshold = 0.5f
        )
        // First two overlap and share class 0; third overlaps but is class 1.
        assertEquals(2, detections.size)
        assertEquals(0, detections[0].classId)
        assertEquals(1, detections[1].classId)
    }
}
