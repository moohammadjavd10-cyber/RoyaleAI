package com.royaleai.assistant

/**
 * Validates an inspected LiteRT output tensor against an explicitly supplied
 * YOLO export contract. This never guesses the contract from tensor shape.
 */
object YoloTensorContract {
    data class Match(val predictionCount: Int, val featureCount: Int)

    /** Resolve by output index so an input tensor cannot be passed by mistake. */
    fun validate(
        report: LiteRtModelInspector.Report,
        outputTensorIndex: Int,
        spec: YoloOutputSpec
    ): Match {
        val tensor = report.outputs.singleOrNull { it.index == outputTensorIndex }
            ?: throw IllegalArgumentException(
                "LiteRT output tensor index $outputTensorIndex was not found uniquely"
            )
        return validate(tensor, spec)
    }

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
        val predictionCount = when (spec.layout) {
            YoloTensorLayout.FEATURES_LAST -> {
                require(shape[2] == featureCount) {
                    "FEATURES_LAST expects $featureCount features in last axis, got shape $shape"
                }
                shape[1]
            }
            YoloTensorLayout.CHANNELS_FIRST -> {
                require(shape[1] == featureCount) {
                    "CHANNELS_FIRST expects $featureCount features in middle axis, got shape $shape"
                }
                shape[2]
            }
        }
        require(predictionCount > 0) {
            "YOLO prediction dimension must be positive, got $predictionCount"
        }
        return Match(predictionCount, featureCount)
    }
}
