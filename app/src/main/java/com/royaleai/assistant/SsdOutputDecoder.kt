package com.royaleai.assistant

/**
 * Decodes the four-output TensorFlow Lite SSD detection convention:
 * boxes [1,N,4] in yMin,xMin,yMax,xMax order, classes [1,N],
 * scores [1,N], and a scalar detection count.
 *
 * Coordinates are expected to be normalized to [0,1]. Model-specific
 * preprocessing and output tensor wiring belong to the runtime adapter.
 */
object SsdOutputDecoder {
    fun decode(
        boxesYxyx: FloatArray,
        classIds: FloatArray,
        scores: FloatArray,
        reportedCount: Float,
        scoreThreshold: Float = 0.45f
    ): List<DetectionCandidate> {
        require(scoreThreshold.isFinite() && scoreThreshold in 0f..1f)
        require(reportedCount.isFinite() && reportedCount >= 0f && reportedCount % 1f == 0f) {
            "SSD detection count must be a finite non-negative integer"
        }
        require(boxesYxyx.size % 4 == 0) { "SSD boxes must contain groups of four coordinates" }

        val boxCount = boxesYxyx.size / 4
        require(classIds.size >= boxCount && scores.size >= boxCount) {
            "SSD class and score outputs must cover every box"
        }

        val count = reportedCount.toInt().coerceIn(0, minOf(boxCount, classIds.size, scores.size))
        val result = ArrayList<DetectionCandidate>(count)
        for (index in 0 until count) {
            val score = scores[index]
            val rawClass = classIds[index]
            if (!score.isFinite() || score < scoreThreshold || score > 1f) continue
            if (!rawClass.isFinite() || rawClass < 0f || rawClass > Int.MAX_VALUE.toFloat() || rawClass % 1f != 0f) continue

            val offset = index * 4
            val top = boxesYxyx[offset]
            val left = boxesYxyx[offset + 1]
            val bottom = boxesYxyx[offset + 2]
            val right = boxesYxyx[offset + 3]
            if (!top.isFinite() || !left.isFinite() || !bottom.isFinite() || !right.isFinite()) continue

            result += DetectionCandidate(
                classId = rawClass.toInt(),
                confidence = score,
                left = left,
                top = top,
                right = right,
                bottom = bottom
            )
        }
        return result
    }
}
