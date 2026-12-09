#!/usr/bin/env python3
"""A tiny rule-based "reviewer" for trying replay evaluation with zero setup.

Reads a PR as JSON on stdin and prints findings as JSON on stdout (see README: Replay evaluation).
It's a baseline, not a real reviewer: any AI reviewer worth paying for should beat it.
"""
import json
import re
import sys

RULES = [
    (re.compile(r"catch\s*\(\s*(Exception|Throwable)\b"), "high", "error-handling", "Catches a broad exception type"),
    (re.compile(r"\bTODO\b|\bFIXME\b"), "low", "maintainability", "Leaves a TODO/FIXME"),
    (re.compile(r"==\s*null|!=\s*null|\bNULL\b"), "medium", "null-safety", "Null check: is every path covered?"),
    (re.compile(r"\b(strcpy|sprintf|gets|strcat)\s*\("), "high", "security", "Unbounded C string function"),
    (re.compile(r"\b(malloc|realloc|calloc)\s*\("), "medium", "memory", "Allocation: check the result and the free path"),
    (re.compile(r"\bsynchronized\b|\block\(|\bmutex\b", re.I), "medium", "concurrency", "Locking change: check for races/deadlocks"),
]

def main():
    pr = json.load(sys.stdin)
    findings = []
    for f in pr.get("files", []):
        line_no = 0
        for raw in f.get("patch", "").splitlines():
            m = re.match(r"@@ -\d+(?:,\d+)? \+(\d+)", raw)
            if m:
                line_no = int(m.group(1)) - 1
                continue
            if raw.startswith("-"):
                continue
            line_no += 1
            if not raw.startswith("+"):
                continue
            for rx, sev, cat, msg in RULES:
                if rx.search(raw):
                    findings.append({"path": f["path"], "line": line_no, "severity": sev, "category": cat, "summary": msg})
                    break
    json.dump({"findings": findings}, sys.stdout)

if __name__ == "__main__":
    main()
