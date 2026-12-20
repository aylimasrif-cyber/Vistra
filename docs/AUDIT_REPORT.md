# VISTRA audit report (version 1.1.0)

Honest status at hand-over. "Verified" = actually executed here. Everything else is written but only your phone can confirm.

## What was verified in the authoring environment
| Check | Result |
|---|---|
| Kotlin parser, all 40 source files (5,857 lines) | 0 syntax errors |
| Unit tests run with a JUnit stand-in (same test code Gradle runs): stitching, gesture classifier + debouncer, voice parser, track file round trip / interpolation, coverage grid, time-warp + true-size maths | 8 / 8 pass |
| Stitching quality (synthetic 360 world, 9 shots, injected sensor errors up to 1.5 deg and exposure errors +-12%) | error 10.98 -> 6.46 grey levels; exposure ratios recovered; no gap on the horizon band; sensor error mostly recovered by the alignment refinement |
| Gradle wrapper (8.9) generated; GitHub Actions workflow written | not executed |

## NOT verified (cannot be done without the Android SDK / the phone)
- **Full compile.** The Android SDK and Google Maven are unreachable from the authoring environment, so Compose / CameraX / MediaPipe / Media3 calls were checked by review only. The first Gradle/Actions build may show a few compile errors; send the red text and they will be fixed.
- Everything on the phone and in the headset (see docs/TESTING.md).

## Features completed in this version
1. **Hand gestures** - MediaPipe HandLandmarker on a CameraX analysis stream; classifier + debouncer unit-tested; test screen with live skeleton; wired into VR Camera (palm = show/hide UI, pinch = select/photo, fist = recenter). Model bundled at build time or downloaded on first use.
2. **360 video** - recorder (video + orientation track + live coverage map), VISTRA player (frames painted onto an equirectangular canvas at the recorded orientation, sync adjustment), and an ordinary equirectangular 360-video player; also startable from the VR camera; gallery tab "360 Video".
3. **Panorama** - automatic shot count from the real field of view (the old default of 6 shots left no overlap), AE/AWB lock, fewer shots on the polar rings, alignment refinement (NCC search of yaw/pitch/roll), exposure gain compensation, 2-band seam blending.
4. **Mixed reality (as far as one rear camera allows)** - true-size scaling from the headset lens FOV, rotational time-warp (latency compensation), 30 fps lock, info bar pinned in space.
5. **Galaxy A25 compatibility** - fallback chain when 4 camera use cases are refused (LIMITED hardware level), HDR fallback, 720p performance mode, highp shader precision, recogniser-beep muting, arm64-only build, large heap.

## Known limitations / risks
- **Hand tracking + video**: some Samsung cameras cannot run preview + photo + video + analysis together. VISTRA then drops video while gestures are on and says so.
- **Passthrough** is a flat mono camera image. Real depth, occlusion and surface anchoring need ARCore depth / a second camera and are not possible here. Time-warp assumes the camera sensor clock is "realtime" (checked automatically; otherwise it stays off) and corrects rotation only, not translation. Its sign/gain is untested on hardware - use Calibration > Warp to check.
- **Panorama**: still sensor + correlation based, not feature-based (no OpenCV). Parallax (moving the phone), moving objects and low-texture scenes (white walls, sky) limit accuracy; uncovered directions stay black.
- **Sensor-mapped 360 video** is a moving window painted onto a sphere, not true 360 capture: only directions you filmed are filled, older content is not updated. Video/orientation clocks differ, so a Sync offset is provided. Recording is landscape only; do not rotate the phone during recording.
- 360 video from other cameras must be equirectangular (2:1); cube-map or stereo formats are not handled.
- Voice commands and HUD text are English only; recogniser needs Google speech services; muting the beep silences notification/system sounds while voice is on.
- Debug-signed APK only (install from outside Play Store). No release signing configured.
- Physical compatibility with your specific headset is unverified.

## Remaining work
Compile on CI, fix any build errors; run docs/TESTING.md on the phone and headset; tune defaults from the results (dwell time, panel drop, lens FOV, gesture hold times).
