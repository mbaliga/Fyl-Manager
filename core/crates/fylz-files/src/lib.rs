//! The file work behind Fylz on Ubuntu Touch, Linux, Windows, macOS and iOS.
//!
//! Everything here takes ordinary paths and blocks; callers run it off their UI thread. The rules
//! that hold everywhere:
//!
//! - **Nothing is ever overwritten in place.** Every write goes to a `.fylz-part-*` name beside its
//!   destination and is renamed into place only once complete, with a rename that refuses to
//!   replace ([rename::no_replace]). Replacing means the old item goes to the trash first.
//! - **A source is removed only after its copy is complete, flushed to disk and compared.**
//! - **A stopped or failed operation removes only what it wrote itself.**

pub mod archive;
pub mod dir;
pub mod error;
#[cfg(target_os = "ios")]
mod ios_no_subprocess;
#[cfg(unix)]
mod locale;
pub mod names;
pub mod pathtext;
pub mod preview;
pub mod progress;
pub mod rename;
mod sys;
pub mod transfer;
#[cfg(all(unix, not(target_vendor = "apple")))]
pub mod trash;
#[cfg(all(unix, not(target_vendor = "apple")))]
mod trashinfo;

pub use error::Code;
pub use error::Error;
pub use error::Result;
pub use progress::Progress;

#[cfg(test)]
mod testdir;
