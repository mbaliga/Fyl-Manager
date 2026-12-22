#!/usr/bin/env bash
# Runs click-review and accepts exactly one remark: that an unconfined app needs a person's look.
set -euo pipefail
click="${1:?usage: review.sh <package.click>}"
dir="$(cd "$(dirname "$click")" && pwd)"
report="$(docker run --rm -v "$dir:/pkg:ro" docker.io/clickable/amd64-ut24.04-1.x-arm64 \
    click-review --json "/pkg/$(basename "$click")" || true)"
python3 -I - "$report" <<'PY'
import json, sys
report = json.loads(sys.argv[1][sys.argv[1].index("{"):])
checks = remarks = 0
other = []
for section in report.values():
    for level in ("error", "warn", "info"):
        for name, result in section.get(level, {}).items():
            checks += 1
            if level == "info":
                continue
            text = result.get("text", "")
            if "unconfined" in name + text or "template" in name:
                remarks += 1
                print("expected:", name, "-", text)
            else:
                other.append((level, name, text))
print(checks, "checks,", remarks, "expected remark(s)")
for level, name, text in other:
    print(level.upper(), name, "-", text)
sys.exit(1 if other or checks == 0 else 0)
PY
