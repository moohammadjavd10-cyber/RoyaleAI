#!/usr/bin/env python3
"""Validate RoyaleAI eight-card YOLO troop labels and spell-event JSONL.

Uses only Python's standard library. Run:
  python tools/validate_eight_card_dataset.py DATASET_ROOT

Expected:
  DATASET_ROOT/classes.txt
  DATASET_ROOT/labels/**/*.txt
  DATASET_ROOT/spell-events.jsonl (optional)
"""
from __future__ import annotations

import argparse
import json
import math
from pathlib import Path

SPELLS = {"zap", "fireball", "rage"}
ACTORS = {"ally", "enemy", "unknown"}
VISIBILITY = {"clear", "partial", "occluded"}


def fail(errors: list[str], path: Path, line: int | None, message: str) -> None:
    where = f"{path}:{line}" if line is not None else str(path)
    errors.append(f"{where}: {message}")


def validate_box(value, field: str, errors: list[str], path: Path, line: int) -> None:
    if not isinstance(value, list) or len(value) != 4:
        fail(errors, path, line, f"{field} must be [x1,y1,x2,y2]")
        return
    if not all(isinstance(v, (int, float)) and not isinstance(v, bool) and math.isfinite(v) and 0 <= v <= 1 for v in value):
        fail(errors, path, line, f"{field} coordinates must be finite numbers in [0,1]")
        return
    x1, y1, x2, y2 = value
    if x2 <= x1 or y2 <= y1:
        fail(errors, path, line, f"{field} must have positive width and height")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("root", type=Path, help="dataset root")
    args = parser.parse_args()
    root = args.root
    errors: list[str] = []

    class_file = root / "classes.txt"
    if not class_file.is_file():
        print(f"ERROR: missing {class_file}")
        return 2
    classes = [x.strip() for x in class_file.read_text(encoding="utf-8").splitlines() if x.strip()]
    expected = [
        "ally_giant", "enemy_giant", "ally_prince", "enemy_prince",
        "ally_bomber", "enemy_bomber", "ally_mega_minion",
        "enemy_mega_minion", "ally_lumberjack", "enemy_lumberjack",
    ]
    if classes != expected:
        fail(errors, class_file, None, "class order/content differs from the ten-class contract")

    labels_root = root / "labels"
    label_files = sorted(labels_root.rglob("*.txt")) if labels_root.exists() else []
    rows_checked = 0
    for path in label_files:
        for line_no, raw in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            if not raw.strip():
                continue
            parts = raw.split()
            if len(parts) != 5:
                fail(errors, path, line_no, "YOLO row must contain class_id cx cy width height")
                continue
            try:
                class_id = int(parts[0])
                values = [float(x) for x in parts[1:]]
            except ValueError:
                fail(errors, path, line_no, "non-numeric YOLO value")
                continue
            if not 0 <= class_id < len(classes):
                fail(errors, path, line_no, f"class_id {class_id} outside 0..{len(classes)-1}")
            if not all(math.isfinite(v) and 0 <= v <= 1 for v in values):
                fail(errors, path, line_no, "YOLO coordinates must be finite and in [0,1]")
            elif values[2] <= 0 or values[3] <= 0:
                fail(errors, path, line_no, "YOLO width and height must be positive")
            rows_checked += 1

    events_path = root / "spell-events.jsonl"
    events_checked = 0
    if events_path.exists():
        for line_no, raw in enumerate(events_path.read_text(encoding="utf-8").splitlines(), 1):
            if not raw.strip():
                continue
            try:
                event = json.loads(raw)
            except json.JSONDecodeError as exc:
                fail(errors, events_path, line_no, f"invalid JSON: {exc.msg}")
                continue
            if not isinstance(event, dict):
                fail(errors, events_path, line_no, "event row must be a JSON object")
                continue
            required = ("match_id", "clip_id", "frame_index", "timestamp_ms", "event", "card", "actor")
            for key in required:
                if key not in event:
                    fail(errors, events_path, line_no, f"missing required field: {key}")
            if not all(isinstance(event.get(k), str) and event[k].strip() for k in ("match_id", "clip_id")):
                fail(errors, events_path, line_no, "match_id and clip_id must be non-empty strings")
            for key in ("frame_index", "timestamp_ms"):
                if key in event and (not isinstance(event[key], int) or isinstance(event[key], bool) or event[key] < 0):
                    fail(errors, events_path, line_no, f"{key} must be a non-negative integer")
            if event.get("event") != "spell_cast":
                fail(errors, events_path, line_no, "event must be spell_cast")
            if event.get("card") not in SPELLS:
                fail(errors, events_path, line_no, "card must be zap, fireball, or rage")
            if event.get("actor") not in ACTORS:
                fail(errors, events_path, line_no, "actor must be ally, enemy, or unknown")
            if "visibility" in event and event["visibility"] not in VISIBILITY:
                fail(errors, events_path, line_no, "invalid visibility value")
            for key in ("target_region", "impact_region", "effect_region"):
                if key in event:
                    validate_box(event[key], key, errors, events_path, line_no)
            if "effect_end_frame" in event:
                end_frame = event["effect_end_frame"]
                start_frame = event.get("frame_index")
                if (
                    not isinstance(end_frame, int)
                    or isinstance(end_frame, bool)
                    or not isinstance(start_frame, int)
                    or isinstance(start_frame, bool)
                    or end_frame < start_frame
                ):
                    fail(errors, events_path, line_no, "effect_end_frame must be an integer >= frame_index")
            events_checked += 1

    if errors:
        print(f"FAILED: {len(errors)} issue(s); checked {rows_checked} troop rows and {events_checked} spell events")
        for error in errors:
            print(" - " + error)
        return 1
    print(f"OK: {len(classes)} classes, {len(label_files)} label files, {rows_checked} troop rows, {events_checked} spell events")
    if not events_path.exists():
        print("NOTE: spell-events.jsonl not present; spell annotations were not checked.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
