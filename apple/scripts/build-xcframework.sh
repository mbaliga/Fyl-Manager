#!/usr/bin/env bash
# Builds the Rust core for iPhone, iPad and the simulator (arm64) and wraps it as
# apple/Frameworks/FylzCore.xcframework, a C module Swift can import. Needs a Mac with Xcode.
set -euo pipefail

repo="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
framework="$repo/apple/Frameworks/FylzCore.xcframework"
targets=(aarch64-apple-ios aarch64-apple-ios-sim)
export IPHONEOS_DEPLOYMENT_TARGET="${IPHONEOS_DEPLOYMENT_TARGET:-16.0}"

cd "$repo/core" # rust-toolchain.toml applies from here
rustup target add "${targets[@]}"
for target in "${targets[@]}"; do
    cargo build --release --locked --package fylz-ffi-c --target "$target"
    # Without these, protected ZIPs would only fail once someone opens one.
    needs="$(nm -u "target/$target/release/libfylz_ffi_c.a" 2>/dev/null || true)"
    for name in _CCKeyDerivationPBKDF _CCCryptorCreate _CCHmacInit; do
        grep -q "^ *$name" <<< "$needs" || { echo "$target was built without $name: no AES"; exit 1; }
    done
done

headers="$(mktemp -d)"
trap 'rm -rf "$headers"' EXIT
cp crates/fylz-ffi-c/include/fylz.h "$headers/"
printf 'module FylzCore {\n    header "fylz.h"\n    export *\n}\n' > "$headers/module.modulemap"

rm -rf "$framework"
mkdir -p "$(dirname "$framework")"
arguments=()
for target in "${targets[@]}"; do
    arguments+=(-library "target/$target/release/libfylz_ffi_c.a" -headers "$headers")
done
xcodebuild -create-xcframework "${arguments[@]}" -output "$framework"
