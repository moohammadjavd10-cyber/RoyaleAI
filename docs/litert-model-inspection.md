# LiteRT model inspection

The Android app includes `LiteRtModelInspector` to print actual input/output tensor
metadata for a detector asset before a decoder is selected.

Usage (run off the UI thread):

```kotlin
val report = LiteRtModelInspector.inspectAsset(applicationContext, "detector.tflite")
Log.i("RoyaleAI-Model", report.toLogText())
```

The asset must exist under `app/src/main/assets`. The inspector reports tensor
names, resolved shapes, shape signatures, data types, byte sizes and quantization
parameters. It does **not** guess SSD/YOLO semantics from tensor shapes.

## YOLO output validation

For a single-output YOLO export, supply the export's documented class count,
tensor layout, coordinate units, input dimensions and objectness convention.
Do not infer these semantics from a tensor shape.

The preferred pipeline entry point selects a tensor from the model's **output**
list by tensor index, validates the resolved rank-3 shape, batch size, feature
axis, data type, shape signature and FLOAT32 byte size, then decodes and applies
the shared class-aware NMS:

```kotlin
val report = LiteRtModelInspector.inspectFile(modelFile)
val spec = YoloOutputSpec(
    classCount = documentedClassCount,
    layout = YoloTensorLayout.FEATURES_LAST,
    coordinateUnits = YoloCoordinateUnits.INPUT_PIXELS,
    inputWidth = documentedInputWidth,
    inputHeight = documentedInputHeight,
    hasObjectness = false
)
val detections = YoloDetectionPipeline.decodeAndProcess(
    tensor = outputFloatArray,
    modelReport = report,
    outputTensorIndex = documentedOutputTensorIndex,
    spec = spec
)
```

Replace every `documented...` value with information from the exact model
export/configuration. The `outputFloatArray` must contain the actual output
values from that same selected output tensor, in the same layout. This example
documents the API; it is not wired to live capture or a model bundled in the app.

Dynamic dimensions in `shapeSignature` are accepted only when represented by
`-1` and the corresponding resolved runtime dimension is positive. Resolved
shape and reported FLOAT32 byte size must agree. Quantized output is rejected
until a matching dequantization path is implemented. The decoder also expects
scores to already be probabilities in [0,1]; it does not apply sigmoid to logits.

## Current integration boundary

No trained detector model is included by this change. Until a real model is
added and its input preprocessing, output contract, class order and coordinate
transform are verified, live troop detection remains inactive.

## In-app flow

The main screen has a separate **"بررسی فایل مدل تشخیص (.tflite)"** action.
It opens Android's document picker, copies the selected file to the app's private
storage as `detector-inspection.tflite`, and runs
`LiteRtModelInspector.inspectFile` on the background executor. The report is
shown in the chat panel.

This is separate from the existing language-model picker, which continues to
load the `.litertlm` conversation model. Selecting a detector model does not
activate live detection or replace the language model.
