#!/usr/bin/env bash
# Makes an unsigned .dmg from a finished CMake build: Fylz.app with its own Qt.
#   desktop/macos/build-dmg.sh <build-dir> [out-dir]
# "Unsigned" means the ad-hoc signature every Apple-silicon program needs to start at all; macOS
# still warns on the first start, because no Apple developer certificate stands behind it.
set -euo pipefail

build="$(cd "${1:?usage: build-dmg.sh <build-dir> [out-dir]}" && pwd)"
out="${2:-$PWD}"
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
version="$(sed -n 's/^project(fylz VERSION \([0-9.]*\).*/\1/p' "$root/desktop/CMakeLists.txt")"
stage="$(mktemp -d)"
trap 'rm -rf "$stage"' EXIT

cp -R "$build/Fylz.app" "$stage/"
cp "$root/LICENSE" "$root/THIRD_PARTY_NOTICES.md" "$stage/Fylz.app/Contents/Resources/"
macdeployqt "$stage/Fylz.app" -qmldir="$root/desktop/qml" -always-overwrite
codesign --force --deep --sign - "$stage/Fylz.app"
codesign --verify --deep --strict "$stage/Fylz.app"
ln -s /Applications "$stage/Applications"
mkdir -p "$out"
dmg="$out/Fylz-$version-unsigned.dmg"
hdiutil create -volname Fylz -srcfolder "$stage" -format UDZO -ov "$dmg" >/dev/null
echo "$dmg"
