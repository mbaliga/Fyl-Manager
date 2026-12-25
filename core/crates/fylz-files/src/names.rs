//! What a file may be called, and what to call a second one.

use std::path::Path;
use std::path::PathBuf;

use crate::error::Code;
use crate::error::Error;
use crate::error::Result;

/// The prefix of every unfinished write. Listings hide these names and a crashed operation leaves
/// at most these behind.
pub const PART_PREFIX: &str = ".fylz-part-";

pub fn is_part(name: &str) -> bool {
    name.starts_with(PART_PREFIX)
}

/// A name for an unfinished write that no other operation, running or dead, is using.
pub fn part_name() -> String {
    use std::sync::atomic::AtomicU64;
    use std::sync::atomic::Ordering;
    static NEXT: AtomicU64 = AtomicU64::new(0);
    let nanos = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0);
    format!(
        "{PART_PREFIX}{:x}-{:x}-{:x}",
        std::process::id(),
        nanos,
        NEXT.fetch_add(1, Ordering::Relaxed)
    )
}

const WINDOWS_ILLEGAL: [char; 8] = ['\\', ':', '*', '?', '"', '<', '>', '|'];

fn is_windows_device(name: &str) -> bool {
    let stem = name.split('.').next().unwrap_or(name).to_ascii_uppercase();
    matches!(stem.as_str(), "CON" | "PRN" | "AUX" | "NUL")
        || (stem.len() == 4
            && (stem.starts_with("COM") || stem.starts_with("LPT"))
            && stem.ends_with(|c: char| c.is_ascii_digit() && c != '0'))
}

/// Refuses a name the file system cannot hold or that would mean another folder.
pub fn validate(name: &str) -> Result<()> {
    let bad = |detail: &str| Err(Error::new(Code::InvalidName, detail));
    if name.is_empty() || name == "." || name == ".." {
        return bad("the name is empty or reserved");
    }
    if name.contains('/') || name.contains('\0') {
        return bad("a name cannot contain /");
    }
    if is_part(name) {
        return bad("this name is reserved for unfinished copies");
    }
    if name.len() > 255 {
        return bad("the name is too long");
    }
    if cfg!(windows) {
        if name.contains(WINDOWS_ILLEGAL) || name.chars().any(|c| (c as u32) < 32) {
            return bad("a name cannot contain \\ : * ? \" < > |");
        }
        if name.ends_with(' ') || name.ends_with('.') || is_windows_device(name) {
            return bad("Windows reserves this name");
        }
    }
    Ok(())
}

/// `name` made storable on this system: used for names that come out of an archive.
pub fn sanitise(name: &str) -> String {
    let mut out: String = if cfg!(windows) {
        name.chars()
            .map(|c| {
                if (c as u32) < 32 || WINDOWS_ILLEGAL.contains(&c) {
                    '_'
                } else {
                    c
                }
            })
            .collect()
    } else {
        name.to_string()
    };
    if cfg!(windows) {
        if out.ends_with(' ') || out.ends_with('.') {
            out.pop();
            out.push('_');
        }
        if is_windows_device(&out) {
            out.insert(0, '_');
        }
    }
    if is_part(&out) {
        out.insert(0, '_');
    }
    while out.len() > 255 {
        out.pop();
    }
    out
}

/// `report.tar.gz` -> (`report`, `.tar.gz`); `.bashrc` -> (`.bashrc`, ``).
pub fn split_extension(name: &str) -> (&str, &str) {
    let lower = name.to_ascii_lowercase();
    for double in [".tar.gz", ".tar.xz", ".tar.bz2", ".tar.zst", ".tar.lz4"] {
        if lower.ends_with(double) && name.len() > double.len() {
            return name.split_at(name.len() - double.len());
        }
    }
    match name.rfind('.') {
        Some(dot) if dot > 0 && dot + 1 < name.len() => name.split_at(dot),
        _ => (name, ""),
    }
}

/// `folder/name`, or `folder/name (2).ext`, `(3)`, ... whichever is free. A directory keeps its
/// dots: `v1.2` becomes `v1.2 (2)`.
pub fn free_path(folder: &Path, name: &str, is_dir: bool) -> PathBuf {
    let plain = folder.join(crate::pathtext::from_text(name));
    if plain.symlink_metadata().is_err() {
        return plain;
    }
    let (stem, extension) = if is_dir {
        (name, "")
    } else {
        split_extension(name)
    };
    let mut n = 2u64;
    loop {
        let candidate = folder.join(crate::pathtext::from_text(&format!(
            "{stem} ({n}){extension}"
        )));
        if candidate.symlink_metadata().is_err() {
            return candidate;
        }
        n += 1;
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::testdir::TestDir;

    #[test]
    fn splits_double_extensions_and_dotfiles() {
        assert_eq!(split_extension("a.tar.gz"), ("a", ".tar.gz"));
        assert_eq!(split_extension("A.TAR.XZ"), ("A", ".TAR.XZ"));
        assert_eq!(split_extension("photo.jpg"), ("photo", ".jpg"));
        assert_eq!(split_extension(".bashrc"), (".bashrc", ""));
        assert_eq!(split_extension("name."), ("name.", ""));
        assert_eq!(split_extension(".tar.gz"), (".tar", ".gz"));
    }

    #[test]
    fn a_taken_name_gets_a_number_before_its_extension() {
        let dir = TestDir::new();
        dir.write("a.txt", b"1");
        dir.write("a (2).txt", b"2");
        assert_eq!(free_path(dir.path(), "a.txt", false), dir.join("a (3).txt"));
        std::fs::create_dir(dir.join("v1.2")).unwrap();
        assert_eq!(free_path(dir.path(), "v1.2", true), dir.join("v1.2 (2)"));
        assert_eq!(free_path(dir.path(), "new", false), dir.join("new"));
    }

    #[test]
    fn refuses_names_that_mean_somewhere_else() {
        for name in ["", ".", "..", "a/b", "a\0", ".fylz-part-1"] {
            assert_eq!(
                validate(name).unwrap_err().code,
                Code::InvalidName,
                "{name:?}"
            );
        }
        assert!(validate("a name.txt").is_ok());
        assert!(validate(&"x".repeat(256)).is_err());
    }

    #[test]
    fn part_names_are_unique() {
        assert_ne!(part_name(), part_name());
        assert!(is_part(&part_name()));
    }
}
