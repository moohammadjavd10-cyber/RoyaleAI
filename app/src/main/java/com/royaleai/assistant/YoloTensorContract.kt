package com.royaleai.assistant

/**
 * Validates an inspected LiteRT output tensor against an explicitly supplied
 * YOLO export contract. This never guesses the contract from tensor shape.
 */
object YoloTensorContract {
    data class Match(val predictionCount: Int, val featureCount: Int)

    fun validate(
        tensor: LiteRtModelInspector.TensorReport,
        spec: YoloOutputSpec
    ): Match {
        require(tensor.dataType == "FLOAT32") {
            "YOLO decoder currently requires FLOAT32 output; got ${tensor.dataType}"
        }
        val shape = tensor.shape
        require(shape.size == 3) {
            "Expected a rank-3 single-batch YOLO output, got shape $shape"
        }
        require(shape[0] == 1) {
            "Expected batch size 1, got ${shape[0]}"
        }
        val featureCount = spec.featuresPerPrediction
        val lastMatches = shape[2] == featureCount
        val middleMatches = shape[1] == featureCount
        require(lastMatches.xor(middleMatches)) {
            when {
                lastMatches && middleMatches ->
                    "Ambiguous YOLO tensor shape $shape: both axes match feature count $featureCount"
                else ->
                    "YOLO feature count mismatch: expected $featureCount features, got shape $shape"
            }
        }
        val predictionCount = if (lastMatches) shape[1] else shape[2]
        require(predictionCount > 0) {
            "YOLO prediction dimension must be positive, got $predictionCount"
        }
        return Match(predictionCount, featureCount)
    }
}
