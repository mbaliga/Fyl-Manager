//! libarchive converts names through the C locale of the calling thread, and marks a ZIP name as
//! UTF-8 only when that locale is one. A desktop started from a bare session can be in the "C"
//! locale, where every accented name would be damaged, so archive work runs under a UTF-8 locale
//! that is set for its own thread only.

#[cfg(unix)]
pub use unix::Utf8Locale;
#[cfg(windows)]
pub use windows::Utf8Locale;

#[cfg(unix)]
mod unix {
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
}

#[cfg(windows)]
mod windows {
    use std::ffi::CStr;
    use std::ffi::CString;
    use std::marker::PhantomData;
    use std::os::raw::c_char;
    use std::os::raw::c_int;

    const LC_CTYPE: c_int = 2;
    const ENABLE_PER_THREAD_LOCALE: c_int = 1;

    // The C runtime that libarchive, built by the same toolchain, uses too.
    extern "C" {
        fn _configthreadlocale(kind: c_int) -> c_int;
        fn setlocale(category: c_int, locale: *const c_char) -> *mut c_char;
    }

    pub struct Utf8Locale {
        previous: CString,
        thread_mode: c_int,
        /// Belongs to the thread it was made on.
        _not_send: PhantomData<*const ()>,
    }

    impl Utf8Locale {
        /// `None` on a Windows older than UTF-8 locales (10, version 1803).
        pub fn enter() -> Option<Self> {
            // SAFETY: from the first call on, `setlocale` speaks of this thread only. The name it
            // returns is copied before it is called again.
            unsafe {
                let thread_mode = _configthreadlocale(ENABLE_PER_THREAD_LOCALE);
                let previous = setlocale(LC_CTYPE, std::ptr::null());
                let previous = if previous.is_null() {
                    c"C".to_owned()
                } else {
                    CStr::from_ptr(previous).to_owned()
                };
                if setlocale(LC_CTYPE, c".UTF-8".as_ptr()).is_null() {
                    _configthreadlocale(thread_mode);
                    return None;
                }
                Some(Utf8Locale {
                    previous,
                    thread_mode,
                    _not_send: PhantomData,
                })
            }
        }
    }

    impl Drop for Utf8Locale {
        fn drop(&mut self) {
            // SAFETY: what `enter` found on this thread, put back.
            unsafe {
                setlocale(LC_CTYPE, self.previous.as_ptr());
                _configthreadlocale(self.thread_mode);
            }
        }
    }
}
