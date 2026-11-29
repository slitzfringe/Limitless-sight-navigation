# Global Knowledge

Last updated: 2026-11-29

## Product and safety

Limitless Sight is an Android AR road-navigation POC for a future wearable display. The current build is strictly a stationary bench application. Live chevrons are simulated and must not be used for navigation or while controlling a vehicle.

## Current hardware and build

- Test device: Xiaomi 14 Civi, model `24053PY09I`, Android serial `43df59ad`.
- Preferred lens: Camera 3, physical ultra-wide `0/3`, approximately 99° horizontal FOV.
- Android package: `app.limitlesssight.poc`, version `0.1.0-bench`.
- Android SDK 35, minimum SDK 29, Gradle 8.11.1, Android Gradle Plugin 8.9.2, JDK 17+.
- Check the default ADB server first. The Civi was visible there on November 29, not on the alternate port `5038`.

## Current architecture

1. Camera2 enumerates logical and physical rear lenses and opens a full-field 4:3 preview.
2. `TextureView` displays the live camera while preserving the complete frame.
3. A latest-frame-only worker samples only the visible camera frame (letterbox bars excluded) for FFNet-78S-LowRes, with no fixed throttle.
4. LiteRT 1.4.2 uses the Qualcomm QNN HTP delegate (Hexagon V73 NPU) first, then the LiteRT GPU delegate, then CPU. NNAPI is not used: the device exposes no NNAPI driver.
5. Cityscapes class `0` is extracted as a road mask.
6. Bottom-connected filtering, confidence scoring, and hysteresis produce a visible road region.
7. `RoadOverlayView` retains the detected region for diagnostics, derives a
   conservative center-biased ego-corridor candidate inside it, and draws
   simulated straight chevrons only within that candidate.
   The tint follows actual connected mask cells, including holes. Scanning
   upward from the bottom, the candidate stops at the first split or empty row.
8. A future navigation-provider adapter will supply route intent independently from perception and rendering.

## Known facts and constraints

- Xiaomi exposes three app options: logical 0.6×, physical main, and physical ultra-wide.
- The preview targets 1920×1440 and uses a wide landscape transform. Narrow side bars are intentional: filling a wider screen without bars would crop a 4:3 sensor frame.
- FFNet-78S-LowRes UINT8 uses input `[1,512,1024,3]` and output `[1,128,256,19]`.
- Measured inference is about 15 ms on QNN HTP (live loop ~15–29 FPS), 130–180 ms on the GPU and ~1 s on the CPU. The 10 FPS target is met on the bench. The earlier 662–735 ms "NNAPI" figure was really XNNPACK on the CPU.
- Cityscapes does not adequately represent Bengaluru roads; false road classifications have been observed.
- Routing, destination search, GPS progress, road-plane projection, and route-aware chevrons are not implemented.
- Provider credentials must never be committed.
- The ego-corridor candidate is a rendering heuristic only; it is not lane
  detection, route guidance, or a safety gate.

## Validation workflow

Build and lint:

```powershell
gradle :app:assembleDebug :app:lintDebug
```

Install and inspect on the server that lists the device (only set `ANDROID_ADB_SERVER_PORT` if needed):

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am force-stop app.limitlesssight.poc
adb shell monkey -p app.limitlesssight.poc 1
```

Collect private rolling logs with `tools\Collect-Diagnostics.ps1` using the same ADB server environment.
- Per-stage timing (2026-11-29): see `004-live-profiling` and `005-accelerator-trials`. Use `tools\Run-LiveBench.ps1 -Backend auto|qnn|gpu|cpu|nnapi` to measure. The QNN libraries come from Maven (`qnn-tflite-delegate` and `qnn-runtime` 2.27.0, Qualcomm AI Hub Model License; review before any distribution). The APK is about 79 MB because of the bundled QNN libraries, and native libraries are stored uncompressed so the DSP can load the skel files.
