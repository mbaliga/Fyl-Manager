//! The freedesktop.org Trash specification 1.0, the trash every Linux desktop and the Ubuntu Touch
//! file manager share: `$XDG_DATA_HOME/Trash` for what is on the home device, `$topdir/.Trash/$uid`
//! or `$topdir/.Trash-$uid` for other volumes. An item always goes to a trash on its own device, so
//! trashing and restoring are single renames that cannot be half done.
//!
//! The `info` record is created first, exclusively: that claims the name, so two programs trashing
//! `a.txt` at the same moment cannot take each other's place, and a crash between the two steps
//! leaves a stray record rather than an item nobody can find the origin of.

use std::fs;
use std::io;
use std::io::Write;
use std::os::unix::fs::DirBuilderExt;
use std::os::unix::fs::MetadataExt;
use std::path::Path;
use std::path::PathBuf;

use crate::error::At;
use crate::error::Code;
use crate::error::Error;
use crate::error::Result;
use crate::names;
use crate::pathtext;
use crate::rename;
use crate::transfer;
use crate::trashinfo;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Record {
    /// Where the item was.
    pub original: PathBuf,
    /// Seconds since the epoch, 0 when the record does not say.
    pub deleted_at: i64,
    /// The item in `files/`.
    pub item: PathBuf,
    /// Its record in `info/`.
    pub info: PathBuf,
}

/// A trash directory, and the folder its relative records are relative to.
#[derive(Debug, Clone, PartialEq, Eq)]
struct Bin {
    root: PathBuf,
    topdir: Option<PathBuf>,
}

fn home() -> PathBuf {
    std::env::var_os("HOME")
        .map(PathBuf::from)
        .unwrap_or_else(|| PathBuf::from("/"))
}

fn home_bin() -> Bin {
    let data = std::env::var_os("XDG_DATA_HOME")
        .map(PathBuf::from)
        .filter(|path| path.is_absolute())
        .unwrap_or_else(|| home().join(".local/share"));
    Bin {
        root: data.join("Trash"),
        topdir: None,
    }
}

fn uid() -> u32 {
    // SAFETY: getuid(2) takes nothing, touches no memory and cannot fail.
    unsafe { libc::getuid() }
}

/// The mount point `folder` is under: the highest ancestor on the same device.
fn topdir_of(folder: &Path) -> io::Result<PathBuf> {
    let folder = folder.canonicalize()?;
    let device = folder.metadata()?.dev();
    let mut top = folder.clone();
    while let Some(parent) = top.parent() {
        if parent.metadata()?.dev() != device {
            break;
        }
        top = parent.to_path_buf();
    }
    Ok(top)
}

/// `$topdir/.Trash/$uid` when an administrator set it up the way the specification demands (a real
/// directory with the sticky bit), and only if ours is a real directory we own.
fn shared_bin(topdir: &Path, create: bool) -> Option<PathBuf> {
    const STICKY: u32 = 0o1000;
    let shared = topdir.join(".Trash");
    let metadata = shared.symlink_metadata().ok()?;
    if !metadata.is_dir() || metadata.mode() & STICKY == 0 {
        return None;
    }
    let ours = shared.join(uid().to_string());
    if create && ours.symlink_metadata().is_err() {
        make_private(&ours).ok()?;
    }
    let metadata = ours.symlink_metadata().ok()?;
    (metadata.is_dir() && metadata.uid() == uid()).then_some(ours)
}

fn own_bin(topdir: &Path) -> PathBuf {
    topdir.join(format!(".Trash-{}", uid()))
}

fn make_private(path: &Path) -> io::Result<()> {
    fs::DirBuilder::new()
        .recursive(true)
        .mode(0o700)
        .create(path)
}

