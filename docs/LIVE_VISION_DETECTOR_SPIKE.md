# Live vision detector spike

## Current verified state

- `ScreenCaptureService` exports a JPEG frame every 500 ms.
- Exported frames are downscaled to a maximum width of 640 px and JPEG quality 75 (500 ms cadence).
- `MainActivity` decodes and retains the newest frame using a latest-only compressed-frame slot, so slow decoding does not accumulate a FIFO backlog; no detector consumes it.
- The current APK therefore does **not** recognize troops, estimate elixir, or make decisions from the screen.

## Deployment direction

Keep the existing LiteRT-LM language model for Persian coaching. Add a separate, task-specific object detector and pass structured detections to the coach.

Preferred Android runtime candidate: LiteRT `CompiledModel` API (CPU first, optional GPU). The current project has minSdk 26; current LiteRT Android docs list CompiledModel support from API 24. Do not add the dependency until a concrete converted model and its input/output contract are selected.

Official references:
- https://developers.google.com/edge/litert/android
- https://developers.google.com/edge/litert/next/android_kotlin
- https://developer.android.com/ai/custom

## Dataset and model findings

### Cryale

Repository: https://github.com/2abet/Cryale

- Repository source code declares MIT.
- Its README describes two YOLOv8 detector weights distributed separately through Google Drive.
- Its documented verification stack depends on Linux, CUDA, JAX/PyTorch/Paddle and mobile screen streaming.
- The external weight files and upstream dataset have separate provenance; the repository MIT license must not be treated as proof that those weights or all source images can be redistributed.
- Not an Android-ready drop-in. Use as a reference for screen-region handling and label taxonomy only until weight licensing and conversion are independently verified.

### Clash-Royale-Detection-Dataset

Repository: https://github.com/wty-yy/Clash-Royale-Detection-Dataset

- GitHub repository metadata declares MIT.
- The dataset is generated from Clash Royale assets/screens and is a candidate for training experiments, not proof of real-match generalization.
- Before training, inspect its generation scripts, exact class map, image provenance and split strategy. Keep train/validation/test splits separated by source match or source asset to avoid leakage.
- MIT on the repository does not automatically settle rights in the game assets contained in generated images.

### Tiny proof-of-concept dataset

The CROD labeling write-up describes only 150 labeled gameplay frames drawn from five videos on one device. That is useful as a label taxonomy reference, but too small and narrow to justify shipping a live detector.

Reference: https://hackmd.io/@CROD/HkAAHSN68

## Required pipeline

1. Preserve a sufficiently detailed frame for vision. The existing export is capped at 640 px wide, but full-screen downscaling may still erase small troop details. Prefer cropping the arena from a higher-resolution capture before resizing to the model's input size.
2. Use a single-worker, latest-frame-only inference queue. Drop stale frames rather than building latency.
3. Give the detector exclusive ownership of its input bitmap/buffer; do not allow the capture receiver to recycle a frame while inference is reading it.
4. Decode model output and apply confidence filtering plus class-aware NMS.
5. Convert detections into structured facts: class, confidence, bounding box, lane, and normalized position relative to the arena.
6. Feed only sufficiently confident facts to the Persian tactical coach. Unknown/low-confidence detections must be reported as unknown, never guessed.
7. Keep screen processing local/offline.

## Initial priority classes

Start with a small high-value subset rather than claiming all-card coverage:
- Balloon, Lava Hound, Baby Dragon, Minions / Minion Horde
- Golem, Giant, P.E.K.K.A, Mega Knight
- Sparky, Wizard, Witch / Night Witch
- Hog Rider, Royal Giant, Electro Dragon

The user's deck-specific cards (Giant, Zap, Fireball, Rage, Prince, Bomber, Mega Minion, Lumberjack) should be added to the evaluation set, even when they are not the first opponent threats.

## Acceptance gates before an APK is called a live coach

- Confirm model license and redistribution rights for both weights and training data.
- Confirm conversion to a LiteRT-compatible model without unsupported operators.
- Evaluate on held-out real gameplay clips, not synthetic-only images.
- Report per-class precision/recall and confusion matrix; do not rely on mAP alone.
- Initial target: at least 0.85 precision and 0.80 recall on the priority classes, then profile on the target POCO X5 (Snapdragon 695).
- Measure end-to-end inference latency, dropped frames, memory and 10-minute thermal stability on device.
- Only after those gates pass, connect detections to tactical recommendations and create a user-test APK.

