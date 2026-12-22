//! One forward pass over an archive.

use std::ffi::CStr;
use std::ffi::CString;
use std::os::raw::c_char;
use std::os::raw::c_int;
use std::os::raw::c_void;
use std::path::Path;

use super::classify;
use super::clean_path;
use super::Entry;
use super::Kind;
use crate::error::At;
use crate::error::Code;
use crate::error::Error;
use crate::error::Result;
use crate::sys;

const BLOCK: usize = 256 * 1024;

pub struct Reader {
    raw: *mut sys::Archive,
    /// `notes.txt` for `notes.txt.gz`: the one entry of a compressed single file has no name.
    single: Option<String>,
    current_encrypted: bool,
    _locale: Option<crate::locale::Utf8Locale>,
}

impl Reader {
    pub fn open(path: &Path, password: Option<&str>) -> Result<Self> {
        let metadata = path.metadata().at(path)?;
        if !metadata.is_file() {
            return Err(Error::new(Code::Unsupported, "not a file").at(path));
        }
        match Self::open_as(path, password, false) {
            Err(error) if error.code == Code::Unsupported => {
                // Not a known container. A compressed single file still is something to open.
                let single = Self::open_as(path, password, true)?;
                // SAFETY: a live handle.
                if unsafe { sys::archive_filter_code(single.raw, 0) } == 0 {
                    return Err(error.at(path));
                }
                Ok(single)
            }
            other => other.map_err(|error| error.at(path)),
        }
    }

    fn open_as(path: &Path, password: Option<&str>, raw_format: bool) -> Result<Self> {
        let locale = crate::locale::Utf8Locale::enter();
        // SAFETY: returns a new handle or null, checked next.
        let raw = unsafe { sys::archive_read_new() };
        if raw.is_null() {
            return Err(Error::new(Code::Other, "out of memory"));
        }
        let reader = Reader {
            raw,
            single: raw_format.then(|| single_name(path)),
            current_encrypted: false,
            _locale: locale,
        };
        // Named one by one rather than "all": "all" adds filters that start other programs, and
        // mtree, which reads files its text points at. A format that is not built in returns a
        // status that only means it will not be offered.
        // SAFETY: a live handle that has not been opened yet, for every call here.
        unsafe {
            for enable in [
                sys::archive_read_support_filter_gzip,
                sys::archive_read_support_filter_bzip2,
                sys::archive_read_support_filter_compress,
                sys::archive_read_support_filter_xz,
                sys::archive_read_support_filter_lzma,
                sys::archive_read_support_filter_lzip,
                sys::archive_read_support_filter_lz4,
                sys::archive_read_support_filter_zstd,
            ] {
                enable(raw);
            }
            if raw_format {
                sys::archive_read_support_format_raw(raw);
            } else {
                for enable in [
                    sys::archive_read_support_format_7zip,
                    sys::archive_read_support_format_ar,
                    sys::archive_read_support_format_cab,
                    sys::archive_read_support_format_cpio,
                    sys::archive_read_support_format_empty,
                    sys::archive_read_support_format_iso9660,
                    sys::archive_read_support_format_lha,
                    sys::archive_read_support_format_rar,
                    sys::archive_read_support_format_rar5,
                    sys::archive_read_support_format_tar,
                    sys::archive_read_support_format_zip,
                ] {
                    enable(raw);
                }
                // Unmarked names come out as DOS ones then, which `rename_from_dos` can undo.
                #[cfg(windows)]
                sys::archive_read_set_format_option(
                    raw,
                    c"zip".as_ptr(),
                    c"hdrcharset".as_ptr(),
                    c"CP437".as_ptr(),
                );
            }
            if let Some(password) = password.filter(|p| !p.is_empty()) {
                let password = CString::new(password)
                    .map_err(|_| Error::new(Code::WrongPassword, "Incorrect passphrase"))?;
                sys::archive_read_add_passphrase(raw, password.as_ptr());
            }
        }
        reader.check(reader.open_raw(path)?)?;
        Ok(reader)
    }

    #[cfg(not(windows))]
    fn open_raw(&self, path: &Path) -> Result<c_int> {
        use std::os::unix::ffi::OsStrExt;
        let name = CString::new(path.as_os_str().as_bytes())
            .map_err(|_| Error::new(Code::InvalidName, "the path contains a NUL"))?;
        // SAFETY: a live handle and a NUL-terminated name that libarchive copies.
        Ok(unsafe { sys::archive_read_open_filename(self.raw, name.as_ptr(), BLOCK) })
    }

    #[cfg(windows)]
    fn open_raw(&self, path: &Path) -> Result<c_int> {
        use std::os::windows::ffi::OsStrExt;
        let name: Vec<u16> = path.as_os_str().encode_wide().chain([0]).collect();
        // SAFETY: a live handle and a NUL-terminated name that libarchive copies.
        Ok(unsafe { sys::archive_read_open_filename_w(self.raw, name.as_ptr(), BLOCK) })
    }

