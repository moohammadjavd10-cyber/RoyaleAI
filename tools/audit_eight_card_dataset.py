#!/usr/bin/env python3
"""Audit a built eight-card dataset for pairing, label, and split leakage issues.

Expected layout: images/{train,val}/* and labels/{train,val}/* plus classes.txt.
Uses only the Python standard library; does not modify the dataset.
"""
from __future__ import annotations

import argparse
import hashlib
from collections import Counter
from pathlib import Path

EXPECTED_CLASSES = [
    "ally_giant", "enemy_giant", "ally_prince", "enemy_prince",
    "ally_bomber", "enemy_bomber", "ally_mega_minion",
    "enemy_mega_minion", "ally_lumberjack", "enemy_lumberjack",
]
IMAGE_EXTS = {".jpg", ".jpeg", ".png", ".webp"}


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def audit(root: Path) -> tuple[list[str], list[str]]:
    errors: list[str] = []
    notes: list[str] = []
    class_file = root / "classes.txt"
    if not class_file.is_file():
        return [f"missing {class_file}"], notes
    classes = [line.strip() for line in class_file.read_text(encoding="utf-8").splitlines() if line.strip()]
    if classes != EXPECTED_CLASSES:
        errors.append("classes.txt does not match the ten-class contract/order")

    seen_hashes: dict[str, tuple[str, Path]] = {}
    totals: Counter[str] = Counter()
    for split in ("train", "val"):
        image_dir = root / "images" / split
        label_dir = root / "labels" / split
        if not image_dir.is_dir():
            errors.append(f"missing directory: {image_dir}")
            continue
        if not label_dir.is_dir():
            errors.append(f"missing directory: {label_dir}")
            continue

        images = sorted(p for p in image_dir.iterdir() if p.is_file() and p.suffix.lower() in IMAGE_EXTS)
        labels = {p.stem: p for p in label_dir.glob("*.txt") if p.is_file()}
        image_stems = {p.stem for p in images}
        for orphan in sorted(set(labels) - image_stems):
            errors.append(f"orphan label without image: {labels[orphan]}")
        for image in images:
            totals[f"{split}_images"] += 1
            label = labels.get(image.stem)
            if label is None:
                errors.append(f"image has no label file: {image}")
                continue
            digest = sha256(image)
            previous = seen_hashes.get(digest)
            if previous and previous[0] != split:
                errors.append(f"exact image duplicate crosses train/val: {previous[1]} == {image}")
            else:
                seen_hashes[digest] = (split, image)

            rows = [line.strip() for line in label.read_text(encoding="utf-8").splitlines() if line.strip()]
            if not rows:
                notes.append(f"empty label file (verify this is a true negative frame): {label}")
                totals[f"{split}_empty_labels"] += 1
            for line_no, row in enumerate(rows, 1):
                parts = row.split()
                if len(parts) != 5:
                    errors.append(f"{label}:{line_no}: expected class cx cy w h")
                    continue
                try:
                    class_id = int(parts[0])
                    cx, cy, width, height = map(float, parts[1:])
                except ValueError:
                    errors.append(f"{label}:{line_no}: non-numeric value")
                    continue
                if not 0 <= class_id < len(EXPECTED_CLASSES):
                    errors.append(f"{label}:{line_no}: class id outside 0..9")
                    continue
                if not all(0.0 <= v <= 1.0 for v in (cx, cy, width, height)) or width <= 0 or height <= 0:
                    errors.append(f"{label}:{line_no}: invalid normalized box")
                    continue
                totals[f"{split}_boxes_{class_id}"] += 1

    return errors, notes


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", type=Path, help="built dataset root")
    args = parser.parse_args()
    errors, notes = audit(args.root)
    if errors:
        print(f"FAILED: {len(errors)} error(s)")
        for item in errors:
            print("ERROR:", item)
    else:
        print("OK: no structural, label, or exact cross-split duplicate errors")
    for item in notes:
        print("NOTE:", item)
    return 1 if errors else 0


if __name__ == "__main__":
    raise SystemExit(main())
