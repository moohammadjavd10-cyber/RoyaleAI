#!/usr/bin/env python3
"""Build a leakage-resistant YOLO dataset by splitting whole matches.

Expected input layout:
  matches/
    match_001/images/*.jpg
    match_001/labels/*.txt
    match_002/images/*.jpg
    match_002/labels/*.txt

Each match is assigned wholly to train or val. Images without a label file are
reported and skipped (they are never silently treated as negative examples).
"""
from __future__ import annotations

import argparse
import random
import shutil
from collections import Counter
from pathlib import Path

CLASSES = [
    "ally_giant", "enemy_giant",
    "ally_prince", "enemy_prince",
    "ally_bomber", "enemy_bomber",
    "ally_mega_minion", "enemy_mega_minion",
    "ally_lumberjack", "enemy_lumberjack",
]
IMAGE_EXTS = {".jpg", ".jpeg", ".png", ".webp"}


def parse_label(path: Path) -> Counter[int]:
    counts: Counter[int] = Counter()
    for line_no, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        if not line.strip():
            continue
        parts = line.split()
        if len(parts) != 5:
            raise ValueError(f"{path}:{line_no}: expected class cx cy w h")
        try:
            cls = int(parts[0])
            cx, cy, bw, bh = map(float, parts[1:])
        except ValueError as exc:
            raise ValueError(f"{path}:{line_no}: non-numeric YOLO label") from exc
        if not 0 <= cls < len(CLASSES):
            raise ValueError(f"{path}:{line_no}: class id {cls} outside 0..9")
        if not all(0 <= value <= 1 for value in (cx, cy, bw, bh)) or bw <= 0 or bh <= 0:
            raise ValueError(f"{path}:{line_no}: invalid normalized box")
        counts[cls] += 1
    return counts


def match_pairs(match_dir: Path):
    image_dir, label_dir = match_dir / "images", match_dir / "labels"
    if not image_dir.is_dir() or not label_dir.is_dir():
        return [], []
    pairs, missing = [], []
    for image in sorted(p for p in image_dir.iterdir() if p.suffix.lower() in IMAGE_EXTS):
        label = label_dir / f"{image.stem}.txt"
        if label.is_file():
            pairs.append((image, label))
        else:
            missing.append(image)
    return pairs, missing


def copy_pair(image: Path, label: Path, out: Path, split: str, match_name: str):
    for kind, source in (("images", image), ("labels", label)):
        target = out / kind / split / f"{match_name}__{source.name}"
        target.parent.mkdir(parents=True, exist_ok=True)
        if target.exists():
            raise FileExistsError(f"Duplicate filename across matches: {target}")
        shutil.copy2(source, target)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--matches", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--val-ratio", type=float, default=0.2)
    parser.add_argument("--seed", type=int, default=42)
    parser.add_argument("--copy", action="store_true", help="Required acknowledgement: copy source files, do not move them")
    args = parser.parse_args()
    if not 0.05 <= args.val_ratio <= 0.5:
        parser.error("--val-ratio must be between 0.05 and 0.5")
    if not args.copy:
        parser.error("Pass --copy to explicitly preserve original match folders.")
    if args.out.exists() and any(args.out.iterdir()):
        parser.error(f"Output directory must be empty: {args.out}")

    matches = sorted(p for p in args.matches.iterdir() if p.is_dir())
    eligible, skipped = [], []
    for match in matches:
        pairs, missing = match_pairs(match)
        if pairs:
            eligible.append((match, pairs, missing))
        else:
            skipped.append(match.name)
    if len(eligible) < 2:
        parser.error("At least two match folders with images/ and labels/ are required.")

    rng = random.Random(args.seed)
    rng.shuffle(eligible)
    val_count = max(1, min(len(eligible) - 1, round(len(eligible) * args.val_ratio)))
    val_names = {item[0].name for item in eligible[:val_count]}
    totals = {"train": Counter(), "val": Counter()}
    image_totals = Counter()
    missing_total = 0

    for match, pairs, missing in eligible:
        split = "val" if match.name in val_names else "train"
        image_totals[split] += len(pairs)
        missing_total += len(missing)
        for image, label in pairs:
            counts = parse_label(label)
            totals[split].update(counts)
            copy_pair(image, label, args.out, split, match.name)

    args.out.mkdir(parents=True, exist_ok=True)
    (args.out / "classes.txt").write_text("\n".join(CLASSES) + "\n", encoding="utf-8")
    lines = [
        "# Generated dataset split",
        f"seed: {args.seed}",
        f"val_ratio_requested: {args.val_ratio}",
        f"train_matches: {len(eligible) - val_count}",
        f"val_matches: {val_count}",
        f"unlabeled_images_skipped: {missing_total}",
        "",
        "## Matches",
    ]
    for match, pairs, _ in sorted(eligible, key=lambda item: item[0].name):
        lines.append(f"- {match.name}: {'val' if match.name in val_names else 'train'} ({len(pairs)} labeled frames)")
    lines += ["", "## Box counts", ""]
    for split in ("train", "val"):
        lines.append(f"### {split}: {image_totals[split]} images")
        for idx, class_name in enumerate(CLASSES):
            lines.append(f"- {class_name}: {totals[split][idx]}")
    (args.out / "dataset_report.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines))
    if skipped:
        print("Skipped folders without usable pairs:", ", ".join(skipped))
    print(f"\nDataset written to {args.out}")


if __name__ == "__main__":
    main()
