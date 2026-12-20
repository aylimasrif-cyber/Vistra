# VISTRA - SEE BEYOND REALITY.

Native Android app (Kotlin, Jetpack Compose, CameraX, OpenGL ES 2.0, MediaPipe, Media3).
Primary device: **Samsung Galaxy A25 5G** in a plastic phone headset that leaves the rear camera uncovered.

## Get the app on your phone (no PC build needed)
The repository builds the APK for you with GitHub Actions. See **docs/GITHUB_UPLOAD.md** for the click-by-click guide.
Short version: create a GitHub repository named `Vistra`, upload this folder, open the **Actions** tab, wait for the green tick,
download `Vistra.apk` (or create a Release tagged `v1.1.0`), install it on the phone.

## Build locally
1. Android Studio (Koala or newer), Android SDK 34, JDK 17. Open this folder; let Gradle sync.
2. Plug in the Galaxy A25 (USB debugging on) and press Run. Camera, gyro and sensors do not work in the emulator.
3. Command line: `./gradlew testDebugUnitTest assembleDebug` -> `app/build/outputs/apk/debug/app-debug.apk`.

## Features
- **VR Camera** - live rear-camera passthrough with a clean lens-style view per eye (barrel distortion, rounded lens window, black surround; panel fades unless you look at it), gyro head tracking, gaze (dwell) buttons, touch, voice, Bluetooth controller, **hand gestures**.
  Photo, video, flash, zoom, focus (auto/lock), gallery, recenter, 360 photo, **360 video**, information bar controls.
- **Mixed-reality passthrough** - true-size scaling to the headset lens FOV, rotational time-warp (latency compensation), 30 fps lock, info bar pinned in space.
- **Hand gestures** (MediaPipe): open palm = show/hide interface, pinch = select/photo, fist = recenter.
- **360 video** - recorder (video + orientation track + coverage map), player that paints frames back onto the sphere, and a player for ordinary equirectangular 360 videos.
- **Panorama Assistant** - automatic shot count from the camera's field of view, locked exposure/white balance, sensor + image alignment refinement, exposure gain compensation, 2-band seam blending, GPano metadata.
- **360 Viewer** (touch / gyro / split VR), **VR Theatre**, **Gallery** (Photos / Videos / 360 / 360 Video / Imported).
- **Information HUD** - time, date, real weather (Open-Meteo), device or manual location, top/bottom, show/hide/disable, compact/expanded, offline + outdated states.
- Pro Camera, VR Calibration, Voice commands (English), Bluetooth controller mapping, Diagnostics + self-test.

## Project layout
`app/src/main/java/com/vistra/app/` - `vr/` (stereo renderer, overlay, calibration, theatre), `camera/`, `pano/`, `video360/`, `gesture/`, `hud/`, `voice/`, `input/`, `media/`, `ui/`.
`app/src/test/` - unit tests (stitching, gestures, voice parser, tracks, warp maths). `docs/` - upload guide, test checklist, audit report.

## Honest status
Read **docs/AUDIT_REPORT.md** before relying on any feature: what was verified here and what only your phone + headset can confirm.
