# RoyaleAI vision research and implementation decision

Research date: 2026-12-01
Target: POCO X5, Android 14, Snapdragon 695 / Adreno 619
Branch: `cv/litert-detector-spike`

## Executive decision

Do not ship a detector or model yet. The repository currently has screen capture, an SSD-output decoder, box post-processing, and a simple arena-coordinate mapper, but no vision model, no model-specific image preprocessing, no LiteRT vision runtime adapter, and no end-to-end inference call connected to captured frames.

The next safe milestone is a reproducible offline detector prototype with a documented model contract, a real held-out gameplay evaluation set, and device benchmarks. Do not claim live troop recognition until those gates pass.

## Findings: datasets and model sources

### 1. SudhishNeel / clash-royale-detection (Hugging Face)

- Dataset card reports 27,500 graded unit crops (18,995 hand-graded and 8,505 auto-filled), 99 videos, 11,107 video-label files from six videos, and 105,000 real-arena synthetic frames across 158 classes plus spells.
- The dataset uses a 568x896 arena-only image format and YOLO labels `class_id cx cy w h`; its documented train/validation split holds out whole matches.
- Important quality caveats: synthetic images are composited from real arena backgrounds and unit cut-outs; the author explicitly says the author's own phone games and Training Camp screenshots are not included. Some objects may be unlabeled in rebuilt real frames. The crop dataset includes machine-assisted labels with a stated audit process.
- License metadata is `other`, not a clear permissive license. Do not bundle the dataset, its weights, or derived model in RoyaleAI until the author confirms rights for the intended use and the underlying game footage/assets are cleared.
- Links:
  - https://huggingface.co/datasets/SudhishNeel/clash-royale-detection
  - https://huggingface.co/datasets/SudhishNeel/clash-royale-detection/blob/main/SPEC.md

### 2. wty-yy / Clash-Royale-Detection-Dataset

- Repository README says 154 sliced visual classes and 4,654 slices for synthetic-data generation.
- The card dataset is limited to the 2.6 Hog Cycle deck; elixir images cover only five elixir values.
- The annotation guide describes YouTube-derived videos and separate arena, HUD/OCR, and card crops. The repository has an MIT code license, but that does not by itself establish redistribution rights for game imagery, videos, or derived weights.
- Useful as a reference for arena/HUD region separation and data-generation scripts; not sufficient alone as a balanced gameplay detector dataset.
- Links:
  - https://github.com/wty-yy/Clash-Royale-Detection-Dataset
  - https://github.com/wty-yy/Clash-Royale-Detection-Dataset/blob/master/README_en.md

### 3. Roboflow Ne jc Zavodnik / Clash Royale troop detection

- Public page describes an object-detection dataset with CC BY 4.0 metadata and 2,193 images in version 13 (640x640 stretch).
- The dataset is small relative to the number of game situations and its stretch resize can distort the arena geometry. Inspect the actual class distribution, image provenance, annotations, and attribution requirements before considering it for training.
- Link: https://universe.roboflow.com/nejc-zavodnik/clash-royale-troop-detection/dataset/13

## Runtime research and device implications

### LiteRT

- Google's Android documentation marks LiteRT 2.4.0 as the latest release (2026-11-23) and recommends the `CompiledModel` API as the modern high-performance API; `Interpreter` is maintained for backward compatibility.
- The Kotlin CompiledModel flow is: create the model once, create/reuse input and output TensorBuffers, write preprocessed input, run, then read outputs.
- The current project already declares `com.google.ai.edge.litert:litert:2.4.0`, but has not implemented CompiledModel or any model adapter. Dependency presence is not inference.
- Official docs:
  - https://developers.google.com/edge/litert/android
  - https://developers.google.com/edge/litert/next/android_kotlin

### Accelerators