/// The bins `path` may go to, best first.
fn bins_for(path: &Path) -> Result<Vec<Bin>> {
    let folder = path
        .parent()
        .ok_or_else(|| Error::new(Code::InvalidName, "a whole disk cannot be trashed").at(path))?;
    let device = path.symlink_metadata().at(path)?.dev();
    let mut bins = Vec::new();
    let home_bin = home_bin();
    // The trash may not exist yet: ask the closest folder above it that does.
    let home_device = home_bin
        .root
        .ancestors()
        .find_map(|ancestor| ancestor.metadata().ok())
        .map(|metadata| metadata.dev());
    if home_device == Some(device) {
        bins.push(home_bin);
    }
    if let Ok(topdir) = topdir_of(folder) {
        let root = shared_bin(&topdir, true).unwrap_or_else(|| own_bin(&topdir));
        bins.push(Bin {
            root,
            topdir: Some(topdir),
        });
    }
    Ok(bins)
}

/// Moves `path` to the trash of its device.
pub fn trash(path: &Path, now: i64) -> Result<Record> {
    let path = std::path::absolute(path).at(path)?;
    let mut last = Error::new(Code::Other, "there is no trash for this place").at(&path);
    for bin in bins_for(&path)? {
        match trash_into(&bin, &path, now) {
            Ok(record) => return Ok(record),
            // Two mounts can share a device number and still refuse a rename between them (bind
            // mounts): the next bin is on the item's own mount.
            Err(error) => last = error.at(&path),
        }
    }
    Err(last)
}

fn trash_into(bin: &Bin, path: &Path, now: i64) -> Result<Record> {
    let files = bin.root.join("files");
    let infos = bin.root.join("info");
    make_private(&files).at(&files)?;
    make_private(&infos).at(&infos)?;

    // The folder is resolved, the item itself is not: a link is trashed as a link.
    let name = path
        .file_name()
        .ok_or_else(|| Error::new(Code::InvalidName, "this has no name"))?;
    let folder = path.parent().unwrap_or(Path::new("/"));
    let recorded = match &bin.topdir {
        None => path.to_path_buf(),
        Some(topdir) => {
            let real = folder.canonicalize().at(folder)?.join(name);
            real.strip_prefix(topdir)
                .map(Path::to_path_buf)
                .unwrap_or(real)
        }
    };
    let contents = trashinfo::format_trashinfo(&recorded, now);

    let name = pathtext::to_text(Path::new(name));
    let (stem, extension) = names::split_extension(&name);
    let mut n = 1u64;
    loop {
        let id = if n == 1 {
            name.clone()
        } else {
            format!("{stem}.{n}{extension}")
        };
        n += 1;
        let item = files.join(pathtext::from_text(&id));
        let info = infos.join(pathtext::from_text(&format!("{id}.trashinfo")));
        let claimed = fs::OpenOptions::new()
            .write(true)
            .create_new(true)
            .open(&info);
        let mut claimed = match claimed {
            Ok(file) => file,
            Err(error) if error.kind() == io::ErrorKind::AlreadyExists => continue,
            // `name.trashinfo` can be too long where `name` was not.
            Err(error) if error.kind() == io::ErrorKind::InvalidFilename && name.len() > 200 => {
                return Err(Error::new(
                    Code::InvalidName,
                    "the name is too long to trash",
                ));
            }
            Err(error) => return Err(Error::from(error).at(info)),
        };
        let moved = claimed
            .write_all(contents.as_bytes())
            .and_then(|()| rename::no_replace(path, &item));
        match moved {
            Ok(()) => {
                return Ok(Record {
                    original: path.to_path_buf(),
                    deleted_at: now,
                    item,
                    info,
                })
            }
            Err(error) => {
                let _ = fs::remove_file(&info);
                // An item without a record already holds this name.
                if error.kind() == io::ErrorKind::AlreadyExists {
                    continue;
                }
                return Err(error.into());
            }
        }
    }
}

