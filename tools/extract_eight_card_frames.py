#!/usr/bin/env python3
"""Extract sampled gameplay frames for the RoyaleAI eight-card dataset.

Requires: pip install opencv-python
Example:
  python tools/extract_eight_card_frames.py match01.mp4 --out dataset/raw/match01 --fps 2
Does not create label files: unreviewed frames must never silently become
negative training examples.
"""
from __future__ import annotations

import argparse
import json
import re
from pathlib import Path

try:
    import cv2
except ImportError as exc:
    raise SystemExit("Missing dependency. Install with: pip install opencv-python") from exc


def safe_id(value: str) -> str:
    cleaned = re.sub(r"[^A-Za-z0-9_-]+", "_", value).strip("_")
    return cleaned or "match"


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("video", type=Path)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--fps", type=float, default=2.0,
                        help="sampling rate; use higher rates for short spell-event clips")
    parser.add_argument("--max-frames", type=int, default=0,
                        help="optional cap; 0 means no cap")
    args = parser.parse_args()

    if not args.video.is_file():
        parser.error(f"video does not exist: {args.video}")
    if args.fps <= 0:
        parser.error("--fps must be > 0")
    if args.max_frames < 0:
        parser.error("--max-frames must be >= 0")

    out = args.out
    frames_dir = out / "images"
    frames_dir.mkdir(parents=True, exist_ok=True)
    cap = cv2.VideoCapture(str(args.video))
    if not cap.isOpened():
        raise SystemExit(f"Could not open video: {args.video}")

    source_fps = cap.get(cv2.CAP_PROP_FPS)
    frame_count = int(cap.get(cv2.CAP_PROP_FRAME_COUNT))
    duration = frame_count / source_fps if source_fps and source_fps > 0 else None
    stride = max(1, round(source_fps / args.fps)) if source_fps and source_fps > 0 else 1

    match_id = safe_id(out.name)
    manifest_path = out / "frames.jsonl"
    extracted = 0
    source_index = 0
    try:
        with manifest_path.open("w", encoding="utf-8") as manifest:
            while True:
                ok, frame = cap.read()
                if not ok:
                    break
                if source_index % stride == 0:
                    name = f"{match_id}_{source_index:09d}.jpg"
                    target = frames_dir / name
                    if not cv2.imwrite(str(target), frame, [cv2.IMWRITE_JPEG_QUALITY, 95]):
                        raise RuntimeError(f"Failed to write frame: {target}")
                    timestamp_ms = round(source_index * 1000 / source_fps) if source_fps and source_fps > 0 else None
                    record = {
                        "match_id": match_id,
                        "source_video": args.video.name,
                        "source_frame_index": source_index,
                        "timestamp_ms": timestamp_ms,
                        "image": f"images/{name}",
                        "annotation_status": "unreviewed"
                    }
                    manifest.write(json.dumps(record, ensure_ascii=False) + "\n")
                    extracted += 1
                    if args.max_frames and extracted >= args.max_frames:
                        break
                source_index += 1
    finally:
        cap.release()

    summary = {
        "match_id": match_id,
        "source_video": args.video.name,
        "source_fps": source_fps,
        "source_frame_count": frame_count,
        "source_duration_seconds": duration,
        "sampling_fps_requested": args.fps,
        "sampling_stride_frames": stride,
        "frames_extracted": extracted,
        "labels_created": False
    }
    (out / "capture-summary.json").write_text(
        json.dumps(summary, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    print(json.dumps(summary, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