- GPU acceleration is model/operator dependent; unsupported operations can split execution between GPU and CPU and may make inference slower. Benchmark CPU and GPU on the target phone rather than assuming GPU wins.
- Qualcomm QNN/HTP NPU documentation lists newer Snapdragon 8-series devices for the currently documented path; Snapdragon 695 is not listed. Do not promise NPU acceleration on the POCO X5.
- Start with CPU correctness, then benchmark GPU. Consider QNN only if official compatibility for the exact SoC/firmware and a working device test are established.
- Links:
  - https://developers.google.com/edge/litert/performance/gpu
  - https://developers.google.com/edge/litert/android/npu/qualcomm

## Recommended architecture

1. **Capture and viewport geometry**
   - Keep MediaProjection capture, but calculate the actual arena rectangle from the captured screen dimensions, orientation, safe insets, and game viewport.
   - Crop only the arena for troop detection. Treat hand/deck, elixir bar, timer, and tower HP as separate ROI/OCR tasks.
   - Do not assume the vertical midpoint of the full screenshot is the river or that the arena fills the entire screen.
2. **Frame scheduling**
   - Keep a single inference worker and latest-frame mailbox; drop stale frames rather than building a queue.
   - Use immutable frame ownership and close/recycle every bitmap/buffer deterministically.
   - Start with the existing 2 fps export rate for correctness; raise cadence only after measuring latency, thermal load, and frame drops.
3. **Model contract**
   - Pick one model only after dataset audit and training/evaluation. Prefer a small detector (nano class) with fixed documented input dimensions and explicit RGB/BGR, normalization, resize/letterbox, quantization, and output tensor metadata.
   - Do not assume every YOLO export has SSD's four-output `boxes/classes/scores/count` contract. Implement a model-specific decoder and test it against known fixtures.
   - Keep class IDs mapped through a versioned labels file. Include only classes with adequate held-out precision/recall; unknown classes remain unknown.
4. **Post-processing and arena semantics**
   - Apply confidence filtering and class-aware NMS, then map boxes through the calibrated arena crop transform.
   - Determine friendly/enemy using calibrated tower/river geometry and device orientation, not a hard-coded `centerY < 0.5` rule on the full frame.
   - Add tracking across frames to stabilize IDs and distinguish a moving unit from repeated detections.
5. **Coach integration**
   - Pass only structured, timestamped, confidence-qualified facts to the Persian coach: class, side, lane, normalized position, confidence, and age.
   - Keep elixir/HUD values unknown unless independently read and validated. Never infer exact elixir from a troop detector.
6. **Offline behavior**
   - Bundle the approved detector model and labels locally. No cloud inference or paid API.
   - Keep the Qwen LiteRT-LM language model path separate from the vision model/runtime.

## Acceptance gates before calling it live

- Written permission/licensing review for all training data and model weights.
- Hold-out split by entire matches/videos, never adjacent frames from the same match across train and validation.
- Report per-class precision, recall, confusion matrix, and false positives on real gameplay (not only synthetic images).
- Initial target for supported high-value classes: precision >= 0.85 and recall >= 0.80; otherwise mark unsupported/uncertain.
- Validate viewport crop and side/lane mapping on portrait/landscape, different UI layouts, and actual POCO X5 screenshots.
- Measure cold start, p50/p95 inference latency, sustained FPS, dropped frames, peak memory, battery/thermal behavior over at least a 10-minute match.
- Test CPU first, then GPU; record delegate fallback and operator partitioning.
- Run unit tests and an Android build in CI, then verify on the physical device.

## Current repository status (reviewed 2026-12-01)

- Present: MediaProjection JPEG capture, latest-frame mailbox, bitmap snapshot, SSD decoder, detection postprocessor, arena mapper, LiteRT 2.4.0 dependency.
- Missing: detector model/weights, model metadata/labels, arena ROI transform, image preprocessing, CompiledModel adapter, inference worker integration, tracking, OCR/elixir estimation, device benchmarks, verified end-to-end tests.
- Important: `royale-model.litertlm` is the language model file; it must not be confused with the separate vision model file.

## Source notes

This is engineering research, not a license opinion. Dataset pages and code licenses are not proof that Supercell game assets or third-party gameplay footage may be redistributed in a commercial APK. Obtain explicit permission or build a clean, documented dataset from footage/screenshots whose use is authorized.
