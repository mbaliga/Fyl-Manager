//! The C interface of the Fylz core (`include/fylz.h`): JSON in, JSON out.
//!
//! Answered at once by `fylz_call`:
//!
//! | op | takes | gives |
//! |---|---|---|
//! | `version` | | the core's version |
//! | `list` | `path`, `hidden`, `sort` (`name`, `modified`, `size`, `kind`), `descending` | items |
//! | `describe` | `path` | one item, its class decided by its content, plus `label` |
//! | `mkdir`, `mkfile` | `folder`, `name` | `path` |
//! | `rename` | `path`, `name` | `path` |
//! | `conflicts` | `sources`, `folder` | the names already taken there |
//! | `text` | `path`, `limit` | `text`, `truncated`, `binary` |
//! | `trash_list` | `volumes` | items with `original` and `deleted` |
//! | `archive_open` | `path`, `password` | `id`, `format`, `encrypted`, `truncated`, `count` |
//! | `archive_list` | `id`, `folder`, `sort`, `descending` | items |
//! | `archive_close` | `id` | |
//!
//! Started by `fylz_start`, answered by `fylz_poll`:
//!
//! | op | takes |
//! |---|---|
//! | `transfer` | `sources`, `folder`, `mode` (`copy`, `move`), `conflict` (`both`, `replace`, `skip`) |
//! | `trash`, `delete` | `paths` |
//! | `restore` | `paths` (items in the trash), `volumes` |
//! | `purge` | `paths` (items in the trash), `volumes` |
//! | `empty_trash` | `volumes` |
//! | `extract` | `archive`, `password`, `only`, `folder`, `free` |
//! | `compress` | `sources`, `folder`, `name`, `format`, `password` |
//! | `search` | `folder`, `query`, `hidden`, `limit` |
//! | `measure` | `paths` |

mod call;
mod jobs;
mod json;
mod trash;

use std::ffi::c_char;
use std::ffi::CStr;
use std::ffi::CString;
use std::panic::catch_unwind;

use fylz_files::Code;
use fylz_files::Error;
use fylz_files::Result;
use serde_json::json;
use serde_json::Value;

pub use trash::TrashHook;

fn answer(result: Result<Value>) -> *mut c_char {
    let value = match result {
        Ok(ok) => json!({ "ok": ok }),
        Err(error) => json!({ "error": json::error(&error) }),
    };
    // JSON text escapes a NUL, so this cannot fail; an empty answer would still be valid C.
    CString::new(value.to_string())
        .unwrap_or_default()
        .into_raw()
}

/// SAFETY: `request` must be null or a NUL-terminated string.
unsafe fn parse(request: *const c_char) -> Result<Value> {
    if request.is_null() {
        return Err(Error::new(Code::Other, "no request"));
    }
    // SAFETY: this function's own contract.
    let bytes = unsafe { CStr::from_ptr(request) }.to_bytes();
    serde_json::from_slice(bytes)
        .map_err(|error| Error::new(Code::Other, format!("bad request: {error}")))
}

/// A panic is a bug, but it must not unwind into C++ or Swift.
fn guarded(work: impl FnOnce() -> Result<Value> + std::panic::UnwindSafe) -> Result<Value> {
    catch_unwind(work).unwrap_or_else(|_| Err(Error::new(Code::Other, "internal error")))
}

/// # Safety
/// `request` must be null or a NUL-terminated string.
#[no_mangle]
pub unsafe extern "C" fn fylz_call(request: *const c_char) -> *mut c_char {
    // SAFETY: the caller's contract.
    let request = unsafe { parse(request) };
    answer(guarded(|| call::run(&request?)))
}

/// # Safety
/// `request` must be null or a NUL-terminated string.
#[no_mangle]
pub unsafe extern "C" fn fylz_start(request: *const c_char) -> u64 {
    // SAFETY: the caller's contract.
    jobs::start(unsafe { parse(request) })
}

#[no_mangle]
pub extern "C" fn fylz_poll(job: u64) -> *mut c_char {
    answer(guarded(|| jobs::poll(job)))
}

#[no_mangle]
pub extern "C" fn fylz_cancel(job: u64) {
    jobs::cancel(job);
}

/// # Safety
/// `answer` must be null or a pointer one of the functions above returned, not freed before.
#[no_mangle]
pub unsafe extern "C" fn fylz_free(answer: *mut c_char) {
    if !answer.is_null() {
        // SAFETY: made by `CString::into_raw` in `answer`, given back once.
        drop(unsafe { CString::from_raw(answer) });
    }
}

#[no_mangle]
pub extern "C" fn fylz_set_trash_hook(hook: Option<TrashHook>) {
    trash::set_hook(hook);
}

#[cfg(test)]
mod tests;