/// Everything in the trash: the home bin and the bins of the given volumes (their mount points).
/// Newest first.
pub fn list(volumes: &[PathBuf]) -> Vec<Record> {
    let mut bins = vec![home_bin()];
    for topdir in volumes {
        let topdir = topdir.canonicalize().unwrap_or_else(|_| topdir.clone());
        for root in shared_bin(&topdir, false)
            .into_iter()
            .chain([own_bin(&topdir)])
        {
            let bin = Bin {
                root,
                topdir: Some(topdir.clone()),
            };
            if !bins.contains(&bin) {
                bins.push(bin);
            }
        }
    }
    let mut records: Vec<Record> = bins.iter().flat_map(list_bin).collect();
    records.sort_by(|a, b| (b.deleted_at, &a.original).cmp(&(a.deleted_at, &b.original)));
    records
}

fn list_bin(bin: &Bin) -> Vec<Record> {
    let Ok(entries) = fs::read_dir(bin.root.join("info")) else {
        return Vec::new();
    };
    let mut records = Vec::new();
    for entry in entries.flatten() {
        let info = entry.path();
        let id = pathtext::name_text(&info);
        let Some(id) = id.strip_suffix(".trashinfo") else {
            continue;
        };
        let item = bin.root.join("files").join(pathtext::from_text(id));
        // A record whose item is gone is of no use to anyone.
        if item.symlink_metadata().is_err() {
            continue;
        }
        let Ok(text) = fs::read_to_string(&info) else {
            continue;
        };
        let Ok(fields) = trashinfo::parse_trashinfo(&text) else {
            continue;
        };
        let original = match &bin.topdir {
            Some(topdir) => topdir.join(&fields.path),
            None => fields.path,
        };
        records.push(Record {
            original,
            deleted_at: fields.deletion_date_unix.unwrap_or(0),
            item,
            info,
        });
    }
    records
}

/// Finds the record of an item in `files/`, so callers can name items by path.
pub fn find(item: &Path, volumes: &[PathBuf]) -> Option<Record> {
    list(volumes).into_iter().find(|record| record.item == item)
}

/// Puts an item back where it was. Its folder is made again if it is gone; a name that is taken in
/// the meantime keeps both.
pub fn restore(record: &Record) -> Result<PathBuf> {
    let folder = record
        .original
        .parent()
        .ok_or_else(|| Error::new(Code::InvalidName, "the record names no folder"))?;
    let name = pathtext::name_text(&record.original);
    let is_dir = record.item.symlink_metadata().at(&record.item)?.is_dir();
    fs::create_dir_all(folder).at(folder)?;
    let landed = rename::into_free_name(&record.item, folder, &name, is_dir)?;
    let _ = fs::remove_file(&record.info);
    Ok(landed)
}

