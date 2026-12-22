# Fylz beyond Android

One file engine in Rust, two interfaces.

| Platform | Interface | Package |
|---|---|---|
| Ubuntu Touch 24.04-1.x | Qt 5.15, `desktop/` | `.click`, arm64 |
| Linux | Qt 6, `desktop/` | `.deb`, AppImage |
| Windows 10 and 11 | Qt 6, `desktop/` | installer, x64 |
| macOS 11 and later | Qt 6, `desktop/` | `.dmg`, both processors |
| iPhone and iPad, 16 and later | SwiftUI, `apple/` | none without an Apple developer account |

No package is signed.

## The parts

- `core/crates/fylz-files`: listing, search, copy, move, trash, archives. Paths in, results out, no
  interface and no network.
- `core/crates/fylz-ffi-c`: the C functions both interfaces call. Requests and answers are JSON;
  `src/lib.rs` lists them.
- `core/crates/fylz-sniff`: what a file is, from its content.
- `core/third_party`: libarchive and the compression libraries it uses, as submodules.
- `desktop/`: the Qt Quick shell. The same sources build on Qt 5.15 and Qt 6.
- `apple/`: the iPhone and iPad app. iOS gives no app the device's files, so it opens, previews,
  unpacks and packs archives, and keeps what comes out in its own folder in Files.
- `ut/`, `linux/`, `desktop/macos/`, `desktop/windows/`: packaging.

## Rules the engine keeps

1. Every write goes to a hidden `.fylz-part-` name beside its destination and is renamed into place
   when it is complete, with a rename that refuses to replace anything.
2. A name that is taken keeps both, skips, or sends the old item to the system trash first. Nothing is
   overwritten.
3. A move to another drive compares every byte of the copy with the original before it removes the
   original, and removes only what it copied. What changed or appeared meanwhile stays.
4. Delete means the system trash. Where a place has none, Fylz says so and asks.
5. An archive is unpacked into a new hidden folder. An entry that tries to climb out refuses the whole
   archive; links are made last, and only when they stay inside.
6. A new archive is read back in full, with its password, before it gets its name.

## Archives

| | Open | Make |
|---|---|---|
| ZIP | yes, with a password (AES and the old cipher) | yes, with a password (AES-256) |
| TAR with gzip, xz, zstd | yes | yes |
| TAR with bzip2, lz4, lzma, lzip | yes | no |
| 7-Zip, RAR, ISO, CAB, LHA, CPIO, AR | yes, without a password | no |
| One compressed file (`notes.txt.gz`) | yes | no |

File names inside a protected ZIP stay readable without the password: that is how ZIP works.

## Previews

Pictures, text and code, sound and video, and PDF pages. On Ubuntu Touch, PDFs open in the system's
viewer. On Linux, sound and video need the distribution's Qt Multimedia package, which the `.deb`
recommends. iPhone and iPad use the system's own preview.

## Build

```sh
git submodule update --init --depth 1 core/third_party/{libarchive,zlib,bzip2,xz,zstd,lz4}
cmake -S desktop -B build && cmake --build build     # add -DFYLZ_QT=5 for Qt 5.15
clickable build --arch arm64                         # Ubuntu Touch
apple/scripts/build-xcframework.sh && (cd apple && xcodegen generate)
```

Linux needs Qt's development packages, `libssl-dev`, CMake and Rust. `.github/workflows/platforms.yml`
has the exact commands for every platform, and keeps the packages when it is started by hand (Actions,
Platforms, Run workflow) or by a `platforms-v` tag.
