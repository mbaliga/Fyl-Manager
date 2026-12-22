use super::*;
use crate::testdir::tree;
use crate::testdir::TestDir;
use std::cell::Cell;
use std::cell::RefCell;

thread_local! {
    /// Takes the copy-compare-remove path of a move without needing two file systems.
    pub(super) static PRETEND_OTHER_DEVICE: Cell<bool> = const { Cell::new(false) };
}

fn other_device<T>(body: impl FnOnce() -> T) -> T {
    PRETEND_OTHER_DEVICE.with(|pretend| pretend.set(true));
    let result = body();
    PRETEND_OTHER_DEVICE.with(|pretend| pretend.set(false));
    result
}

fn no_trash(path: &Path) -> Result<()> {
    panic!("{} must not be trashed", path.display())
}

fn run(sources: &[&Path], folder: &Path, mode: Mode, on_conflict: OnConflict) -> Vec<Outcome> {
    let sources: Vec<PathBuf> = sources.iter().map(|s| s.to_path_buf()).collect();
    transfer(
        &sources,
        folder,
        mode,
        on_conflict,
        &no_trash,
        &Progress::default(),
    )
    .into_iter()
    .map(|item| item.outcome)
    .collect()
}

fn code(outcome: &Outcome) -> Code {
    match outcome {
        Outcome::Failed(error) => error.code,
        other => panic!("expected a failure, got {other:?}"),
    }
}

fn sample(dir: &TestDir) -> PathBuf {
    dir.write("src/album/one.bin", &vec![7u8; BLOCK + 13]);
    dir.write("src/album/two.txt", b"two");
    dir.write("src/album/empty", b"");
    dir.write("src/album/deep/er/three.txt", b"three");
    dir.dir("src/album/hollow");
    dir.join("src/album")
}

const SAMPLE: [&str; 7] = [
    "deep",
    "deep/er",
    "deep/er/three.txt",
    "empty",
    "hollow",
    "one.bin",
    "two.txt",
];

fn parts(root: &Path) -> Vec<String> {
    tree(root)
        .into_iter()
        .filter(|p| p.contains(names::PART_PREFIX))
        .collect()
}

#[test]
fn copies_a_folder_with_everything_in_it() {
    let dir = TestDir::new();
    let album = sample(&dir);
    let to = dir.dir("to");
    let old = SystemTime::UNIX_EPOCH + std::time::Duration::from_secs(1_500_000_000);
    File::options()
        .write(true)
        .open(album.join("two.txt"))
        .unwrap()
        .set_times(fs::FileTimes::new().set_modified(old))
        .unwrap();
    let progress = Progress::default();
    let result = transfer(
        std::slice::from_ref(&album),
        &to,
        Mode::Copy,
        OnConflict::KeepBoth,
        &no_trash,
        &progress,
    );
    assert_eq!(result[0].outcome, Outcome::Done(to.join("album")));
    assert_eq!(tree(&to.join("album")), SAMPLE);
    assert_eq!(tree(&album), SAMPLE);
    assert_eq!(
        fs::read(to.join("album/one.bin")).unwrap(),
        fs::read(album.join("one.bin")).unwrap()
    );
    let landed = to.join("album/two.txt").metadata().unwrap();
    assert_eq!(landed.modified().unwrap(), old);
    let seen = progress.snapshot();
    assert_eq!((seen.done_items, seen.total_items), (8, 8));
    assert_eq!(
        (seen.done_bytes, seen.total_bytes),
        (seen.total_bytes, (BLOCK + 13 + 8) as u64)
    );
    assert!(parts(dir.path()).is_empty());
}

#[test]
fn a_taken_name_keeps_both() {
    let dir = TestDir::new();
    let a = dir.write("a.txt", b"new");
    dir.write("to/a.txt", b"old");
    let to = dir.join("to");
    assert_eq!(
        conflicts(std::slice::from_ref(&a), &to),
        std::slice::from_ref(&a)
    );
    let done = run(&[&a], &to, Mode::Copy, OnConflict::KeepBoth);
    assert_eq!(done, [Outcome::Done(to.join("a (2).txt"))]);
    assert_eq!(fs::read(to.join("a.txt")).unwrap(), b"old");
    assert_eq!(fs::read(to.join("a (2).txt")).unwrap(), b"new");
}

