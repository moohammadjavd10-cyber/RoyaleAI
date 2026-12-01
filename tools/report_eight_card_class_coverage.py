#!/usr/bin/env python3
"""Report per-class box coverage in train/val; optionally fail on sparse classes."""
from __future__ import annotations
import argparse
from collections import Counter
from pathlib import Path

CLASSES = [
    "ally_giant", "enemy_giant", "ally_prince", "enemy_prince",
    "ally_bomber", "enemy_bomber", "ally_mega_minion",
    "enemy_mega_minion", "ally_lumberjack", "enemy_lumberjack",
]

def coverage(root: Path):
    result = {split: Counter() for split in ("train", "val")}
    for split in result:
        folder = root / "labels" / split
        if not folder.is_dir():
            raise FileNotFoundError(f"missing label directory: {folder}")
        for path in sorted(folder.glob("*.txt")):
            for line_no, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
                if not line.strip():
                    continue
                parts = line.split()
                if len(parts) != 5:
                    raise ValueError(f"{path}:{line_no}: expected five YOLO fields")
                try:
                    class_id = int(parts[0])
                except ValueError as exc:
                    raise ValueError(f"{path}:{line_no}: invalid class id") from exc
                if not 0 <= class_id < len(CLASSES):
                    raise ValueError(f"{path}:{line_no}: class id outside 0..9")
                result[split][class_id] += 1
    return result

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", type=Path)
    parser.add_argument("--min-train", type=int, default=1, help="minimum boxes per class in train")
    parser.add_argument("--min-val", type=int, default=1, help="minimum boxes per class in val")
    parser.add_argument("--strict", action="store_true", help="exit non-zero when any class is below threshold")
    args = parser.parse_args()
    if args.min_train < 0 or args.min_val < 0:
        parser.error("minimum counts cannot be negative")
    counts = coverage(args.root)
    print(f"{'class':22} {'train':>10} {'val':>10}")
    print("-" * 44)
    sparse = []
    for idx, name in enumerate(CLASSES):
        train, val = counts["train"][idx], counts["val"][idx]
        print(f"{name:22} {train:10d} {val:10d}")
        if train < args.min_train or val < args.min_val:
            sparse.append(name)
    if sparse:
        print("\nUNDER-REPRESENTED:", ", ".join(sparse))
        return 1 if args.strict else 0
    print("\nAll classes meet the requested minimums.")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
