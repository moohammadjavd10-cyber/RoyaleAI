import importlib.util
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "tools" / "report_eight_card_class_coverage.py"
SPEC = importlib.util.spec_from_file_location("class_coverage", SCRIPT)
module = importlib.util.module_from_spec(SPEC)
assert SPEC and SPEC.loader
SPEC.loader.exec_module(module)

class ClassCoverageTests(unittest.TestCase):
    def test_counts_train_and_validation_independently(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for split in ("train", "val"):
                (root / "labels" / split).mkdir(parents=True)
            (root / "labels/train/a.txt").write_text("0 0.5 0.5 0.2 0.2\n0 0.4 0.4 0.1 0.1\n")
            (root / "labels/val/b.txt").write_text("1 0.5 0.5 0.2 0.2\n")
            counts = module.coverage(root)
            self.assertEqual(counts["train"][0], 2)
            self.assertEqual(counts["val"][1], 1)
            self.assertEqual(counts["val"][0], 0)

    def test_rejects_invalid_class_id(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for split in ("train", "val"):
                (root / "labels" / split).mkdir(parents=True)
            (root / "labels/train/a.txt").write_text("10 0.5 0.5 0.2 0.2\n")
            with self.assertRaises(ValueError):
                module.coverage(root)

if __name__ == "__main__":
    unittest.main()
