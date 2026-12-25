//! The slice of libarchive's C API this crate calls, declared by hand against
//! `core/third_party/libarchive/libarchive/archive.h` and `archive_entry.h` at v3.8.9.

use std::os::raw::c_char;
use std::os::raw::c_int;
use std::os::raw::c_long;
use std::os::raw::c_uint;
use std::os::raw::c_void;

#[repr(C)]
pub struct Archive {
    _private: [u8; 0],
}

#[repr(C)]
pub struct Entry {
    _private: [u8; 0],
}

/// `__LA_MODE_T`: `mode_t`, which is 16 bits wide on Apple systems, and `unsigned short` on
/// Windows.
#[cfg(any(target_vendor = "apple", windows))]
pub type Mode = u16;
#[cfg(not(any(target_vendor = "apple", windows)))]
pub type Mode = u32;

/// `time_t`, 64 bits on every platform this crate ships to.
pub type Time = i64;

pub const EOF: c_int = 1;
pub const OK: c_int = 0;
pub const WARN: c_int = -20;
pub const FAILED: c_int = -25;

pub const FORMAT_MASK: c_int = 0xff0000;
pub const FORMAT_ZIP: c_int = 0x50000;

pub const TYPE_MASK: u32 = 0o170000;
pub const TYPE_FILE: u32 = 0o100000;
pub const TYPE_LINK: u32 = 0o120000;
pub const TYPE_DIR: u32 = 0o040000;

pub type WriteCallback =
    unsafe extern "C" fn(*mut Archive, *mut c_void, *const c_void, usize) -> isize;

