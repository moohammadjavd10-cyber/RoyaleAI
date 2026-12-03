# RoyaleAI eight-card dataset annotation guide

This is the annotation contract for the complete deck. It separates troop
localization from spell-event recognition; do not force spells into ordinary
persistent object boxes.

## A. Troop frames (YOLO detection)

Use `classes.txt` as the exact zero-based class order. Each deployed troop
instance gets one YOLO row:

`class_id x_center y_center width height`

All coordinates are normalized to the full gameplay frame (0..1). Box the
visible troop body, not its shadow, health bar, selection ring, or card icon.
Annotate both ally and enemy instances of these five troop types. Do not label
the same object twice in one frame. If identity or side is genuinely unclear,
omit the class-specific box and record the frame for review rather than
guessing.

Split train/validation/test by complete match or capture session, never by
random adjacent frames.

## B. Spell events (JSONL)

Create one JSON object per observed cast in
`spell-events.jsonl`, following `spell-events.schema.json`.

- `frame_index` and `timestamp_ms` identify the first frame where the cast
  is visually supported, not the later frame where an effect is fully visible.
- `actor` is ally/enemy only when the cast source is visually attributable;
  otherwise use unknown.
- Coordinates are normalized `[x1,y1,x2,y2]` in full-frame space.
- Zap: annotate target region and visible impact/effect region if present.
- Fireball: annotate target region and impact region; use the first supported
  cast/projectile cue for the event frame.
- Rage: annotate the affected area and set `effect_end_frame` when the end
  of the visible persistent effect can be determined.
- Optional regions may be omitted when not visible. Never invent a target or
  effect box.
- Do not label a card merely because it appears in the player's hand. A cast
  requires evidence in the arena over time.

## C. Negative and ambiguous examples

Keep frames with no spell cast as ordinary negative frames (no event row).
Include visually similar non-spell effects and occlusions in validation.
Do not treat an empty label file as proof that a frame is a negative unless it
was reviewed by an annotator.

## D. Quality control

Double-review a sample of each card and side. Track per-class troop precision
and recall, spell event precision/recall, cast timing error, impact/area IoU,
and false activations. Keep match IDs intact in split manifests. Preserve
source provenance, dataset version, license URL, and attribution separately
from annotations.