#[test]
fn copying_within_a_folder_makes_a_second_copy_and_moving_does_nothing() {
    let dir = TestDir::new();
    let a = dir.write("a.txt", b"A");
    assert!(conflicts(std::slice::from_ref(&a), dir.path()).is_empty());
    let done = run(&[&a], dir.path(), Mode::Copy, OnConflict::Replace);
    assert_eq!(done, [Outcome::Done(dir.join("a (2).txt"))]);
    let done = run(&[&a], dir.path(), Mode::Move, OnConflict::Replace);
    assert_eq!(done, [Outcome::Skipped]);
    assert_eq!(dir.tree(), ["a (2).txt", "a.txt"]);
}

#[test]
fn skip_touches_nothing() {
    let dir = TestDir::new();
    let a = dir.write("a.txt", b"new");
    dir.write("to/a.txt", b"old");
    for mode in [Mode::Copy, Mode::Move] {
        let done = run(&[&a], &dir.join("to"), mode, OnConflict::Skip);
        assert_eq!(done, [Outcome::Skipped]);
    }
    assert_eq!(dir.tree(), ["a.txt", "to", "to/a.txt"]);
    assert_eq!(fs::read(dir.join("to/a.txt")).unwrap(), b"old");
}

#[test]
fn replace_sends_the_old_item_to_the_trash_after_the_new_one_is_complete() {
    for mode in [Mode::Copy, Mode::Move] {
        let dir = TestDir::new();
        let a = dir.write("a.txt", b"new");
        dir.write("to/a.txt", b"old");
        let bin = dir.dir("bin");
        let trashed = RefCell::new(Vec::new());
        let trash = |path: &Path| {
            assert_eq!(parts(&dir.join("to")).len(), 1, "the new item is ready");
            trashed.borrow_mut().push(path.to_path_buf());
            fs::rename(path, bin.join("a.txt")).at(path)
        };
        let result = transfer(
            std::slice::from_ref(&a),
            &dir.join("to"),
            mode,
            OnConflict::Replace,
            &trash,
            &Progress::default(),
        );
        assert_eq!(result[0].outcome, Outcome::Done(dir.join("to/a.txt")));
        assert_eq!(*trashed.borrow(), [dir.join("to/a.txt")]);
        assert_eq!(fs::read(dir.join("to/a.txt")).unwrap(), b"new");
        assert_eq!(fs::read(bin.join("a.txt")).unwrap(), b"old");
        assert_eq!(a.exists(), mode == Mode::Copy);
    }
}

#[test]
fn a_trash_that_fails_leaves_both_items_where_they_were() {
    for mode in [Mode::Copy, Mode::Move] {
        for far in [false, true] {
            let dir = TestDir::new();
            let a = dir.write("a.txt", b"new");
            dir.write("to/a.txt", b"old");
            let trash = |_: &Path| Err(Error::new(Code::Denied, "no trash here"));
            let work = || {
                transfer(
                    std::slice::from_ref(&a),
                    &dir.join("to"),
                    mode,
                    OnConflict::Replace,
                    &trash,
                    &Progress::default(),
                )
            };
            let result = if far { other_device(work) } else { work() };
            assert_eq!(code(&result[0].outcome), Code::Denied);
            assert_eq!(dir.tree(), ["a.txt", "to", "to/a.txt"]);
            assert_eq!(fs::read(&a).unwrap(), b"new");
            assert_eq!(fs::read(dir.join("to/a.txt")).unwrap(), b"old");
        }
    }
}

#[test]
fn moves_a_folder_on_one_device_and_across_two() {
    for far in [false, true] {
        let dir = TestDir::new();
        let album = sample(&dir);
        let to = dir.dir("to");
        let work = || run(&[&album], &to, Mode::Move, OnConflict::KeepBoth);
        let done = if far { other_device(work) } else { work() };
        assert_eq!(done, [Outcome::Done(to.join("album"))]);
        assert_eq!(tree(&to.join("album")), SAMPLE);
        assert!(!album.exists());
        assert!(parts(dir.path()).is_empty());
    }
}

