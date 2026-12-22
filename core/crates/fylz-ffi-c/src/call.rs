//! The operations that answer at once.

use std::collections::HashMap;
use std::sync::Arc;
use std::sync::Mutex;

use fylz_files::archive;
use fylz_files::dir;
use fylz_files::pathtext;
use fylz_files::preview;
use fylz_files::rename;
use fylz_files::transfer;
use fylz_files::Code;
use fylz_files::Error;
use fylz_files::Progress;
use fylz_files::Result;
use serde_json::json;
use serde_json::Value;

use crate::json as j;

type Archives = HashMap<u64, Arc<archive::Listing>>;

static ARCHIVES: Mutex<Option<Archives>> = Mutex::new(None);

pub fn run(request: &Value) -> Result<Value> {
    let hidden = request["hidden"].as_bool().unwrap_or(false);
    match j::text(request, "op")? {
        "version" => Ok(json!(env!("CARGO_PKG_VERSION"))),
        "list" => {
            let mut items = dir::list(&j::path(request, "path")?, hidden)?;
            let (by, descending) = j::sort(request);
            dir::sort(&mut items, by, descending);
            let items: Vec<Value> = items.iter().map(j::item).collect();
            Ok(json!({ "items": items }))
        }
        "describe" => {
            let path = j::path(request, "path")?;
            let item = dir::describe(&path)
                .ok_or_else(|| Error::new(Code::NotFound, "this is gone").at(&path))?;
            let mut row = j::item(&item);
            if !item.is_dir && !item.is_broken {
                row["class"] = json!(preview::class_of_file(&path).name());
                row["label"] = json!(preview::describe(&path));
            }
            Ok(row)
        }
        "mkdir" => landed(rename::create_folder(
            &j::path(request, "folder")?,
            j::text(request, "name")?,
        )),
        "mkfile" => landed(rename::create_file(
            &j::path(request, "folder")?,
            j::text(request, "name")?,
        )),
        "rename" => landed(rename::rename(
            &j::path(request, "path")?,
            j::text(request, "name")?,
        )),
        "conflicts" => {
            let taken =
                transfer::conflicts(&j::paths(request, "sources"), &j::path(request, "folder")?);
            let names: Vec<String> = taken.iter().map(|p| pathtext::name_text(p)).collect();
            Ok(json!({ "names": names }))
        }
        "text" => {
            let limit = request["limit"].as_u64().unwrap_or(512 * 1024);
            let read = preview::read_text(&j::path(request, "path")?, limit)?;
            Ok(json!({
                "text": read.text,
                "truncated": read.truncated,
                "binary": read.binary,
            }))
        }
        #[cfg(all(unix, not(target_vendor = "apple")))]
        "trash_list" => crate::trash::list(request),
        "archive_open" => {
            let path = j::path(request, "path")?;
            let listing = archive::list(&path, j::password(request), &Progress::default())?;
            let answer = json!({
                "format": listing.format,
                "encrypted": listing.encrypted,
                "truncated": listing.truncated,
                "count": listing.entries.len(),
            });
            let id = crate::jobs::next_id();
            with_archives(|all| all.insert(id, Arc::new(listing)));
            let mut answer = answer;
            answer["id"] = json!(id);
            Ok(answer)
        }
        "archive_list" => {
            let id = request["id"].as_u64().unwrap_or(0);
            let listing = with_archives(|all| all.get(&id).cloned())
                .ok_or_else(|| Error::new(Code::NotFound, "this archive is closed"))?;
            let mut entries = archive::children(&listing, request["folder"].as_str().unwrap_or(""));
            let (by, descending) = j::sort(request);
            sort_entries(&mut entries, by, descending);
            let items: Vec<Value> = entries.iter().map(j::entry).collect();
            Ok(json!({ "items": items }))
        }
        "archive_close" => {
            let id = request["id"].as_u64().unwrap_or(0);
            with_archives(|all| all.remove(&id));
            Ok(Value::Null)
        }
        other => Err(Error::new(Code::Other, format!("unknown request: {other}"))),
    }
}

fn landed(result: Result<std::path::PathBuf>) -> Result<Value> {
    result.map(|path| json!({ "path": pathtext::to_text(&path) }))
}

fn with_archives<T>(work: impl FnOnce(&mut Archives) -> T) -> T {
    let mut archives = ARCHIVES.lock().unwrap_or_else(|e| e.into_inner());
    work(archives.get_or_insert_with(HashMap::new))
}

/// The folder order of [dir::sort] for archive entries.
fn sort_entries(entries: &mut Vec<archive::Entry>, by: dir::Sort, descending: bool) {
    let mut rows: Vec<(dir::Item, archive::Entry)> = entries
        .drain(..)
        .map(|entry| {
            let name = entry
                .path
                .rsplit('/')
                .next()
                .unwrap_or_default()
                .to_string();
            let item = dir::Item {
                path: std::path::PathBuf::new(),
                class: preview::class_of(&name),
                name,
                is_dir: entry.kind == archive::Kind::Folder,
                is_link: false,
                is_broken: false,
                is_hidden: false,
                size: entry.size.unwrap_or(0),
                modified: entry.modified.unwrap_or(0),
            };
            (item, entry)
        })
        .collect();
    rows.sort_by(|a, b| dir::order(&a.0, &b.0, by, descending));
    entries.extend(rows.into_iter().map(|(_, entry)| entry));
}
