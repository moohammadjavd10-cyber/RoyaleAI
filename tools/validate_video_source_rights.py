#!/usr/bin/env python3
"""Validate YouTube/gameplay source rights before media enters the RoyaleAI dataset.

This tool does not download videos or determine copyright status automatically.
A source is eligible only when a human has recorded verifiable permission evidence.
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from urllib.parse import urlparse

APPROVED_LICENSES = {"CC0-1.0", "CC-BY-4.0", "CC-BY-3.0", "CC-BY-2.0", "PUBLIC-DOMAIN", "WRITTEN-PERMISSION"}
REQUIRED = ("video_url", "uploader", "license", "evidence_url", "reviewed_by", "reviewed_on")


def is_http_url(value: object) -> bool:
    if not isinstance(value, str):
        return False
    parsed = urlparse(value)
    return parsed.scheme in {"http", "https"} and bool(parsed.netloc)


def validate(record: object, index: int) -> list[str]:
    prefix = f"record[{index}]"
    errors: list[str] = []
    if not isinstance(record, dict):
        return [f"{prefix}: expected a JSON object"]
    for key in REQUIRED:
        if not isinstance(record.get(key), str) or not record[key].strip():
            errors.append(f"{prefix}: missing required field '{key}'")
    if record.get("video_url") and not is_http_url(record["video_url"]):
        errors.append(f"{prefix}: video_url must be an http(s) URL")
    if record.get("evidence_url") and not is_http_url(record["evidence_url"]):
        errors.append(f"{prefix}: evidence_url must be an http(s) URL")
    license_name = record.get("license")
    if license_name not in APPROVED_LICENSES:
        errors.append(f"{prefix}: license '{license_name}' is not approved; do not ingest this video")
    if license_name == "WRITTEN-PERMISSION":
        permission = record.get("permission_file")
        if not isinstance(permission, str) or not permission.strip():
            errors.append(f"{prefix}: WRITTEN-PERMISSION requires permission_file")
    if license_name in {"CC-BY-2.0", "CC-BY-3.0", "CC-BY-4.0"}:
        if not isinstance(record.get("attribution"), str) or not record["attribution"].strip():
            errors.append(f"{prefix}: Creative Commons BY requires attribution text")
    if record.get("reviewed_on") and not isinstance(record["reviewed_on"], str):
        errors.append(f"{prefix}: reviewed_on must be YYYY-MM-DD text")
    return errors


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path, help="JSON file containing a list of reviewed source records")
    args = parser.parse_args()
    try:
        data = json.loads(args.manifest.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        print(f"Cannot read manifest: {exc}", file=sys.stderr)
        return 2
    if not isinstance(data, list) or not data:
        print("Manifest must be a non-empty JSON array.", file=sys.stderr)
        return 2
    errors = [message for i, item in enumerate(data, 1) for message in validate(item, i)]
    if errors:
        print("NOT APPROVED FOR DATASET INGESTION")
        for error in errors:
            print(f"- {error}")
        return 1
    print(f"PASS: {len(data)} source record(s) have the required rights-review fields.")
    print("Human verification is still required; this script does not authenticate evidence.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