#[cfg(target_os = "linux")]
#[test]
fn moves_between_two_real_file_systems() {
    use std::os::unix::fs::MetadataExt;
    let here = TestDir::new();
    let shm = Path::new("/dev/shm");
    if !shm.is_dir() || shm.metadata().unwrap().dev() == here.path().metadata().unwrap().dev() {
        return;
    }
    let there = TestDir::under(shm);
    let album = sample(&here);
    let done = run(&[&album], there.path(), Mode::Move, OnConflict::KeepBoth);
    assert_eq!(done, [Outcome::Done(there.join("album"))]);
    assert_eq!(tree(&there.join("album")), SAMPLE);
    assert!(!album.exists());
}

#[test]
fn a_folder_cannot_go_into_itself() {
    let dir = TestDir::new();
    let album = sample(&dir);
    for mode in [Mode::Copy, Mode::Move] {
        for into in [album.clone(), album.join("deep/er")] {
            let done = run(&[&album], &into, mode, OnConflict::KeepBoth);
            assert_eq!(code(&done[0]), Code::IntoItself);
        }
    }
    assert_eq!(tree(&album), SAMPLE);
    // A folder whose name merely starts the same is somewhere else.
    let sibling = dir.dir("src/album two");
    let done = run(&[&album], &sibling, Mode::Copy, OnConflict::KeepBoth);
    assert_eq!(done, [Outcome::Done(sibling.join("album"))]);
}

#[test]
fn replacing_a_folder_with_something_inside_it_is_refused() {
    let dir = TestDir::new();
    let inner = dir.write("a/b/a", b"inner");
    let done = run(&[&inner], dir.path(), Mode::Move, OnConflict::Replace);
    assert_eq!(code(&done[0]), Code::IntoItself);
    assert_eq!(fs::read(&inner).unwrap(), b"inner");
}

#[test]
fn a_stop_leaves_the_source_and_no_part() {
    for mode in [Mode::Copy, Mode::Move] {
        let dir = TestDir::new();
        let album = sample(&dir);
        let to = dir.dir("to");
        let part = to.join(names::part_name());
        let progress = Progress::default();
        progress.cancel();
        let result = other_device(|| {
            transfer(
                std::slice::from_ref(&album),
                &to,
                mode,
                OnConflict::KeepBoth,
                &no_trash,
                &progress,
            )
        });
        assert_eq!(code(&result[0].outcome), Code::Cancelled);
        assert_eq!(tree(&album), SAMPLE);
        assert!(tree(&to).is_empty());
        assert!(!part.exists());
    }
}

#[test]
fn one_failure_does_not_stop_the_rest() {
    let dir = TestDir::new();
    let gone = dir.join("gone.txt");
    let a = dir.write("a.txt", b"A");
    let to = dir.dir("to");
    let done = run(&[&gone, &a], &to, Mode::Copy, OnConflict::KeepBoth);
    assert_eq!(code(&done[0]), Code::NotFound);
    assert_eq!(done[1], Outcome::Done(to.join("a.txt")));
}

#[test]
fn what_appeared_or_changed_in_the_source_is_not_deleted() {
    let dir = TestDir::new();
    let album = sample(&dir);
    let mut copied = Vec::new();
    let part = dir.join(&names::part_name());
    let progress = Progress::default();
    copy_tree(&album, &part, &mut copied, Mode::Move, &progress).unwrap();
    dir.write("src/album/deep/late.txt", b"late");
    dir.write("src/album/two.txt", b"two, edited");
    let error = remove_copied(&album, &copied).unwrap_err();
    assert_eq!(error.code, Code::Changed);
    assert_eq!(tree(&album), ["deep", "deep/late.txt", "two.txt"]);
    assert_eq!(fs::read(album.join("two.txt")).unwrap(), b"two, edited");
}

#[test]
fn a_copy_that_differs_is_noticed_before_anything_is_removed() {
    let dir = TestDir::new();
    let album = sample(&dir);
    let mut copied = Vec::new();
    let part = dir.join(&names::part_name());
    let progress = Progress::default();
    copy_tree(&album, &part, &mut copied, Mode::Move, &progress).unwrap();
    verify(&album, &part, &copied, &progress).unwrap();
    let mut data = fs::read(part.join("one.bin")).unwrap();
    *data.last_mut().unwrap() ^= 1;
    fs::write(part.join("one.bin"), data).unwrap();
    let error = verify(&album, &part, &copied, &progress).unwrap_err();
    assert_eq!(error.code, Code::Damaged);
}

