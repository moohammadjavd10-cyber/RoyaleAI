"""Tests for the read-only eight-card dataset QA audit."""
from __future__ import annotations

import importlib.util
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "tools" / "audit_eight_card_dataset.py"
SPEC = importlib.util.spec_from_file_location("audit_eight_card_dataset", SCRIPT)
audit_module = importlib.util.module_from_spec(SPEC)
assert SPEC and SPEC.loader
SPEC.loader.exec_module(audit_module)


class DatasetAuditTests(unittest.TestCase):
    def make_dataset(self, root: Path):
        (root / "classes.txt").write_text("\n".join(audit_module.EXPECTED_CLASSES) + "\n", encoding="utf-8")
        for split in ("train", "val"):
            (root / "images" / split).mkdir(parents=True)
            (root / "labels" / split).mkdir(parents=True)

    def test_accepts_valid_pairs_and_notes_empty_labels(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self.make_dataset(root)
            (root / "images/train/a.jpg").write_bytes(b"train-image")
            (root / "labels/train/a.txt").write_text("0 0.5 0.5 0.2 0.2\n", encoding="utf-8")
            (root / "images/val/b.jpg").write_bytes(b"val-image")
            (root / "labels/val/b.txt").write_text("", encoding="utf-8")
            errors, notes = audit_module.audit(root)
            self.assertEqual(errors, [])
            self.assertTrue(any("empty label" in note for note in notes))

    def test_detects_exact_duplicate_across_splits(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self.make_dataset(root)
            for split, stem in (("train", "a"), ("val", "b")):
                (root / f"images/{split}/{stem}.jpg").write_bytes(b"same-frame")
                (root / f"labels/{split}/{stem}.txt").write_text("0 0.5 0.5 0.2 0.2\n", encoding="utf-8")
            errors, _ = audit_module.audit(root)
            self.assertTrue(any("duplicate crosses train/val" in error for error in errors))

    def test_detects_orphan_label_and_missing_pair(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self.make_dataset(root)
            (root / "images/train/no_label.jpg").write_bytes(b"image")
            (root / "labels/train/orphan.txt").write_text("", encoding="utf-8")
            errors, _ = audit_module.audit(root)
            self.assertTrue(any("no label file" in error for error in errors))
            self.assertTrue(any("orphan label" in error for error in errors))


if __name__ == "__main__":
    unittest.main()
