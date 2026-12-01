# LiteRT model inspection

The Android app includes `LiteRtModelInspector` to print actual input/output tensor
metadata for a detector asset before a decoder is selected.

Usage (run off the UI thread):

```kotlin
val report = LiteRtModelInspector.inspectAsset(applicationContext, "detector.tflite")
Log.i("RoyaleAI-Model", report.toLogText())
```

The asset must exist under `app/src/main/assets`. The inspector reports tensor
names, shapes, shape signatures, data types, byte sizes and quantization
parameters. It does **not** guess SSD vs YOLO semantics from tensor shapes.

No trained detector model is included by this change. Until a real model is
added and its output contract is verified, live troop detection remains inactive.


## In-app flow

The main screen now has a separate **"بررسی فایل مدل تشخیص (.tflite)"** action.
It opens Android's document picker, copies the selected file to the app's private
storage as `detector-inspection.tflite`, and runs `LiteRtModelInspector.inspectFile`
on the background executor. The report is shown in the chat panel.

This is separate from the existing language-model picker, which continues to
load the `.litertlm` conversation model. Selecting a detector model does not
activate live detection or replace the language model.
