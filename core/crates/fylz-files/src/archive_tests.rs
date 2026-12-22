use super::*;
use crate::names;
use crate::testdir::tree;
use crate::testdir::TestDir;
use std::fs;
use std::path::PathBuf;

fn fixture(name: &str) -> PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR"))
        .join("../../fixtures/archives")
        .join(name)
}

fn take_out(
    archive: &Path,
    password: Option<&str>,
    only: &[&str],
    folder: &Path,
) -> Result<Extracted> {
    let only: Vec<String> = only.iter().map(|s| s.to_string()).collect();
    extract(
        &Request {
            archive,
            password,
            only: &only,
            folder,
            free_bytes: None,
        },
        &Progress::default(),
    )
}

fn pack(dir: &TestDir, format: Format, password: Option<&str>) -> Result<Created> {
    let sources = [dir.join("album"), dir.join("caf\u{e9} \u{0928}.txt")];
    create(
        &sources,
        dir.path(),
        "packed",
        format,
        password,
        &Progress::default(),
    )
}

fn sample() -> TestDir {
    let dir = TestDir::new();
    let noise: Vec<u8> = (0..700_000u32)
        .map(|i| (i.wrapping_mul(2_654_435_761) >> 24) as u8)
        .collect();
    dir.write("album/noise.bin", &noise);
    dir.write("album/deep/empty", b"");
    dir.dir("album/hollow");
    dir.write("caf\u{e9} \u{0928}.txt", b"text");
    dir
}

fn no_parts(root: &Path) -> bool {
    !tree(root).iter().any(|p| p.contains(names::PART_PREFIX))
}

#[test]
fn everything_packed_comes_back_the_same() {
    for format in [Format::Zip, Format::TarGz, Format::TarXz, Format::TarZst] {
        let dir = sample();
        let made = pack(&dir, format, None).unwrap();
        assert_eq!(
            made.path,
            dir.join(&format!("packed{}", format.extension()))
        );
        assert_eq!((made.files, made.skipped), (3, 0));
        let out = dir.dir("out");
        let done = take_out(&made.path, None, &[], &out).unwrap();
        assert_eq!(done.landed, [out.join("packed")]);
        let names: Vec<String> = tree(&out.join("packed"))
            .iter()
            .map(|n| n.replace("e\u{301}", "\u{e9}"))
            .collect();
        assert_eq!(
            names,
            [
                "album",
                "album/deep",
                "album/deep/empty",
                "album/hollow",
                "album/noise.bin",
                "caf\u{e9} \u{0928}.txt"
            ],
            "{format:?}"
        );
        assert_eq!(
            fs::read(out.join("packed/album/noise.bin")).unwrap(),
            fs::read(dir.join("album/noise.bin")).unwrap()
        );
        assert!(no_parts(dir.path()));
    }
}

#[test]
fn a_password_protects_and_opens() {
    let dir = sample();
    let made = pack(&dir, Format::Zip, Some("s3cret \u{e9}")).unwrap();
    let listing = list(&made.path, None, &Progress::default()).unwrap();
    assert!(listing.encrypted);
    assert!(listing
        .entries
        .iter()
        .filter(|e| e.kind == Kind::File && e.size != Some(0))
        .all(|e| e.encrypted));
    let raw = fs::read(&made.path).unwrap();
    // The WinZip AES extra field, 256 bit: 0x9901, 7 bytes, version, "AE", strength 3.
    assert!(raw
        .windows(9)
        .any(|w| w[..4] == [0x01, 0x99, 0x07, 0x00] && &w[6..9] == b"AE\x03"));

    let out = dir.dir("out");
    let error = take_out(&made.path, None, &[], &out).unwrap_err();
    assert_eq!(error.code, Code::NeedsPassword, "{error}");
    let error = take_out(&made.path, Some("wrong"), &[], &out).unwrap_err();
    assert_eq!(error.code, Code::WrongPassword, "{error}");
    assert!(tree(&out).is_empty(), "a refused password leaves nothing");
    take_out(&made.path, Some("s3cret \u{e9}"), &[], &out).unwrap();
    assert_eq!(
        fs::read(out.join("packed/album/noise.bin")).unwrap(),
        fs::read(dir.join("album/noise.bin")).unwrap()
    );
}

#[test]
fn only_a_zip_takes_a_password() {
    let dir = sample();
    let error = pack(&dir, Format::TarGz, Some("x")).unwrap_err();
    assert_eq!(error.code, Code::Unsupported);
    assert!(no_parts(dir.path()));
}