/// Deletes an item in the trash for good.
pub fn purge(record: &Record) -> Result<()> {
    transfer::delete_forever(&record.item)?;
    let _ = fs::remove_file(&record.info);
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::testdir::TestDir;
    use std::os::unix::fs::symlink;
    use std::os::unix::fs::PermissionsExt;

    fn bin(dir: &TestDir) -> Bin {
        Bin {
            root: dir.join("bin"),
            topdir: None,
        }
    }

    #[test]
    fn an_item_goes_to_the_trash_and_comes_back() {
        let dir = TestDir::new();
        let file = dir.write("docs/a b.txt", b"A");
        let bin = bin(&dir);
        let record = trash_into(&bin, &file, 1_600_000_000).unwrap();
        assert!(!file.exists());
        assert_eq!(list_bin(&bin), std::slice::from_ref(&record));
        assert_eq!(record.original, file);
        assert_eq!(restore(&record).unwrap(), file);
        assert_eq!(fs::read(&file).unwrap(), b"A");
        assert!(list_bin(&bin).is_empty());
    }

    #[test]
    fn the_same_name_twice_keeps_both() {
        let dir = TestDir::new();
        let bin = bin(&dir);
        let mut records = Vec::new();
        for text in ["one", "two", "three"] {
            let file = dir.write("a.txt", text.as_bytes());
            records.push(trash_into(&bin, &file, 1).unwrap());
        }
        let ids: Vec<_> = records
            .iter()
            .map(|r| pathtext::name_text(&r.item))
            .collect();
        assert_eq!(ids, ["a.txt", "a.2.txt", "a.3.txt"]);
        for (record, text) in records.iter().zip(["one", "two", "three"]) {
            assert_eq!(fs::read(&record.item).unwrap(), text.as_bytes());
        }
    }

    #[test]
    fn a_trashed_link_that_leads_nowhere_is_not_overwritten() {
        let dir = TestDir::new();
        let bin = bin(&dir);
        symlink("nowhere", dir.join("x")).unwrap();
        let first = trash_into(&bin, &dir.join("x"), 1).unwrap();
        // Another program dropped the record but left the item.
        fs::remove_file(&first.info).unwrap();
        let second = trash_into(&bin, &dir.write("x", b"X"), 2).unwrap();
        assert_ne!(first.item, second.item);
        assert_eq!(fs::read_link(&first.item).unwrap(), Path::new("nowhere"));
        assert_eq!(fs::read(&second.item).unwrap(), b"X");
    }

    #[test]
    fn restoring_onto_a_taken_name_keeps_both_and_remakes_the_folder() {
        let dir = TestDir::new();
        let bin = bin(&dir);
        let file = dir.write("docs/a.txt", b"old");
        let record = trash_into(&bin, &file, 1).unwrap();
        fs::remove_dir(dir.join("docs")).unwrap();
        dir.write("docs/a.txt", b"new");
        assert_eq!(restore(&record).unwrap(), dir.join("docs/a (2).txt"));
        assert_eq!(fs::read(dir.join("docs/a.txt")).unwrap(), b"new");
        assert_eq!(fs::read(dir.join("docs/a (2).txt")).unwrap(), b"old");
    }

    #[test]
    fn a_failed_move_leaves_the_item_and_no_record() {
        let dir = TestDir::new();
        let bin = bin(&dir);
        let gone = dir.join("gone.txt");
        assert_eq!(trash_into(&bin, &gone, 1).unwrap_err().code, Code::NotFound);
        assert!(fs::read_dir(dir.join("bin/info")).unwrap().next().is_none());
    }

    #[test]
    fn a_volume_keeps_records_relative_to_itself() {
        let dir = TestDir::new();
        let file = dir.write("photos/a.jpg", b"A");
        let bin = Bin {
            root: dir.join(".Trash-1"),
            topdir: Some(dir.path().to_path_buf()),
        };
        let record = trash_into(&bin, &file, 1).unwrap();
        let text = fs::read_to_string(&record.info).unwrap();
        assert!(text.contains("\nPath=photos/a.jpg\n"), "{text}");
        assert_eq!(list_bin(&bin)[0].original, file);
    }

    #[test]
    fn a_shared_trash_is_trusted_only_when_it_is_safe() {
        let dir = TestDir::new();
        let shared = dir.dir(".Trash");
        assert_eq!(shared_bin(dir.path(), true), None, "no sticky bit");
        fs::set_permissions(&shared, fs::Permissions::from_mode(0o1777)).unwrap();
        let ours = shared.join(uid().to_string());
        assert_eq!(shared_bin(dir.path(), true), Some(ours.clone()));
        assert_eq!(ours.metadata().unwrap().mode() & 0o777, 0o700);
        fs::remove_dir(&ours).unwrap();
        symlink(dir.path(), &ours).unwrap();
        assert_eq!(shared_bin(dir.path(), true), None, "a link");
    }

    #[test]
    fn purging_removes_the_item_and_its_record() {
        let dir = TestDir::new();
        let bin = bin(&dir);
        dir.write("folder/x.txt", b"X");
        let record = trash_into(&bin, &dir.join("folder"), 1).unwrap();
        purge(&record).unwrap();
        assert!(list_bin(&bin).is_empty());
        assert!(!record.item.exists() && !record.info.exists());
    }

    #[test]
    fn trash_finds_a_bin_for_a_real_path() {
        let dir = TestDir::new();
        let file = dir.write("a.txt", b"A");
        let bins = bins_for(&file).unwrap();
        assert!(!bins.is_empty());
        let topdir = bins.last().unwrap().topdir.clone().unwrap();
        assert!(file.starts_with(&topdir));
    }
}
