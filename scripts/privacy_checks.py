"""Shared, local-only privacy checks. Never return matched private values."""
import getpass
import io
import os
from pathlib import Path
import re
import zipfile

SIGNING_SUFFIXES = {".jks", ".keystore", ".p12", ".pfx"}


def privacy_patterns():
    names = {Path.home().name, getpass.getuser()}
    try:
        import pwd
        names.add(pwd.getpwuid(os.getuid()).pw_gecos.split(",")[0])
    except (ImportError, KeyError):
        pass
    patterns = [
        ("private_key", re.compile(rb"-----BEGIN (?:[A-Z0-9]+ )*PRIVATE KEY(?: BLOCK)?-----")),
        ("access_token", re.compile(rb"gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{50,}|AKIA[A-Z0-9]{16}|glpat-[A-Za-z0-9_-]{20,}|xox[baprs]-[A-Za-z0-9-]{20,}|AIza[A-Za-z0-9_-]{35}")),
        ("absolute_home_path", re.compile(rb"(?:/Users/|/home/)[A-Za-z0-9._ -]+/|[A-Za-z]:[\\/]+Users[\\/]+[A-Za-z0-9._ -]+[\\/]")),
    ]
    for name in names:
        if len(name) < 4 or name.casefold() in {"anonymous", "runner", "user", "root", "admin", "developer"}:
            continue
        for encoding in ("utf-8", "utf-16le", "utf-16be"):
            patterns.append(("local_identity", re.compile(re.escape(name.encode(encoding)), re.IGNORECASE)))
    return patterns


def categories(data, patterns, public_prebuilt=False):
    # Android resource pools and some documents store ASCII secrets in UTF-16.
    # Scan a NUL-free view as well, without printing or saving its contents.
    views = (data, data.replace(b"\0", b"")) if b"\0" in data else (data,)
    return sorted({category for category, pattern in patterns if
                   not (public_prebuilt and category == "absolute_home_path") and
                   any(pattern.search(view) for view in views)})


def png_private_metadata(data):
    if not data.startswith(b"\x89PNG\r\n\x1a\n"):
        return False
    offset = 8
    while offset + 12 <= len(data):
        size = int.from_bytes(data[offset:offset + 4], "big")
        end = offset + 12 + size
        if end > len(data):
            break
        if data[offset + 4:offset + 8] in {b"eXIf", b"tEXt", b"iTXt", b"zTXt"}:
            return True
        offset = end
    return False


def image_private_metadata(data):
    if png_private_metadata(data):
        return True
    if data.startswith(b"\xff\xd8"):
        return b"Exif\0\0" in data or b"http://ns.adobe.com/xap/1.0/\0" in data
    if data.startswith(b"RIFF") and data[8:12] == b"WEBP":
        offset = 12
        while offset + 8 <= len(data):
            kind = data[offset:offset + 4]
            size = int.from_bytes(data[offset + 4:offset + 8], "little")
            if kind in {b"EXIF", b"XMP "}:
                return True
            offset += 8 + size + size % 2
    return False


def scan_archive_members(package, patterns, *, offline_apk=False, prefix="", depth=0, _budget=None):
    findings = []
    if _budget is None:
        _budget = [512 * 1024 * 1024]
    members = package.infolist()
    if len(members) > 8192 or sum(m.file_size for m in members) > 512 * 1024 * 1024:
        return [{"member": prefix or "<archive>", "category": "archive_scan_limit"}]
    for member in members:
        if member.is_dir():
            continue
        name = prefix + member.filename
        if categories(name.encode("utf-8"), patterns):
            findings.append({"member": "<redacted-member-name>", "category": "private_member_name"})
            name = "<redacted-member-name>"
        if Path(member.filename).suffix.lower() in SIGNING_SUFFIXES:
            findings.append({"member": name, "category": "signing_file"})
        if member.file_size > 256 * 1024 * 1024:
            findings.append({"member": name, "category": "member_scan_limit"})
            continue
        if member.file_size > _budget[0]:
            findings.append({"member": name, "category": "archive_scan_limit"})
            continue
        _budget[0] -= member.file_size
        try:
            data = package.read(member)
        except (OSError, RuntimeError, NotImplementedError, zipfile.BadZipFile):
            findings.append({"member": name, "category": "unreadable_archive_member"})
            continue
        for category in categories(data, patterns):
            findings.append({"member": name, "category": category})
        if offline_apk and member.filename == "AndroidManifest.xml" and b"android.permission.INTERNET" in data.replace(b"\0", b""):
            findings.append({"member": name, "category": "offline_network_permission"})
        if image_private_metadata(data):
            findings.append({"member": name, "category": "image_metadata"})
        if data.startswith(b"PK\x03\x04"):
            if depth >= 2:
                findings.append({"member": name, "category": "nested_archive_scan_limit"})
            else:
                try:
                    with zipfile.ZipFile(io.BytesIO(data)) as nested:
                        findings.extend(scan_archive_members(nested, patterns, prefix=name + "!", depth=depth + 1, _budget=_budget))
                except zipfile.BadZipFile:
                    findings.append({"member": name, "category": "invalid_nested_archive"})
    return findings
