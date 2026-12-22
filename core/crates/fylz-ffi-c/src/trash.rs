//! One way to the system trash on every platform.

use std::ffi::c_char;
use std::path::Path;
use std::path::PathBuf;
use std::sync::Mutex;

use fylz_files::Result;
use serde_json::Value;

pub type TrashHook = unsafe extern "C" fn(*const c_char, *mut c_char, usize) -> i32;

static HOOK: Mutex<Option<TrashHook>> = Mutex::new(None);

pub fn set_hook(hook: Option<TrashHook>) {
    *HOOK.lock().unwrap_or_else(|e| e.into_inner()) = hook;
}

/// Sends `path` to the trash; gives the item's place there where the platform tells.
#[cfg(all(unix, not(target_vendor = "apple")))]
pub fn send(path: &Path) -> Result<Option<PathBuf>> {
    let now = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0);
    Ok(Some(fylz_files::trash::trash(path, now)?.item))
}

#[cfg(not(all(unix, not(target_vendor = "apple"))))]
pub fn send(path: &Path) -> Result<Option<PathBuf>> {
    use fylz_files::error::At;
    use fylz_files::pathtext;
    use fylz_files::Code;
    use fylz_files::Error;
    use std::ffi::CString;

    path.symlink_metadata().at(path)?;
    let hook = *HOOK.lock().unwrap_or_else(|e| e.into_inner());
    let hook = hook.ok_or_else(|| Error::new(Code::Other, "there is no trash here").at(path))?;
    let text = CString::new(pathtext::to_text(path))
        .map_err(|_| Error::new(Code::InvalidName, "the path contains a NUL"))?;
    let mut message = [0u8; 512];
    // SAFETY: a NUL-terminated path and a buffer of the stated size, both alive for the call.
    let status = unsafe {
        hook(
            text.as_ptr(),
            message.as_mut_ptr().cast::<c_char>(),
            message.len(),
        )
    };
    if status == 0 {
        return Ok(None);
    }
    let end = message
        .iter()
        .position(|b| *b == 0)
        .unwrap_or(message.len());
    let detail = String::from_utf8_lossy(&message[..end]).into_owned();
    Err(Error::new(Code::Other, detail).at(path))
}

#[cfg(all(unix, not(target_vendor = "apple")))]
pub use linux::*;

#[cfg(all(unix, not(target_vendor = "apple")))]
mod linux {
    use super::*;
    use crate::json;
    use fylz_files::dir;
    use fylz_files::pathtext;
    use fylz_files::trash;
    use fylz_files::trash::Record;
    use fylz_files::Code;
    use fylz_files::Error;
    use serde_json::json;

    pub fn list(request: &Value) -> Result<Value> {
        let items: Vec<Value> = trash::list(&json::paths(request, "volumes"))
            .iter()
            .filter_map(row)
            .collect();
        Ok(json!({ "items": items }))
    }

    fn row(record: &Record) -> Option<Value> {
        let mut row = json::item(&dir::describe(&record.item)?);
        let name = pathtext::name_text(&record.original);
        if row["folder"] == false {
            row["class"] = json!(fylz_files::preview::class_of(&name).name());
        }
        row["name"] = json!(name);
        row["original"] = json!(pathtext::to_text(&record.original));
        row["deleted"] = json!(record.deleted_at);
        Some(row)
    }

    pub fn records(request: &Value) -> Vec<Record> {
        trash::list(&json::paths(request, "volumes"))
    }

    pub fn record(item: &Path, all: &[Record]) -> Result<Record> {
        all.iter()
            .find(|record| record.item == item)
            .cloned()
            .ok_or_else(|| Error::new(Code::NotFound, "this is no longer in the trash").at(item))
    }
}
