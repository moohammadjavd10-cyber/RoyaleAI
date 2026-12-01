package com.royaleai.assistant

import android.content.Context
import org.tensorflow.lite.Interpreter
import java.io.File
import java.io.FileInputStream
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * Inspects the exact tensor contract of an on-device .tflite asset.
 * It intentionally does not infer SSD/YOLO semantics from shapes alone.
 */
object LiteRtModelInspector {
    data class TensorReport(
        val index: Int,
        val name: String,
        val shape: List<Int>,
        val shapeSignature: List<Int>,
        val dataType: String,
        val byteSize: Int,
        val quantizationScale: Float,
        val quantizationZeroPoint: Int
    )

    data class Report(
        val inputs: List<TensorReport>,
        val outputs: List<TensorReport>
    ) {
        fun toLogText(): String = buildString {
            appendLine("RoyaleAI LiteRT model")
            appendLine("inputs=${inputs.size}, outputs=${outputs.size}")
            fun appendGroup(title: String, tensors: List<TensorReport>) {
                appendLine()
                appendLine("[$title]")
                tensors.forEach { t ->
                    appendLine("#${t.index} ${t.name}")
                    appendLine(" shape=${t.shape}")
                    appendLine(" shapeSignature=${t.shapeSignature}")
                    appendLine(" dtype=${t.dataType}, bytes=${t.byteSize}")
                    appendLine(" quantization scale=${t.quantizationScale}, zeroPoint=${t.quantizationZeroPoint}")
                }
            }
            appendGroup("INPUTS", inputs)
            appendGroup("OUTPUTS", outputs)
            appendLine()
            appendLine("Decoder semantics must be confirmed from exporter/config.")
        }
    }

    fun inspectAsset(context: Context, assetName: String): Report =
        inspectMapped(mapAsset(context, assetName))

    fun inspectFile(modelFile: File): Report {
        require(modelFile.isFile && modelFile.length() > 0L) { "Model file is missing or empty" }
        FileInputStream(modelFile).channel.use { channel ->
            val mapped = channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size())
            return inspectMapped(mapped)
        }
    }

    private fun inspectMapped(model: MappedByteBuffer): Report {
        Interpreter(model).use { interpreter ->
            fun read(index: Int, input: Boolean): TensorReport {
                val tensor = if (input) interpreter.getInputTensor(index)
                            else interpreter.getOutputTensor(index)
                val q = tensor.quantizationParams()
                return TensorReport(
                    index = index,
                    name = tensor.name(),
                    shape = tensor.shape().toList(),
                    shapeSignature = tensor.shapeSignature().toList(),
                    dataType = tensor.dataType().name,
                    byteSize = tensor.numBytes(),
                    quantizationScale = q.scale,
                    quantizationZeroPoint = q.zeroPoint
                )
            }
            return Report(
                inputs = (0 until interpreter.inputTensorCount).map { read(it, true) },
                outputs = (0 until interpreter.outputTensorCount).map { read(it, false) }
            )
        }
    }

    private fun mapAsset(context: Context, assetName: String): MappedByteBuffer {
        context.assets.openFd(assetName).use { afd ->
            FileInputStream(afd.fileDescriptor).channel.use { channel ->
                return channel.map(
                    FileChannel.MapMode.READ_ONLY,
                    afd.startOffset,
                    afd.declaredLength
                )
            }
        }
    }
}