## Current decision

No third-party weights have been copied into the Android app. No detector dependency or placeholder inference code has been added. The next engineering task is to inspect the MIT dataset generator and create a reproducible, legally cautious training/evaluation pipeline, then export one small detector to LiteRT and validate it on held-out match footage.

### Dataset inspection update

The English README of `wty-yy/Clash-Royale-Detection-Dataset` clarifies that the repository contains:
- 154 sliced visual categories and 4,654 cropped slices, intended as inputs to a synthetic/generative dataset pipeline.
- A separate manually annotated gameplay-frame dataset.
- A card-classification subset limited to the 2.6 Hog Cycle deck.
- An elixir-classification subset covering five elixir values.

The annotation notes describe arena-only crops and unit-level labels, including some state attributes. This is more useful than a small generic image set, but it is not a ready-made, balanced 4,654-frame gameplay detector dataset. Training must combine the synthetic pipeline with manually labeled full-match frames and a held-out set from different matches/devices. The card classifier subset is not suitable for the user's deck.

Reference: https://github.com/wty-yy/Clash-Royale-Detection-Dataset/blob/master/README_en.md


## Reproducible dataset audit tooling

The experimental branch includes a standard-library-only audit command:

```bash
python tools/audit_clash_royale_dataset.py /path/to/images/part2 \
  --train-manifest /path/to/train.txt \
  --val-manifest /path/to/val.txt
```

It reports image/annotation coverage, malformed LabelMe and YOLO entries, invalid or padding class IDs, normalized YOLO-box bounds, LabelMe point-geometry errors against declared image dimensions, image-level JSON/YOLO object-count differences, and (where every LabelMe label is recognized) per-image class-count differences. A malformed top-level JSON value is reported as invalid input instead of crashing the audit. LabelMe state suffixes such as `giant0_attack` and `king-tower1_freeze` are normalized to their base class for comparison. Unknown LabelMe labels are surfaced separately rather than silently treated as matching.

Manifest checks normalize common `images/part2/` and `part2/` prefixes, detect missing files and exact path overlap, and report source/episode groups shared between train and validation. The default grouping depth is two path components; verify this against the actual recording/episode layout before interpreting leakage results. Optional `--hash-images` detects byte-identical duplicate images at additional I/O cost.

The audit also reports `class_group_support` (how many independent groups contain each YOLO class) and `group_class_frequency` (per-group object counts). Use these fields to identify classes that appear in too few independent matches before creating a detector split; a high total object count concentrated in one or two groups is not sufficient evidence of generalization. The group splitter rejects non-finite or non-positive ratios and keeps each configured group indivisible. Its ratios are approximate because whole groups cannot be subdivided, and it does not perform class-balanced stratification.

The audit is a data-integrity check, not a label-quality or model-accuracy benchmark. In particular, matching class counts do not prove bounding boxes are correct. The Python unit tests run in Android CI before the APK build, so a broken audit utility blocks release artifacts.

## Capture-pipeline preparation (PR change)

The capture exporter now targets a maximum width of 640 px (previously 320 px) and JPEG quality 75 (previously 65), retaining the existing 500 ms export cadence. This is a preparatory capture-quality improvement only; it does not add inference and its CPU, memory, and broadcast cost still needs measurement on the target phone. The full-screen frame is retained for now; arena cropping should be implemented only after the actual game viewport geometry is measured.

## Frame ownership and freshness safety

The Activity replaces and recycles its retained frame under a shared lock and exposes a snapshot helper that returns an independent bitmap copy. A future detector must use that snapshot and recycle its own copy after inference; it must never retain or recycle the Activity-owned frame. The decode worker stores only the newest pending JPEG and drains the latest value, preventing an unbounded queue of stale frames if decoding falls behind the 2 FPS capture cadence. UI status updates use copied width/height values rather than reading a bitmap after it may have been recycled. These safeguards prepare the handoff, but do not constitute detector inference.

