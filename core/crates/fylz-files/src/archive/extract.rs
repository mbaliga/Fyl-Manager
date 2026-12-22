//! Taking things out of an archive.

use std::collections::HashSet;
use std::fs;
use std::fs::File;
use std::io;
use std::io::Write;
use std::path::Path;
use std::path::PathBuf;
use std::time::Duration;
use std::time::SystemTime;

use super::clean_path;
use super::reader::Reader;
use super::Entry;
use super::Kind;
use crate::error::At;
use crate::error::Code;
use crate::error::Error;
use crate::error::Result;
use crate::names;
use crate::pathtext;
use crate::progress::Progress;
use crate::rename;
use crate::transfer::remove_own;

/// Room left on the disk after an extraction, so an archive cannot fill it to the last byte.
const KEEP_FREE: u64 = 64 * 1024 * 1024;

pub struct Request<'a> {
    pub archive: &'a Path,
    pub password: Option<&'a str>,
    /// Paths inside the archive; empty for everything.
    pub only: &'a [String],
    /// The folder the result appears in.
    pub folder: &'a Path,
    /// Free bytes on that disk, when the caller knows.
    pub free_bytes: Option<u64>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Extracted {
    /// What appeared in the folder: one new folder or file for a whole archive, one item for each
    /// one asked for otherwise.
    pub landed: Vec<PathBuf>,
    pub files: u64,
    pub bytes: u64,
    /// Links that lead outside, devices, and links on Windows.
    pub skipped: u64,
}

pub fn extract(request: &Request, progress: &Progress) -> Result<Extracted> {
    let total = request.archive.metadata().at(request.archive)?.len();
    progress.add_total(0, total);
    let part = request.folder.join(names::part_name());
    fs::create_dir(&part).at(request.folder)?;
    let result = fill(request, &part, progress).and_then(|mut done| {
        done.landed = place(request, &part)?;
        Ok(done)
    });
    if result.is_ok() {
        progress.reach_bytes(total);
    }
    remove_own(&part);
    result
}

/// Gives the finished items their real names.
fn place(request: &Request, part: &Path) -> Result<Vec<PathBuf>> {
    let mut tops = Vec::new();
    for entry in fs::read_dir(part).at(part)? {
        tops.push(entry.at(part)?.path());
    }
    tops.sort();
    if request.only.is_empty() && tops.len() != 1 {
        // Many things at the top: keep them together in a folder named after the archive.
        let name = pathtext::name_text(request.archive);
        let stem = names::split_extension(&name).0;
        let stem = if stem == name {
            format!("{stem} (extracted)")
        } else {
            stem.to_string()
        };
        let landed = rename::into_free_name(part, request.folder, &stem, true)?;
        return Ok(vec![landed]);
    }
    let mut landed = Vec::new();
    for top in tops {
        let is_dir = top.symlink_metadata().at(&top)?.is_dir();
        let name = pathtext::name_text(&top);
        landed.push(rename::into_free_name(&top, request.folder, &name, is_dir)?);
    }
    if landed.is_empty() {
        return Err(
            Error::new(Code::NotFound, "the archive holds nothing like that").at(request.archive),
        );
    }
    Ok(landed)
}

struct Tree<'a> {
    root: &'a Path,
    folders: HashSet<PathBuf>,
    files: HashSet<PathBuf>,
    /// Attributes for folders, applied once their content is there.
    folder_attributes: Vec<(PathBuf, Entry)>,
}

