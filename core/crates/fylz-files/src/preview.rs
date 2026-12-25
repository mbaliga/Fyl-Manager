//! What a file is, and its text when it has some.

use std::fs::File;
use std::io;
use std::io::Read;
use std::io::Seek;
use std::io::SeekFrom;
use std::path::Path;

use fylz_sniff::Format;

use crate::error::At;
use crate::error::Result;

/// How a file is shown and opened.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Class {
    Folder,
    Image,
    Video,
    Audio,
    Pdf,
    Text,
    Archive,
    Document,
    App,
    Font,
    Other,
}

impl Class {
    pub fn name(self) -> &'static str {
        match self {
            Class::Folder => "folder",
            Class::Image => "image",
            Class::Video => "video",
            Class::Audio => "audio",
            Class::Pdf => "pdf",
            Class::Text => "text",
            Class::Archive => "archive",
            Class::Document => "document",
            Class::App => "app",
            Class::Font => "font",
            Class::Other => "other",
        }
    }
}

/// From the name alone: what a listing can afford for every row.
pub fn class_of(name: &str) -> Class {
    let lower = name.to_lowercase();
    let extension = match lower.rfind('.') {
        Some(dot) if dot > 0 => &lower[dot + 1..],
        _ => {
            return match lower.as_str() {
                "readme" | "license" | "copying" | "makefile" | "dockerfile" | "changelog"
                | "authors" | ".gitignore" | ".profile" | ".bashrc" => Class::Text,
                _ => Class::Other,
            }
        }
    };
    match extension {
        "jpg" | "jpeg" | "png" | "gif" | "webp" | "bmp" | "svg" | "tif" | "tiff" | "ico"
        | "heic" | "heif" | "avif" | "xpm" | "ppm" | "pgm" | "pbm" => Class::Image,
        "mp4" | "m4v" | "mov" | "mkv" | "webm" | "avi" | "mpg" | "mpeg" | "3gp" | "ogv" | "wmv"
        | "flv" | "m2ts" => Class::Video,
        "mp3" | "m4a" | "aac" | "ogg" | "oga" | "opus" | "flac" | "wav" | "wma" | "aiff"
        | "mid" => Class::Audio,
        "pdf" => Class::Pdf,
        "zip" | "7z" | "rar" | "tar" | "gz" | "tgz" | "bz2" | "tbz" | "tbz2" | "xz" | "txz"
        | "zst" | "tzst" | "lz4" | "lzma" | "lz" | "z" | "iso" | "cab" | "lha" | "lzh" | "cpio"
        | "jar" | "cbz" | "cbr" | "cb7" => Class::Archive,
        "deb" | "rpm" | "apk" | "exe" | "msi" | "dmg" | "pkg" | "click" | "appimage" | "snap"
        | "flatpak" => Class::App,
        "ttf" | "otf" | "woff" | "woff2" | "ttc" => Class::Font,
        "doc" | "docx" | "odt" | "rtf" | "xls" | "xlsx" | "ods" | "ppt" | "pptx" | "odp"
        | "epub" | "mobi" | "pages" | "numbers" | "key" => Class::Document,
        "txt" | "md" | "markdown" | "rst" | "log" | "csv" | "tsv" | "json" | "jsonl" | "xml"
        | "yaml" | "yml" | "toml" | "ini" | "conf" | "cfg" | "desktop" | "html" | "htm" | "css"
        | "scss" | "js" | "mjs" | "ts" | "tsx" | "jsx" | "py" | "rb" | "rs" | "go" | "c" | "h"
        | "cc" | "cpp" | "hpp" | "java" | "kt" | "kts" | "swift" | "m" | "mm" | "cs" | "php"
        | "pl" | "lua" | "sh" | "bash" | "zsh" | "fish" | "bat" | "ps1" | "sql" | "qml"
        | "cmake" | "gradle" | "properties" | "tex" | "bib" | "srt" | "vtt" | "ics" | "vcf"
        | "diff" | "patch" | "env" | "lock" | "gitignore" => Class::Text,
        _ => Class::Other,
    }
}

/// From the content, for a file that is about to be opened. The name decides only where the
/// content leaves it open (a `.docx` is a ZIP, an unknown name may still be text).
pub fn class_of_file(path: &Path) -> Class {
    let by_name = class_of(&crate::pathtext::name_text(path));
    let Ok(sniffed) = sniff(path) else {
        return by_name;
    };
    match sniffed {
        Some(Format::Pdf) => Class::Pdf,
        Some(
            Format::Png | Format::Jpeg | Format::Gif | Format::Bmp | Format::WebP | Format::Tiff,
        ) => Class::Image,
        Some(
            Format::Zip
            | Format::SevenZip
            | Format::Rar4
            | Format::Rar5
            | Format::Gzip
            | Format::Bzip2
            | Format::Xz
            | Format::Zstd
            | Format::Lz4
            | Format::Iso9660,
        ) => match by_name {
            Class::Document | Class::App | Class::Font => by_name,
            _ => Class::Archive,
        },
        Some(Format::Apk | Format::Elf | Format::Pe | Format::MachO | Format::MachOFat) => {
            Class::App
        }
        Some(Format::Jar) => Class::Archive,
        Some(Format::Ooxml | Format::Odf | Format::Epub) => Class::Document,
        Some(Format::MpegTs) if by_name == Class::Text => Class::Text, // a TypeScript file is `.ts` too
        Some(Format::MpegTs) => Class::Video,
        Some(_) => by_name,
        None => match by_name {
            Class::Other if looks_like_text(path) => Class::Text,
            // An archive name on something with no archive signature: TAR and its older relatives
            // have none, so the archive reader decides.
            other => other,
        },
    }
}

