# Match 01 — reviewed troop label checkpoint

One manually reviewed YOLO annotation is preserved here.

- Source frame timestamp: 65.0 s
- Frame dimensions: 1080x2400
- Class: `ally_mega_minion` (class id 6 in `dataset/eight-card/classes.txt`)
- Lane/team: right / blue ally
- Adjacent frames at 64.5 s and 65.5 s were checked.
- Bounding box is approximate; obtain a second review before production training.

Files:
- `annotations/frame_0065.0s.json`: detailed annotation and pixel coordinates
- `labels/frame_0065.0s.txt`: YOLO label

The source JPEG is not stored in this checkpoint yet. Re-extract it from the original match recording at 65.0 seconds before dataset assembly. This is one positive example only; the dataset is not training-ready.