## Automated regression checks

The Android CI workflow runs `:app:testDebugUnitTest` before `:app:assembleDebug`. The latest-frame mailbox has JVM tests for newest-value replacement, take-and-empty behavior, and clearing a pending frame. These tests cover queue semantics only; they do not validate troop recognition or device capture performance.

## Cryale deployment and model-rights review

A closer review of the Cryale README rules it out as a direct Android drop-in, despite its MIT-licensed source repository:
- Its documented object-detection setup uses two separate YOLOv8 weight files downloaded from Google Drive (detector1 and detector2), rather than a single self-contained mobile model.
- The README documents a verification environment using HarmonyOS for mobile and an Ubuntu workstation with an NVIDIA RTX 4060; the reported timings are from that setup, not a Snapdragon 695 Android benchmark.
- Its screen-splitting parameters are calibrated to a 1080x2400 (2.22 aspect-ratio) screen and require adjustment for other display geometries.
- The linked model weights are distributed separately from the source repository. The repository's MIT LICENSE covers the repository's licensed software, but does not by itself establish redistribution rights for those separately hosted weight files or all upstream game-image assets.

Therefore Cryale remains a useful reference for arena/card/elixir region decomposition and dataset construction, not a model we should bundle or claim as offline-compatible until weight provenance, export compatibility, and target-device performance are independently verified.

Reference: https://github.com/2abet/Cryale#model-verification


## JanDalhuysen/clash_royale_ai review (2026-11-30)

This repository is a useful research reference, but it is not a shippable model source:

- GitHub repository metadata reports no declared license. Its YOLO weights and bundled game/card visual assets therefore have no verified redistribution grant for RoyaleAI.
- The README describes a pipeline with manually annotated emulator gameplay frames, card template matching, and a separate synthetic troop-data generator. The synthetic generator composites extracted transparent sprites onto arena backgrounds; it is not evidence that the resulting images match real in-match rendering, occlusion, effects, perspective, or animation.
- The checked-in `generate_troop_data.py` defaults to only 500 generated images, hard-codes a 119-entry class map, and uses fixed scale range 0.6–0.7 plus simple random placement. The mapping includes repeated sprite-directory names assigned to different class IDs (for example skeleton and cannon variants), which risks class-label ambiguity. The checked-in `data.yaml` names its 119 classes as card classes, while the troop generator comments describe troop classes; the shown training config points to `train/images` and `valid/images`, not the generator's `data/troops_dataset/images` output. This is a material configuration inconsistency.
- The committed `runs/detect/train8/results.csv` records final epoch 100 validation precision 0.61833, recall 0.44444, mAP50 0.49461 and mAP50-95 0.40449. These are well below RoyaleAI's initial target (0.85 precision / 0.80 recall). The training run uses 640px input and YOLOv8n; these metrics do not establish performance on real held-out gameplay clips or Android.
- The repository includes a ~6.9 MB `best.pt` file, but its presence does not establish a usable LiteRT export, compatible operators, offline Android runtime, or target-phone latency.

Decision: do not import its weights or visual assets. Reuse only general engineering ideas (manual full-frame labeling, sprite-based synthetic augmentation as a supplement, and separating card/UI recognition from troop detection). Any future model must be trained/evaluated with a consistent class map, verified rights, and held-out real match footage.

References:
- https://github.com/JanDalhuysen/clash_royale_ai
- https://github.com/JanDalhuysen/clash_royale_ai/blob/main/generate_troop_data.py
- https://github.com/JanDalhuysen/clash_royale_ai/blob/main/data.yaml
- https://github.com/JanDalhuysen/clash_royale_ai/blob/main/runs/detect/train8/results.csv

## Full-frame dataset audit (2026-11-30)

