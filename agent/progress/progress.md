# Project Progress

Last updated: 2026-11-29

## Completed

| Date | Milestone |
|---|---|
| 2026-11-22 | Created detailed product requirements, architecture, contracts, quickstart, and validation gates. |
| 2026-11-22 | Built the native Android stationary bench app with Camera2 lens enumeration and diagnostics. |
| 2026-11-22 | Established Xiaomi 14 Civi deployment through isolated ADB port 5038. |
| 2026-11-22 | Added Xiaomi rotation handling, true logical 0.6× access, three-camera deduplication, and Camera 3 default selection. |
| 2026-11-22 | Added full-field 4:3 preview, lens checks, simulated route scenarios, and confidence fallback. |
| 2026-11-22 | Added real FFNet semantic road segmentation with LiteRT, NNAPI, explicit CPU fallback, and runtime diagnostics. |
| 2026-11-22 | Benchmarked and rejected slower FFNet variants; selected FFNet-78S-LowRes W8A8 at approximately 1.4 FPS. |
| 2026-11-22 | Corrected the preview to use an upright wide landscape transform, raised the target stream to 1920×1440, and removed the in-app logo. |
| 2026-11-22 | Passed Android build and lint, installed the update, and verified Camera 3 at 1920×1440 with first-frame delivery on the Xiaomi. |
| 2026-11-22 | Added repository and agent-state documentation. |
| 2026-11-22 | Added a conservative center-biased ego-corridor candidate inside the detected road region; guidance remains explicitly simulated. |

| 2026-11-29 | Fixed painting across non-road gaps and stopped simulated chevrons at ambiguous splits. Pixel-level regression failed before and passed after on the Civi. |
| 2026-11-29 | Added per-stage timing, removed the 1 s vision throttle, cropped the model sample and overlay to the visible camera frame (no letterbox leakage), tolerated small mask noise in the corridor, and verified live on a stationary road with Camera 3. |
| 2026-11-29 | Found that NNAPI was silently running on the CPU, then moved inference to the Hexagon NPU through the QNN HTP delegate (about 15 ms per frame, live loop 15-29 FPS) with GPU and CPU fallbacks. Optimised preprocessing to 1-5 ms. See issue.md. |
| 2026-11-29 | Added in-app Record clip button: saves the exact 1024x512 model-input frames (about 2 per second) plus note.txt with time and place (GPS and address). Verified on the Civi. |
| 2026-11-29 | Switched the UI to portrait: the camera preview and all overlays (road tint, arrows, top pointer, speed, minimap) sit upright (landscape frame letterboxed) at the top; the bottom has a status area and four tabs (Setup, Live, Navigate, Simulate) with only the relevant buttons each. Camera processing is unchanged (about 20 FPS verified on the Civi). |
| 2026-11-29 | Added real navigation for on-foot hand-carry tests: destination search (OSM Nominatim), routing (OSM-based OSRM walk/bike/drive, no API key), GPS route progress with off-route rerouting, compass heading, route-bent green chevrons, a rotating top pointer with the next manoeuvre, GPS speed and a heading-up minimap. Builds and lints; the two web endpoints were checked with curl; on-device run pending (phone was unplugged). |
| 2026-11-29 | Hardening without a phone: extracted `RouteMath` with 8 passing JVM tests, HTTPS-only host allowlist, response and input limits, no destination in logs, backup and cleartext off, R8 release build, Java 17, `SECURITY.md`, `.editorconfig`. See `006-hardening`. |
| 2026-11-29 | Pulled the two recorded walks (94 and 1509 frames) and replayed them through the real model with the new `ClipReplayTest`: road visible 99% of frames, but rough, patched and dark road surfaces and shadows are labelled non-road. Release (R8) build verified on the phone: QNN-HTP, 13 ms, 16.7 FPS. Clips now also save a GPS `track.csv`. See `007-clip-replay`. |
| 2026-11-29 | Built the Bengaluru labelling set (69 frames with model pre-masks), a browser labeller and an on-device scorer (`tools/labeler`, `tools/Score-Labels.ps1`). Waiting for hand labels to get the first accuracy number. See `008-labelling`. |
| 2026-11-30 | Labelled baseline (mean IoU 0.826), IDD fine-tuning notebook and a local-GPU script (`tools/training`), then overlay smoothing, ground-plane chevrons, left-lane lean and directed map-matching. See `009-idd-notebook` and `010-overlay-smoothing-lane`. |
| 2026-11-30 | Compass offset learned from GPS course; search/route URLs are build settings. See `011-compass-and-endpoints`. |
| 2026-11-30 | HUD tab (black-background mode, calibration sliders, automatic vanishing-point alignment), route-directed fork branch choice, and `MainActivity` split (`LensCheck`, `LensResult`, `LensOptions`, `LiveStats`, `HudController`). See `012-hud-calibration-forks`. |
| 2026-12-05 | From the bike test: T-junction guidance only on the road being turned into, minimap no longer vanishes and shows nearby roads, faster rerouting (about 2.5 to 3.5 s expected). See `013-junction-minimap-reroute`. |

## Pending

- Fine-tune and evaluate perception for Bengaluru/Indian roads.
- Derive the ego carriageway, kerbs, lane boundaries, and left-side traffic corridor.
- Add camera calibration and perspective road-plane projection.
- Securely configure Google Navigation SDK or Mappls and implement destination search and route progress.
- Replace simulated chevrons with route-aware, confidence-gated guidance.
- Complete replay safety gates before any closed-road or supervised field test.

- Check the corridor on a real road fork from a stationary position (the straight road was verified 2026-11-29).
