#!/usr/bin/env python3
"""Audit a downloaded Clash Royale part2 dataset without modifying it.

Usage:
  python tools/audit_clash_royale_dataset.py /path/to/Clash-Royale-Detection-Dataset/images/part2

The report is written to stdout as JSON. Uses only the Python standard library.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
from collections import Counter
from pathlib import Path
from typing import Any


def read_class_names(root: Path) -> dict[int, str]:
    config = root / "ClashRoyale_detection.yaml"
    if not config.is_file():
        return {}
    names: dict[int, str] = {}
    in_names = False
    for line in config.read_text(encoding="utf-8").splitlines():
        if line.strip() == "names:":
            in_names = True
            continue
        if in_names:
            match = re.match(r"^\s+(\d+):\s*['\"]?([^'\"]+)['\"]?\s*$", line)
            if match:
                names[int(match.group(1))] = match.group(2).strip()
            elif line and not line[0].isspace():
                break
    return names


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def parse_yolo(path: Path, class_counts: Counter[int], errors: list[str]) -> int:
    parsed = 0
    for line_number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        if not line.strip():
            continue
        fields = line.split()
        try:
            class_id = int(fields[0])
            if len(fields) < 5:
                raise ValueError("expected at least 5 fields")
            x, y, width, height = map(float, fields[1:5])
            if not all(0.0 <= value <= 1.0 for value in (x, y, width, height)):
                errors.append(f"{path}:{line_number}: normalized box value outside [0,1]")
            if width <= 0 or height <= 0:
                errors.append(f"{path}:{line_number}: non-positive box size")
            class_counts[class_id] += 1
            parsed += 1
        except (ValueError, IndexError) as exc:
            errors.append(f"{path}:{line_number}: invalid YOLO row ({exc})")
    return parsed


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("part2", type=Path, help="Path to the images/part2 directory")
    parser.add_argument("--hash-images", action="store_true",
                        help="Hash images to find byte-identical duplicates (slower)")
    args = parser.parse_args()
    root = args.part2.expanduser().resolve()
    if not root.is_dir():
        parser.error(f"not a directory: {root}")

    names = read_class_names(root)
    images = sorted(p for p in root.rglob("*") if p.suffix.lower() in {".jpg", ".jpeg", ".png"})
    json_files = list(root.rglob("*.json"))
    txt_files = list(root.rglob("*.txt"))
    class_counts: Counter[int] = Counter()
    errors: list[str] = []
    missing_json: list[str] = []
    missing_txt: list[str] = []
    bad_json: list[str] = []
    parsed_rows = 0
    annotation_objects = 0
    split_groups: Counter[str] = Counter()
    hashes: dict[str, str] = {}

    for image_path in images:
        json_path = image_path.with_suffix(".json")
        txt_path = image_path.with_suffix(".txt")
        if not json_path.is_file():
            missing_json.append(str(image_path.relative_to(root)))
        if not txt_path.is_file():
            missing_txt.append(str(image_path.relative_to(root)))

        # Group by match/video directory, not by frame, to prevent temporal leakage.
        relative = image_path.relative_to(root)
        group = relative.parts[0] if len(relative.parts) > 1 else "root"
        split_groups[group] += 1

        if json_path.is_file():
            try:
                data: dict[str, Any] = json.loads(json_path.read_text(encoding="utf-8"))
                annotation_objects += len(data.get("shapes", []))
                if data.get("imageWidth") is None or data.get("imageHeight") is None:
                    bad_json.append(str(json_path.relative_to(root)) + ": missing image dimensions")
            except (json.JSONDecodeError, OSError) as exc:
                bad_json.append(str(json_path.relative_to(root)) + f": {exc}")

        if txt_path.is_file():
            parsed_rows += parse_yolo(txt_path, class_counts, errors)

        if args.hash_images:
            digest = sha256(image_path)
            hashes.setdefault(digest, str(image_path.relative_to(root)))

    duplicate_hashes: dict[str, list[str]] = {}
    if args.hash_images:
        seen: dict[str, list[str]] = {}
        for image_path in images:
            digest = sha256(image_path)
            seen.setdefault(digest, []).append(str(image_path.relative_to(root)))
        duplicate_hashes = {key: value for key, value in seen.items() if len(value) > 1}

    report = {
        "root": str(root),
        "counts": {
            "images": len(images),
            "labelme_json": len(json_files),
            "yolo_txt": len(txt_files),
            "annotation_shapes": annotation_objects,
            "parsed_yolo_objects": parsed_rows,
            "match_groups": len(split_groups),
        },
        "class_frequency": [
            {"id": class_id, "name": names.get(class_id, "UNKNOWN"), "objects": count}
            for class_id, count in sorted(class_counts.items())
        ],
        "match_groups": dict(sorted(split_groups.items())),
        "missing_json_count": len(missing_json),
        "missing_txt_count": len(missing_txt),
        "bad_json_count": len(bad_json),
        "label_error_count": len(errors),
        "examples": {
            "missing_json": missing_json[:20],
            "missing_txt": missing_txt[:20],
            "bad_json": bad_json[:20],
            "label_errors": errors[:30],
        },
        "exact_duplicate_groups": list(duplicate_hashes.values())[:50],
        "notes": [
            "Split train/validation/test by match/video group, never by individual frame.",
            "Inspect near-duplicates and class imbalance before training.",
            "This audit does not verify copyright, annotation correctness, or detector accuracy.",
        ],
    }
    print(json.dumps(report, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