A deeper inspection of the public `wty-yy/Clash-Royale-Detection-Dataset` tree found a more substantial source of manually annotated arena frames than the README's short summary suggests:
- The `images/part2` tree contains 7,380 JPG frames, 6,966 matching LabelMe JSON annotations, and 6,966 matching YOLO TXT labels. The dataset's own split manifests list 5,551 training frames and 1,388 validation frames (6,939 total entries).
- The detection YAML defines 201 indexed entries, of which 155 are non-padding names. All eight cards in the user's current deck appear in the class list: Giant, Zap, Fireball, Rage, Prince, Bomber, Mega Minion, and Lumberjack.
- Important validation flaw: grouping manifest paths by match/episode directory gives 41 train groups and 35 validation groups, with 35 groups shared between both splits. In other words, the supplied train/validation split is not match-disjoint; nearby frames from the same gameplay recordings can occur in both sets. Its validation metrics would overstate generalization to unseen matches.
- The frames are arena crops, not full device screenshots. The annotation notes describe videos sourced from YouTube and screen geometry from a 590x1280 video source. We must still validate transfer to the POCO X5's actual screen capture, including scaling, UI overlays, aspect ratio, newer game visuals, and different tower skins.
- The dataset repository carries an MIT LICENSE, but this should not be interpreted as resolving copyright or redistribution rights for the underlying game footage and assets. Use it for feasibility research only until the provenance and permitted use of media are reviewed.

This changes the recommendation: the dataset is a credible candidate for a controlled detector-training experiment, not a ready-to-ship model. Before training/evaluation, rebuild a strict match-disjoint train/validation/test split (preferably by source video and uploader), audit per-class instance counts and label quality for the user's eight cards plus common threats, and add a separate POCO X5 gameplay holdout. Do not report the existing random/frame-level validation as evidence of real-world accuracy.

References: https://github.com/wty-yy/Clash-Royale-Detection-Dataset/tree/master/images/part2 and https://github.com/wty-yy/Clash-Royale-Detection-Dataset/blob/master/Clash%20Royale%20dataset%20annotation.md


## Deeper inspection: wty-yy full-frame annotations (2026-11-30)

A recursive Git tree and sample annotation inspection materially improves the assessment of this dataset:

- The repository tree contains 7,380 `.jpg` files, 6,966 LabelMe `.json` annotations, and 6,972 YOLO-style `.txt` labels under `images/part2`. These are arena-focused gameplay frames, not merely the 4,654 sprite crops.
- The dataset includes 28 match/episode directories (including multiple distinct match/video identifiers). The annotation log documents several hundred manually labeled frames per episode across different decks and match recordings.
- Sample frame dimensions are 568x896. The paired LabelMe JSON contains bounding boxes and labels with state suffixes; the converted YOLO text includes class ID, normalized box coordinates, and additional state fields.
- The checked-in class map has 201 IDs (0–200), including towers, 150+ troop/effect/object categories, UI elements, and padding classes. This is richer than a narrow troop-only dataset and supports future arena-state work.
- The source README explicitly says videos are sourced from YouTube or self-recorded. Although repository code/data metadata declares MIT, the underlying game footage and visual assets may carry separate rights; MIT metadata alone does not establish rights to redistribute or bundle those images/weights in RoyaleAI.
- The footage is older (episodes logged mainly 2023–2024), and sample resolution is 568x896. The dataset's arena crop is useful for detector pretraining and label-schema study, but current card visuals/evolutions, newer game UI, and POCO X5 capture geometry require separate validation.

Updated decision: this is the strongest candidate reviewed so far for detector pretraining because it has thousands of paired full arena frames and structured annotations. Do not bundle the dataset into the app. Before training, build a reproducible audit that checks image/annotation pairing, class frequencies, state-suffix parsing, duplicate/near-duplicate frames, match-level train/validation/test separation, and rights/provenance. Use the dataset only as a research/training candidate pending asset-rights review; final evaluation must include newly captured, held-out gameplay from the target device.

References:
- https://github.com/wty-yy/Clash-Royale-Detection-Dataset/tree/master/images/part2
- https://github.com/wty-yy/Clash-Royale-Detection-Dataset/blob/master/Clash%20Royale%20dataset%20annotation.md
- https://github.com/wty-yy/Clash-Royale-Detection-Dataset/blob/master/Images%20annotate%20logs.md
- https://github.com/wty-yy/Clash-Royale-Detection-Dataset/blob/master/images/part2/ClashRoyale_detection.yaml


## Reproducible local dataset audit tool

