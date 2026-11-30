#!/usr/bin/env python3
"""Audit a downloaded Clash Royale part2 dataset without modifying it.

Usage:
  python tools/audit_clash_royale_dataset.py /path/to/images/part2
  python tools/audit_clash_royale_dataset.py /path/to/images/part2 --train-manifest train.txt --val-manifest val.txt

Manifest entries may be relative to part2, prefixed with images/part2/, or absolute
paths below part2. Reports are JSON; only the Python standard library is required.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import math
import re
from collections import Counter, defaultdict
from pathlib import Path
from typing import Any


IMAGE_SUFFIXES = {".jpg", ".jpeg", ".png"}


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


def valid_class_ids_from_names(names: dict[int, str]) -> set[int]:
    return {class_id for class_id, name in names.items() if not name.startswith("pad_")}


def normalize_labelme_label(label: str, names: dict[int, str]) -> int | None:
    """Map labels such as 'giant0_attack' to the base YOLO class ID."""
    reverse = {name: class_id for class_id, name in names.items()
               if not name.startswith("pad_")}
    if label in reverse:
        return reverse[label]
    match = re.match(r"^(.+?)[01](?:_|$)", label)
    if match:
        return reverse.get(match.group(1))
    return None


def labelme_class_counts(shapes: list[Any], names: dict[int, str]) -> tuple[Counter[int], list[str]]:
    """Count recognized LabelMe classes and report malformed/unknown shapes."""
    counts: Counter[int] = Counter()
    unknown: list[str] = []
    for index, shape in enumerate(shapes):
        if not isinstance(shape, dict):
            unknown.append(f"shape {index}: expected object, got {type(shape).__name__}")
            continue
        label = shape.get("label")
        if not isinstance(label, str) or not label:
            unknown.append(f"shape {index}: missing or invalid label")
            continue
        class_id = normalize_labelme_label(label, names)
        if class_id is None:
            unknown.append(f"shape {index}: unknown label {label!r}")
        else:
            counts[class_id] += 1
    return counts, unknown


def validate_labelme_shapes(shapes: list[Any], width: float, height: float) -> list[str]:
    """Check LabelMe point structure and ensure coordinates fit the declared image."""
    problems: list[str] = []
    for index, shape in enumerate(shapes):
        if not isinstance(shape, dict):
            continue  # labelme_class_counts reports malformed shape objects
        points = shape.get("points")
        if not isinstance(points, list) or len(points) < 2:
            problems.append(f"shape {index}: expected at least two points")
            continue
        for point_index, point in enumerate(points):
            if not isinstance(point, (list, tuple)) or len(point) != 2:
                problems.append(f"shape {index} point {point_index}: expected [x, y]")
                continue
            if any(isinstance(value, bool) or not isinstance(value, (int, float))
                   or not math.isfinite(value) for value in point):
                problems.append(f"shape {index} point {point_index}: coordinates must be finite numbers")
                continue
            x, y = point
            if not (0 <= x <= width and 0 <= y <= height):
                problems.append(f"shape {index} point {point_index}: outside declared image bounds")
    return problems


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def match_group(relative: Path, depth: int = 2) -> str:
    """Group frames by source recording and episode, not by individual frame."""
    if depth < 1:
        raise ValueError("group depth must be at least 1")
    return "/".join(relative.parts[:depth]) if relative.parts else "root"


def manifest_path(entry: str, root: Path) -> Path:
    candidate = Path(entry.strip())
    if candidate.is_absolute():
        try:
            relative = candidate.resolve().relative_to(root.resolve())
        except ValueError:
            raise ValueError(f"path is outside dataset root: {entry}")
    else:
        parts = candidate.parts
        if len(parts) >= 2 and parts[:2] == ("images", "part2"):
            relative = Path(*parts[2:])
        elif parts and parts[0] == "part2":
            relative = Path(*parts[1:])
        else:
            relative = candidate

    if relative.is_absolute() or ".." in relative.parts:
        raise ValueError(f"path traversal is not allowed: {entry}")
    return relative


def read_manifest(path: Path, root: Path) -> tuple[set[str], list[str]]:
    entries: set[str] = set()
    missing: list[str] = []
    resolved_root = root.resolve()
    for line_number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        value = line.strip()
        if not value or value.startswith("#"):
            continue
        try:
            relative_path = manifest_path(value, root)
            target = (root / relative_path).resolve()
            target.relative_to(resolved_root)  # Reject symlinks escaping the dataset root.
            relative = relative_path.as_posix()
        except ValueError as exc:
            missing.append(f"{path}:{line_number}: {exc}")
            continue
        entries.add(relative)
        if not target.is_file():
            missing.append(f"{path}:{line_number}: missing {relative}")
    return entries, missing


def parse_yolo(path: Path, class_counts: Counter[int], errors: list[str],
               valid_class_ids: set[int], image_class_counts: Counter[int] | None = None) -> int:
    parsed = 0
    for line_number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        if not line.strip():
            continue
        fields = line.split()
        try:
            if len(fields) < 5:
                raise ValueError("expected at least 5 fields")
            class_id = int(fields[0])
            x, y, width, height = map(float, fields[1:5])
            if class_id not in valid_class_ids:
                errors.append(f"{path}:{line_number}: unknown or padding class id {class_id}")
            if not all(0.0 <= value <= 1.0 for value in (x, y, width, height)):
                errors.append(f"{path}:{line_number}: normalized box value outside [0,1]")
            if width <= 0 or height <= 0:
                errors.append(f"{path}:{line_number}: non-positive box size")
            if x - width / 2 < 0 or y - height / 2 < 0 or x + width / 2 > 1 or y + height / 2 > 1:
                errors.append(f"{path}:{line_number}: box extends outside image bounds")
            class_counts[class_id] += 1
            if image_class_counts is not None:
                image_class_counts[class_id] += 1
            parsed += 1
        except (ValueError, IndexError) as exc:
            errors.append(f"{path}:{line_number}: invalid YOLO row ({exc})")
    return parsed


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("part2", type=Path, help="Path to the images/part2 directory")
    parser.add_argument("--hash-images", action="store_true",
                        help="Hash images to find byte-identical duplicates (slower)")
    parser.add_argument("--train-manifest", type=Path, help="Optional train image manifest")
    parser.add_argument("--val-manifest", type=Path, help="Optional validation image manifest")
    parser.add_argument("--group-depth", type=int, default=2,
                        help="Path components used as a source/episode group (default: 2)")
    args = parser.parse_args()
    root = args.part2.expanduser().resolve()
    if not root.is_dir():
        parser.error(f"not a directory: {root}")
    if args.group_depth < 1:
        parser.error("--group-depth must be at least 1")

    names = read_class_names(root)
    # Padding tokens are present in the model config but are not real detection classes.
    valid_class_ids = valid_class_ids_from_names(names)
    images = sorted(p for p in root.rglob("*") if p.suffix.lower() in IMAGE_SUFFIXES)
    json_files = list(root.rglob("*.json"))
    txt_files = list(root.rglob("*.txt"))
    class_counts: Counter[int] = Counter()
    errors: list[str] = []
    missing_json: list[str] = []
    missing_txt: list[str] = []
    bad_json: list[str] = []
    json_yolo_count_mismatches: list[str] = []
    json_yolo_class_mismatches: list[str] = []
    unknown_json_labels: list[str] = []
    json_geometry_errors: list[str] = []
    parsed_rows = 0
    annotation_objects = 0
    split_groups: Counter[str] = Counter()
    group_class_counts: dict[str, Counter[int]] = defaultdict(Counter)
    hash_groups: dict[str, list[str]] = {}

    for image_path in images:
        relative = image_path.relative_to(root)
        json_path, txt_path = image_path.with_suffix(".json"), image_path.with_suffix(".txt")
        if not json_path.is_file():
            missing_json.append(relative.as_posix())
        if not txt_path.is_file():
            missing_txt.append(relative.as_posix())
        split_groups[match_group(relative, args.group_depth)] += 1

        json_count = None
        json_class_counts: Counter[int] = Counter()
        json_labels_known = True
        if json_path.is_file():
            try:
                data = json.loads(json_path.read_text(encoding="utf-8"))
                if not isinstance(data, dict):
                    raise ValueError("top-level JSON value is not an object")
                shapes = data.get("shapes", [])
                if not isinstance(shapes, list):
                    raise ValueError("shapes is not a list")
                json_count = len(shapes)
                annotation_objects += json_count
                json_class_counts, unknown_shapes = labelme_class_counts(shapes, names)
                if unknown_shapes:
                    json_labels_known = False
                    unknown_json_labels.extend(
                        f"{relative.as_posix()}: {message}" for message in unknown_shapes)
                width, height = data.get("imageWidth"), data.get("imageHeight")
                if (isinstance(width, bool) or isinstance(height, bool)
                        or not isinstance(width, (int, float))
                        or not isinstance(height, (int, float))
                        or not math.isfinite(width) or not math.isfinite(height)
                        or width <= 0 or height <= 0):
                    bad_json.append(relative.with_suffix(".json").as_posix() + ": invalid image dimensions")
                else:
                    json_geometry_errors.extend(
                        f"{relative.as_posix()}: {message}"
                        for message in validate_labelme_shapes(shapes, width, height))
            except (json.JSONDecodeError, OSError, ValueError) as exc:
                bad_json.append(relative.with_suffix(".json").as_posix() + f": {exc}")

        if txt_path.is_file():
            before = parsed_rows
            yolo_class_counts: Counter[int] = Counter()
            parsed_rows += parse_yolo(
                txt_path, class_counts, errors, valid_class_ids, yolo_class_counts)
            group_class_counts[match_group(relative, args.group_depth)].update(yolo_class_counts)
            if json_count is not None:
                if parsed_rows - before != json_count:
                    json_yolo_count_mismatches.append(relative.as_posix())
                if json_labels_known and json_class_counts != yolo_class_counts:
                    json_yolo_class_mismatches.append(relative.as_posix())

        if args.hash_images:
            hash_groups.setdefault(sha256(image_path), []).append(relative.as_posix())

    duplicate_hashes = [paths for paths in hash_groups.values() if len(paths) > 1]
    split_report: dict[str, Any] = {}
    if args.train_manifest or args.val_manifest:
        manifests: dict[str, set[str]] = {}
        manifest_errors: dict[str, list[str]] = {}
        for label, path in (("train", args.train_manifest), ("val", args.val_manifest)):
            if path:
                resolved = path.expanduser().resolve()
                manifests[label], manifest_errors[label] = read_manifest(resolved, root)
        train, val = manifests.get("train", set()), manifests.get("val", set())
        train_groups = {match_group(Path(p), args.group_depth) for p in train}
        val_groups = {match_group(Path(p), args.group_depth) for p in val}
        split_report = {
            "train_entries": len(train), "val_entries": len(val),
            "exact_path_overlap_count": len(train & val),
            "shared_group_count": len(train_groups & val_groups),
            "shared_groups": sorted(train_groups & val_groups)[:100],
            "manifest_errors": manifest_errors,
            "warning": "A nonzero shared_group_count indicates match/source leakage across splits."
        }

    report = {
        "root": str(root),
        "counts": {
            "images": len(images), "labelme_json": len(json_files), "yolo_txt": len(txt_files),
            "annotation_shapes": annotation_objects, "parsed_yolo_objects": parsed_rows,
            "match_groups": len(split_groups), "named_classes": len(names),
        },
        "class_frequency": [
            {"id": class_id, "name": names.get(class_id, "UNKNOWN"), "objects": count}
            for class_id, count in sorted(class_counts.items())
        ],
        "match_groups": dict(sorted(split_groups.items())),
        "class_group_support": [
            {
                "id": class_id,
                "name": names.get(class_id, "UNKNOWN"),
                "objects": class_counts[class_id],
                "groups": sum(1 for counts in group_class_counts.values()
                              if counts[class_id] > 0),
            }
            for class_id in sorted(valid_class_ids)
        ],
        "group_class_frequency": {
            group: [
                {"id": class_id, "name": names.get(class_id, "UNKNOWN"), "objects": count}
                for class_id, count in sorted(counts.items())
            ]
            for group, counts in sorted(group_class_counts.items())
        },
        "train_validation_audit": split_report,
        "missing_json_count": len(missing_json), "missing_txt_count": len(missing_txt),
        "bad_json_count": len(bad_json), "label_error_count": len(errors),
        "json_yolo_object_count_mismatch_count": len(json_yolo_count_mismatches),
        "json_yolo_class_mismatch_count": len(json_yolo_class_mismatches),
        "unknown_json_label_count": len(unknown_json_labels),
        "json_geometry_error_count": len(json_geometry_errors),
        "examples": {
            "missing_json": missing_json[:20], "missing_txt": missing_txt[:20],
            "bad_json": bad_json[:20], "label_errors": errors[:30],
            "json_yolo_count_mismatches": json_yolo_count_mismatches[:20],
            "json_yolo_class_mismatches": json_yolo_class_mismatches[:20],
            "unknown_json_labels": unknown_json_labels[:30],
            "json_geometry_errors": json_geometry_errors[:30],
        },
        "exact_duplicate_groups": duplicate_hashes[:50],
        "notes": [
            "Group by source recording and episode; verify the correct depth for your dataset.",
            "YOLO IDs absent from the names map (including padding IDs) are reported.",
            "Matching JSON/TXT object counts do not prove that class labels or boxes are correct.",
            "This audit does not verify copyright, annotation correctness, or detector accuracy.",
        ],
    }
    print(json.dumps(report, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
