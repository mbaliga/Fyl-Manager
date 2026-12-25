use super::*;
use std::fs;
use std::path::Path;
use std::path::PathBuf;

struct Dir(PathBuf);

impl Dir {
    fn new(name: &str) -> Self {
        let path = std::env::temp_dir().join(format!("fylz-ffi-{}-{name}", std::process::id()));
        let _ = fs::remove_dir_all(&path);
        fs::create_dir_all(&path).unwrap();
        Dir(path.canonicalize().unwrap())
    }

    fn text(&self, name: &str) -> String {
        fylz_files::pathtext::to_text(&self.0.join(name))
    }
}

impl Drop for Dir {
    fn drop(&mut self) {
        let _ = fs::remove_dir_all(&self.0);
    }
}

fn read(answer: *mut c_char) -> Value {
    // SAFETY: an answer of this crate, freed once.
    unsafe {
        let value = serde_json::from_slice(CStr::from_ptr(answer).to_bytes()).unwrap();
        fylz_free(answer);
        value
    }
}

fn call(request: Value) -> Value {
    let request = CString::new(request.to_string()).unwrap();
    // SAFETY: a NUL-terminated request.
    read(unsafe { fylz_call(request.as_ptr()) })
}

/// Runs a job to its end, collecting what it finds on the way.
fn job(request: Value) -> (Value, Vec<Value>) {
    let request = CString::new(request.to_string()).unwrap();
    // SAFETY: a NUL-terminated request.
    let id = unsafe { fylz_start(request.as_ptr()) };
    assert_ne!(id, 0);
    let mut found = Vec::new();
    loop {
        let mut answer = read(fylz_poll(id))["ok"].take();
        found.append(answer["found"].as_array_mut().unwrap());
        if answer["done"] == true {
            assert!(read(fylz_poll(id))["error"]["code"] == "not_found");
            return (answer, found);
        }
        std::thread::sleep(std::time::Duration::from_millis(2));
    }
}

#[test]
fn a_bad_request_is_an_answer_not_a_crash() {
    // SAFETY: null and NUL-terminated strings are both allowed.
    unsafe {
        assert_eq!(read(fylz_call(std::ptr::null()))["error"]["code"], "other");
        assert_eq!(read(fylz_call(c"{nope".as_ptr()))["error"]["code"], "other");
        fylz_free(std::ptr::null_mut());
    }
    assert_eq!(call(json!({"op": "nope"}))["error"]["code"], "other");
    assert_eq!(call(json!({"op": "list"}))["error"]["code"], "other");
    assert_eq!(job(json!({"op": "nope"})).0["error"]["code"], "other");
    fylz_cancel(12345);
}

#[test]
fn a_folder_is_made_listed_renamed_and_searched() {
    let dir = Dir::new("folder");
    let made = call(json!({"op": "mkdir", "folder": dir.text(""), "name": "new"}));
    assert_eq!(made["ok"]["path"], dir.text("new"));
    call(json!({"op": "mkfile", "folder": dir.text("new"), "name": "a.txt"}));
    let listed = call(json!({"op": "list", "path": dir.text("new")}));
    assert_eq!(listed["ok"]["items"][0]["name"], "a.txt");
    assert_eq!(listed["ok"]["items"][0]["class"], "text");
    let renamed = call(json!({"op": "rename", "path": dir.text("new/a.txt"), "name": "b.txt"}));
    assert_eq!(renamed["ok"]["path"], dir.text("new/b.txt"));
    let gone = call(json!({"op": "describe", "path": dir.text("new/a.txt")}));
    assert_eq!(gone["error"]["code"], "not_found");
    let (_, found) = job(json!({"op": "search", "folder": dir.text(""), "query": "B.t"}));
    assert_eq!(found[0]["path"], dir.text("new/b.txt"));
}

#[test]
fn a_transfer_reports_every_item() {
    let dir = Dir::new("transfer");
    fs::create_dir(dir.0.join("to")).unwrap();
    fs::write(dir.0.join("a"), "A").unwrap();
    fs::write(dir.0.join("to/a"), "old").unwrap();
    let sources = json!([dir.text("a"), dir.text("gone")]);
    let taken = call(json!({"op": "conflicts", "sources": sources, "folder": dir.text("to")}));
    assert_eq!(taken["ok"]["names"], json!(["a"]));
    let (done, _) = job(json!({
        "op": "transfer", "sources": sources, "folder": dir.text("to"),
        "mode": "move", "conflict": "both",
    }));
    let result = &done["result"];
    assert_eq!(result["landed"], json!([dir.text("to/a (2)")]));
    assert_eq!(result["failed"][0]["code"], "not_found");
    assert_eq!(result["failed"][0]["path"], dir.text("gone"));
    assert_eq!(fs::read(dir.0.join("to/a")).unwrap(), b"old");
}

