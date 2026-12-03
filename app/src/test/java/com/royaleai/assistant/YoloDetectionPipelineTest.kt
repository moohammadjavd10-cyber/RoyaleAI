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

    private fun report(shape: List<Int>, type: String = "FLOAT32") =
        LiteRtModelInspector.Report(
            inputs = emptyList(),
            outputs = listOf(
                LiteRtModelInspector.TensorReport(
                    index = 0, name = "Identity", shape = shape,
                    shapeSignature = shape, dataType = type,
                    byteSize = shape.fold(4L) { total, dimension -> total * dimension }.toInt(),
                    quantizationScale = 0f, quantizationZeroPoint = 0
                )
            )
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
        assertEquals(2, detections.size)
        assertEquals(1, detections[0].classId)
        assertEquals(0, detections[1].classId)
    }

    @Test fun inspectedModelReportDrivesPredictionCount() {
        val detections = YoloDetectionPipeline.decodeAndProcess(
            tensor = floatArrayOf(
                0.5f, 0.5f, 0.4f, 0.4f, 0.9f, 0.1f,
                0.5f, 0.5f, 0.4f, 0.4f, 0.1f, 0.95f
            ),
            modelReport = report(listOf(1, 2, 6)),
            outputTensorIndex = 0,
            spec = spec
        )
        assertEquals(2, detections.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsWrongTensorIndexBeforeDecode() {
        YoloDetectionPipeline.decodeAndProcess(
            tensor = FloatArray(12),
            modelReport = report(listOf(1, 2, 6)),
            outputTensorIndex = 3,
            spec = spec
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsLayoutMismatchBeforeDecode() {
        YoloDetectionPipeline.decodeAndProcess(
            tensor = FloatArray(12),
            modelReport = report(listOf(1, 6, 2)),
            outputTensorIndex = 0,
            spec = spec
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsWrongDataTypeBeforeDecode() {
        YoloDetectionPipeline.decodeAndProcess(
            tensor = FloatArray(12),
            modelReport = report(listOf(1, 2, 6), "INT8"),
            outputTensorIndex = 0,
            spec = spec
        )
    }
}
