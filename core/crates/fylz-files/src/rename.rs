//! A rename that never replaces what is already there, and the two user actions built on it.

use std::fs;
use std::io;
use std::path::Path;
use std::path::PathBuf;

use crate::error::At;
use crate::error::Code;
use crate::error::Error;
use crate::error::Result;
use crate::names;

/// Renames `from` to `to`, failing with `AlreadyExists` when `to` is taken. `std::fs::rename`
/// silently replaces a file, which is how a race or a stale listing loses data, so nothing in this
/// crate calls it with a destination that could exist.
pub fn no_replace(from: &Path, to: &Path) -> io::Result<()> {
    #[cfg(any(target_os = "linux", target_os = "android", target_vendor = "apple"))]
    {
        match exclusive_rename(from, to) {
            Err(error) if exclusive_unsupported(&error) => {}
            other => return other,
        }
    }
    // A file system without the exclusive rename (FAT, some network and FUSE mounts): check, then
    // rename. The gap between the two is as small as it can be there.
    if to.symlink_metadata().is_ok() {
        return Err(io::ErrorKind::AlreadyExists.into());
    }
    fs::rename(from, to)
}

#[cfg(any(target_os = "linux", target_os = "android", target_vendor = "apple"))]
fn exclusive_unsupported(error: &io::Error) -> bool {
    matches!(
        error.raw_os_error(),
        Some(libc::EINVAL) | Some(libc::ENOSYS) | Some(libc::ENOTSUP)
    )
}

#[cfg(any(target_os = "linux", target_os = "android", target_vendor = "apple"))]
fn exclusive_rename(from: &Path, to: &Path) -> io::Result<()> {
    use std::ffi::CString;
    use std::os::unix::ffi::OsStrExt;
    let from = CString::new(from.as_os_str().as_bytes())?;
    let to = CString::new(to.as_os_str().as_bytes())?;
    // SAFETY: both pointers are NUL-terminated strings that outlive the call.
    let status = unsafe {
        #[cfg(not(target_vendor = "apple"))]
        {
            libc::renameat2(
                libc::AT_FDCWD,
                from.as_ptr(),
                libc::AT_FDCWD,
                to.as_ptr(),
                libc::RENAME_NOREPLACE,
            )
        }
        #[cfg(target_vendor = "apple")]
        {
            libc::renamex_np(from.as_ptr(), to.as_ptr(), libc::RENAME_EXCL)
        }
    };
    if status == 0 {
        Ok(())
    } else {
        Err(io::Error::last_os_error())
    }
}

/// Moves `from` to the first free name for `name` in `folder` and says where it landed.
pub fn into_free_name(from: &Path, folder: &Path, name: &str, is_dir: bool) -> Result<PathBuf> {
    loop {
        let target = names::free_path(folder, name, is_dir);
        match no_replace(from, &target) {
            Ok(()) => return Ok(target),
            // Somebody took the name between the look and the rename: look again.
            Err(error) if error.kind() == io::ErrorKind::AlreadyExists => continue,
            Err(error) => return Err(Error::from(error).at(target)),
        }
    }
}

/// Gives `path` the new name `name` in the same folder.
pub fn rename(path: &Path, name: &str) -> Result<PathBuf> {
    names::validate(name)?;
    let folder = path
        .parent()
        .ok_or_else(|| Error::new(Code::InvalidName, "this has no folder").at(path))?;
    let target = folder.join(crate::pathtext::from_text(name));
    if target == path {
        return Ok(target);
    }
    match no_replace(path, &target) {
        Ok(()) => Ok(target),
        // `photo.JPG` -> `photo.jpg` where the file system ignores case: the taken name is the
        // file itself. Go through a third name.
        Err(error)
            if error.kind() == io::ErrorKind::AlreadyExists
                && differs_in_case_only(path, &target) =>
        {
            let step = folder.join(names::part_name());
            no_replace(path, &step).at(path)?;
            match no_replace(&step, &target) {
                Ok(()) => Ok(target),
                Err(error) => {
                    // A genuinely different file holds the name: put ours back.
                    let _ = no_replace(&step, path);
                    Err(Error::from(error).at(target))
                }
            }
        }
        Err(error) => Err(Error::from(error).at(target)),
    }
}

fn differs_in_case_only(a: &Path, b: &Path) -> bool {
    let lower = |p: &Path| crate::pathtext::name_text(p).to_lowercase();
    lower(a) == lower(b)
}

pub fn create_folder(folder: &Path, name: &str) -> Result<PathBuf> {
    names::validate(name)?;
    let path = folder.join(crate::pathtext::from_text(name));
    fs::create_dir(&path).at(&path)?;
    Ok(path)
}

pub fn create_file(folder: &Path, name: &str) -> Result<PathBuf> {
    names::validate(name)?;
    let path = folder.join(crate::pathtext::from_text(name));
    fs::OpenOptions::new()
        .write(true)
        .create_new(true)
        .open(&path)
        .at(&path)?;
    Ok(path)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::testdir::TestDir;

    #[test]
    fn a_rename_never_replaces() {
        let dir = TestDir::new();
        let a = dir.write("a", b"A");
        let b = dir.write("b", b"B");
        let error = no_replace(&a, &b).unwrap_err();
        assert_eq!(error.kind(), io::ErrorKind::AlreadyExists);
        assert_eq!(fs::read(&a).unwrap(), b"A");
        assert_eq!(fs::read(&b).unwrap(), b"B");
        // An empty folder is what rename(2) would happily replace with another folder.
        let from = dir.dir("from");
        let to = dir.dir("to");
        assert!(no_replace(&from, &to).is_err());
        assert!(from.is_dir());
    }

    #[test]
    fn rename_reports_a_taken_name_and_keeps_both() {
        let dir = TestDir::new();
        let a = dir.write("a.txt", b"A");
        dir.write("b.txt", b"B");
        assert_eq!(rename(&a, "b.txt").unwrap_err().code, Code::Exists);
        assert_eq!(dir.tree(), ["a.txt", "b.txt"]);
        assert_eq!(rename(&a, "../b.txt").unwrap_err().code, Code::InvalidName);
        assert_eq!(rename(&a, "c.txt").unwrap(), dir.join("c.txt"));
        assert_eq!(fs::read(dir.join("c.txt")).unwrap(), b"A");
    }

    #[test]
    fn a_change_of_case_works_everywhere() {
        let dir = TestDir::new();
        let a = dir.write("Photo.JPG", b"A");
        rename(&a, "photo.jpg").unwrap();
        assert_eq!(dir.tree(), ["photo.jpg"]);
    }

    #[cfg(target_os = "linux")]
    #[test]
    fn a_change_of_case_does_not_swallow_another_file() {
        let dir = TestDir::new();
        let a = dir.write("Photo.JPG", b"A");
        dir.write("photo.jpg", b"B");
        assert_eq!(rename(&a, "photo.jpg").unwrap_err().code, Code::Exists);
        assert_eq!(fs::read(&a).unwrap(), b"A");
        assert_eq!(fs::read(dir.join("photo.jpg")).unwrap(), b"B");
        assert_eq!(dir.tree().len(), 2);
    }

    #[test]
    fn new_items_refuse_a_taken_name() {
        let dir = TestDir::new();
        create_folder(dir.path(), "new").unwrap();
        assert_eq!(
            create_folder(dir.path(), "new").unwrap_err().code,
            Code::Exists
        );
        create_file(dir.path(), "n.txt").unwrap();
        assert_eq!(
            create_file(dir.path(), "n.txt").unwrap_err().code,
            Code::Exists
        );
    }
}
