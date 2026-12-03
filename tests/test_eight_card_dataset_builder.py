"""Unit tests for the eight-card dataset builder (Python standard library)."""
from __future__ import annotations

import importlib.util
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "tools" / "build_eight_card_dataset.py"
SPEC = importlib.util.spec_from_file_location("build_eight_card_dataset", SCRIPT)
builder = importlib.util.module_from_spec(SPEC)
assert SPEC and SPEC.loader
SPEC.loader.exec_module(builder)


class DatasetBuilderTests(unittest.TestCase):
    def test_valid_yolo_label_counts_class(self):
        with tempfile.TemporaryDirectory() as tmp:
            label = Path(tmp) / "frame.txt"
            label.write_text("0 0.5 0.5 0.2 0.3\n9 0.4 0.4 0.1 0.1\n", encoding="utf-8")
            counts = builder.parse_label(label)
            self.assertEqual(counts[0], 1)
            self.assertEqual(counts[9], 1)

    def test_rejects_class_out_of_range(self):
        with tempfile.TemporaryDirectory() as tmp:
            label = Path(tmp) / "bad.txt"
            label.write_text("10 0.5 0.5 0.2 0.3\n", encoding="utf-8")
            with self.assertRaises(ValueError):
                builder.parse_label(label)

    def test_rejects_invalid_box(self):
        with tempfile.TemporaryDirectory() as tmp:
            label = Path(tmp) / "bad.txt"
            label.write_text("0 0.5 0.5 0 0.3\n", encoding="utf-8")
            with self.assertRaises(ValueError):
                builder.parse_label(label)

    def test_only_matching_image_label_pairs_are_selected(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / "match"
            (root / "images").mkdir(parents=True)
            (root / "labels").mkdir()
            (root / "images" / "a.jpg").write_bytes(b"image-a")
            (root / "images" / "b.jpg").write_bytes(b"image-b")
            (root / "labels" / "a.txt").write_text("", encoding="utf-8")
            pairs, missing = builder.match_pairs(root)
            self.assertEqual([p[0].name for p in pairs], ["a.jpg"])
            self.assertEqual([p.name for p in missing], ["b.jpg"])

    def test_copy_namespaces_same_filename_by_match(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            image = root / "frame.jpg"
            label = root / "frame.txt"
            image.write_bytes(b"image")
            label.write_text("", encoding="utf-8")
            out = root / "out"
            builder.copy_pair(image, label, out, "train", "match_abc")
            self.assertTrue((out / "images" / "train" / "match_abc__frame.jpg").is_file())
            self.assertTrue((out / "labels" / "train" / "match_abc__frame.txt").is_file())


if __name__ == "__main__":
    unittest.main()
