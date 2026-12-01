#!/usr/bin/env python3
"""Prepare an extracted capture as one annotatable match folder (copy-only).

Input is the output folder from extract_eight_card_frames.py. Copies images and
frames.jsonl into matches/<match-id>/ and creates an empty labels directory.
It intentionally creates no label files: every frame must be reviewed.
"""
from __future__ import annotations
import argparse
import json
import re
import shutil
from pathlib import Path

EXTS = {".jpg", ".jpeg", ".png", ".webp"}

def prepare(capture: Path, matches_root: Path, match_id: str | None = None) -> Path:
    manifest = capture / "frames.jsonl"
    source_images = capture / "images"
    if not manifest.is_file() or not source_images.is_dir():
        raise FileNotFoundError("capture must contain frames.jsonl and images/")
    records = []
    for line_no, line in enumerate(manifest.read_text(encoding="utf-8").splitlines(), 1):
        if not line.strip():
            continue
        try:
            record = json.loads(line)
        except json.JSONDecodeError as exc:
            raise ValueError(f"{manifest}:{line_no}: invalid JSON") from exc
        if not isinstance(record, dict) or not isinstance(record.get("image"), str):
            raise ValueError(f"{manifest}:{line_no}: expected object with image path")
        rel = Path(record["image"])
        if rel.is_absolute() or ".." in rel.parts:
            raise ValueError(f"{manifest}:{line_no}: unsafe image path")
        image = capture / rel
        if not image.is_file() or image.suffix.lower() not in EXTS:
            raise ValueError(f"{manifest}:{line_no}: missing/unsupported image {rel}")
        records.append((record, image))
    if not records:
        raise ValueError("capture manifest contains no frames")
    chosen = match_id or str(records[0][0].get("match_id") or capture.name)
    if not re.fullmatch(r"[A-Za-z0-9_-]+", chosen):
        raise ValueError("match id may contain only letters, digits, '_' and '-'")
    target = matches_root / chosen
    if target.exists():
        raise FileExistsError(f"target already exists; refusing to overwrite: {target}")
    (target / "images").mkdir(parents=True)
    (target / "labels").mkdir()
    try:
        for record, image in records:
            dest = target / "images" / image.name
            if dest.exists():
                raise FileExistsError(f"duplicate frame filename: {dest.name}")
            shutil.copy2(image, dest)
        shutil.copy2(manifest, target / "frames.jsonl")
        summary = {
            "match_id": chosen,
            "frames_imported": len(records),
            "labels_created": False,
            "annotation_status": "unreviewed",
            "source_capture": str(capture.resolve()),
        }
        (target / "intake-summary.json").write_text(
            json.dumps(summary, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
        )
    except Exception:
        shutil.rmtree(target, ignore_errors=True)
        raise
    return target

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("capture", type=Path, help="extractor output directory")
    parser.add_argument("--matches", type=Path, required=True, help="matches root")
    parser.add_argument("--match-id")
    args = parser.parse_args()
    result = prepare(args.capture, args.matches, args.match_id)
    print(f"Prepared {result}; review every frame with the annotator before building the dataset.")

if __name__ == "__main__":
    main()
