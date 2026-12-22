# Device checks beyond Android

Nobody has seen these builds on a real screen yet. Use a folder of test files, not your own. To get
the packages: Actions, Platforms, Run workflow, then the artifacts at the foot of the run.

## Ubuntu Touch (phone)

Install: copy the `.click` over, then `pkcon install-local --allow-untrusted fylz.mbaliga_*.click`.

1. Open Fylz. Your home folder shows in rows a thumb can hit; text is as large as in other apps.
2. Tap a folder, then the arrow at the top left. You go in, and come back to the same place.
3. Hold a file until it is marked, tap two more, tap Copy, open another folder, tap the tick. The
   copies are there. Do it again: Fylz asks, and Keep both leaves both.
4. Hold a file and tap the bin. It goes; Undo brings it back. The system file manager's trash shows
   what Fylz removes.
5. Hold a folder, open the menu (three dots), Pack, type a password. The keyboard does not cover the
   field. Open the new ZIP, tap a file in it: Fylz asks for the password and shows the file.
6. Open a photo and pinch it. Open a song and a video.
7. Open a PDF. The list of apps appears and the document viewer opens it.
8. Switch the phone to its dark theme and open Fylz again: it is dark.

## Linux

1. `sudo apt install ./fylz_*_amd64.deb`, open Fylz from the menu. The icon is right in the menu and
   the dock.
2. Copy a file in Fylz and paste it in your own file manager, then the other way round, once with cut.
3. Copy a large folder to a USB stick and press the cross halfway. Nothing half-done is left there.
4. Delete a file on the stick. It is in Fylz's Trash and goes back to the stick.
5. Double-click a picture, a PDF, a song and a video. Each shows in the window.
6. Drag files from another window onto a folder's list and onto a place at the left.
7. Make a ZIP with a password and open it with your own archive program.
8. On another distribution, make the AppImage executable and start it.

## Windows

1. Run the installer. Windows says the publisher is unknown: More info, Run anyway. Fylz starts.
2. Your drives show at the left with their letters.
3. Copy a file in Fylz and paste it in Explorer, then the other way round, once with cut.
4. Delete a file. It is in the Recycle Bin, and Restore there brings it back.
5. Delete a file on a USB stick. Fylz says it can't go to the trash and asks before anything is gone.
6. Double-click a picture, a PDF, a song and a video. Each shows in the window.
7. Make a ZIP with a password. Explorer or 7-Zip asks for it.
8. Right-click a folder in Explorer: Open in Fylz (on Windows 11, under Show more options).

## Mac

1. Open the disk image and drag Fylz to Applications. The first start is refused: System Settings,
   Privacy & Security, Open Anyway.
2. macOS asks before Fylz reads Desktop, Documents and Downloads. Allow them: they show.
3. Command-C and Command-V work inside Fylz and between Fylz and the Finder.
4. Delete a file. It is in the Trash, and Put Back in the Finder works.
5. Double-click a picture, a PDF, a song and a video. Each shows in the window.
6. In the Finder, right-click a ZIP, Open With, Fylz. It opens showing the inside.
7. Make a ZIP with a password and open it in another program.

## iPhone and iPad

There is no build to install without an Apple developer account. With Xcode on a Mac:
`apple/scripts/build-xcframework.sh`, `cd apple && xcodegen generate`, open `Fylz.xcodeproj`, pick your
team and run it on your device.

1. Tap Open and choose a ZIP from Files. Its folders open one by one.
2. Tap a picture, a PDF and a text file inside. Each shows, and closing returns to the same place.
3. Unpack, then Show. The files are in Fylz, and in Files under On My iPhone, Fylz.
4. Select two files, Unpack to, and pick a folder in iCloud Drive. They are there.
5. Pack files, pick three photos from Files, type a password. The ZIP opens on a computer with it.
6. In Mail, hold a ZIP attachment, Share, Open in Fylz.
7. On an iPad, turn it and put Fylz beside another app. Nothing is cut off.
