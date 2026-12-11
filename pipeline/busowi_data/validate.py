import json
import subprocess
from collections import Counter
from dataclasses import dataclass
from pathlib import Path


@dataclass(frozen=True)
class ValidationResult:
    errors: dict[str, int]
    warnings: dict[str, int]

    @property
    def passed(self) -> bool:
        return not self.errors


class ValidationFailed(Exception):
    def __init__(self, result: ValidationResult):
        super().__init__(f"GTFS validator reported errors: {result.errors}")
        self.result = result


def summarize_report(report: dict) -> ValidationResult:
    by_severity: dict[str, Counter] = {"ERROR": Counter(), "WARNING": Counter()}
    for notice in report.get("notices", []):
        severity = notice.get("severity")
        if severity in by_severity:
            by_severity[severity][notice["code"]] += notice.get("totalNotices", 1)
    return ValidationResult(dict(by_severity["ERROR"]), dict(by_severity["WARNING"]))


def run_validator(jar: Path, feed: Path, output: Path, max_heap: str = "5g") -> ValidationResult:
    output.mkdir(parents=True, exist_ok=True)
    completed = subprocess.run(
        ["java", f"-Xmx{max_heap}", "-jar", str(jar), "-i", str(feed), "-o", str(output)],
        capture_output=True,
        text=True,
    )
    report = output / "report.json"
    if completed.returncode != 0 or not report.exists():
        raise RuntimeError(
            f"GTFS validator exited with {completed.returncode}: {completed.stderr[-2000:]}"
        )
    return summarize_report(json.loads(report.read_text(encoding="utf-8")))
