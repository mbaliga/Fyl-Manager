# Fylz: Play Console answers

What to enter in Play Console for `com.asoc.fylz`, checked against the code of 1.0.0-beta01
(versionCode 1000030, target API 36, Android 12 and later). The listing text is in
`fastlane/metadata/android/en-US/`.

| Field | Value |
|---|---|
| App name | Fylz: File Explorer |
| Category | Tools |
| Tags | file manager, files, storage |
| Website | `https://asystemofcells.com/fylz` |
| Privacy policy | `https://asystemofcells.com/fylz/privacy`, showing `app/src/main/res/raw/privacy_policy.md` |
| Contact e-mail | Your support address. Play shows it publicly, and the privacy policy points to it. |
| Ads | No |
| App access | All features work without an account |

The privacy policy text in the repository is the one the app shows under Settings, About. Publish the
same text at the address above before submitting.

## All files access

`MANAGE_EXTERNAL_STORAGE` needs the permission declaration and a demo video. The text to paste is in
[`docs/PLAY_ALL_FILES_ACCESS.md`](../PLAY_ALL_FILES_ACCESS.md).

The video, in one take of two minutes or less, on a release build:

1. Open Fylz for the first time and allow All files access.
2. Browse internal storage, then search everything below it.
3. Move a folder from one place to another.
4. Send a file to the recycle bin and restore it.

## Foreground service

Type: `dataSync`. Task: backup and restore.

> Fylz copies a folder the user chose to a backup folder the user chose, either when the user's
> schedule is due or for new photos and videos. A backup can take many minutes. The foreground service
> keeps it running and shows its progress; stopping it halfway leaves an unusable backup, which Fylz
> then removes. It starts only for a backup plan the user set up.

Play asks for a short video of this too: save a plan with a daily time a few minutes ahead, leave the
app, and show the notification.

## Data safety

| Question | Answer |
|---|---|
| Does the app collect or share any of the required user data types? | No |

Why this is the answer:

- Fylz has no server, account, analytics or advertising. Nothing reaches the developer.
- Network locations and the AI proposal send data only to a server or service the user entered, when
  the user asks for it. Play does not count a transfer the user starts, and can expect, as sharing.
- ML Kit text recognition runs on the device. Its usage reporting is removed in the manifest
  (`TransportBackendDiscovery`).
- The document scanner runs inside Google Play services, not inside Fylz.
- Android's cloud backup is switched off for all of Fylz's data (`data_extraction_rules.xml`).

If a later version puts ML Kit's reporting back, the answer changes: Google's ML Kit disclosure lists
device information, identifiers and diagnostics.

## Permissions

| Permission | Why | Declaration |
|---|---|---|
| `MANAGE_EXTERNAL_STORAGE` | Browsing and managing all files | Form and video |
| `INTERNET` | Network locations, optional AI proposal | None |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC` | Long backups | Form and video |
| `POST_NOTIFICATIONS` | Backup progress; asked when a schedule is saved | None |
| `VIBRATE` | Haptic feedback | None |

Libraries can add install-time permissions of their own (WorkManager adds network state, wake lock and
boot completed).

## Content rating and audience

- Category: Utility, Productivity, Communication, or Other. Every question: No.
- Target age: 18 and over, unless you want to go through the families policy. Not designed for children.

## Order of steps

1. Publish the privacy policy at its address.
2. Run the **Signed release** workflow on the release commit and download the bundle.
3. Take the screenshots, the feature graphic and the two videos on a device.
4. Create the closed test, upload the bundle, and fill in the forms from this page.
5. A personal developer account needs 12 testers for 14 days in a row before it can apply for production.
