//! Paths as text and back, without losing a name that is not valid UTF-8.
//!
//! The UI side speaks UTF-16 or UTF-8 strings. A Linux file name is bytes, and a name from an old
//! camera card may not be UTF-8. Such a name must still be movable and deletable, so each byte that
//! is not part of valid UTF-8 travels as one character from the last Unicode private-use plane
//! (`U+10FE00 + byte`) and is turned back into that byte here. Text without such bytes is unchanged.

use std::path::Path;
use std::path::PathBuf;

#[cfg(unix)]
const ESCAPE_BASE: u32 = 0x10_FE00;

#[cfg(unix)]
pub fn bytes_to_text(mut bytes: &[u8]) -> String {
    let mut out = String::with_capacity(bytes.len());
    loop {
        match std::str::from_utf8(bytes) {
            Ok(valid) => {
                out.push_str(valid);
                return out;
            }
            Err(error) => {
                let (valid, rest) = bytes.split_at(error.valid_up_to());
                out.push_str(std::str::from_utf8(valid).unwrap_or_default());
                let bad = error.error_len().unwrap_or(rest.len());
                for byte in &rest[..bad] {
                    if let Some(escaped) = char::from_u32(ESCAPE_BASE + u32::from(*byte)) {
                        out.push(escaped);
                    }
                }
                bytes = &rest[bad..];
            }
        }
    }
}

#[cfg(unix)]
pub fn text_to_bytes(text: &str) -> Vec<u8> {
    let mut out = Vec::with_capacity(text.len());
    let mut buffer = [0u8; 4];
    for c in text.chars() {
        let value = c as u32;
        if (ESCAPE_BASE + 0x80..=ESCAPE_BASE + 0xFF).contains(&value) {
            out.push((value - ESCAPE_BASE) as u8);
        } else {
            out.extend_from_slice(c.encode_utf8(&mut buffer).as_bytes());
        }
    }
    out
}

#[cfg(unix)]
pub fn to_text(path: &Path) -> String {
    use std::os::unix::ffi::OsStrExt;
    bytes_to_text(path.as_os_str().as_bytes())
}

#[cfg(unix)]
pub fn from_text(text: &str) -> PathBuf {
    use std::os::unix::ffi::OsStringExt;
    PathBuf::from(std::ffi::OsString::from_vec(text_to_bytes(text)))
}

/// Windows names are UTF-16. Qt writes paths with `/`; both separators work here.
#[cfg(not(unix))]
pub fn to_text(path: &Path) -> String {
    path.to_string_lossy().replace('\\', "/")
}

#[cfg(not(unix))]
pub fn from_text(text: &str) -> PathBuf {
    PathBuf::from(text)
}

pub fn name_text(path: &Path) -> String {
    path.file_name()
        .map(|name| to_text(Path::new(name)))
        .unwrap_or_default()
}

#[cfg(all(test, unix))]
mod tests {
    use super::*;

    #[test]
    fn valid_text_is_unchanged() {
        for name in ["plain", "caf\u{e9}", "\u{0928}\u{092e}", "a b%c", ""] {
            assert_eq!(bytes_to_text(name.as_bytes()), name);
            assert_eq!(text_to_bytes(name), name.as_bytes());
        }
    }

    #[test]
    fn any_bytes_survive_the_round_trip() {
        for bytes in [
            &b"caf\xe9.jpg"[..],
            &b"\xff\xfe"[..],
            &b"cut\xe2\x82"[..],
            &b"\xf0\x9f\x98mid\x80"[..],
        ] {
            assert_eq!(text_to_bytes(&bytes_to_text(bytes)), bytes);
        }
    }
}
