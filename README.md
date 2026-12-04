# 🛣️ Limitless Sight

**Eyes-forward AR road navigation for Bengaluru.** Instead of looking at a map or listening to voice turns, the phone camera finds the road and paints guidance (chevrons, next-turn pointer, speed, minimap) on it. The phone screen stands in for a future wearable display.

![Live app](docs/images/app-live.jpg)

## 👀 What it looks like

Green chevrons on the detected road (blue tint), the next-turn pill, speed and a left-lane lean, on real Bengaluru street frames:

![Overlay on real streets](docs/images/overlay-walk.jpg)

**Turn left in 14 m** (left) and **Turn right in 57 m** (right): the top pointer rotates toward the route, the minimap shows the upcoming turn, and the chevrons lean toward the turn lane.

![Left and right turns](docs/images/turns.jpg)

🎬 **[Watch the 5-minute test drive recording (silent, 20 MB)](docs/demo.mp4)**

## 🧠 How are roads detected?

1. **Camera:** Camera2 ultra-wide lens (Camera 3, about 99° on the Xiaomi 14 Civi), upright 4:3 preview.
2. **Model:** **FFNet-78S-LowRes** (a fast segmentation network trained on Cityscapes), quantised to W8A8 and run with LiteRT on the phone's **Hexagon NPU** (Qualcomm QNN). About 15 ms per frame, 15-29 FPS live.
3. **Mask:** every frame is squashed to 1024×512, and the model labels each pixel; class 0 is *road*.
4. **Clean-up:** keep only road pixels connected to the bottom of the image, smooth over a few frames to stop flicker, and hide the overlay when confidence is low.
5. **Corridor:** draw a lane-width corridor inside the road, leaning to the **left** (India drives on the left), and place chevrons on the ground at real distances using the phone's tilt.
6. **Route:** OpenStreetMap search and routing, GPS progress snapped to the route, compass heading learned from GPS course. The route bends the chevrons and picks the branch at forks.

## 🏗️ Architecture

```text
Camera2 (ultra-wide) ──► preview ──► 1024x512 crop ──► FFNet-78S (NPU) ──► road mask
                                                                              │
GPS + compass + tilt ──► NavEngine (route, progress, next turn) ──────────────┤
                                                                              ▼
                                   RoadOverlayView: clean mask → corridor → ground chevrons
                                                     + pointer, speed, minimap, HUD mode
```

| Piece | What it does |
|---|---|
| `FfnetRoadSegmenter` | Runs the model (NPU → GPU → CPU fallback) |
| `RoadOverlayView` | Mask clean-up, smoothing, corridor, chevrons, HUD |
| `NavEngine` / `RouteMath` | Search, routing, GPS map-matching, compass learning |
| `ForkMath` / `ViewCalibration` | Branch choice at forks, display alignment |
| `ClipRecorder` + replay tests | Record walks, replay them through the real model |

## 🧱 Issues we faced

| Issue | What we did |
|---|---|
| Overlay flickered (7-8% of cells changed each frame) | Frame smoothing: churn median 12.6% → 4.2% on a recorded walk |
| Flat arrows looked fake | Ground-plane chevrons that shrink with distance |
| GPS jumped to parallel roads | Direction-aware map-matching |
| Road missed on patched, muddy, dark roads and shadows | Measured: mean IoU **0.826** on 69 hand-labelled frames. Fine-tuning prepared (see below) |
| Camera hidden behind a helmet | Camera must be mounted outside the helmet; only the display goes in the glasses |

![Where the model fails](docs/images/failure-cases.jpg)

## 🚧 Current issues

- **Model is Cityscapes-trained**, not Indian roads. It leaves out dirt, potholes, puddles and shadows (blue = detected road above).
- **IDD fine-tune not run yet.** A Colab notebook and a local-GPU script are in `tools/training`. IDD is non-commercial, so any model trained on it is research-only.
- **Not yet checked outdoors:** chevron tilt direction, left-lane lean before a real turn, route progress, learned compass, fork choice (tested on synthetic data only).
- **Public OpenStreetMap servers** are used for search and routing (light testing only). URLs are build settings.
- **No traffic-light colour, pedestrian or pothole warnings yet.**
- **HUD mode and calibration** are built, but untested on real see-through glasses.

## 🔨 Build

Android SDK 35, JDK 17+, Gradle 8.11.1.

```powershell
gradle :app:assembleDebug :app:lintDebug :app:testDebugUnitTest
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

Details: [Specs/001-ar-road-navigation-poc/](Specs/001-ar-road-navigation-poc/), [SECURITY.md](SECURITY.md), progress notes in `agent/progress/`.