/// A plain description of the content, `None` when it is nothing known.
pub fn describe(path: &Path) -> Option<&'static str> {
    sniff(path).ok().flatten().map(Format::label)
}

fn sniff(path: &Path) -> io::Result<Option<Format>> {
    let mut file = File::open(path)?;
    let mut header = Vec::new();
    file.by_ref()
        .take(fylz_sniff::HEADER_LEN as u64)
        .read_to_end(&mut header)?;
    let len = file.seek(SeekFrom::End(0))?;
    let mut tail = Vec::new();
    if len >= fylz_sniff::TAIL_LEN as u64 {
        file.seek(SeekFrom::End(-(fylz_sniff::TAIL_LEN as i64)))?;
        file.read_to_end(&mut tail)?;
    }
    let tail = (!tail.is_empty()).then_some(tail.as_slice());
    Ok(fylz_sniff::sniff_with_tail(&header, tail))
}

fn looks_like_text(path: &Path) -> bool {
    let mut head = Vec::new();
    let read = File::open(path).and_then(|f| f.take(4096).read_to_end(&mut head));
    read.is_ok() && !head.is_empty() && !is_binary(&head)
}

fn is_binary(head: &[u8]) -> bool {
    if head.starts_with(&[0xFF, 0xFE]) || head.starts_with(&[0xFE, 0xFF]) {
        return false;
    }
    let control = head
        .iter()
        .filter(|b| **b < 9 || (14..27).contains(*b) || (28..32).contains(*b))
        .count();
    head.contains(&0) || control * 50 > head.len()
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Text {
    pub text: String,
    /// There is more than `limit` bytes.
    pub truncated: bool,
    pub binary: bool,
}

/// The first `limit` bytes as text: UTF-8, UTF-16 with its mark, or Latin-1 for what is neither.
pub fn read_text(path: &Path, limit: u64) -> Result<Text> {
    let mut data = Vec::new();
    File::open(path)
        .and_then(|file| file.take(limit + 1).read_to_end(&mut data))
        .at(path)?;
    let truncated = data.len() as u64 > limit;
    data.truncate(limit as usize);
    if is_binary(&data[..data.len().min(4096)]) {
        return Ok(Text {
            text: String::new(),
            truncated,
            binary: true,
        });
    }
    Ok(Text {
        text: decode(&data, truncated),
        truncated,
        binary: false,
    })
}

fn decode(data: &[u8], truncated: bool) -> String {
    let wide = |from: fn([u8; 2]) -> u16| {
        let units: Vec<u16> = data[2..]
            .chunks_exact(2)
            .map(|p| from([p[0], p[1]]))
            .collect();
        String::from_utf16_lossy(&units)
    };
    if data.starts_with(&[0xFF, 0xFE]) {
        return wide(u16::from_le_bytes);
    }
    if data.starts_with(&[0xFE, 0xFF]) {
        return wide(u16::from_be_bytes);
    }
    let data = data.strip_prefix(&[0xEF, 0xBB, 0xBF]).unwrap_or(data);
    match std::str::from_utf8(data) {
        Ok(text) => text.to_string(),
        // Only the last character was cut in half by the limit.
        Err(error) if truncated && error.error_len().is_none() => {
            String::from_utf8_lossy(&data[..error.valid_up_to()]).into_owned()
        }
        Err(_) => data.iter().map(|b| *b as char).collect(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::testdir::TestDir;

    #[test]
    fn names_have_a_class() {
        assert_eq!(class_of("Photo.JPEG"), Class::Image);
        assert_eq!(class_of("a.tar.gz"), Class::Archive);
        assert_eq!(class_of("README"), Class::Text);
        assert_eq!(class_of("noext"), Class::Other);
        assert_eq!(class_of("main.ts"), Class::Text);
        assert_eq!(class_of("photos.lz"), Class::Archive);
    }

    #[test]
    fn content_beats_a_wrong_name() {
        let dir = TestDir::new();
        let png = dir.write("actually.txt", b"\x89PNG\r\n\x1a\n0000");
        assert_eq!(class_of_file(&png), Class::Image);
        let pdf = dir.write("noname", b"%PDF-1.4\n");
        assert_eq!(class_of_file(&pdf), Class::Pdf);
        let text = dir.write("odd.xyz", b"plain words\n");
        assert_eq!(class_of_file(&text), Class::Text);
        let zip = dir.write("report.docx", b"PK\x03\x04\x14\0\0\0\0\0");
        assert_eq!(class_of_file(&zip), Class::Document);
        assert_eq!(class_of_file(&dir.join("gone.png")), Class::Image);
    }

    #[test]
    fn text_is_read_in_the_encodings_people_have() {
        let dir = TestDir::new();
        let read = |data: &[u8], limit| read_text(&dir.write("t", data), limit).unwrap();
        assert_eq!(read("caf\u{e9}".as_bytes(), 100).text, "caf\u{e9}");
        assert_eq!(read(b"\xEF\xBB\xBFbom", 100).text, "bom");
        assert_eq!(read(b"caf\xe9 au lait", 100).text, "caf\u{e9} au lait");
        assert_eq!(read(b"\xFF\xFEh\0i\0", 100).text, "hi");
        assert_eq!(read(b"\xFE\xFF\0h\0i", 100).text, "hi");
        let cut = read("caf\u{e9}".as_bytes(), 4);
        assert_eq!((cut.text.as_str(), cut.truncated), ("caf", true));
        assert!(read(b"\0\x01\x02binary", 100).binary);
        assert_eq!(read(b"", 100).text, "");
    }
}
