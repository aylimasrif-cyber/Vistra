# VISTRA - device and headset test checklist (Galaxy A25 5G)

Mark each line PASS / FAIL and note details. Settings > Diagnostics & self-test > Share report gives the data for items marked (D).

## A. On the phone (no headset)
1. Install, launch. Menu shows the HUD line, every entry opens and Back returns. [ ]
2. Diagnostics: run self-test; all PASS except INFO lines. Share the report. (D) [ ]
3. HUD settings: location permission prompt appears once; weather matches another weather app. [ ]
4. HUD: toggle enable/show/expanded/top/bottom/24h/Fahrenheit; restart app; persisted. Manual city search works. [ ]
5. HUD offline: airplane mode -> OFFLINE / OUTDATED, never fake data; back online + "Refresh weather now" recovers. [ ]
6. Pro Camera: preview, tap focus, zoom, EV, WB, manual ISO/shutter, torch, photo, video with audio. Files appear in Gallery. [ ]
7. Camera Settings: HDR toggle (only if supported), video quality 720/1080/4K. Performance mode and 30 fps lock. [ ]
8. **Hand Gestures screen**: enable, wait for "Hand tracking ready" (first use downloads the model). Show a hand: skeleton appears; open palm / pinch / fist are detected. Note: does it say video is disabled (Samsung stream limit)? [ ]
9. **Panorama Assistant** (Auto shot count): full circle, auto-captures, result in Gallery > 360, opens in 360 Viewer. Check seams, ghosting, brightness steps, gaps. Repeat with "3 rings". Try FOV correction slider if doubled objects/gaps. [ ]
10. 360 Viewer: drag, pinch, gyro, Recenter, import an external 360 JPG. [ ]
11. **Record 360 Video**: record while turning slowly 360 degrees; coverage map fills; stop. Gallery > "360 Video" shows it. [ ]
12. **360 Video Player**: open that video - frames are painted onto the sphere where they were filmed; if the picture lags/leads the head movement, adjust Sync -/+ (sensor and video clocks differ). Also open a normal equirectangular 360 video (from a 360 camera) - it must show as a sphere. [ ]
13. VR Theatre: pick a video; play/pause/seek; size +/-. [ ]
14. Voice: enable, say each command on the Voice screen (beep muting on/off). [ ]
15. Controller: pair a Bluetooth gamepad; Controller screen shows key codes; actions work in VR Camera. [ ]

## B. Calibration (phone landscape, in the headset)
16. VR Calibration: Grid on. If the picture is rotated / upside-down use "Fix rot", "Rot 180", "Mirror". [ ]
17. Adjust Closer/Apart, Left/Right/Up/Down, Larger/Smaller, Lens +/-. Persist after restart. [ ]
18. **True size**: press it (or Camera Settings > Apply true-size scale). Real objects should look their real size; tune "Headset lens vertical FOV" if not. [ ]
19. **Warp** (time-warp): turn it on and shake/turn your head quickly: the passthrough should lag less. If the picture swims the WRONG way, switch it off and report. [ ]

## C. In the headset
20. VR Camera: sharp, correctly oriented, not mirrored; rear-camera opening does not vignette. [ ]
21. Head tracking: button bar fixed in space; Recenter works. Gaze dwell selects buttons; no accidental selections. [ ]
22. All bar buttons: Photo, Video, Flash, Zoom, Focus, Gallery, More (Info, Expand, Info pos, Recenter, 360 photo, **360 video**, Exit). [ ]
23. **Gestures in VR**: open palm hides/shows the interface, pinch selects/photo, fist recenters. Hands visible to the rear camera? Accidental triggers? [ ]
24. **Pinned info bar**: Camera Settings > Pin information bar. It should float above the horizon, fixed in space. [ ]
25. **360 video recording from VR** (More > 360 video, then Video). [ ]
26. HUD readable top/bottom/expanded. 360 Viewer + 360 Video in VR mode; comfort over 5 minutes. [ ]

## D. Performance (10-minute VR Camera session)
27. Diagnostics > LAST VR SESSION: camera/render fps (target >= 28 / 30+) (D). Latency figure (D). [ ]
28. Battery % drop, temperature and thermal status (D). Try Performance mode if hot. [ ]
29. 5-minute recording in VR: no crash, file plays. Panorama x3: no crash / out-of-memory. [ ]

Send back: failures, the Diagnostics report, and photos/screenshots of any visual problem.
