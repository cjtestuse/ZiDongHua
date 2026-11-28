#!/usr/bin/env python3
"""Check every source line and optionally all Git objects for local identity and secrets.

Print only relative locations and finding categories, never matching private content.
Generated build directories are not publishable source; use check-release-privacy.py for APKs.
"""
import argparse
import json
import os
from pathlib import Path
import subprocess
import sys
import zipfile
from privacy_checks import privacy_patterns, categories, png_private_metadata, image_private_metadata, scan_archive_members


ROOT = Path(__file__).resolve().parents[1]


def upstream_prebuilt(path):
    return path.startswith("core/smart/detection/src/debug/opencv/") and path.endswith(".so")


def private_input_path(path):
    # User-supplied logs/screenshots are never redistributable source.
    return Path(path).parts[0] in {"error_logs", "error_pics"}


def source_files():
    result = subprocess.run(
        ["git", "ls-files", "--cached", "--others", "--exclude-standard", "-z"],
        cwd=ROOT, capture_output=True, check=True,
    )
    return sorted(set(os.fsdecode(p) for p in result.stdout.split(b"\0") if p))


def scan_source(patterns):
    findings = []
    stats = {"files": 0, "text_files": 0, "text_lines": 0, "binary_files": 0}
    for relative in source_files():
        path = ROOT / relative
        if not path.is_file() and not path.is_symlink():
            continue
        stats["files"] += 1
        if private_input_path(relative):
            findings.append({"file_index": stats["files"], "category": "private_device_input"})
        # Check a symlink itself without following it into private files outside the repository.
        data = os.fsencode(os.readlink(path)) if path.is_symlink() else path.read_bytes()
        if image_private_metadata(data):
            findings.append({"path": relative, "category": "image_metadata"})
        filename_categories = categories(os.fsencode(relative), patterns)
        if filename_categories:
            findings.append({"file_index": stats["files"], "categories": filename_categories, "location": "filename"})
        if path.suffix.lower() in {".jks", ".keystore", ".p12", ".pfx"}:
            findings.append({"path": relative, "category": "signing_file"})
        try:
            text = data.decode("utf-8")
            if "\0" in text:
                raise UnicodeError()
        except UnicodeError:
            stats["binary_files"] += 1
            found = categories(data, patterns, public_prebuilt=upstream_prebuilt(relative))
            if found:
                findings.append({"path": relative, "categories": found, "location": "binary"})
            if data.startswith(b"PK\x03\x04"):
                try:
                    with zipfile.ZipFile(path) as archive:
                        findings.extend({"path": relative, **item} for item in scan_archive_members(archive, patterns))
                except zipfile.BadZipFile:
                    findings.append({"path": relative, "category": "invalid_source_archive"})
            continue
        stats["text_files"] += 1
        for number, line in enumerate(text.splitlines(), 1):
            stats["text_lines"] += 1
            found = categories(line.encode(), patterns)
            if found:
                findings.append({"path": relative, "line": number, "categories": found})
    return stats, findings


def scan_history(patterns):
    names = subprocess.check_output(["git", "rev-list", "--objects", "--all", "--reflog"], cwd=ROOT)
    public_prebuilts = set()
    for line in names.splitlines():
        oid, separator, path = line.partition(b" ")
        if separator and upstream_prebuilt(os.fsdecode(path)):
            public_prebuilts.add(oid)
    inventory = subprocess.check_output(
        ["git", "cat-file", "--batch-all-objects", "--batch-check=%(objectname)"], cwd=ROOT,
    ).splitlines()
    process = subprocess.Popen(["git", "cat-file", "--batch"], cwd=ROOT, stdin=subprocess.PIPE, stdout=subprocess.PIPE)
    findings = []
    try:
        for oid in inventory:
            process.stdin.write(oid + b"\n")
            process.stdin.flush()
            header = process.stdout.readline().split()
            size = int(header[2])
            data = process.stdout.read(size)
            if len(data) != size or process.stdout.read(1) != b"\n":
                raise RuntimeError("Incomplete Git object stream")
            found = categories(data, patterns, public_prebuilt=oid in public_prebuilts)
            if found:
                findings.append({"object": oid.decode(), "type": header[1].decode(), "categories": found})
    finally:
        process.stdin.close()
        process.stdout.close()
        code = process.wait()
        if code:
            raise RuntimeError("Git object scan failed")
    return {"objects": len(inventory)}, findings


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--include-history", action="store_true", help="Also scan reachable and unreachable Git objects")
    args = parser.parse_args()
    patterns = privacy_patterns()
    stats, findings = scan_source(patterns)
    result = {"source": stats, "findings": findings}
    if args.include_history:
        result["git"], historic = scan_history(patterns)
        result["findings"].extend(historic)
    result["passed"] = not result["findings"]
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return 0 if result["passed"] else 1


if __name__ == "__main__":
    sys.exit(main())
