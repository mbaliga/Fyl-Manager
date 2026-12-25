//! Long operations, each on its own thread.

use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::atomic::AtomicU64;
use std::sync::atomic::Ordering;
use std::sync::Arc;
use std::sync::Mutex;

use fylz_files::archive;
use fylz_files::dir;
use fylz_files::error::Error;
use fylz_files::pathtext;
use fylz_files::transfer;
use fylz_files::transfer::Mode;
use fylz_files::transfer::OnConflict;
use fylz_files::transfer::Outcome;
use fylz_files::Code;
use fylz_files::Progress;
use fylz_files::Result;
use serde_json::json;
use serde_json::Value;

use crate::json as j;
use crate::trash;

#[derive(Default)]
struct Job {
    progress: Progress,
    found: Mutex<Vec<Value>>,
    result: Mutex<Option<Result<Value>>>,
}

static JOBS: Mutex<Option<HashMap<u64, Arc<Job>>>> = Mutex::new(None);
static NEXT: AtomicU64 = AtomicU64::new(1);

pub fn next_id() -> u64 {
    NEXT.fetch_add(1, Ordering::Relaxed)
}

fn lock<T>(mutex: &Mutex<T>) -> std::sync::MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(|e| e.into_inner())
}

pub fn start(request: Result<Value>) -> u64 {
    let id = next_id();
    let job = Arc::new(Job::default());
    lock(&JOBS)
        .get_or_insert_with(HashMap::new)
        .insert(id, job.clone());
    let work = job.clone();
    let spawned = std::thread::Builder::new()
        .name(format!("fylz-job-{id}"))
        // Deep folder trees recurse; the default for a new thread is not generous everywhere.
        .stack_size(8 * 1024 * 1024)
        .spawn(move || {
            let result = crate::guarded(std::panic::AssertUnwindSafe(|| run(&request?, &work)));
            *lock(&work.result) = Some(result);
        });
    if let Err(error) = spawned {
        *lock(&job.result) = Some(Err(error.into()));
    }
    id
}

pub fn cancel(id: u64) {
    if let Some(job) = lock(&JOBS).as_ref().and_then(|jobs| jobs.get(&id)) {
        job.progress.cancel();
    }
}

pub fn poll(id: u64) -> Result<Value> {
    let job = lock(&JOBS)
        .as_ref()
        .and_then(|jobs| jobs.get(&id).cloned())
        .ok_or_else(|| Error::new(Code::NotFound, "no such job"))?;
    // The result before the finds: a job that is done has handed out all of them.
    let result = lock(&job.result).take();
    let found = std::mem::take(&mut *lock(&job.found));
    let seen = job.progress.snapshot();
    let mut answer = json!({
        "done": result.is_some(),
        "found": found,
        "progress": {
            "bytes": seen.done_bytes,
            "of_bytes": seen.total_bytes,
            "items": seen.done_items,
            "of_items": seen.total_items,
            "current": seen.current,
        },
    });
    match result {
        None => {}
        Some(result) => {
            if let Some(jobs) = lock(&JOBS).as_mut() {
                jobs.remove(&id);
            }
            match result {
                Ok(value) => answer["result"] = value,
                Err(error) => answer["error"] = j::error(&error),
            }
        }
    }
    Ok(answer)
}

/// What a job over several items did to each.
#[derive(Default)]
struct Tally {
    landed: Vec<String>,
    failed: Vec<Value>,
    skipped: u64,
}

impl Tally {
    fn failed(&mut self, error: Error) {
        self.failed.push(j::error(&error));
    }

    fn into_value(self) -> Value {
        json!({ "landed": self.landed, "failed": self.failed, "skipped": self.skipped })
    }
}