#[test]
fn a_second_archive_of_the_same_name_keeps_both() {
    let dir = sample();
    pack(&dir, Format::TarGz, None).unwrap();
    let second = pack(&dir, Format::TarGz, None).unwrap();
    assert_eq!(second.path, dir.join("packed (2).tar.gz"));
}

#[test]
fn an_archive_made_in_the_folder_it_packs_leaves_itself_out() {
    let dir = sample();
    let album = dir.join("album");
    let made = create(
        std::slice::from_ref(&album),
        &album,
        "album",
        Format::Zip,
        None,
        &Progress::default(),
    )
    .unwrap();
    let listing = list(&made.path, None, &Progress::default()).unwrap();
    assert!(listing
        .entries
        .iter()
        .all(|e| !e.path.contains(names::PART_PREFIX)));
}

#[test]
fn a_stop_leaves_no_archive() {
    let dir = sample();
    let progress = Progress::default();
    progress.cancel();
    let error = create(
        &[dir.join("album")],
        dir.path(),
        "x",
        Format::Zip,
        None,
        &progress,
    )
    .unwrap_err();
    assert_eq!(error.code, Code::Cancelled);
    assert!(no_parts(dir.path()));
    assert!(!dir.join("x.zip").exists());
}

#[test]
fn known_formats_list_and_extract() {
    for (name, format) in [
        ("sample-cd.zip", "ZIP"),
        ("sample-streamed.zip", "ZIP"),
        ("sample-copy.7z", "7-Zip"),
        ("sample-lzma2.7z", "7-Zip"),
        ("sample.iso", "ISO"),
        ("tree.zip", "ZIP"),
        ("tree.tar.zst", "TAR"),
        ("dot-rooted.tar", "TAR"),
    ] {
        let dir = TestDir::new();
        let listing = list(&fixture(name), None, &Progress::default()).unwrap();
        assert_eq!(listing.format, format, "{name}");
        assert!(!listing.entries.is_empty(), "{name}");
        let done = take_out(&fixture(name), None, &[], dir.path())
            .unwrap_or_else(|e| panic!("{name}: {e}"));
        assert_eq!(done.landed.len(), 1, "{name}");
        assert!(done.files > 0, "{name}");
        assert!(no_parts(dir.path()), "{name}");
    }
}

#[test]
fn a_selection_comes_out_without_the_way_to_it() {
    let dir = TestDir::new();
    let archive = fixture("tree.zip");
    let listing = list(&archive, None, &Progress::default()).unwrap();
    let top = children(&listing, "");
    assert!(top
        .iter()
        .any(|e| e.path == "implicit" && e.kind == Kind::Folder));
    let photos = children(&listing, "photos");
    let year = photos.iter().find(|e| e.path == "photos/2024").unwrap();
    let below = listing
        .entries
        .iter()
        .filter(|e| e.path.starts_with("photos/2024/") && e.kind == Kind::File)
        .count() as u64;
    let done = take_out(
        &archive,
        None,
        &[&year.path, "implicit/child.txt"],
        dir.path(),
    )
    .unwrap();
    assert_eq!(done.files, below + 1);
    assert!(dir.join("2024").is_dir());
    assert!(dir.join("child.txt").is_file());
    assert!(!dir.join("photos").exists());
    let error = take_out(&archive, None, &["phot"], dir.path()).unwrap_err();
    assert_eq!(
        error.code,
        Code::NotFound,
        "a prefix of a name is not a name"
    );
}

#[test]
fn an_archive_that_climbs_out_is_refused_whole() {
    let dir = TestDir::new();
    let inside = dir.dir("a/b");
    let error = take_out(&fixture("hostile/zip-slip.zip"), None, &[], &inside).unwrap_err();
    assert_eq!(error.code, Code::Unsafe);
    assert_eq!(dir.tree(), ["a", "a/b"]);
    // An absolute path is taken as relative, as tar and unzip do.
    let done = take_out(&fixture("hostile/absolute-path.zip"), None, &[], &inside).unwrap();
    assert!(done.landed[0].starts_with(&inside));
}

#[test]
fn a_link_that_leads_outside_is_not_made() {
    let dir = TestDir::new();
    let result = take_out(
        &fixture("hostile/symlink-escape.tar"),
        None,
        &[],
        dir.path(),
    );
    if let Ok(done) = result {
        assert!(done.skipped > 0);
    }
    for path in dir.tree() {
        let metadata = dir.join(&path).symlink_metadata().unwrap();
        assert!(!metadata.file_type().is_symlink(), "{path}");
    }
}