Added `tools/audit_clash_royale_dataset.py`. It uses only the Python standard library and does not modify source data. Given a local `images/part2` directory, it reports image/LabelMe/YOLO pairing, annotation and parsed-object counts, class frequencies, malformed boxes/JSON, match-level grouping, and optionally exact duplicate images.

Example:

```bash
python tools/audit_clash_royale_dataset.py /path/to/Clash-Royale-Detection-Dataset/images/part2
python tools/audit_clash_royale_dataset.py /path/to/Clash-Royale-Detection-Dataset/images/part2 --hash-images
```

The tool deliberately recommends splitting by match/video group to avoid adjacent frames from the same match leaking across train and validation sets. It is an audit aid, not a substitute for manual label review or a held-out real-device evaluation.


## Corrected manifest and split audit (2026-11-30)

The raw Git tree and both split manifest files were parsed directly; this supersedes any earlier shorthand counts in this document:

- Under `images/part2`: 7,380 JPGs, 6,966 LabelMe JSON files, and 6,972 TXT files. The train and validation manifests contain 5,551 and 1,388 entries respectively (6,939 total); manifest counts should not be conflated with raw file counts.
- The class YAML has 201 IDs (0–200): 155 named non-padding classes (0–154) and 46 padding entries (155–200). All eight current deck cards are present: Giant (105), Zap (26), Fireball (69), Rage (33), Prince (112), Bomber (23), Mega Minion (48), and Lumberjack (96).
- Grouping each manifest entry by its first two path components gives 41 train groups and 35 validation groups, with 35 group keys shared across both splits. There are no identical image paths repeated in both manifests, but the same source match/episode contributes different frames to both train and validation. This is still temporal/source leakage and makes the supplied validation split unsuitable as an unseen-match benchmark.
- The repository README says source videos are from YouTube or self-recorded footage; the annotation notes describe arena-only crops and a 590x1280 source video format. The split manifests therefore need to be rebuilt by source recording, not by individual frame.

This corrects the earlier audit wording: the exact image-path intersection is zero, but the source-group intersection is 35. A valid experiment must hold out entire source recordings (and ideally uploader/device), then separately test current POCO X5 captures. Per-class counts and label quality remain to be computed from the actual files, not inferred from the class map alone.



## LiteRT runtime check (2026-12-01)

The current official Android documentation lists LiteRT v2.4.0 (released 2026-11-23) with the `CompiledModel` API and minimum Android API 24. This is compatible with the project's minSdk 26 at the platform level; it does not establish that a particular detector model or its operators are compatible.

Implementation guidance for this project:

- Keep model compilation, input/output buffer allocation, and buffer reuse on a background worker; initialize once and reuse across frames. Do not compile a model per frame.
- Keep CPU as the required baseline. GPU acceleration is an optional measured optimization, not an assumption about Adreno 619 compatibility or speed.
- The standalone LiteRT Maven runtime is the safer candidate for a strict offline requirement because the runtime is packaged with the app. The Google Play services LiteRT option can reduce APK size, but depends on the device's Play services runtime being available and suitable; do not silently make it the only inference path.
- Do not add either dependency until the detector artifact, tensor shapes/types, preprocessing, output decoding, supported operators, and license are verified together.

References:
- https://developers.google.com/edge/litert/android
- https://developers.google.com/edge/litert/next/android_kotlin
- https://developers.google.com/edge/litert/android/compiled_model_java



## New detector candidate review: SudhishNeel (2026-12-01)

Reviewed the Hugging Face model card and dataset card for `SudhishNeel/clash-royale-detector` and `SudhishNeel/clash-royale-detection`.

Positive evidence:
- This is substantially stronger research evidence than the earlier small public projects: the card reports YOLOv8n v9 with 187 classes, trained for a 568x896 arena crop at imgsz 800.
- The model card reports phone-frame mAP50 of 0.825 for v9 (v8: 0.839; v10 YOLOv8s: 0.792).
- The dataset card reports 27,500 graded unit crops and 105,000 real-arena synthetic frames, plus trusted video labels and whole-match split guidance.
- The user's current deck classes are represented in the published 187-class list: Giant, Zap, Fireball, Rage, Prince, Bomber, Mega Minion and Lumberjack require explicit class-list verification before integration.

