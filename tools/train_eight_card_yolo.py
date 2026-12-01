#!/usr/bin/env python3
"""Train the ten-class RoyaleAI troop detector and export a LiteRT model.

This trains troop bounding boxes only. Zap, Fireball and Rage are temporal
spell events and must be trained with a separate sequence/event pipeline.
"""
from __future__ import annotations

import argparse
import hashlib
import sys
from pathlib import Path

CLASSES = [
    "ally_giant", "enemy_giant",
    "ally_prince", "enemy_prince",
    "ally_bomber", "enemy_bomber",
    "ally_mega_minion", "enemy_mega_minion",
    "ally_lumberjack", "enemy_lumberjack",
]
EXTS = {".jpg", ".jpeg", ".png", ".webp"}


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def validate_dataset(root: Path) -> None:
    expected = root / "classes.txt"
    if not expected.is_file() or expected.read_text(encoding="utf-8").splitlines() != CLASSES:
        raise SystemExit("classes.txt is missing or does not match the ten-class project contract.")

    seen: dict[str, str] = {}
    for split in ("train", "val"):
        image_dir, label_dir = root / "images" / split, root / "labels" / split
        if not image_dir.is_dir() or not label_dir.is_dir():
            raise SystemExit(f"Missing {image_dir} or {label_dir}")
        images = sorted(p for p in image_dir.iterdir() if p.suffix.lower() in EXTS)
        if not images:
            raise SystemExit(f"No images found in {image_dir}")
        for image in images:
            label = label_dir / f"{image.stem}.txt"
            if not label.is_file():
                raise SystemExit(f"Missing label file: {label}")
            digest = sha256(image)
            if digest in seen:
                raise SystemExit(f"Duplicate image content across dataset: {image} and {seen[digest]}")
            seen[digest] = str(image)
            for line_no, line in enumerate(label.read_text(encoding="utf-8").splitlines(), 1):
                if not line.strip():
                    continue
                parts = line.split()
                if len(parts) != 5:
                    raise SystemExit(f"{label}:{line_no}: expected class cx cy w h")
                try:
                    cls = int(parts[0])
                    box = [float(x) for x in parts[1:]]
                except ValueError:
                    raise SystemExit(f"{label}:{line_no}: invalid numeric value")
                if not 0 <= cls < len(CLASSES):
                    raise SystemExit(f"{label}:{line_no}: class id out of range")
                if not all(0 <= x <= 1 for x in box) or box[2] <= 0 or box[3] <= 0:
                    raise SystemExit(f"{label}:{line_no}: invalid normalized box")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dataset", type=Path, required=True, help="Output folder from build_eight_card_dataset.py")
    parser.add_argument("--base-model", default="yolo11n.pt", help="Ultralytics checkpoint; verify its license before use")
    parser.add_argument("--epochs", type=int, default=100)
    parser.add_argument("--imgsz", type=int, default=512)
    parser.add_argument("--batch", type=int, default=8)
    parser.add_argument("--device", default="0", help="Use cpu for CPU training, or 0 for first CUDA GPU")
    parser.add_argument("--workers", type=int, default=4)
    parser.add_argument("--project", type=Path, default=Path("runs/royaleai"))
    parser.add_argument("--name", default="eight_card_troops")
    parser.add_argument("--no-export", action="store_true", help="Train only; skip LiteRT export")
    args = parser.parse_args()

    if args.epochs < 1 or args.imgsz < 32 or args.batch < 1:
        parser.error("epochs, batch must be positive and imgsz must be >= 32")
    root = args.dataset.resolve()
    validate_dataset(root)

    try:
        import yaml
        from ultralytics import YOLO
    except ImportError as exc:
        raise SystemExit("Install dependencies: python -m pip install 'ultralytics[export-litert]' pyyaml") from exc

    data_yaml = root / "royaleai_eight_card.yaml"
    data = {
        "path": str(root),
        "train": "images/train",
        "val": "images/val",
        "names": {i: name for i, name in enumerate(CLASSES)},
    }
    data_yaml.write_text(yaml.safe_dump(data, sort_keys=False), encoding="utf-8")

    model = YOLO(args.base_model)
    result = model.train(
        data=str(data_yaml), epochs=args.epochs, imgsz=args.imgsz,
        batch=args.batch, device=args.device, workers=args.workers,
        project=str(args.project), name=args.name, pretrained=True,
        seed=42, deterministic=True, patience=25, cache=False,
    )
    best = Path(result.save_dir) / "weights" / "best.pt"
    if not best.is_file():
        raise SystemExit(f"Training completed but best checkpoint was not found: {best}")
    print(f"Best checkpoint: {best}")
    if args.no_export:
        return

    trained = YOLO(str(best))
    exported = trained.export(format="litert", imgsz=args.imgsz, batch=1)
    print(f"LiteRT export: {exported}")
    print("IMPORTANT: inspect exported tensor shapes/layout and run device validation before app integration.")


if __name__ == "__main__":
    main()
