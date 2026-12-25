# Third-party C sources

Git submodules, pinned to release tags and built into the core by `core/crates/fylz-files/build.rs`.

| Directory | Project | Pinned at | Licence |
|---|---|---|---|
| `libarchive/` | libarchive | `v3.8.9` | BSD-2-Clause (`COPYING`) |
| `lz4/` | lz4, `lib/` only | `v1.10.0` | BSD-2-Clause (`lib/LICENSE`) |
| `zstd/` | Zstandard, `lib/` only | `v1.5.7` | BSD-3-Clause, chosen over GPL-2.0 (`LICENSE`) |
| `zlib/` | zlib | `v1.3.2` | Zlib (`LICENSE`) |
| `bzip2/` | bzip2, the library only | `bzip2-1.0.8` | bzip2-1.0.6 (`LICENSE`) |
| `xz/` | XZ Utils, liblzma only | `v5.8.4` | 0BSD (`COPYING.0BSD`) |
