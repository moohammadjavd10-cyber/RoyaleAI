"""CLI regression tests for eight-card dataset and spell-event validation."""
from __future__ import annotations

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
VALIDATOR = ROOT / "tools" / "validate_eight_card_dataset.py"
CLASSES = [
    "ally_giant", "enemy_giant", "ally_prince", "enemy_prince",
    "ally_bomber", "enemy_bomber", "ally_mega_minion",
    "enemy_mega_minion", "ally_lumberjack", "enemy_lumberjack",
]


class EightCardValidatorTests(unittest.TestCase):
    def run_validator(self, root: Path):
        return subprocess.run(
            [sys.executable, str(VALIDATOR), str(root)],
            text=True, capture_output=True, check=False,
        )

    def make_root(self, root: Path):
        (root / "classes.txt").write_text("\n".join(CLASSES) + "\n", encoding="utf-8")
        (root / "labels").mkdir()

    def test_accepts_valid_spell_event(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self.make_root(root)
            event = {
                "match_id": "m1", "clip_id": "c1", "frame_index": 10,
                "timestamp_ms": 400, "event": "spell_cast", "card": "zap",
                "actor": "enemy", "target_region": [0.1, 0.2, 0.4, 0.5],
                "effect_end_frame": 14,
            }
            (root / "spell-events.jsonl").write_text(json.dumps(event) + "\n", encoding="utf-8")
            result = self.run_validator(root)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_invalid_frame_index_with_effect_end_does_not_crash(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self.make_root(root)
            event = {
                "match_id": "m1", "clip_id": "c1", "frame_index": "ten",
                "timestamp_ms": 400, "event": "spell_cast", "card": "rage",
                "actor": "ally", "effect_end_frame": 14,
            }
            (root / "spell-events.jsonl").write_text(json.dumps(event) + "\n", encoding="utf-8")
            result = self.run_validator(root)
            self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
            self.assertIn("frame_index must be a non-negative integer", result.stdout)

    def test_rejects_boolean_box_coordinates(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self.make_root(root)
            event = {
                "match_id": "m1", "clip_id": "c1", "frame_index": 1,
                "timestamp_ms": 40, "event": "spell_cast", "card": "fireball",
                "actor": "unknown", "impact_region": [False, 0.1, 0.5, 0.6],
            }
            (root / "spell-events.jsonl").write_text(json.dumps(event) + "\n", encoding="utf-8")
            result = self.run_validator(root)
            self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
            self.assertIn("coordinates must be finite numbers", result.stdout)


if __name__ == "__main__":
    unittest.main()
