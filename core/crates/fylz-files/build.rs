//! Builds the C libraries behind the archive engine from the submodules in `core/third_party` and
//! links them statically: libarchive, and zlib, bzip2, xz, zstd and lz4 for it to use.
//!
//! Every optional part of libarchive is switched explicitly and the libraries it uses are handed to
//! it by path, so what a build can open never depends on what else is installed on the machine.
//!
//! AES for protected ZIPs comes from the system: CommonCrypto on Apple systems, CNG (bcrypt) on
//! Windows, and OpenSSL's libcrypto on Linux and Ubuntu Touch, where `libssl-dev` is needed to
//! build and the library itself is part of every image.

use std::env;
use std::path::Path;
use std::path::PathBuf;

/// What a CMake build needs to know beyond what the `cmake` crate works out from the target.
fn for_target(cfg: &mut cmake::Config, target: &str) {
    // One layout everywhere: some distributions install to lib64.
    cfg.profile("Release").define("CMAKE_INSTALL_LIBDIR", "lib");
    if target.contains("apple-ios") {
        let simulator = target.ends_with("-sim") || target.starts_with("x86_64");
        let deployment =
            env::var("IPHONEOS_DEPLOYMENT_TARGET").unwrap_or_else(|_| "16.0".to_string());
        cfg.define(
            "CMAKE_OSX_SYSROOT",
            if simulator {
                "iphonesimulator"
            } else {
                "iphoneos"
            },
        )
        .define(
            "CMAKE_OSX_ARCHITECTURES",
            if target.starts_with("x86_64") {
                "x86_64"
            } else {
                "arm64"
            },
        )
        .define("CMAKE_OSX_DEPLOYMENT_TARGET", deployment);
        // iOS has no subprocesses: tell libarchive so. src/ios_no_subprocess.rs holds the two
        // functions its program filters still refer to.
        for probe in [
            "HAVE_FORK",
            "HAVE_VFORK",
            "HAVE_POSIX_SPAWN",
            "HAVE_POSIX_SPAWNP",
        ] {
            cfg.define(probe, "0");
        }
    }
}

/// The library `<prefix>/lib/{lib<name>.a, <name>.lib}` for the first of `names` that was built.
struct Library {
    dir: PathBuf,
    name: String,
    file: PathBuf,
}

impl Library {
    fn find(prefix: &Path, names: &[&str]) -> Library {
        let dir = prefix.join("lib");
        for name in names {
            for file in [
                dir.join(format!("lib{name}.a")),
                dir.join(format!("{name}.lib")),
            ] {
                if file.is_file() {
                    return Library {
                        dir,
                        name: name.to_string(),
                        file,
                    };
                }
            }
        }
        let there: Vec<_> = std::fs::read_dir(&dir)
            .map(|entries| entries.flatten().map(|e| e.file_name()).collect())
            .unwrap_or_default();
        panic!("none of {names:?} in {}: {there:?}", dir.display());
    }

    fn link(&self) {
        println!("cargo:rustc-link-search=native={}", self.dir.display());
        println!("cargo:rustc-link-lib=static={}", self.name);
    }
}

fn build(target: &str, name: &str, source: &Path, options: &[(&str, &str)]) -> PathBuf {
    println!(
        "cargo:rerun-if-changed={}",
        source.join("CMakeLists.txt").display()
    );
    let out = PathBuf::from(env::var("OUT_DIR").expect("cargo sets OUT_DIR")).join(name);
    let mut cfg = cmake::Config::new(source);
    cfg.out_dir(&out);
    for_target(&mut cfg, target);
    for (key, value) in options {
        cfg.define(key, value);
    }
    cfg.build()
}

