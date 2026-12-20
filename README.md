# Taka Cam

**Free, 100% offline Android Pro Cinema Camera** built with Kotlin, Jetpack Compose, CameraX, and Camera2 Interop — designed for mobile creators who want instant 0ms-lag preview, clean cinema controls, hardware ISP `T-LOG` & film profiles, true 16:9 Full HD/4K recording, and zero ads, zero subscriptions, and zero internet permissions.

> **APK Size:** ~2.7 MB &nbsp;|&nbsp; **Permissions:** Camera, Microphone, Do Not Disturb (optional) &nbsp;|&nbsp; **Internet Access:** **0% (None)** &nbsp;|&nbsp; **License:** MIT

---

## Download Latest APK

Grab the signed release APK directly from the **[Releases page](https://github.com/rivaldovasco/taka-cam/releases/latest)**:

- **Latest Version:** `v2.3.1` (`TakaCam-v2.3.1-release.apk`)
- **Minimum Android:** Android 8.0+ (API 26), tested on Android 16 (HyperOS / Redmi Note 14 5G)
- **SHA-256 (`v2.3.1`):** `3e3ae0d9c9a110044c48d19fec66f717b09fc44a4cf05b7c84ae269552901fdf`

> **Upgrade Note for v2.2.0 Users:** `v2.3.1` uses a persistent release signing key. If you previously installed `v2.2.0`, uninstall `v2.2.0` first before installing `v2.3.1`. All future releases upgrade cleanly in place — check for new versions anytime via **Settings → Hardware Info → Cek Update** (opens GitHub Releases in your browser with zero `INTERNET` permission in the APK).

---

## Key Features

- **Apple Liquid Glass Full-Bleed UI & Symmetric Ergonomics**
  - Clean 100% edge-to-edge 1:1 proportional viewfinder on launch (optional `4:3` guide & `3×3` grid just 1 tap away), cutout-safe symmetric controls, and smart sensor rotation (`0° / 90° / 270°`, never `180°` upside-down) with the shutter rail **always anchored to the physical bottom (USB-C) edge of your phone** in both Landscape orientations.
- **0ms Low-Latency Preview & Ultra-Lightweight Engine**
  - Hardware **Optical Stabilization (OIS)** active automatically at 0ms latency (with electronic EIS off by default to eliminate MediaTek frame-buffer delay), isolated Compose state collectors for live VU & histogram, and zero-copy 6 Hz histogram sampling.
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

- **Zero `INTERNET` permission** in `AndroidManifest.xml` — verified with `aapt2 dump badging` & Play Protect friendly.
- **Zero ads, zero analytics, zero trackers, zero subscriptions.**
- Recorded videos are stored locally in `DCIM/TakaCam` via Android `MediaStore`.

---

## Build from Source

### Requirements
- JDK 17
- Android SDK 35 (`platforms;android-35`, `build-tools;35.0.0`)

### Commands
```bash
# Run unit tests (38 tests)
./gradlew testDebugUnitTest

# Build debug APK
./gradlew assembleDebug

# Build signed release APK (provide your own keystore via keystore/keystore.properties or TAKACAM_* env vars)
./gradlew assembleRelease
```

---

## License

Released under the [MIT License](LICENSE). Free for everyone to use, study, and share.
