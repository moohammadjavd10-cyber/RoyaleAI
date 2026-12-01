# Candidate gameplay video sources

These links are discovery leads only. They are **not** approved training data and have not been downloaded, inspected frame-by-frame, or license-cleared.

## Candidate A — gameplay

- URL: https://www.youtube.com/watch?v=j0WYpFW_9tE
- Description observed during discovery: "3154 medals" Giant Beatdown gameplay; description mentions Giant, Prince, Lumberjack, and Mega Minion.
- Intended use: inspect for continuous arena footage, troop placement, lane changes, and match transitions.
- Status: candidate; verify actual footage and obtain permission before dataset inclusion.

## Candidate B — card showcase / visual references

- URL: https://www.youtube.com/watch?v=v5Qm6StI6Vk
- Title observed during discovery: "Every Card at Its Absolute PEAK Power!"
- Approximate description timestamps:
  - Rage 08:25
  - Zap 12:14
  - Bomber 22:08
  - Mega Minion 43:11
  - Lumberjack 1:22:34
  - Giant 1:26:36
  - Prince 1:31:34
- Intended use: visual familiarization only. A card showcase is not a substitute for in-match examples or spell-event sequences.
- Status: candidate; verify timestamps and obtain permission before dataset inclusion.

## Other discovery leads

- https://www.youtube.com/watch?v=EXl3tCpl8D4 — described during discovery as ten full matches without commentary.
- https://www.youtube.com/watch?v=E3VKDDpI2Qg — described during discovery as gameplay with Giant, Prince, and Lumberjack segments.

## Collection and licensing gates

1. Do not download, redistribute, train on, or commit footage/frames until the uploader's permission and applicable YouTube/game-content terms have been checked.
2. Publicly viewable does not mean public-domain, Creative Commons, or training-authorized.
3. Prefer creator-provided downloads or explicit written permission. Record the permission/license, source URL, access date, and any attribution requirements in the dataset manifest.
4. Before accepting a source, inspect the full video for actual arena gameplay, resolution, frame rate, overlays, edits, repeated footage, and whether all target cards appear.
5. Keep match IDs intact and split train/validation/test by whole match, never by adjacent frames.
6. The complete deck scope is five troop classes (Giant, Prince, Bomber, Mega Minion, Lumberjack) plus three spell event classes (Zap, Fireball, Rage). Spell labels require temporal cast/impact/effect annotations; card-in-hand or a showcase image is not evidence of a cast.
7. Do not create empty YOLO labels for unreviewed frames. An empty label is valid only after a human has verified that no target troop is present.

## Current status

No footage has been acquired. No frames have been extracted from these links. No training data or model weights are included by this document.
