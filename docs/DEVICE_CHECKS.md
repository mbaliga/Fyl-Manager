# Device checks for 1.0.0-beta01

Everything here compiles and its logic is tested automatically, but nobody has seen this build on a
phone yet. Use the signed release build and a folder of test files, not your own.

1. **First start.** Install fresh and open Fylz. It explains All files access; allow it. The storage
   card, Downloads and the newest photos and documents appear. Install again, decline, and pick one
   folder instead: that folder opens and works.
2. **Copy, cut and paste a folder.** Copy a folder with folders inside it, and paste it into another
   one. The copy is complete and in the folder on screen. Paste again: a second copy with a number
   appears and nothing is overwritten.
3. **Interrupt a copy.** Start copying a large folder, rotate the phone, then force-stop Fylz and open
   it again. Rotating does not stop the copy. After the force-stop, Storage & recovery shows it as
   interrupted, no half-written file is left, and trying again finishes it.
4. **Recycle and restore.** Recycle a folder, and a file you found with search. Both show in the
   recycle bin and go back to where they were. Delete one permanently: Fylz asks first. Then move and
   recycle a large video: both are instant, and the video keeps its date.
5. **Batch rename.** Select five files, open batch rename and type a prefix. The list shows the new
   names, and the files get exactly those names.
6. **Back and long press.** Back goes up one folder at a time and leaves from the first screen. A long
   press shows a preview of a photo, a PDF, a text file and a folder, and never selects.
7. **Backup.** Make a plan with a daily time a few minutes ahead and leave the app. Fylz asks to send
   notifications when you save. The backup runs, and Restore puts the files in a new folder.
8. **ZIP.** Select a folder and make an archive: the ZIP holds the whole folder. In Storage & recovery,
   make a ZIP with a password and extract it. A wrong password shows an error and leaves nothing behind.
9. **SFTP and SMB.** Add your own servers. For SFTP, press Detect and compare the fingerprint. Browse,
   download, upload, make a folder and delete it. A wrong password shows an error.
10. **Scan and text recognition.** Scan a page to PDF, then make a PDF searchable with PDF tools.
    Searching the new PDF in another app finds a word.
11. **Widgets.** Place all six and resize them. They show your real numbers, open the matching screen,
    and look right in light and dark.
12. **Large text and dark theme.** Set the largest font and the dark theme in Settings while the phone
    is in light mode. Nothing important is cut off, the clock stays readable, and the theme is still
    dark after a restart.
13. **Theme file.** Save one from https://asystemofcells.dev/themes/maker/ and open it in Settings, Theme
    file. The whole file is shown before you use it. Light and dark both change, in the tool screens too,
    and stay after a restart. Back to Fylz's own colours brings them back. A photo is refused with a reason.
