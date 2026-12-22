//! One error type for everything a file operation can run into, with a code the UI turns into
//! plain words. `detail` is the system's or libarchive's own text, for the log and the curious.

use std::fmt;
use std::io;
use std::path::Path;
use std::path::PathBuf;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Code {
    NotFound,
    Exists,
    Denied,
    NoSpace,
    ReadOnly,
    CrossDevice,
    IntoItself,
    InvalidName,
    /// The source changed while it was being copied, so it was left where it is.
    Changed,
    /// The file is not an archive this build can read.
    Unsupported,
    Damaged,
    NeedsPassword,
    WrongPassword,
    /// An archive entry tried to leave the folder it is extracted into.
    Unsafe,
    Cancelled,
    Other,
}

impl Code {
    pub fn name(self) -> &'static str {
        match self {
            Code::NotFound => "not_found",
            Code::Exists => "exists",
            Code::Denied => "denied",
            Code::NoSpace => "no_space",
            Code::ReadOnly => "read_only",
            Code::CrossDevice => "cross_device",
            Code::IntoItself => "into_itself",
            Code::InvalidName => "invalid_name",
            Code::Changed => "changed",
            Code::Unsupported => "unsupported",
            Code::Damaged => "damaged",
            Code::NeedsPassword => "needs_password",
            Code::WrongPassword => "wrong_password",
            Code::Unsafe => "unsafe",
            Code::Cancelled => "cancelled",
            Code::Other => "other",
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Error {
    pub code: Code,
    pub path: Option<PathBuf>,
    pub detail: String,
}

pub type Result<T> = std::result::Result<T, Error>;

impl Error {
    pub fn new(code: Code, detail: impl Into<String>) -> Self {
        Error {
            code,
            path: None,
            detail: detail.into(),
        }
    }

    pub fn at(mut self, path: impl AsRef<Path>) -> Self {
        self.path.get_or_insert_with(|| path.as_ref().to_path_buf());
        self
    }

    pub fn cancelled() -> Self {
        Error::new(Code::Cancelled, "stopped")
    }
}

impl From<io::Error> for Error {
    fn from(error: io::Error) -> Self {
        let code = match error.kind() {
            io::ErrorKind::NotFound => Code::NotFound,
            io::ErrorKind::AlreadyExists => Code::Exists,
            io::ErrorKind::PermissionDenied => Code::Denied,
            io::ErrorKind::StorageFull | io::ErrorKind::QuotaExceeded => Code::NoSpace,
            io::ErrorKind::ReadOnlyFilesystem => Code::ReadOnly,
            io::ErrorKind::CrossesDevices => Code::CrossDevice,
            io::ErrorKind::InvalidFilename => Code::InvalidName,
            _ => Code::Other,
        };
        Error::new(code, error.to_string())
    }
}

impl fmt::Display for Error {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match &self.path {
            Some(path) => write!(f, "{}: {}", path.display(), self.detail),
            None => write!(f, "{}", self.detail),
        }
    }
}

impl std::error::Error for Error {}

/// Attaches the path an I/O call was about.
pub trait At<T> {
    fn at(self, path: impl AsRef<Path>) -> Result<T>;
}

impl<T> At<T> for io::Result<T> {
    fn at(self, path: impl AsRef<Path>) -> Result<T> {
        self.map_err(|error| Error::from(error).at(path))
    }
}
