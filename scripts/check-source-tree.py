#!/usr/bin/env python3
"""Check project-owned source identity and Java/Kotlin/AIDL package directory consistency."""
from pathlib import Path
import os
import re
import sys

ROOT = Path(__file__).resolve().parents[1]
SKIP = {"build", ".gradle", ".cxx", ".git", "opencv", "ncnn"}
SOURCE_TYPES = {".kt", ".java", ".aidl", ".xml", ".kts", ".proto", ".cpp", ".h", ".hpp", ".pro", ".toml"}
OLD_IDENTITY = re.compile(r"smart.?auto.?clicker|klick.?r|buzbuz", re.IGNORECASE)
errors = []
packages = 0

def decoded_byte_arrays(text):
    """Include ASCII strings hidden in ordinary C/C++ hexadecimal byte arrays."""
    return "\n".join(bytes(int(value, 16) for value in re.findall(r"0x([0-9a-fA-F]{2})", sequence))
                     .decode("utf-8", errors="ignore")
                     for sequence in re.findall(r"(?:0x[0-9a-fA-F]{2}\s*,?\s*){4,}", text))

for base in ("app", "core", "feature", "build-logic", "gradle"):
    for folder, dirs, files in os.walk(ROOT / base):
        dirs[:] = [d for d in dirs if d not in SKIP]
        for name in files:
            path = Path(folder) / name
            if path.suffix not in SOURCE_TYPES:
                continue
            text = path.read_text(encoding="utf-8-sig")
            relative = path.relative_to(ROOT)
            # Real upstream download and issue URLs retain the upstream repository's identity.
            without_urls = re.sub(r"https?://[^\s<>\"\)]+", "", text)
            # Preserve the required upstream attribution in the dedicated legal text.
            if relative.as_posix() == "app/src/main/res/values/strings_legal.xml":
                without_urls = without_urls.replace("Smart-AutoClicker", "")
            if OLD_IDENTITY.search(without_urls) or OLD_IDENTITY.search(str(relative)):
                errors.append(f"{relative}: obsolete project identity")
            if OLD_IDENTITY.search(decoded_byte_arrays(text)):
                errors.append(f"{relative}: obsolete project identity in encoded bytes")
            if path.suffix in {".kt", ".java", ".aidl"}:
                match = re.search(r"^package\s+([\w.]+)", text, re.MULTILINE)
                if match:
                    packages += 1
                    package = match.group(1)
                    if not package.startswith("com.xm.zidonghua"):
                        errors.append(f"{relative}: unexpected package {package}")
                    if not str(path.parent).endswith(package.replace(".", "/")):
                        errors.append(f"{relative}: package differs from directory")
if not (ROOT / "app/build.gradle.kts").is_file():
    errors.append("Missing application module :app")
if errors:
    print("\n".join(errors), file=sys.stderr)
    sys.exit(1)
print(f"Source identity OK: {packages} package declarations checked.")
