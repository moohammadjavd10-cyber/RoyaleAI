package com.royaleai.assistant

/**
 * Deterministic bridge from a YOLO tensor to the app's normalized Detection
 * objects. Tensor interpretation is explicit in YoloOutputSpec; geometric
 * filtering and class-aware NMS are delegated to the shared postprocessor.
 */
object YoloDetectionPipeline {
    fun decodeAndProcess(
        tensor: FloatArray,
        predictionCount: Int,
        spec: YoloOutputSpec,
        scoreThreshold: Float = 0.25f,
        iouThreshold: Float = 0.50f,
        maxDetections: Int = 40
    ): List<Detection> {
        val candidates = YoloOutputDecoder.decode(
            values = tensor,
            predictionCount = predictionCount,
            spec = spec,
            scoreThreshold = scoreThreshold
        )
        return DetectionPostProcessor.process(
            candidates = candidates,
            confidenceThreshold = scoreThreshold,
            iouThreshold = iouThreshold,
            maxDetections = maxDetections
        )
    }
}
