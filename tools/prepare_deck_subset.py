#!/usr/bin/env python3
"""Create a five-class YOLO subset from an extracted multi-class dataset.

Keeps the original train/valid/test split, copies images, remaps only exact
class-name matches, and writes empty label files for images with no target
class. Review source annotations before treating empty files as true negatives.
"""
from __future__ import annotations

import argparse
import shutil
from collections import Counter
from pathlib import Path
import re
import sys

try:
    import yaml
except ImportError:
    raise SystemExit("Install dependency: python -m pip install pyyaml")

TARGETS = {
    "Giant": {"giant"},
    "Prince": {"prince"},
    "Bomber": {"bomber"},
    "Mega Minion": {"mega minion", "mega_minion", "megaminion"},
    "Lumberjack": {"lumberjack", "lumber jack"},
}
SPLIT_NAMES = ("train", "valid", "val", "test")
IMAGE_EXTS = {".jpg", ".jpeg", ".png", ".webp", ".bmp"}


def norm(value: str) -> str:
    return re.sub(r"[_-]+", " ", str(value).strip().lower())


def read_names(data_yaml: Path) -> list[str]:
    cfg = yaml.safe_load(data_yaml.read_text(encoding="utf-8"))
    names = cfg.get("names")
    if isinstance(names, dict):
        return [str(names[k]) for k in sorted(names, key=lambda x: int(x))]
    if isinstance(names, list):
        return [str(x) for x in names]
    raise ValueError("data.yaml must contain names as a list or numeric-keyed map")


def find_split_dirs(root: Path) -> list[tuple[str, Path, Path]]:
    found = []
    for split in SPLIT_NAMES:
        image_dir = root / "images" / split
        label_split = "valid" if split == "val" and (root / "labels" / "valid").exists() else split
        label_dir = root / "labels" / label_split
        if image_dir.is_dir():
            found.append((split, image_dir, label_dir))
    if not found:
        raise ValueError("No images/{train,valid|val,test} split directories found")
    return found


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--source", type=Path, required=True, help="Extracted YOLO dataset root")
    ap.add_argument("--data-yaml", type=Path, required=True, help="Source data.yaml")
    ap.add_argument("--output", type=Path, required=True, help="Output subset directory")
    args = ap.parse_args()

    source = args.source.resolve()
    output = args.output.resolve()
    if output == source or source in output.parents:
        raise SystemExit("Output must not be the source directory or inside it")
    if output.exists() and any(output.iterdir()):
        raise SystemExit(f"Output directory is not empty: {output}")

    names = read_names(args.data_yaml)
    aliases = {norm(alias): target for target, values in TARGETS.items() for alias in values}
    source_to_target: dict[int, int] = {}
    matched: dict[str, str] = {}
    target_order = list(TARGETS)
    for source_id, source_name in enumerate(names):
        target = aliases.get(norm(source_name))
        if target:
            source_to_target[source_id] = target_order.index(target)
            matched[target] = source_name

    missing = [name for name in target_order if name not in matched]
    if missing:
        print("WARNING: target classes not found in source names: " + ", ".join(missing), file=sys.stderr)
    if not source_to_target:
        raise SystemExit("None of the five target classes matched source data.yaml names")

    counts = Counter()
    image_count = 0
    output.mkdir(parents=True, exist_ok=True)

    for split, image_dir, label_dir in find_split_dirs(source):
        out_images = output / "images" / split
        out_labels = output / "labels" / split
        out_images.mkdir(parents=True, exist_ok=True)
        out_labels.mkdir(parents=True, exist_ok=True)

        for image_path in sorted(p for p in image_dir.rglob("*") if p.is_file() and p.suffix.lower() in IMAGE_EXTS):
            rel = image_path.relative_to(image_dir)
            label_path = (label_dir / rel).with_suffix(".txt")
            kept = []
            if label_path.exists():
                for line_no, line in enumerate(label_path.read_text(encoding="utf-8").splitlines(), 1):
                    parts = line.split()
                    if not parts:
                        continue
                    try:
                        cls = int(parts[0])
                    except ValueError:
                        raise ValueError(f"Invalid class id at {label_path}:{line_no}")
                    if cls < 0 or cls >= len(names):
                        raise ValueError(f"Class id out of range at {label_path}:{line_no}")
                    if cls not in source_to_target:
                        continue
                    if len(parts) != 5:
                        raise ValueError(f"Expected 5 YOLO fields at {label_path}:{line_no}")
                    vals = [float(x) for x in parts[1:]]
                    if not all(0.0 <= x <= 1.0 for x in vals) or vals[2] <= 0 or vals[3] <= 0:
                        raise ValueError(f"Invalid normalized box at {label_path}:{line_no}")
                    new_cls = source_to_target[cls]
                    kept.append(str(new_cls) + " " + " ".join(f"{v:.6f}" for v in vals))
                    counts[(split, target_order[new_cls])] += 1

            shutil.copy2(image_path, out_images / rel)
            out_label = (out_labels / rel).with_suffix(".txt")
            out_label.parent.mkdir(parents=True, exist_ok=True)
            out_label.write_text("\n".join(kept) + ("\n" if kept else ""), encoding="utf-8")
            image_count += 1

    yaml_out = {
        "path": str(output),
        "train": "images/train",
        "val": "images/valid" if (output / "images" / "valid").exists() else "images/val",
        "names": target_order,
    }
    if (output / "images" / "test").exists():
        yaml_out["test"] = "images/test"
    (output / "data.yaml").write_text(yaml.safe_dump(yaml_out, sort_keys=False, allow_unicode=True), encoding="utf-8")

    print(f"Images copied: {image_count}")
    print("Matched source labels:")
    for target in target_order:
        print(f"  {target}: {matched.get(target, 'MISSING')}")
    print("Kept boxes:")
    for split in SPLIT_NAMES:
        vals = [f"{target}={counts[(split, target)]}" for target in target_order]
        if any(counts[(split, target)] for target in target_order):
            print(f"  {split}: " + ", ".join(vals))
    print("NOTE: Empty output labels mean 'no selected class annotation', not necessarily a verified negative.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
