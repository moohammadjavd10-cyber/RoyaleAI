package com.royaleai.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class YoloDetectionPipelineTest {
    private val spec = YoloOutputSpec(
        classCount = 2,
        layout = YoloTensorLayout.FEATURES_LAST,
        coordinateUnits = YoloCoordinateUnits.NORMALIZED,
        inputWidth = 640,
        inputHeight = 640
    )

    private fun metadata(shape: List<Int>, type: String = "FLOAT32") =
        LiteRtModelInspector.TensorReport(
            index = 0, name = "Identity", shape = shape,
            shapeSignature = shape, dataType = type, byteSize = 0,
            quantizationScale = 0f, quantizationZeroPoint = 0
        )

    @Test fun appliesClassAwareNmsAfterYoloDecode() {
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

    @Test fun inspectedOutputMetadataSuppliesPredictionCount() {
        val detections = YoloDetectionPipeline.decodeAndProcess(
            tensor = floatArrayOf(
                0.5f, 0.5f, 0.4f, 0.4f, 0.9f, 0.1f,
                0.5f, 0.5f, 0.4f, 0.4f, 0.1f, 0.95f
            ),
            outputMetadata = metadata(listOf(1, 2, 6)),
            spec = spec
        )
        assertEquals(2, detections.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun inspectedMetadataRejectsLayoutMismatchBeforeDecode() {
        YoloDetectionPipeline.decodeAndProcess(
            tensor = FloatArray(12),
            outputMetadata = metadata(listOf(1, 6, 2)),
            spec = spec
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun inspectedMetadataRejectsWrongDataTypeBeforeDecode() {
        YoloDetectionPipeline.decodeAndProcess(
            tensor = FloatArray(12),
            outputMetadata = metadata(listOf(1, 2, 6), "INT8"),
            spec = spec
        )
    }
}