#[test]
fn cleaning_up_refuses_anything_that_is_not_a_part() {
    let dir = TestDir::new();
    let mine = dir.write("mine.txt", b"keep");
    remove_own(&mine);
    assert!(mine.exists());
}

#[cfg(unix)]
mod unix {
    use super::*;
    use std::os::unix::fs::symlink;
    use std::os::unix::fs::PermissionsExt;

    #[test]
    fn links_travel_as_links_and_their_targets_are_left_alone() {
        for far in [false, true] {
            let dir = TestDir::new();
            let outside = dir.write("outside/keep.txt", b"keep");
            let album = dir.dir("album");
            symlink("../outside", album.join("folder")).unwrap();
            symlink("nowhere", album.join("broken")).unwrap();
            let to = dir.dir("to");
            let work = || run(&[&album], &to, Mode::Move, OnConflict::KeepBoth);
            let done = if far { other_device(work) } else { work() };
            assert_eq!(done, [Outcome::Done(to.join("album"))]);
            let link = fs::read_link(to.join("album/folder")).unwrap();
            assert_eq!(link, Path::new("../outside"));
            assert!(fs::read_link(to.join("album/broken")).is_ok());
            assert!(!album.exists());
            assert_eq!(fs::read(&outside).unwrap(), b"keep");
        }
    }

    #[test]
    fn deleting_a_link_leaves_its_target() {
        let dir = TestDir::new();
        dir.write("real/keep.txt", b"keep");
        symlink(dir.join("real"), dir.join("link")).unwrap();
        delete_forever(&dir.join("link")).unwrap();
        assert_eq!(dir.tree(), ["real", "real/keep.txt"]);
        dir.write("gone/x", b"");
        symlink(dir.join("real"), dir.join("gone/link")).unwrap();
        delete_forever(&dir.join("gone")).unwrap();
        assert_eq!(dir.tree(), ["real", "real/keep.txt"]);
    }

    #[test]
    fn read_only_items_are_copied_with_their_mode() {
        let dir = TestDir::new();
        dir.write("a/run.sh", b"#!/bin/sh");
        fs::set_permissions(dir.join("a/run.sh"), fs::Permissions::from_mode(0o555)).unwrap();
        fs::set_permissions(dir.join("a"), fs::Permissions::from_mode(0o555)).unwrap();
        let to = dir.dir("to");
        let done = run(&[&dir.join("a")], &to, Mode::Copy, OnConflict::KeepBoth);
        assert_eq!(done, [Outcome::Done(to.join("a"))]);
        let mode = |p: &str| dir.join(p).metadata().unwrap().permissions().mode() & 0o777;
        assert_eq!(mode("to/a/run.sh"), 0o555);
        assert_eq!(mode("to/a"), 0o555);
        for folder in ["a", "to/a"] {
            fs::set_permissions(dir.join(folder), fs::Permissions::from_mode(0o755)).unwrap();
        }
    }

    #[test]
    fn a_name_that_is_not_utf8_moves_intact() {
        use std::ffi::OsStr;
        use std::os::unix::ffi::OsStrExt;
        if cfg!(target_vendor = "apple") {
            return; // APFS refuses such names.
        }
        let dir = TestDir::new();
        let name = OsStr::from_bytes(b"caf\xe9.txt");
        let source = dir.path().join(name);
        fs::write(&source, b"x").unwrap();
        let to = dir.dir("to");
        let done = run(&[&source], &to, Mode::Move, OnConflict::KeepBoth);
        assert_eq!(done, [Outcome::Done(to.join(name))]);
        assert!(to.join(name).exists());
    }

    #[test]
    fn a_pipe_fails_the_item_and_leaves_nothing() {
        let dir = TestDir::new();
        dir.write("a/file", b"x");
        let made = std::process::Command::new("mkfifo")
            .arg(dir.join("a/pipe"))
            .status();
        if !made.is_ok_and(|status| status.success()) {
            return;
        }
        let to = dir.dir("to");
        let done = run(&[&dir.join("a")], &to, Mode::Copy, OnConflict::KeepBoth);
        assert_eq!(code(&done[0]), Code::Unsupported);
        assert!(tree(&to).is_empty());
    }
}
