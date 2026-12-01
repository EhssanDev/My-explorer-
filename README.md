# My Explorer

A full Android file manager built to stay out of the way.

- **Full file browsing**: internal storage, with copy/cut/paste, delete, rename, new folder,
  multi-select, search within a folder, and sort by name/date/size.
- **Home screen with categories**: Images, Videos, Audio, Documents, Archives, Apps, plus quick
  jumps to Downloads and internal storage — so you're never digging through nested folders for
  common things.
- **Automatic ZIP extraction**: a background watcher (foreground service, survives reboot) watches
  a configurable set of folders (Downloads by default) and extracts any new `.zip` the moment it
  finishes downloading — no manual "extract" step, ever. A notification confirms the result and
  opens the extracted folder on tap.
- Needs **All files access** (Android's `MANAGE_EXTERNAL_STORAGE`) to browse and write anywhere on
  the device; the app walks you through granting it on first launch.