fn run(request: &Value, job: &Job) -> Result<Value> {
    let progress = &job.progress;
    match j::text(request, "op")? {
        "transfer" => {
            let mode = match j::text(request, "mode")? {
                "copy" => Mode::Copy,
                "move" => Mode::Move,
                other => return Err(Error::new(Code::Other, format!("bad request: {other}"))),
            };
            let on_conflict = match request["conflict"].as_str() {
                Some("replace") => OnConflict::Replace,
                Some("skip") => OnConflict::Skip,
                _ => OnConflict::KeepBoth,
            };
            let results = transfer::transfer(
                &j::paths(request, "sources"),
                &j::path(request, "folder")?,
                mode,
                on_conflict,
                &|path| trash::send(path).map(|_| ()),
                progress,
            );
            let mut tally = Tally::default();
            for item in results {
                match item.outcome {
                    Outcome::Done(path) => tally.landed.push(pathtext::to_text(&path)),
                    Outcome::Skipped => tally.skipped += 1,
                    Outcome::Failed(error) => tally.failed(error),
                }
            }
            Ok(tally.into_value())
        }
        "trash" => each(&j::paths(request, "paths"), progress, |path| {
            trash::send(path).map(|item| item.map(|p| pathtext::to_text(&p)))
        }),
        "delete" => each(&j::paths(request, "paths"), progress, |path| {
            transfer::delete_forever(path).map(|()| None)
        }),
        #[cfg(all(unix, not(target_vendor = "apple")))]
        "restore" => {
            let records = trash::records(request);
            each(&j::paths(request, "paths"), progress, |item| {
                let record = trash::record(item, &records)?;
                fylz_files::trash::restore(&record).map(|p| Some(pathtext::to_text(&p)))
            })
        }
        // Deleting for good from the trash, one item or all of it, so that the records go too.
        #[cfg(all(unix, not(target_vendor = "apple")))]
        "purge" | "empty_trash" => {
            let records = trash::records(request);
            let paths = match j::text(request, "op")? {
                "purge" => j::paths(request, "paths"),
                _ => records.iter().map(|record| record.item.clone()).collect(),
            };
            each(&paths, progress, |item| {
                fylz_files::trash::purge(&trash::record(item, &records)?).map(|()| None)
            })
        }
        "extract" => {
            let archive = j::path(request, "archive")?;
            let done = archive::extract(
                &archive::Request {
                    archive: &archive,
                    password: j::password(request),
                    only: &j::texts(request, "only"),
                    folder: &j::path(request, "folder")?,
                    free_bytes: request["free"].as_u64(),
                },
                progress,
            )?;
            let landed: Vec<String> = done.landed.iter().map(|p| pathtext::to_text(p)).collect();
            Ok(json!({
                "landed": landed,
                "failed": [],
                "skipped": done.skipped,
                "files": done.files,
                "bytes": done.bytes,
            }))
        }
        "compress" => {
            let format = j::text(request, "format")?;
            let format = archive::Format::from_name(format)
                .ok_or_else(|| Error::new(Code::Unsupported, format!("no format {format}")))?;
            let made = archive::create(
                &j::paths(request, "sources"),
                &j::path(request, "folder")?,
                j::text(request, "name")?,
                format,
                j::password(request),
                progress,
            )?;
            Ok(json!({
                "landed": [pathtext::to_text(&made.path)],
                "failed": [],
                "skipped": made.skipped,
                "files": made.files,
            }))
        }
        "search" => {
            dir::search(
                &j::path(request, "folder")?,
                j::text(request, "query")?,
                request["hidden"].as_bool().unwrap_or(false),
                request["limit"].as_u64().unwrap_or(1000) as usize,
                progress,
                &mut |item| lock(&job.found).push(j::item(&item)),
            )?;
            Ok(Value::Null)
        }
        "measure" => {
            let (mut items, mut bytes) = (0, 0);
            for path in j::paths(request, "paths") {
                let (i, b) = transfer::measure(&path, progress);
                items += i;
                bytes += b;
            }
            progress.check()?;
            Ok(json!({ "items": items, "bytes": bytes }))
        }
        other => Err(Error::new(Code::Other, format!("unknown job: {other}"))),
    }
}

/// The same work on every path; one failure does not stop the rest, a stop does.
fn each(
    paths: &[PathBuf],
    progress: &Progress,
    mut work: impl FnMut(&std::path::Path) -> Result<Option<String>>,
) -> Result<Value> {
    progress.add_total(paths.len() as u64, 0);
    let mut tally = Tally::default();
    for path in paths {
        if progress.is_cancelled() {
            tally.failed(Error::cancelled());
            break;
        }
        progress.set_current(&pathtext::name_text(path));
        match work(path) {
            Ok(landed) => tally.landed.extend(landed),
            Err(error) => tally.failed(error.at(path)),
        }
        progress.add_item();
    }
    Ok(tally.into_value())
}
