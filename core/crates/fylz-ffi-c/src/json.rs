//! Between JSON and the core's own types.

use std::path::PathBuf;

use fylz_files::archive;
use fylz_files::dir::Item;
use fylz_files::dir::Sort;
use fylz_files::pathtext;
use fylz_files::Code;
use fylz_files::Error;
use fylz_files::Result;
use serde_json::json;
use serde_json::Value;

pub fn text<'a>(request: &'a Value, key: &str) -> Result<&'a str> {
    request[key]
        .as_str()
        .ok_or_else(|| Error::new(Code::Other, format!("bad request: {key} is missing")))
}

pub fn path(request: &Value, key: &str) -> Result<PathBuf> {
    let text = text(request, key)?;
    if text.is_empty() {
        return Err(Error::new(
            Code::Other,
            format!("bad request: {key} is empty"),
        ));
    }
    Ok(pathtext::from_text(text))
}

pub fn texts(request: &Value, key: &str) -> Vec<String> {
    request[key]
        .as_array()
        .map(|list| {
            list.iter()
                .filter_map(|v| v.as_str())
                .map(str::to_string)
                .collect()
        })
        .unwrap_or_default()
}

pub fn paths(request: &Value, key: &str) -> Vec<PathBuf> {
    texts(request, key)
        .iter()
        .filter(|text| !text.is_empty())
        .map(|text| pathtext::from_text(text))
        .collect()
}

pub fn password(request: &Value) -> Option<&str> {
    request["password"].as_str().filter(|p| !p.is_empty())
}

pub fn sort(request: &Value) -> (Sort, bool) {
    let by = match request["sort"].as_str() {
        Some("modified") => Sort::Modified,
        Some("size") => Sort::Size,
        Some("kind") => Sort::Kind,
        _ => Sort::Name,
    };
    (by, request["descending"].as_bool().unwrap_or(false))
}

pub fn error(error: &Error) -> Value {
    json!({
        "code": error.code.name(),
        "path": error.path.as_deref().map(pathtext::to_text).unwrap_or_default(),
        "detail": error.detail,
    })
}

pub fn item(item: &Item) -> Value {
    json!({
        "path": pathtext::to_text(&item.path),
        "name": item.name,
        "folder": item.is_dir,
        "link": item.is_link,
        "broken": item.is_broken,
        "hidden": item.is_hidden,
        "size": item.size,
        "modified": item.modified,
        "class": item.class.name(),
    })
}

pub fn entry(entry: &archive::Entry) -> Value {
    let name = entry.path.rsplit('/').next().unwrap_or(&entry.path);
    let folder = entry.kind == archive::Kind::Folder;
    json!({
        "path": entry.path,
        "name": name,
        "folder": folder,
        "link": matches!(entry.kind, archive::Kind::Link | archive::Kind::HardLink),
        "broken": false,
        "hidden": false,
        "size": entry.size.unwrap_or(0),
        "modified": entry.modified.unwrap_or(0),
        "class": if folder {
            fylz_files::preview::Class::Folder.name()
        } else {
            fylz_files::preview::class_of(name).name()
        },
        "encrypted": entry.encrypted,
    })
}
