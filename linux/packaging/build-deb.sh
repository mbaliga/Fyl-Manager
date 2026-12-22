#!/usr/bin/env bash
# Makes an unsigned .deb from a finished CMake build.
#   linux/packaging/build-deb.sh <build-dir> [out-dir]
# Depends is worked out from what the program links, so the package fits the release it was built
# on and newer ones.
set -euo pipefail

build="$(cd "${1:?usage: build-deb.sh <build-dir> [out-dir]}" && pwd)"
out="${2:-$PWD}"
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
version="$(sed -n 's/^project(fylz VERSION \([0-9.]*\).*/\1/p' "$root/desktop/CMakeLists.txt")"
arch="$(dpkg --print-architecture)"
stage="$(mktemp -d)"
trap 'rm -rf "$stage"' EXIT

DESTDIR="$stage/deb" cmake --install "$build" --strip >/dev/null
install -Dm644 "$root/LICENSE" "$stage/deb/usr/share/doc/fylz/copyright"
install -Dm644 "$root/THIRD_PARTY_NOTICES.md" "$stage/deb/usr/share/doc/fylz/THIRD_PARTY_NOTICES.md"

# dpkg-shlibdeps wants a source package around it; an empty one will do.
mkdir -p "$stage/debian"
printf 'Source: fylz\nMaintainer: Fylz <mbaliga@users.noreply.github.com>\n\nPackage: fylz\nArchitecture: any\nDescription: x\n' > "$stage/debian/control"
libraries="$(cd "$stage" && dpkg-shlibdeps -O deb/usr/bin/fylz | sed -n 's/^shlibs:Depends=//p')"
# What the QML asks for by name, which no linker sees.
qml="qml6-module-qtquick, qml6-module-qtquick-window, qml6-module-qtqml, qml6-module-qtqml-workerscript"

mkdir -p "$stage/deb/DEBIAN" "$out"
cat > "$stage/deb/DEBIAN/control" <<EOF
Package: fylz
Version: $version
Architecture: $arch
Maintainer: Fylz <mbaliga@users.noreply.github.com>
Installed-Size: $(du -sk "$stage/deb/usr" | cut -f1)
Depends: $libraries, $qml
Recommends: qml6-module-qtmultimedia, qt6-image-formats-plugins, qt6-svg-plugins | libqt6svg6, qt6-wayland
Section: utils
Priority: optional
Homepage: https://github.com/mbaliga/Fyl-Manager
Description: Fylz file manager
 Browse, copy, move, preview and pack files. Opens ZIP, 7-Zip, RAR, TAR and
 other archives like folders and makes ZIP and TAR ones, with a password if
 you like. Everything removed goes to the system trash.
EOF
deb="$out/fylz_${version}_${arch}.deb"
dpkg-deb --root-owner-group -Zxz --build "$stage/deb" "$deb" >/dev/null
echo "$deb"