extern "C" {
    pub fn archive_read_new() -> *mut Archive;
    pub fn archive_read_free(a: *mut Archive) -> c_int;
    pub fn archive_read_support_filter_gzip(a: *mut Archive) -> c_int;
    pub fn archive_read_support_filter_bzip2(a: *mut Archive) -> c_int;
    pub fn archive_read_support_filter_compress(a: *mut Archive) -> c_int;
    pub fn archive_read_support_filter_xz(a: *mut Archive) -> c_int;
    pub fn archive_read_support_filter_lzma(a: *mut Archive) -> c_int;
    pub fn archive_read_support_filter_lzip(a: *mut Archive) -> c_int;
    pub fn archive_read_support_filter_lz4(a: *mut Archive) -> c_int;
    pub fn archive_read_support_filter_zstd(a: *mut Archive) -> c_int;
    pub fn archive_read_support_format_7zip(a: *mut Archive) -> c_int;
    pub fn archive_read_support_format_ar(a: *mut Archive) -> c_int;
    pub fn archive_read_support_format_cab(a: *mut Archive) -> c_int;
    pub fn archive_read_support_format_cpio(a: *mut Archive) -> c_int;
    pub fn archive_read_support_format_empty(a: *mut Archive) -> c_int;
    pub fn archive_read_support_format_iso9660(a: *mut Archive) -> c_int;
    pub fn archive_read_support_format_lha(a: *mut Archive) -> c_int;
    pub fn archive_read_support_format_rar(a: *mut Archive) -> c_int;
    pub fn archive_read_support_format_rar5(a: *mut Archive) -> c_int;
    pub fn archive_read_support_format_raw(a: *mut Archive) -> c_int;
    pub fn archive_read_support_format_tar(a: *mut Archive) -> c_int;
    pub fn archive_read_support_format_zip(a: *mut Archive) -> c_int;
    #[cfg(windows)]
    pub fn archive_read_set_format_option(
        a: *mut Archive,
        format: *const c_char,
        option: *const c_char,
        value: *const c_char,
    ) -> c_int;
    pub fn archive_read_add_passphrase(a: *mut Archive, passphrase: *const c_char) -> c_int;
    #[cfg(not(windows))]
    pub fn archive_read_open_filename(
        a: *mut Archive,
        name: *const c_char,
        block_size: usize,
    ) -> c_int;
    #[cfg(windows)]
    pub fn archive_read_open_filename_w(
        a: *mut Archive,
        name: *const u16,
        block_size: usize,
    ) -> c_int;
    pub fn archive_read_next_header(a: *mut Archive, entry: *mut *mut Entry) -> c_int;
    pub fn archive_read_data(a: *mut Archive, buffer: *mut c_void, len: usize) -> isize;

    pub fn archive_error_string(a: *mut Archive) -> *const c_char;
    pub fn archive_format(a: *mut Archive) -> c_int;
    pub fn archive_format_name(a: *mut Archive) -> *const c_char;
    pub fn archive_filter_code(a: *mut Archive, n: c_int) -> c_int;
    pub fn archive_filter_bytes(a: *mut Archive, n: c_int) -> i64;

    pub fn archive_entry_new() -> *mut Entry;
    pub fn archive_entry_free(e: *mut Entry);
    pub fn archive_entry_pathname(e: *mut Entry) -> *const c_char;
    pub fn archive_entry_pathname_utf8(e: *mut Entry) -> *const c_char;
    pub fn archive_entry_symlink(e: *mut Entry) -> *const c_char;
    pub fn archive_entry_symlink_utf8(e: *mut Entry) -> *const c_char;
    pub fn archive_entry_hardlink(e: *mut Entry) -> *const c_char;
    pub fn archive_entry_hardlink_utf8(e: *mut Entry) -> *const c_char;
    #[cfg(windows)]
    pub fn archive_entry_pathname_w(e: *mut Entry) -> *const u16;
    pub fn archive_entry_size(e: *mut Entry) -> i64;
    pub fn archive_entry_size_is_set(e: *mut Entry) -> c_int;
    pub fn archive_entry_filetype(e: *mut Entry) -> Mode;
    pub fn archive_entry_perm(e: *mut Entry) -> Mode;
    pub fn archive_entry_mtime(e: *mut Entry) -> Time;
    pub fn archive_entry_mtime_is_set(e: *mut Entry) -> c_int;
    pub fn archive_entry_is_encrypted(e: *mut Entry) -> c_int;
    #[cfg(unix)]
    pub fn archive_entry_set_pathname(e: *mut Entry, name: *const c_char);
    #[cfg(windows)]
    pub fn archive_entry_copy_pathname_w(e: *mut Entry, name: *const u16);
    #[cfg(not(windows))]
    pub fn archive_entry_set_pathname_utf8(e: *mut Entry, name: *const c_char);
    #[cfg(unix)]
    pub fn archive_entry_set_symlink(e: *mut Entry, target: *const c_char);
    pub fn archive_entry_set_size(e: *mut Entry, size: i64);
    pub fn archive_entry_set_filetype(e: *mut Entry, kind: c_uint);
    pub fn archive_entry_set_perm(e: *mut Entry, perm: Mode);
    pub fn archive_entry_set_mtime(e: *mut Entry, seconds: Time, nanos: c_long);

    pub fn archive_write_new() -> *mut Archive;
    pub fn archive_write_free(a: *mut Archive) -> c_int;
    pub fn archive_write_close(a: *mut Archive) -> c_int;
    pub fn archive_write_set_bytes_in_last_block(a: *mut Archive, bytes: c_int) -> c_int;
    pub fn archive_write_set_format_zip(a: *mut Archive) -> c_int;
    pub fn archive_write_set_format_pax_restricted(a: *mut Archive) -> c_int;
    pub fn archive_write_add_filter_gzip(a: *mut Archive) -> c_int;
    pub fn archive_write_add_filter_xz(a: *mut Archive) -> c_int;
    pub fn archive_write_add_filter_zstd(a: *mut Archive) -> c_int;
    pub fn archive_write_set_options(a: *mut Archive, options: *const c_char) -> c_int;
    pub fn archive_write_set_passphrase(a: *mut Archive, passphrase: *const c_char) -> c_int;
    pub fn archive_write_open2(
        a: *mut Archive,
        client: *mut c_void,
        open: *const c_void,
        write: Option<WriteCallback>,
        close: *const c_void,
        free: *const c_void,
    ) -> c_int;
    pub fn archive_write_header(a: *mut Archive, entry: *mut Entry) -> c_int;
    pub fn archive_write_data(a: *mut Archive, data: *const c_void, len: usize) -> isize;
    pub fn archive_write_finish_entry(a: *mut Archive) -> c_int;
}
