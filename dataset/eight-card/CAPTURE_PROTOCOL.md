# Eight-card gameplay capture protocol

## Capture checklist

Record complete, ordinary matches from the player's own device. Prefer clean
screen recordings without edits, overlays, or post-processing. Include:
- both lanes and both sides;
- troops alone, overlapping troops, tower interactions, and partial occlusion;
- each of Giant, Prince, Bomber, Mega Minion, and Lumberjack deployed by both
  sides where available;
- Zap, Fireball, and Rage casts, including frames before the cast, during the
  animation, at impact, and after the effect;
- negative examples where no spell is cast and visually similar effects.

Do not record only the card hand: the model needs arena evidence. Keep the
original video unchanged and retain its source, match/session ID, capture date,
game version (if known), and rights/provenance notes in a private capture log.

## Frame extraction

Use `tools/extract_eight_card_frames.py` on each source video. The tool writes
sampled frames and a manifest, but deliberately does not create empty YOLO
label files. An absent label is not a negative annotation.

Recommended starting point: sample 2 frames/second for broad coverage, then
extract denser clips around spell casts (4-8 frames/second) where temporal
timing matters. Avoid treating adjacent frames as independent examples.

## Annotation and split

Annotate troop boxes using `dataset/eight-card/classes.txt`. Annotate spell
casts in `spell-events.jsonl` using the event schema. Split by entire match or
capture session, never randomly by frame. Have a second reviewer inspect a
sample from every class and spell type.

## Rights

Use only recordings and source images for which the project has a documented
right to use them. A public dataset's license label does not automatically
grant rights to embedded game artwork or other users' gameplay recordings.
