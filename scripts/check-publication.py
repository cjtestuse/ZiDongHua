#!/usr/bin/env python3
"""Check the minimal public snapshot and its anonymous maintenance commits. Never print private values."""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
ROOT_FILES = {"README.md", "LICENSE", "UPSTREAM.md", "THIRD_PARTY_NOTICES.md", "CHANGELOG.md", "SECURITY.md", ".gitignore", ".gitattributes", "gradlew", "gradlew.bat", "build.gradle.kts", "settings.gradle.kts", "gradle.properties"}
ROOT_DIRS = {"app", "core", "feature", "build-logic", "gradle", "cmake"}
SCRIPTS = {"check-source-tree.py", "check-source-privacy.py", "check-release-privacy.py", "privacy_checks.py", "test_source_privacy.py", "test_release_privacy.py", "summarize-diagnostics.py", "test_summarize_diagnostics.py", "check-publication.py"}
FORBIDDEN_PARTS = {"build", ".gradle", ".cxx", ".idea", ".vscode", "error_logs", "error_pics", "models-ocr", "captures", "__pycache__"}
FORBIDDEN_SUFFIXES = {".apk", ".aab", ".aar", ".so", ".dex", ".class", ".jks", ".keystore", ".p12", ".pfx", ".pem", ".key", ".p8", ".log", ".db", ".sqlite", ".sqlite3", ".hprof", ".jfr", ".dmp", ".heapdump"}

def git(*args):
    return subprocess.check_output(["git", *args], cwd=ROOT)


def main():
    names = sorted(set(os.fsdecode(n) for n in git("ls-files", "--cached", "--others", "--exclude-standard", "-z").split(b"\0") if n))
    errors = []
    for index, name in enumerate(names, 1):
        p = Path(name)
        allowed = name in ROOT_FILES or p.parts[0] in ROOT_DIRS or name.startswith("documentation/third-party/") or name == "documentation/building.md" or (len(p.parts) == 2 and p.parts[0] == "scripts" and p.name in SCRIPTS) or name == ".github/workflows/ci.yml"
        if not allowed or set(p.parts) & FORBIDDEN_PARTS or p.suffix.lower() in FORBIDDEN_SUFFIXES or p.name in {"local.properties", "keystore.properties", "signing.properties", "google-services.json"} or p.name.startswith(".env"):
            errors.append({"file_index": index, "reason": "outside_public_source_scope"})
        elif (ROOT / p).is_symlink():
            errors.append({"file_index": index, "reason": "symlink_not_allowed"})
        elif not (ROOT / p).is_file():
            errors.append({"file_index": index, "reason": "missing_file"})
    for name in ROOT_FILES | {"documentation/building.md", "scripts/check-source-privacy.py", "documentation/third-party/runtime-components.json"}:
        if name not in names:
            errors.append({"required_file": name, "reason": "missing_required_file"})
    reviewed = json.loads((ROOT / "documentation/third-party/source-binaries.json").read_text())
    reviewed_by_path = {row["path"]: row for row in reviewed["files"]}
    binary_names = set()
    for index, name in enumerate(names, 1):
        p = ROOT / name
        if not p.is_file() or p.is_symlink():
            continue
        data = p.read_bytes()
        try:
            binary = "\0" in data.decode("utf-8")
        except UnicodeError:
            binary = True
        if binary:
            binary_names.add(name)
            row = reviewed_by_path.get(name)
            if row is None or row["sha256"] != hashlib.sha256(data).hexdigest() or row["bytes"] != len(data):
                errors.append({"file_index": index, "reason": "binary_requires_privacy_and_license_review"})
    if binary_names != set(reviewed_by_path):
        errors.append({"reason": "reviewed_binary_inventory_mismatch"})
    manifest = json.loads((ROOT / "documentation/third-party/bundled-models.json").read_text())
    model_root = ROOT / "core/smart/detection-models/src/main/assets"
    actual_models = {str(p.relative_to(model_root)) for p in model_root.rglob("*") if p.is_file()}
    if actual_models != {r["path"] for r in manifest["files"]}:
        errors.append({"reason": "model_inventory_mismatch"})
    for row in manifest["files"]:
        p = model_root / row["path"]
        if not p.is_file() or hashlib.sha256(p.read_bytes()).hexdigest() != row["sha256"]:
            errors.append({"reason": "bundled_model_checksum_mismatch"})
    # The remote's original LICENSE-only commit is preserved; its identity was reviewed.
    initial = "8d80c4c41fbe17de2f65b0235f9767a2940e0016"
    commits = git("log", "--all", "--format=%H%x00%an%x00%ae%x00%cn%x00%ce%x00%B%x1e").decode().split("\x1e")
    checked = 0
    for record in commits:
        parts = record.strip().split("\0", 5)
        if len(parts) != 6:
            continue
        sha, author, email, committer, committer_email, message = parts
        checked += 1
        if sha == initial:
            safe = email.endswith("@users.noreply.github.com") and committer == "GitHub" and committer_email.endswith("@github.com")
        else:
            safe = author == committer == "Anonymous" and email == committer_email == "anonymous@local.invalid"
        if not safe:
            errors.append({"commit_index": checked, "reason": "unapproved_commit_identity"})
        if sha != initial and b"\ngpgsig " in git("cat-file", "-p", sha).split(b"\n\n", 1)[0]:
            errors.append({"commit_index": checked, "reason": "public_commit_signature_requires_review"})
        if any(marker in message.lower() for marker in ["co-authored-by:", "signed-off-by:"]):
            errors.append({"commit_index": checked, "reason": "identity_trailer_requires_review"})
    for tag in git("for-each-ref", "--format=%(objectname)", "refs/tags").decode().splitlines():
        if git("cat-file", "-t", tag).strip() != b"tag":
            continue
        content = git("cat-file", "-p", tag).decode()
        tagger = next((line for line in content.splitlines() if line.startswith("tagger ")), "")
        if not tagger.startswith("tagger Anonymous <anonymous@local.invalid> ") or "BEGIN PGP SIGNATURE" in content:
            errors.append({"reason": "public_tag_identity_requires_review"})
    print(json.dumps({"passed": not errors, "files": len(names), "commits": checked, "findings": errors}, indent=2))
    return 1 if errors else 0

if __name__ == "__main__":
    sys.exit(main())
