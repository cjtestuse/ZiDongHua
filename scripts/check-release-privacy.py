#!/usr/bin/env python3
"""Fail closed if a release embeds private paths/secrets or requests internet access.

Only member names and finding categories are printed; matched private data is not printed.
This checks build artifacts, not the correctness of runtime data flows.
"""
import argparse
import hashlib
import json
from pathlib import Path
import sys
import zipfile
from privacy_checks import privacy_patterns, scan_archive_members


def verify_bundled_models(package, manifest: dict) -> list[dict]:
    findings = []
    expected = {"assets/" + row["path"] for row in manifest["files"]}
    actual = {name for name in package.namelist() if name.startswith("assets/models/") and not name.endswith("/")}
    if actual != expected:
        findings.append({"category": "bundled_model_inventory_mismatch"})
    for row in manifest["files"]:
        name = "assets/" + row["path"]
        try:
            data = package.read(name)
        except KeyError:
            findings.append({"category": "bundled_model_missing"})
            continue
        if hashlib.sha256(data).hexdigest() != row["sha256"] or len(data) != row["bytes"]:
            findings.append({"category": "bundled_model_checksum_mismatch"})
    return findings


def scan_archive(archive: Path, model_manifest: dict | None = None) -> list[dict]:
    with zipfile.ZipFile(archive) as package:
        findings = scan_archive_members(package, privacy_patterns(), offline_apk=True)
        if model_manifest is not None:
            findings.extend(verify_bundled_models(package, model_manifest))
        return findings


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    args = parser.parse_args()
    inventory = Path(__file__).resolve().parents[1] / "documentation/third-party/bundled-models.json"
    if not inventory.is_file():
        print(json.dumps({"passed": False, "findings": [{"category": "model_inventory_missing"}]}))
        return 1
    findings = scan_archive(args.apk, json.loads(inventory.read_text()))
    print(json.dumps({"passed": not findings, "findings": findings}, ensure_ascii=False, indent=2))
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main())
