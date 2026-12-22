# Third-party notices

Fylz is licensed under Apache License 2.0. The application depends on third-party software and platform services with their own licences or terms.

This notice is reconciled against the generated `releaseRuntimeClasspath` graph produced by the Release readiness workflow. The graph remains the authoritative inventory for a specific build because Gradle may resolve or upgrade transitive modules over time.

## Apache License 2.0 families

The resolved release graph contains the following open-source families distributed under Apache License 2.0:

- Kotlin standard library, Kotlin coroutines and Kotlin serialization
- JetBrains annotations and JetBrains Compose/AndroidX compatibility modules
- AndroidX Activity, Annotation, AppCompat, Architecture, Collection, Compose, Core, DocumentFile, Lifecycle, Room, SavedState, SQLite, Startup, WorkManager and their transitive AndroidX modules
- AndroidSVG
- Accompanist Drawable Painter
- Coil
- OkHttp and Okio
- zip4j
- Apache Commons Compress
- Apache Commons IO and Commons Codec
- AndroidX Media3, Emoji2, Window and Graphics
- sshj, smbj and asn-one
- Guava
- JSpecify annotations
- `javax.inject`

The exact artifacts and versions are available in the `release-runtime-dependencies` workflow artifact.

Copyright notices and licence texts must be preserved according to each project's distribution requirements. Fylz's packaging configuration removes duplicate `META-INF` licence resources from the APK to avoid Android packaging collisions; that technical exclusion does not change or waive any licence obligation.

## Other open-source licences

- Bouncy Castle (`bcprov`, `bcpkix`, `bcutil`) — Bouncy Castle Licence, an MIT-style licence
- MBassador — MIT License
- SLF4J API — MIT License
- XZ for Java — BSD Zero Clause License

## Google-distributed SDKs and services

The resolved graph also contains Google-distributed components pulled by the document scanner and text recognition, including:

- Google Play services base, basement and tasks
- Google Play services ML Kit Document Scanner
- ML Kit common components
- Firebase component/encoder annotations and runtime components
- Google Data Transport runtime components

These artifacts are governed by the applicable Google APIs, SDK and service terms and any notices shipped with the artifacts. They are not relicensed by the Fylz Apache licence.

The scanner is invoked only after an explicit user action. Availability and implementation can depend on the device and Google Play services.

## Fylz beyond Android

The Ubuntu Touch, Linux, Windows, macOS, iPhone and iPad versions contain, built from the sources pinned in `core/third_party` and `core/Cargo.lock`:

- libarchive 3.8.9 — BSD 2-Clause License, Copyright (c) 2003-2018 Tim Kientzle and others; two files also carry a 3-clause notice of the Regents of the University of California
- lz4 1.10.0 (library) — BSD 2-Clause License, Copyright (c) 2011-2020 Yann Collet
- Zstandard 1.5.7 (library) — BSD 3-Clause License, Copyright (c) Meta Platforms, Inc. and affiliates; chosen over its alternative, GPL-2.0
- zlib 1.3.2 — zlib License, Copyright (C) 1995-2026 Jean-loup Gailly and Mark Adler
- bzip2 1.0.8 (library) — bzip2 licence, BSD-style, Copyright (C) 1996-2019 Julian R Seward
- XZ Utils 5.8.4 (liblzma) — BSD Zero Clause License
- serde_json, itoa, memchr, zmij and libc — MIT License or Apache License 2.0; memchr also the Unlicense

The Ubuntu Touch, Linux, Windows and macOS versions use Qt under the GNU Lesser General Public License, version 3 (Qt 5.15 on Ubuntu Touch). Qt is linked dynamically: its libraries are separate files that can be exchanged for another build of the same version. Its source is at https://download.qt.io/official_releases/qt/. The Windows and macOS packages and the AppImage bring Qt with them, including Qt PDF, which contains PDFium (BSD 3-Clause License and Apache License 2.0), and Qt Multimedia, which contains FFmpeg (LGPL-2.1-or-later) on Windows and macOS.

On Linux and Ubuntu Touch, protected ZIPs use the system's OpenSSL (Apache License 2.0).

## Test-only dependency

- JUnit 4.13.2 — Eclipse Public License 1.0
- Robolectric — MIT License
- JSON-java (`org.json`) — public domain

## Release review procedure

Before each public release:

1. Run the `Release readiness` GitHub Actions workflow on the exact release commit.
2. Download and inspect `release-runtime-dependencies`.
3. Compare the generated graph with this notice and the prior release graph.
4. Review every new or upgraded family for licence compatibility, security advisories, provenance and maintenance status.
5. Review Google-distributed SDK terms when their artifacts or intended use change.
6. Update this notice when direct dependencies or material transitive obligations change.
7. Store the reviewed dependency graph with the release record.

No private Fonebrew Studio package, asset, model, credential, signing material or internal dependency may be included in the public Fylz build.
