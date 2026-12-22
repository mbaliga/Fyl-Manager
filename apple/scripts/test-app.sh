#!/usr/bin/env bash
# Builds the app and goes through it in an iPhone simulator.
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"

device="$(xcrun simctl list devices available --json | python3 -c '
import json, sys
phones = [d["udid"] for devices in json.load(sys.stdin)["devices"].values() for d in devices
          if d["name"].startswith("iPhone")]
print(phones[-1])')"
mkdir -p /tmp/fylz-shots
xcrun simctl boot "$device" || true
xcrun simctl bootstatus "$device" -b >/dev/null
run_xcodebuild test -destination "id=$device" ARCHS=arm64 -parallel-testing-enabled NO
