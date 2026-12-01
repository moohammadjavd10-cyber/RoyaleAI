# Eight-card troop detector: dataset to LiteRT

This pipeline covers **troop object detection only**. It distinguishes friendly and
enemy instances of the five troops in the target deck:

1. Giant
2. Prince
3. Bomber
4. Mega Minion
5. Lumberjack

The resulting detector has ten classes (ally_* and enemy_*). Zap, Fireball
and Rage are **not** represented as static boxes here: they require a separate
temporal event dataset/model for cast, impact and effect regions.

## 1. Prepare match folders

Keep each recorded match separate. For every match, store extracted frames and
YOLO annotation files with matching basenames:

    matches/
      match_001/
        images/
          frame_000001.jpg
          frame_000002.jpg
        labels/
          frame_000001.txt
          frame_000002.txt
      match_002/
        images/
        labels/

Each non-empty label line must be:

    <class_id> <center_x> <center_y> <width> <height>

Coordinates are normalized to 0..1. Class IDs and their exact order are in
dataset/eight-card/classes.txt. An empty label file means an image was
reviewed and contains no target troop; a missing label file means it has not
been annotated and is skipped.

## 2. Build a match-separated dataset

Run from the repository root:

    python tools/build_eight_card_dataset.py --matches /path/to/matches --out /path/to/royaleai-dataset --val-ratio 0.2 --seed 42 --copy

The tool assigns whole matches to train or validation, copies rather than moves
the source data, checks YOLO label syntax/ranges, and writes
dataset_report.md. At least two annotated match folders are required.
Use different matches for validation; do not split adjacent frames from one
match across train and validation.

## 3. Install training dependencies

Use a Python virtual environment and a supported PyTorch environment for your
machine. Then install:

    python -m pip install "ultralytics[export-litert]" pyyaml

GPU training requires a compatible CUDA/PyTorch installation. CPU training is
possible but considerably slower.

## 4. Train and export

Example with a CUDA GPU:

    python tools/train_eight_card_yolo.py --dataset /path/to/royaleai-dataset --base-model yolo11n.pt --epochs 100 --imgsz 512 --batch 8 --device 0

CPU example:

    python tools/train_eight_card_yolo.py --dataset /path/to/royaleai-dataset --epochs 100 --imgsz 512 --batch 4 --device cpu

To train without exporting yet, add --no-export. The best checkpoint is
written under runs/royaleai/eight_card_troops/weights/best.pt (unless
--project or --name is changed). By default the script then requests a
LiteRT export and prints the resulting artifact path.

## 5. Before app integration

Do not copy the exported model into the Android app until all of these checks
are complete:

- Confirm the exported file exists and record its SHA-256.
- Inspect actual input/output tensor names, shapes, dtypes and quantization.
- Confirm whether the exported input is NCHW or NHWC and its exact normalization.
- Confirm output tensor layout and whether scores are logits or probabilities.
- Run inference on held-out matches and report per-class precision, recall,
  mAP50 and confusion matrix, especially ally/enemy confusion.
- Benchmark latency and memory on the target POCO X5; do not assume NPU support.
- Verify the Android decoder against real exported tensors before connecting
  detections to tactical advice.

The training script validates class order, paired labels, normalized boxes and
duplicate image content before training. It does not create or supply gameplay
data, guarantee model quality, or perform Android/device validation.

## Licensing and data rights

Only train on gameplay recordings and image assets you are permitted to use.
A publicly viewable video is not automatically licensed for dataset creation or
redistribution. Check the source license, attribution obligations and any
game-content restrictions before downloading, annotating, training or sharing.
Also verify the license of the selected pretrained checkpoint (for example,
yolo11n.pt) and the export/runtime dependencies. Do not bundle third-party
weights or datasets until their rights have been reviewed.
