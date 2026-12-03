# Detector model source evaluation (2026-12-01)

## Decision

Do not add a third-party detector weight to the Android assets yet. The public
sources checked in this pass expose datasets or hosted inference, but no
verified, directly downloadable offline `.tflite` weight with the required
five troop classes and a complete model license.

The app's live troop detector therefore remains inactive. The in-app model
inspector is the next gate: inspect a candidate file's real tensor metadata
before choosing or changing its decoder.

## Candidate sources

| Source | Publicly reported contents | Assessment |
|---|---|---|
| [CR AI / Clash Royale (Roboflow)](https://universe.roboflow.com/clash-royale-swwaz/cr-ai/dataset/1) | Dataset v2 reported as 24,200 images; object detection; CC BY 4.0 metadata; YOLO and other dataset export formats | Best first dataset candidate to audit. The page describes dataset exports, not a verified offline model weight. Check class names/counts, annotation quality, train/validation/test split, and image rights before training or redistribution. |
| [Clash Royale Data Set v13](https://universe.roboflow.com/clash-royale-kmrln/clash-royale-data-set-cpcz0/dataset/13) | 1,898 images; CC BY 4.0 metadata; YOLO exports | Smaller secondary candidate. Must inspect whether the five required troops are represented adequately. |
| [Clash Royale RL](https://universe.roboflow.com/clash-royale-rl/clash-royale-xy2jw-lvgzn-w7bhp-z4lhi) | Hosted RF-DETR model; two classes (ally/enemy); page reports 389 images and MIT license | Not a troop classifier and hosted inference is not suitable for the offline requirement. Do not integrate. |
| [SeifBoukerdenna/yolov8n-train-pipeline](https://github.com/SeifBoukerdenna/yolov8n-train-pipeline) | Pipeline for extracting gameplay frames, annotation workflow and YOLOv8 training | Potential process reference, not a verified pretrained model. Review repository license and dependencies before reuse. |

## Required class coverage

The first detector target is intentionally limited to the user's deck troops:

1. Giant
2. Prince
3. Bomber
4. Mega Minion
5. Lumberjack

Spells (Zap, Fireball, Rage), buildings, towers, and opponent troops outside
this set are not covered by this initial five-class contract. They need
separate labels/classes or event recognizers; they must not be silently mapped
to one of these five classes.

## License and data-provenance gate

A dataset page's CC BY 4.0 label is useful metadata, not proof that every
embedded game screenshot, sprite, card image, or gameplay frame was uploaded
with the rights needed for redistribution and model training. Before using a
candidate dataset:

- inspect its actual class list and per-class counts;
- inspect representative images and labels for boxes around deployed units,
  not just card art or UI icons;
- check whether near-duplicate frames from one match leak across splits;
- record the dataset version, creator, license URL, attribution, and source
  provenance;
- independently assess the rights in the underlying Clash Royale imagery;
- keep source datasets and trained weights out of the app until the review is
  complete.

## Training and deployment gate

If the CR AI dataset passes the audit, train a small detector on a split grouped
by match/session, then evaluate on entirely held-out real matches. Export to
LiteRT and inspect the produced `.tflite` file in the app before integration.

Acceptance targets for the five troop classes:

- per-class precision >= 0.85 and recall >= 0.80 on held-out gameplay;
- no train/validation leakage between adjacent frames from the same match;
- stable inference and bounded memory on POCO X5 / Snapdragon 695;
- benchmark CPU first, then compare supported GPU delegation; do not assume
  Snapdragon 695 exposes a usable NPU delegate;
- verify sustained latency, frame drops, memory, and thermals over a 10-minute
  match-like run.

The existing YOLO decoder and live-frame bridge are scaffolding only. They
must not be connected to a model until its input layout, normalization,
output tensor semantics, class order, and letterbox transform are verified
against the actual exported file.

## Sources checked

- Roboflow CR AI dataset: https://universe.roboflow.com/clash-royale-swwaz/cr-ai/dataset/1
- Roboflow Clash Royale Data Set v13: https://universe.roboflow.com/clash-royale-kmrln/clash-royale-data-set-cpcz0/dataset/13
- Roboflow Clash Royale RL hosted model: https://universe.roboflow.com/clash-royale-rl/clash-royale-xy2jw-lvgzn-w7bhp-z4lhi
- YOLOv8 training pipeline: https://github.com/SeifBoukerdenna/yolov8n-train-pipeline
- Roboflow licensing overview: https://roboflow.com/licensing


## Stronger candidate found: bobwatson YOLOv11n (checked 2026-12-01)

Source: https://universe.roboflow.com/bobwatson/clash-royale-cylln-88wu8-yeqpq

The public model page explicitly lists all five required *ally* labels:

- `ally_giant`
- `ally_prince`
- `ally_bomber`
- `ally_mega_minion`
- `ally_lumberjack`

It reports 1,792 images / 145 classes, YOLOv11 Nano, mAP@50 81.4%,
precision 86.4%, and recall 65.8%. The dataset page declares CC BY 4.0.
The model page identifies a Roboflow-hosted inference endpoint and does not
provide a verified direct offline `.tflite` download in the public page.

### Decision

This is the best candidate found so far for a five-troop prototype because
all five exact ally class labels are present. It is **not ready to ship**:

- recall 65.8% is too low for dependable live tactical advice;
- reported aggregate metrics do not prove per-class performance;
- hosted inference is not acceptable for the offline requirement;
- the public page's dataset license label does not independently establish
  rights to all underlying game imagery;
- no local model artifact, export tensor contract, or Snapdragon 695 benchmark
  has been verified.

Next action: obtain an authorized dataset export or model artifact, audit
per-class counts and samples for these five labels, then train/fine-tune and
export a local LiteRT model. Do not wire the hosted API into the Android app.


## Corrected product scope: the complete eight-card deck

The product target is the user's complete eight-card deck, not a five-card
troop-only detector:

| Card | Category | Initial visual strategy |
|---|---|---|
| Giant | Troop | Object detection; ally/enemy and lane |
| Prince | Troop | Object detection; ally/enemy and lane |
| Bomber | Troop | Object detection; ally/enemy and lane |
| Mega Minion | Troop | Object detection; ally/enemy and lane |
| Lumberjack | Troop | Object detection; ally/enemy and lane |
| Zap | Spell | Temporal spell-event recognition; impact/effect region |
| Fireball | Spell | Temporal spell-event recognition; projectile/impact region |
| Rage | Spell | Temporal spell-event recognition; persistent area-effect region |

The five-class YOLOv11 candidate above is only a possible starting point for
the troop subset. It does not satisfy the product requirement and must not be
described as a complete deck detector. Before adopting it, audit all five
troop classes and obtain a locally deployable artifact with verified rights.

Spells require separate temporal/event labels and evaluation. A card icon in
the hand is not evidence that a spell was cast. For each spell, annotate the
cast event, target/impact area, and relevant effect duration across consecutive
frames. Rage additionally needs area/effect tracking over time. Zap and
Fireball need cast/impact cues; avoid inferring a cast from an isolated bright
frame alone.

## Eight-card acceptance gate

The detector/coach is not complete until all eight cards have been evaluated
on held-out real matches. Report per-card precision/recall, event timing error
for spells, target/area localization, false activations, and performance under
effects/overlap. The five troop-class thresholds above remain necessary but
are not sufficient. Spell-event thresholds must be set after a labeled
validation set exists; do not invent accuracy claims.

The tactical engine must receive explicit uncertainty when a card/event is not
visible. It must not claim a spell was cast solely because the spell is in the
player's hand or because a visually similar effect occurred.
