# Open Files
Private, offline, fast Android file manager (Kotlin + Jetpack Compose). **No INTERNET permission, no telemetry, no ads.**
UI follows the classic dark-toolbar / light-content file manager layout (dark content optional in Settings).

## Features
Home grid with live category sizes; browser with breadcrumb + used-% chip; list & grid (thumbnails); BitSet multi-select with
long-press drag-select, select all, invert; copy / move / delete / recycle bin (per-volume, with restore); rename, new file/folder;
streaming recursive search; sort; hidden toggle; properties; share / open with; zip & 7z compress, zip & 7z extract (zip-slip safe);
bookmarks; dual-pane (copy/move between panes); storage analysis; image viewer (swipe, pinch zoom); music player;
internal storage + SD + USB OTG volumes; background worker ops with pause / cancel and ~10 progress updates per second.

## Build
* **Android Studio:** open folder, Run.
* **No PC:** push to GitHub; the *Build APK* workflow (Actions tab) builds an optimized release APK and uploads `OpenFiles-apk`.

## Known limits
* Cloud / Remote / network-access tiles are intentionally absent: they need internet, which this app never has.
* Android 11+ blocks other apps' `Android/data` folders even with all-files access, so no per-app cache cleaner.
* Video opens in your default player; music plays only while the player screen is open.
* rar / tar / gz can be listed but not extracted. Not compiled or run on a device by the author of this scaffold: expect small fixes.

## v0.2
Optimized release build (smooth scrolling), filesystem index for category counts, thumbnails in lists/grids, Media3 video player,
themes + animated toolbar, fast-scroll handle, drag-select with edge auto-scroll, app icon.