Blocking issues:
- The model and dataset cards declare `license: other`, not a clear redistribution license. Do not download weights into the app, redistribute them, or train a shipped derivative until the author clarifies written permission and the rights for underlying game footage/assets.
- The README explicitly says the available detectors cover 187 classes, while the 208-class list is a broader label vocabulary and a detector trained on all 208 is described as future work. Do not describe the released detector as a 208-class model.
- The dataset spec describes 568x896 arena-only crops; our capture is a full-screen frame capped at 640 px wide. The crop transform and viewport calibration must be measured and tested on the POCO X5 before inference.
- The dataset card says Zap and Zap Evolution have no examples because they are too fast to see; Fireball explosions are not labelled. This is a material gap for this user's deck and spell/event analysis.
- Reported mAP50 is not per-class precision/recall on the target device. The model card does not provide an Android LiteRT export, tensor I/O contract, or Snapdragon 695 latency/thermal benchmark.
- The second-stage DINOv2-S crop classifier is not a suitable default mobile dependency without a separate size, runtime, and performance assessment.

Decision:
Treat this as the leading research/evaluation candidate, not an integration-ready or redistributable model. Next gate is written license/asset permission plus access to a model artifact and export details; then test conversion and held-out POCO X5 clips. Keep the current app detector-free until these gates pass.

Sources:
- https://huggingface.co/SudhishNeel/clash-royale-detector
- https://huggingface.co/datasets/SudhishNeel/clash-royale-detection
- https://huggingface.co/datasets/SudhishNeel/clash-royale-detection/blob/main/SPEC.md



## Additional candidate: LCodingX/ClashVision (reviewed 2026-12-01)

Repository: https://github.com/LCodingX/ClashVision

Potential value:
- More recent engineering work than several older public examples, with separate live-frame auto-labelling, synthetic troop/spell generation, patch extraction, and validation datasets.
- README includes qualitative held-out examples for troops and non-troops (spells, clocks, evolution symbols).
- The author explicitly notes troop detectors generalize worse than spell detectors; troop recognition is split across four YOLO models (small, medium, large, building) running in parallel. This is a warning for our single-device latency and memory budget, not evidence of an efficient Android model.
- The TODO list confirms spawn-in animation classification and elixir counting are not yet solved in that project.

Blocking issues:
- GitHub repository metadata reports no declared license; do not copy source, sprites, datasets, or weights into RoyaleAI or ship derivative assets without permission.
- The README credits portions of its segment library, arena backgrounds, and enemy sprites to the wty-yy Clash Royale Detection Dataset, so underlying game-asset rights remain unresolved independently of the repository's own licensing.
- The public README does not provide a downloadable, documented Android/LiteRT detector artifact, tensor I/O contract, measured per-class metrics, or mobile latency/thermal results.
- Qualitative screenshots are not a substitute for held-out per-class precision/recall, especially for this user's deck and opposing threats.

Decision:
Keep as a research lead for pipeline ideas and possible author contact, not as a source of assets or a ready-to-integrate model. Do not add any code or model dependency based solely on this repository.

Sources:
- https://github.com/LCodingX/ClashVision
- https://api.github.com/repos/LCodingX/ClashVision



## Roboflow dataset candidates (triage, 2026-12-01)

### CR AI Computer Vision Model (Clash Royale, Roboflow Universe)
- Public page declares CC BY 4.0 and exposes YOLOv8/YOLOv11 exports.
- Version 1 contains 12,200 images (10,800 train / 950 validation / 450 test), resized by stretch to 640x640; version 2 lists 24,200 images.
- This is the strongest volume/licensing lead found in this pass.
- Not yet integration-ready: public overview does not expose a trustworthy class inventory or per-class counts in the reviewed page; no downloadable trained checkpoint, model-card metrics, or held-out per-class precision/recall confirmed. Dataset license does not itself settle rights to underlying Clash Royale artwork/game footage. Need inspect class YAML and source/episode grouping before training.

