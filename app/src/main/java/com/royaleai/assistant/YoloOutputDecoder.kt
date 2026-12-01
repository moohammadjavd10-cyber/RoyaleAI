package com.royaleai.assistant

/** Tensor row orientation used by exported YOLO models. */
enum class YoloTensorLayout { FEATURES_LAST, CHANNELS_FIRST }

/** Coordinate units emitted by the model for its input image. */
enum class YoloCoordinateUnits { NORMALIZED, INPUT_PIXELS }

/**
 * Explicit output contract for YOLO exports.
 *
 * Supports YOLOv8-style rows (cx,cy,w,h,class scores) and YOLOv5-style
 * rows (cx,cy,w,h,objectness,class scores). Scores must already be
 * probabilities in [0,1]; this decoder deliberately does not guess whether
 * an export contains logits and never applies an implicit sigmoid.
 */
data class YoloOutputSpec(
    val classCount: Int,
    val layout: YoloTensorLayout,
    val coordinateUnits: YoloCoordinateUnits,
    val inputWidth: Int,
    val inputHeight: Int,
    val hasObjectness: Boolean = false
) {
    init {
        require(classCount > 0) { "YOLO class count must be positive" }
        require(inputWidth > 0 && inputHeight > 0) { "YOLO input dimensions must be positive" }
    }

    val featuresPerPrediction: Int
        get() = 4 + classCount + if (hasObjectness) 1 else 0
}

/** Decodes a single-batch YOLO tensor into normalized LTRB candidates. */
object YoloOutputDecoder {
    fun decode(
        values: FloatArray,
        predictionCount: Int,
        spec: YoloOutputSpec,
        scoreThreshold: Float = 0.25f
    ): List<DetectionCandidate> {
        require(predictionCount >= 0) { "Prediction count cannot be negative" }
        require(scoreThreshold.isFinite() && scoreThreshold in 0f..1f)
        val featureCount = spec.featuresPerPrediction
        val expectedSize = predictionCount.toLong() * featureCount
        require(expectedSize == values.size.toLong()) {
            "YOLO tensor size mismatch: expected $expectedSize values, got ${values.size}"
        }
        if (predictionCount == 0) return emptyList()

        fun value(prediction: Int, feature: Int): Float {
            val index = when (spec.layout) {
                YoloTensorLayout.FEATURES_LAST -> prediction * featureCount + feature
                YoloTensorLayout.CHANNELS_FIRST -> feature * predictionCount + prediction
            }
            return values[index]
        }

        val result = ArrayList<DetectionCandidate>()
        val classOffset = if (spec.hasObjectness) 5 else 4
        for (prediction in 0 until predictionCount) {
            val centerX = value(prediction, 0)
            val centerY = value(prediction, 1)
            val width = value(prediction, 2)
            val height = value(prediction, 3)
            if (!centerX.isFinite() || !centerY.isFinite() ||
                !width.isFinite() || !height.isFinite() || width <= 0f || height <= 0f
            ) continue

            val objectness = if (spec.hasObjectness) value(prediction, 4) else 1f
            if (!objectness.isFinite() || objectness !in 0f..1f) continue

            var bestClass = -1
            var bestClassScore = Float.NEGATIVE_INFINITY
            for (classIndex in 0 until spec.classCount) {
                val classScore = value(prediction, classOffset + classIndex)
                if (classScore.isFinite() && classScore in 0f..1f && classScore > bestClassScore) {
                    bestClassScore = classScore
                    bestClass = classIndex
                }
            }
            if (bestClass < 0) continue
            val confidence = objectness * bestClassScore
            if (confidence < scoreThreshold) continue

            val scaleX = if (spec.coordinateUnits == YoloCoordinateUnits.NORMALIZED) 1f else spec.inputWidth.toFloat()
            val scaleY = if (spec.coordinateUnits == YoloCoordinateUnits.NORMALIZED) 1f else spec.inputHeight.toFloat()
            val cx = centerX / scaleX
            val cy = centerY / scaleY
            val halfWidth = width / scaleX / 2f
            val halfHeight = height / scaleY / 2f
            val left = cx - halfWidth
            val top = cy - halfHeight
            val right = cx + halfWidth
            val bottom = cy + halfHeight
            if (!left.isFinite() || !top.isFinite() || !right.isFinite() || !bottom.isFinite()) continue

            result += DetectionCandidate(
                classId = bestClass,
                confidence = confidence,
                left = left,
                top = top,
                right = right,
                bottom = bottom
            )
        }
        return result
    }
}
