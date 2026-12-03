#!/usr/bin/env python3
"""Review a video frame-by-frame and annotate Zap/Fireball/Rage cast events.

Keys:
  left/right or A/D : previous/next frame
  Z/F/R             : choose Zap/Fireball/Rage
  1/2/3             : actor ally/enemy/unknown
  C                 : annotate cast at current frame; draw optional regions
  S                 : save current annotations to spell-events.jsonl
  Q or Esc          : quit

Mouse-drawn regions are normalized full-frame [x1,y1,x2,y2] coordinates.
This is a lightweight manual event annotator, not an automatic spell detector.
Requires: pip install opencv-python
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

try:
    import cv2
except ImportError as exc:
    raise SystemExit("Install dependency with: python -m pip install opencv-python") from exc

CARDS = {"z": "zap", "f": "fireball", "r": "rage"}
ACTORS = {"1": "ally", "2": "enemy", "3": "unknown"}


def box_from_roi(roi, width: int, height: int):
    x, y, w, h = roi
    if w <= 0 or h <= 0:
        return None
    return [
        round(x / width, 6), round(y / height, 6),
        round((x + w) / width, 6), round((y + h) / height, 6),
    ]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("video", type=Path)
    parser.add_argument("--match-id", required=True)
    parser.add_argument("--clip-id", default="clip_001")
    parser.add_argument("--out", type=Path, required=True, help="JSONL output path")
    parser.add_argument("--start-frame", type=int, default=0)
    parser.add_argument("--end-frame", type=int, default=0, help="0 means video end")
    args = parser.parse_args()

    cap = cv2.VideoCapture(str(args.video))
    if not cap.isOpened():
        raise SystemExit(f"Cannot open video: {args.video}")
    fps = cap.get(cv2.CAP_PROP_FPS)
    total = int(cap.get(cv2.CAP_PROP_FRAME_COUNT))
    if not fps or fps <= 0:
        cap.release()
        raise SystemExit("Video has no valid FPS metadata.")
    end = min(total - 1, args.end_frame - 1) if args.end_frame > 0 else total - 1
    if args.start_frame < 0 or args.start_frame > end:
        cap.release()
        raise SystemExit("Invalid frame range.")

    frame_index = args.start_frame
    card = "zap"
    actor = "unknown"
    pending: list[dict] = []
    existing = []
    if args.out.exists():
        for line_no, line in enumerate(args.out.read_text(encoding="utf-8").splitlines(), 1):
            if line.strip():
                try:
                    existing.append(json.loads(line))
                except json.JSONDecodeError as exc:
                    cap.release()
                    raise SystemExit(f"Invalid existing JSONL at line {line_no}: {exc}")
    window = "RoyaleAI spell event annotator"

    def read_frame(index):
        cap.set(cv2.CAP_PROP_POS_FRAMES, index)
        ok, frame = cap.read()
        return frame if ok else None

    frame = read_frame(frame_index)
    if frame is None:
        cap.release()
        raise SystemExit("Could not read initial frame.")

    height, width = frame.shape[:2]
    print("Controls: arrows/A-D navigate | Z/F/R card | 1/2/3 actor | C annotate | S save | Q quit")
    cv2.namedWindow(window, cv2.WINDOW_NORMAL)

    try:
        while True:
            display = frame.copy()
            status = f"frame {frame_index}/{end}  {frame_index * 1000 / fps:.0f}ms  card={card} actor={actor}  pending={len(pending)}"
            cv2.putText(display, status, (12, 28), cv2.FONT_HERSHEY_SIMPLEX, 0.65, (255, 255, 255), 2, cv2.LINE_AA)
            cv2.putText(display, "C annotate | S save | arrows/A-D navigate | Q quit", (12, 56),
                        cv2.FONT_HERSHEY_SIMPLEX, 0.5, (255, 255, 255), 1, cv2.LINE_AA)
            cv2.imshow(window, display)
            key = cv2.waitKey(0) & 0xFF
            if key in (27, ord("q")):
                break
            if key in (ord("a"), 81, 2424832):
                frame_index = max(args.start_frame, frame_index - 1)
            elif key in (ord("d"), 83, 2555904):
                frame_index = min(end, frame_index + 1)
            elif chr(key) in CARDS if key < 128 else False:
                card = CARDS[chr(key)]
            elif chr(key) in ACTORS if key < 128 else False:
                actor = ACTORS[chr(key)]
            elif key == ord("c"):
                event = {
                    "match_id": args.match_id,
                    "clip_id": args.clip_id,
                    "frame_index": frame_index,
                    "timestamp_ms": round(frame_index * 1000 / fps),
                    "event": "spell_cast",
                    "card": card,
                    "actor": actor,
                }
                for field, prompt in (
                    ("target_region", "Draw target region (ENTER accepts; C/ESC skips)"),
                    ("impact_region", "Draw impact region (ENTER accepts; C/ESC skips)"),
                    ("effect_region", "Draw effect region (ENTER accepts; C/ESC skips)"),
                ):
                    print(prompt)
                    roi = cv2.selectROI(window, frame, showCrosshair=True, fromCenter=False)
                    value = box_from_roi(roi, width, height)
                    if value:
                        event[field] = value
                event["visibility"] = "clear"
                pending.append(event)
                print("Queued:", json.dumps(event, ensure_ascii=False))
            elif key == ord("s"):
                args.out.parent.mkdir(parents=True, exist_ok=True)
                with args.out.open("w", encoding="utf-8") as stream:
                    for item in existing + pending:
                        stream.write(json.dumps(item, ensure_ascii=False) + "\n")
                existing.extend(pending)
                print(f"Saved {len(existing)} events to {args.out}")
                pending.clear()

            next_frame = read_frame(frame_index)
            if next_frame is not None:
                frame = next_frame
    finally:
        cv2.destroyAllWindows()
        cap.release()
    if pending:
        print(f"WARNING: {len(pending)} unsaved event(s). Press S before quitting next time.")


if __name__ == "__main__":
    main()
