//! Archives: look inside, take out, put together.
//!
//! Reading covers ZIP, 7-Zip, RAR, TAR, CPIO, ISO, CAB, LHA and AR, through gzip, bzip2, xz, lzma,
//! lzip, zstd, lz4 and compress, plus a single compressed file such as `notes.txt.gz`. Writing
//! makes ZIP (with AES-256 when there is a password) and TAR with gzip, xz or zstd.
//!
//! An archive is a stranger's description of a file tree, so extraction trusts none of it: every
//! entry lands inside one new hidden folder, `..` refuses the whole archive, links are made last
//! and only when they stay inside, and the result appears under its real name only when complete.

mod create;
mod extract;
mod reader;

#[cfg(test)]
#[path = "archive_tests.rs"]
mod tests;

pub use create::create;
pub use create::Created;
pub use create::Format;
pub use extract::extract;
pub use extract::Extracted;
pub use extract::Request;

use std::path::Path;

use crate::error::Code;
use crate::error::Error;
use crate::error::Result;
use crate::progress::Progress;
use reader::Reader;

/// Listing stops here; an archive with more entries says so instead of eating the memory.
pub const MAX_LISTED: usize = 200_000;
const MAX_DEPTH: usize = 256;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Kind {
    File,
    Folder,
    Link,
    /// Another name for a file stored earlier in the archive.
    HardLink,
    Special,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Entry {
    /// Clean path inside the archive: `/` between names, no leading or trailing one.
    pub path: String,
    pub kind: Kind,
    pub size: Option<u64>,
    pub modified: Option<i64>,
    pub encrypted: bool,
    pub link: Option<String>,
    pub mode: u32,
    /// The stored path tried to leave the archive's folder.
    pub is_unsafe: bool,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Listing {
    pub format: String,
    pub entries: Vec<Entry>,
    pub encrypted: bool,
    pub truncated: bool,
}

/// Reads the table of contents.
pub fn list(archive: &Path, password: Option<&str>, progress: &Progress) -> Result<Listing> {
    let mut reader = Reader::open(archive, password)?;
    let mut listing = Listing {
        format: String::new(),
        entries: Vec::new(),
        encrypted: false,
        truncated: false,
    };
    while let Some(entry) = reader.next()? {
        progress.check()?;
        if entry.path.is_empty() {
            continue; // the archive's own root, `./`
        }
        if listing.entries.len() == MAX_LISTED {
            listing.truncated = true;
            break;
        }
        listing.encrypted |= entry.encrypted;
        listing.entries.push(entry);
    }
    listing.format = reader.format_name();
    Ok(listing)
}

/// The names of `folder` inside the archive (`""` for the top), folders that exist only as part of
/// a deeper path included. A path stored twice shows its last version, as extraction would keep.
pub fn children(listing: &Listing, folder: &str) -> Vec<Entry> {
    let mut order: Vec<Entry> = Vec::new();
    let mut seen = std::collections::HashMap::new();
    for entry in &listing.entries {
        let rest = if folder.is_empty() {
            entry.path.as_str()
        } else {
            match entry
                .path
                .strip_prefix(folder)
                .and_then(|r| r.strip_prefix('/'))
            {
                Some(rest) => rest,
                None => continue,
            }
        };
        let (name, deeper) = match rest.split_once('/') {
            Some((name, _)) => (name, true),
            None => (rest, false),
        };
        let row = if deeper {
            Entry {
                path: entry.path[..entry.path.len() - rest.len() + name.len()].to_string(),
                kind: Kind::Folder,
                size: None,
                modified: None,
                encrypted: false,
                link: None,
                mode: 0,
                is_unsafe: false,
            }
        } else {
            entry.clone()
        };
        match seen.get(name) {
            None => {
                seen.insert(name.to_string(), order.len());
                order.push(row);
            }
            Some(&at) if !deeper => order[at] = row,
            Some(_) => {}
        }
    }
    order
}

/// Splits a stored path into names. `Err` for one that climbs out with `..`.
pub(crate) fn clean_path(stored: &str) -> std::result::Result<Vec<&str>, ()> {
    let mut names = Vec::new();
    for name in stored.split(['/', '\\']) {
        match name {
            "" | "." => {}
            ".." => return Err(()),
            // `C:` at the front of a path made on Windows.
            drive if names.is_empty() && drive.len() == 2 && drive.ends_with(':') => {}
            name if name.contains('\0') => return Err(()),
            name => names.push(name),
        }
    }
    if names.len() > MAX_DEPTH {
        return Err(());
    }
    Ok(names)
}

/// Sorts libarchive's messages into something a person can act on.
fn classify(message: &str, encrypted: bool) -> Error {
    let code = if message.contains("Passphrase required") {
        Code::NeedsPassword
    } else if message.contains("Incorrect passphrase") {
        Code::WrongPassword
    } else if message.contains("ncrypt") || message.contains("Unrecognized archive format") {
        // "The file content is encrypted, but currently not supported" and its relatives.
        Code::Unsupported
    } else if encrypted {
        // The old ZIP cipher notices a wrong password only by the check sum at the end.
        Code::WrongPassword
    } else if message.contains("No space left") {
        Code::NoSpace
    } else {
        Code::Damaged
    };
    Error::new(code, message)
}