fn fill(request: &Request, part: &Path, progress: &Progress) -> Result<Extracted> {
    let mut reader = Reader::open(request.archive, request.password)?;
    let mut tree = Tree {
        root: part,
        folders: HashSet::new(),
        files: HashSet::new(),
        folder_attributes: Vec::new(),
    };
    let mut done = Extracted {
        landed: Vec::new(),
        files: 0,
        bytes: 0,
        skipped: 0,
    };
    let budget = request
        .free_bytes
        .map_or(u64::MAX, |free| free.saturating_sub(KEEP_FREE));
    let mut links: Vec<(PathBuf, String)> = Vec::new();
    let mut buffer = vec![0u8; 256 * 1024];

    while let Some(entry) = reader.next()? {
        progress.check()?;
        progress.reach_bytes(reader.position());
        if entry.is_unsafe {
            return Err(Error::new(
                Code::Unsafe,
                format!("{} points outside the archive", entry.path),
            )
            .at(request.archive));
        }
        let Some(relative) = wanted(&entry.path, request.only) else {
            continue;
        };
        let Some(relative) = storable(relative) else {
            continue; // the archive's own root
        };
        progress.set_current(&pathtext::name_text(&relative));
        match entry.kind {
            Kind::Folder => {
                let path = tree.folder(&relative)?;
                tree.folder_attributes.push((path, entry));
            }
            Kind::File => {
                let (mut file, path) = tree.file(&relative)?;
                loop {
                    progress.check()?;
                    let read = reader.read(&mut buffer).map_err(|e| e.at(&entry.path))?;
                    if read == 0 {
                        break;
                    }
                    done.bytes += read as u64;
                    if done.bytes > budget {
                        return Err(Error::new(
                            Code::NoSpace,
                            "the content is larger than the free space",
                        ));
                    }
                    file.write_all(&buffer[..read]).at(&path)?;
                    progress.reach_bytes(reader.position());
                }
                apply(&entry, &path, Some(&file));
                done.files += 1;
            }
            Kind::HardLink => {
                // The same content stored once: found among what is already out, or lost.
                let target = entry
                    .link
                    .as_deref()
                    .and_then(|link| clean_path(link).ok())
                    .map(|names| names.join("/"));
                let original = target
                    .as_deref()
                    .and_then(|path| wanted(path, request.only))
                    .and_then(storable)
                    .map(|relative| part.join(relative))
                    .filter(|path| tree.files.contains(path));
                match original {
                    Some(original) => {
                        done.bytes += original.metadata().at(&original)?.len();
                        if done.bytes > budget {
                            return Err(Error::new(
                                Code::NoSpace,
                                "the content is larger than the free space",
                            ));
                        }
                        let (mut file, path) = tree.file(&relative)?;
                        let mut from = File::open(&original).at(&original)?;
                        io::copy(&mut from, &mut file).at(&path)?;
                        apply(&entry, &path, Some(&file));
                        done.files += 1;
                    }
                    None => done.skipped += 1,
                }
            }
            Kind::Link => match &entry.link {
                Some(to) if cfg!(unix) && stays_inside(&relative, to) => {
                    links.push((relative, to.clone()));
                }
                _ => done.skipped += 1,
            },
            Kind::Special => done.skipped += 1,
        }
    }

    done.files += tree.links(&links)?;
    // Deepest first: giving a folder its time comes after everything below it is settled.
    for (path, entry) in tree.folder_attributes.iter().rev() {
        apply(entry, path, None);
    }
    Ok(done)
}

/// Where an entry goes relative to the result, or `None` when it was not asked for. Asking for
/// `photos/2024` brings out `2024/...`, not the way to it.
fn wanted<'a>(path: &'a str, only: &[String]) -> Option<&'a str> {
    if only.is_empty() {
        return Some(path);
    }
    only.iter().find_map(|asked| {
        let below = path.strip_prefix(asked.as_str())?;
        if !below.is_empty() && !below.starts_with('/') {
            return None;
        }
        let parent = asked.rfind('/').map_or(0, |slash| slash + 1);
        Some(&path[parent..])
    })
}

/// The path as this system can store it.
fn storable(path: &str) -> Option<PathBuf> {
    let mut out = PathBuf::new();
    for name in path.split('/').filter(|name| !name.is_empty()) {
        out.push(pathtext::from_text(&names::sanitise(name)));
    }
    (!out.as_os_str().is_empty()).then_some(out)
}

