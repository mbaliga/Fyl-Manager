//! Copy and move.
//!
//! One item at a time, each into a `.fylz-part-*` name in the destination folder that becomes the
//! real name only when the whole item is there. What a user can lose is bounded by construction:
//!
//! - a stop, an error or a crash leaves the source as it was and at most a hidden part behind;
//! - a taken name is kept beside the new item, skipped, or sent to the trash: never overwritten;
//! - a move across devices compares every byte of the copy with the source before removing
//!   anything, and then removes exactly the files it copied. A file added to the source folder
//!   meanwhile stays, and so does a file that changed after it was read.

use std::fs;
use std::fs::File;
use std::fs::Metadata;
use std::fs::OpenOptions;
use std::io;
use std::io::Read;
use std::io::Write;
use std::path::Path;
use std::path::PathBuf;
use std::time::SystemTime;

use crate::error::At;
use crate::error::Code;
use crate::error::Error;
use crate::error::Result;
use crate::names;
use crate::pathtext;
use crate::progress::Progress;
use crate::rename;

const BLOCK: usize = 1024 * 1024;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Mode {
    Copy,
    Move,
}

/// What to do with an item whose name is taken at the destination.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum OnConflict {
    KeepBoth,
    /// The item that is there goes to the trash, then the new one takes its name.
    Replace,
    Skip,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Outcome {
    Done(PathBuf),
    Skipped,
    Failed(Error),
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ItemResult {
    pub source: PathBuf,
    pub outcome: Outcome,
}

/// Sends a path to the system trash. Passed in because on Windows and macOS the system's own
/// trash call lives on the UI side.
pub type TrashFn<'a> = &'a dyn Fn(&Path) -> Result<()>;

/// The sources whose name is already taken in `folder`, leaving out an item that would land on
/// itself (copying within one folder makes a second copy; moving there does nothing).
pub fn conflicts(sources: &[PathBuf], folder: &Path) -> Vec<PathBuf> {
    sources
        .iter()
        .filter(|source| {
            source.file_name().is_some_and(|name| {
                let target = folder.join(name);
                target.symlink_metadata().is_ok() && !same_place(source, &target)
            })
        })
        .cloned()
        .collect()
}

pub fn transfer(
    sources: &[PathBuf],
    folder: &Path,
    mode: Mode,
    on_conflict: OnConflict,
    trash: TrashFn,
    progress: &Progress,
) -> Vec<ItemResult> {
    for source in sources {
        let (items, bytes) = measure(source, progress);
        progress.add_total(items, bytes);
    }
    sources
        .iter()
        .map(|source| {
            progress.set_current(&pathtext::name_text(source));
            let outcome = one(source, folder, mode, on_conflict, trash, progress)
                .unwrap_or_else(|error| Outcome::Failed(error.at(source)));
            ItemResult {
                source: source.clone(),
                outcome,
            }
        })
        .collect()
}

/// Items and bytes below `path`, without following links. Unreadable parts count as nothing here
/// and are reported when the copy reaches them.
pub fn measure(path: &Path, progress: &Progress) -> (u64, u64) {
    let Ok(metadata) = path.symlink_metadata() else {
        return (1, 0);
    };
    if !metadata.is_dir() {
        return (
            1,
            if metadata.is_file() {
                metadata.len()
            } else {
                0
            },
        );
    }
    let mut total = (1, 0);
    if let Ok(entries) = fs::read_dir(path) {
        for entry in entries.flatten() {
            if progress.is_cancelled() {
                break;
            }
            let (items, bytes) = measure(&entry.path(), progress);
            total.0 += items;
            total.1 += bytes;
        }
    }
    total
}

fn one(
    source: &Path,
    folder: &Path,
    mode: Mode,
    on_conflict: OnConflict,
    trash: TrashFn,
    progress: &Progress,
) -> Result<Outcome> {
    progress.check()?;
    let metadata = source.symlink_metadata().at(source)?;
    let name = source
        .file_name()
        .ok_or_else(|| Error::new(Code::InvalidName, "a whole disk cannot be copied this way"))?;
    let name_text = pathtext::to_text(Path::new(name));
    let is_dir = metadata.is_dir();
    if !folder.metadata().at(folder)?.is_dir() {
        return Err(Error::new(Code::NotFound, "the destination is not a folder").at(folder));
    }
    if is_dir && is_inside(folder, source) {
        return Err(Error::new(
            Code::IntoItself,
            "a folder cannot go into itself",
        ));
    }

    let target = folder.join(name);
    let mut replace = false;
    if target.symlink_metadata().is_ok() {
        if same_place(source, &target) {
            if mode == Mode::Move {
                return Ok(Outcome::Skipped);
            }
        } else {
            match on_conflict {
                OnConflict::Skip => return Ok(Outcome::Skipped),
                OnConflict::KeepBoth => {}
                OnConflict::Replace => {
                    // Replacing `a` with `a/b/a` would trash the source together with the target.
                    if is_inside(source, &target) {
                        return Err(Error::new(
                            Code::IntoItself,
                            "this item is inside the folder it would replace",
                        ));
                    }
                    replace = true;
                }
            }
        }
    }

    // `place` is called once the new item is complete, under a hidden name or its old one.
    let place = |ready: &Path| -> Result<PathBuf> {
        if replace && target.symlink_metadata().is_ok() {
            trash(&target)?;
        }
        rename::into_free_name(ready, folder, &name_text, is_dir)
    };

    if mode == Mode::Move {
        // On one device a move is one rename. Ask the destination for that first with a harmless
        // probe rename to the hidden name, so a replaced item goes to the trash only after it is
        // known that the move will work.
        let part = folder.join(names::part_name());
        match same_device_rename(source, &part) {
            Ok(()) => {
                return match place(&part) {
                    Ok(landed) => {
                        let (items, bytes) = measure(&landed, progress);
                        for _ in 0..items {
                            progress.add_item();
                        }
                        progress.add_bytes(bytes);
                        Ok(Outcome::Done(landed))
                    }
                    Err(error) => {
                        rename::no_replace(&part, source).at(&part)?;
                        Err(error)
                    }
                };
            }
            Err(error) if error.kind() == io::ErrorKind::CrossesDevices => {}
            Err(error) => return Err(Error::from(error).at(source)),
        }
    }

    let part = folder.join(names::part_name());
    let mut copied = Vec::new();
    let landed = copy_tree(source, &part, &mut copied, mode, progress)
        .and_then(|()| {
            if mode == Mode::Move {
                verify(source, &part, &copied, progress)
            } else {
                Ok(())
            }
        })
        .and_then(|()| while_writable(&part, &place));
    let landed = match landed {
        Ok(landed) => landed,
        Err(error) => {
            remove_own(&part);
            return Err(error);
        }
    };
    if mode == Mode::Move {
        remove_copied(source, &copied)?;
    }
    Ok(Outcome::Done(landed))
}

/// macOS refuses to rename a folder its owner may not write to, even within one parent. The copy of
/// a read-only folder is ours until it has its name, so it is made writable for that one step.
#[cfg(unix)]
fn while_writable(part: &Path, place: &dyn Fn(&Path) -> Result<PathBuf>) -> Result<PathBuf> {
    use std::os::unix::fs::PermissionsExt;
    let metadata = part.symlink_metadata().at(part)?;
    let mode = metadata.permissions().mode();
    if !metadata.is_dir() || mode & 0o200 != 0 {
        return place(part);
    }
    fs::set_permissions(part, fs::Permissions::from_mode(mode | 0o200)).at(part)?;
    let landed = place(part)?;
    fs::set_permissions(&landed, metadata.permissions()).at(&landed)?;
    Ok(landed)
}

#[cfg(not(unix))]
fn while_writable(part: &Path, place: &dyn Fn(&Path) -> Result<PathBuf>) -> Result<PathBuf> {
    place(part)
}

fn same_device_rename(from: &Path, to: &Path) -> io::Result<()> {
    #[cfg(test)]
    if transfer_tests::PRETEND_OTHER_DEVICE.with(|pretend| pretend.get()) {
        return Err(io::ErrorKind::CrossesDevices.into());
    }
    rename::no_replace(from, to)
}

/// One copied entry, with what its source looked like when it was read.
struct Copied {
    relative: PathBuf,
    is_dir: bool,
    is_file: bool,
    len: u64,
    modified: Option<SystemTime>,
}

fn copy_tree(
    source: &Path,
    target: &Path,
    copied: &mut Vec<Copied>,
    mode: Mode,
    progress: &Progress,
) -> Result<()> {
    copy_entry(source, target, Path::new(""), copied, mode, progress)
}

fn join(root: &Path, relative: &Path) -> PathBuf {
    if relative.as_os_str().is_empty() {
        root.to_path_buf()
    } else {
        root.join(relative)
    }
}

fn copy_entry(
    source_root: &Path,
    target_root: &Path,
    relative: &Path,
    copied: &mut Vec<Copied>,
    mode: Mode,
    progress: &Progress,
) -> Result<()> {
    progress.check()?;
    let source = join(source_root, relative);
    let target = join(target_root, relative);
    let metadata = source.symlink_metadata().at(&source)?;
    let kind = metadata.file_type();
    let record = Copied {
        relative: relative.to_path_buf(),
        is_dir: kind.is_dir(),
        is_file: kind.is_file(),
        len: metadata.len(),
        modified: metadata.modified().ok(),
    };
    if kind.is_symlink() {
        copy_link(&source, &target)?;
        copied.push(record);
    } else if kind.is_dir() {
        fs::create_dir(&target).at(&target)?;
        copied.push(record);
        for entry in fs::read_dir(&source).at(&source)? {
            let name = entry.at(&source)?.file_name();
            let child = relative.join(name);
            copy_entry(source_root, target_root, &child, copied, mode, progress)?;
        }
        // After the children: a read-only folder must be fillable, and filling it moves its time.
        keep_attributes(&metadata, &target, None)?;
    } else if kind.is_file() {
        progress.set_current(&pathtext::name_text(&source));
        copy_file(&source, &target, &metadata, mode, progress)?;
        copied.push(record);
    } else {
        return Err(Error::new(
            Code::Unsupported,
            "a device, pipe or socket cannot be copied",
        )
        .at(source));
    }
    progress.add_item();
    Ok(())
}

fn copy_file(
    source: &Path,
    target: &Path,
    metadata: &Metadata,
    mode: Mode,
    progress: &Progress,
) -> Result<()> {
    let mut input = File::open(source).at(source)?;
    let mut output = OpenOptions::new()
        .write(true)
        .create_new(true)
        .open(target)
        .at(target)?;
    let mut buffer = vec![0u8; BLOCK];
    let mut written = 0u64;
    loop {
        progress.check()?;
        let read = match input.read(&mut buffer) {
            Ok(0) => break,
            Ok(read) => read,
            Err(error) if error.kind() == io::ErrorKind::Interrupted => continue,
            Err(error) => return Err(Error::from(error).at(source)),
        };
        output.write_all(&buffer[..read]).at(target)?;
        written += read as u64;
        progress.add_bytes(read as u64);
    }
    if written != metadata.len() {
        return Err(Error::new(Code::Changed, "the file changed while it was copied").at(source));
    }
    keep_attributes(metadata, target, Some(&output))?;
    // The original of a move is about to be removed: the copy has to be on the disk first.
    if mode == Mode::Move {
        output.sync_all().at(target)?;
    }
    Ok(())
}

/// Permissions and modification time. A file system that cannot hold them (FAT) is no reason to
/// fail a copy whose content is right, so refusals are ignored.
fn keep_attributes(metadata: &Metadata, target: &Path, open: Option<&File>) -> Result<()> {
    if let Ok(modified) = metadata.modified() {
        let times = fs::FileTimes::new().set_modified(modified);
        match open {
            Some(file) => {
                let _ = file.set_times(times);
            }
            None => {
                if let Ok(folder) = File::open(target) {
                    let _ = folder.set_times(times);
                }
            }
        }
    }
    let _ = fs::set_permissions(target, metadata.permissions());
    Ok(())
}

#[cfg(unix)]
fn copy_link(source: &Path, target: &Path) -> Result<()> {
    let to = fs::read_link(source).at(source)?;
    std::os::unix::fs::symlink(to, target).at(target)
}

#[cfg(windows)]
fn copy_link(source: &Path, target: &Path) -> Result<()> {
    let to = fs::read_link(source).at(source)?;
    if source.is_dir() {
        std::os::windows::fs::symlink_dir(to, target).at(target)
    } else {
        std::os::windows::fs::symlink_file(to, target).at(target)
    }
}

/// Compares every copied file with its source, byte by byte.
fn verify(source: &Path, part: &Path, copied: &[Copied], progress: &Progress) -> Result<()> {
    let mut a = vec![0u8; BLOCK];
    let mut b = vec![0u8; BLOCK];
    for item in copied.iter().filter(|item| item.is_file) {
        let from = join(source, &item.relative);
        let to = join(part, &item.relative);
        let mut left = File::open(&from).at(&from)?;
        let mut right = File::open(&to).at(&to)?;
        loop {
            progress.check()?;
            let read = fill(&mut left, &mut a).at(&from)?;
            let same = fill(&mut right, &mut b).at(&to)?;
            if a[..read] != b[..same] {
                return Err(
                    Error::new(Code::Damaged, "the copy does not match the original").at(from),
                );
            }
            if read < BLOCK {
                break;
            }
        }
    }
    Ok(())
}

fn fill(file: &mut File, buffer: &mut [u8]) -> io::Result<usize> {
    let mut filled = 0;
    while filled < buffer.len() {
        match file.read(&mut buffer[filled..]) {
            Ok(0) => break,
            Ok(read) => filled += read,
            Err(error) if error.kind() == io::ErrorKind::Interrupted => {}
            Err(error) => return Err(error),
        }
    }
    Ok(filled)
}

/// Removes from the source exactly what was copied, children first, leaving anything that is new
/// or changed. Never recursive.
fn remove_copied(source: &Path, copied: &[Copied]) -> Result<()> {
    let mut left_behind = None;
    for item in copied.iter().rev() {
        let path = join(source, &item.relative);
        let result = if item.is_dir {
            fs::remove_dir(&path)
        } else {
            let unchanged = path.symlink_metadata().is_ok_and(|now| {
                now.is_file() == item.is_file
                    && now.len() == item.len
                    && now.modified().ok() == item.modified
            });
            if !unchanged {
                left_behind.get_or_insert(path);
                continue;
            }
            remove_link_or_file(&path)
        };
        if result.is_err() {
            left_behind.get_or_insert(path);
        }
    }
    match left_behind {
        None => Ok(()),
        Some(path) => Err(Error::new(
            Code::Changed,
            "copied, but something new or changed was left at the old place",
        )
        .at(path)),
    }
}

fn remove_link_or_file(path: &Path) -> io::Result<()> {
    match fs::remove_file(path) {
        // A Windows link to a folder is removed as a folder.
        Err(error) if cfg!(windows) => fs::remove_dir(path).map_err(|_| error),
        other => other,
    }
}

/// Removes an unfinished write of our own. The name carries the part prefix, so this can never be
/// handed a user's item.
pub(crate) fn remove_own(part: &Path) {
    if !names::is_part(&pathtext::name_text(part)) {
        return;
    }
    let Ok(metadata) = part.symlink_metadata() else {
        return;
    };
    if metadata.is_dir() {
        make_folders_writable(part);
        let _ = fs::remove_dir_all(part);
    } else {
        let _ = fs::remove_file(part);
    }
}

/// A copied read-only folder would refuse the removal of its children.
#[cfg(unix)]
fn make_folders_writable(folder: &Path) {
    use std::os::unix::fs::PermissionsExt;
    let _ = fs::set_permissions(folder, fs::Permissions::from_mode(0o700));
    if let Ok(entries) = fs::read_dir(folder) {
        for entry in entries.flatten() {
            if entry.file_type().is_ok_and(|kind| kind.is_dir()) {
                make_folders_writable(&entry.path());
            }
        }
    }
}

#[cfg(not(unix))]
fn make_folders_writable(_folder: &Path) {}

/// Deletes for good. Only for what is in the trash already, or after the user was asked about a
/// place that has none. Never follows a link.
pub fn delete_forever(path: &Path) -> Result<()> {
    let metadata = path.symlink_metadata().at(path)?;
    if metadata.is_dir() {
        fs::remove_dir_all(path).at(path)
    } else {
        remove_link_or_file(path).at(path)
    }
}

/// Whether both names reach the same item in the same folder. Links are not followed: a link and
/// its target are two items.
fn same_place(a: &Path, b: &Path) -> bool {
    let folder = |p: &Path| p.parent().and_then(|parent| parent.canonicalize().ok());
    let name = |p: &Path| p.file_name().map(|n| n.to_os_string());
    match (folder(a), folder(b)) {
        (Some(x), Some(y)) => x == y && name(a) == name(b),
        _ => a == b,
    }
}

/// Whether `inner` is `outer` or somewhere below it.
fn is_inside(inner: &Path, outer: &Path) -> bool {
    let resolve = |p: &Path| p.canonicalize().unwrap_or_else(|_| p.to_path_buf());
    let outer_metadata = outer.symlink_metadata();
    if outer_metadata.is_ok_and(|m| m.file_type().is_symlink()) {
        return false;
    }
    resolve(inner).starts_with(resolve(outer))
}

#[cfg(test)]
#[path = "transfer_tests.rs"]
mod transfer_tests;
