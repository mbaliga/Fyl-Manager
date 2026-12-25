//! Making an archive.

use std::ffi::CStr;
use std::ffi::CString;
use std::fs;
use std::fs::File;
use std::io::Read;
use std::io::Write;
use std::os::raw::c_int;
use std::os::raw::c_void;
use std::path::Path;
use std::path::PathBuf;
use std::time::UNIX_EPOCH;

use super::classify;
use super::reader::Reader;
use super::Kind;
use crate::error::At;
use crate::error::Code;
use crate::error::Error;
use crate::error::Result;
use crate::names;
use crate::pathtext;
use crate::progress::Progress;
use crate::rename;
use crate::sys;
use crate::transfer;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Format {
    Zip,
    TarGz,
    TarXz,
    TarZst,
}

impl Format {
    pub fn extension(self) -> &'static str {
        match self {
            Format::Zip => ".zip",
            Format::TarGz => ".tar.gz",
            Format::TarXz => ".tar.xz",
            Format::TarZst => ".tar.zst",
        }
    }

    pub fn from_name(name: &str) -> Option<Self> {
        match name {
            "zip" => Some(Format::Zip),
            "tar.gz" => Some(Format::TarGz),
            "tar.xz" => Some(Format::TarXz),
            "tar.zst" => Some(Format::TarZst),
            _ => None,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Created {
    pub path: PathBuf,
    pub files: u64,
    /// Pipes, sockets and devices, which no archive can carry.
    pub skipped: u64,
}

/// Packs `sources` into `folder/name` plus the format's extension. The archive is read back in
/// full, with the password, before it gets its name.
pub fn create(
    sources: &[PathBuf],
    folder: &Path,
    name: &str,
    format: Format,
    password: Option<&str>,
    progress: &Progress,
) -> Result<Created> {
    let password = password.filter(|p| !p.is_empty());
    if password.is_some() && format != Format::Zip {
        return Err(Error::new(
            Code::Unsupported,
            "only a ZIP can have a password",
        ));
    }
    let full_name = format!("{name}{}", format.extension());
    names::validate(&full_name)?;
    for source in sources {
        let (items, bytes) = transfer::measure(source, progress);
        progress.add_total(items, bytes);
    }

    let part = folder.join(names::part_name());
    let result = write(sources, &part, format, password, progress)
        .and_then(|written| {
            check(&part, password, &written, progress)?;
            Ok(written)
        })
        .and_then(|written| {
            let path = rename::into_free_name(&part, folder, &full_name, false)?;
            Ok(Created {
                path,
                files: written.files,
                skipped: written.skipped,
            })
        });
    if result.is_err() {
        transfer::remove_own(&part);
    }
    result
}

#[derive(Default)]
struct Written {
    entries: u64,
    files: u64,
    bytes: u64,
    skipped: u64,
}

struct Writer {
    raw: *mut sys::Archive,
    /// Boxed so that its address, which libarchive holds, does not move.
    sink: Box<Sink>,
    _locale: Option<crate::locale::Utf8Locale>,
}

struct Sink {
    file: File,
    failure: Option<std::io::Error>,
}

/// Receives the archive's bytes from libarchive.
unsafe extern "C" fn take(
    _a: *mut sys::Archive,
    client: *mut c_void,
    data: *const c_void,
    len: usize,
) -> isize {
    // SAFETY: `client` is the `Sink` given to `archive_write_open2`, alive as long as the writer
    // and used by one thread; `data` holds `len` readable bytes for the length of this call.
    let (sink, block) = unsafe {
        (
            &mut *client.cast::<Sink>(),
            std::slice::from_raw_parts(data.cast::<u8>(), len),
        )
    };
    match sink.file.write_all(block) {
        Ok(()) => len as isize,
        Err(error) => {
            sink.failure = Some(error);
            -1
        }
    }
}

impl Writer {
    fn open(part: &Path, format: Format, password: Option<&str>) -> Result<Self> {
        let locale = crate::locale::Utf8Locale::enter();
        let file = fs::OpenOptions::new()
            .write(true)
            .create_new(true)
            .open(part)
            .at(part)?;
        // SAFETY: returns a new handle or null, checked next.
        let raw = unsafe { sys::archive_write_new() };
        if raw.is_null() {
            return Err(Error::new(Code::Other, "out of memory"));
        }
        let mut writer = Writer {
            raw,
            sink: Box::new(Sink {
                file,
                failure: None,
            }),
            _locale: locale,
        };
        // SAFETY: a live handle that is not open yet; every string is NUL-terminated and copied by
        // libarchive; the sink outlives the handle (see `Drop`).
        unsafe {
            match format {
                Format::Zip => {
                    writer.check(sys::archive_write_set_format_zip(raw))?;
                    // Names are written as UTF-8 and marked so, whatever this computer speaks.
                    #[cfg(windows)]
                    writer.option(c"zip:hdrcharset=UTF-8")?;
                }
                _ => writer.check(sys::archive_write_set_format_pax_restricted(raw))?,
            }
            match format {
                Format::Zip => {}
                Format::TarGz => writer.check(sys::archive_write_add_filter_gzip(raw))?,
                Format::TarXz => writer.check(sys::archive_write_add_filter_xz(raw))?,
                Format::TarZst => writer.check(sys::archive_write_add_filter_zstd(raw))?,
            }
            writer.check(sys::archive_write_set_bytes_in_last_block(raw, 1))?;
            if let Some(password) = password {
                writer.option(c"zip:encryption=aes256")?;
                let password = CString::new(password)
                    .map_err(|_| Error::new(Code::Other, "the password contains a NUL"))?;
                writer.check(sys::archive_write_set_passphrase(raw, password.as_ptr()))?;
            }
            let client: *mut Sink = &mut *writer.sink;
            writer.check(sys::archive_write_open2(
                raw,
                client.cast::<c_void>(),
                std::ptr::null(),
                Some(take),
                std::ptr::null(),
                std::ptr::null(),
            ))?;
        }
        Ok(writer)
    }

    fn option(&mut self, option: &CStr) -> Result<()> {
        // SAFETY: a live handle and a NUL-terminated string.
        let status = unsafe { sys::archive_write_set_options(self.raw, option.as_ptr()) };
        // A warning here would mean an archive without the protection that was asked for.
        if status == sys::OK {
            Ok(())
        } else {
            Err(Error::new(
                Code::Unsupported,
                "this build cannot protect archives with a password",
            ))
        }
    }

    fn check(&mut self, status: c_int) -> Result<()> {
        if status == sys::OK || status == sys::WARN {
            return Ok(());
        }
        if let Some(failure) = self.sink.failure.take() {
            return Err(failure.into());
        }
        // SAFETY: a live handle; the message is copied.
        let message = unsafe {
            let ptr = sys::archive_error_string(self.raw);
            if ptr.is_null() {
                "the archive cannot be written".to_string()
            } else {
                CStr::from_ptr(ptr).to_string_lossy().into_owned()
            }
        };
        let mut error = classify(&message, false);
        if error.code == Code::Damaged {
            error.code = Code::Other;
        }
        Err(error)
    }

    fn header(
        &mut self,
        name: &str,
        source: &Path,
        kind: Kind,
        metadata: &fs::Metadata,
    ) -> Result<()> {
        // SAFETY: a new entry or null.
        let entry = unsafe { sys::archive_entry_new() };
        if entry.is_null() {
            return Err(Error::new(Code::Other, "out of memory"));
        }
        let result = self.header_into(entry, name, source, kind, metadata);
        // SAFETY: made above, freed once; `archive_write_header` copied what it needs.
        unsafe { sys::archive_entry_free(entry) };
        result
    }

    fn header_into(
        &mut self,
        entry: *mut sys::Entry,
        name: &str,
        source: &Path,
        kind: Kind,
        metadata: &fs::Metadata,
    ) -> Result<()> {
        #[cfg(unix)]
        let nul = |_| Error::new(Code::InvalidName, "a name contains a NUL");
        // SAFETY: `entry` is live; every string is NUL-terminated and copied.
        unsafe {
            #[cfg(unix)]
            {
                let bytes = pathtext::text_to_bytes(name);
                let utf8 = std::str::from_utf8(&bytes).is_ok();
                let bytes = CString::new(bytes).map_err(nul)?;
                if utf8 {
                    sys::archive_entry_set_pathname_utf8(entry, bytes.as_ptr());
                } else {
                    sys::archive_entry_set_pathname(entry, bytes.as_ptr());
                }
            }
            #[cfg(not(unix))]
            {
                if name.contains('\0') {
                    return Err(Error::new(Code::InvalidName, "a name contains a NUL"));
                }
                // The system's own form of a name, which libarchive turns into any other here.
                let name: Vec<u16> = name.encode_utf16().chain([0]).collect();
                sys::archive_entry_copy_pathname_w(entry, name.as_ptr());
            }
            let (kind_bits, size) = match kind {
                Kind::Folder => (sys::TYPE_DIR, 0),
                Kind::Link => (sys::TYPE_LINK, 0),
                _ => (sys::TYPE_FILE, metadata.len()),
            };
            sys::archive_entry_set_filetype(entry, kind_bits);
            sys::archive_entry_set_size(entry, i64::try_from(size).unwrap_or(i64::MAX));
            sys::archive_entry_set_perm(entry, mode_of(metadata, kind));
            if let Some(modified) = metadata
                .modified()
                .ok()
                .and_then(|m| m.duration_since(UNIX_EPOCH).ok())
            {
                sys::archive_entry_set_mtime(entry, modified.as_secs() as i64, 0);
            }
            #[cfg(unix)]
            if kind == Kind::Link {
                use std::os::unix::ffi::OsStrExt;
                let to = fs::read_link(source).at(source)?;
                let to = CString::new(to.as_os_str().as_bytes()).map_err(nul)?;
                sys::archive_entry_set_symlink(entry, to.as_ptr());
            }
            #[cfg(not(unix))]
            let _ = source;
            let status = sys::archive_write_header(self.raw, entry);
            self.check(status)
        }
    }

    fn data(&mut self, mut block: &[u8]) -> Result<()> {
        while !block.is_empty() {
            // SAFETY: a live handle inside an entry, and a readable block of the stated length.
            let written = unsafe {
                sys::archive_write_data(self.raw, block.as_ptr().cast::<c_void>(), block.len())
            };
            match usize::try_from(written) {
                Ok(0) => {
                    return Err(Error::new(
                        Code::Changed,
                        "the file grew while it was packed",
                    ))
                }
                Ok(written) => block = &block[written.min(block.len())..],
                Err(_) => return self.check(sys::FAILED),
            }
        }
        Ok(())
    }

    fn close(mut self) -> Result<()> {
        // SAFETY: a live handle; closing writes the end of the archive through the sink.
        let status = unsafe { sys::archive_write_close(self.raw) };
        self.check(status)?;
        self.sink.file.sync_all()?;
        Ok(())
    }
}

impl Drop for Writer {
    fn drop(&mut self) {
        // SAFETY: made by `archive_write_new`, freed once, before the sink it writes to.
        unsafe {
            sys::archive_write_free(self.raw);
        }
    }
}

#[cfg(unix)]
fn mode_of(metadata: &fs::Metadata, _kind: Kind) -> sys::Mode {
    use std::os::unix::fs::PermissionsExt;
    #[allow(clippy::unnecessary_cast)]
    let mode = (metadata.permissions().mode() & 0o777) as sys::Mode;
    mode
}

#[cfg(not(unix))]
fn mode_of(_metadata: &fs::Metadata, kind: Kind) -> sys::Mode {
    if kind == Kind::Folder {
        0o755
    } else {
        0o644
    }
}

fn write(
    sources: &[PathBuf],
    part: &Path,
    format: Format,
    password: Option<&str>,
    progress: &Progress,
) -> Result<Written> {
    let mut writer = Writer::open(part, format, password)?;
    let mut written = Written::default();
    for source in sources {
        let name = pathtext::name_text(source);
        if name.is_empty() {
            return Err(Error::new(Code::InvalidName, "a whole disk cannot be packed").at(source));
        }
        add(&mut writer, source, &name, part, &mut written, progress)?;
    }
    if written.entries == 0 {
        return Err(Error::new(Code::NotFound, "there is nothing to pack"));
    }
    writer.close()?;
    Ok(written)
}

fn add(
    writer: &mut Writer,
    source: &Path,
    name: &str,
    part: &Path,
    written: &mut Written,
    progress: &Progress,
) -> Result<()> {
    progress.check()?;
    // An archive made inside the folder it packs must not swallow itself.
    if source == part {
        return Ok(());
    }
    let metadata = source.symlink_metadata().at(source)?;
    let kind = metadata.file_type();
    if kind.is_dir() {
        writer
            .header(&format!("{name}/"), source, Kind::Folder, &metadata)
            .map_err(|e| e.at(source))?;
        written.entries += 1;
        let mut names = Vec::new();
        for entry in fs::read_dir(source).at(source)? {
            names.push(entry.at(source)?.file_name());
        }
        names.sort();
        for child in names {
            let child_name = format!("{name}/{}", pathtext::to_text(Path::new(&child)));
            let path = source.join(&child);
            add(writer, &path, &child_name, part, written, progress)?;
        }
    } else if kind.is_file() {
        progress.set_current(&pathtext::name_text(source));
        let mut file = File::open(source).at(source)?;
        // The size as of now, from the file that is open.
        let metadata = file.metadata().at(source)?;
        writer
            .header(name, source, Kind::File, &metadata)
            .map_err(|e| e.at(source))?;
        let mut buffer = vec![0u8; 256 * 1024];
        let mut seen = 0u64;
        loop {
            progress.check()?;
            let read = file.read(&mut buffer).at(source)?;
            if read == 0 {
                break;
            }
            seen += read as u64;
            if seen > metadata.len() {
                break;
            }
            writer.data(&buffer[..read]).map_err(|e| e.at(source))?;
            progress.add_bytes(read as u64);
        }
        if seen != metadata.len() {
            return Err(
                Error::new(Code::Changed, "the file changed while it was packed").at(source),
            );
        }
        written.entries += 1;
        written.files += 1;
        written.bytes += seen;
    } else if kind.is_symlink() && cfg!(unix) {
        writer
            .header(name, source, Kind::Link, &metadata)
            .map_err(|e| e.at(source))?;
        written.entries += 1;
    } else {
        written.skipped += 1;
        progress.add_item();
        return Ok(());
    }
    // SAFETY: a live handle inside the entry the header above started.
    let status = unsafe { sys::archive_write_finish_entry(writer.raw) };
    // For a folder this has been called by the next header already; calling it again is allowed.
    writer.check(status).map_err(|e| e.at(source))?;
    progress.add_item();
    Ok(())
}

/// Reads the whole archive back: every entry there, every byte with a good check sum.
fn check(
    part: &Path,
    password: Option<&str>,
    written: &Written,
    progress: &Progress,
) -> Result<()> {
    let mut reader = Reader::open(part, password)?;
    let mut buffer = vec![0u8; 256 * 1024];
    let (mut entries, mut bytes) = (0u64, 0u64);
    while let Some(entry) = reader.next()? {
        entries += 1;
        if entry.kind != Kind::File {
            continue;
        }
        // An empty file has nothing to encrypt, and libarchive stores it plain.
        if password.is_some() && !entry.encrypted && entry.size != Some(0) {
            return Err(Error::new(
                Code::Other,
                "a file was packed without the password",
            ));
        }
        loop {
            progress.check()?;
            let read = reader.read(&mut buffer)?;
            if read == 0 {
                break;
            }
            bytes += read as u64;
        }
    }
    if (entries, bytes) != (written.entries, written.bytes) {
        return Err(Error::new(
            Code::Damaged,
            "the new archive does not read back",
        ));
    }
    Ok(())
}
