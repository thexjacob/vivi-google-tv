# Vivi TV

A fast, 10-foot **Google TV / Android TV** media player inspired by [Vivi](https://github.com/Loafer19/vivi), built with a **Rust + SQLite core** (`UniFFI`), **Jetpack Compose for TV**, and **`libmpv`** for expanded codec & subtitle support.

---

## Screenshots

### Library & Continue Watching
![Vivi TV Library](docs/screenshots/library.jpg)

### Hierarchical File Browser & Pinned Folders
![Vivi TV Files](docs/screenshots/files.jpg)

### Minimalist `libmpv` Player & Side Options Menu
![Vivi TV Player](docs/screenshots/player.jpg)

---

## Features

- **Rust + SQLite Media Library (`rust/vivi-core`):**
  - Fast native Rust filesystem scanner (`std::fs`) for external USB drives mounted directly on Google TV.
  - Offline-resilient library: unplugging an external drive marks items offline instead of deleting them from playlists or wiping resume positions.
  - Instant case-insensitive **Search** across titles and filenames.
  - Persistent **Playlists** (create, delete, reorder, Play All, and **Save Entire Folder as Playlist**).
  - Persistent **Pinned / Saved Folders** accessible from both **Files** and **Playlists**.
  - Persistent **In-Video Bookmarks** per media item.
- **Expanded Codec Playback (`libmpv`):**
  - Powered by `libmpv` + FFmpeg + `libass` + `libplacebo` (`dev.jdtech.mpv:libmpv`).
  - Supports MKV, MP4, AVI, MOV, WebM, FLV; H.264, HEVC/H.265 (10-bit), AV1, VP9; AC3, EAC3, DTS, DTS-HD, TrueHD, FLAC, Opus; styled ASS/SSA, SRT, PGS, and VobSub subtitles.
  - Hardware decoding via Android `MediaCodec` with automatic software fallback.
  - Full Android TV `MediaSession` (HDMI-CEC remotes & Google Assistant) and `AudioFocus` support.
- **10-Foot Google TV Experience:**
  - 2D D-pad focus routing (Right jumps from nav rail to content; Left from leftmost content returns to nav rail).
  - Single-focus media cards: **Tap OK** to play, **Hold OK** to add to a playlist.
  - Hierarchical **Files** explorer with breadcrumb path, **Tiles / List** toggle, and full Back-navigation history.
  - Cached 16:9 video frame thumbnails + embedded album cover art for FLAC/MP3/M4A audio.
  - Minimalist animated player OSD with focusable preview-scrubbing timeline, cutout `-10` / `+10` skip buttons, solid orange Play/Pause button, 20-second auto-hide, and a `⋮` side drawer (**Audio & Language**, **Subtitles + Size**, **Playback Speed**, **Bookmarks**, **Save to Playlist**, **Restart**, and **Video Info**).
  - Live USB drive plug/unplug detection.

---

## Architecture

```
vivi-tv/
├── rust/
│   └── vivi-core/          # Rust library: SQLite DB, native USB scanner, playlists,
│                           # pinned folders, video bookmarks, exposed via UniFFI
├── android/
│   └── app/                # Kotlin + Jetpack Compose for TV shell + libmpv player
├── scripts/
│   └── build-rust-android.ps1
└── docs/screenshots/       # Showcase UI mockups
```

---

## Building from Source

### Prerequisites
- **Rust** (`rustup`, `cargo`) + Android targets (`aarch64-linux-android`, `armv7-linux-androideabi`)
- **`cargo-ndk`** (`cargo install cargo-ndk`)
- **Android SDK (API 35)** & **Android NDK r27+**
- **JDK 17**

### 1. Cross-Compile Rust Core & Generate UniFFI Bindings
```powershell
.\scripts\build-rust-android.ps1
```

### 2. Build Release APK
```powershell
cd android
.\gradlew.bat assembleRelease
```
Output APK: `android\app\build\outputs\apk\release\app-release.apk`

### 3. Sideload to Google TV over Wireless ADB
On your Google TV: **Settings → System → About → click "Android TV OS build" 7 times** to unlock Developer Options, then enable **Wireless debugging**.

```powershell
adb pair <TV_IP>:<PAIR_PORT> <PAIR_CODE>
adb connect <TV_IP>:<CONNECT_PORT>
adb install -r android\app\build\outputs\apk\release\app-release.apk
adb shell appops set com.vivitv.app MANAGE_EXTERNAL_STORAGE allow
```

---

## Roadmap
- [x] Rust + SQLite library, playlists, pinned folders, bookmarks, search
- [x] Native external USB drive discovery & live mount/unmount detection
- [x] `libmpv` expanded codec playback + `MediaSession` & `AudioFocus`
- [x] 10-foot Compose-for-TV UI with cached thumbnails & minimalist animated player OSD
- [ ] NAS network shares (**SMB / WebDAV** — schema already prepared in `vivi-core`; I just can't test it yet)
