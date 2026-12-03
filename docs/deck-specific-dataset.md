# Five-card deck dataset curation

## Why this step exists
The public multi-class Clash Royale datasets contain many units outside the player's
deck. This script creates a deck-specific YOLO subset for:

1. Giant
2. Prince
3. Bomber
4. Mega Minion
5. Lumberjack

It reads class names from the downloaded dataset's `data.yaml`, matches only
explicit aliases, filters labels, remaps class IDs, and preserves the original
train/validation/test split. It does not download data or claim that a dataset
is accurate or legally cleared.

## Run

```bash
python -m pip install pyyaml
python tools/prepare_deck_subset.py \
  --source /path/to/extracted-dataset \
  --data-yaml /path/to/extracted-dataset/data.yaml \
  --output ./data/royaleai-five-troops
```

The source must use the usual YOLO layout: `images/train`, `images/valid`
(or `images/val`), optional `images/test`, and matching `labels/<split>`.

## Dataset candidate review

The Nejc Zavodnik Roboflow project advertises CC BY 4.0 and its v13 page reports
2,193 images (1,808 train, 258 validation, 127 test), but the page's overview
also reports 1,289 images. Treat the version page as the version-specific
count and verify the downloaded archive and class list before training:
https://universe.roboflow.com/nejc-zavodnik/clash-royale-troop-detection/dataset/13

The author-provided CC BY 4.0 declaration should be retained with attribution
and checked against the downloaded version's terms. This is not legal advice.
Do not bundle source images or weights into the app/repository without a
separate rights review.

## Important data-quality gates

- Confirm all five classes exist in the downloaded `data.yaml`; missing names
  are reported and must be investigated.
- Manually inspect representative boxes for each class and both arena sides.
- Check whether labels describe deployed troops rather than hand/card UI icons.
- Ensure split separation is by match/video, not adjacent frames from one match.
- Empty output labels only mean no selected-class annotation was present; they
  are not proof that no target troop appears in the image.
- Train only after reviewing the source labels and checking dataset rights.

## Current status

This is a data preparation tool, not a trained model. It does not create a
`.tflite` file and does not activate live detection in the Android app.
