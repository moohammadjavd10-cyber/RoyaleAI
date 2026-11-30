import json
import subprocess
import sys
import tempfile
import unittest
from collections import Counter
from pathlib import Path

from audit_clash_royale_dataset import (match_group, manifest_path, parse_yolo, read_class_names, read_manifest, valid_class_ids_from_names, normalize_labelme_label, labelme_class_counts, validate_labelme_shapes)


class DatasetAuditTests(unittest.TestCase):
    def test_match_group_uses_source_and_episode(self):
        a = Path("uploader_recording/episode_01/frame001.jpg")
        b = Path("uploader_recording/episode_02/frame001.jpg")
        self.assertEqual(match_group(a), "uploader_recording/episode_01")
        self.assertNotEqual(match_group(a), match_group(b))

    def test_match_group_depth_is_configurable(self):
        path = Path("source/episode/frame.jpg")
        self.assertEqual(match_group(path, 1), "source")
        self.assertEqual(match_group(path, 3), "source/episode/frame.jpg")
        with self.assertRaises(ValueError):
            match_group(path, 0)

    def test_manifest_paths_normalize_common_prefixes(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory).resolve()
            self.assertEqual(manifest_path("source/ep/a.jpg", root).as_posix(), "source/ep/a.jpg")
            self.assertEqual(manifest_path("images/part2/source/ep/a.jpg", root).as_posix(),
                             "source/ep/a.jpg")
            self.assertEqual(manifest_path("part2/source/ep/a.jpg", root).as_posix(),
                             "source/ep/a.jpg")
            absolute = root / "source/ep/a.jpg"
            self.assertEqual(manifest_path(str(absolute), root).as_posix(), "source/ep/a.jpg")
            with self.assertRaises(ValueError):
                manifest_path("../outside.jpg", root)
            with self.assertRaises(ValueError):
                manifest_path("images/part2/../../outside.jpg", root)
            external_with_part2 = Path(directory).parent / (Path(directory).name + "-untrusted") / "part2" / "outside.jpg"
            with self.assertRaises(ValueError):
                manifest_path(str(external_with_part2), root)

    def test_manifest_detects_missing_and_returns_paths(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory) / "part2"
            root.mkdir()
            (root / "present.jpg").write_bytes(b"image")
            manifest = Path(directory) / "train.txt"
            manifest.write_text("present.jpg\nmissing.jpg\n", encoding="utf-8")
            entries, missing = read_manifest(manifest, root)
            self.assertEqual(entries, {"present.jpg", "missing.jpg"})
            self.assertEqual(len(missing), 1)

    def test_manifest_rejects_symlink_escape(self):
        with tempfile.TemporaryDirectory() as directory:
            base = Path(directory)
            root = base / "part2"
            root.mkdir()
            outside = base / "outside.jpg"
            outside.write_bytes(b"not part of dataset")
            try:
                (root / "escape.jpg").symlink_to(outside)
            except OSError:
                self.skipTest("symlinks are unavailable on this platform")
            manifest = base / "train.txt"
            manifest.write_text("escape.jpg\n", encoding="utf-8")
            entries, errors = read_manifest(manifest, root)
            self.assertEqual(entries, set())
            self.assertEqual(len(errors), 1)
            self.assertIn("outside", errors[0])

    def test_audit_reports_per_class_group_support(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory) / "part2"
            for group in ("source_a/episode_1", "source_b/episode_2"):
                folder = root / group
                folder.mkdir(parents=True)
                (folder / "frame.jpg").write_bytes(b"fake image")
                (folder / "frame.txt").write_text(
                    "0 0.5 0.5 0.2 0.2\n1 0.5 0.5 0.1 0.1\n",
                    encoding="utf-8")
                (folder / "frame.json").write_text(json.dumps({
                    "imageWidth": 100, "imageHeight": 100,
                    "shapes": [
                        {"label": "giant", "points": [[40, 40], [60, 60]]},
                        {"label": "bomber", "points": [[45, 45], [55, 55]]},
                    ],
                }), encoding="utf-8")
            (root / "ClashRoyale_detection.yaml").write_text(
                "nc: 3\nnames:\n  0: giant\n  1: bomber\n  2: balloon\n",
                encoding="utf-8")
            script = Path(__file__).with_name("audit_clash_royale_dataset.py")
            result = subprocess.run(
                [sys.executable, str(script), str(root)],
                check=True, capture_output=True, text=True)
            report = json.loads(result.stdout)
            support = {item["name"]: item["groups"]
                       for item in report["class_group_support"]}
            self.assertEqual(support, {"giant": 2, "bomber": 2, "balloon": 0})
            self.assertEqual(len(report["group_class_frequency"]), 2)
    def test_class_names_reads_yaml_names(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "ClashRoyale_detection.yaml").write_text(
                "nc: 2\nnames:\n  0: Giant\n  1: Bomber\n", encoding="utf-8")
            self.assertEqual(read_class_names(root), {0: "Giant", 1: "Bomber"})

    def test_labelme_state_suffix_maps_to_base_class(self):
        # Labels verified against the upstream dataset's LabelMe JSON files.
        names = {0: "king-tower", 1: "giant", 2: "pad_0",
                 3: "tower-bar", 4: "text"}
        self.assertEqual(normalize_labelme_label("king-tower1_freeze", names), 0)
        self.assertEqual(normalize_labelme_label("giant0_attack", names), 1)
        self.assertEqual(normalize_labelme_label("tower-bar1", names), 3)
        self.assertEqual(normalize_labelme_label("text", names), 4)
        self.assertEqual(normalize_labelme_label("unknown0", names), None)

    def test_upstream_frame_labelme_classes_match_yolo_class_counts(self):
        # Class IDs and labels are taken from upstream frame
        # OYASSU_20210528_episodes/1/00000.
        names = {0: "king-tower", 1: "queen-tower",
                 5: "tower-bar", 11: "text"}
        labels = [
            "tower-bar1", "tower-bar1", "text",
            "king-tower1_freeze", "queen-tower1", "queen-tower1",
            "queen-tower0", "queen-tower0", "king-tower0_freeze",
        ]
        shapes = [{"label": label} for label in labels]
        json_counts, unknown = labelme_class_counts(shapes, names)
        yolo_counts = Counter({0: 2, 1: 4, 5: 2, 11: 1})
        self.assertEqual(unknown, [])
        self.assertEqual(json_counts, yolo_counts)

    def test_labelme_class_counts_reports_unknown_and_malformed_shapes(self):
        names = {0: "giant", 1: "bomber"}
        counts, unknown = labelme_class_counts(
            [{"label": "giant0_attack"}, {"label": "not-a-class"}, None,
             {"label": ""}], names)
        self.assertEqual(counts, {0: 1})
        self.assertEqual(len(unknown), 3)
        self.assertIn("unknown label", unknown[0])
        self.assertIn("expected object", unknown[1])
        self.assertIn("invalid label", unknown[2])

    def test_labelme_geometry_checks_bounds_and_point_format(self):
        shapes = [
            {"label": "giant", "points": [[1, 2], [8, 9]]},
            {"label": "bomber", "points": [[-1, 2], [8, 9]]},
            {"label": "bomber", "points": [[1, 2], ["bad", 9]]},
            {"label": "bomber", "points": [[float("nan"), 3], [8, 9]]},
            {"label": "bomber", "points": [[1, 2], [float("inf"), 9]]},
            {"label": "bomber", "points": []},
        ]
        problems = validate_labelme_shapes(shapes, 10, 10)
        self.assertEqual(len(problems), 5)
        self.assertIn("outside declared image bounds", problems[0])
        self.assertIn("coordinates must be finite numbers", problems[1])
        self.assertIn("coordinates must be finite numbers", problems[2])
        self.assertIn("at least two points", problems[3])

    def test_padding_names_are_not_valid_detection_classes(self):
        self.assertEqual(valid_class_ids_from_names({0: "giant", 1: "pad_0", 2: "bomber"}), {0, 2})

    def test_yolo_checks_unknown_ids_and_box_bounds(self):
        with tempfile.TemporaryDirectory() as directory:
            label = Path(directory) / "frame.txt"
            label.write_text("0 0.5 0.5 0.2 0.2\n9 0.05 0.5 0.4 0.2\n",
                             encoding="utf-8")
            counts = Counter()
            errors = []
            rows = parse_yolo(label, counts, errors, {0})
            self.assertEqual(rows, 2)
            self.assertEqual(counts, {0: 1, 9: 1})
            self.assertTrue(any("unknown or padding class id 9" in error for error in errors))
            self.assertTrue(any("outside image bounds" in error for error in errors))


if __name__ == "__main__":
    unittest.main()