#[test]
fn a_protected_archive_goes_all_the_way_round() {
    let dir = Dir::new("archive");
    fs::create_dir(dir.0.join("in")).unwrap();
    fs::write(dir.0.join("in/secret.txt"), "the secret").unwrap();
    let (made, _) = job(json!({
        "op": "compress", "sources": [dir.text("in")], "folder": dir.text(""),
        "name": "box", "format": "zip", "password": "open",
    }));
    let archive = dir.text("box.zip");
    assert_eq!(made["result"]["landed"], json!([archive]), "{made}");

    let opened = call(json!({"op": "archive_open", "path": archive}))["ok"].take();
    assert_eq!(opened["format"], "ZIP");
    assert_eq!(opened["encrypted"], true);
    let row =
        &call(json!({"op": "archive_list", "id": opened["id"], "folder": "in"}))["ok"]["items"][0];
    assert_eq!(row["name"], "secret.txt");
    assert_eq!(row["encrypted"], true);
    call(json!({"op": "archive_close", "id": opened["id"]}));

    let extract = |password: Value| {
        job(json!({
            "op": "extract", "archive": archive, "folder": dir.text(""),
            "only": ["in/secret.txt"], "password": password,
        }))
        .0
    };
    assert_eq!(extract(Value::Null)["error"]["code"], "needs_password");
    assert_eq!(extract(json!("no"))["error"]["code"], "wrong_password");
    let done = extract(json!("open"));
    assert_eq!(done["result"]["landed"], json!([dir.text("secret.txt")]));
    assert_eq!(fs::read(dir.0.join("secret.txt")).unwrap(), b"the secret");
}

#[cfg(all(unix, not(target_vendor = "apple")))]
#[test]
fn the_trash_gives_back_what_it_took() {
    // One test only sets this, before any other thread of it looks: the trash is global state.
    let dir = Dir::new("trash");
    std::env::set_var("XDG_DATA_HOME", dir.0.join("data"));
    fs::write(dir.0.join("a.txt"), "A").unwrap();
    let (done, _) = job(json!({"op": "trash", "paths": [dir.text("a.txt")]}));
    let item = done["result"]["landed"][0].clone();
    assert!(!dir.0.join("a.txt").exists());
    assert!(Path::new(item.as_str().unwrap()).exists());
    let listed = call(json!({"op": "trash_list", "volumes": []}));
    assert_eq!(listed["ok"]["items"][0]["original"], dir.text("a.txt"));
    let (done, _) = job(json!({"op": "restore", "paths": [item], "volumes": []}));
    assert_eq!(done["result"]["landed"], json!([dir.text("a.txt")]));
    assert_eq!(fs::read(dir.0.join("a.txt")).unwrap(), b"A");
    job(json!({"op": "trash", "paths": [dir.text("a.txt")]}));
    let (done, _) = job(json!({"op": "empty_trash", "volumes": []}));
    assert_eq!(done["result"]["failed"], json!([]));
    let listed = call(json!({"op": "trash_list", "volumes": []}));
    assert_eq!(listed["ok"]["items"], json!([]));
}

#[cfg(not(all(unix, not(target_vendor = "apple"))))]
#[test]
fn the_trash_is_the_systems_and_never_a_plain_delete() {
    unsafe extern "C" fn refuse(_: *const c_char, message: *mut c_char, _: usize) -> i32 {
        // SAFETY: the buffer is 512 bytes.
        unsafe { std::ptr::copy_nonoverlapping(c"no bin".as_ptr(), message, 7) };
        1
    }
    let dir = Dir::new("trash");
    fs::write(dir.0.join("a.txt"), "A").unwrap();
    for hook in [None, Some(refuse as TrashHook)] {
        fylz_set_trash_hook(hook);
        let (done, _) = job(json!({"op": "trash", "paths": [dir.text("a.txt")]}));
        assert_eq!(done["result"]["failed"][0]["path"], dir.text("a.txt"));
        assert_eq!(fs::read(dir.0.join("a.txt")).unwrap(), b"A");
    }
    let _: &Path = &dir.0;
}
