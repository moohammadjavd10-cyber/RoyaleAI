package com.royaleai.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class YoloTensorContractTest {
    private val featuresLast = YoloOutputSpec(
        classCount = 80,
        layout = YoloTensorLayout.FEATURES_LAST,
        coordinateUnits = YoloCoordinateUnits.INPUT_PIXELS,
        inputWidth = 640,
        inputHeight = 640
    )
    private val channelsFirst = featuresLast.copy(layout = YoloTensorLayout.CHANNELS_FIRST)

    private fun tensor(shape: List<Int>, type: String = "FLOAT32") =
        LiteRtModelInspector.TensorReport(
            index = 0, name = "Identity", shape = shape,
            shapeSignature = shape, dataType = type, byteSize = 0,
            quantizationScale = 0f, quantizationZeroPoint = 0
        )

    @Test fun validatesFeaturesLastTensor() {
        val match = YoloTensorContract.validate(tensor(listOf(1, 8400, 84)), featuresLast)
        assertEquals(8400, match.predictionCount)
        assertEquals(84, match.featureCount)
    }

    @Test fun validatesChannelsFirstTensor() {
        val match = YoloTensorContract.validate(tensor(listOf(1, 84, 8400)), channelsFirst)
        assertEquals(8400, match.predictionCount)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsWrongRank() {
        YoloTensorContract.validate(tensor(listOf(8400, 84)), featuresLast)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsWrongBatchSize() {
        YoloTensorContract.validate(tensor(listOf(2, 8400, 84)), featuresLast)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsWrongFeatureCount() {
        YoloTensorContract.validate(tensor(listOf(1, 8400, 85)), featuresLast)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsQuantizedOutputUntilDequantizerExists() {
        YoloTensorContract.validate(tensor(listOf(1, 8400, 84), "INT8"), featuresLast)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsLayoutMismatch() {
        YoloTensorContract.validate(tensor(listOf(1, 84, 8400)), featuresLast)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsAmbiguousFeatureAxisForSelectedLayout() {
        YoloTensorContract.validate(tensor(listOf(1, 84, 84)), featuresLast)
    }
}
