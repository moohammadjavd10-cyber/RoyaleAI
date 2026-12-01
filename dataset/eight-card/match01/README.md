# Match 01 — reviewed Mega Minion track

Three consecutive frames at 0.5-second intervals contain the same blue-team flying unit, labeled `ally_mega_minion` (class id 6).

| Frame | Time | Approximate pixel box [x1,y1,x2,y2] |
|---|---:|---|
| frame_0064.5s | 64.5 s | [795,900,935,1035] |
| frame_0065.0s | 65.0 s | [800,870,940,1005] |
| frame_0065.5s | 65.5 s | [795,830,935,975] |

- `annotations/` contains detailed JSON metadata.
- `labels/` contains YOLO labels.
- Original and adjacent JPG frames are preserved in the downloadable review ZIP, not committed as binaries in this repository checkpoint.

Boxes are manually estimated and require independent review before production training. These are near-adjacent frames from one match, not independent match examples. Split by whole match to avoid leakage. Dataset remains far below training readiness.
