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

    private fun tensor(
        index: Int,
        shape: List<Int>,
        type: String = "FLOAT32",
        signature: List<Int> = shape,
        byteSize: Int = shape.fold(4) { total, dimension -> total * dimension }
    ) = LiteRtModelInspector.TensorReport(
        index = index, name = "Identity", shape = shape,
        shapeSignature = signature, dataType = type, byteSize = byteSize,
        quantizationScale = 0f, quantizationZeroPoint = 0
    )

    @Test fun validatesFeaturesLastTensor() {
        val match = YoloTensorContract.validate(tensor(0, listOf(1, 8400, 84)), spec)
        assertEquals(8400, match.predictionCount)
        assertEquals(84, match.featureCount)
    }

    @Test fun validatesChannelsFirstTensor() {
        val match = YoloTensorContract.validate(
            tensor(0, listOf(1, 84, 8400)),
            spec.copy(layout = YoloTensorLayout.CHANNELS_FIRST)
        )
        assertEquals(8400, match.predictionCount)
    }

    @Test fun resolvesSelectedOutputByIndex() {
        val report = LiteRtModelInspector.Report(
            inputs = listOf(tensor(0, listOf(1, 640, 640, 3))),
            outputs = listOf(tensor(0, listOf(1, 8400, 84)), tensor(1, listOf(1, 10)))
        )
        assertEquals(8400, YoloTensorContract.validate(report, 0, spec).predictionCount)
    }

    @Test fun acceptsDynamicSignatureWhenResolvedShapeMatches() {
        val match = YoloTensorContract.validate(
            tensor(0, listOf(1, 8400, 84), signature = listOf(1, -1, 84)),
            spec
        )
        assertEquals(8400, match.predictionCount)
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesToResolveInputIndexAsOutput() {
        val report = LiteRtModelInspector.Report(
            inputs = listOf(tensor(0, listOf(1, 640, 640, 3))),
            outputs = listOf(tensor(1, listOf(1, 8400, 84)))
        )
        YoloTensorContract.validate(report, 0, spec)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMissingOutputIndex() {
        val report = LiteRtModelInspector.Report(emptyList(), listOf(tensor(0, listOf(1, 8400, 84))))
        YoloTensorContract.validate(report, 4, spec)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsWrongRank() {
        YoloTensorContract.validate(tensor(0, listOf(8400, 84)), spec)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsWrongBatchSize() {
        YoloTensorContract.validate(tensor(0, listOf(2, 8400, 84)), spec)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveResolvedDimension() {
        YoloTensorContract.validate(tensor(0, listOf(1, 0, 84)), spec)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsWrongFeatureCount() {
        YoloTensorContract.validate(tensor(0, listOf(1, 8400, 85)), spec)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsQuantizedOutputUntilDequantizerExists() {
        YoloTensorContract.validate(tensor(0, listOf(1, 8400, 84), "INT8"), spec)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsLayoutMismatch() {
        YoloTensorContract.validate(tensor(0, listOf(1, 84, 8400)), spec)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsAmbiguousFeatureAxisForSelectedLayout() {
        YoloTensorContract.validate(tensor(0, listOf(1, 84, 84)), spec)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsIncompatibleShapeSignature() {
        YoloTensorContract.validate(
            tensor(0, listOf(1, 8400, 84), signature = listOf(1, 4096, 84)),
            spec
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsWrongTensorByteSize() {
        YoloTensorContract.validate(
            tensor(0, listOf(1, 8400, 84), byteSize = 100),
            spec
        )
    }
}
