# Taka Cam

**Free, offline-first Android Pro Cinema Camera** built with Kotlin, Jetpack Compose, CameraX, and Camera2 Interop — designed for mobile creators who want clean cinema controls, hardware ISP `T-LOG` & film profiles, true 16:9 Full HD/4K recording, and zero ads, zero tracking, and zero subscriptions.

> **APK Size:** ~2.7 MB &nbsp;|&nbsp; **Permissions:** Camera, Microphone, Do Not Disturb (optional), Internet (GitHub release check only) &nbsp;|&nbsp; **Analytics / Ads:** **0% (None)** &nbsp;|&nbsp; **License:** MIT

---

## Download Latest APK

Grab the signed release APK directly from the **[Releases page](https://github.com/dalganteng1/taka-cam/releases/latest)**:

- **Latest Version:** `v2.3.0` (`TakaCam-v2.3.0-release.apk`)
- **Minimum Android:** Android 8.0+ (API 26), tested on Android 16 (HyperOS / Redmi Note 14 5G)
- **SHA-256 (`v2.3.0`):** `7a6abae89f36adf42528ab3872d6232fc1fed51b690dc5877dac5c395d423aa7`

> **Upgrade Note for v2.2.0 Users:** `v2.3.0` uses a new persistent release signing key. If you previously installed `v2.2.0`, uninstall `v2.2.0` first before installing `v2.3.0`. Starting from `v2.3.0`, Taka Cam automatically notifies you inside the app whenever a new GitHub release is available and upgrades cleanly in place!

---

## Key Features

- **Apple Liquid Glass Full-Bleed UI**
  - Clean 100% edge-to-edge live viewfinder on launch (optional `4:3` guide & `3×3` grid just 1 tap away), floating frosted-glass controls, zero opaque black bars, and smart sensor rotation (`0° / 90° / 270°`, never `180°` upside-down) with the shutter rail **always anchored to the physical bottom (USB-C) edge of your phone** in both Landscape orientations.
- **Built-In GitHub Release Update Notifier**
  - Lightweight, zero-tracking check against public GitHub Releases (`api.github.com/repos/dalganteng1/taka-cam/releases/latest`) — shows a subtle floating Apple Glass banner + release notes modal with 1-tap APK download whenever a new version ships, plus a manual **Cek Update** & auto-check toggle in Settings.
- **Stepless Free-Drag Manual Controls (Camera2 Interop)**
  - Smooth continuous free-drag rulers (stop at any value — no forced snapping) for **Shutter Speed** (with 180° shutter angle readout), **ISO**, **White Balance (Kelvin + Tint)**, **Manual Focus**, and **Zoom** (plus thumb-drag `1×` badge & two-finger pinch-to-zoom).
- **8 Hardware ISP Color Profiles & `T-LOG`**
  - Baked directly into both live preview and recorded MP4 via Camera2 hardware ISP `TonemapCurve` (zero GPU/CPU frame drop):
    `STD` · `FLAT` · `T-LOG` · `KODAK` · `FUJI` · `TEAL` · `MONO` · `VIVID`
- **True 16:9 HD / 4K Output & Self-Healing Bind**
  - Dynamically matches your Output Resolution setting (**4K 2160p** on supported hardware, **1080p Full HD**, or **720p HD**), with 4-tier runtime verification preventing silent 480p downgrades and real-time bound resolution readout.
- **Creator Monitoring Overlays**
  - Independent yellow **`4:3` Safe Area Guide** (great for 4:3 CRT/retro editorial workflows while keeping full 16:9 HD recording), independent yellow **`3×3` Rule-of-Thirds Grid**, live **64-bin Luma Histogram**, **Focus Peaking**, and **Zebra** exposure warning.
- **Built-In In-App Media Gallery & Video Player**
  - Review clips in `DCIM/TakaCam` right inside Taka Cam with playback scrubber, `4:3` verification overlay, mute, share, and delete — never leaving the app.
- **Rock-Solid Audio & Auto Do Not Disturb**
  - Live stereo **dB VU meter**, stable `CAMCORDER` default mic pipeline with strict `AudioRecord` mutual exclusion & exclusive `AudioFocus` during capture, plus optional **Auto Block Notifications (DND)** while Taka Cam is open (automatically restored on exit).

---

## Privacy First

- **Offline-first camera:** Recording, ISP filters, overlays, and gallery work 100% offline with zero cloud uploads.
- **Minimal network usage:** `INTERNET` permission is strictly used for a single read-only `GET` to `https://api.github.com/repos/dalganteng1/taka-cam/releases/latest` to notify you of new updates (and can be disabled anytime in Settings → Hardware Info).
- **Zero ads, zero analytics, zero trackers, zero subscriptions.**
- Recorded videos are stored locally in `DCIM/TakaCam` via Android `MediaStore`.

---

## Build from Source

### Requirements
- JDK 17
- Android SDK 35 (`platforms;android-35`, `build-tools;35.0.0`)

### Commands
```bash
# Run unit tests (42 tests)
./gradlew testDebugUnitTest

# Build debug APK
./gradlew assembleDebug

# Build signed release APK (provide your own keystore via keystore/keystore.properties or TAKACAM_* env vars)
./gradlew assembleRelease
```

---

## License

Released under the [MIT License](LICENSE). Free for everyone to use, study, and share.