/// Whether a link at `at` (relative to the root) with this text ends up below the root.
fn stays_inside(at: &Path, to: &str) -> bool {
    if to.starts_with('/') || to.is_empty() || to.contains('\0') {
        return false;
    }
    let mut depth = at.components().count() as i64 - 1;
    for name in to.split('/') {
        match name {
            "" | "." => {}
            ".." => depth -= 1,
            _ => depth += 1,
        }
        if depth < 0 {
            return false;
        }
    }
    true
}

impl Tree<'_> {
    /// Makes a folder and the ones above it. Everything below the root was made by this pass and
    /// links come last, so no component can be a link that leads elsewhere.
    fn folder(&mut self, relative: &Path) -> Result<PathBuf> {
        let path = self.root.join(relative);
        if !self.folders.contains(&path) {
            fs::create_dir_all(&path).at(&path).map_err(|mut error| {
                if self
                    .root
                    .join(relative)
                    .ancestors()
                    .any(|a| self.files.contains(a))
                {
                    error.code = Code::Damaged; // one name stored as a file and as a folder
                }
                error
            })?;
            self.folders.insert(path.clone());
        }
        Ok(path)
    }

    fn file(&mut self, relative: &Path) -> Result<(File, PathBuf)> {
        if let Some(parent) = relative.parent().filter(|p| !p.as_os_str().is_empty()) {
            self.folder(parent)?;
        }
        let mut path = self.root.join(relative);
        if self.files.contains(&path) {
            // Stored twice: the later one is the newer version.
            fs::remove_file(&path).at(&path)?;
        } else if path.symlink_metadata().is_ok() {
            // `README` and `readme` on a system that sees one name: keep both.
            let name = pathtext::name_text(&path);
            let folder = path.parent().unwrap_or(self.root).to_path_buf();
            path = names::free_path(&folder, &name, false);
        }
        let file = fs::OpenOptions::new()
            .write(true)
            .create_new(true)
            .open(&path)
            .at(&path)?;
        self.files.insert(path.clone());
        Ok((file, path))
    }

    #[cfg(unix)]
    fn links(&mut self, links: &[(PathBuf, String)]) -> Result<u64> {
        // All folders before the first link, so that no folder is made through one.
        for (at, _) in links {
            if let Some(parent) = at.parent().filter(|p| !p.as_os_str().is_empty()) {
                self.folder(parent)?;
            }
        }
        let mut made = 0;
        for (at, to) in links {
            let path = self.root.join(at);
            // A path that is a link by now, or whose parent became one, is left alone.
            let parent = path.parent().unwrap_or(self.root);
            let real = parent.canonicalize().is_ok_and(|real| {
                self.root
                    .canonicalize()
                    .is_ok_and(|root| real == root.join(at.parent().unwrap_or(Path::new(""))))
            });
            if real && path.symlink_metadata().is_err() {
                std::os::unix::fs::symlink(pathtext::from_text(to), &path).at(&path)?;
                made += 1;
            }
        }
        Ok(made)
    }

    #[cfg(not(unix))]
    fn links(&mut self, _links: &[(PathBuf, String)]) -> Result<u64> {
        Ok(0)
    }
}

/// Times and permissions, as far as the system takes them. Set-user-ID and its kind never.
fn apply(entry: &Entry, path: &Path, open: Option<&File>) {
    if let Some(seconds) = entry.modified.and_then(|m| u64::try_from(m).ok()) {
        let when = SystemTime::UNIX_EPOCH.checked_add(Duration::from_secs(seconds));
        if let Some(when) = when {
            let times = fs::FileTimes::new().set_modified(when);
            let _ = match open {
                Some(file) => file.set_times(times),
                None => File::open(path).and_then(|folder| folder.set_times(times)),
            };
        }
    }
    #[cfg(unix)]
    if entry.mode != 0 {
        use std::os::unix::fs::PermissionsExt;
        let own = if open.is_some() { 0o600 } else { 0o700 };
        let mode = entry.mode & 0o777 | own;
        let _ = fs::set_permissions(path, fs::Permissions::from_mode(mode));
    }
}
