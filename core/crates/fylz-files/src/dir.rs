//! What is in a folder, in an order people expect, and finding things by name.

use std::cmp::Ordering;
use std::fs;
use std::fs::Metadata;
use std::path::Path;
use std::path::PathBuf;
use std::time::UNIX_EPOCH;

use crate::error::At;
use crate::error::Result;
use crate::names;
use crate::pathtext;
use crate::preview;
use crate::preview::Class;
use crate::progress::Progress;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Item {
    pub path: PathBuf,
    pub name: String,
    /// True for a link to a folder too: it opens like one.
    pub is_dir: bool,
    pub is_link: bool,
    /// A link whose target is gone.
    pub is_broken: bool,
    pub is_hidden: bool,
    pub size: u64,
    pub modified: i64,
    pub class: Class,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Sort {
    Name,
    Modified,
    Size,
    Kind,
}

pub fn list(folder: &Path, hidden: bool) -> Result<Vec<Item>> {
    let mut items = Vec::new();
    for entry in fs::read_dir(folder).at(folder)? {
        // An entry that vanishes between the listing and the look is simply not there.
        let Ok(entry) = entry else { continue };
        if let Some(item) = describe(&entry.path()) {
            if (hidden || !item.is_hidden) && !names::is_part(&item.name) {
                items.push(item);
            }
        }
    }
    Ok(items)
}

pub fn describe(path: &Path) -> Option<Item> {
    let own = path.symlink_metadata().ok()?;
    let is_link = own.file_type().is_symlink();
    let target = if is_link { path.metadata().ok() } else { None };
    let is_broken = is_link && target.is_none();
    let metadata = target.as_ref().unwrap_or(&own);
    let name = pathtext::name_text(path);
    let is_dir = metadata.is_dir();
    Some(Item {
        path: path.to_path_buf(),
        is_dir,
        is_link,
        is_broken,
        is_hidden: name.starts_with('.') || has_hidden_flag(&own),
        size: if metadata.is_file() {
            metadata.len()
        } else {
            0
        },
        modified: seconds(metadata),
        class: if is_dir {
            Class::Folder
        } else {
            preview::class_of(&name)
        },
        name,
    })
}

fn seconds(metadata: &Metadata) -> i64 {
    metadata
        .modified()
        .ok()
        .and_then(|m| m.duration_since(UNIX_EPOCH).ok())
        .map_or(0, |d| d.as_secs() as i64)
}

#[cfg(windows)]
fn has_hidden_flag(metadata: &Metadata) -> bool {
    use std::os::windows::fs::MetadataExt;
    const HIDDEN: u32 = 0x2;
    const SYSTEM: u32 = 0x4;
    metadata.file_attributes() & (HIDDEN | SYSTEM) != 0
}

#[cfg(not(windows))]
fn has_hidden_flag(_metadata: &Metadata) -> bool {
    false
}

pub fn sort(items: &mut [Item], by: Sort, descending: bool) {
    items.sort_by(|a, b| order(a, b, by, descending));
}

/// Folders first, then by the key, then by name, so that the order never depends on the disk.
pub fn order(a: &Item, b: &Item, by: Sort, descending: bool) -> Ordering {
    b.is_dir.cmp(&a.is_dir).then_with(|| {
        let key = match by {
            Sort::Name => natural(&a.name, &b.name),
            Sort::Modified => a.modified.cmp(&b.modified),
            Sort::Size => a.size.cmp(&b.size),
            Sort::Kind => extension(&a.name).cmp(&extension(&b.name)),
        };
        let key = if descending { key.reverse() } else { key };
        key.then_with(|| natural(&a.name, &b.name))
    })
}

fn extension(name: &str) -> String {
    names::split_extension(name).1.to_lowercase()
}

/// `file2` before `file10`, `b` after `A`, and never a tie between two different names.
pub fn natural(a: &str, b: &str) -> Ordering {
    let fold = |s: &str| -> Vec<char> { s.chars().flat_map(char::to_lowercase).collect() };
    let (x, y) = (fold(a), fold(b));
    let (mut i, mut j) = (0, 0);
    while i < x.len() && j < y.len() {
        if x[i].is_ascii_digit() && y[j].is_ascii_digit() {
            let run =
                |s: &[char], at: usize| s[at..].iter().take_while(|c| c.is_ascii_digit()).count();
            let (n, m) = (run(&x, i), run(&y, j));
            let strip =
                |s: &[char]| -> Vec<char> { s.iter().copied().skip_while(|c| *c == '0').collect() };
            let (p, q) = (strip(&x[i..i + n]), strip(&y[j..j + m]));
            let order = p.len().cmp(&q.len()).then_with(|| p.cmp(&q));
            if order != Ordering::Equal {
                return order;
            }
            i += n;
            j += m;
        } else {
            let order = x[i].cmp(&y[j]);
            if order != Ordering::Equal {
                return order;
            }
            i += 1;
            j += 1;
        }
    }
    (x.len() - i).cmp(&(y.len() - j)).then_with(|| a.cmp(b))
}

/// Everything below `folder` whose name contains every word of `query`, handed out as it is found.
/// Links are listed, never followed. Stops at `limit`.
pub fn search(
    folder: &Path,
    query: &str,
    hidden: bool,
    limit: usize,
    progress: &Progress,
    found: &mut dyn FnMut(Item),
) -> Result<()> {
    let words: Vec<String> = query.split_whitespace().map(str::to_lowercase).collect();
    if words.is_empty() {
        return Ok(());
    }
    let mut left = limit;
    // Near things first: one level at a time.
    let mut level = vec![folder.to_path_buf()];
    while !level.is_empty() {
        let mut next = Vec::new();
        for folder in level {
            progress.check()?;
            // A folder that may not be read has nothing to say about the others.
            let Ok(entries) = fs::read_dir(&folder) else {
                continue;
            };
            for entry in entries.flatten() {
                let name = pathtext::to_text(Path::new(&entry.file_name()));
                if names::is_part(&name) || (!hidden && name.starts_with('.')) {
                    continue;
                }
                let lower = name.to_lowercase();
                if words.iter().all(|word| lower.contains(word)) {
                    if let Some(item) = describe(&entry.path()) {
                        found(item);
                        left -= 1;
                        if left == 0 {
                            return Ok(());
                        }
                    }
                }
                if entry.file_type().is_ok_and(|kind| kind.is_dir()) {
                    next.push(entry.path());
                }
            }
        }
        level = next;
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::testdir::TestDir;

    #[test]
    fn numbers_and_case_sort_the_way_people_read() {
        let mut names = ["b", "file10", "A", "file2", "File1", "a", "file02", "file"];
        names.sort_by(|a, b| natural(a, b));
        assert_eq!(
            names,
            ["A", "a", "b", "file", "File1", "file02", "file2", "file10"]
        );
        assert_ne!(natural("a01", "a1"), Ordering::Equal);
        let huge = "9".repeat(60);
        assert_eq!(natural(&huge, "10"), Ordering::Greater);
    }

    #[test]
    fn a_listing_hides_dotfiles_and_unfinished_copies() {
        let dir = TestDir::new();
        dir.write("a.txt", b"12345");
        dir.write(".secret", b"");
        dir.write(".fylz-part-1", b"");
        dir.dir("folder");
        let names = |hidden| {
            let mut items = list(dir.path(), hidden).unwrap();
            sort(&mut items, Sort::Name, false);
            items.into_iter().map(|i| i.name).collect::<Vec<_>>()
        };
        assert_eq!(names(false), ["folder", "a.txt"]);
        assert_eq!(names(true), ["folder", ".secret", "a.txt"]);
        let items = list(dir.path(), false).unwrap();
        let file = items.iter().find(|i| i.name == "a.txt").unwrap();
        assert_eq!((file.size, file.class), (5, Class::Text));
    }

    #[test]
    fn folders_stay_first_in_every_order() {
        let dir = TestDir::new();
        dir.write("big", &[0; 100]);
        dir.write("small", &[0; 1]);
        dir.dir("zz");
        for by in [Sort::Name, Sort::Modified, Sort::Size, Sort::Kind] {
            for descending in [false, true] {
                let mut items = list(dir.path(), false).unwrap();
                sort(&mut items, by, descending);
                assert_eq!(items[0].name, "zz");
                if by == Sort::Size {
                    assert_eq!(items[1].name, if descending { "big" } else { "small" });
                }
            }
        }
    }

    #[test]
    fn search_goes_deep_and_stops_when_told() {
        let dir = TestDir::new();
        dir.write("Trip Notes.txt", b"");
        dir.write("a/b/c/notes of a trip.md", b"");
        dir.write("a/.hidden/trip notes", b"");
        dir.write("other", b"");
        let run = |query: &str, limit, progress: &Progress| {
            let mut names = Vec::new();
            let result = search(dir.path(), query, false, limit, progress, &mut |item| {
                names.push(item.name)
            });
            (result.is_ok(), names)
        };
        let all = run("notes TRIP", 10, &Progress::default());
        assert_eq!(all.1, ["Trip Notes.txt", "notes of a trip.md"]);
        assert_eq!(run("trip", 1, &Progress::default()).1.len(), 1);
        assert_eq!(run("  ", 10, &Progress::default()).1.len(), 0);
        let stopped = Progress::default();
        stopped.cancel();
        assert!(!run("trip", 10, &stopped).0);
    }

    #[cfg(unix)]
    #[test]
    fn links_say_what_they_lead_to() {
        use std::os::unix::fs::symlink;
        let dir = TestDir::new();
        dir.dir("real");
        symlink("real", dir.join("link")).unwrap();
        symlink("gone", dir.join("broken")).unwrap();
        symlink(".", dir.join("real/loop")).unwrap();
        let link = describe(&dir.join("link")).unwrap();
        assert!(link.is_link && link.is_dir && !link.is_broken);
        let broken = describe(&dir.join("broken")).unwrap();
        assert!(broken.is_link && broken.is_broken && !broken.is_dir);
        let mut count = 0;
        search(
            dir.path(),
            "loop",
            false,
            100,
            &Progress::default(),
            &mut |_| count += 1,
        )
        .unwrap();
        assert_eq!(count, 1, "a loop is not followed");
    }
}