### Jacob / Clash Royale Data Set v13 (Roboflow Universe)
- Public page declares CC BY 4.0, offers YOLO exports, and lists 1,898 images (1,663 train / 165 validation / 70 test).
- Small held-out test set; stretch-resized to 640x640. No model metrics or checkpoint verified.
- Lower priority than CR AI due to smaller image count.

### Nathan Yan / Clash Royale Detection v8 (Roboflow Universe)
- Public page declares CC BY 4.0 and exposes YOLO exports, but the inspected v1 page has only 84 images (79 train / 3 validation / 2 test); later versions list 3,535 images.
- Too little information on per-class coverage and test split provenance to recommend. Do not rely on the v1 page's split for model claims.

### Qualcomm YOLOv8-N reference
- Qualcomm's public YOLOv8 model card gives a small 3.18M-parameter baseline and performance data on Qualcomm devices, but it is AGPL-3.0 and is a generic detector, not Clash Royale-trained.
- The listed fast results are on newer Snapdragon/Dragonwing devices, not Snapdragon 695 / Adreno 619; do not infer POCO X5 performance. This is a possible architecture/export reference only, not a model to embed as-is.

Decision:
Prioritize a read-only audit of CR AI v2 class names, annotation quality, duplicate/source leakage and rights provenance before any training. Do not download model weights or add runtime dependencies yet. If class coverage is useful, train a small, user-deck/threat-focused model only after the license and underlying asset rights are resolved, then export/benchmark LiteRT CPU on the target device.

Sources:
- https://universe.roboflow.com/clash-royale-swwaz/cr-ai/dataset/1
- https://universe.roboflow.com/clash-royale-kmrln/clash-royale-data-set-cpcz0/dataset/13
- https://universe.roboflow.com/nathan-yan/clash-royale-detection-cysig/dataset/1
- https://huggingface.co/qualcomm/YOLOv8-Detection



### CR AI v2 public-page verification (2026-12-01)
The version-specific page confirms v2 has 24,200 images split into 21,300 train / 1,950 validation / 950 test. The page also confirms Auto-Orient and stretch resize to 640x640, and offers YOLOv8 through YOLO26, COCO, TFRecord and other export formats.

Important audit limitation: the public page's rendered text does not expose the v2 class names, per-class instance counts, annotation provenance, or match/source grouping. Therefore the earlier "promising dataset" status remains conditional. The 4% test split is only 950 images and cannot be assumed match-disjoint. Stretch-resizing portrait arena frames to square can distort geometry unless training and inference use exactly the same transform; prefer preserving aspect ratio with letterbox for our own training/evaluation pipeline if raw images permit.

No model quality or license clearance can be inferred from export-format availability. The next valid gate is obtaining the v2 data specification / class YAML and verifying source-group separation and underlying asset rights before model training.

Source: https://universe.roboflow.com/clash-royale-swwaz/cr-ai/dataset/2



## Stronger Roboflow hosted-model lead: clash-royale-bhjq1/2 (2026-12-01)

Verified model page: https://universe.roboflow.com/clash-royale-data-collection/clash-royale-bhjq1

Confirmed from the public model page:
- Hosted model ID: `clash-royale-bhjq1/2`.
- Model type: YOLOv11 Object Detection (Fast), checkpoint shown as COCOn; dataset version 2 lists 12,022 images.
- Reported aggregate metrics: mAP@50 92.3%, precision 86.0%, recall 86.8%. These are provider-reported overall metrics, not independently reproduced and not target-device metrics.
- Dataset page declares CC BY 4.0.
- Visible class list includes all seven non-Zap cards in the user's deck: Giant, Fireball, Bomber, Lumberjack, Mega Minion, Prince, Rage. Zap was not present in the visible 124-class list excerpt and remains unverified; do not claim full deck coverage.
- The model page explicitly demonstrates inference through `serverless.roboflow.com` with an API key. It does not expose a downloadable checkpoint or LiteRT export on the public page.

Important distinction:
This is a DIFFERENT Roboflow workspace/project from the previously audited `clash-royale-swwaz/cr-ai` (24,200-image dataset). Do not merge their counts or findings.