/// bzip2's pinned release has a Makefile only: its library objects, its flags.
fn build_bzip2(source: &Path) -> PathBuf {
    let prefix = PathBuf::from(env::var("OUT_DIR").expect("cargo sets OUT_DIR")).join("bzip2");
    let out = prefix.join("lib");
    std::fs::create_dir_all(&out).expect("creating the bzip2 output directory");
    let files = [
        "blocksort.c",
        "huffman.c",
        "crctable.c",
        "randtable.c",
        "compress.c",
        "decompress.c",
        "bzlib.c",
    ];
    cc::Build::new()
        .files(files.iter().map(|file| source.join(file)))
        .include(source)
        .define("_FILE_OFFSET_BITS", "64")
        .opt_level(2)
        .warnings(false)
        .cargo_metadata(false)
        .out_dir(&out)
        .compile("bz2");
    prefix
}

fn main() {
    println!("cargo:rerun-if-env-changed=IPHONEOS_DEPLOYMENT_TARGET");
    println!("cargo:rerun-if-changed=build.rs");
    let target = env::var("TARGET").expect("cargo sets TARGET");
    let here = PathBuf::from(env::var("CARGO_MANIFEST_DIR").expect("cargo sets this"));
    let third_party = here.join("../../third_party");

    let lz4_prefix = build(
        &target,
        "lz4",
        &third_party.join("lz4/build/cmake"),
        &[
            ("BUILD_SHARED_LIBS", "OFF"),
            ("BUILD_STATIC_LIBS", "ON"),
            ("LZ4_BUILD_CLI", "OFF"),
        ],
    );
    let lz4 = Library::find(&lz4_prefix, &["lz4", "lz4_static", "liblz4_static"]);

    let zstd_prefix = build(
        &target,
        "zstd",
        &third_party.join("zstd/build/cmake"),
        &[
            ("ZSTD_BUILD_PROGRAMS", "OFF"),
            ("ZSTD_BUILD_SHARED", "OFF"),
            ("ZSTD_BUILD_STATIC", "ON"),
            ("ZSTD_BUILD_TESTS", "OFF"),
            ("ZSTD_BUILD_CONTRIB", "OFF"),
            ("ZSTD_LEGACY_SUPPORT", "OFF"),
            ("ZSTD_MULTITHREAD_SUPPORT", "OFF"),
        ],
    );
    let zstd = Library::find(&zstd_prefix, &["zstd", "zstd_static"]);

    let zlib_prefix = build(
        &target,
        "zlib",
        &third_party.join("zlib"),
        &[
            ("ZLIB_BUILD_SHARED", "OFF"),
            ("ZLIB_BUILD_STATIC", "ON"),
            ("ZLIB_BUILD_TESTING", "OFF"),
            ("ZLIB_INSTALL", "ON"),
        ],
    );
    let zlib = Library::find(&zlib_prefix, &["z", "zs", "zlibstatic", "zlib"]);

    let bzip2_source = third_party.join("bzip2");
    let bzip2 = Library::find(&build_bzip2(&bzip2_source), &["bz2"]);

    let xz_prefix = build(
        &target,
        "xz",
        &third_party.join("xz"),
        &[
            ("BUILD_SHARED_LIBS", "OFF"),
            ("XZ_TOOL_XZ", "OFF"),
            ("XZ_TOOL_XZDEC", "OFF"),
            ("XZ_TOOL_LZMADEC", "OFF"),
            ("XZ_TOOL_LZMAINFO", "OFF"),
            ("XZ_TOOL_SCRIPTS", "OFF"),
            ("XZ_TOOL_SYMLINKS", "OFF"),
            ("XZ_DOC", "OFF"),
            ("XZ_NLS", "OFF"),
            ("XZ_DOXYGEN", "OFF"),
            ("BUILD_TESTING", "OFF"),
        ],
    );
    let xz = Library::find(&xz_prefix, &["lzma", "liblzma"]);

    let linux = target.contains("linux");
    let mut cfg = cmake::Config::new(third_party.join("libarchive"));
    for_target(&mut cfg, &target);
    if target.contains("apple-ios") {
        // libarchive uses CommonCrypto's AES from Mac OS X 10.6 on. The SDK's headers answer 10.5
        // for every iPhone, which leaves protected ZIPs out without a word.
        cfg.cflag("-DMAC_OS_X_VERSION_MIN_REQUIRED=1060");
    }
    for (key, value) in [
        ("BUILD_SHARED_LIBS", "OFF"),
        // libarchive's own programs and tests.
        ("ENABLE_TAR", "OFF"),
        ("ENABLE_CPIO", "OFF"),
        ("ENABLE_CAT", "OFF"),
        ("ENABLE_UNZIP", "OFF"),
        ("ENABLE_TEST", "OFF"),
        ("ENABLE_COVERAGE", "OFF"),
        ("ENABLE_WERROR", "OFF"),
        ("ENABLE_INSTALL", "ON"),
        // Attributes beyond name, time and mode are not carried.
        ("ENABLE_ACL", "OFF"),
        ("ENABLE_XATTR", "OFF"),
        // Names are UTF-8 on this side; see src/archive/reader.rs for the DOS ones.
        ("ENABLE_ICONV", "OFF"),
        ("ENABLE_OPENSSL", if linux { "ON" } else { "OFF" }),
        ("ENABLE_CNG", "ON"),
        ("ENABLE_MBEDTLS", "OFF"),
        ("ENABLE_NETTLE", "OFF"),
        ("ENABLE_LIBB2", "OFF"),
        ("ENABLE_LIBXML2", "OFF"),
        ("ENABLE_EXPAT", "OFF"),
        ("ENABLE_WIN32_XMLLITE", "OFF"),
        ("ENABLE_PCREPOSIX", "OFF"),
        ("ENABLE_PCRE2POSIX", "OFF"),
        // GPL: never in this app.
        ("ENABLE_LZO", "OFF"),
        ("ENABLE_LZ4", "ON"),
        ("ENABLE_ZSTD", "ON"),
        ("ENABLE_ZLIB", "ON"),
        ("ENABLE_BZip2", "ON"),
        ("ENABLE_LZMA", "ON"),
    ] {
        cfg.define(key, value);
    }
    for (key, path) in [
        ("LZ4_INCLUDE_DIR", lz4_prefix.join("include")),
        ("LZ4_LIBRARY", lz4.file.clone()),
        ("ZSTD_INCLUDE_DIR", zstd_prefix.join("include")),
        ("ZSTD_LIBRARY", zstd.file.clone()),
        ("ZLIB_INCLUDE_DIR", zlib_prefix.join("include")),
        ("ZLIB_LIBRARY", zlib.file.clone()),
        ("BZIP2_INCLUDE_DIR", bzip2_source.clone()),
        ("BZIP2_LIBRARIES", bzip2.file.clone()),
        ("LIBLZMA_INCLUDE_DIR", xz_prefix.join("include")),
        ("LIBLZMA_LIBRARY", xz.file.clone()),
    ] {
        // libarchive's CMake code reads these a second time, where a Windows `\` is an escape.
        cfg.define(key, path.display().to_string().replace('\\', "/"));
    }
    let prefix = cfg.build();

    // libarchive drops what it cannot link without a word. Look at what it settled on.
    let config = std::fs::read_to_string(prefix.join("build/config.h")).expect("reading config.h");
    let mut wanted = vec![
        "HAVE_LIBZ",
        "HAVE_LIBBZ2",
        "HAVE_LIBLZMA",
        "HAVE_LIBZSTD",
        "HAVE_LIBLZ4",
    ];
    if linux {
        wanted.push("HAVE_LIBCRYPTO");
    }
    for name in wanted {
        assert!(
            config.contains(&format!("#define {name} 1")),
            "libarchive was configured without {name}"
        );
    }

    // Their order matters to a linker: users before what they use.
    Library::find(&prefix, &["archive", "archive_static"]).link();
    for library in [&lz4, &zstd, &zlib, &bzip2, &xz] {
        library.link();
    }
    if linux {
        println!("cargo:rustc-link-lib=dylib=crypto");
    }
    if target.contains("windows") {
        println!("cargo:rustc-link-lib=dylib=bcrypt");
        println!("cargo:rustc-link-lib=dylib=advapi32");
        println!("cargo:rustc-link-lib=dylib=user32");
    }
}
