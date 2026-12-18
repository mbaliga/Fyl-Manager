# Play Console: All files access declaration (MANAGE_EXTERNAL_STORAGE)

Text for the Permissions Declaration Form. Keep it in step with `docs/ARCHITECTURE.md` ("Broad storage access").

## Why the Storage Access Framework and the Media Store API are not enough

Fylz is a file manager: its core function is browsing, searching, organising and protecting every
file on shared storage, not only the media a user happens to have in the Media Store.

- **The Media Store only indexes media and some documents.** It does not return arbitrary files
  (archives, source and config files, PDFs and office files in app folders, `.apk` files, nested
  folder trees) or the folder structure itself, so a user cannot see or manage what is actually on
  the device through it.
- **The Storage Access Framework grants one folder at a time, and a grant is the user's job to
  repeat.** A file manager must show the whole device from the first launch (internal storage,
  removable volumes and the standard folders), search recursively across all of it, and keep
  working across the many folders an operation touches (copy, move and recycle between locations;
  backups of arbitrary folders; restoring earlier file versions in place). Asking for a separate
  tree grant for each of these, and re-asking when a grant is lost or a folder is added, makes the
  core function unusable. Document-ID based access also does not give reliable paths, rename, move,
  random access or fast listing, which the operations below depend on.
- **SAF is still used where it is the right tool.** Fylz keeps the Storage Access Framework as its
  route to cloud, USB and third-party document providers, and as the full fallback when All files
  access is declined: every screen still works on the folders the user grants. The permission is
  never required to open the app.

This is a functional need of the app's core purpose, not a performance preference.

## A feature that needs the permitted use

**File manager (browse, search, organise and manage files across shared storage).** Fylz presents
every storage volume and the user's folders in one browsable tree, with:

- recursive search across the whole volume (including by type: documents, images, videos, APKs),
- copy, move, rename, delete-to-recycle-bin and restore across any folders,
- archive creation and extraction (ZIP, including AES-256), and
- scheduled backups of user-chosen folders with verified restore.

These are the file-manager operations that the "All files access" permitted-use list names: they
require direct access to files and folders created by any app, which no single-folder grant or
media-only API provides. Fylz contains no analytics or advertising SDK; file content is sent off the device only when the
user starts a remote-connection transfer (SFTP, SMB, WebDAV, S3) or an optional AI action with their own key.