Decision:
This is currently the best *reported model-quality lead*, but it is cloud-served as documented and therefore fails RoyaleAI's offline requirement. Keep it as a benchmark/reference only. Potential offline route is to request/verify a downloadable licensed dataset export, train our own small detector, and evaluate it; the dataset's CC BY 4.0 declaration does not itself settle rights in Supercell game art or source footage. No cloud API key, network inference, weights, or dependency added to the app.

Sources:
- https://universe.roboflow.com/clash-royale-data-collection/clash-royale-bhjq1
- https://universe.roboflow.com/clash-royale-data-collection/clash-royale-bhjq1/dataset/2



## Two additional Roboflow candidates reviewed (2026-12-01)

### DargoX / clash-royale-kozno
- Public page lists YOLOv11s, 122 classes, mAP@50 91.0%, precision 82.9%, recall 91.8%.
- Model's linked dataset version contains 483 images; the project overview shows 201 preview images. The README/description is empty.
- User deck coverage visible: Giant, Fireball, Bomber, Lumberjack, Mega Minion, Prince, Rage. Zap not visible in the listed class inventory.
- Inference snippet uses Roboflow Serverless API, not offline local execution.
- License is CC BY-NC-SA 4.0, which adds non-commercial and share-alike obligations; unsuitable as a default dependency for a distributable app without a deliberate license review.
- Conclusion: metrics are promising but not sufficiently auditable; tiny dataset and hosted inference make it a benchmark lead only.

### Clash Royale RL / ally-enemy card detector
- Public page declares MIT, 389 overview images, two classes (ally, enemy), RF-DETR Small model linked to dataset version 5 (630 images).
- Reported metrics: mAP@50 96.5%, precision 92.9%, recall 92.0%.
- This identifies team affiliation, not troop identity, and public inference is also via Roboflow Serverless API.
- Could be a useful auxiliary concept for ally/enemy association, but no verified downloadable checkpoint or Android LiteRT export, and only 630 linked dataset images.
- Conclusion: not a troop detector and not a direct fit for the current offline milestone.

These findings do not change the integration decision: no third-party weights, network inference, or extra Android dependency should be added until an offline artifact, exact I/O, rights, and target-device benchmarks are verified.

Sources:
- https://universe.roboflow.com/dargox/clash-royale-kozno
- https://universe.roboflow.com/clash-royale-rl/clash-royale-xy2jw-lvgzn-w7bhp-z4lhi

## SudhishNeel/Hugging Face dataset review (2026-12-01)

A substantially stronger research candidate was found at https://huggingface.co/datasets/SudhishNeel/clash-royale-detection:

- The dataset card declares `license: other`; no usable redistribution grant is established by that metadata. Do not bundle this data or derived weights in RoyaleAI until the author clarifies the license and rights for the underlying game footage/assets.
- The repository is listed as 17 GB. Its README reports 27,500 graded unit crops (18,995 hand-graded and 8,505 auto-filled), linked to 99 YouTube videos; it also reports 11,107 YOLO label files across six videos.
- The `synthetic_arena` configuration contains 105,000 frames across batches, composed from real YouTube arena backgrounds and real unit cut-outs. It is synthetic composition, not 105,000 independent real gameplay frames.
- The README reports 208 classes, including several cards in the user's deck (Giant, Prince, Lumberjack, Mega Minion, Bomber, Rage, Fireball); Zap is explicitly noted as having no examples because it is too quick to see reliably.
- The README says the author's own phone games and Training Camp screenshots are not included. Therefore, a held-out evaluation on POCO X5 gameplay is still required.
- The crops config and synthetic_arena config are documented as training splits; do not assume they provide a match-independent validation/test split. Split by source video/match before any training or evaluation.
- The data schema exposes source/video_id/track_id/frame for crops and backdrop_video/image_id/object boxes for synthetic frames, which can support leakage-aware grouping and provenance audits.

This is now the leading *research candidate* for a detector-training experiment because it combines many graded tracks with realistic arena composition. It is not approved for use until licensing is clarified, and it does not solve the need for real-device held-out evaluation or LiteRT export.

References:
- https://huggingface.co/datasets/SudhishNeel/clash-royale-detection
- https://huggingface.co/datasets/SudhishNeel/clash-royale-detection/blob/main/README.md
