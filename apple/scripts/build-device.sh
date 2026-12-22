#!/usr/bin/env bash
# Compiles and links the release app for a real iPhone or iPad. Unsigned, so it cannot be installed.
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
run_xcodebuild build -configuration Release -destination 'generic/platform=iOS'
