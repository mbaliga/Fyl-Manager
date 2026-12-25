#!/usr/bin/env bash
# Checks the desktop entry and the store metadata. Needs desktop-file-utils and appstream.
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
desktop-file-validate "$here/io.github.mbaliga.Fylz.desktop"
appstreamcli validate --no-net "$here/io.github.mbaliga.Fylz.metainfo.xml"
version="$(sed -n 's/^project(fylz VERSION \([0-9.]*\).*/\1/p' "$here/../desktop/CMakeLists.txt")"
grep -q "release version=\"$version\"" "$here/io.github.mbaliga.Fylz.metainfo.xml" \
    || { echo "the metainfo has no release $version" >&2; exit 1; }
echo "metadata of $version is in order"
