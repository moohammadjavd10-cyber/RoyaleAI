package com.royaleai.assistant

/**
 * Deterministic bridge from a YOLO tensor to the app's normalized Detection
 * objects. Tensor interpretation is explicit in YoloOutputSpec; geometric
 * filtering and class-aware NMS are delegated to the shared postprocessor.
 */
object YoloDetectionPipeline {
    /**
     * Preferred entry point: select a tensor from the inspected model report,
     * validate its metadata and decode using the derived prediction count.
     */
    fun decodeAndProcess(
        tensor: FloatArray,
        modelReport: LiteRtModelInspector.Report,
        outputTensorIndex: Int,
        spec: YoloOutputSpec,
        scoreThreshold: Float = 0.25f,
        iouThreshold: Float = 0.50f,
        maxDetections: Int = 40
    ): List<Detection> {
        val match = YoloTensorContract.validate(modelReport, outputTensorIndex, spec)
        return decodeAndProcess(
            tensor = tensor,
            predictionCount = match.predictionCount,
            spec = spec,
            scoreThreshold = scoreThreshold,
            iouThreshold = iouThreshold,
            maxDetections = maxDetections
        )
    }

    /** Lower-level entry point for callers that already validated tensor metadata. */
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
