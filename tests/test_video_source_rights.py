"""Unit tests for gameplay source rights manifest validation."""
import importlib.util
from pathlib import Path
import unittest

SCRIPT = Path(__file__).resolve().parents[1] / "tools" / "validate_video_source_rights.py"
SPEC = importlib.util.spec_from_file_location("source_rights", SCRIPT)
module = importlib.util.module_from_spec(SPEC)
assert SPEC and SPEC.loader
SPEC.loader.exec_module(module)

class SourceRightsTests(unittest.TestCase):
    def valid_record(self):
        return {
            "video_url": "https://example.com/gameplay",
            "uploader": "Original uploader",
            "license": "CC-BY-4.0",
            "evidence_url": "https://example.com/license",
            "reviewed_by": "reviewer",
            "reviewed_on": "2026-12-01",
            "attribution": "Gameplay video by Original uploader, CC BY 4.0",
        }

    def test_accepts_complete_cc_by_record(self):
        self.assertEqual(module.validate(self.valid_record(), 1), [])

    def test_rejects_missing_attribution(self):
        record = self.valid_record()
        del record["attribution"]
        self.assertTrue(any("requires attribution" in e for e in module.validate(record, 1)))

    def test_rejects_unapproved_license(self):
        record = self.valid_record()
        record["license"] = "UNKNOWN"
        self.assertTrue(any("not approved" in e for e in module.validate(record, 1)))

    def test_written_permission_requires_evidence_file(self):
        record = self.valid_record()
        record["license"] = "WRITTEN-PERMISSION"
        record.pop("attribution")
        self.assertTrue(any("requires permission_file" in e for e in module.validate(record, 1)))

if __name__ == "__main__":
    unittest.main()
