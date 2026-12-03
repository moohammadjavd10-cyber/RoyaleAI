package com.royaleai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YoloOutputDecoderTest {
    private fun spec(
        layout: YoloTensorLayout = YoloTensorLayout.FEATURES_LAST,
        units: YoloCoordinateUnits = YoloCoordinateUnits.NORMALIZED,
        objectness: Boolean = false
    ) = YoloOutputSpec( classCount = 2, layout = layout, coordinateUnits = units,
        inputWidth = 640, inputHeight = 640, hasObjectness = objectness)

    @Test fun decodesYoloV8FeaturesLastAndSelectsBestClass() {
        val result = YoloOutputDecoder.decode(
            floatArrayOf(0.5f, 0.5f, 0.4f, 0.2f, 0.1f, 0.9f),
            1, spec()
        ).single()
        assertEquals(1, result.classId)
        assertEquals(0.9f, result.confidence, 0.0001f)
        assertEquals(0.3f, result.left, 0.0001f)
        assertEquals(0.4f, result.top, 0.0001f)
        assertEquals(0.7f, result.right, 0.0001f)
        assertEquals(0.6f, result.bottom, 0.0001f)
    }

    @Test fun decodesChannelsFirstTensor() {
        // [features, predictions], two predictions with six features each.
        val result = YoloOutputDecoder.decode(
            floatArrayOf(
                0.5f, 0.25f, 0.5f, 0.25f, 0.4f, 0.3f,
                0.5f, 0.25f, 0.9f, 0.1f, 0.1f, 0.8f
            ),
            2, spec(layout = YoloTensorLayout.CHANNELS_FIRST)
        )
        assertEquals(2, result.size)
        assertEquals(0, result[0].classId)
        assertEquals(1, result[1].classId)
    }

    @Test fun multipliesObjectnessByClassProbabilityForYoloV5() {
        val result = YoloOutputDecoder.decode(
            floatArrayOf(320f, 320f, 128f, 64f, 0.8f, 0.5f, 0.9f),
            1,
            spec(units = YoloCoordinateUnits.INPUT_PIXELS, objectness = true),
            scoreThreshold = 0.7f
        ).single()
        assertEquals(1, result.classId)
        assertEquals(0.72f, result.confidence, 0.0001f)
        assertEquals(0.4f, result.left, 0.0001f)
        assertEquals(0.45f, result.top, 0.0001f)
        assertEquals(0.6f, result.right, 0.0001f)
        assertEquals(0.55f, result.bottom, 0.0001f)
    }

    @Test fun skipsInvalidScoresAndDegenerateBoxes() {
        val result = YoloOutputDecoder.decode(
            floatArrayOf(
                0.5f, 0.5f, 0f, 0.2f, 0.9f, 0.1f,
                0.5f, 0.5f, 0.2f, 0.2f, Float.NaN, Float.NaN
            ),
            2, spec()
        )
        assertTrue(result.isEmpty())
    }

    @Test fun rejectsTensorShapeMismatch() {
        try {
            YoloOutputDecoder.decode(floatArrayOf(0f, 1f), 1, spec())
            throw AssertionError("Expected malformed tensor to be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test fun emptyTensorProducesNoDetections() {
        assertTrue(YoloOutputDecoder.decode(floatArrayOf(), 0, spec()).isEmpty())
    }
}
