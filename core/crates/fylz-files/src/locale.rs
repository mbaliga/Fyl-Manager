//! libarchive converts names through the C locale of the calling thread, and marks a ZIP name as
//! UTF-8 only when that locale is one. A desktop started from a bare session can be in the "C"
//! locale, where every accented name would be damaged, so archive work runs under a UTF-8 locale
//! that is set for its own thread only.

use std::marker::PhantomData;

pub struct Utf8Locale {
    previous: libc::locale_t,
    ours: libc::locale_t,
    /// `uselocale` is per thread: this must be dropped where it was made.
    _not_send: PhantomData<*const ()>,
}

impl Utf8Locale {
    /// `None` where the system has no UTF-8 locale at all; names then go through as they are.
    pub fn enter() -> Option<Self> {
        for name in [c"C.UTF-8", c"UTF-8", c"en_US.UTF-8"] {
            // SAFETY: a valid category mask, a NUL-terminated name and no base locale. The result
            // is null or a locale this value owns until drop.
            let ours = unsafe {
                libc::newlocale(libc::LC_CTYPE_MASK, name.as_ptr(), std::ptr::null_mut())
            };
            if !ours.is_null() {
                // SAFETY: `ours` is a live locale.
                let previous = unsafe { libc::uselocale(ours) };
                return Some(Utf8Locale {
                    previous,
                    ours,
                    _not_send: PhantomData,
                });
            }
        }
        None
    }
}

impl Drop for Utf8Locale {
    fn drop(&mut self) {
        // SAFETY: the exact values `enter` obtained on this thread, released once.
        unsafe {
            libc::uselocale(self.previous);
            libc::freelocale(self.ours);
        }
    }
}
