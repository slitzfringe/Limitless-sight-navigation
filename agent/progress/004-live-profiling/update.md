# 004 Live profiling and frame alignment

Date: 2026-11-29. Stationary test on the Xiaomi 14 Civi, Camera 3, a residential street with a parked car and a roadside barrier.

## Changes
- `FfnetRoadSegmenter` reports prep, inference and post-processing time; `MainActivity` adds capture and overlay-update time and logs five-second averages (`ffnet_result fps=... capture= prep= infer= post= update=`).
- Removed the fixed 1 s vision throttle. A new frame is sampled as soon as the worker is idle.
- The model sample and `RoadOverlayView` now cover only the visible 4:3 camera frame (`CameraPreview.contentWidth/contentHeight`). Previously the sample included the black letterbox bars, the model labelled parts of them as road, and the tint was painted on them.
- `RoadOverlayView` merges mask gaps of up to 4 cells, tolerates up to 3 ambiguous rows, skips empty bottom rows (bonnet or mount), and intersects the corridor with the road path so nothing is painted on holes.
- `tools/Run-LiveBench.ps1` installs nothing; it launches the app, taps the live button, waits and prints timings. Options: `-Cpu`, `-Threads`, `-Seconds`, `-Screenshot`.
- New instrumentation test for a noise hole plus occluded bottom rows.

## Measurements (average per frame)
| Stage | ms |
|---|---|
| Capture (TextureView bitmap + crop) | 2-5 |
| Preprocess | 40-65 |
| Inference (NNAPI) | 660-750 (up to ~1050 when warm) |
| Post-process | 11-15 |
| Overlay update | 0-10 |

Backend comparison, same scene: CPU 1 thread ~820-910 ms, CPU 2 threads ~1050 ms, CPU 4 threads ~720-1040 ms, NNAPI ~660-1050 ms. Throughput stays at 0.9-1.3 FPS. The numbers are noisy and thermally affected (device was charging).

## Conclusions
- Inference is about 90% of frame time. Removing the throttle and tuning threads gave no real gain, so the 10 FPS target needs a different model or runtime (QNN/NPU, smaller INT8 model), not more tuning here.
- NNAPI is not clearly faster than CPU on this model, which suggests unsupported ops fall back to CPU.
- Visual result: the mask stays inside the camera frame, the road is covered, and the corridor and chevrons appear on the straight road. The corridor is still a rectangle without perspective, and the far end can extend into foliage when the mask does.
- Not verified: a real road fork, or any moving scene. Do not use on a road.
