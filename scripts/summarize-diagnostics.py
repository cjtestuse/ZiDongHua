#!/usr/bin/env python3
"""Summarize ZiDongHua diagnostic ZIPs offline, without extracting files or reading scene backups.

Usage: python3 scripts/summarize-diagnostics.py diagnostics.zip
The output describes recorded facts; unfinished calls and window uncertainty do not establish a root cause.
"""
import argparse
import collections
import json
from pathlib import Path
import zipfile

ALLOWED = {"device.json", "README.txt", "catalog.json", "failure.json"} | {
    "logs/" + name for name in (
        "events-0.log", "events-1.log", "events-2.log", "latest-crash.log",
        "runtime-state.log", "runtime-previous.log", "log-status.log",
    )
}


def summarize(path):
    with zipfile.ZipFile(path) as archive:
        entries = archive.infolist()
        names = [item.filename for item in entries]
        if len(names) != len(set(names)) or any(name not in ALLOWED for name in names):
            raise ValueError("不是受支持的诊断归档：存在重复或未允许的条目")
        if sum(item.file_size for item in entries) > 2 * 1024 * 1024:
            raise ValueError("诊断归档超出容量限制")
        device = json.loads(archive.read("device.json"))
        if device.get("format") != "zidonghua.diagnostics" or device.get("formatVersion") != 3:
            raise ValueError("需要诊断格式版本 3")
        catalog = json.loads(archive.read("catalog.json"))
        table = {key: {item["code"]: item["name"] for item in catalog[key]}
                 for key in ("operations", "kinds", "outcomes", "reasons", "phases")}
        rows, incomplete_lines = [], 0
        for item in entries:
            if not item.filename.startswith("logs/"):
                continue
            for line in archive.read(item).decode("ascii", errors="replace").splitlines():
                parts = line.split(" | ")
                if len(parts) < 2 or not parts[0].isdigit():
                    incomplete_lines += 1
                    continue
                row = {"timestampMs": int(parts[0]), "event": parts[1], "file": item.filename}
                for part in parts[2:]:
                    key, separator, value = part.partition("=")
                    if separator:
                        try:
                            row[key] = int(value)
                        except ValueError:
                            pass  # Do not copy arbitrary strings or exception text into a report.
                rows.append(row)

    def describe(row):
        return {
            "timestampMs": row["timestampMs"], "process": row.get("PROCESS"),
            "run": row.get("RUN"), "trace": row.get("TRACE"), "parent": row.get("PARENT"),
            "operation": table["operations"].get(row.get("OPERATION"), "UNKNOWN"),
            "kind": table["kinds"].get(row.get("KIND")),
            "rule": row.get("RULE"), "action": row.get("ACTION"),
            "condition": row.get("CONDITION"), "step": row.get("STEP"),
            "outcome": table["outcomes"].get(row.get("OUTCOME")),
            "reason": table["reasons"].get(row.get("REASON")),
            "phase": table["phases"].get(row.get("PHASE")),
            "errorCode": row.get("ERROR_CODE"), "durationMs": row.get("DURATION_MS"),
            "ageMs": row.get("AGE_MS"),
        }

    ended = [row for row in rows if row["event"] == "OPERATION_FINISHED"]
    failures = [describe(row) for row in ended if row.get("OUTCOME") in (1, 2)]
    counts = collections.Counter(table["operations"].get(row.get("OPERATION"), "UNKNOWN") for row in ended)
    builds = {}
    for row in rows:
        keys = [f"APK_HASH_{index}" for index in range(4)]
        if row["event"] == "APP_BUILD" and all(key in row for key in keys):
            builds[str(row.get("PROCESS"))] = "".join(f"{row[key] & ((1 << 64) - 1):016x}" for key in keys)
    launches = {}
    launch_states = {0: "PENDING", 1: "TARGET_VISIBLE", 2: "OTHER_WINDOW", 3: "WINDOW_UNAVAILABLE",
                     4: "REJECTED", 5: "SUPERSEDED", 6: "CANCELLED", 7: "NO_TARGET_WINDOW", 8: "WINDOW_CHANGED"}
    for row in sorted(rows, key=lambda value: value["timestampMs"]):
        if row["event"] not in {"ACTIVITY_START_REQUESTED", "LAUNCH_PREFLIGHT", "LAUNCH_DISPATCH_ATTEMPT",
                                 "ACTIVITY_START_DISPATCHED", "LAUNCH_WINDOW_SAMPLE", "LAUNCH_FINISHED"}:
            continue
        key = (row.get("PROCESS"), row.get("TRACE"))
        launch = launches.setdefault(key, {"process": key[0], "trace": key[1], "run": row.get("RUN"),
            "rule": row.get("RULE"), "action": row.get("ACTION"), "mode": row.get("MODE"),
            "dispatched": False, "status": "PENDING", "channels": []})
        if row["event"] == "LAUNCH_PREFLIGHT":
            launch["preflight"] = {name: row.get(metric) for name, metric in (
                ("lookup", "LOOKUP"), ("targetState", "TARGET_STATE"), ("service", "SERVICE"),
                ("overlay", "OVERLAY"), ("interactive", "INTERACTIVE"))}
        elif row["event"] == "LAUNCH_DISPATCH_ATTEMPT":
            launch["channels"].append({"channel": row.get("CHANNEL"), "reason": row.get("REASON")})
        elif row["event"] == "ACTIVITY_START_DISPATCHED":
            launch["dispatched"] = True
        elif row["event"] == "LAUNCH_FINISHED":
            launch.update(status=launch_states.get(row.get("OBSERVATION"), "UNKNOWN"),
                          durationMs=row.get("DURATION_MS"), reason=row.get("REASON"))
    return {
        "app": device["app"], "device": device["device"], "state": device["state"],
        "recentProcessExits": device.get("recentProcessExits", []), "buildsByProcess": builds,
        "detailedFinishedOperations": dict(counts), "recordedFailures": failures[-40:],
        "applicationLaunches": list(launches.values())[-40:],
        "activeAtExport": [describe(row) for row in rows if row["event"] == "OPERATION_ACTIVE" and row["file"] == "logs/runtime-state.log"],
        "previousProcessActive": [describe(row) for row in rows if row["event"] == "OPERATION_ACTIVE" and row["file"] == "logs/runtime-previous.log"],
        "healthSampleCount": sum(row["event"] == "HEALTH_SAMPLE" for row in rows),
        "mainThreadDelayCount": sum(row["event"] == "MAIN_THREAD_STALLED" for row in rows),
        "unreadableLines": incomplete_lines,
        "limits": "详细记录有限频、容量和保留期限制。未结束、未观察到目标或主线程延迟是线索，不是已确认的系统拒绝或 ANR；请结合关联操作和本应用退出摘要分析。",
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    args = parser.parse_args()
    try:
        result = summarize(args.archive)
    except (ValueError, KeyError, OSError, zipfile.BadZipFile) as failure:
        parser.exit(1, f"诊断归档读取失败：{type(failure).__name__}\n")
    print(json.dumps(result, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
