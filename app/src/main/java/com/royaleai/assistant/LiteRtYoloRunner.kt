package com.royaleai.assistant

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * Single-input/single-output FLOAT32 YOLO runner.
 *
 * It deliberately requires an explicit export contract and supports only
 * RGB FLOAT32 input in NHWC or NCHW form. It does not guess quantization,
 * logits, class count, output layout, or YOLOv5 objectness semantics.
 */
class LiteRtYoloRunner(
    modelFile: File,
    private val outputSpec: YoloOutputSpec,
    private val scoreThreshold: Float = 0.25f,
    private val iouThreshold: Float = 0.50f,
    private val maxDetections: Int = 40,
    numThreads: Int = 2
) : Closeable {
    private val interpreter: Interpreter
    private val inputWidth: Int
    private val inputHeight: Int
    private val channelsFirst: Boolean
    private val outputShape: IntArray

    init {
        require(modelFile.isFile && modelFile.length() > 0L) { "YOLO model file is missing or empty" }
        require(scoreThreshold.isFinite() && scoreThreshold in 0f..1f)
        require(iouThreshold.isFinite() && iouThreshold in 0f..1f)
        require(maxDetections >= 0)
        require(numThreads > 0)

        val mapped = FileInputStream(modelFile).channel.use { channel ->
            channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size())
        }
        interpreter = Interpreter(mapped, Interpreter.Options().setNumThreads(numThreads))

        try {
            require(interpreter.inputTensorCount == 1) {
                "YOLO runner requires exactly one input tensor; found ${interpreter.inputTensorCount}"
            }
            require(interpreter.outputTensorCount == 1) {
                "YOLO runner requires exactly one output tensor; found ${interpreter.outputTensorCount}"
            }
            val input = interpreter.getInputTensor(0)
            require(input.dataType() == org.tensorflow.lite.DataType.FLOAT32) {
                "YOLO input must be FLOAT32; got ${input.dataType()}"
            }
            val shape = input.shape()
            require(shape.size == 4 && shape[0] == 1) {
                "Expected one rank-4 input batch; got ${shape.contentToString()}"
            }
            channelsFirst = when {
                shape[1] == 3 && shape[2] > 0 && shape[3] > 0 -> true
                shape[3] == 3 && shape[1] > 0 && shape[2] > 0 -> false
                else -> throw IllegalArgumentException(
                    "Expected RGB input in NCHW or NHWC layout; got ${shape.contentToString()}"
                )
            }
            inputHeight = if (channelsFirst) shape[2] else shape[1]
            inputWidth = if (channelsFirst) shape[3] else shape[2]
            require(inputWidth == outputSpec.inputWidth && inputHeight == outputSpec.inputHeight) {
                "YOLO spec input ${outputSpec.inputWidth}x${outputSpec.inputHeight} does not match model input ${inputWidth}x$inputHeight"
            }

            val output = interpreter.getOutputTensor(0)
            require(output.dataType() == org.tensorflow.lite.DataType.FLOAT32) {
                "YOLO output must be FLOAT32; got ${output.dataType()}"
            }
            outputShape = output.shape()
            // Reuse the project's strict tensor-contract validation.
            YoloTensorContract.validate(
                LiteRtModelInspector.TensorReport(
                    index = 0,
                    name = output.name(),
                    shape = outputShape.toList(),
                    shapeSignature = output.shapeSignature().toList(),
                    dataType = output.dataType().name,
                    byteSize = output.numBytes(),
                    quantizationScale = output.quantizationParams().scale,
                    quantizationZeroPoint = output.quantizationParams().zeroPoint
                ),
                outputSpec
            )
        } catch (error: Throwable) {
            interpreter.close()
            throw error
        }
    }

    /** Runs one frame and maps letterboxed model coordinates back to source-frame coordinates. */
    @Synchronized
    fun detect(frame: Bitmap): List<Detection> {
        require(!frame.isRecycled && frame.width > 0 && frame.height > 0) { "Input frame is invalid" }
        val scale = minOf(inputWidth.toFloat() / frame.width, inputHeight.toFloat() / frame.height)
        val resizedWidth = (frame.width * scale).toInt().coerceIn(1, inputWidth)
        val resizedHeight = (frame.height * scale).toInt().coerceIn(1, inputHeight)
        val padLeft = (inputWidth - resizedWidth) / 2
        val padTop = (inputHeight - resizedHeight) / 2

        val letterboxed = Bitmap.createBitmap(inputWidth, inputHeight, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(letterboxed)
            canvas.drawColor(Color.rgb(114, 114, 114))
            val resized = Bitmap.createScaledBitmap(frame, resizedWidth, resizedHeight, true)
            try {
                canvas.drawBitmap(resized, padLeft.toFloat(), padTop.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG))
            } finally {
                if (resized !== frame) resized.recycle()
            }

            val inputBuffer = ByteBuffer.allocateDirect(interpreter.getInputTensor(0).numBytes())
                .order(ByteOrder.nativeOrder())
            val pixels = IntArray(inputWidth * inputHeight)
            letterboxed.getPixels(pixels, 0, inputWidth, 0, 0, inputWidth, inputHeight)
            if (channelsFirst) {
                for (channel in 0..2) for (pixel in pixels) {
                    val component = when (channel) {
                        0 -> Color.red(pixel)
                        1 -> Color.green(pixel)
                        else -> Color.blue(pixel)
                    }
                    inputBuffer.putFloat(component / 255f)
                }
            } else {
                for (pixel in pixels) {
                    inputBuffer.putFloat(Color.red(pixel) / 255f)
                    inputBuffer.putFloat(Color.green(pixel) / 255f)
                    inputBuffer.putFloat(Color.blue(pixel) / 255f)
                }
            }
            inputBuffer.rewind()

            val outputBuffer = ByteBuffer.allocateDirect(interpreter.getOutputTensor(0).numBytes())
                .order(ByteOrder.nativeOrder())
            interpreter.run(inputBuffer, outputBuffer)
            outputBuffer.rewind()
            val valueCount = outputShape.fold(1) { total, dimension -> Math.multiplyExact(total, dimension) }
            val values = FloatArray(valueCount) { outputBuffer.float }
            val decoded = YoloDetectionPipeline.decodeAndProcess(
                tensor = values,
                predictionCount = if (outputSpec.layout == YoloTensorLayout.FEATURES_LAST) outputShape[1] else outputShape[2],
                spec = outputSpec,
                scoreThreshold = scoreThreshold,
                iouThreshold = iouThreshold,
                maxDetections = maxDetections
            )
            val padX = padLeft.toFloat() / inputWidth
            val padY = padTop.toFloat() / inputHeight
            val contentWidth = resizedWidth.toFloat() / inputWidth
            val contentHeight = resizedHeight.toFloat() / inputHeight
            return decoded.mapNotNull { detection ->
                val left = ((detection.left - padX) / contentWidth).coerceIn(0f, 1f)
                val top = ((detection.top - padY) / contentHeight).coerceIn(0f, 1f)
                val right = ((detection.right - padX) / contentWidth).coerceIn(0f, 1f)
                val bottom = ((detection.bottom - padY) / contentHeight).coerceIn(0f, 1f)
                if (right <= left || bottom <= top) null else Detection(
                    detection.classId, detection.confidence, left, top, right, bottom
                )
            }
        } finally {
            letterboxed.recycle()
        }
    }

    override fun close() {
        interpreter.close()
    }
}
