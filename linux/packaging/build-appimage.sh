#!/usr/bin/env bash
# Makes an unsigned AppImage from a finished CMake build: the program with its own Qt, for any
# distribution at least as new as the one it was built on.
#   linux/packaging/build-appimage.sh <build-dir> [out-dir]
# Downloads linuxdeploy and its Qt plugin, both pinned and checked. Qt stays in separate library
# files, as its licence asks.
set -euo pipefail

build="$(cd "${1:?usage: build-appimage.sh <build-dir> [out-dir]}" && pwd)"
out="${2:-$PWD}"
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
id="io.github.mbaliga.Fylz"
case "$(uname -m)" in
    x86_64)
        A=x86_64
        LD_SHA=4648f278ab3ef31f819e67c30d50f462640e5365a77637d7e6f2ad9fd0b4522a
        QT_SHA=15106be885c1c48a021198e7e1e9a48ce9d02a86dd0a1848f00bdbf3c1c92724 ;;
    aarch64)
        A=aarch64
        LD_SHA=06706ac8189797dccd36bd384105892cb5e6e71f784f4df526cc958adc223cd6
        QT_SHA=bf1c24aff6d749b5cf423afad6f15abd4440f81dec1aab95706b25f6667cdcf1 ;;
    *) echo "unsupported arch $(uname -m)" >&2; exit 1 ;;
esac
TOOLS="$(mktemp -d)"
work="$(mktemp -d)"
trap 'rm -rf "$TOOLS" "$work"' EXIT

fetch() { # url sha256 dest
    curl -fsSL --retry 3 -o "$3" "$1"
    echo "$2  $3" | sha256sum -c -
    chmod +x "$3"
}
fetch "https://github.com/linuxdeploy/linuxdeploy/releases/download/1-alpha-20250213-2/linuxdeploy-$A.AppImage" "$LD_SHA" "$TOOLS/linuxdeploy"
fetch "https://github.com/linuxdeploy/linuxdeploy-plugin-qt/releases/download/1-alpha-20250213-1/linuxdeploy-plugin-qt-$A.AppImage" "$QT_SHA" "$TOOLS/linuxdeploy-plugin-qt-$A.AppImage"
ln -s "linuxdeploy-plugin-qt-$A.AppImage" "$TOOLS/linuxdeploy-plugin-qt"

# No FUSE on a CI runner: the tools unpack themselves instead.
export APPIMAGE_EXTRACT_AND_RUN=1 PATH="$TOOLS:$PATH" ARCH="$A"
QMAKE="$(command -v qmake6)" # the plugin would take a Qt 5 beside it otherwise
export QMAKE
export QML_SOURCES_PATHS="$root/desktop/qml"
LINUXDEPLOY_OUTPUT_VERSION="$(sed -n 's/^project(fylz VERSION \([0-9.]*\).*/\1/p' "$root/desktop/CMakeLists.txt")"
export LINUXDEPLOY_OUTPUT_VERSION
# Beside the usual X11: Wayland, and the windowless platform the CI starts it on.
platforms=libqoffscreen.so
for plugin in "$(qmake6 -query QT_INSTALL_PLUGINS)"/platforms/libqwayland-*.so; do
    [ -f "$plugin" ] && platforms="$platforms;$(basename "$plugin")"
done
export EXTRA_PLATFORM_PLUGINS="$platforms"

DESTDIR="$work/AppDir" cmake --install "$build" --strip >/dev/null
install -Dm644 -t "$work/AppDir/usr/share/doc/fylz" "$root/LICENSE" "$root/THIRD_PARTY_NOTICES.md"
mkdir -p "$out"
out="$(cd "$out" && pwd)"
cd "$work"
linuxdeploy --appdir AppDir --plugin qt --desktop-file "AppDir/usr/share/applications/$id.desktop" --output appimage
mv ./*.AppImage "$out/"
ls -1 "$out"/*.AppImage
