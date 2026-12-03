import importlib.util
import json
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "tools" / "prepare_eight_card_match.py"
SPEC = importlib.util.spec_from_file_location("prepare_match", SCRIPT)
module = importlib.util.module_from_spec(SPEC)
assert SPEC and SPEC.loader
SPEC.loader.exec_module(module)

class PrepareMatchTests(unittest.TestCase):
    def test_copies_frames_without_creating_blank_labels(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            capture = root / "capture"
            (capture / "images").mkdir(parents=True)
            (capture / "images" / "f001.jpg").write_bytes(b"frame")
            (capture / "frames.jsonl").write_text(json.dumps({
                "match_id": "match_01", "image": "images/f001.jpg"
            }) + "\n")
            target = module.prepare(capture, root / "matches")
            self.assertTrue((target / "images/f001.jpg").is_file())
            self.assertTrue((target / "labels").is_dir())
            self.assertEqual(list((target / "labels").iterdir()), [])

    def test_rejects_path_traversal(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            capture = root / "capture"
            (capture / "images").mkdir(parents=True)
            (capture / "frames.jsonl").write_text(json.dumps({
                "match_id": "bad", "image": "../outside.jpg"
            }) + "\n")
            with self.assertRaises(ValueError):
                module.prepare(capture, root / "matches")

    def test_refuses_existing_target(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            capture = root / "capture"
            (capture / "images").mkdir(parents=True)
            (capture / "images/f.jpg").write_bytes(b"x")
            (capture / "frames.jsonl").write_text(json.dumps({
                "match_id": "m1", "image": "images/f.jpg"
            }) + "\n")
            matches = root / "matches"
            (matches / "m1").mkdir(parents=True)
            with self.assertRaises(FileExistsError):
                module.prepare(capture, matches)

if __name__ == "__main__":
    unittest.main()