#[cfg(unix)]
#[test]
fn links_inside_and_second_names_come_out() {
    let dir = TestDir::new();
    take_out(&fixture("tree.tar.zst"), None, &[], dir.path()).unwrap();
    let root = dir.join(&dir.tree()[0]);
    assert_eq!(
        fs::read_link(root.join("docs/link-to-readme")).unwrap(),
        Path::new("../readme.txt")
    );
    assert_eq!(
        fs::read(root.join("bin/hard-to-guide")).unwrap(),
        fs::read(root.join("docs/guide.md")).unwrap()
    );
}

#[test]
fn damage_is_reported_and_leaves_nothing() {
    for name in [
        "crc-bad.zip",
        "crc-bad.7z",
        "inflate-bad.zip",
        "solid-bad.7z",
    ] {
        let dir = TestDir::new();
        let error = take_out(&fixture(name), None, &[], dir.path()).unwrap_err();
        assert_eq!(error.code, Code::Damaged, "{name}: {error}");
        assert!(dir.tree().is_empty(), "{name}");
    }
}

#[test]
fn an_encrypted_7z_says_it_cannot_be_opened() {
    let error = list(
        &fixture("sample-encrypted-header.7z"),
        None,
        &Progress::default(),
    )
    .unwrap_err();
    assert_eq!(error.code, Code::Unsupported, "{error}");
}

#[test]
fn a_file_that_is_no_archive_is_unsupported() {
    let dir = TestDir::new();
    let text = dir.write("notes.txt", b"just some text, nothing packed about it");
    let error = list(&text, None, &Progress::default()).unwrap_err();
    assert_eq!(error.code, Code::Unsupported, "{error}");
    let error = list(dir.path(), None, &Progress::default()).unwrap_err();
    assert_eq!(error.code, Code::Unsupported, "{error}");
}

#[test]
fn an_archive_larger_than_the_free_space_is_stopped() {
    let dir = sample();
    let made = pack(&dir, Format::Zip, None).unwrap();
    let out = dir.dir("out");
    let error = extract(
        &Request {
            archive: &made.path,
            password: None,
            only: &[],
            folder: &out,
            free_bytes: Some(64 * 1024 * 1024 + 1000),
        },
        &Progress::default(),
    )
    .unwrap_err();
    assert_eq!(error.code, Code::NoSpace);
    assert!(tree(&out).is_empty());
}

#[test]
fn a_dos_name_is_decoded() {
    let listing = list(&fixture("legacy-cp437.zip"), None, &Progress::default()).unwrap();
    assert_eq!(listing.entries[0].path, "caf\u{e9}.txt");
}

#[test]
fn one_compressed_file_opens_under_its_own_name() {
    let dir = TestDir::new();
    let inner = dir.write("notes.txt", b"hello hello hello");
    let made = create(
        std::slice::from_ref(&inner),
        dir.path(),
        "t",
        Format::TarGz,
        None,
        &Progress::default(),
    )
    .unwrap();
    // A gzip stream whose content is no archive: gzip of text, stored block, made by hand.
    let text = b"hello hello hello";
    let mut gz = vec![0x1f, 0x8b, 8, 0, 0, 0, 0, 0, 0, 3, 1];
    gz.extend((text.len() as u16).to_le_bytes());
    gz.extend((!(text.len() as u16)).to_le_bytes());
    gz.extend(text);
    gz.extend(crc32(text).to_le_bytes());
    gz.extend((text.len() as u32).to_le_bytes());
    let single = dir.write("in/letter.txt.gz", &gz);
    let listing = list(&single, None, &Progress::default()).unwrap();
    assert_eq!(listing.entries[0].path, "letter.txt");
    let done = take_out(&single, None, &[], &dir.join("in")).unwrap();
    assert_eq!(done.landed, [dir.join("in/letter.txt")]);
    assert_eq!(fs::read(&done.landed[0]).unwrap(), text);
    assert_eq!(
        list(&made.path, None, &Progress::default()).unwrap().format,
        "TAR"
    );
}

fn crc32(data: &[u8]) -> u32 {
    let mut crc = !0u32;
    for byte in data {
        crc ^= u32::from(*byte);
        for _ in 0..8 {
            crc = (crc >> 1) ^ (0xEDB8_8320 & (0u32.wrapping_sub(crc & 1)));
        }
    }
    !crc
}

#[test]
fn stored_paths_are_cleaned() {
    assert_eq!(clean_path("./a//b/").unwrap(), ["a", "b"]);
    assert_eq!(clean_path("/abs/x").unwrap(), ["abs", "x"]);
    assert_eq!(clean_path("C:\\x\\y").unwrap(), ["x", "y"]);
    assert!(clean_path("a/../b").is_err());
    assert!(clean_path("a\\..\\b").is_err());
    assert!(clean_path("./").unwrap().is_empty());
    assert!(clean_path(&"a/".repeat(300)).is_err());
}
