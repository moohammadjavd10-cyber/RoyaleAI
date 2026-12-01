package com.royaleai.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class YoloTensorContractTest {
    private val spec = YoloOutputSpec(
        classCount = 80,
        layout = YoloTensorLayout.FEATURES_LAST,
        coordinateUnits = YoloCoordinateUnits.INPUT_PIXELS,
        inputWidth = 640,
        inputHeight = 640
    )

    private fun tensor(shape: List<Int>, type: String = "FLOAT32") =
        LiteRtModelInspector.TensorReport(
            index = 0, name = "Identity", shape = shape,
            shapeSignature = shape, dataType = type, byteSize = 0,
            quantizationScale = 0f, quantizationZeroPoint = 0
        )

    @Test fun validatesFeaturesLastTensor() {
        val match = YoloTensorContract.validate(tensor(listOf(1, 8400, 84)), spec)
        assertEquals(8400, match.predictionCount)
        assertEquals(84, match.featureCount)
    }

    @Test fun validatesChannelsFirstTensor() {
        val match = YoloTensorContract.validate(tensor(listOf(1, 84, 8400)), spec)
        assertEquals(8400, match.predictionCount)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsWrongRank() {
        YoloTensorContract.validate(tensor(listOf(8400, 84)), spec)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsWrongBatchSize() {
        YoloTensorContract.validate(tensor(listOf(2, 8400, 84)), spec)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsWrongFeatureCount() {
        YoloTensorContract.validate(tensor(listOf(1, 8400, 85)), spec)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsQuantizedOutputUntilDequantizerExists() {
        YoloTensorContract.validate(tensor(listOf(1, 8400, 84), "INT8"), spec)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsAmbiguousShape() {
        YoloTensorContract.validate(tensor(listOf(1, 84, 84)), spec)
    }
}
