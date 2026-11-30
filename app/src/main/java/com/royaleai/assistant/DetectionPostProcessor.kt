package com.royaleai.assistant

/**
 * One detector candidate in arena-relative normalized coordinates.
 *
 * Coordinates use [0, 1], with (0, 0) at the arena's top-left corner.
 * This type deliberately does not assume a particular model tensor layout.
 */
data class DetectionCandidate(
    val classId: Int,
    val confidence: Float,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class Detection(
    val classId: Int,
    val confidence: Float,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

object DetectionPostProcessor {
    /**
     * Filters malformed/low-confidence candidates and performs class-aware NMS.
     * The caller must convert model outputs to normalized arena coordinates first.
     */
    fun process(
        candidates: Iterable<DetectionCandidate>,
        confidenceThreshold: Float = 0.45f,
        iouThreshold: Float = 0.50f,
        maxDetections: Int = 40
    ): List<Detection> {
        require(confidenceThreshold in 0f..1f) { "confidenceThreshold must be in [0, 1]" }
        require(iouThreshold in 0f..1f) { "iouThreshold must be in [0, 1]" }
        require(maxDetections >= 0) { "maxDetections must not be negative" }
        if (maxDetections == 0) return emptyList()

        val ordered = candidates.asSequence()
            .filter { it.classId >= 0 && it.confidence.isFinite() && it.confidence in confidenceThreshold..1f }
            .filter {
                it.left.isFinite() && it.top.isFinite() &&
                    it.right.isFinite() && it.bottom.isFinite() &&
                    it.left >= 0f && it.top >= 0f &&
                    it.right <= 1f && it.bottom <= 1f &&
                    it.right > it.left && it.bottom > it.top
            }
            .map {
                Detection(it.classId, it.confidence, it.left, it.top, it.right, it.bottom)
            }
            .sortedByDescending { it.confidence }
            .toList()

        val kept = ArrayList<Detection>(minOf(ordered.size, maxDetections))
        for (candidate in ordered) {
            if (kept.size >= maxDetections) break
            val suppressed = kept.any { previous ->
                previous.classId == candidate.classId &&
                    intersectionOverUnion(previous, candidate) > iouThreshold
            }
            if (!suppressed) kept += candidate
        }
        return kept
    }

    private fun intersectionOverUnion(a: Detection, b: Detection): Float {
        val intersectionLeft = maxOf(a.left, b.left)
        val intersectionTop = maxOf(a.top, b.top)
        val intersectionRight = minOf(a.right, b.right)
        val intersectionBottom = minOf(a.bottom, b.bottom)
        val intersectionWidth = (intersectionRight - intersectionLeft).coerceAtLeast(0f)
        val intersectionHeight = (intersectionBottom - intersectionTop).coerceAtLeast(0f)
        val intersection = intersectionWidth * intersectionHeight
        val union = a.width * a.height + b.width * b.height - intersection
        return if (union > 0f) intersection / union else 0f
    }
}