    fn check(&self, status: c_int) -> Result<()> {
        if status == sys::OK || status == sys::WARN || status == sys::EOF {
            return Ok(());
        }
        Err(classify(&self.message(), self.current_encrypted))
    }

    fn message(&self) -> String {
        // SAFETY: a live handle; the string is libarchive's and copied before any further call.
        unsafe { text(sys::archive_error_string(self.raw)) }
            .unwrap_or_else(|| "the archive cannot be read".to_string())
    }

    /// The next entry, its path cleaned and its name decoded.
    pub fn next(&mut self) -> Result<Option<Entry>> {
        let mut raw = std::ptr::null_mut();
        self.current_encrypted = false;
        // SAFETY: a live handle and an out-pointer; the entry stays libarchive's.
        let status = unsafe { sys::archive_read_next_header(self.raw, &mut raw) };
        if status == sys::EOF {
            return Ok(None);
        }
        self.check(status)?;
        if raw.is_null() {
            return Err(Error::new(Code::Damaged, "the archive has an empty header"));
        }
        // SAFETY: `raw` is the live entry the call above returned.
        let entry = unsafe { self.describe(raw) };
        self.current_encrypted = entry.encrypted;
        Ok(Some(entry))
    }

    /// SAFETY: `raw` must be the entry of the most recent header.
    unsafe fn describe(&self, raw: *mut sys::Entry) -> Entry {
        let zip = sys::archive_format(self.raw) & sys::FORMAT_MASK == sys::FORMAT_ZIP;
        let name = |utf8: *const c_char, plain: *const c_char| -> Option<String> {
            text(utf8)
                .filter(|_| !utf8.is_null())
                .or_else(|| undecoded(plain, zip))
        };
        let stored = match &self.single {
            Some(single) => single.clone(),
            #[cfg(windows)]
            None => {
                let stored = wide(sys::archive_entry_pathname_w(raw)).unwrap_or_default();
                if zip {
                    rename_from_dos(stored)
                } else {
                    stored
                }
            }
            #[cfg(not(windows))]
            None => name(
                sys::archive_entry_pathname_utf8(raw),
                sys::archive_entry_pathname(raw),
            )
            .unwrap_or_default(),
        };
        let hard = name(
            sys::archive_entry_hardlink_utf8(raw),
            sys::archive_entry_hardlink(raw),
        );
        // A hard link says it is a file, so it is asked about first.
        let (kind, link) = if hard.is_some() {
            (Kind::HardLink, hard)
        } else {
            #[allow(clippy::unnecessary_cast)]
            match sys::archive_entry_filetype(raw) as u32 & sys::TYPE_MASK {
                sys::TYPE_DIR => (Kind::Folder, None),
                // The raw format and some old archives leave the type out.
                sys::TYPE_FILE | 0 => (Kind::File, None),
                sys::TYPE_LINK => (
                    Kind::Link,
                    name(
                        sys::archive_entry_symlink_utf8(raw),
                        sys::archive_entry_symlink(raw),
                    ),
                ),
                _ => (Kind::Special, None),
            }
        };
        let (path, is_unsafe) = match clean_path(&stored) {
            Ok(names) => (names.join("/"), false),
            Err(()) => (stored, true),
        };
        #[allow(clippy::unnecessary_cast)]
        Entry {
            path,
            kind,
            size: (sys::archive_entry_size_is_set(raw) != 0)
                .then(|| u64::try_from(sys::archive_entry_size(raw)).ok())
                .flatten(),
            modified: (sys::archive_entry_mtime_is_set(raw) != 0)
                .then(|| sys::archive_entry_mtime(raw)),
            encrypted: sys::archive_entry_is_encrypted(raw) != 0,
            link,
            mode: sys::archive_entry_perm(raw) as u32,
            is_unsafe,
        }
    }

    /// Up to `buffer.len()` bytes of the current entry, 0 at its end.
    pub fn read(&mut self, buffer: &mut [u8]) -> Result<usize> {
        // SAFETY: a live handle positioned on an entry, and a buffer of the stated length.
        let read = unsafe {
            sys::archive_read_data(self.raw, buffer.as_mut_ptr().cast::<c_void>(), buffer.len())
        };
        match usize::try_from(read) {
            Ok(read) => Ok(read),
            Err(_) => Err(classify(&self.message(), self.current_encrypted)),
        }
    }

    /// How much of the archive file has been read, for the progress bar.
    pub fn position(&self) -> u64 {
        // SAFETY: a live handle.
        u64::try_from(unsafe { sys::archive_filter_bytes(self.raw, -1) }).unwrap_or(0)
    }

