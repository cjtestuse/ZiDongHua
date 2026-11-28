"""Regression tests for launch evidence in privacy-preserving diagnostic summaries."""
import json
from pathlib import Path
import runpy
import tempfile
import unittest
import zipfile

summarize = runpy.run_path(str(Path(__file__).with_name("summarize-diagnostics.py")))["summarize"]


class DiagnosticSummaryTests(unittest.TestCase):
    def summary(self, lines):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "diagnostics.zip"
            with zipfile.ZipFile(path, "w") as archive:
                archive.writestr("device.json", json.dumps({"format": "zidonghua.diagnostics", "formatVersion": 3,
                    "app": {}, "device": {}, "state": {}}))
                archive.writestr("catalog.json", json.dumps({key: [] for key in
                    ("operations", "kinds", "outcomes", "reasons", "phases")}))
                archive.writestr("logs/events-0.log", "\n".join(lines))
                # Every current app export includes this attachment; arbitrary strings stay out of summaries.
                archive.writestr("failure.json", json.dumps({"exception": "test.private.failure"}))
            return summarize(path)

    def test_silent_dispatch_is_exposed_without_inventing_an_os_rejection(self):
        result = self.summary([
            "100 | ACTIVITY_START_REQUESTED | PROCESS=1 | TRACE=2 | RUN=3 | RULE=0 | ACTION=0",
            "101 | ACTIVITY_START_DISPATCHED | PROCESS=1 | TRACE=2",
            "5100 | LAUNCH_FINISHED | PROCESS=1 | TRACE=2 | OBSERVATION=2 | REASON=0 | DURATION_MS=5000",
        ])
        self.assertEqual([], result["recordedFailures"])
        launch = result["applicationLaunches"][0]
        self.assertTrue(launch["dispatched"])
        self.assertEqual("OTHER_WINDOW", launch["status"])
        self.assertEqual(0, launch["reason"])

    def test_channels_and_numeric_preflight_remain_correlated(self):
        result = self.summary([
            "100 | ACTIVITY_START_REQUESTED | PROCESS=1 | TRACE=2",
            "101 | LAUNCH_PREFLIGHT | PROCESS=1 | TRACE=2 | LOOKUP=1 | TARGET_STATE=135 | SERVICE=1",
            "102 | LAUNCH_DISPATCH_ATTEMPT | PROCESS=1 | TRACE=2 | CHANNEL=1 | REASON=3",
            "103 | LAUNCH_DISPATCH_ATTEMPT | PROCESS=1 | TRACE=2 | CHANNEL=2 | REASON=0",
            "200 | LAUNCH_FINISHED | PROCESS=1 | TRACE=2 | OBSERVATION=1",
        ])
        launch = result["applicationLaunches"][0]
        self.assertEqual("TARGET_VISIBLE", launch["status"])
        self.assertEqual(135, launch["preflight"]["targetState"])
        self.assertEqual([{"channel": 1, "reason": 3}, {"channel": 2, "reason": 0}], launch["channels"])

    def test_processes_with_the_same_trace_are_not_combined(self):
        result = self.summary([
            "100 | ACTIVITY_START_REQUESTED | PROCESS=1 | TRACE=2",
            "200 | ACTIVITY_START_REQUESTED | PROCESS=3 | TRACE=2",
        ])
        self.assertEqual(2, len(result["applicationLaunches"]))
        self.assertEqual([1, 3], [item["process"] for item in result["applicationLaunches"]])

    def test_unknown_string_fields_are_not_copied_into_the_summary(self):
        result = self.summary([
            "100 | ACTIVITY_START_REQUESTED | PROCESS=1 | TRACE=2 | TARGET_TOKEN=123 | PRIVATE=test.private.value",
        ])
        serialized = json.dumps(result)
        self.assertNotIn("test.private.value", serialized)
        self.assertNotIn("TARGET_TOKEN", serialized)
        self.assertNotIn("test.private.failure", serialized)


if __name__ == "__main__":
    unittest.main()