    pub fn format_name(&self) -> String {
        if self.single.is_some() {
            return "Compressed file".to_string();
        }
        // SAFETY: a live handle; the string is copied.
        let name = unsafe { text(sys::archive_format_name(self.raw)) }.unwrap_or_default();
        // "ZIP 2.0 (deflation)" and "GNU tar format" say more than anyone asked.
        for known in [
            "ZIP", "7-Zip", "RAR", "tar", "ISO9660", "cpio", "CAB", "lha", "ar",
        ] {
            if name.contains(known) {
                return match known {
                    "tar" => "TAR",
                    "ISO9660" => "ISO",
                    "cpio" => "CPIO",
                    "lha" => "LHA",
                    "ar" => "AR",
                    other => other,
                }
                .to_string();
            }
        }
        name
    }
}

impl Drop for Reader {
    fn drop(&mut self) {
        // SAFETY: made by `archive_read_new`, freed once. Freeing closes it.
        unsafe {
            sys::archive_read_free(self.raw);
        }
    }
}

/// SAFETY: `ptr` is null or a NUL-terminated string that lives for the call.
unsafe fn text(ptr: *const c_char) -> Option<String> {
    if ptr.is_null() {
        return None;
    }
    CStr::from_ptr(ptr).to_str().ok().map(str::to_string)
}

/// SAFETY: `ptr` is null or a NUL-terminated string that lives for the call.
#[cfg(windows)]
unsafe fn wide(ptr: *const u16) -> Option<String> {
    if ptr.is_null() {
        return None;
    }
    let len = (0..).take_while(|&i| *ptr.add(i) != 0).count();
    Some(String::from_utf16_lossy(std::slice::from_raw_parts(
        ptr, len,
    )))
}

/// Many programs store UTF-8 names in a ZIP without the mark that says so, and such a name was read
/// as a DOS one. When its DOS bytes are valid UTF-8 that is what they were.
#[cfg(any(windows, test))]
fn rename_from_dos(name: String) -> String {
    if name.is_ascii() {
        return name;
    }
    let bytes: Option<Vec<u8>> = name
        .chars()
        .map(|c| match c {
            '\0'..='\x7f' => Some(c as u8),
            _ => CP437
                .chars()
                .position(|known| known == c)
                .map(|at| at as u8 + 0x80),
        })
        .collect();
    bytes
        .and_then(|bytes| String::from_utf8(bytes).ok())
        .unwrap_or(name)
}

/// The upper half of the DOS character set.
const CP437: &str = "ÇüéâäàåçêëèïîìÄÅÉæÆôöòûùÿÖÜ¢£¥₧ƒáíóúñÑªº¿⌐¬½¼¡«»░▒▓│┤╡╢╖╕╣║╗╝╜╛┐└┴┬├─┼╞╟╚╔╩╦╠═╬╧╨╤╥╙╘╒╓╫╪┘┌█▄▌▐▀αßΓπΣσµτΦΘΩδ∞φε∩≡±≥≤⌠⌡÷≈°∙·√ⁿ²■\u{a0}";

/// A name libarchive could not turn into UTF-8. In a ZIP that is the DOS character set; anywhere
/// else the bytes are kept as they are.
/// SAFETY: as [text].
unsafe fn undecoded(ptr: *const c_char, zip: bool) -> Option<String> {
    if ptr.is_null() {
        return None;
    }
    let bytes = CStr::from_ptr(ptr).to_bytes();
    if let Ok(valid) = std::str::from_utf8(bytes) {
        return Some(valid.to_string());
    }
    if zip {
        return Some(bytes.iter().map(|b| cp437(*b)).collect());
    }
    #[cfg(unix)]
    return Some(crate::pathtext::bytes_to_text(bytes));
    #[cfg(not(unix))]
    Some(String::from_utf8_lossy(bytes).into_owned())
}

fn cp437(byte: u8) -> char {
    if byte < 0x80 {
        byte as char
    } else {
        CP437.chars().nth(usize::from(byte) - 0x80).unwrap_or('_')
    }
}

fn single_name(archive: &Path) -> String {
    let name = crate::pathtext::name_text(archive);
    let lower = name.to_ascii_lowercase();
    for extension in [".gz", ".bz2", ".xz", ".zst", ".lz4", ".lzma", ".lz", ".z"] {
        if lower.ends_with(extension) && name.len() > extension.len() {
            return name[..name.len() - extension.len()].to_string();
        }
    }
    format!("{name} (extracted)")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_name_read_as_dos_is_put_right() {
        let as_dos = |bytes: &[u8]| -> String { bytes.iter().map(|b| cp437(*b)).collect() };
        let unmarked = "caf\u{e9} \u{0928}.txt";
        assert_eq!(rename_from_dos(as_dos(unmarked.as_bytes())), unmarked);
        // Real DOS names, marked UTF-8 ones and names no DOS could write stay.
        for name in ["caf\u{e9}.txt", "plain.txt", "\u{0928}\u{0940}.txt"] {
            assert_eq!(rename_from_dos(name.to_string()), name);
        }
    }
}
